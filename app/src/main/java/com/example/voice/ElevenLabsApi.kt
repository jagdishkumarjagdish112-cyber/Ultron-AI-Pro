package com.example.voice

import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass
import okhttp3.OkHttpClient
import okhttp3.ResponseBody
import retrofit2.Response
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.Headers
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Query
import retrofit2.http.Streaming
import java.util.concurrent.TimeUnit

const val ELEVENLABS_BASE_URL = "https://api.elevenlabs.io/"
const val ELEVENLABS_MULTILINGUAL_MODEL = "eleven_multilingual_v2"
const val ELEVENLABS_OUTPUT_FORMAT = "mp3_44100_128"

@JsonClass(generateAdapter = true)
data class ElevenLabsVoiceSettings(
    @Json(name = "stability") val stability: Double = 0.5,
    @Json(name = "similarity_boost") val similarityBoost: Double = 0.75
)

@JsonClass(generateAdapter = true)
data class ElevenLabsTtsRequest(
    @Json(name = "text") val text: String,
    @Json(name = "model_id") val modelId: String = ELEVENLABS_MULTILINGUAL_MODEL,
    @Json(name = "voice_settings") val voiceSettings: ElevenLabsVoiceSettings = ElevenLabsVoiceSettings()
)

@JsonClass(generateAdapter = true)
data class ElevenLabsVoiceItem(
    @Json(name = "voice_id") val voiceId: String,
    @Json(name = "name") val name: String = ""
)

@JsonClass(generateAdapter = true)
data class ElevenLabsVoicesResponse(
    @Json(name = "voices") val voices: List<ElevenLabsVoiceItem> = emptyList()
)

interface ElevenLabsApi {
    @Streaming
    @Headers("Accept: audio/mpeg", "Content-Type: application/json")
    @POST("v1/text-to-speech/{voiceId}")
    suspend fun synthesizeSpeech(
        @Path("voiceId") voiceId: String,
        @Header("xi-api-key") apiKey: String,
        @Query("output_format") outputFormat: String = ELEVENLABS_OUTPUT_FORMAT,
        @Body request: ElevenLabsTtsRequest
    ): Response<ResponseBody>

    @Headers("Accept: application/json")
    @GET("v1/voices")
    suspend fun listVoices(
        @Header("xi-api-key") apiKey: String
    ): Response<ElevenLabsVoicesResponse>

    companion object {
        fun create(): ElevenLabsApi {
            val client = OkHttpClient.Builder()
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(30, TimeUnit.SECONDS)
                .writeTimeout(15, TimeUnit.SECONDS)
                .build()

            return Retrofit.Builder()
                .baseUrl(ELEVENLABS_BASE_URL)
                .client(client)
                .addConverterFactory(MoshiConverterFactory.create())
                .build()
                .create(ElevenLabsApi::class.java)
        }
    }
}
