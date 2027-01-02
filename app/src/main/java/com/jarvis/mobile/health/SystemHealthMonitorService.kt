package com.jarvis.mobile.health

import android.R
import android.app.ActivityManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.BatteryManager
import android.os.Build
import android.os.Environment
import android.os.IBinder
import android.os.PowerManager
import android.os.StatFs
import android.util.Log
import androidx.core.app.NotificationCompat
import com.jarvis.mobile.domain.health.HealthStatus
import com.jarvis.mobile.engine.ProactiveEventEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.RandomAccessFile
import java.util.Locale

/**
 * Real-Time System Health Monitoring Foreground Service.
 * Polls hardware metrics every 3 seconds, updates notification text every 6s,
 * and notifies ProactiveEventEngine if battery > 40°C, CPU > 70%, or thermal >= MODERATE.
 */
class SystemHealthMonitorService : Service() {

    companion object {
        private const val TAG = "SystemHealthService"
        private const val NOTIFICATION_ID = 9982
        private const val CHANNEL_ID = "system_health_channel"

        private var lastWarningTimeMs = 0L
        private const val WARNING_DEBOUNCE_MS = 300_000L // 5 minutes

        fun startService(context: Context) {
            val intent = Intent(context, SystemHealthMonitorService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stopService(context: Context) {
            val intent = Intent(context, SystemHealthMonitorService::class.java)
            context.stopService(intent)
        }
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var pollJob: Job? = null

    private var previousIdleTicks = 0L
    private var previousTotalTicks = 0L

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        val notification = buildNotification("Đang khởi tạo hệ thống theo dõi sức khỏe real-time...")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
        startPoller()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        return START_STICKY
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        Log.w(TAG, "dataSync FGS timeout startId=$startId fgsType=$fgsType; stopping poller")
        stopSelf(startId)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        pollJob?.cancel()
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Real-time Health Monitor",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Theo dõi sức khỏe thiết bị real-time"
                setShowBadge(false)
            }
            val nm = getSystemService(NotificationManager::class.java)
            nm?.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(contentText: String) =
        NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(com.jarvis.mobile.R.drawable.ic_stat_jarvis)
            .setColor(0xFF3FA9FF.toInt())
            .setContentTitle("J.A.R.V.I.S · Giám sát thiết bị")
            .setContentText(contentText)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setOngoing(true)
            .build()

    private fun updateNotification(contentText: String) {
        val nm = getSystemService(NotificationManager::class.java)
        nm?.notify(NOTIFICATION_ID, buildNotification(contentText))
    }

    private fun startPoller() {
        pollJob = serviceScope.launch {
            var updateCount = 0
            while (isActive) {
                try {
                    val snapshot = collectSnapshot()
                    SystemHealthRepository.updateSnapshot(snapshot)

                    updateCount++
                    if (updateCount % 2 == 0) { // Update notification ~ every 6s
                        val notifText = String.format(
                            Locale.US,
                            "Pin: %d%% (%.1f°C) | CPU: %.0f%% | RAM: %dMB/%dMB | Nhiệt: %d",
                            snapshot.batteryLevel,
                            snapshot.batteryTempC,
                            snapshot.cpuUsagePercent,
                            snapshot.ramUsedMb,
                            snapshot.ramTotalMb,
                            snapshot.thermalStatus
                        )
                        updateNotification(notifText)
                    }

                    checkWarningThresholds(snapshot)
                } catch (e: Exception) {
                    Log.w(TAG, "Error polling system health metrics: ${e.message}")
                }
                delay(3000L)
            }
        }
    }

    private fun collectSnapshot(): HealthSnapshot {
        // Battery status
        val batteryIntent = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val rawLevel = batteryIntent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: 100
        val rawScale = batteryIntent?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: 100
        val batteryPercent = if (rawScale > 0) ((rawLevel * 100f) / rawScale).toInt().coerceIn(0, 100) else 100

        val tempRaw = batteryIntent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 250) ?: 250
        val batteryTempC = tempRaw / 10.0f

        val voltageMv = batteryIntent?.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 4000) ?: 4000
        val status = batteryIntent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val isCharging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL

        val batteryManager = getSystemService(BATTERY_SERVICE) as? BatteryManager
        val currentUa = batteryManager?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW) ?: 0

