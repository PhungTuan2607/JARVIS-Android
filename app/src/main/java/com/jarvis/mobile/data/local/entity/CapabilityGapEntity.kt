package com.jarvis.mobile.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * Capability Gap Entity (Section 4.5 of JARVIS_PROJECT.md).
 * Logs missing tools, unhandled requests, and AI failures for self-improvement tracking.
 */
@Entity(tableName = "capability_gaps")
data class CapabilityGapEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val capabilityName: String = "",
    val description: String = "",
    val frequency: Int = 1,
    val lastOccurredAt: Long = System.currentTimeMillis(),
    val severity: String = "MEDIUM", // LOW | MEDIUM | HIGH | CRITICAL
    val failCount: Int = frequency,
    val exampleInput: String = "",
    val priority: String = severity,
    val createdAt: Long = lastOccurredAt
)
