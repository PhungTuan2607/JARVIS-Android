package com.jarvis.mobile.voice.persona

import com.jarvis.mobile.domain.context.AudioRoute
import com.jarvis.mobile.domain.context.ContextSnapshot
import com.jarvis.mobile.domain.context.PartOfDay
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PersonaPromptsTest {

    @Test
    fun `stripCitations removes single, compound, range, and fullwidth markers`() {
        val raw = "Hôm nay Hà Nội có nắng nhẹ [1][2], nhiệt độ khoảng 28 độ [1, 2]. Gió nhẹ [1-3] 【4】 ([5]) [Nguồn 6]."
        val cleaned = PersonaPrompts.stripCitations(raw)
        assertFalse(cleaned.contains("[1]"))
        assertFalse(cleaned.contains("[2]"))
        assertFalse(cleaned.contains("[1, 2]"))
        assertFalse(cleaned.contains("[1-3]"))
        assertFalse(cleaned.contains("【4】"))
        assertFalse(cleaned.contains("([5])"))
        assertFalse(cleaned.contains("[Nguồn 6]"))
        assertEquals("Hôm nay Hà Nội có nắng nhẹ, nhiệt độ khoảng 28 độ. Gió nhẹ.", cleaned)
    }

    @Test
    fun `cleanForSpeech removes both citations and markdown`() {
        val raw = "**Hôm nay** trời *đẹp* [1][2] — [xem thêm](https://example.com)."
        val spoken = PersonaPrompts.cleanForSpeech(raw)
        assertFalse(spoken.contains("*"))
        assertFalse(spoken.contains("[1]"))
        assertFalse(spoken.contains("https://"))
        assertTrue(spoken.contains("Hôm nay trời đẹp"))
        assertTrue(spoken.contains("xem thêm"))
    }

    @Test
    fun `resolveFarewell follows classic honorifics without suffix a`() {
        val owner1 = PersonaContext(ownerId = 1, isOwner = true)
        val owner2 = PersonaContext(ownerId = 2, isOwner = true)
        val guest = PersonaContext(ownerId = null, isOwner = false)

        assertEquals("Vâng, chúc ngài một buổi sáng tốt lành.", VoicePersona.resolveFarewell(owner1, hourOfDay = 8))
        assertEquals("Vâng, chúc cô chủ một buổi tối tốt lành.", VoicePersona.resolveFarewell(owner2, hourOfDay = 19))
        assertEquals("Vâng, chúc quý khách một ngày tốt lành.", VoicePersona.resolveFarewell(guest, hourOfDay = null))
        assertFalse(VoicePersona.resolveFarewell(owner1, 8).contains(" ạ"))
    }

    @Test
    fun `compact prompt includes honorific, end_conversation, and bans suffix a`() {
        val ctx = PersonaContext(ownerId = 1, isOwner = true, channel = PersonaChannel.LIVE)
        val prompt = PersonaPrompts.buildCompactSystemPrompt(ctx)
        assertTrue(prompt.contains("ngài"))
        assertTrue(prompt.contains("end_conversation"))
        assertTrue(prompt.lowercase().contains("không dùng từ \"ạ\""))
        assertTrue(prompt.length < 750)
    }

    @Test
    fun `guest context never exposes owner1 id or custom name`() {
        val guestCtx = PersonaContext(ownerId = 1, speakerName = "Hoàng", isOwner = false)
        assertEquals("quý khách", VoicePersona.resolveTitle(guestCtx))
        assertEquals("Thưa quý khách", VoicePersona.resolveCapitalizedAddress(guestCtx))
    }

    @Test
    fun `prompt version is 2_3_0 and removes hardcoded ENT joke`() {
        assertEquals("2.3.0", PersonaPrompts.PROMPT_VERSION)
        val prompt = PersonaPrompts.buildCorePersonaPrompt(PersonaContext(ownerId = 1, isOwner = true))
        assertTrue(prompt.contains("v2.3.0"))
        assertFalse(prompt.lowercase().contains("tai mũi họng"))
    }

    @Test
    fun `core and compact prompts include ContextSnapshot with compact capped to 1 line`() {
        val snapshot = ContextSnapshot(
            dayOfWeek = "Thứ Năm",
            timeFormatted = "10:15",
            partOfDay = PartOfDay.MORNING,
            batteryPercent = 80,
            isCharging = true,
            audioRoute = AudioRoute.BLUETOOTH
        )
        val ctx = PersonaContext(ownerId = 1, isOwner = true, contextSnapshot = snapshot)

        val core = PersonaPrompts.buildCorePersonaPrompt(ctx)
        assertTrue(core.contains("[NGỮ CẢNH HIỆN TẠI]"))
        assertTrue(core.contains("Pin 80% (đang sạc)"))

        val compact = PersonaPrompts.buildCompactSystemPrompt(ctx)
        val contextLines = compact.lines().filter { it.trimStart().startsWith("Bối cảnh:") }
        assertEquals(1, contextLines.size)
        assertTrue(contextLines.first().contains("Pin 80% (đang sạc)"))
    }
}
