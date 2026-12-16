package com.jarvis.mobile.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "document_chunks")
data class DocumentChunkEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val documentId: Long,
    val content: String,
    val embeddingBlob: ByteArray,
    val chunkIndex: Int,
    val ownerId: String = "owner",
    val accessPolicy: String = "PRIVATE"
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (javaClass != other?.javaClass) return false
        other as DocumentChunkEntity
        if (id != other.id) return false
        if (documentId != other.documentId) return false
        if (content != other.content) return false
        if (!embeddingBlob.contentEquals(other.embeddingBlob)) return false
        if (chunkIndex != other.chunkIndex) return false
        if (ownerId != other.ownerId) return false
        if (accessPolicy != other.accessPolicy) return false
        return true
    }

    override fun hashCode(): Int {
        var result = id.hashCode()
        result = 31 * result + documentId.hashCode()
        result = 31 * result + content.hashCode()
        result = 31 * result + embeddingBlob.contentHashCode()
        result = 31 * result + chunkIndex
        result = 31 * result + ownerId.hashCode()
        result = 31 * result + accessPolicy.hashCode()
        return result
    }
}
