package com.jarvis.mobile.brain

import com.jarvis.mobile.reminder.ReminderScheduler
import com.jarvis.mobile.tools.ToolExecutor
import com.jarvis.mobile.voice.stt.CustomVocabularyCorrector
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime

class TwentyCommandsTest {

    private val fixedClock = Clock.fixed(
        Instant.parse("2026-11-26T01:21:00Z"),
        ZoneId.of("Asia/Ho_Chi_Minh")
    )

    @Test
    fun runTwentyCommandsSuite() = runBlocking {
        val toolExecutor = ToolExecutor(clock = fixedClock)
        val corrector = CustomVocabularyCorrector(db = null)

        // 1. Time
        val timeRes = toolExecutor.execute("get_current_time", JSONObject(), isOwner = true)
        assertTrue(timeRes.data.optBoolean("success"))

        // 2. Add & List & Complete & Delete Todo
        val addTodoRes = toolExecutor.execute("add_todo", JSONObject().put("title", "Sửa lỗi VS Code"), isOwner = true)
        assertTrue(addTodoRes.data.optBoolean("success"))

        val listTodoRes = toolExecutor.execute("list_todos", JSONObject(), isOwner = true)
        assertTrue(listTodoRes.data.optBoolean("success"))
        assertTrue(listTodoRes.data.optJSONArray("todos")?.length() == 1)

        val todoId = listTodoRes.data.getJSONArray("todos").getJSONObject(0).getLong("id")
        val completeRes = toolExecutor.execute("complete_todo", JSONObject().put("id", todoId), isOwner = true)
        assertTrue(completeRes.data.optBoolean("success"))

        val completeMissingRes = toolExecutor.execute("complete_todo", JSONObject().put("id", 99999L), isOwner = true)
        assertFalse(completeMissingRes.data.optBoolean("success"))

        // 3. Delete Todo requires confirmation without isSessionApproved
        toolExecutor.execute("add_todo", JSONObject().put("title", "Sửa lỗi VS Code"), isOwner = true)
        val deleteNeedsConfirm = toolExecutor.execute("delete_todo", JSONObject().put("title", "Sửa lỗi VS Code"), isOwner = true)
        assertFalse(deleteNeedsConfirm.data.optBoolean("success"))
        assertTrue(deleteNeedsConfirm.data.optBoolean("requires_confirmation"))

        val deleteConfirmed = toolExecutor.execute(
            "delete_todo",
            JSONObject().put("title", "Sửa lỗi VS Code"),
            isOwner = true,
            isSessionApproved = true
        )
        assertTrue(deleteConfirmed.data.optBoolean("success"))

        // 4. Notes (in-memory fallback without Room db)
        val addNoteRes = toolExecutor.execute(
            "add_note",
            JSONObject().put("title", "MySQL config").put("content", "Port 3306"),
            isOwner = true
        )
        assertTrue(addNoteRes.data.optBoolean("success"))

        val listNotesRes = toolExecutor.execute("list_notes", JSONObject(), isOwner = true)
        assertTrue(listNotesRes.data.optBoolean("success"))

        // 7. Custom vocabulary STT correction
        assertEquals("mở VS Code", corrector.correct("mở vi es cốt"))
        assertEquals("học Laravel", corrector.correct("học la ra ven"))
    }

    @Test
    fun testClockTimeCalculationsCrossingMidnight() {
        val midnightClock = Clock.fixed(
            Instant.parse("2026-11-25T16:55:00Z"),
            ZoneId.of("Asia/Ho_Chi_Minh")
        )
        val toolExecutor = ToolExecutor(clock = midnightClock)

        val scheduler = ReminderScheduler(null, midnightClock)
        val targetEpoch = scheduler.parseTargetTime("06:00") ?: error("Parse time failed")
        val targetDateTime = ZonedDateTime.ofInstant(
            Instant.ofEpochMilli(targetEpoch),
            ZoneId.of("Asia/Ho_Chi_Minh")
        )

        assertEquals(26, targetDateTime.dayOfMonth)
        assertEquals(6, targetDateTime.hour)
    }
}
