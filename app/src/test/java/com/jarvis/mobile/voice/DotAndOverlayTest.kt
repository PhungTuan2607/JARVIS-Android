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

        assertEquals(3, sentences.size)
        assertEquals("Chào anh, tôi là Jarvis.", sentences[0])
        assertEquals("Hôm nay trời đẹp quá!", sentences[1])
        assertEquals("Ngài cần giúp gì không?", sentences[2])
    }

    @Test
    fun testDynamicIslandCanonicalPalette() {
        assertEquals(0xFF3FA9FF.toInt(), WakeOverlayManager.COLOR_BLUE)
        assertEquals(0xFF9B5AFF.toInt(), WakeOverlayManager.COLOR_PURPLE)
        assertEquals(0xFFFF8A3D.toInt(), WakeOverlayManager.COLOR_ORANGE)
        assertEquals(0xFF00E0B0.toInt(), WakeOverlayManager.COLOR_TEAL)
        assertEquals(0xFF36C99A.toInt(), WakeOverlayManager.COLOR_GREEN)
    }
}
