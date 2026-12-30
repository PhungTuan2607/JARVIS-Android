package com.jarvis.mobile.reminder

import org.junit.Assert.assertEquals
import org.junit.Test

class AlarmReceiverTest {

    @Test
    fun buildsNotificationAndTtsTextFromReminderTitle() {
        assertEquals(
            "Đến giờ: uống nước",
            AlarmReceiver.buildReminderNotificationText("uống nước")
        )
        assertEquals(
            "Thưa quý khách, đã đến giờ: uống nước",
            AlarmReceiver.buildReminderTtsText("uống nước")
        )
    }

    @Test
    fun stripsCreationAnnouncementIfPresentInLegacyMessage() {
        val raw = "Thưa ngài, đã đặt nhắc nhở uống nước vào lúc 15:00"
        assertEquals("uống nước", AlarmReceiver.extractReminderName(raw))
        assertEquals("Đến giờ: uống nước", AlarmReceiver.buildReminderNotificationText(raw))
        assertEquals("Thưa quý khách, đã đến giờ: uống nước", AlarmReceiver.buildReminderTtsText(raw))
    }

    @Test
    fun fallsBackCleanlyWhenMessageIsBlankOrNull() {
        assertEquals(
            "Đến giờ: nhắc nhở của chủ nhân",
            AlarmReceiver.buildReminderNotificationText(null)
        )
        assertEquals(
            "Thưa quý khách, đã đến giờ: nhắc nhở của chủ nhân",
            AlarmReceiver.buildReminderTtsText("   ")
        )
    }
}
