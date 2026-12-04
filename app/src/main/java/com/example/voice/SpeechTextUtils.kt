package com.example.voice

import java.security.MessageDigest

object SpeechTextUtils {
    // Official ElevenLabs default pre-made multilingual voice (George) for eleven_multilingual_v2.
    const val DEFAULT_ELEVENLABS_VOICE_ID = "JBFqnCBsd6RMkjVDRZzb"

    private val CODE_BLOCK_REGEX = Regex("```[\\s\\S]*?```")
    private val INLINE_CODE_REGEX = Regex("`([^`]+)`")
    private val MARKDOWN_LINK_REGEX = Regex("\\[([^\\]]+)]\\([^)]+\\)")
    private val HEADING_REGEX = Regex("(?m)^#{1,6}\\s+")
    private val BULLET_REGEX = Regex("(?m)^\\s*[-*•+]\\s+")
    private val EMPHASIS_REGEX = Regex("(\\*\\*|__|\\*|_|~~)")
    private val MULTI_SPACE_REGEX = Regex("\\s+")

    private const val MAX_TTS_CHARACTERS = 2400

    private val PLACEHOLDER_PREFIXES = listOf(
        "YOUR_",
        "MY_",
        "REPLACE_",
        "ENTER_",
        "INSERT_",
        "PLACEHOLDER"
    )

    fun cleanSecretValue(raw: String?): String {
        val trimmed = raw?.trim().orEmpty()
        return if (trimmed.length >= 2 &&
            ((trimmed.startsWith('"') && trimmed.endsWith('"')) ||
                (trimmed.startsWith('\'') && trimmed.endsWith('\'')))
        ) {
            trimmed.substring(1, trimmed.length - 1).trim()
        } else {
            trimmed
        }
    }

    fun hasValidElevenLabsApiKey(apiKey: String?): Boolean {
        val key = cleanSecretValue(apiKey)
        if (key.length < 8) return false
        val upperKey = key.uppercase()
        if (PLACEHOLDER_PREFIXES.any { upperKey.startsWith(it) }) return false
        return !upperKey.contains("ELEVENLABS_API_KEY")
    }

    fun resolveElevenLabsVoiceId(voiceId: String?): String {
        val cleaned = cleanSecretValue(voiceId)
        if (cleaned.length < 4) return DEFAULT_ELEVENLABS_VOICE_ID
        val upper = cleaned.uppercase()
        if (PLACEHOLDER_PREFIXES.any { upper.startsWith(it) } ||
            upper.contains("ELEVENLABS_VOICE_ID")
        ) {
            return DEFAULT_ELEVENLABS_VOICE_ID
        }
        return cleaned
    }

    fun hasValidElevenLabsConfig(apiKey: String?, voiceId: String? = null): Boolean =
        hasValidElevenLabsApiKey(apiKey) && resolveElevenLabsVoiceId(voiceId).isNotBlank()

    fun sanitizeForSpeech(raw: String): String {
        if (raw.isBlank()) return ""
        val cleaned = raw
            .replace(CODE_BLOCK_REGEX, " code snippet omitted. ")
            .replace(MARKDOWN_LINK_REGEX, "$1")
            .replace(INLINE_CODE_REGEX, "$1")
            .replace(HEADING_REGEX, "")
            .replace(BULLET_REGEX, "")
            .replace(EMPHASIS_REGEX, "")
            .replace(MULTI_SPACE_REGEX, " ")
            .trim()
        return if (cleaned.length > MAX_TTS_CHARACTERS) {
            cleaned.take(MAX_TTS_CHARACTERS).substringBeforeLast(' ', cleaned.take(MAX_TTS_CHARACTERS))
        } else {
            cleaned
        }
    }

    fun containsDevanagari(text: String): Boolean =
        text.any { ch -> ch in '\u0900'..'\u097F' }

    fun buildConversationTitle(prompt: String): String {
        val collapsed = prompt.replace(MULTI_SPACE_REGEX, " ").trim()
        if (collapsed.isEmpty()) return "New Conversation"
        return if (collapsed.length <= 52) {
            collapsed
        } else {
            val cut = collapsed.take(52)
            val wordBoundary = cut.lastIndexOf(' ')
            val base = if (wordBoundary > 20) cut.take(wordBoundary) else cut
            "$base…"
        }
    }

    fun buildPreview(text: String): String {
        val collapsed = text.replace(MULTI_SPACE_REGEX, " ").trim()
        if (collapsed.length <= 120) return collapsed
        return "${collapsed.take(119).trimEnd()}…"
    }

    fun cacheKeyFor(voiceId: String, text: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest("$voiceId|$text".toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }.take(32)
    }

    fun normalizeRmsDb(rmsdB: Float): Float {
        // Android SpeechRecognizer typically reports roughly -2 dB (silence) to 10+ dB (loud speech).
        val clamped = rmsdB.coerceIn(-2f, 12f)
        return ((clamped + 2f) / 14f).coerceIn(0f, 1f)
    }
}
