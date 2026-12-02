package com.jarvis.mobile.reminder

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime

class ReminderSchedulerTest {

    // Fixed clock at 2026-11-26 08:00:00 ICT (+07:00)
    private val fixedInstant = Instant.parse("2026-11-26T01:00:00Z") // 08:00 ICT
    private val zoneId = ZoneId.of("Asia/Ho_Chi_Minh")
    private val clock = Clock.fixed(fixedInstant, zoneId)
    private val scheduler = ReminderScheduler(context = null, clock = clock)

    private fun epochToZdt(epochMillis: Long): ZonedDateTime {
        return ZonedDateTime.ofInstant(Instant.ofEpochMilli(epochMillis), zoneId)
    }

    @Test
    fun testParseTargetTime12GioDem() {
        val epoch = scheduler.parseTargetTime("12 giờ đêm")
        assertNotNull(epoch)
        val zdt = epochToZdt(epoch!!)
        assertEquals(0, zdt.hour)
        assertEquals(0, zdt.minute)
    }

    @Test
    fun testParseTargetTime1GioTrua() {
        val epoch = scheduler.parseTargetTime("1 giờ trưa")
        assertNotNull(epoch)
        val zdt = epochToZdt(epoch!!)
        assertEquals(13, zdt.hour)
        assertEquals(0, zdt.minute)
    }

    @Test
    fun testParseTargetTime12GioTrua() {
        val epoch = scheduler.parseTargetTime("12 giờ trưa")
        assertNotNull(epoch)
        val zdt = epochToZdt(epoch!!)
        assertEquals(12, zdt.hour)
        assertEquals(0, zdt.minute)
    }

    @Test
    fun testParseTargetTime12GioSang() {
        val epoch = scheduler.parseTargetTime("12 giờ sáng")
        assertNotNull(epoch)
        val zdt = epochToZdt(epoch!!)
        assertEquals(0, zdt.hour)
        assertEquals(0, zdt.minute)
    }

    @Test
    fun testParseTargetTime7GioSang() {
        val epoch = scheduler.parseTargetTime("7 giờ sáng")
        assertNotNull(epoch)
        val zdt = epochToZdt(epoch!!)
        assertEquals(7, zdt.hour)
        assertEquals(0, zdt.minute)
    }

    @Test
    fun testParseTargetTime7GioToi() {
        val epoch = scheduler.parseTargetTime("7 giờ tối")
        assertNotNull(epoch)
        val zdt = epochToZdt(epoch!!)
        assertEquals(19, zdt.hour)
        assertEquals(0, zdt.minute)
    }

    @Test
    fun testParseTargetTime12Colon00Dem() {
        val epoch = scheduler.parseTargetTime("12:00 đêm")
        assertNotNull(epoch)
        val zdt = epochToZdt(epoch!!)
        assertEquals(0, zdt.hour)
        assertEquals(0, zdt.minute)
    }

    @Test
    fun testParseTargetTime1Colon00Trua() {
        val epoch = scheduler.parseTargetTime("1:00 trưa")
        assertNotNull(epoch)
        val zdt = epochToZdt(epoch!!)
        assertEquals(13, zdt.hour)
        assertEquals(0, zdt.minute)
    }

    @Test
    fun testParseTargetTimeRelativeMinutes() {
        val epoch = scheduler.parseTargetTime(timeInput = null, minutesOffset = 15L)
        assertNotNull(epoch)
        val zdt = epochToZdt(epoch!!)
        assertEquals(8, zdt.hour)
        assertEquals(15, zdt.minute)
    }

    @Test
    fun testParseTargetTimeExplicitHourMinute() {
        val epoch = scheduler.parseTargetTime(timeInput = null, explicitHour = 15, explicitMinute = 30)
        assertNotNull(epoch)
        val zdt = epochToZdt(epoch!!)
        assertEquals(15, zdt.hour)
        assertEquals(30, zdt.minute)
    }
}
