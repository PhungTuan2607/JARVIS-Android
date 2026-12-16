package com.jarvis.mobile.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "improvement_proposals")
data class ImprovementProposalEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val title: String = "",
    val description: String = "",
    val evidenceJson: String = "",
    val impact: String = "",
    val cost: String = "",
    val requiredPermissions: String = "",
    val testPlan: String = "",
    val rollbackPlan: String = "",
    val status: String = "PENDING", // PENDING | APPROVED | IMPLEMENTING | IMPLEMENTED | REJECTED
    val createdAt: Long = System.currentTimeMillis(),
    val reviewedAt: Long? = null,
    val version: Int = 1,
    val parentProposalId: Long? = null,
    val implementationStartedAt: Long? = null,
    val implementationCompletedAt: Long? = null,
    val rollbackTriggeredAt: Long? = null
)
