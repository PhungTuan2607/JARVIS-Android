package com.jarvis.mobile.domain.health

import android.content.Context
import android.util.Log
import com.jarvis.mobile.data.local.JarvisDatabase
import com.jarvis.mobile.data.local.dao.CapabilityGapDao
import com.jarvis.mobile.data.local.dao.HealthSnapshotDao
import com.jarvis.mobile.data.local.dao.LogDao
import com.jarvis.mobile.data.local.entity.CapabilityGapEntity
import com.jarvis.mobile.data.local.entity.SystemHealthSnapshot
import com.jarvis.mobile.domain.system.SystemHealthMonitor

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
        val systemHealthMonitor = SystemHealthMonitor(context)

        val (batteryPercent, isCharging, _) = systemHealthMonitor.getBatteryStatus(context)
        val (ramUsedMb, ramTotalMb) = systemHealthMonitor.getRamInfo(context)
        val thermalStatus = systemHealthMonitor.getThermalStatus(context)
        val networkStatus = systemHealthMonitor.getNetworkStatus(context)

        // Error Rate in last 24h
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

        val healthStatus = when {
            thermalStatus >= 4 -> HealthStatus.UNHEALTHY
            thermalStatus >= 2 || (batteryPercent < 15 && !isCharging) || errorRate > 0.5 -> HealthStatus.DEGRADED
            else -> HealthStatus.HEALTHY
        }

        val snapshot = SystemHealthSnapshot(
            timestamp = now,
            cpuUsage = 0.0,
            ramUsedMb = ramUsedMb,
            ramTotalMb = ramTotalMb,
            batteryPercent = batteryPercent,
            isCharging = isCharging,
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
