package com.jarvis.mobile.search

import com.jarvis.mobile.domain.model.SearchResult
import com.jarvis.mobile.domain.search.SearchOrchestrator
import com.jarvis.mobile.domain.search.SearchProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class SearchOrchestratorTest {

    private class FakeSearchProvider(
        override val id: String,
        private val results: List<SearchResult>,
        private val shouldFail: Boolean = false
    ) : SearchProvider {
        override suspend fun search(query: String): List<SearchResult> {
            if (shouldFail) {
                throw RuntimeException("Provider $id error")
            }
            return results
        }
    }

    @Test
    fun `search with empty query returns empty list`() = runBlocking {
        val orchestrator = SearchOrchestrator(listOf(FakeSearchProvider("fake", emptyList())))
        val results = orchestrator.search("")
        assertEquals(0, results.size)
    }

    @Test
    fun `search combines and deduplicates results by URL`() = runBlocking {
        val provider1 = FakeSearchProvider(
            "p1",
            listOf(
                SearchResult("s1", "Title 1", "https://example.com/1", "Snippet 1", provider = "p1"),
                SearchResult("s2", "Title 2", "https://example.com/2", "Snippet 2", provider = "p1")
            )
        )
        val provider2 = FakeSearchProvider(
            "p2",
            listOf(
                SearchResult("s3", "Title 2 Duplicate", "https://example.com/2", "Snippet 2 Dup", provider = "p2"),
                SearchResult("s4", "Title 3", "https://example.com/3", "Snippet 3", provider = "p2")
            )
        )

        val orchestrator = SearchOrchestrator(listOf(provider1, provider2))
        val results = orchestrator.search("test")

        assertEquals(3, results.size)
        assertEquals("https://example.com/1", results[0].url)
        assertEquals("https://example.com/2", results[1].url)
        assertEquals("https://example.com/3", results[2].url)
    }

    @Test
    fun `search handles failing provider gracefully`() = runBlocking {
        val failingProvider = FakeSearchProvider("fail", emptyList(), shouldFail = true)
        val workingProvider = FakeSearchProvider(
            "work",
            listOf(SearchResult("s1", "Title 1", "https://example.com/1", "Snippet 1", provider = "work"))
        )

        val orchestrator = SearchOrchestrator(listOf(failingProvider, workingProvider))
        val results = orchestrator.search("test")

        assertEquals(1, results.size)
        assertEquals("Title 1", results[0].title)
    }
}
