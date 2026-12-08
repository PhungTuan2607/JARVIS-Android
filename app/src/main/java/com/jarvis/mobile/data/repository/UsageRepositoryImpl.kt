package com.jarvis.mobile.data.repository

import com.jarvis.mobile.data.local.JarvisDatabase
import com.jarvis.mobile.data.local.entity.ApiUsageEntity
import com.jarvis.mobile.domain.repository.UsageRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class UsageRepositoryImpl(private val db: JarvisDatabase) : UsageRepository {
    override suspend fun getCallsToday(dateStr: String): Int = withContext(Dispatchers.IO) {
        db.apiUsageDao().getByDate(dateStr)?.callCount ?: 0
    }

    override suspend fun recordUsage(
        dateStr: String,
        promptTokens: Int,
        thoughtTokens: Int,
        candidateTokens: Int,
        latencyMs: Long,
        costUsd: Double
    ) {
        withContext(Dispatchers.IO) {
            val existing = db.apiUsageDao().getByDate(dateStr)
            val updated = ApiUsageEntity(
                dateStr = dateStr,
                callCount = (existing?.callCount ?: 0) + 1,
                totalPromptTokens = (existing?.totalPromptTokens ?: 0) + promptTokens,
                totalThoughtTokens = (existing?.totalThoughtTokens ?: 0) + thoughtTokens,
                totalCandidateTokens = (existing?.totalCandidateTokens ?: 0) + candidateTokens,
                totalLatencyMs = (existing?.totalLatencyMs ?: 0) + latencyMs,
                lastLatencyMs = latencyMs,
                lastGeminiLatencyMs = latencyMs,
                estimatedCostUsd = (existing?.estimatedCostUsd ?: 0.0) + costUsd
            )
            db.apiUsageDao().upsert(updated)
        }
    }
}
