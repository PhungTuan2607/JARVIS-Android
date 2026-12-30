package com.jarvis.mobile.voice.verifier

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MultiSpeakerDiarizerTest {

    @Test
    fun identifiesEnrolledOwnersFirst() {
        val diarizer = MultiSpeakerDiarizer(ownerThreshold = 0.62f)
        diarizer.registerOwner(1, floatArrayOf(1f, 0f, 0f, 0f))
        diarizer.registerOwner(2, floatArrayOf(0f, 1f, 0f, 0f))

        val m1 = diarizer.identify(floatArrayOf(0.95f, 0.1f, 0f, 0f))
        val m2 = diarizer.identify(floatArrayOf(0.05f, 0.98f, 0f, 0f))

        assertTrue(m1.isOwner)
        assertEquals(1, m1.ownerId)
        assertEquals("OWNER_1", m1.speakerLabel)

        assertTrue(m2.isOwner)
        assertEquals(2, m2.ownerId)
        assertEquals("OWNER_2", m2.speakerLabel)
    }

    @Test
    fun clustersMultipleGuestsAndResetsSession() {
        val diarizer = MultiSpeakerDiarizer(ownerThreshold = 0.62f, guestThreshold = 0.58f)
        diarizer.registerOwner(1, floatArrayOf(1f, 0f, 0f, 0f))

        val g1First = diarizer.identify(floatArrayOf(0f, 0f, 1f, 0f))
        val g2First = diarizer.identify(floatArrayOf(0f, 0f, 0f, 1f))
        val g1Again = diarizer.identify(floatArrayOf(0f, 0f, 0.92f, 0.15f))

        assertFalse(g1First.isOwner)
        assertTrue(g1First.isNewGuest)
        assertEquals("GUEST_1", g1First.speakerLabel)

        assertTrue(g2First.isNewGuest)
        assertEquals("GUEST_2", g2First.speakerLabel)

        assertFalse(g1Again.isNewGuest)
        assertEquals("GUEST_1", g1Again.speakerLabel)
        assertEquals(2, diarizer.activeGuestCount())

        diarizer.resetSession()
        assertEquals(0, diarizer.activeGuestCount())
    }
}
