package com.jarvis.mobile.data.local.entity

import androidx.room.Entity
import androidx.room.Fts4
import androidx.room.FtsOptions

/**
 * FTS4 Virtual Table for Memory Entity full-text search (Section 4.2 of JARVIS_PROJECT.md).
 * Uses unicode61 tokenizer to support Vietnamese full-text search and BM25 ranking.
 */
@Entity(tableName = "memories_fts")
@Fts4(
    contentEntity = MemoryEntity::class,
    tokenizer = FtsOptions.TOKENIZER_UNICODE61
)
data class MemoryFtsEntity(
    val key: String,
    val value: String
)
