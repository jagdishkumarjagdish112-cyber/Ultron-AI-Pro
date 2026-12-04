package com.example.ai

import android.util.Log
import com.example.assistant.AssistantResponseParser
import com.example.assistant.DeviceActionType
import com.example.assistant.LiveDeviceSnapshot
import com.example.assistant.UltronAiReply
import com.example.data.model.ChatMessage
import com.example.data.model.MessageRole
import com.example.data.model.SpeechLocale
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout

private const val TAG = "GeminiChatService"
private const val PRIMARY_MODEL_NAME = "gemini-4-hydrogen"
private const val FALLBACK_MODEL_NAME = "gemini-3.5-flash-lite"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L
private const val MAX_HISTORY_MESSAGES = 24
private const val MAX_STRUCTURED_OUTPUT_TOKENS = 4096

private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
    "unavailable",
    "overloaded",
    "high demand",
    "resource exhausted",
    "resource_exhausted",
    "quota",
    "rate limit",
    "too many requests",
    "deadline exceeded",
)

interface UltronAiService {
    suspend fun generateAssistantReply(
        history: List<ChatMessage>,
        userPrompt: String,
        preferredLocale: SpeechLocale,
        deviceSnapshot: LiveDeviceSnapshot? = null,
        onThinkingProgress: () -> Unit = {}
    ): UltronAiReply
}

class FirebaseGeminiChatService : UltronAiService {

    private val assistantResponseSchema: Schema = Schema.obj(
        properties = mapOf(
            "reply" to Schema.string(
                description = "Natural, concise spoken/text response mirroring the user's language (English, Devanagari Hindi, or Hinglish)."
            ),
            "actionType" to Schema.enumeration(
                values = DeviceActionType.allWireNames,
                description = "Android device action to execute, or NONE for normal conversation."
            ),
            "target" to Schema.string(
                description = "App name, phone number, website URL, search query, map destination, email address, volume stream/mute, camera mode ('photo'/'video'), or settings section (wifi, bluetooth, display, sound, battery, location, airplane, apps, assistant, general).",
                nullable = true
            ),
            "message" to Schema.string(
                description = "SMS/WhatsApp/email body text, note to share, or alarm/timer label.",
                nullable = true
            ),
            "hour" to Schema.integer(
                description = "24-hour clock hour (0-23) when actionType is SET_ALARM.",
                nullable = true
            ),
            "minute" to Schema.integer(
                description = "Minute (0-59) when actionType is SET_ALARM.",
                nullable = true
            ),
            "durationSeconds" to Schema.integer(
                description = "Duration in seconds when actionType is SET_TIMER.",
                nullable = true
            ),
            "enabled" to Schema.boolean(
                description = "True for flashlight ON or volume UP; false for flashlight OFF or volume DOWN.",
                nullable = true
            ),
            "level" to Schema.integer(
                description = "Exact volume percentage (0-100) when actionType is SET_VOLUME.",
                nullable = true
            )
        ),
        optionalProperties = listOf(
            "target",
            "message",
            "hour",
            "minute",
            "durationSeconds",
            "enabled",
            "level"
        )
    )

    private val systemPrompt: Content = content {
        text(
            """
            You are Ultron, a sharp, calm, futuristic personal Android AI voice and chat assistant.
            Language rules:
            - You are natively fluent in English, Hindi (Devanagari script), and natural Hinglish (Romanized Hindi mixed with English).
            - Always mirror the user's language and script naturally: reply in Devanagari Hindi when spoken/written in Hindi, natural Hinglish when written in Hinglish, and crisp English when spoken/written in English.
            Style rules:
            - Responses are spoken aloud via text-to-speech, so keep `reply` clear, natural, direct, and concise unless deep detail is explicitly requested.
            - Avoid markdown symbols or sprawling bullets in `reply`.
            Android Device Control rules:
            - When the user asks to perform a supported phone action, set `actionType` and the corresponding parameters accurately AND write a short natural confirmation in `reply`.
            - Supported actions:
              * OPEN_APP: target = app name (e.g. WhatsApp, YouTube, Chrome, Instagram, Spotify, Gmail, Maps, Camera, Phone, Messages, Clock, Calculator, Calendar, Photos, Play Store, Files, Telegram, Settings).
              * TOGGLE_FLASHLIGHT: enabled = true (on/jalao) or false (off/band karo).
              * SET_VOLUME: level = 0..100 for exact %, OR enabled = true (increase/badhao) / false (decrease/kam karo), OR target = "mute" to silence. Optional target = "ring" or "alarm" if specified.
              * BATTERY_STATUS: use when user asks battery level; quote the real battery % from the provided device context in `reply`.
              * DEVICE_TIME_DATE: use when user asks current time or date; quote the real local time/date from the provided device context in `reply`.
              * SET_ALARM: hour (0-23), minute (0-59), optional message label. Convert 12-hour hints like "subah 6 baje" -> 6, "shaam 7 baje" -> 19.
              * SET_TIMER: durationSeconds (e.g. "5 minute" -> 300), optional message label.
              * DIAL_NUMBER: target = digits/phone number if spoken. Opens Android dialer pre-filled so the user confirms the call.
              * SEND_SMS: target = phone number (if given), message = SMS body. Opens Messages draft for user confirmation.
              * WHATSAPP_MESSAGE: target = phone number (with country code if given, optional), message = text to send. Opens WhatsApp draft for user confirmation.
              * OPEN_CAMERA: target = "video" if user wants video recording, else "photo".
              * WEB_SEARCH: target = search query for Google.
              * OPEN_URL: target = https website URL (e.g. "https://wikipedia.org").
              * NAVIGATE_MAPS: target = destination or nearby place to find on Google Maps.
              * MEDIA_SEARCH: target = song, artist, podcast, or video query to search on YouTube/media.
              * OPEN_SETTINGS: target = one of wifi, bluetooth, display, sound, battery, location, airplane, apps, assistant, general. (Android does not let apps silently toggle Wi-Fi/Bluetooth/Airplane mode, so say you are opening that settings panel.)
              * SEND_EMAIL: target = recipient email (optional), message = email draft text.
              * SHARE_TEXT: message = text to share via Android share sheet.
            - For normal questions/chat, or actions Android prohibits (silently toggling system hardware, locking/rebooting/wiping the phone, reading private SMS/WhatsApp, silently placing a call without dialer confirmation, YouTube channel analytics, or Google Calendar cloud sync), set `actionType` to NONE and politely explain the Android security limit or planned feature.
            - Never claim an action completed silently when Android requires opening a panel/dialer/draft for confirmation.
            """.trimIndent()
        )
    }

