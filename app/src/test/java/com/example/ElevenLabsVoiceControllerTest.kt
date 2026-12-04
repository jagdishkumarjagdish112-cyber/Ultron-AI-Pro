package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.model.SpeechLocale
import com.example.data.model.VoiceEngineStatus
import com.example.voice.AndroidVoiceOutputController
import com.example.voice.ELEVENLABS_MULTILINGUAL_MODEL
import com.example.voice.ELEVENLABS_OUTPUT_FORMAT
import com.example.voice.ElevenLabsApi
import com.example.voice.ElevenLabsTtsRequest
import com.example.voice.ElevenLabsVoiceItem
import com.example.voice.ElevenLabsVoicesResponse
import com.squareup.moshi.Moshi
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import retrofit2.Response

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ElevenLabsVoiceControllerTest {

    @Test
    fun `moshi generated adapter serializes eleven_multilingual_v2 and Hindi-English text`() {
        val moshi = Moshi.Builder().build()
        val adapter = moshi.adapter(ElevenLabsTtsRequest::class.java)
        val json = adapter.toJson(
            ElevenLabsTtsRequest(text = "Hello! नमस्ते अल्ट्रॉन")
        )
        assertTrue(json.contains("\"model_id\":\"eleven_multilingual_v2\""))
        assertTrue(json.contains("\"text\":\"Hello! नमस्ते अल्ट्रॉन\""))
        assertTrue(json.contains("\"stability\":0.5"))
        assertTrue(json.contains("\"similarity_boost\":0.75"))
    }

    @Test
    fun `controller sends custom voiceId, xi-api-key, and eleven_multilingual_v2 for English and Hindi`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val fakeApi = RecordingElevenLabsApi()
        val controller = AndroidVoiceOutputController(
            context = context,
            rawApiKey = "sk_test_fake_key_1234567890",
            rawVoiceId = "CustomVoiceId1234567",
            elevenLabsApi = fakeApi
        )

        try {
            assertEquals(VoiceEngineStatus.ElevenLabsActive, controller.engineStatus.value)

            // English prompt
            controller.speak("All systems are online.", messageId = "m_en", preferredLocale = SpeechLocale.ENGLISH_IN)
            waitForCallCount(fakeApi, expected = 1)

            val enCall = fakeApi.calls[0]
            assertEquals("CustomVoiceId1234567", enCall.voiceId)
            assertEquals("sk_test_fake_key_1234567890", enCall.apiKey)
            assertEquals(ELEVENLABS_OUTPUT_FORMAT, enCall.outputFormat)
            assertEquals(ELEVENLABS_MULTILINGUAL_MODEL, enCall.request.modelId)
            assertEquals("All systems are online.", enCall.request.text)

            // Hindi Devanagari prompt
            controller.speak("नमस्ते! मैं अल्ट्रॉन हूँ।", messageId = "m_hi", preferredLocale = SpeechLocale.HINDI_IN)
            waitForCallCount(fakeApi, expected = 2)

            val hiCall = fakeApi.calls[1]
            assertEquals("CustomVoiceId1234567", hiCall.voiceId)
            assertEquals(ELEVENLABS_MULTILINGUAL_MODEL, hiCall.request.modelId)
            assertEquals("नमस्ते! मैं अल्ट्रॉन हूँ।", hiCall.request.text)
            assertEquals(VoiceEngineStatus.ElevenLabsActive, controller.engineStatus.value)
        } finally {
            controller.release()
        }
    }

    @Test
    fun `controller falls back cleanly to device TTS on HTTP 401 without crashing`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val fakeApi = RecordingElevenLabsApi(nextHttpCode = 401)
        val controller = AndroidVoiceOutputController(
            context = context,
            rawApiKey = "sk_test_invalid_1234567890",
            rawVoiceId = "CustomVoiceId1234567",
            elevenLabsApi = fakeApi
        )

        try {
            controller.speak("Testing fallback.", messageId = "m_err", preferredLocale = SpeechLocale.ENGLISH_IN)
            waitForCallCount(fakeApi, expected = 1)

            val deadline = System.currentTimeMillis() + 2000L
            while (controller.engineStatus.value !is VoiceEngineStatus.FallbackDeviceTts &&
                System.currentTimeMillis() < deadline
            ) {
                org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
                delay(25L)
            }

            val status = controller.engineStatus.value
            assertTrue(status is VoiceEngineStatus.FallbackDeviceTts)
            val fallback = status as VoiceEngineStatus.FallbackDeviceTts
            assertTrue(fallback.reason.contains("401"))
        } finally {
            controller.release()
        }
    }

    @Test
    fun `controller attempts voice auto-discovery once when custom voice returns HTTP 404`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val fakeApi = RecordingElevenLabsApi(
            firstCall404 = true,
            accountVoices = listOf(ElevenLabsVoiceItem(voiceId = "AccountVoice9999999", name = "Clone"))
        )
        val controller = AndroidVoiceOutputController(
            context = context,
            rawApiKey = "sk_test_valid_1234567890",
            rawVoiceId = "MissingVoiceId12345",
            elevenLabsApi = fakeApi
        )

        try {
            controller.speak("Retry voice lookup.", messageId = "m_404", preferredLocale = SpeechLocale.ENGLISH_IN)
            waitForCallCount(fakeApi, expected = 2)

            assertEquals("MissingVoiceId12345", fakeApi.calls[0].voiceId)
            assertEquals("AccountVoice9999999", fakeApi.calls[1].voiceId)
            assertEquals(ELEVENLABS_MULTILINGUAL_MODEL, fakeApi.calls[1].request.modelId)
        } finally {
            controller.release()
        }
    }

    private suspend fun waitForCallCount(api: RecordingElevenLabsApi, expected: Int) {
        val deadline = System.currentTimeMillis() + 3000L
        while (api.calls.size < expected && System.currentTimeMillis() < deadline) {
            delay(25L)
        }
        assertTrue("Expected at least $expected ElevenLabs API call(s), got ${api.calls.size}", api.calls.size >= expected)
    }

    private data class RecordedCall(
        val voiceId: String,
        val apiKey: String,
        val outputFormat: String,
        val request: ElevenLabsTtsRequest
    )

    private class RecordingElevenLabsApi(
        private val nextHttpCode: Int = 200,
        private val firstCall404: Boolean = false,
        private val accountVoices: List<ElevenLabsVoiceItem> = emptyList()
    ) : ElevenLabsApi {
        val calls = mutableListOf<RecordedCall>()

        override suspend fun synthesizeSpeech(
            voiceId: String,
            apiKey: String,
            outputFormat: String,
            request: ElevenLabsTtsRequest
        ): Response<ResponseBody> {
            calls.add(RecordedCall(voiceId, apiKey, outputFormat, request))
            if (firstCall404 && calls.size == 1) {
                return Response.error(404, """{"detail":"voice_not_found"}""".toResponseBody("application/json".toMediaType()))
            }
            if (nextHttpCode != 200) {
                return Response.error(nextHttpCode, """{"detail":"error"}""".toResponseBody("application/json".toMediaType()))
            }
            val fakeMp3 = ByteArray(512) { 0x49 }
            return Response.success(fakeMp3.toResponseBody("audio/mpeg".toMediaType()))
        }

        override suspend fun listVoices(apiKey: String): Response<ElevenLabsVoicesResponse> =
            Response.success(ElevenLabsVoicesResponse(voices = accountVoices))
    }
}
