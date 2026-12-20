package com.jarvis.mobile.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "approvals")
data class ApprovalEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val toolName: String,
    val details: String,
    val expiresAt: Long,
    val status: String = "PENDING",
    val createdAt: Long = System.currentTimeMillis(),
    val source: String = "text"
)
