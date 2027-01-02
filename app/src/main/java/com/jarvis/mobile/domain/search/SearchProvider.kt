package com.jarvis.mobile.domain.search

import com.jarvis.mobile.domain.model.SearchResult

interface SearchProvider {
    val id: String
    suspend fun search(query: String): List<SearchResult>
    suspend fun search(
        query: String,
        timeRange: String? = null,
        topic: String? = null
    ): List<SearchResult> = search(query)
}
