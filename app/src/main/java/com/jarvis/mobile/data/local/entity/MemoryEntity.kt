package com.jarvis.mobile.data.local.entity

import androidx.room.Entity
import androidx.room.Ignore
import androidx.room.PrimaryKey
import com.jarvis.mobile.domain.model.MemoryType

/**
 * 3-Tier Memory Entity (Section 4.2 of JARVIS_PROJECT.md).
 * Supports source tracking, confidence score, tiers (core/archive), supersession history,
 * memory classification (FACT, PREFERENCE, EPISODE, SEMANTIC, RULE), and retention tracking.
 */
@Entity(tableName = "memories")
data class MemoryEntity(
    @PrimaryKey
    val key: String,
    val value: String,
    val type: String = MemoryType.FACT.value,         // fact | preference | episode | semantic | rule
    val confidence: Float = 0.9f,      // 0.0 .. 1.0
    val source: String = "user_stated",// user_stated | user_confirmed | inferred | tool_result
    val tier: String = "archive",      // core | archive
    val importance: Float = 0.5f,      // 0.0 .. 1.0
    val supersededBy: String = "",     // Pointer to superseding memory key if updated
    val provenance: String = "user_stated",
    val provenanceDetail: String = "",
    val updatedAt: Long = System.currentTimeMillis(),
    val happenedAt: Long? = null,      // For EPISODE memory - time of event
    val expiresAt: Long? = null,       // Expiration timestamp (null = never expires)
    val lastAccessedAt: Long = System.currentTimeMillis(),
    val accessCount: Int = 0,
    // Null means legacy/unscoped memory. It must not be injected into identified-owner prompts.
    val ownerId: Int? = null
) {
    val subject: String get() = key
    val content: String get() = value
    val memoryType: MemoryType get() = MemoryType.fromValue(type)

    @Ignore
    constructor(
        subject: String,
        content: String,
        type: MemoryType = MemoryType.FACT,
        confidence: Float = 0.9f,
        source: String = "user_stated",
        tier: String = "archive",
        importance: Float = 0.5f,
        supersededBy: String = "",
        provenance: String = "user_stated",
        provenanceDetail: String = "",
        updatedAt: Long = System.currentTimeMillis(),
        happenedAt: Long? = null,
        expiresAt: Long? = null,
        lastAccessedAt: Long = System.currentTimeMillis(),
        accessCount: Int = 0,
        ownerId: Int? = null
    ) : this(
        key = subject,
        value = content,
        type = type.value,
        confidence = confidence,
        source = source,
        tier = tier,
        importance = importance,
        supersededBy = supersededBy,
        provenance = provenance,
        provenanceDetail = provenanceDetail,
        updatedAt = updatedAt,
        happenedAt = happenedAt,
        expiresAt = expiresAt,
        lastAccessedAt = lastAccessedAt,
        accessCount = accessCount,
        ownerId = ownerId
    )
}
