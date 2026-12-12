package com.jarvis.mobile.data.search

import android.util.Log
import com.jarvis.mobile.BuildConfig
import com.jarvis.mobile.domain.search.EmbeddingProvider
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit
import kotlin.coroutines.cancellation.CancellationException

class GeminiEmbeddingProvider(
    private val apiKey: String = BuildConfig.GEMINI_API_KEY,
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build(),
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) : EmbeddingProvider {

    override suspend fun embed(text: String): FloatArray = withContext(ioDispatcher) {
        val trimmedText = text.trim()
        if (trimmedText.isEmpty() || apiKey.isBlank()) {
            return@withContext FloatArray(0)
        }

        try {
            val payload = JSONObject()
                .put("model", "models/text-embedding-004")
                .put(
                    "content",
                    JSONObject().put(
                        "parts",
                        JSONArray().put(
                            JSONObject().put("text", trimmedText)
                        )
                    )
                )

            val mediaType = "application/json; charset=utf-8".toMediaType()
            val requestBody = payload.toString().toRequestBody(mediaType)
            val request = Request.Builder()
                .url("https://generativelanguage.googleapis.com/v1beta/models/text-embedding-004:embedContent")
                .post(requestBody)
                .addHeader("x-goog-api-key", apiKey)
                .addHeader("Accept", "application/json")
                .build()

            client.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    Log.w("GeminiEmbeddingProvider", "HTTP error ${response.code}: $body")
                    return@withContext FloatArray(0)
                }

                val json = JSONObject(body)
                val embeddingObj = json.optJSONObject("embedding") ?: return@withContext FloatArray(0)
                val valuesArr = embeddingObj.optJSONArray("values") ?: return@withContext FloatArray(0)

                val floats = FloatArray(valuesArr.length())
                for (i in 0 until valuesArr.length()) {
                    floats[i] = valuesArr.optDouble(i, 0.0).toFloat()
                }
                floats
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("GeminiEmbeddingProvider", "Failed to get embedding: ${e.message}", e)
            FloatArray(0)
        }
    }
}
