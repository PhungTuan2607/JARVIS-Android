package com.jarvis.mobile.health

import com.jarvis.mobile.domain.health.HealthStatus

/**
 * Real-time System Health Data Model.
 */
data class HealthSnapshot(
    val timestamp: Long = System.currentTimeMillis(),
    val batteryLevel: Int = 100,
    val batteryTempC: Float = 25.0f,
    val batteryVoltageMv: Int = 4000,
    val batteryCurrentUa: Int = 0,
    val batteryHealth: String = "GOOD",
    val isCharging: Boolean = false,
    val cpuUsagePercent: Double = 0.0,
    val cpuCoreFreqs: String = "",
    val ramUsedMb: Long = 0L,
    val ramTotalMb: Long = 0L,
    val storageFreeMb: Long = 0L,
    val storageTotalMb: Long = 0L,
    val thermalStatus: Int = 0, // 0=NONE, 1=LIGHT, 2=MODERATE, 3=SEVERE, 4=CRITICAL
    val networkStatus: String = "CONNECTED",
    val healthStatus: HealthStatus = HealthStatus.HEALTHY
)
