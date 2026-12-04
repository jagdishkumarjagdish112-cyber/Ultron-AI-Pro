package com.example.data.model

object ChatStorageBounds {
    const val MAX_TITLE_LENGTH = 100
    const val MAX_PREVIEW_LENGTH = 200
    const val MAX_MESSAGE_LENGTH = 16000
}

enum class SpeechLocale(val code: String, val shortLabel: String) {
    ENGLISH_IN("en-IN", "EN"),
    HINDI_IN("hi-IN", "हि");

    companion object {
        fun fromCode(raw: String?): SpeechLocale =
            entries.firstOrNull { it.code == raw } ?: ENGLISH_IN
    }
}

enum class MessageRole(val raw: String) {
    USER("user"),
    ASSISTANT("assistant");

    companion object {
        fun fromRaw(raw: String?): MessageRole =
            entries.firstOrNull { it.raw == raw } ?: ASSISTANT
    }
}

enum class InputMode(val raw: String) {
    TEXT("text"),
    VOICE("voice");

    companion object {
        fun fromRaw(raw: String?): InputMode =
            entries.firstOrNull { it.raw == raw } ?: TEXT
    }
}

data class Conversation(
    val id: String = "",
    val title: String = "",
    val lastMessagePreview: String = "",
    val languageCode: String = SpeechLocale.ENGLISH_IN.code,
    val messageCount: Long = 0L,
    val createdAtMs: Long = System.currentTimeMillis(),
    val updatedAtMs: Long = System.currentTimeMillis()
)

data class ChatMessage(
    val id: String = "",
    val role: String = MessageRole.USER.raw,
    val text: String = "",
    val inputMode: String = InputMode.TEXT.raw,
    val createdAtMs: Long = System.currentTimeMillis(),
    val actionSummary: String = "",
    val actionSucceeded: Boolean? = null
) {
    fun parsedRole(): MessageRole = MessageRole.fromRaw(role)
    fun parsedInputMode(): InputMode = InputMode.fromRaw(inputMode)
}

sealed interface CoreVisualState {
    data object Idle : CoreVisualState
    data class Listening(
        val rmsLevel: Float = 0f,
        val partialTranscript: String = "",
        val pushToTalk: Boolean = true,
        val cancelling: Boolean = false
    ) : CoreVisualState
    data object Thinking : CoreVisualState
    data object Streaming : CoreVisualState
    data class Speaking(
        val amplitude: Float = 0.5f,
        val activeMessageId: String? = null
    ) : CoreVisualState
}

sealed interface VoiceEngineStatus {
    data object ElevenLabsActive : VoiceEngineStatus
    data class FallbackDeviceTts(
        val reason: String,
        val keysMissing: Boolean = false
    ) : VoiceEngineStatus
    data object Muted : VoiceEngineStatus
}

data class VoicePlaybackState(
    val speaking: Boolean = false,
    val synthesizing: Boolean = false,
    val amplitude: Float = 0f,
    val activeMessageId: String? = null
)

sealed interface UiDataState<out T> {
    data object Loading : UiDataState<Nothing>
    data class Success<T>(val data: T) : UiDataState<T>
    data class Error(val message: String) : UiDataState<Nothing>
}
