package com.jarvis.mobile.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey
import java.util.UUID

@Entity(tableName = "proactive_rules")
data class ProactiveRuleEntity(
    @PrimaryKey
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val eventType: String,
    val condition: String = "",
    val actionSpeakText: String,
    val isEnabled: Boolean = true,
    val lastTriggeredAt: Long = 0L,
    val cooldownMinutes: Int = 15,
    val quietHoursStart: Int = -1,
    val quietHoursEnd: Int = -1
)
