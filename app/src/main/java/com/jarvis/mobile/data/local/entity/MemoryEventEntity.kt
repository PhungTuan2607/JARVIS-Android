package com.jarvis.mobile.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * Memory Change Audit Event Entity (Section 4.2 of JARVIS_PROJECT.md).
 * Records memory modifications, supersessions, and deletions.
 */
@Entity(tableName = "memory_events")
data class MemoryEventEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val memoryKey: String,
    val action: String, // insert | update | supersede | delete
    val reason: String = "",
    val timestamp: Long = System.currentTimeMillis()
)
