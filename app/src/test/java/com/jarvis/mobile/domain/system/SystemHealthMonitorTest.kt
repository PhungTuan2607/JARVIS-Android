package com.jarvis.mobile.domain.system

import android.app.ActivityManager
import android.content.Context
import android.os.BatteryManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.doAnswer
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever

class SystemHealthMonitorTest {

    @Test
    fun getBatteryLevelReturnsCapacityFromBatteryManager() {
        val batteryManager: BatteryManager = mock()
        whenever(batteryManager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)).thenReturn(72)

        val context: Context = mock()
        whenever(context.getSystemService(Context.BATTERY_SERVICE)).thenReturn(batteryManager)

        val monitor = SystemHealthMonitor(context)
        assertEquals(72, monitor.getBatteryLevel(context))
        assertEquals(72, monitor.getBatteryLevel())
    }

    @Test
    fun getBatteryLevelDefaultsTo100WhenUnavailable() {
        val context: Context = mock()
        whenever(context.getSystemService(Context.BATTERY_SERVICE)).thenReturn(null)
        whenever(context.registerReceiver(any(), any())).thenReturn(null)

        val monitor = SystemHealthMonitor(context)
        assertEquals(100, monitor.getBatteryLevel(context))
    }

    @Test
    fun getAvailableRamReturnsAvailMemFromActivityManager() {
        val activityManager: ActivityManager = mock()
        doAnswer { invocation ->
            val info = invocation.getArgument<ActivityManager.MemoryInfo>(0)
            info.availMem = 4_294_967_296L // 4 GB
            null
        }.whenever(activityManager).getMemoryInfo(any())

        val context: Context = mock()
        whenever(context.getSystemService(Context.ACTIVITY_SERVICE)).thenReturn(activityManager)

        val monitor = SystemHealthMonitor(context)
        assertEquals(4_294_967_296L, monitor.getAvailableRam(context))
        assertEquals(4_294_967_296L, monitor.getAvailableRam())
    }

    @Test
    fun isThermalThrottledReturnsFalseWhenContextHasNoPowerManagerOrPreQ() {
        val context: Context = mock()
        whenever(context.getSystemService(Context.POWER_SERVICE)).thenReturn(null)

        val monitor = SystemHealthMonitor(context)
        assertFalse(monitor.isThermalThrottled(context))
    }

    @Test
    fun getPerformanceModeReturnsBlockedWhenBatteryIs15OrLess() {
        val batteryManager: BatteryManager = mock()
        whenever(batteryManager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)).thenReturn(10)

        val context: Context = mock()
        whenever(context.getSystemService(Context.BATTERY_SERVICE)).thenReturn(batteryManager)
        whenever(context.getSystemService(Context.POWER_SERVICE)).thenReturn(null)

        val monitor = SystemHealthMonitor(context)
        assertEquals(DevicePerformanceMode.BLOCKED, monitor.getPerformanceMode(context))
    }

    @Test
    fun getPerformanceModeReturnsDegradedWhenBatteryIs30OrLess() {
        val batteryManager: BatteryManager = mock()
        whenever(batteryManager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)).thenReturn(25)

        val context: Context = mock()
        whenever(context.getSystemService(Context.BATTERY_SERVICE)).thenReturn(batteryManager)
        whenever(context.getSystemService(Context.POWER_SERVICE)).thenReturn(null)

        val monitor = SystemHealthMonitor(context)
        assertEquals(DevicePerformanceMode.DEGRADED, monitor.getPerformanceMode(context))
    }

    @Test
    fun getPerformanceModeReturnsNormalWhenBatteryIsHighAndThermalIsNone() {
        val batteryManager: BatteryManager = mock()
        whenever(batteryManager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)).thenReturn(80)

        val context: Context = mock()
        whenever(context.getSystemService(Context.BATTERY_SERVICE)).thenReturn(batteryManager)
        whenever(context.getSystemService(Context.POWER_SERVICE)).thenReturn(null)

        val monitor = SystemHealthMonitor(context)
        assertEquals(DevicePerformanceMode.NORMAL, monitor.getPerformanceMode(context))
    }
}
