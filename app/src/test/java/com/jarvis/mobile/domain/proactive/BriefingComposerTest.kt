package com.jarvis.mobile.domain.proactive

import com.jarvis.mobile.domain.context.ContextSnapshot
import com.jarvis.mobile.domain.context.NextCalendarEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BriefingComposerTest {

    @Test
    fun `compose prioritizes overdue todos before calendar reminders and weather`() {
        val snapshot = ContextSnapshot(batteryPercent = 15, isCharging = false)
        val content = BriefingComposer.compose(
            type = BriefingType.MORNING,
            snapshot = snapshot,
            calendarEvents = listOf(BriefingCalendarItem("Họp sprint", "09:00")),
            todos = listOf(
                BriefingTodoItem("Nộp báo cáo thuế", isOverdue = true),
                BriefingTodoItem("Mua cà phê", isOverdue = false)
            ),
            reminders = listOf(BriefingReminderItem("Uống thuốc", "08:00")),
            weather = BriefingWeatherInfo(tempC = 28.0, summary = "Nắng nhẹ")
        )

        val categories = content.sections.map { it.category }
        assertEquals(
            listOf(
                BriefingCategory.OVERDUE_TODOS,
                BriefingCategory.CALENDAR,
                BriefingCategory.REMINDERS,
                BriefingCategory.WEATHER,
                BriefingCategory.TODOS,
                BriefingCategory.DEVICE
            ),
            categories
        )
        assertTrue(content.fallbackText.contains("Nộp báo cáo thuế"))
    }

    @Test
    fun `compose handles empty data gracefully with Vietnamese fallback`() {
        val content = BriefingComposer.compose(
            type = BriefingType.MORNING,
            snapshot = ContextSnapshot()
        )
        assertTrue(content.sections.isEmpty())
        assertTrue(content.fallbackText.contains("Chào buổi sáng"))
    }

    @Test
    fun `compose with only calendar uses snapshot nextEvent when list empty`() {
        val snapshot = ContextSnapshot(nextEvent = NextCalendarEvent("Họp nhóm", 25))
        val content = BriefingComposer.compose(
            type = BriefingType.EVENING,
            snapshot = snapshot
        )
        assertEquals(listOf(BriefingCategory.CALENDAR), content.sections.map { it.category })
        assertTrue(content.fallbackText.contains("Họp nhóm"))
    }

    @Test
    fun `compose with only overdue todos omits unrelated sections`() {
        val content = BriefingComposer.compose(
            type = BriefingType.MORNING,
            snapshot = ContextSnapshot(),
            todos = listOf(BriefingTodoItem("Gửi hợp đồng", isOverdue = true))
        )
        assertEquals(listOf(BriefingCategory.OVERDUE_TODOS), content.sections.map { it.category })
        assertTrue(content.fallbackText.contains("Gửi hợp đồng"))
    }
}
