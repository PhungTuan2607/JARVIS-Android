package com.jarvis.mobile.tools

import android.content.Context
import com.jarvis.mobile.domain.repository.SettingsRepository
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Test
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever

class HealthConnectToolTest {

    private val context: Context = mock()
    private val settingsRepository: SettingsRepository = mock()
    private lateinit var toolExecutor: ToolExecutor

    @Before
    fun setUp() {
        toolExecutor = ToolExecutor(
            context = context,
            settingsRepository = settingsRepository
        )
    }

    @Test
    fun testReadHealthSummaryDeniedForNonOwner() = runBlocking {
        val result = toolExecutor.execute(
            name = "read_health_summary",
            args = JSONObject(),
            isOwner = false,
            isSessionApproved = true
        )

        assertFalse(result.data.optBoolean("success", false))
        val message = result.data.optString("message", "")
        assert(message.contains("bị từ chối") || message.contains("riêng tư"))
    }

    @Test
    fun testReadHealthSummaryReturnsErrorWhenDisabledInSettings() = runBlocking {
        whenever(settingsRepository.isHealthConnectEnabled()).thenReturn(false)

        val result = toolExecutor.execute(
            name = "read_health_summary",
            args = JSONObject(),
            isOwner = true,
            isSessionApproved = true
        )

        assertFalse(result.data.optBoolean("success", false))
        assertEquals("Người dùng chưa bật tính năng đọc sức khỏe trong Cài đặt.", result.data.optString("message"))
    }

    @Test
    fun testReadHealthSummaryReturnsErrorWhenUnavailableOnDevice() = runBlocking {
        whenever(settingsRepository.isHealthConnectEnabled()).thenReturn(true)

        val result = toolExecutor.execute(
            name = "read_health_summary",
            args = JSONObject(),
            isOwner = true,
            isSessionApproved = true
        )

        assertFalse(result.data.optBoolean("success", false))
        assertEquals("Health Connect không khả dụng trên thiết bị này.", result.data.optString("message"))
    }
}