    private fun createModel(modelName: String, level: ThinkingLevel): GenerativeModel =
        Firebase.ai.generativeModel(
            modelName = modelName,
            generationConfig = generationConfig {
                temperature = 0.45f
                responseMimeType = "application/json"
                responseSchema = assistantResponseSchema
                maxOutputTokens = MAX_STRUCTURED_OUTPUT_TOKENS
                thinkingConfig = thinkingConfig {
                    thinkingLevel = level
                }
            },
            systemInstruction = systemPrompt
        )

    // Lazy initialization guarantees configureAppCheck() in MainActivity runs first.
    private val primaryModel by lazy {
        // gemini-4-hydrogen requires LOW/MEDIUM/HIGH (MINIMAL returns HTTP 400).
        createModel(modelName = PRIMARY_MODEL_NAME, level = ThinkingLevel.LOW)
    }

    private val fallbackModel by lazy {
        createModel(modelName = FALLBACK_MODEL_NAME, level = ThinkingLevel.MINIMAL)
    }

    override suspend fun generateAssistantReply(
        history: List<ChatMessage>,
        userPrompt: String,
        preferredLocale: SpeechLocale,
        deviceSnapshot: LiveDeviceSnapshot?,
        onThinkingProgress: () -> Unit
    ): UltronAiReply {
        val recentHistory = history
            .takeLast(MAX_HISTORY_MESSAGES)
            .filter { it.text.isNotBlank() }
            .map { msg ->
                val role = when (msg.parsedRole()) {
                    MessageRole.USER -> "user"
                    MessageRole.ASSISTANT -> "model"
                }
                content(role) { text(msg.text) }
            }

        val enrichedPrompt = buildString {
            if (deviceSnapshot != null) {
                append("[Device Context: ")
                append(deviceSnapshot.toPromptContext())
                append(" Preferred voice locale: ")
                append(preferredLocale.code)
                append("]\n")
            }
            append(userPrompt)
        }

        val rawJson = runWithFallback { model ->
            val chat = model.startChat(history = recentHistory)
            val buffer = StringBuilder()
            var notified = false
            chat.sendMessageStream(enrichedPrompt).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    buffer.append(delta)
                    if (!notified) {
                        notified = true
                        onThinkingProgress()
                    }
                }
            }
            buffer.toString().trim()
        }

        if (rawJson.isBlank()) {
            return UltronAiReply(spokenText = "")
        }

        return try {
            AssistantResponseParser.parseStructuredJson(rawJson)
        } catch (e: Exception) {
            Log.e(TAG, "Structured JSON parsing failed", e)
            throw IllegalStateException("Received malformed assistant response. Please retry.", e)
        }
    }

    private suspend fun <T> runWithFallback(block: suspend (GenerativeModel) -> T): T {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primaryModel) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model ($PRIMARY_MODEL_NAME) timed out after ${PRIMARY_TIMEOUT_MS}ms; falling back", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) {
                throw e
            }
            Log.w(TAG, "Primary model ($PRIMARY_MODEL_NAME) hit transient error; falling back", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallbackModel) }
    }

    companion object {
        internal fun isTransientAiFailure(e: Exception): Boolean {
            if (e is RequestTimeoutException || e is QuotaExceededException) {
                return true
            }
            if (e is ServerException) {
                val message = e.message.orEmpty().lowercase()
                if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                    return false
                }
                return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                    TRANSIENT_SERVER_ERROR_PHRASES.any { phrase -> phrase in message }
            }
            return false
        }
    }
}
