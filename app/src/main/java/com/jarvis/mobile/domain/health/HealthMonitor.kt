package com.jarvis.mobile.domain.health

import android.app.ActivityManager
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import android.util.Log
import com.jarvis.mobile.data.local.JarvisDatabase
import com.jarvis.mobile.data.local.dao.CapabilityGapDao
import com.jarvis.mobile.data.local.dao.HealthSnapshotDao
import com.jarvis.mobile.data.local.dao.LogDao
import com.jarvis.mobile.data.local.entity.CapabilityGapEntity
import com.jarvis.mobile.data.local.entity.SystemHealthSnapshot

class HealthMonitor(
    private val context: Context,
    private val healthSnapshotDao: HealthSnapshotDao,
    private val capabilityGapDao: CapabilityGapDao,
    private val logDao: LogDao
) {
    constructor(context: Context, db: JarvisDatabase) : this(
        context = context,
        healthSnapshotDao = db.healthSnapshotDao(),
        capabilityGapDao = db.capabilityGapDao(),
        logDao = db.logDao()
    )

    suspend fun collectSnapshot(): SystemHealthSnapshot {
        val now = System.currentTimeMillis()

        // 1. RAM info
        val activityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val memoryInfo = ActivityManager.MemoryInfo()
        activityManager?.getMemoryInfo(memoryInfo)
        val ramTotalMb = (memoryInfo.totalMem) / (1024 * 1024)
        val ramUsedMb = (memoryInfo.totalMem - memoryInfo.availMem) / (1024 * 1024)

        // 2. Battery percent
        val batteryManager = context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
        val batteryPercent = batteryManager?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)?.let {
            if (it in 0..100) it else 100
        } ?: 100

        // 3. Thermal Status (API 29+)
        val powerManager = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val thermalStatus = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            powerManager?.currentThermalStatus ?: 0
        } else {
            0
        }

        // 4. Network Status
        val connectivityManager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        val activeNetwork = connectivityManager?.activeNetwork
        val capabilities = connectivityManager?.getNetworkCapabilities(activeNetwork)
        val networkStatus = when {
            capabilities == null -> "DISCONNECTED"
            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "WIFI"
            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "CELLULAR"
            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "ETHERNET"
            else -> "CONNECTED"
        }

        // 5. Error Rate in last 24h
        val dayAgo = now - 24 * 60 * 60 * 1000L
        val recentLogs = logDao.getRecent(100).filter { it.timestamp >= dayAgo }
        val totalLogs = recentLogs.size
        val errorLogs = recentLogs.filter { log ->
            log.decision == "DENY" || log.decision == "ERROR" ||
                log.result.contains("ERROR", ignoreCase = true) ||
                log.result.contains("failed", ignoreCase = true) ||
                log.result.contains("failure", ignoreCase = true)
        }
        val errorRate = if (totalLogs > 0) errorLogs.size.toDouble() / totalLogs else 0.0
        val lastError = errorLogs.firstOrNull()?.result ?: ""

        // 6. HealthStatus determination
        // PowerManager.THERMAL_STATUS_CRITICAL = 4, THERMAL_STATUS_SEVERE = 3
        val healthStatus = when {
            thermalStatus >= 4 -> HealthStatus.UNHEALTHY
            thermalStatus >= 3 || batteryPercent < 10 || errorRate > 0.5 -> HealthStatus.DEGRADED
            else -> HealthStatus.HEALTHY
        }

        val snapshot = SystemHealthSnapshot(
            timestamp = now,
            cpuUsage = 0.0,
            ramUsedMb = ramUsedMb,
            ramTotalMb = ramTotalMb,
            batteryPercent = batteryPercent,
            thermalStatus = thermalStatus,
            networkStatus = networkStatus,
            activeProvider = "Gemini",
            errorRate = errorRate,
            lastError = lastError,
            healthStatus = healthStatus
        )

        healthSnapshotDao.insert(snapshot)
        return snapshot
    }

    suspend fun detectCapabilityGaps(): List<CapabilityGapEntity> {
        val now = System.currentTimeMillis()
        val weekAgo = now - 7 * 24 * 60 * 60 * 1000L

        val recentLogs = logDao.getRecent(500).filter { it.timestamp >= weekAgo }
        val failedLogs = recentLogs.filter { log ->
            log.decision == "ERROR" || log.decision == "DENY" ||
                log.result.contains("ERROR", ignoreCase = true) ||
                log.result.contains("failed", ignoreCase = true) ||
                log.result.contains("failure", ignoreCase = true)
        }

        val grouped = failedLogs.groupBy { it.action }

        for ((action, logs) in grouped) {
            val failCount = logs.size
            if (failCount >= 1) {
                val existing = capabilityGapDao.getByName(action)
                val lastOccurredAt = logs.maxOfOrNull { it.timestamp } ?: now
                val severity = when {
                    failCount > 10 -> "CRITICAL"
                    failCount >= 6 -> "HIGH"
                    failCount >= 3 -> "MEDIUM"
                    else -> "LOW"
                }

                val gap = CapabilityGapEntity(
                    id = existing?.id ?: 0L,
                    capabilityName = action,
                    description = "Tính năng '$action' bị lỗi $failCount lần trong 7 ngày qua",
                    frequency = failCount,
                    lastOccurredAt = lastOccurredAt,
                    severity = severity
                )
                capabilityGapDao.insert(gap)
            }
        }

        val allGaps = capabilityGapDao.getAll() ?: emptyList()
        Log.d("CapabilityGap", "Found ${allGaps.size} gaps")
        return allGaps
    }
}
