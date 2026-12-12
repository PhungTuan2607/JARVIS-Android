package com.jarvis.mobile.domain.search

interface EmbeddingProvider {
    suspend fun embed(text: String): FloatArray
}
