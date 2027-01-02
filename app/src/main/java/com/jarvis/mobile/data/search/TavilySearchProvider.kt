package com.jarvis.mobile.data.search

import android.util.Log
import com.jarvis.mobile.BuildConfig
import com.jarvis.mobile.domain.model.SearchResult
import com.jarvis.mobile.domain.search.SearchProvider
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit
import kotlin.coroutines.cancellation.CancellationException

class TavilySearchProvider(
    private val apiKey: String = BuildConfig.TAVILY_API_KEY,
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .writeTimeout(10, TimeUnit.SECONDS)
        .callTimeout(10, TimeUnit.SECONDS)
        .build(),
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) : SearchProvider {

    companion object {
        private val ALLOWED_TIME_RANGES = setOf("day", "week", "month", "year")
        private val ALLOWED_TOPICS = setOf("general", "news")
    }

    override val id: String = "tavily"

    override suspend fun search(query: String): List<SearchResult> =
        search(query = query, timeRange = null, topic = null)

    override suspend fun search(
        query: String,
        timeRange: String?,
        topic: String?
    ): List<SearchResult> = withContext(ioDispatcher) {
        val key = apiKey.trim()
        if (key.isEmpty()) {
            Log.w("TavilySearchProvider", "TAVILY_API_KEY is empty")
            return@withContext emptyList()
        }

        try {
            val payload = JSONObject()
                .put("api_key", key)
                .put("query", query)
                .put("search_depth", "basic")
                .put("include_answer", true)

            val normalizedTimeRange = timeRange?.trim()?.lowercase()
            if (normalizedTimeRange in ALLOWED_TIME_RANGES) {
                payload.put("time_range", normalizedTimeRange)
            }
            val normalizedTopic = topic?.trim()?.lowercase()
            if (normalizedTopic in ALLOWED_TOPICS) {
                payload.put("topic", normalizedTopic)
            }

            val mediaType = "application/json; charset=utf-8".toMediaType()
            val requestBody = payload.toString().toRequestBody(mediaType)
            val request = Request.Builder()
                .url("https://api.tavily.com/search")
                .post(requestBody)
                .addHeader("Accept", "application/json")
                .build()

            client.newCall(request).execute().use { response ->
                val code = response.code
                val body = response.body?.string().orEmpty()

                if (!response.isSuccessful) {
                    Log.w("TavilySearchProvider", "Tavily API HTTP error $code: $body")
                    return@withContext emptyList()
                }

                val json = JSONObject(body)
                val searchResults = mutableListOf<SearchResult>()

                val answer = json.optString("answer", "").trim()
                if (answer.isNotEmpty()) {
                    searchResults.add(
                        SearchResult(
                            sourceId = "tavily_answer",
                            title = "Tavily Answer",
                            url = "",
                            snippet = answer,
                            publishedAt = null,
                            provider = id
                        )
                    )
                }

                val resultsArray = json.optJSONArray("results")
                if (resultsArray != null) {
                    for (i in 0 until resultsArray.length()) {
                        val obj = resultsArray.optJSONObject(i) ?: continue
                        val title = obj.optString("title", "").trim()
                        val url = obj.optString("url", "").trim()
                        val snippet = obj.optString("content", "").ifEmpty { obj.optString("snippet", "") }.trim()
                        val publishedAt = if (obj.has("published_date") && !obj.isNull("published_date")) {
                            obj.optString("published_date").ifBlank { null }
                        } else null

                        if (url.isNotEmpty() || title.isNotEmpty() || snippet.isNotEmpty()) {
                            searchResults.add(
                                SearchResult(
                                    sourceId = if (url.isNotEmpty()) url else "tavily_$i",
                                    title = title,
                                    url = url,
                                    snippet = snippet,
                                    publishedAt = publishedAt,
                                    provider = id
                                )
                            )
                        }
                    }
                }
                val answerItems = searchResults.filter { it.sourceId == "tavily_answer" }
                val webItems = searchResults
                    .filterNot { it.sourceId == "tavily_answer" }
                    .sortedByDescending { it.publishedAt.orEmpty() }
                answerItems + webItems
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("TavilySearchProvider", "Tavily search exception: ${e.message}", e)
            emptyList()
        }
    }
}
