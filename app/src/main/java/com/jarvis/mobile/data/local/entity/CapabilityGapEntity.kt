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
    val id: Long = 0,
    val description: String,
    val failCount: Int = 1,
    val exampleInput: String = "",
    val priority: String = "medium", // low | medium | high
    val createdAt: Long = System.currentTimeMillis()
)
