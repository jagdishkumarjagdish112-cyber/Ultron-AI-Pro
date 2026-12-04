package com.example.voice

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import com.example.BuildConfig
import com.example.data.model.SpeechLocale
import com.example.data.model.VoiceEngineStatus
import com.example.data.model.VoicePlaybackState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import java.util.UUID
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

private const val TAG = "VoiceOutputController"
private const val MAX_CACHE_FILES = 20

interface VoiceOutputController {
    val playbackState: StateFlow<VoicePlaybackState>
    val engineStatus: StateFlow<VoiceEngineStatus>
    fun speak(text: String, messageId: String?, preferredLocale: SpeechLocale)
    fun stop()
    fun setMuted(muted: Boolean)
    fun release()
}

class AndroidVoiceOutputController(
    context: Context,
    rawApiKey: String = BuildConfig.ELEVENLABS_API_KEY,
    rawVoiceId: String = BuildConfig.ELEVENLABS_VOICE_ID,
    private val elevenLabsApi: ElevenLabsApi = ElevenLabsApi.create()
) : VoiceOutputController {

    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val cacheDir = File(appContext.cacheDir, "ultron_tts").apply { mkdirs() }

    private val apiKey: String = SpeechTextUtils.cleanSecretValue(rawApiKey)
    @Volatile
    private var activeVoiceId: String = SpeechTextUtils.resolveElevenLabsVoiceId(rawVoiceId)
    private val elevenLabsConfigured: Boolean = SpeechTextUtils.hasValidElevenLabsApiKey(apiKey)

    private var isMuted = false
    private var lastNonMutedStatus: VoiceEngineStatus = if (elevenLabsConfigured) {
        VoiceEngineStatus.ElevenLabsActive
    } else {
        VoiceEngineStatus.FallbackDeviceTts(
            reason = "ELEVENLABS_API_KEY not configured",
            keysMissing = true
        )
    }

    private val _playbackState = MutableStateFlow(VoicePlaybackState())
    override val playbackState: StateFlow<VoicePlaybackState> = _playbackState.asStateFlow()

    private val _engineStatus = MutableStateFlow(lastNonMutedStatus)
    override val engineStatus: StateFlow<VoiceEngineStatus> = _engineStatus.asStateFlow()

    private var mediaPlayer: MediaPlayer? = null
    private var speakJob: Job? = null
    private var pulseJob: Job? = null

    private var deviceTts: TextToSpeech? = null
    private var ttsReady = false
    private var pendingDeviceSpeak: Triple<String, String?, SpeechLocale>? = null

    init {
        initDeviceTts()
    }

    private fun initDeviceTts() {
        try {
            deviceTts = TextToSpeech(appContext) { status ->
                if (status == TextToSpeech.SUCCESS) {
                    ttsReady = true
                    deviceTts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                        override fun onStart(utteranceId: String?) {
                            scope.launch {
                                val activeId = _playbackState.value.activeMessageId
                                startPulseEnvelope(activeId)
                            }
                        }

                        override fun onDone(utteranceId: String?) {
                            scope.launch { finishPlayback() }
                        }

                        @Deprecated("Deprecated in Java")
                        override fun onError(utteranceId: String?) {
                            scope.launch { finishPlayback() }
                        }

                        override fun onError(utteranceId: String?, errorCode: Int) {
                            scope.launch { finishPlayback() }
                        }
                    })
                    val queued = pendingDeviceSpeak
                    pendingDeviceSpeak = null
                    if (queued != null && !isMuted) {
                        speakWithDeviceTts(queued.first, queued.second, queued.third)
                    }
                } else {
                    Log.w(TAG, "Android TextToSpeech failed to initialize (status=$status)")
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Android TextToSpeech unavailable", e)
        }
    }

    override fun setMuted(muted: Boolean) {
        isMuted = muted
        if (muted) {
            stop()
            _engineStatus.value = VoiceEngineStatus.Muted
        } else {
            _engineStatus.value = lastNonMutedStatus
        }
    }

    override fun speak(text: String, messageId: String?, preferredLocale: SpeechLocale) {
        val cleaned = SpeechTextUtils.sanitizeForSpeech(text)
        if (cleaned.isEmpty()) return

        stopInternal()

        if (!elevenLabsConfigured) {
            lastNonMutedStatus = VoiceEngineStatus.FallbackDeviceTts(
                reason = "ELEVENLABS_API_KEY not configured",
                keysMissing = true
            )
            if (!isMuted) _engineStatus.value = lastNonMutedStatus
            speakWithDeviceTts(cleaned, messageId, preferredLocale)
            return
        }

        speakJob = scope.launch {
            _playbackState.value = VoicePlaybackState(
                speaking = false,
                synthesizing = true,
                amplitude = 0.2f,
                activeMessageId = messageId
            )

            try {
                val audioFile = fetchOrGetCachedElevenLabsAudio(cleaned)
                lastNonMutedStatus = VoiceEngineStatus.ElevenLabsActive
                if (!isMuted) _engineStatus.value = lastNonMutedStatus
                playAudioFile(audioFile, messageId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "ElevenLabs synthesis failed; falling back to device TTS: ${e.message}")
                lastNonMutedStatus = VoiceEngineStatus.FallbackDeviceTts(
                    reason = e.message ?: "ElevenLabs unavailable",
                    keysMissing = false
                )
                if (!isMuted) _engineStatus.value = lastNonMutedStatus
                speakWithDeviceTts(cleaned, messageId, preferredLocale)
            }
        }
    }

    private suspend fun fetchOrGetCachedElevenLabsAudio(text: String): File =
        withContext(Dispatchers.IO) {
            var currentVoice = activeVoiceId
            val cached = cacheFileFor(currentVoice, text)
            if (cached.exists() && cached.length() > 256L) {
                cached.setLastModified(System.currentTimeMillis())
                return@withContext cached
            }

            var response = elevenLabsApi.synthesizeSpeech(
                voiceId = currentVoice,
                apiKey = apiKey,
                request = ElevenLabsTtsRequest(text = text)
            )

            // If configured/default voice ID isn't accessible on this account (404), resolve first account voice once.
            if (response.code() == 404) {
                response.errorBody()?.close()
                val discoveredVoice = discoverFallbackVoiceId(excludeVoiceId = currentVoice)
                if (discoveredVoice != null) {
                    activeVoiceId = discoveredVoice
                    currentVoice = discoveredVoice
                    val altCached = cacheFileFor(currentVoice, text)
                    if (altCached.exists() && altCached.length() > 256L) {
                        altCached.setLastModified(System.currentTimeMillis())
                        return@withContext altCached
                    }
                    response = elevenLabsApi.synthesizeSpeech(
                        voiceId = currentVoice,
                        apiKey = apiKey,
                        request = ElevenLabsTtsRequest(text = text)
                    )
                }
            }

            if (!response.isSuccessful) {
                val code = response.code()
                response.errorBody()?.close()
                throw IllegalStateException(formatHttpFailureReason(code))
            }

            val body = response.body() ?: throw IllegalStateException("Empty audio response")
            val targetFile = cacheFileFor(currentVoice, text)
            val tempFile = File(cacheDir, "${targetFile.nameWithoutExtension}.tmp")
            body.byteStream().use { input ->
                tempFile.outputStream().use { output ->
                    input.copyTo(output)
                }
            }
            if (tempFile.length() == 0L) {
                tempFile.delete()
                throw IllegalStateException("Empty MP3 payload")
            }
            if (!tempFile.renameTo(targetFile)) {
                tempFile.copyTo(targetFile, overwrite = true)
                tempFile.delete()
            }
            pruneCache()
            targetFile
        }

    private suspend fun discoverFallbackVoiceId(excludeVoiceId: String): String? = try {
        val voicesResp = elevenLabsApi.listVoices(apiKey = apiKey)
        if (!voicesResp.isSuccessful) {
            null
        } else {
            val voices = voicesResp.body()?.voices.orEmpty()
            voices.firstOrNull { it.voiceId.isNotBlank() && it.voiceId != excludeVoiceId }?.voiceId
                ?: voices.firstOrNull { it.voiceId.isNotBlank() }?.voiceId
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w(TAG, "Unable to query fallback ElevenLabs voices: ${e.message}")
        null
    }

    private fun formatHttpFailureReason(code: Int): String = when (code) {
        401 -> "HTTP 401 (check ELEVENLABS_API_KEY)"
        402 -> "HTTP 402 (voice/plan limit reached)"
        403 -> "HTTP 403 (key missing TTS permission)"
        404 -> "HTTP 404 (voice ID not found)"
        429 -> "HTTP 429 (quota or rate limit reached)"
        else -> "HTTP $code"
    }

    private fun cacheFileFor(voiceId: String, text: String): File {
        val key = SpeechTextUtils.cacheKeyFor(voiceId, text)
        return File(cacheDir, "$key.mp3")
    }

    private fun pruneCache() {
        val files = cacheDir.listFiles { f -> f.isFile && f.extension == "mp3" } ?: return
        if (files.size <= MAX_CACHE_FILES) return
        files.sortedBy { it.lastModified() }
            .take(files.size - MAX_CACHE_FILES)
            .forEach { it.delete() }
    }

    private fun playAudioFile(file: File, messageId: String?) {
        releaseMediaPlayer()
        val player = MediaPlayer().apply {
            setAudioAttributes(
                AudioAttributes.Builder()
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .setUsage(AudioAttributes.USAGE_ASSISTANT)
                    .build()
            )
            setDataSource(file.absolutePath)
            setOnPreparedListener { mp ->
                mp.start()
                startPulseEnvelope(messageId)
            }
            setOnCompletionListener {
                scope.launch { finishPlayback() }
            }
            setOnErrorListener { _, what, extra ->
                Log.e(TAG, "MediaPlayer playback error (what=$what, extra=$extra)")
                scope.launch { finishPlayback() }
                true
            }
            prepareAsync()
        }
        mediaPlayer = player
    }

    private fun speakWithDeviceTts(text: String, messageId: String?, preferredLocale: SpeechLocale) {
        val engine = deviceTts
        if (engine == null || !ttsReady) {
            pendingDeviceSpeak = Triple(text, messageId, preferredLocale)
            return
        }
        val targetLocale = if (SpeechTextUtils.containsDevanagari(text) || preferredLocale == SpeechLocale.HINDI_IN) {
            Locale.forLanguageTag("hi-IN")
        } else {
            Locale.forLanguageTag("en-IN")
        }
        val availability = engine.setLanguage(targetLocale)
        if (availability == TextToSpeech.LANG_MISSING_DATA || availability == TextToSpeech.LANG_NOT_SUPPORTED) {
            engine.setLanguage(Locale.US)
        }
        engine.setPitch(0.92f)
        engine.setSpeechRate(1.02f)

        _playbackState.value = VoicePlaybackState(
            speaking = true,
            synthesizing = false,
            amplitude = 0.45f,
            activeMessageId = messageId
        )
        startPulseEnvelope(messageId)
        val utteranceId = UUID.randomUUID().toString()
        engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, utteranceId)
    }

    private fun startPulseEnvelope(messageId: String?) {
        pulseJob?.cancel()
        pulseJob = scope.launch {
            var phase = 0.0
            while (isActive) {
                // Multi-harmonic organic speech cadence pulse
                val primary = abs(sin(phase))
                val secondary = abs(sin(phase * 2.3 + 0.8)) * 0.45
                val micro = abs(sin(phase * 4.7 + 1.9)) * 0.2
                val amp = (0.28 + (primary * 0.42 + secondary * 0.22 + micro * 0.12))
                    .toFloat()
                    .coerceIn(0.22f, 1.0f)
                _playbackState.value = VoicePlaybackState(
                    speaking = true,
                    synthesizing = false,
                    amplitude = amp,
                    activeMessageId = messageId
                )
                phase += PI / 10.0
                delay(45L)
            }
        }
    }

    private fun finishPlayback() {
        pulseJob?.cancel()
        pulseJob = null
        releaseMediaPlayer()
        _playbackState.value = VoicePlaybackState()
    }

    private fun stopInternal() {
        speakJob?.cancel()
        speakJob = null
        pulseJob?.cancel()
        pulseJob = null
        pendingDeviceSpeak = null
        releaseMediaPlayer()
        try {
            deviceTts?.stop()
        } catch (_: Exception) {
        }
        _playbackState.value = VoicePlaybackState()
    }

    override fun stop() {
        stopInternal()
    }

    private fun releaseMediaPlayer() {
        mediaPlayer?.let { mp ->
            try {
                if (mp.isPlaying) mp.stop()
            } catch (_: Exception) {
            }
            try {
                mp.release()
            } catch (_: Exception) {
            }
        }
        mediaPlayer = null
    }

    override fun release() {
        stopInternal()
        try {
            deviceTts?.shutdown()
        } catch (_: Exception) {
        }
        deviceTts = null
        scope.cancel()
    }
}
