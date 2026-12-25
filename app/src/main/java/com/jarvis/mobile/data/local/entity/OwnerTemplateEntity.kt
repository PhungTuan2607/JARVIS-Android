package com.jarvis.mobile.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * Entity representing registered owner voice templates (max 2 owners).
 */
@Entity(tableName = "owner_templates")
data class OwnerTemplateEntity(
    @PrimaryKey
    val id: Int, // 1 or 2
    val name: String,
    val embedding: ByteArray, // Encrypted embedding blob
    val createdAt: Long = System.currentTimeMillis(),
    val thresholdOverride: Float? = null,
    val backend: String = "ECAPA",
    val dimension: Int = 192,
    // False for rows migrated from unknown legacy schemas; such rows must be re-enrolled.
    val metadataTrusted: Boolean = true
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (javaClass != other?.javaClass) return false

        other as OwnerTemplateEntity

        if (id != other.id) return false
        if (name != other.name) return false
        if (!embedding.contentEquals(other.embedding)) return false
        if (createdAt != other.createdAt) return false
        if (thresholdOverride != other.thresholdOverride) return false
        if (backend != other.backend) return false
        if (dimension != other.dimension) return false
        if (metadataTrusted != other.metadataTrusted) return false

        return true
    }

    override fun hashCode(): Int {
        var result = id
        result = 31 * result + name.hashCode()
        result = 31 * result + embedding.contentHashCode()
        result = 31 * result + createdAt.hashCode()
        result = 31 * result + (thresholdOverride?.hashCode() ?: 0)
        result = 31 * result + backend.hashCode()
        result = 31 * result + dimension
        result = 31 * result + metadataTrusted.hashCode()
        return result
    }
}
