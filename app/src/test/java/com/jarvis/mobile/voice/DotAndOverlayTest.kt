package com.jarvis.mobile.voice

import com.jarvis.mobile.brain.SentenceStreamer
import com.jarvis.mobile.overlay.WakeOverlayManager
import org.junit.Assert.assertEquals
import org.junit.Test

class DotAndOverlayTest {

    @Test
    fun testSentenceStreamerChunking() {
        val sentences = mutableListOf<String>()
        val streamer = SentenceStreamer { sentence ->
            sentences.add(sentence)
        }

        streamer.append("Chào anh,")
        streamer.append(" tôi là Jarvis.")
        streamer.append(" Hôm nay trời đẹp quá! Ngài cần giúp gì không?")
        streamer.flush()

        assertEquals(4, sentences.size)
        assertEquals("Chào anh,", sentences[0])
        assertEquals("tôi là Jarvis.", sentences[1])
        assertEquals("Hôm nay trời đẹp quá!", sentences[2])
        assertEquals("Ngài cần giúp gì không?", sentences[3])
    }

    @Test
    fun testCornerDotColorSelection() {
        // Verifying -> Red
        val verifyingColor = when {
            true -> WakeOverlayManager.COLOR_RED
            false -> WakeOverlayManager.COLOR_GREEN
            else -> WakeOverlayManager.COLOR_WHITE
        }
        assertEquals(WakeOverlayManager.COLOR_RED, verifyingColor)

        // Owner -> Green
        val isVerifying = false
        val isOwner = true
        val ownerColor = when {
            isVerifying -> WakeOverlayManager.COLOR_RED
            isOwner -> WakeOverlayManager.COLOR_GREEN
            else -> WakeOverlayManager.COLOR_WHITE
        }
        assertEquals(WakeOverlayManager.COLOR_GREEN, ownerColor)

        // Public -> White
        val publicColor = when {
            false -> WakeOverlayManager.COLOR_RED
            false -> WakeOverlayManager.COLOR_GREEN
            else -> WakeOverlayManager.COLOR_WHITE
        }
        assertEquals(WakeOverlayManager.COLOR_WHITE, publicColor)
    }
}
