package com.jarvis.mobile.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * Entity storing owner-specific conversation history (auto-purged after 7 days or 200 entries).
 */
@Entity(tableName = "owner_conversation_history")
data class OwnerConversationEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val ownerId: Int, // 1 or 2
    val role: String, // "user" or "assistant"
    val content: String,
    val timestamp: Long = System.currentTimeMillis()
)
