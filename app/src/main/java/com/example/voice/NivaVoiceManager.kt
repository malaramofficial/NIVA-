package com.example.voice

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import android.util.Log
import androidx.core.content.ContextCompat
import com.example.data.model.KokoroVoicePreset
import com.example.data.model.VoiceEngineMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.roundToInt

class NivaVoiceManager(context: Context) {
    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager

    private val kokoroModelManager = KokoroModelManager(appContext)
    private val kokoroEngine = KokoroOnnxEngine(kokoroModelManager)

    val kokoroDownloadState: StateFlow<KokoroDownloadState> = kokoroModelManager.state

    private val _isListening = MutableStateFlow(false)
    val isListening: StateFlow<Boolean> = _isListening.asStateFlow()

    private val _isSpeaking = MutableStateFlow(false)
    val isSpeaking: StateFlow<Boolean> = _isSpeaking.asStateFlow()

    @Volatile
    private var activeVoiceEngineMode: VoiceEngineMode = VoiceEngineMode.KOKORO_ON_DEVICE

    @Volatile
    private var activeKokoroVoiceId: String = KokoroVoicePreset.HF_ALPHA.id

    @Volatile
    private var activeKokoroServerUrl: String = ""

    @Volatile
    private var activeKokoroSpeechSpeed: Float = 1.0f

    private val speechAudioAttributes: AudioAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()

