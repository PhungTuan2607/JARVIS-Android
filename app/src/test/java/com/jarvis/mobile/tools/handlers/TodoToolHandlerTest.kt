package com.jarvis.mobile.tools.handlers

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicLong

class TodoToolHandlerTest {

    private fun createHandler() = TodoToolHandler(
        db = null,
        inMemoryTodos = CopyOnWriteArrayList(),
        nextTodoId = AtomicLong(1L),
        ioDispatcher = Dispatchers.Unconfined
    )

    @Test
    fun `add list complete and delete todo in memory`() = runTest {
        val handler = createHandler()

        val added = handler.addTodo(JSONObject().put("title", "Mua sữa"))
        assertTrue(added.data.optBoolean("success"))
        assertEquals("ALLOWED", added.auditDecision)

        val listed = handler.listTodos()
        assertEquals(1, listed.data.optInt("count"))

        val completed = handler.completeTodo(JSONObject().put("title", "sữa"))
        assertTrue(completed.data.optBoolean("success"))
        assertEquals(0, handler.listTodos().data.optInt("count"))

        val added2 = handler.addTodo(JSONObject().put("title", "Gửi báo cáo"))
        val id2 = added2.data.optLong("id")
        val deleted = handler.deleteTodo(JSONObject().put("id", id2))
        assertTrue(deleted.data.optBoolean("success"))
        assertEquals(1, deleted.data.optInt("deletedCount"))
    }

    @Test
    fun `addTodo rejects blank and sensitive titles`() = runTest {
        val handler = createHandler()

        val blank = handler.addTodo(JSONObject().put("title", "   "))
        assertFalse(blank.data.optBoolean("success"))
        assertEquals("REJECTED", blank.auditDecision)

        val sensitive = handler.addTodo(JSONObject().put("title", "Số thẻ 4111-1111-1111-1111"))
        assertFalse(sensitive.data.optBoolean("success"))
        assertEquals("REJECTED", sensitive.auditDecision)
        assertEquals("[REDACTED_SENSITIVE]", sensitive.auditInput)
    }

    @Test
    fun `complete and delete return failure when not found`() = runTest {
        val handler = createHandler()
        assertFalse(handler.completeTodo(JSONObject().put("id", 99L)).data.optBoolean("success"))
        assertFalse(handler.deleteTodo(JSONObject().put("title", "không tồn tại")).data.optBoolean("success"))
    }
}
