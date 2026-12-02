package com.jarvis.mobile.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "quick_calls")
data class QuickCallEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val question: String,
    val answer: String,
    val at: Long = System.currentTimeMillis()
)
