package com.jarvis.mobile.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey
import java.util.UUID

@Entity(tableName = "workflows")
data class WorkflowEntity(
    @PrimaryKey
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val triggerTime: String = "08:00",
    val cronExpression: String = "08:00",
    val toolName: String = "web_search",
    val toolArgs: String = "{}",
    val promptTemplate: String = "",
    val graphJson: String? = null,
    val isEnabled: Boolean = true,
    val lastRunAt: Long = 0L,
    val createdAt: Long = System.currentTimeMillis()
)
