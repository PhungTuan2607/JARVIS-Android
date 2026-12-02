package com.jarvis.mobile.voice

import com.jarvis.mobile.voice.tts.VoiceProfileManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class VoiceProfileManagerTest {

    @Test
    fun testVoiceProfiles() {
        val manager = VoiceProfileManager(context = null)
        assertNotNull(manager)

        val butler = VoiceProfileManager.BUTLER_MALE
        assertEquals("butler_male", butler.id)
        assertEquals(0.92f, butler.pitch, 0.001f)

        val night = VoiceProfileManager.NIGHT_MODE
        assertEquals(0.85f, night.speed, 0.001f)
    }
}
