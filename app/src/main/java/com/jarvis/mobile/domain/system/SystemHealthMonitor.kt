package com.jarvis.mobile.domain.system

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager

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

    open fun getBatteryLevel(): Int = context?.let { getBatteryLevel(it) } ?: 100

    open fun isThermalThrottled(): Boolean = context?.let { isThermalThrottled(it) } ?: false

    open fun getAvailableRam(): Long = context?.let { getAvailableRam(it) } ?: 0L

    open fun getThermalStatus(): Int = context?.let { getThermalStatus(it) } ?: 0

    open fun getThermalStatus(context: Context): Int {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            return 0
        }
        val powerManager = context.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return 0
        return powerManager.currentThermalStatus
    }

    open fun getPerformanceMode(): DevicePerformanceMode =
        context?.let { getPerformanceMode(it) } ?: DevicePerformanceMode.NORMAL

    open fun getPerformanceMode(context: Context): DevicePerformanceMode {
        val battery = getBatteryLevel(context)
        val thermalStatus = getThermalStatus(context)

        if (thermalStatus >= PowerManager.THERMAL_STATUS_SEVERE || battery <= 15) {
            return DevicePerformanceMode.BLOCKED
        }

        if (thermalStatus >= PowerManager.THERMAL_STATUS_MODERATE || battery <= 30) {
            return DevicePerformanceMode.DEGRADED
        }

        return DevicePerformanceMode.NORMAL
    }

    open fun getBatteryLevel(context: Context): Int {
        val batteryManager = context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
        val capacity = batteryManager?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: -1
        if (capacity in 0..100) {
            return capacity
        }
        val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
        return if (level >= 0 && scale > 0) {
            ((level * 100f) / scale).toInt().coerceIn(0, 100)
        } else {
            100
        }
    }

    open fun isThermalThrottled(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            return false
        }
        val powerManager = context.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return false
        return powerManager.currentThermalStatus >= PowerManager.THERMAL_STATUS_MODERATE
    }

    open fun getAvailableRam(context: Context): Long {
        val activityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return 0L
        val memoryInfo = ActivityManager.MemoryInfo()
        activityManager.getMemoryInfo(memoryInfo)
        return memoryInfo.availMem
    }
}
