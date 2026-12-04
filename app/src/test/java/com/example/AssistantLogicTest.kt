package com.example

import com.example.assistant.AssistantResponseParser
import com.example.assistant.DeviceActionType
import com.example.assistant.WakeWordDetector
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AssistantLogicTest {

    @Test
    fun `wake word detector matches wake-only English and Hindi phrases`() {
        val en = WakeWordDetector.detect("Hello Ultron")
        assertTrue(en.detected)
        assertEquals("hello ultron", en.wakePhrase)
        assertEquals("", en.trailingCommand)

        val hi = WakeWordDetector.detect("अल्ट्रॉन")
        assertTrue(hi.detected)
        assertEquals("अल्ट्रॉन", hi.wakePhrase)
        assertEquals("", hi.trailingCommand)
    }

    @Test
    fun `wake word detector extracts trailing one-shot commands in Hinglish and Hindi`() {
        val hinglish = WakeWordDetector.detect("Hey Ultron, flashlight on karo")
        assertTrue(hinglish.detected)
        assertEquals("hey ultron", hinglish.wakePhrase)
        assertEquals("flashlight on karo", hinglish.trailingCommand)

        val hindi = WakeWordDetector.detect("हेलो अल्ट्रॉन 5 मिनट का टाइमर लगाओ")
        assertTrue(hindi.detected)
        assertEquals("हेलो अल्ट्रॉन", hindi.wakePhrase)
        assertEquals("5 मिनट का टाइमर लगाओ", hindi.trailingCommand)
    }

    @Test
    fun `wake word detector ignores non-matching sentences and partial word overlaps`() {
        assertFalse(WakeWordDetector.detect("Please turn off the lights").detected)
        assertFalse(WakeWordDetector.detect("My pultronic speaker is charging").detected)
        assertFalse(WakeWordDetector.detect("   ").detected)
        assertFalse(WakeWordDetector.detect(null).detected)
    }

    @Test
    fun `response parser decodes structured action JSON and nullable fields`() {
        val raw = """
            {
              "reply": "Setting an alarm for 6:30 AM.",
              "actionType": "SET_ALARM",
              "target": "Morning workout",
              "message": null,
              "hour": 6,
              "minute": 30,
              "durationSeconds": null,
              "enabled": true,
              "level": null
            }
        """.trimIndent()

        val parsed = AssistantResponseParser.parseStructuredJson(raw)
        assertEquals("Setting an alarm for 6:30 AM.", parsed.spokenText)
        assertNotNull(parsed.action)
        assertEquals(DeviceActionType.SET_ALARM, parsed.action!!.type)
        assertEquals("Morning workout", parsed.action!!.target)
        assertNull(parsed.action!!.message)
        assertEquals(6, parsed.action!!.hour)
        assertEquals(30, parsed.action!!.minute)
        assertNull(parsed.action!!.durationSeconds)
        assertEquals(true, parsed.action!!.enabled)
        assertNull(parsed.action!!.level)
    }

    @Test
    fun `response parser maps NONE or unknown actionType to null action`() {
        val noneReply = AssistantResponseParser.parseStructuredJson(
            """{"reply":"Namaste!","actionType":"NONE"}"""
        )
        assertEquals("Namaste!", noneReply.spokenText)
        assertNull(noneReply.action)

        val unknownReply = AssistantResponseParser.parseStructuredJson(
            """{"reply":"Checking now.","actionType":"UNKNOWN_FUTURE_ACTION"}"""
        )
        assertEquals("Checking now.", unknownReply.spokenText)
        assertNull(unknownReply.action)
    }

    @Test
    fun `normalizeSafeWebUrl permits https and bare domains while blocking dangerous schemes`() {
        assertEquals("https://example.com", AssistantResponseParser.normalizeSafeWebUrl("https://example.com"))
        assertEquals("http://example.com/path", AssistantResponseParser.normalizeSafeWebUrl("http://example.com/path"))
        assertEquals("https://youtube.com", AssistantResponseParser.normalizeSafeWebUrl("youtube.com"))

        assertNull(AssistantResponseParser.normalizeSafeWebUrl("javascript:alert(1)"))
        assertNull(AssistantResponseParser.normalizeSafeWebUrl("file:///etc/passwd"))
        assertNull(AssistantResponseParser.normalizeSafeWebUrl("intent://scan/#Intent;end"))
        assertNull(AssistantResponseParser.normalizeSafeWebUrl("content://com.example/secret"))
        assertNull(AssistantResponseParser.normalizeSafeWebUrl("data:text/html,<h1>x</h1>"))
        assertNull(AssistantResponseParser.normalizeSafeWebUrl("not a url"))
    }

    @Test
    fun `sanitizePhoneNumber preserves leading plus and strips formatting characters`() {
        assertEquals("+919876543210", AssistantResponseParser.sanitizePhoneNumber("+91 98765-43210"))
        assertEquals("1234567890", AssistantResponseParser.sanitizePhoneNumber("(123) 456+7890"))
        assertEquals("", AssistantResponseParser.sanitizePhoneNumber("   "))
    }
}
