package com.jarvis.mobile.domain.context

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ContextSnapshotTest {

    @Test
    fun `empty snapshot produces empty prompt line`() {
        val snapshot = ContextSnapshot()
        assertEquals("", snapshot.toPromptLine())
        assertEquals("", snapshot.toPromptLine(maxLines = 1, maxChars = 160))
    }

    @Test
    fun `toPromptLine includes only non-null fields and respects 3 lines and under 300 chars`() {
        val snapshot = ContextSnapshot(
            timestampMillis = 1_700_000_000_000L,
            timeFormatted = "09:30",
            partOfDay = PartOfDay.MORNING,
            dayOfWeek = "Thứ Hai",
            batteryPercent = 72,
            isCharging = true,
            audioRoute = AudioRoute.BLUETOOTH,
            nextEvent = NextCalendarEvent(title = "Họp nhóm sáng", minutesUntil = 25),
            overdueTodoCount = 2,
            upcomingRemindersCount2h = 1,
            isQuietHours = false,
            weatherTempC = 28.4,
            weatherSummary = "Ít mây"
        )

        val text = snapshot.toPromptLine()
        val lines = text.lines()

        assertTrue(lines.size <= 3)
        assertTrue(text.length < 300)
        assertTrue(text.contains("Thứ Hai"))
        assertTrue(text.contains("09:30"))
        assertTrue(text.contains("buổi sáng"))
        assertTrue(text.contains("Pin 72% (đang sạc)"))
        assertTrue(text.contains("Bluetooth"))
        assertTrue(text.contains("28°C"))
        assertTrue(text.contains("Họp nhóm sáng"))
        assertTrue(text.contains("còn 25 phút"))
        assertTrue(text.contains("Việc quá hạn: 2"))
        assertTrue(text.contains("Nhắc nhở 2h tới: 1"))
        assertFalse(text.contains("giờ yên lặng"))
    }

    @Test
    fun `toPromptLine with null optional fields skips them cleanly`() {
        val snapshot = ContextSnapshot(
            batteryPercent = 18,
            isCharging = null,
            audioRoute = null,
            nextEvent = null,
            overdueTodoCount = 0,
            upcomingRemindersCount2h = 0,
            weatherTempC = null,
            weatherSummary = null
        )

        val text = snapshot.toPromptLine()
        assertEquals("Pin 18%", text)
        assertFalse(text.contains("null"))
        assertFalse(text.contains("đang sạc"))
        assertFalse(text.contains("Việc quá hạn"))
        assertFalse(text.contains("Nhắc nhở"))
    }

    @Test
    fun `toPromptLine enforces maxChars limit strictly`() {
        val snapshot = ContextSnapshot(
            dayOfWeek = "Thứ Tư",
            timeFormatted = "14:00",
            partOfDay = PartOfDay.AFTERNOON,
            isQuietHours = true,
            batteryPercent = 55,
            isCharging = true,
            audioRoute = AudioRoute.HEADSET,
            weatherTempC = 33.0,
            weatherSummary = "Nắng nóng kéo dài suốt cả buổi chiều và độ ẩm rất cao",
            nextEvent = NextCalendarEvent(
                title = "Cuộc họp tổng kết dự án quý rất dài với nhiều nội dung quan trọng",
                minutesUntil = 15
            ),
            overdueTodoCount = 5,
            upcomingRemindersCount2h = 3
        )

        val limited = snapshot.toPromptLine(maxLines = 3, maxChars = 120)
        assertTrue(limited.length < 120)
        assertTrue(limited.endsWith("…"))
    }

    @Test
    fun `toPromptLine single-line mode returns at most 1 line`() {
        val snapshot = ContextSnapshot(
            dayOfWeek = "Thứ Bảy",
            timeFormatted = "21:15",
            partOfDay = PartOfDay.EVENING,
            batteryPercent = 40,
            audioRoute = AudioRoute.SPEAKER,
            nextEvent = NextCalendarEvent("Đi bộ", 45)
        )

        val compact = snapshot.toPromptLine(maxLines = 1, maxChars = 160)
        assertEquals(1, compact.lines().size)
        assertTrue(compact.length < 160)
        assertTrue(compact.contains("Pin 40%"))
    }

    @Test
    fun `isWithinQuietHours handles overnight and daytime windows`() {
        assertTrue(ContextSnapshot.isWithinQuietHours(22, 7, 23))
        assertTrue(ContextSnapshot.isWithinQuietHours(22, 7, 6))
        assertFalse(ContextSnapshot.isWithinQuietHours(22, 7, 12))
        assertTrue(ContextSnapshot.isWithinQuietHours(13, 15, 14))
        assertFalse(ContextSnapshot.isWithinQuietHours(-1, -1, 2))
    }
}
