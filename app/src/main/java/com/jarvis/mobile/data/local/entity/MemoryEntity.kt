package com.jarvis.mobile.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * 3-Tier Memory Entity (Section 4.2 of JARVIS_PROJECT.md).
 * Supports source tracking, confidence score, tiers (core/archive), and supersession history.
 */
@Entity(tableName = "memories")
data class MemoryEntity(
    @PrimaryKey
    val key: String,
    val value: String,
    val type: String = "fact",         // fact | preference | rule | convention
    val confidence: Float = 0.9f,      // 0.0 .. 1.0
    val source: String = "user_stated",// user_stated | user_confirmed | inferred | tool_result
    val tier: String = "archive",      // core | archive
    val importance: Float = 0.5f,      // 0.0 .. 1.0
    val supersededBy: String = "",     // Pointer to superseding memory key if updated
    val provenance: String = "user_stated",
    val provenanceDetail: String = "",
    val updatedAt: Long = System.currentTimeMillis()
)
