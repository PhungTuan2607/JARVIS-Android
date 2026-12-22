package com.jarvis.mobile.voice

import com.jarvis.mobile.brain.SentenceStreamer
import com.jarvis.mobile.voice.persona.VoicePersona
import org.junit.Assert.assertEquals
import org.junit.Test

class PersonaAndChunkingTest {

    @Test
    fun testVoicePersonaResolution() {
        assertEquals("ngài", VoicePersona.resolveOwnerTitle(1))
        assertEquals("cô chủ", VoicePersona.resolveOwnerTitle(2))
        assertEquals("quý khách", VoicePersona.resolveOwnerTitle(null))

        assertEquals("thưa ngài", VoicePersona.resolveAddress(1))
        assertEquals("thưa cô chủ", VoicePersona.resolveAddress(2))
        assertEquals("thưa quý khách", VoicePersona.resolveAddress(null))

        assertEquals("Thưa ngài", VoicePersona.resolveCapitalizedAddress(1))
        assertEquals("Thưa cô chủ", VoicePersona.resolveCapitalizedAddress(2))
        assertEquals("Thưa quý khách", VoicePersona.resolveCapitalizedAddress(null))

        // Custom name "Anh" test
        assertEquals("Anh", VoicePersona.resolveOwnerTitle(1, "Anh"))
        assertEquals("thưa Anh", VoicePersona.resolveAddress(1, "Anh"))
        assertEquals("Thưa Anh", VoicePersona.resolveCapitalizedAddress(1, "Anh"))
    }

    @Test
    fun testSentenceStreamerNoCommaSplit() {
        val sentences = mutableListOf<String>()
        val streamer = SentenceStreamer { sentence ->
            sentences.add(sentence)
        }

        streamer.append("Dạ thưa ngài, hôm nay thời tiết ở Hà Nội rất đẹp, không có mưa.")
        streamer.append(" Ngài có muốn tôi đặt lịch nhắc nhở không?")
        streamer.flush()

        assertEquals(2, sentences.size)
        assertEquals("Dạ thưa ngài, hôm nay thời tiết ở Hà Nội rất đẹp, không có mưa.", sentences[0])
        assertEquals("Ngài có muốn tôi đặt lịch nhắc nhở không?", sentences[1])
    }
}
