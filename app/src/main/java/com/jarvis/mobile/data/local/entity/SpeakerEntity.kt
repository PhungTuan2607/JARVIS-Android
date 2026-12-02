package com.jarvis.mobile.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * Entity representing registered speaker profiles stored in dedicated speakers.db.
 */
@Entity(tableName = "speakers")
data class SpeakerEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val name: String,
    val embeddingBlob: ByteArray, // Encrypted with AES-256-GCM via SpeakerCipher
    val preprocessingConfig: String = "16kHz_NS_AGC_v1",
    val isOwner: Boolean = false,
    val createdAt: Long = System.currentTimeMillis()
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (javaClass != other?.javaClass) return false

        other as SpeakerEntity

        if (id != other.id) return false
        if (name != other.name) return false
        if (!embeddingBlob.contentEquals(other.embeddingBlob)) return false
        if (preprocessingConfig != other.preprocessingConfig) return false
        if (isOwner != other.isOwner) return false
        if (createdAt != other.createdAt) return false

        return true
    }

    override fun hashCode(): Int {
        var result = id.hashCode()
        result = 31 * result + name.hashCode()
        result = 31 * result + embeddingBlob.contentHashCode()
        result = 31 * result + preprocessingConfig.hashCode()
        result = 31 * result + isOwner.hashCode()
        result = 31 * result + createdAt.hashCode()
        return result
    }
}
