package com.jarvis.mobile.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.jarvis.mobile.domain.health.HealthStatus

@Entity(tableName = "system_health_snapshots")
data class SystemHealthSnapshot(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val timestamp: Long = System.currentTimeMillis(),
    val cpuUsage: Double = 0.0,
    val ramUsedMb: Long = 0L,
    val ramTotalMb: Long = 0L,
    val batteryPercent: Int = 100,
    val isCharging: Boolean = false,
    val thermalStatus: Int = 0,
    val networkStatus: String = "CONNECTED",
    val activeProvider: String = "UNKNOWN",
    val errorRate: Double = 0.0,
    val lastError: String = "",
    val healthStatus: HealthStatus = HealthStatus.HEALTHY
)
