package com.example.voice

import android.content.Context
import android.util.Log
import com.example.data.model.KokoroVoicePreset
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.TimeUnit

sealed interface KokoroDownloadState {
    data object NotDownloaded : KokoroDownloadState
    data class Downloading(val progressPercent: Int, val label: String) : KokoroDownloadState
    data object Ready : KokoroDownloadState
    data class Error(val message: String) : KokoroDownloadState
}

/**
 * Downloads and validates Kokoro-82M v1.0 ONNX model (`model_quantized.onnx` ~92 MB),
 * tokenizer vocab (`tokenizer.json`), and female voice embedding packs (`hf_alpha`, `hf_beta`, `af_heart`)
 * into app-private storage for 100% free, unlimited, offline speech synthesis.
 */
class KokoroModelManager(context: Context) {
    private val rootDir = File(context.applicationContext.filesDir, "kokoro_82m")
    private val voicesDir = File(rootDir, "voices")

    val modelFile = File(rootDir, "model_quantized.onnx")
    val tokenizerFile = File(rootDir, "tokenizer.json")

    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var downloadJob: Job? = null

    private val _state = MutableStateFlow(computeInitialState())
    val state: StateFlow<KokoroDownloadState> = _state.asStateFlow()

    fun voiceFileFor(voiceId: String): File {
        val safeId = voiceId.trim().ifEmpty { KokoroVoicePreset.HF_ALPHA.id }
        return File(voicesDir, "$safeId.bin")
    }

    fun isModelReady(voiceId: String = KokoroVoicePreset.HF_ALPHA.id): Boolean {
        val defaultVoice = voiceFileFor(KokoroVoicePreset.HF_ALPHA.id)
        val requestedVoice = voiceFileFor(voiceId)
        val voiceOk = (requestedVoice.exists() && requestedVoice.length() >= MIN_VOICE_BYTES) ||
            (defaultVoice.exists() && defaultVoice.length() >= MIN_VOICE_BYTES)
        return modelFile.exists() &&
            modelFile.length() >= MIN_MODEL_BYTES &&
            tokenizerFile.exists() &&
            tokenizerFile.length() > 200L &&
            voiceOk
    }

    fun refreshState() {
        if (downloadJob?.isActive == true) return
        _state.value = computeInitialState()
    }

