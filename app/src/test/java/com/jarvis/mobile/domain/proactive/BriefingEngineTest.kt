package com.jarvis.mobile.domain.proactive

import com.jarvis.mobile.domain.brain.Brain
import com.jarvis.mobile.domain.context.ContextSnapshot
import com.jarvis.mobile.domain.context.ContextSnapshotProvider
import com.jarvis.mobile.domain.model.BrainReply
import com.jarvis.mobile.domain.repository.SettingsRepository
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import java.time.Clock
import java.time.Instant
import java.time.ZoneId

class BriefingEngineTest {

    private val zone = ZoneId.of("Asia/Ho_Chi_Minh")
    // 2027-01-02 08:00:00 +07:00
    private val morningClock: Clock = Clock.fixed(Instant.parse("2027-01-02T01:00:00Z"), zone)

    private fun fakeSnapshotProvider() = object : ContextSnapshotProvider {
        override suspend fun getSnapshot() = ContextSnapshot(batteryPercent = 80, isCharging = false)
    }

    @Test
    fun `morning briefing runs at most once per day`() = runTest {
        val settings: SettingsRepository = mock()
        whenever(settings.isUserMuted()).thenReturn(false)
        whenever(settings.getBriefingSuppressedDate()).thenReturn(null)
        whenever(settings.getQuietHours()).thenReturn(22 to 7)
        whenever(settings.getLastBriefingDate("MORNING")).thenReturn(null, "2027-01-02")

        val spoken = mutableListOf<String>()
        val engine = BriefingEngine(
            contextSnapshotProvider = fakeSnapshotProvider(),
            settingsRepository = settings,
            clock = morningClock,
            speakCallback = { spoken += it }
        )

        val first = engine.onOwnerAuthenticated(isOwner = true)
        val second = engine.onOwnerAuthenticated(isOwner = true)

        assertTrue(first.spoken)
        assertTrue(first.usedFallback)
        assertFalse(second.spoken)
        assertEquals("already_run_today", second.skipReason)
        assertEquals(1, spoken.size)
        verify(settings).saveLastBriefingDate("MORNING", "2027-01-02")
    }

    @Test
    fun `briefing respects quiet hours`() = runTest {
        val settings: SettingsRepository = mock()
        whenever(settings.isUserMuted()).thenReturn(false)
        whenever(settings.getBriefingSuppressedDate()).thenReturn(null)
        whenever(settings.getLastBriefingDate("MORNING")).thenReturn(null)
        whenever(settings.getQuietHours()).thenReturn(6 to 10)

        val engine = BriefingEngine(
            contextSnapshotProvider = fakeSnapshotProvider(),
            settingsRepository = settings,
            clock = morningClock
        )

        val res = engine.onOwnerAuthenticated(isOwner = true)
        assertFalse(res.spoken)
        assertEquals("quiet_hours", res.skipReason)
    }

    @Test
    fun `briefing skips non-owner speaker`() = runTest {
        val settings: SettingsRepository = mock()
        val engine = BriefingEngine(
            contextSnapshotProvider = fakeSnapshotProvider(),
            settingsRepository = settings,
            clock = morningClock
        )

        val res = engine.onOwnerAuthenticated(isOwner = false)
        assertFalse(res.spoken)
        assertEquals("not_owner", res.skipReason)
        verify(settings, never()).saveLastBriefingDate(any(), any())
    }

    @Test
    fun `briefing falls back to Vietnamese template when Brain throws`() = runTest {
        val settings: SettingsRepository = mock()
        whenever(settings.isUserMuted()).thenReturn(false)
        whenever(settings.getBriefingSuppressedDate()).thenReturn(null)
        whenever(settings.getLastBriefingDate("MORNING")).thenReturn(null)
        whenever(settings.getQuietHours()).thenReturn(22 to 7)

        val brain: Brain = mock()
        whenever(brain.ask(any())).thenThrow(RuntimeException("quota exceeded"))

        val engine = BriefingEngine(
            contextSnapshotProvider = fakeSnapshotProvider(),
            settingsRepository = settings,
            brain = brain,
            dataLoader = {
                BriefingDataBundle(todos = listOf(BriefingTodoItem("Gửi email khách hàng", isOverdue = true)))
            },
            clock = morningClock
        )

        val res = engine.onOwnerAuthenticated(isOwner = true)
        assertTrue(res.spoken)
        assertTrue(res.usedFallback)
        assertTrue(res.text!!.contains("Gửi email khách hàng"))
    }

    @Test
    fun `briefing skips when in call or external media playing`() = runTest {
        val settings: SettingsRepository = mock()
        val inCallEngine = BriefingEngine(
            contextSnapshotProvider = fakeSnapshotProvider(),
            settingsRepository = settings,
            isInCallProvider = { true },
            clock = morningClock
        )
        assertEquals("in_call", inCallEngine.trigger(BriefingType.MORNING, isOwner = true).skipReason)

        val mediaEngine = BriefingEngine(
            contextSnapshotProvider = fakeSnapshotProvider(),
            settingsRepository = settings,
            isExternalMediaPlayingProvider = { true },
            clock = morningClock
        )
        assertEquals("media_playing", mediaEngine.trigger(BriefingType.MORNING, isOwner = true).skipReason)
    }

    @Test
    fun `stop command suppresses briefing for the day`() = runTest {
        val settings: SettingsRepository = mock()
        val engine = BriefingEngine(
            contextSnapshotProvider = fakeSnapshotProvider(),
            settingsRepository = settings,
            clock = morningClock
        )
        assertTrue(engine.isStopCommand("thôi đủ rồi"))
        engine.suppressToday()
        verify(settings).saveBriefingSuppressedDate("2027-01-02")
    }

    @Test
    fun `policy engine registers get_briefing as LEVEL_0_VIEW`() {
        val policy = com.jarvis.mobile.policy.PolicyEngine()
        assertEquals(com.jarvis.mobile.policy.RiskLevel.LEVEL_0_VIEW, policy.getRiskLevel("get_briefing"))
    }

    @Test
    fun `manual briefing works outside morning window`() = runTest {
        val eveningClock = Clock.fixed(Instant.parse("2027-01-02T14:00:00Z"), zone) // 21:00 +07:00
        val settings: SettingsRepository = mock()
        val engine = BriefingEngine(
            contextSnapshotProvider = fakeSnapshotProvider(),
            settingsRepository = settings,
            clock = eveningClock
        )
        val autoRes = engine.onOwnerAuthenticated(isOwner = true)
        assertFalse(autoRes.spoken)
        assertEquals("outside_morning_window", autoRes.skipReason)

        val manualRes = engine.trigger(BriefingType.MORNING, isOwner = true, manual = true)
        assertTrue(manualRes.spoken)
    }
}
