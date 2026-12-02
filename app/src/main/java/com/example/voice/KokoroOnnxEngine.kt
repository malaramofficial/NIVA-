package com.example.voice

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.util.Log
import com.example.data.model.KokoroVoicePreset
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.LongBuffer
import java.util.concurrent.TimeUnit

/**
 * Executes Kokoro-82M neural TTS either locally on-device via ONNX Runtime (`model_quantized.onnx`)
 * or optionally via a user-configured Kokoro-FastAPI `/v1/audio/speech` server.
 */
class KokoroOnnxEngine(
    private val modelManager: KokoroModelManager
) {
    private val ortEnv: OrtEnvironment by lazy { OrtEnvironment.getEnvironment() }
    private var ortSession: OrtSession? = null
    private var phonemizer: KokoroPhonemizer? = null
    private val voiceCache = mutableMapOf<String, FloatArray>()
    private val engineLock = Any()

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    fun isOnDeviceReady(voiceId: String): Boolean = modelManager.isModelReady(voiceId)

    fun warmUpSessionIfDownloaded() {
        synchronized(engineLock) {
            if (!modelManager.isModelReady()) return
            ensureSessionLoadedLocked()
        }
    }

    /**
     * Synthesizes a short text segment into 24 kHz mono PCM floats [-1f..1f] on-device.
     */
    fun synthesizeOnDevice(
        text: String,
        voiceId: String,
        speed: Float = 1.0f
    ): FloatArray? {
        synchronized(engineLock) {
            if (!modelManager.isModelReady(voiceId)) return null
            val session = ensureSessionLoadedLocked() ?: return null
            val tok = phonemizer ?: KokoroPhonemizer.loadFromTokenizerJson(modelManager.tokenizerFile).also {
                phonemizer = it
            }
            val voiceTable = loadVoiceTableLocked(voiceId) ?: return null
            val chunks = tok.textToTokenChunks(text)
            if (chunks.isEmpty()) return null

            val inputNames = session.inputNames
            val tokensInputName = when {
                "input_ids" in inputNames -> "input_ids"
                "tokens" in inputNames -> "tokens"
                else -> inputNames.firstOrNull() ?: "input_ids"
            }
            val styleInputName = if ("style" in inputNames) "style" else "style"
            val speedInputName = if ("speed" in inputNames) "speed" else "speed"

            val chunkOutputs = ArrayList<FloatArray>(chunks.size)
            var totalSamples = 0
            val clampedSpeed = speed.coerceIn(0.75f, 1.35f)
            val totalFrames = (voiceTable.size / STYLE_DIM).coerceAtLeast(1)

            for (tokenIds in chunks) {
                val phonemeCount = (tokenIds.size - 2).coerceIn(0, totalFrames - 1)
                val styleSlice = FloatArray(STYLE_DIM)
                System.arraycopy(voiceTable, phonemeCount * STYLE_DIM, styleSlice, 0, STYLE_DIM)

                var idTensor: OnnxTensor? = null
                var styleTensor: OnnxTensor? = null
                var speedTensor: OnnxTensor? = null
                try {
                    idTensor = OnnxTensor.createTensor(
                        ortEnv,
                        LongBuffer.wrap(tokenIds),
                        longArrayOf(1L, tokenIds.size.toLong())
                    )
                    styleTensor = OnnxTensor.createTensor(
                        ortEnv,
                        FloatBuffer.wrap(styleSlice),
                        longArrayOf(1L, STYLE_DIM.toLong())
                    )
                    speedTensor = OnnxTensor.createTensor(
                        ortEnv,
                        FloatBuffer.wrap(floatArrayOf(clampedSpeed)),
                        longArrayOf(1L)
                    )

                    val inputs = buildMap<String, OnnxTensor> {
                        put(tokensInputName, idTensor)
                        if (styleInputName in inputNames) put(styleInputName, styleTensor)
                        if (speedInputName in inputNames) put(speedInputName, speedTensor)
                    }

                    session.run(inputs).use { results ->
                        val outTensor = results[0] as? OnnxTensor
                        val fb = outTensor?.floatBuffer ?: return@use
                        val samples = FloatArray(fb.remaining())
                        fb.get(samples)
                        if (samples.isNotEmpty()) {
                            chunkOutputs.add(samples)
                            totalSamples += samples.size
                        }
                    }
                } finally {
                    runCatching { idTensor?.close() }
                    runCatching { styleTensor?.close() }
                    runCatching { speedTensor?.close() }
                }
            }

            if (totalSamples == 0) return null
            val merged = FloatArray(totalSamples)
            var offset = 0
            for (arr in chunkOutputs) {
                System.arraycopy(arr, 0, merged, offset, arr.size)
                offset += arr.size
            }
            return merged
        }
    }

    /**
     * Synthesizes speech via an OpenAI-compatible Kokoro-FastAPI `/v1/audio/speech` endpoint.
     * Returns raw WAV bytes on success.
     */
    fun synthesizeViaFastApi(
        baseUrl: String,
        text: String,
        voiceId: String,
        speed: Float
    ): Result<ByteArray> {
        val cleanBase = baseUrl.trim().trimEnd('/')
        if (cleanBase.isEmpty()) {
            return Result.failure(IllegalArgumentException("Kokoro-FastAPI URL सेट नहीं है।"))
        }
        val endpoint = if (cleanBase.endsWith("/v1/audio/speech")) {
            cleanBase
        } else {
            "$cleanBase/v1/audio/speech"
        }
        return try {
            val payload = JSONObject().apply {
                put("model", "kokoro")
                put("input", text)
                put("voice", voiceId)
                put("response_format", "wav")
                put("speed", speed.toDouble())
            }
            val request = Request.Builder()
                .url(endpoint)
                .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
                .header("Content-Type", "application/json")
                .build()

            httpClient.newCall(request).execute().use { response ->
                val bytes = response.body?.bytes() ?: ByteArray(0)
                if (!response.isSuccessful || bytes.size <= 44) {
                    return Result.failure(
                        IllegalStateException("Kokoro Server HTTP ${response.code}")
                    )
                }
                Result.success(bytes)
            }
        } catch (e: Exception) {
            Log.w(TAG, "Kokoro-FastAPI request failed", e)
            Result.failure(e)
        }
    }

    private fun ensureSessionLoadedLocked(): OrtSession? {
        ortSession?.let { return it }
        return runCatching {
            val opts = OrtSession.SessionOptions().apply {
                setIntraOpNumThreads(Runtime.getRuntime().availableProcessors().coerceIn(2, 4))
                setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
            }
            val session = ortEnv.createSession(modelManager.modelFile.absolutePath, opts)
            phonemizer = KokoroPhonemizer.loadFromTokenizerJson(modelManager.tokenizerFile)
            ortSession = session
            Log.i(TAG, "Kokoro-82M ONNX session ready. Inputs=${session.inputNames}")
            session
        }.onFailure { err ->
            Log.e(TAG, "Failed to load Kokoro-82M ONNX session", err)
        }.getOrNull()
    }

    private fun loadVoiceTableLocked(voiceId: String): FloatArray? {
        voiceCache[voiceId]?.let { return it }
        val targetFile = modelManager.voiceFileFor(voiceId).takeIf { it.exists() && it.length() >= STYLE_DIM * 4L }
            ?: modelManager.voiceFileFor(KokoroVoicePreset.HF_ALPHA.id)
        if (!targetFile.exists() || targetFile.length() < STYLE_DIM * 4L) return null

        return runCatching {
            val bytes = targetFile.readBytes()
            val floatCount = bytes.size / 4
            val floats = FloatArray(floatCount)
            ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer().get(floats)
            voiceCache[voiceId] = floats
            floats
        }.onFailure { err ->
            Log.e(TAG, "Failed to read Kokoro voice file ${targetFile.name}", err)
        }.getOrNull()
    }

    fun release() {
        synchronized(engineLock) {
            runCatching { ortSession?.close() }
            ortSession = null
            voiceCache.clear()
        }
    }

    companion object {
        private const val TAG = "KokoroOnnxEngine"
        const val SAMPLE_RATE = 24_000
        private const val STYLE_DIM = 256
    }
}
