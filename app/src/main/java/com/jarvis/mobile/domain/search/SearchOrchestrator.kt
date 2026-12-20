package com.jarvis.mobile.domain.search

import android.util.Log
import com.jarvis.mobile.domain.model.SearchResult

class SearchOrchestrator(
    private val providers: List<SearchProvider> = emptyList()
) {
    suspend fun search(query: String): List<SearchResult> {
        val trimmedQuery = query.trim()
        if (trimmedQuery.isEmpty()) return emptyList()

        val allResults = mutableListOf<SearchResult>()
        for (provider in providers) {
            try {
                val results = provider.search(trimmedQuery)
                allResults.addAll(results)
            } catch (e: Exception) {
                Log.w("SearchOrchestrator", "Provider ${provider.id} error: ${e.message}", e)
            }
        }

        val seenUrls = mutableSetOf<String>()
        val deduplicated = mutableListOf<SearchResult>()

        for (result in allResults) {
            val url = result.url.trim()
            if (url.isNotEmpty()) {
                if (seenUrls.add(url)) {
                    deduplicated.add(result)
                }
            } else {
                deduplicated.add(result)
            }
        }

        return deduplicated
    }
}