    fun startDownloadIfNeeded(forceRetry: Boolean = false) {
        if (isModelReady()) {
            _state.value = KokoroDownloadState.Ready
            return
        }
        if (downloadJob?.isActive == true) return
        if (!forceRetry && _state.value is KokoroDownloadState.Error) return

        downloadJob = scope.launch {
            try {
                rootDir.mkdirs()
                voicesDir.mkdirs()

                val downloads = listOf(
                    DownloadSpec(
                        url = TOKENIZER_URL,
                        dest = tokenizerFile,
                        minBytes = 200L,
                        label = "टोकन शब्दकोश",
                        weightStart = 0,
                        weightSpan = 3
                    ),
                    DownloadSpec(
                        url = "$VOICES_BASE_URL/hf_alpha.bin",
                        dest = voiceFileFor("hf_alpha"),
                        minBytes = MIN_VOICE_BYTES,
                        label = "hf_alpha हिंदी आवाज़",
                        weightStart = 3,
                        weightSpan = 3
                    ),
                    DownloadSpec(
                        url = "$VOICES_BASE_URL/hf_beta.bin",
                        dest = voiceFileFor("hf_beta"),
                        minBytes = MIN_VOICE_BYTES,
                        label = "hf_beta हिंदी आवाज़",
                        weightStart = 6,
                        weightSpan = 2
                    ),
                    DownloadSpec(
                        url = "$VOICES_BASE_URL/af_heart.bin",
                        dest = voiceFileFor("af_heart"),
                        minBytes = MIN_VOICE_BYTES,
                        label = "af_heart अंग्रेज़ी आवाज़",
                        weightStart = 8,
                        weightSpan = 2
                    ),
                    DownloadSpec(
                        url = MODEL_URL,
                        dest = modelFile,
                        minBytes = MIN_MODEL_BYTES,
                        label = "Kokoro-82M मॉडल (~92 MB)",
                        weightStart = 10,
                        weightSpan = 90
                    )
                )

                for (spec in downloads) {
                    if (spec.dest.exists() && spec.dest.length() >= spec.minBytes) {
                        _state.value = KokoroDownloadState.Downloading(
                            progressPercent = (spec.weightStart + spec.weightSpan).coerceIn(0, 99),
                            label = spec.label
                        )
                        continue
                    }
                    downloadAtomically(spec)
                }

                if (isModelReady()) {
                    _state.value = KokoroDownloadState.Ready
                } else {
                    _state.value = KokoroDownloadState.Error("Kokoro-82M फाइलें अधूरी रहीं, कृपया फिर प्रयास करें।")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Kokoro-82M download failed", e)
                _state.value = KokoroDownloadState.Error(
                    "Kokoro-82M डाउनलोड नहीं हो सका: ${e.localizedMessage ?: "इंटरनेट जाँचें"}"
                )
            }
        }
    }

    private fun downloadAtomically(spec: DownloadSpec) {
        _state.value = KokoroDownloadState.Downloading(spec.weightStart, spec.label)
        val tmpFile = File(spec.dest.parentFile, "${spec.dest.name}.tmp")
        if (tmpFile.exists()) tmpFile.delete()

        val request = Request.Builder()
            .url(spec.url)
            .header("User-Agent", "NIVA-Android-Kokoro/1.2")
            .build()

        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IllegalStateException("HTTP ${response.code} for ${spec.dest.name}")
            }
            val body = response.body ?: throw IllegalStateException("Empty download body")
            val totalBytes = body.contentLength()
            var downloaded = 0L

            body.byteStream().use { input ->
                tmpFile.outputStream().use { output ->
                    val buffer = ByteArray(16 * 1024)
                    var lastReportedPct = -1
                    while (true) {
                        val read = input.read(buffer)
                        if (read == -1) break
                        output.write(buffer, 0, read)
                        downloaded += read
                        if (totalBytes > 0L) {
                            val ratio = (downloaded.toDouble() / totalBytes.toDouble()).coerceIn(0.0, 1.0)
                            val pct = (spec.weightStart + (ratio * spec.weightSpan).toInt()).coerceIn(0, 99)
                            if (pct != lastReportedPct) {
                                lastReportedPct = pct
                                _state.value = KokoroDownloadState.Downloading(pct, spec.label)
                            }
                        }
                    }
                }
            }
        }

        if (tmpFile.length() < spec.minBytes) {
            tmpFile.delete()
            throw IllegalStateException("${spec.dest.name} file too small (${tmpFile.length()} bytes)")
        }
        if (spec.dest.exists()) spec.dest.delete()
        if (!tmpFile.renameTo(spec.dest)) {
            tmpFile.copyTo(spec.dest, overwrite = true)
            tmpFile.delete()
        }
    }

    private fun computeInitialState(): KokoroDownloadState {
        return if (isModelReady()) KokoroDownloadState.Ready else KokoroDownloadState.NotDownloaded
    }

    private data class DownloadSpec(
        val url: String,
        val dest: File,
        val minBytes: Long,
        val label: String,
        val weightStart: Int,
        val weightSpan: Int
    )

    companion object {
        private const val TAG = "KokoroModelManager"
        private const val MODEL_URL =
            "https://huggingface.co/onnx-community/Kokoro-82M-v1.0-ONNX/resolve/main/onnx/model_quantized.onnx"
        private const val TOKENIZER_URL =
            "https://huggingface.co/onnx-community/Kokoro-82M-v1.0-ONNX/resolve/main/tokenizer.json"
        private const val VOICES_BASE_URL =
            "https://huggingface.co/onnx-community/Kokoro-82M-v1.0-ONNX/resolve/main/voices"
        private const val MIN_MODEL_BYTES = 20_000_000L
        private const val MIN_VOICE_BYTES = 256L * 4L
    }
}
