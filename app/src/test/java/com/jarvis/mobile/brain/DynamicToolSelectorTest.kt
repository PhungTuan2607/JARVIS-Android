package com.jarvis.mobile.brain

import com.jarvis.mobile.domain.brain.ToolDef
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DynamicToolSelectorTest {

    private fun tool(name: String) = ToolDef(
        name = name,
        description = name,
        parameters = JSONObject().put("type", "object")
    )

    private val sampleTools = listOf(
        tool("get_current_time"),
        tool("web_search"),
        tool("knowledge_search"),
        tool("remember"),
        tool("set_reminder"),
        tool("set_alarm"),
        tool("analyze_screen"),
        tool("read_screen_content"),
        tool("read_health_summary"),
        tool("place_call"),
        tool("create_workflow_graph"),
        tool("get_weather")
    )

    @Test
    fun selectsScreenToolsAndCoreToolsForTranslateQuery() {
        val selected = DynamicToolSelector.selectTools("dịch màn hình này sang tiếng Việt", sampleTools)
        val names = selected.map { it.name }.toSet()

        assertTrue(names.contains("analyze_screen"))
        assertTrue(names.contains("read_screen_content"))
        assertTrue(names.contains("get_current_time"))
        assertFalse(names.contains("read_health_summary"))
        assertFalse(names.contains("place_call"))
    }

    @Test
    fun selectsReminderToolsForScheduleQuery() {
        val selected = DynamicToolSelector.selectTools("nhắc tôi uống nước lúc 9 giờ", sampleTools)
        val names = selected.map { it.name }.toSet()

        assertTrue(names.contains("set_reminder"))
        assertTrue(names.contains("set_alarm"))
        assertFalse(names.contains("analyze_screen"))
    }

    @Test
    fun fallsBackToAllToolsForAmbiguousQuery() {
        val selected = DynamicToolSelector.selectTools("giúp tôi cái này chút", sampleTools)
        assertEquals(sampleTools.size, selected.size)
    }
}
