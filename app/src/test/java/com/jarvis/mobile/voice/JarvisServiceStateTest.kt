package com.jarvis.mobile.voice

import com.jarvis.mobile.voice.service.JarvisService
import com.jarvis.mobile.voice.service.JarvisState
import org.junit.Assert
import org.junit.Assert.assertEquals
import org.junit.Test

class JarvisServiceStateTest {

    @Test
    fun testJarvisStateRepresentations() {
        val standby: JarvisState = JarvisState.Standby
        val handoff: JarvisState = JarvisState.Handoff
        val listening = JarvisState.Listening("Xin chào")
        val thinking = JarvisState.Thinking("Thời tiết hôm nay")
        val speaking = JarvisState.Speaking("Trời nắng đẹp")
        val muted: JarvisState = JarvisState.Muted
        val error = JarvisState.Error("Lỗi kết nối")

        assertEquals("Xin chào", listening.partialText)
        assertEquals("Thời tiết hôm nay", thinking.prompt)
        assertEquals("Trời nắng đẹp", speaking.text)
        assertEquals("Lỗi kết nối", error.message)

        assertEquals(JarvisState.Standby, standby)
        assertEquals(JarvisState.Handoff, handoff)
        assertEquals(JarvisState.Muted, muted)
    }

    @Test
    fun testIsSleepCommandValidation() {
        // Positive sleep commands
        Assert.assertTrue(JarvisService.isSleepCommand("ngủ đi"))
        Assert.assertTrue(JarvisService.isSleepCommand("tắt mic"))
        Assert.assertTrue(JarvisService.isSleepCommand("đi ngủ đi"))
        Assert.assertTrue(JarvisService.isSleepCommand("tắt micro"))
        Assert.assertTrue(JarvisService.isSleepCommand("mute"))

        // Negative sleep commands (extra text, reminders, times)
        Assert.assertFalse(JarvisService.isSleepCommand("nhắc anh đi ngủ lúc 11 giờ"))
        Assert.assertFalse(JarvisService.isSleepCommand("khi nào anh đi ngủ thì nhắc nhé"))
        Assert.assertFalse(JarvisService.isSleepCommand("bật nhạc ru ngủ"))
        Assert.assertFalse(JarvisService.isSleepCommand("tắt mic lúc 10h"))
    }

    @Test
    fun testJarvisServiceConstantsAndActions() {
        assertEquals("com.jarvis.mobile.action.START", JarvisService.ACTION_START)
        assertEquals("com.jarvis.mobile.action.STOP", JarvisService.ACTION_STOP)
        assertEquals("com.jarvis.mobile.action.TOGGLE_MUTE", JarvisService.ACTION_TOGGLE_MUTE)
        assertEquals("com.jarvis.mobile.action.TOGGLE_LIVE_MODE", JarvisService.ACTION_TOGGLE_LIVE_MODE)
        assertEquals("com.jarvis.mobile.action.TOGGLE_WAKE", JarvisService.ACTION_TOGGLE_WAKE)
    }
}