        // RAM info
        val activityManager = getSystemService(ACTIVITY_SERVICE) as? ActivityManager
        val memoryInfo = ActivityManager.MemoryInfo()
        activityManager?.getMemoryInfo(memoryInfo)
        val totalRamMb = (memoryInfo.totalMem) / (1024 * 1024)
        val usedRamMb = (memoryInfo.totalMem - memoryInfo.availMem) / (1024 * 1024)

        // Storage info
        val statFs = StatFs(Environment.getDataDirectory().path)
        val freeStorageMb = (statFs.availableBytes) / (1024 * 1024)
        val totalStorageMb = (statFs.totalBytes) / (1024 * 1024)

        // CPU Usage calculation from /proc/stat
        val cpuUsage = readCpuUsagePercent()

        // Thermal status
        val thermalStatus = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val pm = getSystemService(POWER_SERVICE) as? PowerManager
            pm?.currentThermalStatus ?: 0
        } else 0

        val healthStatus = when {
            thermalStatus >= 3 || batteryTempC >= 45f || cpuUsage >= 85.0 -> HealthStatus.UNHEALTHY
            thermalStatus >= 2 || batteryTempC >= 40f || cpuUsage >= 70.0 || (batteryPercent < 15 && !isCharging) -> HealthStatus.DEGRADED
            else -> HealthStatus.HEALTHY
        }

        return HealthSnapshot(
            timestamp = System.currentTimeMillis(),
            batteryLevel = batteryPercent,
            batteryTempC = batteryTempC,
            batteryVoltageMv = voltageMv,
            batteryCurrentUa = currentUa,
            isCharging = isCharging,
            cpuUsagePercent = cpuUsage,
            ramUsedMb = usedRamMb,
            ramTotalMb = totalRamMb,
            storageFreeMb = freeStorageMb,
            storageTotalMb = totalStorageMb,
            thermalStatus = thermalStatus,
            healthStatus = healthStatus
        )
    }

    private fun readCpuUsagePercent(): Double {
        return try {
            val reader = RandomAccessFile("/proc/stat", "r")
            val line = reader.readLine()
            reader.close()
            if (line == null || !line.startsWith("cpu ")) return 0.0

            val tokens = line.split("\\s+".toRegex())
            if (tokens.size < 8) return 0.0

            val user = tokens[1].toLong()
            val nice = tokens[2].toLong()
            val system = tokens[3].toLong()
            val idle = tokens[4].toLong()
            val iowait = tokens[5].toLong()
            val irq = tokens[6].toLong()
            val softirq = tokens[7].toLong()

            val currentIdle = idle + iowait
            val currentTotal = user + nice + system + idle + iowait + irq + softirq

            val deltaIdle = currentIdle - previousIdleTicks
            val deltaTotal = currentTotal - previousTotalTicks

            previousIdleTicks = currentIdle
            previousTotalTicks = currentTotal

            if (deltaTotal > 0) {
                ((deltaTotal - deltaIdle) * 100.0 / deltaTotal).coerceIn(0.0, 100.0)
            } else 0.0
        } catch (_: Exception) {
            0.0
        }
    }

    private fun checkWarningThresholds(snapshot: HealthSnapshot) {
        val now = System.currentTimeMillis()
        if (now - lastWarningTimeMs < WARNING_DEBOUNCE_MS) return

        val isBatteryHot = snapshot.batteryTempC >= 40.0f
        val isCpuHigh = snapshot.cpuUsagePercent >= 70.0
        val isThermalHigh = snapshot.thermalStatus >= 2 // MODERATE or higher

        if (isBatteryHot || isCpuHigh || isThermalHigh) {
            lastWarningTimeMs = now
            val reason = when {
                isBatteryHot -> "Nhiệt độ pin quá cao (%.1f°C)".format(Locale.US, snapshot.batteryTempC)
                isThermalHigh -> "Hệ thống đang quá nhiệt (Thermal status=${snapshot.thermalStatus})"
                else -> "Mức sử dụng CPU quá cao (%.0f%%)".format(Locale.US, snapshot.cpuUsagePercent)
            }

            Log.w(TAG, "Health warning threshold exceeded: $reason")

            val proactiveEngine = ProactiveEventEngine.getInstance(applicationContext)
            val eventType = if (isBatteryHot || isThermalHigh) "THERMAL_HIGH" else "BATTERY_LOW"
            proactiveEngine.onEventOccurred(eventType, reason)
        }
    }
}
