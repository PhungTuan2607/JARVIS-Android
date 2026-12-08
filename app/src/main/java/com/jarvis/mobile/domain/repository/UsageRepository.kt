package com.jarvis.mobile.domain.repository

interface UsageRepository {
    suspend fun getCallsToday(dateStr: String): Int
    suspend fun recordUsage(
        dateStr: String,
        promptTokens: Int,
        thoughtTokens: Int,
        candidateTokens: Int,
        latencyMs: Long,
        costUsd: Double
    )
}
