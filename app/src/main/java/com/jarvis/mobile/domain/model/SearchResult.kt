package com.jarvis.mobile.domain.model

data class SearchResult(
    val sourceId: String,
    val title: String,
    val url: String,
    val snippet: String,
    val publishedAt: String? = null,
    val provider: String
)
