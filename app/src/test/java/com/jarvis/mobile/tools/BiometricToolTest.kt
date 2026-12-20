package com.jarvis.mobile.tools

import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class BiometricToolTest {

    private lateinit var toolExecutor: ToolExecutor

    @Before
    fun setUp() {
        toolExecutor = ToolExecutor()
    }

    @Test
    fun testLevel3ToolRequiresBiometric() = runBlocking {
        val result = toolExecutor.execute(
            name = "wipe_data",
            args = JSONObject(),
            isOwner = true,
            isSessionApproved = false
        )

        assertFalse(result.data.optBoolean("success", false))
        assertTrue(result.data.optBoolean("requires_confirmation", false))
        assertTrue(result.data.optBoolean("requires_biometric", false))
        assertEquals("wipe_data", result.data.optString("toolName"))
    }

    @Test
    fun testExecuteAfterBiometricBypassesTwoFactor() = runBlocking {
        val result = toolExecutor.executeAfterBiometric(
            name = "wipe_data",
            args = JSONObject(),
            isOwner = true
        )

        // When biometric is verified, level 3 tool evaluates as ALLOWED (or tries to execute)
        assertFalse(result.data.optBoolean("requires_biometric", false))
    }
}
