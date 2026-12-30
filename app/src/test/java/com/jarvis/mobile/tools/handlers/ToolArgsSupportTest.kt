package com.jarvis.mobile.tools.handlers

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ToolArgsSupportTest {

    @Test
    fun computeArgsHash_ignoresConfirmedAndKeyOrder() {
        val argsA = JSONObject().put("b", 2).put("a", "hello").put("confirmed", true)
        val argsB = JSONObject().put("a", "hello").put("b", 2).put("confirmed", false)
        assertEquals(
            ToolArgsSupport.computeArgsHash("send_email", argsA),
            ToolArgsSupport.computeArgsHash("send_email", argsB)
        )
    }

    @Test
    fun automationTimeRegex_validates24hFormat() {
        assertTrue(ToolArgsSupport.AUTOMATION_TIME_REGEX.matches("07:30"))
        assertTrue(ToolArgsSupport.AUTOMATION_TIME_REGEX.matches("23:59"))
        assertFalse(ToolArgsSupport.AUTOMATION_TIME_REGEX.matches("24:00"))
        assertFalse(ToolArgsSupport.AUTOMATION_TIME_REGEX.matches("12:60"))
    }

    @Test
    fun normalizeAutomationToolArgs_populatesReminderFallbacks() {
        val normalized = JSONObject(
            ToolArgsSupport.normalizeAutomationToolArgs(
                toolName = "set_reminder",
                rawToolArgs = """{"timeStr":"08:15"}""",
                fallbackName = "Uống nước",
                fallbackTime = "09:00"
            )
        )
        assertEquals("Uống nước", normalized.getString("title"))
        assertEquals("08:15", normalized.getString("time"))
        assertEquals("08:15", normalized.getString("reminderTime"))
    }
}