    private val synthExecutor: ExecutorService = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "NivaKokoroSynth").apply { isDaemon = true }
    }
    private val playbackGeneration = AtomicInteger(0)
    private val audioTrackLock = Any()

    @Volatile
    private var activeAudioTrack: AudioTrack? = null

    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var ttsInitializing = false
    private var usingDefaultEngineFallback = false

    private var pendingText: String? = null
    private var pendingOnError: ((String) -> Unit)? = null
    private var pendingOnDone: (() -> Unit)? = null

    private var activeFinalUtteranceId: String? = null
    private var activeUtteranceGroupIds: Set<String> = emptySet()
    private var activeSpokenText: String? = null
    private var activeOnDone: (() -> Unit)? = null
    private var activeOnError: ((String) -> Unit)? = null
    private var retriedOfflineForCurrentUtterance = false
    private var focusRequest: AudioFocusRequest? = null

    private var speechRecognizer: SpeechRecognizer? = null

    fun hasAudioPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun updateKokoroConfig(
        mode: VoiceEngineMode,
        voiceId: String,
        serverUrl: String,
        speed: Float
    ) {
        activeVoiceEngineMode = mode
        activeKokoroVoiceId = voiceId.trim().ifEmpty { KokoroVoicePreset.HF_ALPHA.id }
        activeKokoroServerUrl = serverUrl.trim()
        activeKokoroSpeechSpeed = speed.coerceIn(0.75f, 1.35f)

        if (mode == VoiceEngineMode.KOKORO_ON_DEVICE) {
            kokoroModelManager.startDownloadIfNeeded(forceRetry = false)
            if (kokoroEngine.isOnDeviceReady(activeKokoroVoiceId)) {
                runCatching {
                    synthExecutor.execute {
                        kokoroEngine.warmUpSessionIfDownloaded()
                    }
                }
            }
        }
    }

    fun downloadKokoroModel(forceRetry: Boolean = true) {
        kokoroModelManager.startDownloadIfNeeded(forceRetry = forceRetry)
    }

    fun warmUp() {
        mainHandler.post {
            ensureTtsInitialized()
        }
        if (activeVoiceEngineMode == VoiceEngineMode.KOKORO_ON_DEVICE) {
            kokoroModelManager.startDownloadIfNeeded(forceRetry = false)
            runCatching {
                synthExecutor.execute {
                    kokoroEngine.warmUpSessionIfDownloaded()
                }
            }
        }
    }

    fun speak(
        text: String,
        onError: ((String) -> Unit)? = null,
        onDone: (() -> Unit)? = null
    ) {
        val cleaned = stripMarkdownForSpeech(text)
        if (cleaned.isEmpty()) return

        mainHandler.post {
            stopSpeakingInternal(abandonFocus = false)
            val generation = playbackGeneration.incrementAndGet()
            _isSpeaking.value = true

            val mode = activeVoiceEngineMode
            val voiceId = activeKokoroVoiceId
            val serverUrl = activeKokoroServerUrl
            val speed = activeKokoroSpeechSpeed

            when (mode) {
                VoiceEngineMode.KOKORO_ON_DEVICE -> {
                    if (kokoroEngine.isOnDeviceReady(voiceId)) {
                        launchKokoroOnDeviceSpeech(
                            cleaned = cleaned,
                            generation = generation,
                            voiceId = voiceId,
                            speed = speed,
                            onError = onError,
                            onDone = onDone
                        )
                    } else {
                        // Start/continue Kokoro-82M download while bridging with instant local TTS
                        kokoroModelManager.startDownloadIfNeeded(forceRetry = false)
                        speakViaAndroidTts(
                            cleaned = cleaned,
                            onError = onError,
                            onDone = onDone
                        )
                    }
                }

                VoiceEngineMode.KOKORO_SERVER -> {
                    if (serverUrl.isNotBlank()) {
                        launchKokoroServerSpeech(
                            cleaned = cleaned,
                            generation = generation,
                            serverUrl = serverUrl,
                            voiceId = voiceId,
                            speed = speed,
                            onError = onError,
                            onDone = onDone
                        )
                    } else if (kokoroEngine.isOnDeviceReady(voiceId)) {
                        launchKokoroOnDeviceSpeech(
                            cleaned = cleaned,
                            generation = generation,
                            voiceId = voiceId,
                            speed = speed,
                            onError = onError,
                            onDone = onDone
                        )
                    } else {
                        speakViaAndroidTts(
                            cleaned = cleaned,
                            onError = onError,
                            onDone = onDone
                        )
                    }
                }

                VoiceEngineMode.SYSTEM_TTS -> {
                    speakViaAndroidTts(
                        cleaned = cleaned,
                        onError = onError,
                        onDone = onDone
                    )
                }
            }
        }
    }

    private fun launchKokoroOnDeviceSpeech(
        cleaned: String,
        generation: Int,
        voiceId: String,
        speed: Float,
        onError: ((String) -> Unit)?,
        onDone: (() -> Unit)?
    ) {
        requestSpeechAudioFocus()
        runCatching {
            synthExecutor.execute {
                if (playbackGeneration.get() != generation) return@execute

                val segments = splitIntoSpeechSegments(cleaned, nextMaxChars = 240)
                var track: AudioTrack? = null
                var totalFramesWritten = 0L
                var anyAudioPlayed = false

                try {
                    for ((index, segment) in segments.withIndex()) {
                        if (playbackGeneration.get() != generation) return@execute

                        val samples = kokoroEngine.synthesizeOnDevice(
                            text = segment,
                            voiceId = voiceId,
                            speed = speed
                        )

                        if (playbackGeneration.get() != generation) return@execute
                        if (samples == null || samples.isEmpty()) {
                            continue
                        }

                        if (track == null) {
                            track = createStreamingAudioTrack(KokoroOnnxEngine.SAMPLE_RATE)
                            if (track == null) break
                            synchronized(audioTrackLock) {
                                if (playbackGeneration.get() != generation) {
                                    runCatching { track.release() }
                                    return@execute
                                }
                                activeAudioTrack = track
                            }
                            track.play()
                        }

                        val pcm = floatToPcm16(samples)
                        val written = writeAllPcm(track, pcm, generation)
                        if (written > 0) {
                            totalFramesWritten += written
                            anyAudioPlayed = true
                        }

                        if (index < segments.lastIndex && playbackGeneration.get() == generation) {
                            // Brief 110 ms pause between sentences for natural breathing cadence
                            val silence = ShortArray((KokoroOnnxEngine.SAMPLE_RATE * 0.11f).toInt())
                            totalFramesWritten += writeAllPcm(track, silence, generation)
                        }
                    }

                    if (!anyAudioPlayed) {
                        if (playbackGeneration.get() == generation) {
                            mainHandler.post {
                                if (playbackGeneration.get() == generation) {
                                    Log.w(TAG, "Kokoro-82M produced empty audio, bridging to system TTS")
                                    speakViaAndroidTts(cleaned, onError, onDone)
                                }
                            }
                        }
                        return@execute
                    }

                    waitForAudioTrackDrain(
                        track = track,
                        totalFramesWritten = totalFramesWritten,
                        sampleRate = KokoroOnnxEngine.SAMPLE_RATE,
                        generation = generation
                    )

                    if (playbackGeneration.get() == generation) {
                        mainHandler.post {
                            if (playbackGeneration.get() == generation) {
                                _isSpeaking.value = false
                                abandonSpeechAudioFocus()
                                onDone?.invoke()
                            }
                        }
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "Kokoro-82M on-device playback failed", e)
                    if (playbackGeneration.get() == generation) {
                        mainHandler.post {
                            if (playbackGeneration.get() == generation) {
                                speakViaAndroidTts(cleaned, onError, onDone)
                            }
                        }
                    }
                } finally {
                    releaseAudioTrack(track)
                }
            }
        }.onFailure { err ->
            Log.e(TAG, "Failed to schedule Kokoro on-device synthesis", err)
            speakViaAndroidTts(cleaned, onError, onDone)
        }
    }

    private fun launchKokoroServerSpeech(
        cleaned: String,
        generation: Int,
        serverUrl: String,
        voiceId: String,
        speed: Float,
        onError: ((String) -> Unit)?,
        onDone: (() -> Unit)?
    ) {
        requestSpeechAudioFocus()
        runCatching {
            synthExecutor.execute {
                if (playbackGeneration.get() != generation) return@execute

                val segments = splitIntoSpeechSegments(cleaned, nextMaxChars = 240)
                var track: AudioTrack? = null
                var trackSampleRate = KokoroOnnxEngine.SAMPLE_RATE
                var totalFramesWritten = 0L
                var anyAudioPlayed = false

                try {
                    for ((index, segment) in segments.withIndex()) {
                        if (playbackGeneration.get() != generation) return@execute

                        val wavResult = kokoroEngine.synthesizeViaFastApi(
                            baseUrl = serverUrl,
                            text = segment,
                            voiceId = voiceId,
                            speed = speed
                        )
                        if (playbackGeneration.get() != generation) return@execute

                        val wavBytes = wavResult.getOrNull()
                        val parsed = wavBytes?.let { parseWavPcm16(it) }
                        if (parsed == null) {
                            if (index == 0) {
                                fallbackAfterServerFailure(
                                    cleaned = cleaned,
                                    generation = generation,
                                    voiceId = voiceId,
                                    speed = speed,
                                    reason = wavResult.exceptionOrNull()?.localizedMessage,
                                    onError = onError,
                                    onDone = onDone
                                )
                                return@execute
                            }
                            continue
                        }

                        val (sampleRate, pcm) = parsed
                        if (track == null || sampleRate != trackSampleRate) {
                            releaseAudioTrack(track)
                            trackSampleRate = sampleRate
                            track = createStreamingAudioTrack(sampleRate)
                            if (track == null) break
                            synchronized(audioTrackLock) {
                                if (playbackGeneration.get() != generation) {
                                    runCatching { track.release() }
                                    return@execute
                                }
                                activeAudioTrack = track
                            }
                            track.play()
                        }

                        val written = writeAllPcm(track, pcm, generation)
                        if (written > 0) {
                            totalFramesWritten += written
                            anyAudioPlayed = true
                        }
                    }

                    if (!anyAudioPlayed) {
                        fallbackAfterServerFailure(
                            cleaned = cleaned,
                            generation = generation,
                            voiceId = voiceId,
                            speed = speed,
                            reason = "Kokoro server से ऑडियो नहीं मिला।",
                            onError = onError,
                            onDone = onDone
                        )
                        return@execute
                    }

                    waitForAudioTrackDrain(
                        track = track,
                        totalFramesWritten = totalFramesWritten,
                        sampleRate = trackSampleRate,
                        generation = generation
                    )

                    if (playbackGeneration.get() == generation) {
                        mainHandler.post {
                            if (playbackGeneration.get() == generation) {
                                _isSpeaking.value = false
                                abandonSpeechAudioFocus()
                                onDone?.invoke()
                            }
                        }
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "Kokoro-FastAPI playback error", e)
                    fallbackAfterServerFailure(
                        cleaned = cleaned,
                        generation = generation,
                        voiceId = voiceId,
                        speed = speed,
                        reason = e.localizedMessage,
                        onError = onError,
                        onDone = onDone
                    )
                } finally {
                    releaseAudioTrack(track)
                }
            }
        }.onFailure {
            speakViaAndroidTts(cleaned, onError, onDone)
        }
    }

    private fun fallbackAfterServerFailure(
        cleaned: String,
        generation: Int,
        voiceId: String,
        speed: Float,
        reason: String?,
        onError: ((String) -> Unit)?,
        onDone: (() -> Unit)?
    ) {
        if (playbackGeneration.get() != generation) return
        mainHandler.post {
            if (playbackGeneration.get() != generation) return@post
            if (kokoroEngine.isOnDeviceReady(voiceId)) {
                launchKokoroOnDeviceSpeech(
                    cleaned = cleaned,
                    generation = generation,
                    voiceId = voiceId,
                    speed = speed,
                    onError = onError,
                    onDone = onDone
                )
            } else {
                if (!reason.isNullOrBlank()) {
                    Log.w(TAG, "Kokoro server unavailable ($reason), using system TTS")
                }
                speakViaAndroidTts(cleaned, onError, onDone)
            }
        }
    }

    private fun createStreamingAudioTrack(sampleRate: Int): AudioTrack? {
        val minBuf = AudioTrack.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(sampleRate / 4 * 2)

        return runCatching {
            val format = AudioFormat.Builder()
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setSampleRate(sampleRate)
                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                .build()

            AudioTrack.Builder()
                .setAudioAttributes(speechAudioAttributes)
                .setAudioFormat(format)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .setBufferSizeInBytes(minBuf * 2)
                .build()
        }.onFailure { err ->
            Log.e(TAG, "Failed to create AudioTrack at $sampleRate Hz", err)
        }.getOrNull()
    }

    private fun writeAllPcm(
        track: AudioTrack,
        pcm: ShortArray,
        generation: Int
    ): Int {
        var offset = 0
        while (offset < pcm.size && playbackGeneration.get() == generation) {
            val chunk = (pcm.size - offset).coerceAtMost(1024)
            val written = runCatching {
                track.write(pcm, offset, chunk, AudioTrack.WRITE_NON_BLOCKING)
            }.getOrElse { -1 }
            if (written < 0) break
            if (written == 0) {
                try {
                    Thread.sleep(8L)
                } catch (_: InterruptedException) {
                    break
                }
                continue
            }
            offset += written
        }
        return offset
    }

    private fun waitForAudioTrackDrain(
        track: AudioTrack?,
        totalFramesWritten: Long,
        sampleRate: Int,
        generation: Int
    ) {
        if (track == null || totalFramesWritten <= 0L) return
        val maxWaitMs = ((totalFramesWritten * 1000L) / sampleRate.coerceAtLeast(8000)) + 450L
        val deadline = System.currentTimeMillis() + maxWaitMs
        while (playbackGeneration.get() == generation && System.currentTimeMillis() < deadline) {
            val stopped = runCatching { track.playState == AudioTrack.PLAYSTATE_STOPPED }.getOrDefault(true)
            if (stopped) break
            val head = runCatching { track.playbackHeadPosition.toLong() and 0xFFFFFFFFL }.getOrDefault(totalFramesWritten)
            if (head >= totalFramesWritten) break
            try {
                Thread.sleep(25L)
            } catch (_: InterruptedException) {
                break
            }
        }
    }

    private fun releaseAudioTrack(track: AudioTrack?) {
        if (track == null) return
        synchronized(audioTrackLock) {
            if (activeAudioTrack === track) {
                activeAudioTrack = null
            }
        }
        runCatching {
            if (track.playState == AudioTrack.PLAYSTATE_PLAYING) {
                track.pause()
            }
            track.flush()
            track.release()
        }
    }

    private fun floatToPcm16(samples: FloatArray): ShortArray {
        val out = ShortArray(samples.size)
        for (i in samples.indices) {
            val clamped = samples[i].coerceIn(-1.0f, 1.0f)
            out[i] = (clamped * 32767f).roundToInt().coerceIn(-32768, 32767).toShort()
        }
        return out
    }

    private fun parseWavPcm16(wavBytes: ByteArray): Pair<Int, ShortArray>? {
        if (wavBytes.size < 44) return null
        val buf = ByteBuffer.wrap(wavBytes).order(ByteOrder.LITTLE_ENDIAN)
        if (wavBytes[0] != 'R'.code.toByte() ||
            wavBytes[1] != 'I'.code.toByte() ||
            wavBytes[2] != 'F'.code.toByte() ||
            wavBytes[3] != 'F'.code.toByte()
        ) {
            return null
        }

        var pos = 12
        var sampleRate = KokoroOnnxEngine.SAMPLE_RATE
        var channels = 1
        var bitsPerSample = 16
        var dataOffset = -1
        var dataSize = 0

        while (pos + 8 <= wavBytes.size) {
            val id = String(wavBytes, pos, 4, Charsets.US_ASCII)
            val chunkSize = buf.getInt(pos + 4).coerceAtLeast(0)
            val payloadPos = pos + 8
            if (id == "fmt " && payloadPos + 16 <= wavBytes.size) {
                channels = buf.getShort(payloadPos + 2).toInt().coerceAtLeast(1)
                sampleRate = buf.getInt(payloadPos + 4).coerceIn(8000, 48000)
                bitsPerSample = buf.getShort(payloadPos + 14).toInt()
            } else if (id == "data") {
                dataOffset = payloadPos
                dataSize = chunkSize.coerceAtMost(wavBytes.size - payloadPos)
                break
            }
            pos = payloadPos + chunkSize + (chunkSize and 1)
        }

        if (dataOffset < 0 || dataSize <= 1 || bitsPerSample != 16) return null
        val totalShorts = dataSize / 2
        val raw = ShortArray(totalShorts)
        ByteBuffer.wrap(wavBytes, dataOffset, totalShorts * 2)
            .order(ByteOrder.LITTLE_ENDIAN)
            .asShortBuffer()
            .get(raw)

        val mono = if (channels == 1) {
            raw
        } else {
            val frames = totalShorts / channels
            ShortArray(frames) { frame -> raw[frame * channels] }
        }
        return sampleRate to mono
    }

    private fun speakViaAndroidTts(
        cleaned: String,
        onError: ((String) -> Unit)?,
        onDone: (() -> Unit)?
    ) {
        if (!ttsReady) {
            pendingText = cleaned
            pendingOnError = onError
            pendingOnDone = onDone
            ensureTtsInitialized()
            return
        }

        speakNow(
            cleaned = cleaned,
            preferOfflineVoice = false,
            onError = onError,
            onDone = onDone
        )
    }

    private fun ensureTtsInitialized(forceDefaultEngine: Boolean = false) {
        if (ttsReady || ttsInitializing) return
        ttsInitializing = true

        val enginePackage = if (!forceDefaultEngine && isPackageInstalled(GOOGLE_TTS_PACKAGE)) {
            GOOGLE_TTS_PACKAGE
        } else {
            null
        }

        val listener = TextToSpeech.OnInitListener { status ->
            mainHandler.post {
                ttsInitializing = false
                if (status == TextToSpeech.SUCCESS) {
                    configureBestFreeFemaleVoice(tts, preferOfflineOnly = false)
                    attachProgressListener(tts)
                    ttsReady = true

                    val queued = pendingText
                    val queuedErr = pendingOnError
                    val queuedDone = pendingOnDone
                    pendingText = null
                    pendingOnError = null
                    pendingOnDone = null

                    if (!queued.isNullOrBlank()) {
                        speakNow(
                            cleaned = queued,
                            preferOfflineVoice = false,
                            onError = queuedErr,
                            onDone = queuedDone
                        )
                    }
                } else if (enginePackage != null && !usingDefaultEngineFallback) {
                    Log.w(TAG, "Google TTS engine init failed ($status), retrying system default TTS engine")
                    usingDefaultEngineFallback = true
                    runCatching { tts?.shutdown() }
                    tts = null
                    ensureTtsInitialized(forceDefaultEngine = true)
                } else {
                    Log.e(TAG, "Free TextToSpeech initialization failed with status=$status")
                    _isSpeaking.value = false
                    val errCb = pendingOnError
                    pendingText = null
                    pendingOnError = null
                    pendingOnDone = null
                    errCb?.invoke("इस डिवाइस पर वॉइस इंजन चालू नहीं हो पाया। Kokoro-82M मॉडल डाउनलोड हो जाने पर यह अपने आप चलेगा।")
                }
            }
        }

        tts = try {
            if (enginePackage != null) {
                TextToSpeech(appContext, listener, enginePackage)
            } else {
                TextToSpeech(appContext, listener)
            }
        } catch (e: Exception) {
            ttsInitializing = false
            _isSpeaking.value = false
            Log.e(TAG, "Unable to construct TextToSpeech", e)
            pendingOnError?.invoke("वॉइस इंजन शुरू नहीं हो सका।")
            pendingText = null
            pendingOnError = null
            pendingOnDone = null
            null
        }
    }

    private fun attachProgressListener(engine: TextToSpeech?) {
        engine?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {
                mainHandler.post {
                    if (utteranceId != null && utteranceId in activeUtteranceGroupIds) {
                        _isSpeaking.value = true
                    }
                }
            }

            override fun onDone(utteranceId: String?) {
                mainHandler.post {
                    if (utteranceId != null && utteranceId == activeFinalUtteranceId) {
                        val cb = activeOnDone
                        clearActivePlaybackState()
                        _isSpeaking.value = false
                        abandonSpeechAudioFocus()
                        cb?.invoke()
                    }
                }
            }

            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {
                handleUtteranceFailure(utteranceId)
            }

            override fun onError(utteranceId: String?, errorCode: Int) {
                Log.w(TAG, "TTS utterance error code=$errorCode id=$utteranceId")
                handleUtteranceFailure(utteranceId)
            }
        })
    }

    private fun handleUtteranceFailure(utteranceId: String?) {
        mainHandler.post {
            if (utteranceId == null || utteranceId !in activeUtteranceGroupIds) return@post

            val textToRetry = activeSpokenText
            val doneCb = activeOnDone
            val errCb = activeOnError

            if (!retriedOfflineForCurrentUtterance && !textToRetry.isNullOrBlank()) {
                retriedOfflineForCurrentUtterance = true
                Log.i(TAG, "Retrying free TTS with local offline female voice")
                speakNow(
                    cleaned = textToRetry,
                    preferOfflineVoice = true,
                    onError = errCb,
                    onDone = doneCb
                )
            } else {
                clearActivePlaybackState()
                _isSpeaking.value = false
                abandonSpeechAudioFocus()
                errCb?.invoke("इस डिवाइस पर हिंदी वॉइस डेटा उपलब्ध नहीं है।")
            }
        }
    }

    private fun speakNow(
        cleaned: String,
        preferOfflineVoice: Boolean,
        onError: ((String) -> Unit)?,
        onDone: (() -> Unit)?
    ) {
        val engine = tts
        if (engine == null || !ttsReady) {
            _isSpeaking.value = false
            onError?.invoke("वॉइस इंजन अभी तैयार नहीं है।")
            return
        }

        if (preferOfflineVoice) {
            configureBestFreeFemaleVoice(engine, preferOfflineOnly = true)
        } else {
            retriedOfflineForCurrentUtterance = false
            configureBestFreeFemaleVoice(engine, preferOfflineOnly = false)
        }

        requestSpeechAudioFocus()

        val segments = splitIntoSpeechSegments(cleaned)
        val groupIds = LinkedHashSet<String>(segments.size)
        var lastId = ""

        val params = Bundle().apply {
            putInt(TextToSpeech.Engine.KEY_PARAM_STREAM, AudioManager.STREAM_MUSIC)
            putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, 1.0f)
        }

        activeSpokenText = cleaned
        activeOnDone = onDone
        activeOnError = onError

        segments.forEachIndexed { idx, segment ->
            val uid = UUID.randomUUID().toString()
            groupIds.add(uid)
            lastId = uid
            activeUtteranceGroupIds = groupIds
            activeFinalUtteranceId = lastId

            val queueMode = if (idx == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
            val res = runCatching {
                engine.speak(segment, queueMode, params, uid)
            }.getOrElse {
                Log.e(TAG, "engine.speak threw exception", it)
                TextToSpeech.ERROR
            }

            if (res != TextToSpeech.SUCCESS) {
                Log.w(TAG, "engine.speak returned status=$res on segment=$idx")
                if (idx == 0 && !preferOfflineVoice && !retriedOfflineForCurrentUtterance) {
                    retriedOfflineForCurrentUtterance = true
                    speakNow(
                        cleaned = cleaned,
                        preferOfflineVoice = true,
                        onError = onError,
                        onDone = onDone
                    )
                    return
                }
                clearActivePlaybackState()
                _isSpeaking.value = false
                abandonSpeechAudioFocus()
                onError?.invoke("वॉइस चलाने में समस्या आई। कृपया डिवाइस वॉल्यूम और Speech Services जांचें।")
                return
            }
        }
    }

    private fun configureBestFreeFemaleVoice(
        engine: TextToSpeech?,
        preferOfflineOnly: Boolean
    ) {
        if (engine == null) return

        runCatching { engine.setAudioAttributes(speechAudioAttributes) }

        val hindiIndia = Locale.forLanguageTag("hi-IN")
        val langResult = runCatching { engine.setLanguage(hindiIndia) }.getOrDefault(TextToSpeech.LANG_NOT_SUPPORTED)
        if (langResult == TextToSpeech.LANG_MISSING_DATA || langResult == TextToSpeech.LANG_NOT_SUPPORTED) {
            val englishIndia = Locale.forLanguageTag("en-IN")
            val enInResult = runCatching { engine.setLanguage(englishIndia) }.getOrDefault(TextToSpeech.LANG_NOT_SUPPORTED)
            if (enInResult == TextToSpeech.LANG_MISSING_DATA || enInResult == TextToSpeech.LANG_NOT_SUPPORTED) {
                runCatching { engine.setLanguage(Locale.getDefault()) }
            }
        }

        val allVoices = runCatching { engine.voices }.getOrNull().orEmpty()
        val candidatePool = if (preferOfflineOnly) {
            allVoices.filter { !it.isNetworkConnectionRequired }.ifEmpty { allVoices }
        } else {
            allVoices
        }

        val bestFemaleVoice = candidatePool
            .filter { voice ->
                val lang = voice.locale.language.lowercase(Locale.ROOT)
                lang == "hi" || lang == "en"
            }
            .maxByOrNull { voice -> scoreFreeFemaleVoice(voice) }

        if (bestFemaleVoice != null) {
            runCatching {
                engine.voice = bestFemaleVoice
                Log.d(
                    TAG,
                    "Selected free female voice: ${bestFemaleVoice.name} " +
                        "(locale=${bestFemaleVoice.locale}, quality=${bestFemaleVoice.quality}, " +
                        "network=${bestFemaleVoice.isNetworkConnectionRequired})"
                )
            }
        }

        runCatching { engine.setPitch(1.06f) }
        runCatching { engine.setSpeechRate(0.97f) }
    }

    private fun scoreFreeFemaleVoice(voice: Voice): Int {
        var score = 0
        val name = voice.name.lowercase(Locale.ROOT)
        val lang = voice.locale.language.lowercase(Locale.ROOT)
        val country = voice.locale.country.uppercase(Locale.ROOT)

        when {
            lang == "hi" && country == "IN" -> score += 120
            lang == "hi" -> score += 100
            lang == "en" && country == "IN" -> score += 45
            lang == "en" -> score += 20
        }

        if (name.contains("hia") || name.contains("hie") || name.contains("ena") || name.contains("ene")) {
            score += 90
        }
        if (name.contains("female") || name.contains("woman") || name.contains("f00") ||
            name.contains("sangeeta") || name.contains("lekha") || name.contains("heera") ||
            name.contains("kalpana") || name.contains("neelam")
        ) {
            score += 65
        }

        if (name.contains("hib") || name.contains("hic") || name.contains("hid") ||
            name.contains("enb") || name.contains("enc") || name.contains("end") ||
            name.contains("male") || name.contains("m00") ||
            name.contains("rishi") || name.contains("hemant") || name.contains("prabhat")
        ) {
            score -= 150
        }

        score += when (voice.quality) {
            Voice.QUALITY_VERY_HIGH -> 55
            Voice.QUALITY_HIGH -> 38
            Voice.QUALITY_NORMAL -> 15
            else -> -25
        }

        if (!voice.isNetworkConnectionRequired && voice.quality >= Voice.QUALITY_HIGH) {
            score += 18
        }

        if (voice.latency <= Voice.LATENCY_NORMAL) {
            score += 8
        }

        return score
    }

    private fun isPackageInstalled(packageName: String): Boolean {
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                appContext.packageManager.getPackageInfo(
                    packageName,
                    PackageManager.PackageInfoFlags.of(0)
                )
            } else {
                @Suppress("DEPRECATION")
                appContext.packageManager.getPackageInfo(packageName, 0)
            }
            true
        }.getOrDefault(false)
    }

    private fun requestSpeechAudioFocus() {
        val am = audioManager ?: return
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                    .setAudioAttributes(speechAudioAttributes)
                    .setAcceptsDelayedFocusGain(false)
                    .build()
                focusRequest = req
                am.requestAudioFocus(req)
            } else {
                @Suppress("DEPRECATION")
                am.requestAudioFocus(
                    null,
                    AudioManager.STREAM_MUSIC,
                    AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK
                )
            }
        }
    }

    private fun abandonSpeechAudioFocus() {
        val am = audioManager ?: return
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                focusRequest?.let { am.abandonAudioFocusRequest(it) }
                focusRequest = null
            } else {
                @Suppress("DEPRECATION")
                am.abandonAudioFocus(null)
            }
        }
    }

    private fun clearActivePlaybackState() {
        activeFinalUtteranceId = null
        activeUtteranceGroupIds = emptySet()
        activeSpokenText = null
        activeOnDone = null
        activeOnError = null
        retriedOfflineForCurrentUtterance = false
    }

    private fun stopSpeakingInternal(abandonFocus: Boolean) {
        playbackGeneration.incrementAndGet()
        synchronized(audioTrackLock) {
            val track = activeAudioTrack
            activeAudioTrack = null
            if (track != null) {
                runCatching {
                    if (track.playState == AudioTrack.PLAYSTATE_PLAYING) {
                        track.pause()
                    }
                    track.flush()
                    track.release()
                }
            }
        }
        pendingText = null
        pendingOnError = null
        pendingOnDone = null
        clearActivePlaybackState()
        runCatching { tts?.stop() }
        _isSpeaking.value = false
        if (abandonFocus) {
            abandonSpeechAudioFocus()
        }
    }

    fun stopSpeaking() {
        mainHandler.post {
            stopSpeakingInternal(abandonFocus = true)
        }
    }

    fun isRecognitionAvailable(): Boolean {
        return SpeechRecognizer.isRecognitionAvailable(appContext)
    }

    fun startListening(
        onResult: (String) -> Unit,
        onError: (String) -> Unit,
        silentOnTimeout: Boolean = false,
        onQuietTimeout: (() -> Unit)? = null
    ) {
        mainHandler.post {
            if (!SpeechRecognizer.isRecognitionAvailable(appContext)) {
                onError("Voice recognition service is unavailable on this device.")
                return@post
            }
            stopSpeakingInternal(abandonFocus = true)
            try {
                runCatching { speechRecognizer?.cancel() }
                runCatching { speechRecognizer?.destroy() }
                speechRecognizer = SpeechRecognizer.createSpeechRecognizer(appContext).apply {
                    setRecognitionListener(object : RecognitionListener {
                        override fun onReadyForSpeech(params: Bundle?) {
                            _isListening.value = true
                        }

                        override fun onBeginningOfSpeech() {}
                        override fun onRmsChanged(rmsdB: Float) {}
                        override fun onBufferReceived(buffer: ByteArray?) {}

                        override fun onEndOfSpeech() {
                            _isListening.value = false
                        }

                        override fun onError(error: Int) {
                            _isListening.value = false
                            val isTimeoutOrNoMatch = error == SpeechRecognizer.ERROR_NO_MATCH ||
                                error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT
                            if (silentOnTimeout && (isTimeoutOrNoMatch || error == SpeechRecognizer.ERROR_CLIENT)) {
                                onQuietTimeout?.invoke()
                                return
                            }
                            val msg = when (error) {
                                SpeechRecognizer.ERROR_AUDIO -> "Audio recording error."
                                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Microphone permission is required."
                                SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "Network error during voice input."
                                SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "Voice recognizer व्यस्त है, कृपया एक क्षण बाद बोलें।"
                                SpeechRecognizer.ERROR_NO_MATCH -> "Didn't catch that. Try speaking again."
                                SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "No speech detected."
                                else -> "Voice input error ($error)."
                            }
                            if (error != SpeechRecognizer.ERROR_CLIENT) {
                                onError(msg)
                            }
                        }

                        override fun onResults(results: Bundle?) {
                            _isListening.value = false
                            val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                            val best = matches?.firstOrNull()?.trim().orEmpty()
                            if (best.isNotEmpty()) {
                                onResult(best)
                            } else if (silentOnTimeout) {
                                onQuietTimeout?.invoke()
                            }
                        }

                        override fun onPartialResults(partialResults: Bundle?) {}
                        override fun onEvent(eventType: Int, params: Bundle?) {}
                    })
                }
                val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, "hi-IN")
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "hi-IN")
                    putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
                    putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
                }
                speechRecognizer?.startListening(intent)
                _isListening.value = true
            } catch (e: Exception) {
                _isListening.value = false
                Log.e(TAG, "Failed to start SpeechRecognizer", e)
                onError("Unable to start voice input.")
            }
        }
    }

    fun stopListening() {
        mainHandler.post {
            try {
                speechRecognizer?.stopListening()
                _isListening.value = false
            } catch (_: Exception) {
            }
        }
    }

    fun release() {
        mainHandler.post {
            stopSpeakingInternal(abandonFocus = true)
            runCatching {
                speechRecognizer?.destroy()
                speechRecognizer = null
                tts?.shutdown()
                tts = null
                ttsReady = false
                kokoroEngine.release()
                synthExecutor.shutdownNow()
            }
        }
    }

    private fun splitIntoSpeechSegments(
        text: String,
        nextMaxChars: Int = NEXT_SEGMENT_MAX_CHARS
    ): List<String> {
        if (text.length <= FIRST_SEGMENT_MAX_CHARS) return listOf(text)

        val sentences = text
            .split(Regex("(?<=[।.!?\\n])\\s+"))
            .map { it.trim() }
            .filter { it.isNotEmpty() }

        if (sentences.size <= 1) return listOf(text)

        val segments = mutableListOf<String>()
        val current = StringBuilder()

        for (sentence in sentences) {
            val limit = if (segments.isEmpty()) FIRST_SEGMENT_MAX_CHARS else nextMaxChars
            if (current.isNotEmpty() && current.length + sentence.length + 1 > limit) {
                segments.add(current.toString().trim())
                current.clear()
            }
            if (current.isNotEmpty()) current.append(' ')
            current.append(sentence)
        }
        if (current.isNotEmpty()) {
            segments.add(current.toString().trim())
        }
        return segments
    }

    private fun stripMarkdownForSpeech(raw: String): String {
        val cleaned = raw
            .replace(Regex("\\[([^\\]]+)]\\((https?://[^)]+)\\)"), "$1")
            .replace(Regex("https?://\\S+"), "")
            .replace(Regex("[*_`~#>]+"), " ")
            .replace(Regex("(?m)^\\s*[-•+]\\s+"), "")
            .replace(Regex("\\s+"), " ")
            .trim()
        return if (cleaned.length <= MAX_SPEECH_CHARS) {
            cleaned
        } else {
            val truncated = cleaned.take(MAX_SPEECH_CHARS)
            val lastPause = maxOf(
                truncated.lastIndexOf('।'),
                truncated.lastIndexOf('.'),
                truncated.lastIndexOf('!'),
                truncated.lastIndexOf('?')
            )
            if (lastPause > MAX_SPEECH_CHARS / 2) truncated.substring(0, lastPause + 1) else truncated
        }
    }

    private companion object {
        const val TAG = "NivaVoiceManager"
        const val GOOGLE_TTS_PACKAGE = "com.google.android.tts"
        const val MAX_SPEECH_CHARS = 1_400
        const val FIRST_SEGMENT_MAX_CHARS = 110
        const val NEXT_SEGMENT_MAX_CHARS = 300
    }
}
