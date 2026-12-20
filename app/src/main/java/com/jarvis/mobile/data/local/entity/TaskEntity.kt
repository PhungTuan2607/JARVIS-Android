package com.jarvis.mobile.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.jarvis.mobile.domain.model.AgentPlan

@Entity(tableName = "tasks")
data class TaskEntity(
    @PrimaryKey
    val id: String,
    val title: String,
    val status: String,
    val progress: Int = 0,
    val result: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val plan: AgentPlan? = null
)
