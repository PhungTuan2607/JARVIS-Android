package com.jarvis.mobile.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * Memory entity specific to each owner (ownerId = 1 or 2).
 */
@Entity(tableName = "owner_memory")
data class OwnerMemoryEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val ownerId: Int,
    val content: String,
    val timestamp: Long = System.currentTimeMillis()
)
