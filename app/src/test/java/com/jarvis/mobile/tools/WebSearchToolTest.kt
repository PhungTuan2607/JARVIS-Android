package com.jarvis.mobile.tools

import com.jarvis.mobile.domain.model.SearchResult
import com.jarvis.mobile.domain.search.SearchOrchestrator
import com.jarvis.mobile.domain.search.SearchProvider
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WebSearchToolTest {

    private class MockSearchProvider(
        override val id: String = "mock",
        private val resultsToReturn: List<SearchResult>
    ) : SearchProvider {
        override suspend fun search(query: String): List<SearchResult> {
            return resultsToReturn
        }
    }

    @Test
    fun `web_search tool executes orchestrator search and formats JSON result`() = runBlocking {
        val mockResults = listOf(
            SearchResult(
                sourceId = "s1",
                title = "Tin Tức Mới",
                url = "https://news.example.com/1",
                snippet = "Nội dung tin tức tìm kiếm",
                publishedAt = "2026-03-30",
                provider = "mock"
            )
        )
        val orchestrator = SearchOrchestrator(listOf(MockSearchProvider(resultsToReturn = mockResults)))
        val toolExecutor = ToolExecutor(searchOrchestrator = orchestrator)

        val args = JSONObject().put("query", "tin tuc")
        val result = toolExecutor.execute("web_search", args, isOwner = true)

        assertTrue(result.data.optBoolean("success"))
        assertEquals("https://news.example.com/1", toolExecutor.lastWebSearchUrl)
        val resultsArray = result.data.optJSONArray("results")
        assertEquals(1, resultsArray?.length())
        assertEquals("Tin Tức Mới", resultsArray?.optJSONObject(0)?.optString("title"))
    }
}
