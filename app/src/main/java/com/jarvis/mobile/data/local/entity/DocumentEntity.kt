package com.jarvis.mobile.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "documents")
data class DocumentEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val title: String,
    val filePath: String = "",
    val mimeType: String = "text/plain",
    val createdAt: Long = System.currentTimeMillis(),
    val ownerId: String = "owner",
    val accessPolicy: String = "PRIVATE",
    val version: Int = 1,
    val updatedAt: Long = System.currentTimeMillis()
)
