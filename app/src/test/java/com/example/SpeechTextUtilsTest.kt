package com.example

import com.example.data.model.ChatStorageBounds
import com.example.voice.SpeechTextUtils
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeechTextUtilsTest {

    @Test
    fun `hasValidElevenLabsApiKey rejects placeholders and blank values`() {
        assertFalse(SpeechTextUtils.hasValidElevenLabsApiKey(""))
        assertFalse(SpeechTextUtils.hasValidElevenLabsApiKey("YOUR_ELEVENLABS_API_KEY"))
        assertFalse(SpeechTextUtils.hasValidElevenLabsApiKey("MY_ELEVENLABS_KEY"))
        assertFalse(SpeechTextUtils.hasValidElevenLabsApiKey("short"))
        assertFalse(SpeechTextUtils.hasValidElevenLabsConfig("YOUR_ELEVENLABS_API_KEY", "JBFqnCBsd6RMkjVDRZzb"))
    }

    @Test
    fun `hasValidElevenLabsConfig activates with API key alone and strips quotes`() {
        assertTrue(
            SpeechTextUtils.hasValidElevenLabsConfig(
                "sk_live_9876543210abcdef",
                "YOUR_ELEVENLABS_VOICE_ID"
            )
        )
        assertTrue(
            SpeechTextUtils.hasValidElevenLabsConfig(
                "\"sk_live_9876543210abcdef\"",
                ""
            )
        )
        assertEquals(
            "sk_live_9876543210abcdef",
            SpeechTextUtils.cleanSecretValue("  'sk_live_9876543210abcdef'  ")
        )
    }

    @Test
    fun `resolveElevenLabsVoiceId falls back to default voice for placeholders and keeps custom ids`() {
        assertEquals(
            SpeechTextUtils.DEFAULT_ELEVENLABS_VOICE_ID,
            SpeechTextUtils.resolveElevenLabsVoiceId("")
        )
        assertEquals(
            SpeechTextUtils.DEFAULT_ELEVENLABS_VOICE_ID,
            SpeechTextUtils.resolveElevenLabsVoiceId("YOUR_ELEVENLABS_VOICE_ID")
        )
        assertEquals(
            SpeechTextUtils.DEFAULT_ELEVENLABS_VOICE_ID,
            SpeechTextUtils.resolveElevenLabsVoiceId("MY_VOICE_ID")
        )
        assertEquals(
            "21m00Tcm4TlvDq8ikWAM",
            SpeechTextUtils.resolveElevenLabsVoiceId(" \"21m00Tcm4TlvDq8ikWAM\" ")
        )
    }

    @Test
    fun `sanitizeForSpeech strips markdown noise and preserves bilingual text`() {
        val input = """
            ## Daily Focus
            **Namaste!** Check [your guide](https://example.com) and run `gradle test`.
            - नमस्ते अल्ट्रॉन
            ```kotlin
            val x = 1
            ```
        """.trimIndent()

        val result = SpeechTextUtils.sanitizeForSpeech(input)
        assertFalse(result.contains("**"))
        assertFalse(result.contains("##"))
        assertFalse(result.contains("https://"))
        assertFalse(result.contains("```"))
        assertTrue(result.contains("Daily Focus"))
        assertTrue(result.contains("Namaste!"))
        assertTrue(result.contains("your guide"))
        assertTrue(result.contains("नमस्ते अल्ट्रॉन"))
    }

    @Test
    fun `containsDevanagari accurately differentiates Hindi and English`() {
        assertTrue(SpeechTextUtils.containsDevanagari("नमस्ते, आज मौसम कैसा है?"))
        assertTrue(SpeechTextUtils.containsDevanagari("Hello दोस्त!"))
        assertFalse(SpeechTextUtils.containsDevanagari("Hello Ultron, mera plan banao."))
    }

    @Test
    fun `conversation title and preview stay within storage bounds`() {
        val longPrompt = "A very long bilingual query ".repeat(30)
        val title = SpeechTextUtils.buildConversationTitle(longPrompt)
        val preview = SpeechTextUtils.buildPreview(longPrompt)

        assertTrue(title.isNotEmpty())
        assertTrue(title.length <= ChatStorageBounds.MAX_TITLE_LENGTH)
        assertTrue(preview.length <= ChatStorageBounds.MAX_PREVIEW_LENGTH)
        assertEquals("New Conversation", SpeechTextUtils.buildConversationTitle("   "))
    }

    @Test
    fun `normalizeRmsDb clamps smoothly into 0 to 1 range`() {
        assertEquals(0f, SpeechTextUtils.normalizeRmsDb(-5f), 0.001f)
        assertEquals(0f, SpeechTextUtils.normalizeRmsDb(-2f), 0.001f)
        assertEquals(0.5f, SpeechTextUtils.normalizeRmsDb(5f), 0.001f)
        assertEquals(1f, SpeechTextUtils.normalizeRmsDb(12f), 0.001f)
        assertEquals(1f, SpeechTextUtils.normalizeRmsDb(25f), 0.001f)
    }
}
