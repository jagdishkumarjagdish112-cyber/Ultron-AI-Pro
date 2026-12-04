package com.example.assistant

import java.util.Locale

data class WakeDetectionResult(
    val detected: Boolean,
    val wakePhrase: String = "",
    val trailingCommand: String = ""
)

/**
 * Matches bilingual English, Hinglish, and Devanagari Hindi wake phrases for Ultron
 * and extracts any inline one-shot command spoken right after the wake phrase.
 */
object WakeWordDetector {
    // Ordered longest-first so "hello ultron" matches before plain "ultron".
    private val WAKE_PHRASES = listOf(
        "hello ultron",
        "hey ultron",
        "ok ultron",
        "okay ultron",
        "hi ultron",
        "wake up ultron",
        "hello altron",
        "hey altron",
        "ok altron",
        "hello ultra",
        "hey ultra",
        "हेलो अल्ट्रॉन",
        "हैलो अल्ट्रॉन",
        "हे अल्ट्रॉन",
        "हाय अल्ट्रॉन",
        "ओके अल्ट्रॉन",
        "हेलो अल्ट्रान",
        "हैलो अल्ट्रान",
        "हे अल्ट्रान",
        "हेलो अल्ट्रा",
        "ultron",
        "अल्ट्रॉन",
        "अल्ट्रान"
    )

    private val LEADING_PUNCTUATION = charArrayOf(' ', ',', '.', '!', '?', ':', ';', '-', '—', '।')

    fun detect(transcript: String?): WakeDetectionResult {
        val raw = transcript?.trim().orEmpty()
        if (raw.isEmpty()) return WakeDetectionResult(detected = false)

        val normalized = raw
            .replace(Regex("[,!?;:|।]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        val lower = normalized.lowercase(Locale.ROOT)

        for (phrase in WAKE_PHRASES) {
            val matchIndex = findPhraseIndex(lower, phrase)
            if (matchIndex >= 0) {
                val afterIdx = (matchIndex + phrase.length).coerceAtMost(normalized.length)
                val trailing = normalized
                    .substring(afterIdx)
                    .trimStart(*LEADING_PUNCTUATION)
                    .trim()
                return WakeDetectionResult(
                    detected = true,
                    wakePhrase = phrase,
                    trailingCommand = trailing
                )
            }
        }
        return WakeDetectionResult(detected = false)
    }

    private fun findPhraseIndex(haystack: String, needle: String): Int {
        var start = 0
        while (start <= haystack.length - needle.length) {
            val idx = haystack.indexOf(needle, start)
            if (idx < 0) return -1
            val leftOk = idx == 0 || !isWordChar(haystack[idx - 1])
            val end = idx + needle.length
            val rightOk = end == haystack.length || !isWordChar(haystack[end])
            if (leftOk && rightOk) return idx
            start = idx + 1
        }
        return -1
    }

    private fun isWordChar(ch: Char): Boolean {
        if (ch.isLetterOrDigit()) return true
        val type = Character.getType(ch).toByte()
        return type == Character.NON_SPACING_MARK || type == Character.COMBINING_SPACING_MARK
    }
}
