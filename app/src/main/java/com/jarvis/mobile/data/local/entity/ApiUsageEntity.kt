package com.jarvis.mobile.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "api_usage")
data class ApiUsageEntity(
    @PrimaryKey
    val dateStr: String,
    val callCount: Int = 0,
    val totalPromptTokens: Int = 0,
    val totalThoughtTokens: Int = 0,
    val totalCandidateTokens: Int = 0,
    val totalLatencyMs: Long = 0L,
    val lastLatencyMs: Long = 0L,
    val lastGeminiLatencyMs: Long = 0L,
    val estimatedCostUsd: Double = 0.0
)
