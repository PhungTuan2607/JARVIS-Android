package com.jarvis.mobile.tools.handlers

import org.junit.Assert.assertEquals
import org.junit.Test

class DurationToolUtilsTest {

    @Test
    fun parseDurationSeconds_handlesPlainSeconds() {
        assertEquals(0, DurationToolUtils.parseDurationSeconds(""))
        assertEquals(45, DurationToolUtils.parseDurationSeconds("45"))
        assertEquals(120, DurationToolUtils.parseDurationSeconds(" 120 "))
    }

    @Test
    fun parseDurationSeconds_handlesVietnameseAndEnglishUnits() {
        assertEquals(3600, DurationToolUtils.parseDurationSeconds("1 giờ"))
        assertEquals(90, DurationToolUtils.parseDurationSeconds("1 phút 30 giây"))
        assertEquals(5400, DurationToolUtils.parseDurationSeconds("1h 30m"))
        assertEquals(7325, DurationToolUtils.parseDurationSeconds("2 hours 2 min 5 seconds"))
    }

    @Test
    fun formatDurationVi_formatsCompositeDurations() {
        assertEquals("0 giây", DurationToolUtils.formatDurationVi(0))
        assertEquals("45 giây", DurationToolUtils.formatDurationVi(45))
        assertEquals("1 phút 30 giây", DurationToolUtils.formatDurationVi(90))
        assertEquals("1 giờ 1 phút 5 giây", DurationToolUtils.formatDurationVi(3665))
    }
}
