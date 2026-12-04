package com.example.voice

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log
import com.example.R
import com.example.data.model.SpeechLocale

private const val TAG = "VoiceInputController"

data class VoiceInputCallbacks(
    val onReady: () -> Unit,
    val onRmsLevel: (Float) -> Unit,
    val onPartialResult: (String) -> Unit,
    val onFinalResult: (String) -> Unit,
    val onError: (String) -> Unit,
    val onEnded: () -> Unit
)

class AndroidVoiceInputController(
    context: Context
) {
    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private var speechRecognizer: SpeechRecognizer? = null
    private var activeCallbacks: VoiceInputCallbacks? = null
    private var lastPartialText: String = ""
    private var wasCancelled = false
    private var deliveredFinal = false

    fun isAvailable(): Boolean = SpeechRecognizer.isRecognitionAvailable(appContext)

    fun startListening(locale: SpeechLocale, callbacks: VoiceInputCallbacks) {
        mainHandler.post {
            if (!isAvailable()) {
                callbacks.onError(appContext.getString(R.string.speech_unavailable))
                callbacks.onEnded()
                return@post
            }

            destroyRecognizerInternal()
            activeCallbacks = callbacks
            lastPartialText = ""
            wasCancelled = false
            deliveredFinal = false

            try {
                val recognizer = SpeechRecognizer.createSpeechRecognizer(appContext)
                recognizer.setRecognitionListener(object : RecognitionListener {
                    override fun onReadyForSpeech(params: Bundle?) {
                        if (!wasCancelled) activeCallbacks?.onReady()
                    }

                    override fun onBeginningOfSpeech() = Unit

                    override fun onRmsChanged(rmsdB: Float) {
                        if (!wasCancelled) {
                            activeCallbacks?.onRmsLevel(SpeechTextUtils.normalizeRmsDb(rmsdB))
                        }
                    }

                    override fun onBufferReceived(buffer: ByteArray?) = Unit

                    override fun onEndOfSpeech() = Unit

                    override fun onError(error: Int) {
                        if (wasCancelled || deliveredFinal) return
                        // If the user released push-to-talk after we already captured a partial transcript, use it.
                        if (lastPartialText.isNotBlank() &&
                            (error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT)
                        ) {
                            deliveredFinal = true
                            val text = lastPartialText.trim()
                            activeCallbacks?.onFinalResult(text)
                            activeCallbacks?.onEnded()
                            return
                        }
                        if (error == SpeechRecognizer.ERROR_CLIENT) {
                            activeCallbacks?.onEnded()
                            return
                        }
                        val msg = mapSpeechError(error)
                        Log.w(TAG, "SpeechRecognizer error code=$error ($msg)")
                        activeCallbacks?.onError(msg)
                        activeCallbacks?.onEnded()
                    }

                    override fun onResults(results: Bundle?) {
                        if (wasCancelled || deliveredFinal) return
                        val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        val best = matches?.firstOrNull()?.trim().orEmpty()
                        val resolved = best.ifBlank { lastPartialText.trim() }
                        deliveredFinal = true
                        if (resolved.isNotBlank()) {
                            activeCallbacks?.onFinalResult(resolved)
                        } else {
                            activeCallbacks?.onError(appContext.getString(R.string.error_speech_no_match))
                        }
                        activeCallbacks?.onEnded()
                    }

                    override fun onPartialResults(partialResults: Bundle?) {
                        if (wasCancelled) return
                        val matches = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        val text = matches?.firstOrNull()?.trim().orEmpty()
                        if (text.isNotEmpty()) {
                            lastPartialText = text
                            activeCallbacks?.onPartialResult(text)
                        }
                    }

                    override fun onEvent(eventType: Int, params: Bundle?) = Unit
                })

                val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(
                        RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                        RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
                    )
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, locale.code)
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, locale.code)
                    putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                    putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
                }

                speechRecognizer = recognizer
                recognizer.startListening(intent)
            } catch (e: Exception) {
                Log.e(TAG, "Failed to start SpeechRecognizer", e)
                callbacks.onError(e.localizedMessage ?: appContext.getString(R.string.speech_unavailable))
                callbacks.onEnded()
            }
        }
    }

    fun stopListeningAndCommit() {
        mainHandler.post {
            try {
                speechRecognizer?.stopListening()
            } catch (e: Exception) {
                Log.w(TAG, "stopListening error: ${e.message}")
            }
        }
    }

    fun cancelListening() {
        mainHandler.post {
            wasCancelled = true
            lastPartialText = ""
            try {
                speechRecognizer?.cancel()
            } catch (_: Exception) {
            }
            activeCallbacks?.onEnded()
            destroyRecognizerInternal()
        }
    }

    fun release() {
        mainHandler.post {
            wasCancelled = true
            activeCallbacks = null
            destroyRecognizerInternal()
        }
    }

    private fun destroyRecognizerInternal() {
        speechRecognizer?.let { r ->
            try {
                r.cancel()
                r.destroy()
            } catch (_: Exception) {
            }
        }
        speechRecognizer = null
    }

    private fun mapSpeechError(error: Int): String = when (error) {
        SpeechRecognizer.ERROR_NETWORK,
        SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> appContext.getString(R.string.error_speech_network)
        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> appContext.getString(R.string.mic_permission_denied_body)
        SpeechRecognizer.ERROR_NO_MATCH,
        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> appContext.getString(R.string.error_speech_no_match)
        SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "Microphone busy — please wait a moment and try again."
        else -> appContext.getString(R.string.error_speech_no_match)
    }
}
