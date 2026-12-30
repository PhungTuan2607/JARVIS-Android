package com.jarvis.mobile.data.repository

import com.jarvis.mobile.data.local.dao.ChatDao
import com.jarvis.mobile.data.local.entity.ChatMessageEntity
import com.jarvis.mobile.data.local.entity.QuickCallEntity
import com.jarvis.mobile.data.local.entity.SessionEntity
import com.jarvis.mobile.domain.repository.ChatRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatRepositoryTest {

    @Test
    fun test30MinInactivityRule() {
        val now = 1_000_000_000L
        val oldLastAt = now - (31L * 60 * 1000) // 31 minutes ago

        val oldSession = SessionEntity(
            id = 1L,
            title = "Đoạn chat cũ",
            startedAt = oldLastAt,
            lastAt = oldLastAt,
            expiresAt = oldLastAt + ChatRepository.THIRTY_DAYS_MS
        )

        // If time elapsed > 30 minutes, a new session must be created
        val isInactive = (now - oldSession.lastAt) >= ChatRepository.SESSION_INACTIVITY_MS
        assertTrue(isInactive)
    }

    @Test
    fun testQuickCallExpirationThreshold() {
        val now = 1_000_000_000L
        val oldQuickCall = QuickCallEntity(
            id = 1L,
            question = "Thời tiết",
            answer = "Trời nắng 28 độ",
            at = now - (25L * 60 * 60 * 1000) // 25 hours ago
        )

        val threshold = now - ChatRepository.TWENTY_FOUR_HOURS_MS
        val isExpired = oldQuickCall.at < threshold
        assertTrue(isExpired)
    }

    @Test
    fun testSessionResumeExpirationReset() {
        val now = 1_000_000_000L
        val session = SessionEntity(
            id = 10L,
            title = "Học tập",
            startedAt = now - 5_000_000L,
            lastAt = now - 1_000_000L,
            expiresAt = now + 1_000_000L
        )

        val resumed = session.copy(
            lastAt = now,
            expiresAt = now + ChatRepository.THIRTY_DAYS_MS
        )

        assertEquals(now, resumed.lastAt)
        assertEquals(now + ChatRepository.THIRTY_DAYS_MS, resumed.expiresAt)
    }

    @Test
    fun testComputeFallbackTitleDoesNotOverwriteExistingOrGeneratedTitle() {
        // First message replaces default title
        val first = ChatRepositoryImpl.computeFallbackTitle(
            question = "Hôm nay thời tiết Hà Nội thế nào?",
            currentTitle = ChatRepository.DEFAULT_SESSION_TITLE,
            titleGenerated = false
        )
        assertEquals("Hôm nay thời tiết Hà Nội ...", first)

        // Subsequent message must NOT overwrite the already-set fallback title
        val second = ChatRepositoryImpl.computeFallbackTitle(
            question = "Ngày mai thì sao?",
            currentTitle = first,
            titleGenerated = false
        )
        assertEquals(first, second)

        // AI-generated or manually renamed title must NOT be overwritten
        val aiTitle = ChatRepositoryImpl.computeFallbackTitle(
            question = "Câu hỏi mới",
            currentTitle = ChatRepository.DEFAULT_SESSION_TITLE,
            titleGenerated = true
        )
        assertEquals(ChatRepository.DEFAULT_SESSION_TITLE, aiTitle)
    }
}
