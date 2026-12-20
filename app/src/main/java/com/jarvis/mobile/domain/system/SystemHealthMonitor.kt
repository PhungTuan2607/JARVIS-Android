package com.jarvis.mobile.domain.system

import android.app.ActivityManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import android.util.Log
import com.jarvis.mobile.data.local.dao.LogDao
import com.jarvis.mobile.data.local.entity.SystemHealthSnapshot
import com.jarvis.mobile.domain.health.HealthStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

enum class DevicePerformanceMode {
    NORMAL,
    DEGRADED,
    BLOCKED
}

/**
 * Monitors device health metrics: battery level, thermal throttling status, and available RAM.
 */
open class SystemHealthMonitor(
    private val context: Context? = null
) {
    private val _healthSnapshotFlow = MutableStateFlow(createCurrentSnapshot())
    val healthSnapshotFlow: StateFlow<SystemHealthSnapshot> = _healthSnapshotFlow.asStateFlow()

    private var monitorJob: Job? = null
    private var receiver: BroadcastReceiver? = null

    fun startMonitoring(scope: CoroutineScope) {
        val ctx = context ?: return
        if (monitorJob != null) return

        receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context?, intent: Intent?) {
                updateSnapshot()
            }
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_BATTERY_CHANGED)
            addAction(Intent.ACTION_POWER_CONNECTED)
            addAction(Intent.ACTION_POWER_DISCONNECTED)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                addAction(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED)
            }
        }
        try {
            ctx.registerReceiver(receiver, filter)
        } catch (e: Exception) {
            Log.w("SystemHealthMonitor", "Failed to register battery/power receiver: ${e.message}")
        }

        monitorJob = scope.launch(Dispatchers.IO) {
            while (isActive) {
                updateSnapshot()
                delay(5_000L)
            }
        }
    }

    fun stopMonitoring() {
        monitorJob?.cancel()
        monitorJob = null
        receiver?.let {
            try {
                context?.unregisterReceiver(it)
            } catch (_: Exception) {}
        }
        receiver = null
    }

    fun updateSnapshot(logDao: LogDao? = null): SystemHealthSnapshot {
        val snapshot = createCurrentSnapshot(logDao)
        _healthSnapshotFlow.value = snapshot
        return snapshot
    }

    fun createCurrentSnapshot(logDao: LogDao? = null): SystemHealthSnapshot {
        val (usedMb, totalMb) = context?.let { getRamInfo(it) } ?: Pair(0L, 0L)
        val (batteryPercent, isCharging, _) = context?.let { getBatteryStatus(it) } ?: Triple(100, false, false)
        val thermal = context?.let { getThermalStatus(it) } ?: 0
        val network = context?.let { getNetworkStatus(it) } ?: "CONNECTED"

        val healthStatus = when {
            thermal >= 4 -> HealthStatus.UNHEALTHY
            thermal >= 2 || (batteryPercent < 15 && !isCharging) -> HealthStatus.DEGRADED
            else -> HealthStatus.HEALTHY
        }

        return SystemHealthSnapshot(
            timestamp = System.currentTimeMillis(),
            cpuUsage = 0.0,
            ramUsedMb = usedMb,
            ramTotalMb = totalMb,
            batteryPercent = batteryPercent,
            isCharging = isCharging,
            thermalStatus = thermal,
            networkStatus = network,
            activeProvider = "Gemini",
            errorRate = 0.0,
            lastError = "",
            healthStatus = healthStatus
        )
    }

    open fun getBatteryStatus(): Triple<Int, Boolean, Boolean> =
        context?.let { getBatteryStatus(it) } ?: Triple(100, false, false)

    open fun getBatteryStatus(context: Context): Triple<Int, Boolean, Boolean> {
        val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val status = intent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val isCharging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL

        val batteryManager = context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
        val capacity = batteryManager?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: -1
        val percent = if (capacity in 0..100) {
            capacity
        } else {
            val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
            val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
            if (level >= 0 && scale > 0) {
                ((level * 100f) / scale).toInt().coerceIn(0, 100)
            } else {
                100
            }
        }
        val isLow = percent < 15
        return Triple(percent, isCharging, isLow)
    }

    open fun getBatteryLevel(): Int = getBatteryStatus().first

    open fun getBatteryLevel(context: Context): Int = getBatteryStatus(context).first

    open fun getRamInfo(): Pair<Long, Long> = context?.let { getRamInfo(it) } ?: Pair(0L, 0L)

    open fun getRamInfo(context: Context): Pair<Long, Long> {
        val activityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return Pair(0L, 0L)
        val memoryInfo = ActivityManager.MemoryInfo()
        activityManager.getMemoryInfo(memoryInfo)
        val totalMb = memoryInfo.totalMem / (1024 * 1024)
        val usedMb = (memoryInfo.totalMem - memoryInfo.availMem) / (1024 * 1024)
        return Pair(usedMb, totalMb)
    }

    open fun getAvailableRam(): Long = context?.let { getAvailableRam(it) } ?: 0L

    open fun getAvailableRam(context: Context): Long {
        val (usedMb, totalMb) = getRamInfo(context)
        return (totalMb - usedMb).coerceAtLeast(0L)
    }

    open fun getThermalStatus(): Int = context?.let { getThermalStatus(it) } ?: 0

    open fun getThermalStatus(context: Context): Int {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            return 0
        }
        val powerManager = context.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return 0
        return powerManager.currentThermalStatus
    }

    open fun isThermalThrottled(): Int = context?.let { isThermalThrottled(it) } ?: 0

    open fun isThermalThrottled(context: Context): Int {
        return getThermalStatus(context)
    }

    open fun getNetworkStatus(context: Context): String {
        val connectivityManager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        val activeNetwork = connectivityManager?.activeNetwork
        val capabilities = connectivityManager?.getNetworkCapabilities(activeNetwork)
        return when {
            capabilities == null -> "DISCONNECTED"
            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "WIFI"
            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "CELLULAR"
            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "ETHERNET"
            else -> "CONNECTED"
        }
    }

    open fun getPerformanceMode(): DevicePerformanceMode =
        context?.let { getPerformanceMode(it) } ?: DevicePerformanceMode.NORMAL

    open fun getPerformanceMode(context: Context): DevicePerformanceMode {
        val (battery, isCharging, _) = getBatteryStatus(context)
        val thermalStatus = getThermalStatus(context)

        if (thermalStatus >= 4 || (battery < 15 && !isCharging)) {
            return DevicePerformanceMode.BLOCKED
        }

        if (thermalStatus >= 2 || battery <= 30) {
            return DevicePerformanceMode.DEGRADED
        }

        return DevicePerformanceMode.NORMAL
    }
}
