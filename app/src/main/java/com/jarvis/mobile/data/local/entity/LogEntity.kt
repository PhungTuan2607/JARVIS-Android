package com.jarvis.mobile.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "logs")
data class LogEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val userId: String,
    val action: String,
    val details: String,
    val riskLevel: Int,
    val decision: String,
    val result: String,
    val timestamp: Long = System.currentTimeMillis(),
    val promptVersion: String = "unknown",
    val modelId: String = ""
)
