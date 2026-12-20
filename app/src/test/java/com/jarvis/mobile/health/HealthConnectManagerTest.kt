package com.jarvis.mobile.health

import android.content.Context
import com.jarvis.mobile.domain.health.HealthConnectManager
import com.jarvis.mobile.domain.health.HealthConnectUnavailableException
import com.jarvis.mobile.domain.health.HealthPermissionMissingException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.mockito.kotlin.mock

class HealthConnectManagerTest {

    private val context: Context = mock()
    private lateinit var healthConnectManager: HealthConnectManager

    @Before
    fun setUp() {
        healthConnectManager = HealthConnectManager(context)
    }

    @Test
    fun testGetRequiredPermissions() {
        val permissions = healthConnectManager.getRequiredPermissions()
        assertEquals(3, permissions.size)
        assertTrue(permissions.contains("android.permission.health.READ_STEPS"))
        assertTrue(permissions.contains("android.permission.health.READ_HEART_RATE"))
        assertTrue(permissions.contains("android.permission.health.READ_SLEEP"))
    }

    @Test
    fun testIsAvailableReturnsFalseWhenSdkNotInstalled() {
        val available = healthConnectManager.isAvailable()
        assertFalse(available)
    }

    @Test(expected = HealthConnectUnavailableException::class)
    fun testReadStepsThrowsUnavailableExceptionWhenNotAvailable() = runBlocking {
        healthConnectManager.readStepsLast24h()
        Unit
    }

    @Test(expected = HealthConnectUnavailableException::class)
    fun testReadHeartRateThrowsUnavailableExceptionWhenNotAvailable() = runBlocking {
        healthConnectManager.readAvgHeartRateLast24h()
        Unit
    }

    @Test(expected = HealthConnectUnavailableException::class)
    fun testReadSleepThrowsUnavailableExceptionWhenNotAvailable() = runBlocking {
        healthConnectManager.readSleepLast24h()
        Unit
    }

    @Test(expected = HealthConnectUnavailableException::class)
    fun testReadHealthSummaryThrowsUnavailableExceptionWhenNotAvailable() = runBlocking {
        healthConnectManager.readHealthSummary()
        Unit
    }
}
