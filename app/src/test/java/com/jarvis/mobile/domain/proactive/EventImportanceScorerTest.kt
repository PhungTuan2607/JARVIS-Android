package com.jarvis.mobile.domain.proactive

import com.jarvis.mobile.domain.context.ContextSnapshot
import com.jarvis.mobile.domain.context.NextCalendarEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EventImportanceScorerTest {

    @Test
    fun `battery 4 percent scores higher than 19 percent and bypasses cooldown`() {
        val low4 = EventImportanceScorer.score(
            eventType = "BATTERY_LOW",
            value = "4",
            millisSinceLastSameType = 30_000L
        )
        val low19 = EventImportanceScorer.score(
            eventType = "BATTERY_LOW",
            value = "19",
            millisSinceLastSameType = 30_000L
        )
        assertTrue(low4.score > low19.score)
        assertEquals(ProactiveDecision.SPEAK_NOW, low4.decision)
        assertTrue(low4.suggestionOnly)
    }

    @Test
    fun `charging reduces battery low score`() {
        val unplug = EventImportanceScorer.score("BATTERY_LOW", "15", ContextSnapshot(isCharging = false))
        val charging = EventImportanceScorer.score("BATTERY_LOW", "15", ContextSnapshot(isCharging = true))
        assertTrue(charging.score < unplug.score)
        assertFalse(charging.suggestionOnly)
    }

    @Test
    fun `upcoming calendar event boosts battery low score`() {
        val noEvent = EventImportanceScorer.score("BATTERY_LOW", "18", ContextSnapshot())
        val withEvent = EventImportanceScorer.score(
            "BATTERY_LOW",
            "18",
            ContextSnapshot(nextEvent = NextCalendarEvent("Họp", 20))
        )
        assertTrue(withEvent.score > noEvent.score)
    }

    @Test
    fun `repeated low-score events are penalized and skipped`() {
        val first = EventImportanceScorer.score("POWER_CONNECTED", "", recentRepeatCount = 0)
        val repeated = EventImportanceScorer.score("POWER_CONNECTED", "", recentRepeatCount = 2)
        assertTrue(repeated.score < first.score)
        assertEquals(ProactiveDecision.SKIP, repeated.decision)
    }

    @Test
    fun `banking and important message notifications are never dropped or grouped`() {
        val bankIn = EventImportanceScorer.score("NOTIFICATION_TRANSACTION_IN", millisSinceLastSameType = 5_000L)
        val bankOut = EventImportanceScorer.score("NOTIFICATION_TRANSACTION_OUT", millisSinceLastSameType = 5_000L)
        val missedCall = EventImportanceScorer.score("NOTIFICATION_MISSED_CALL", millisSinceLastSameType = 5_000L)
        val realMsg = EventImportanceScorer.score("NOTIFICATION_REAL_MESSAGE")
        val ad = EventImportanceScorer.score("NOTIFICATION_ADVERTISEMENT")

        assertEquals(ProactiveDecision.SPEAK_NOW, bankIn.decision)
        assertEquals(ProactiveDecision.SPEAK_NOW, bankOut.decision)
        assertEquals(ProactiveDecision.SPEAK_NOW, missedCall.decision)
        assertEquals(ProactiveDecision.SPEAK_NOW, realMsg.decision)
        assertEquals(ProactiveDecision.SKIP, ad.decision)
    }

    @Test
    fun `summarizeGroupedEvents combines events into single Vietnamese sentence`() {
        val summary = EventImportanceScorer.summarizeGroupedEvents(
            listOf("NOTIFICATION:zalo", "NOTIFICATION:mail", "NETWORK_LOST"),
            addressTitle = "Anh"
        )
        assertTrue(summary.contains("2 lần thông báo mới"))
        assertTrue(summary.contains("mất kết nối mạng"))
    }
}
