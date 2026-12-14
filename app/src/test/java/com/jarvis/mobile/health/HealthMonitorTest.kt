package com.jarvis.mobile.health

import android.content.Context
import com.jarvis.mobile.data.local.dao.CapabilityGapDao
import com.jarvis.mobile.data.local.dao.HealthSnapshotDao
import com.jarvis.mobile.data.local.dao.LogDao
import com.jarvis.mobile.data.local.entity.CapabilityGapEntity
import com.jarvis.mobile.data.local.entity.LogEntity
import com.jarvis.mobile.domain.health.HealthMonitor
import com.jarvis.mobile.domain.health.HealthStatus
import com.jarvis.mobile.ui.home.formatLastError
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Before
import org.junit.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever

class HealthMonitorTest {

    private val context: Context = mock()
    private val healthSnapshotDao: HealthSnapshotDao = mock()
    private val capabilityGapDao: CapabilityGapDao = mock()
    private val logDao: LogDao = mock()

    private lateinit var healthMonitor: HealthMonitor

    @Before
    fun setUp() {
        healthMonitor = HealthMonitor(context, healthSnapshotDao, capabilityGapDao, logDao)
    }

    @Test
    fun testCollectSnapshotHealthy() = runBlocking {
        whenever(logDao.getRecent(100)).thenReturn(emptyList())
        whenever(healthSnapshotDao.insert(any())).thenReturn(1L)

        val snapshot = healthMonitor.collectSnapshot()

        assertNotNull(snapshot)
        assertEquals(HealthStatus.HEALTHY, snapshot.healthStatus)
        assertEquals(0.0, snapshot.errorRate, 0.001)
    }

    @Test
    fun testDetectCapabilityGapsSeverityThresholds() = runBlocking {
        val now = System.currentTimeMillis()
        val logs = listOf(
            LogEntity(id = 1, userId = "owner", action = "place_call", details = "", riskLevel = 0, decision = "ERROR", result = "ERROR: Failed", timestamp = now),
            LogEntity(id = 2, userId = "owner", action = "place_call", details = "", riskLevel = 0, decision = "ERROR", result = "ERROR: Failed", timestamp = now),
            LogEntity(id = 3, userId = "owner", action = "place_call", details = "", riskLevel = 0, decision = "ERROR", result = "ERROR: Failed", timestamp = now),
            LogEntity(id = 4, userId = "owner", action = "place_call", details = "", riskLevel = 0, decision = "ERROR", result = "ERROR: Failed", timestamp = now)
        )

        whenever(logDao.getRecent(500)).thenReturn(logs)
        whenever(capabilityGapDao.getByName("place_call")).thenReturn(null)
        whenever(capabilityGapDao.insert(any())).thenReturn(1L)
        val mockGap = CapabilityGapEntity(
            id = 1L, capabilityName = "place_call", description = "Lỗi", frequency = 4, severity = "MEDIUM"
        )
        whenever(capabilityGapDao.getAll()).thenReturn(listOf(mockGap))

        val gaps = healthMonitor.detectCapabilityGaps()

        assertEquals(1, gaps.size)
        assertEquals("place_call", gaps[0].capabilityName)
        assertEquals(4, gaps[0].frequency)
        assertEquals("MEDIUM", gaps[0].severity)
    }

    @Test
    fun testFormatLastErrorJson() {
        val rawJson = """{"ok":false,"success":false,"error":{"code":"invalid_params","message":"Mã lỗi tham số"}}"""
        val formatted = formatLastError(rawJson)
        assertEquals("Tham số không hợp lệ: Mã lỗi tham số", formatted)
    }

    @Test
    fun testFormatLastErrorPlainString() {
        val plainText = "Lỗi kết nối mạng đến server"
        val formatted = formatLastError(plainText)
        assertEquals("Lỗi kết nối mạng đến server", formatted)
    }
}
