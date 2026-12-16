package com.jarvis.mobile.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "proposal_history")
data class ProposalHistoryEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val proposalId: Long,
    val changeType: String,
    val changedAt: Long = System.currentTimeMillis(),
    val changedBy: String = "owner",
    val notes: String = ""
)
