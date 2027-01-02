package com.jarvis.mobile.tools.handlers

import com.jarvis.mobile.data.local.JarvisDatabase
import com.jarvis.mobile.data.local.entity.TodoEntity
import com.jarvis.mobile.data.security.SensitiveDataFilter
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicLong

data class TodoActionResult(
    val data: JSONObject,
    val auditInput: String,
    val auditDecision: String
)

/**
 * Modular handler for todo CRUD operations (add_todo, list_todos, complete_todo, delete_todo).
 * Supports both Room persistence via [JarvisDatabase] and in-memory fallback for unit tests.
 */
class TodoToolHandler(
    private val db: JarvisDatabase?,
    private val inMemoryTodos: CopyOnWriteArrayList<Pair<Long, String>>,
    private val nextTodoId: AtomicLong,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) {

    suspend fun addTodo(args: JSONObject): TodoActionResult {
        val title = args.optString("title").trim()

        if (title.isBlank() || title.length > 120) {
            return errorAction("Nội dung việc cần làm không hợp lệ.", title, "REJECTED")
        }

        if (SensitiveDataFilter.isSensitiveData(title)) {
            return errorAction(
                "Không thể tạo việc cần làm chứa thông tin nhạy cảm (mật khẩu/thẻ/mã OTP).",
                "[REDACTED_SENSITIVE]",
                "REJECTED"
            )
        }

        val dueAt = parseDueAt(args)
        val id = withContext(ioDispatcher) {
            db?.todoDao()?.insert(TodoEntity(title = title, dueAt = dueAt))
                ?: nextTodoId.getAndIncrement().also {
                    inMemoryTodos.add(it to title)
                }
        }

        val response = JSONObject()
            .put("success", true)
            .put("id", id)
            .put("title", title)
            .put("message", "Đã thêm việc '$title' vào danh sách cần làm.")
        if (dueAt != null) {
            response.put("dueAt", dueAt)
        }
        return TodoActionResult(
            data = response,
            auditInput = title,
            auditDecision = "ALLOWED"
        )
    }

    private fun parseDueAt(args: JSONObject): Long? {
        val raw = args.opt("dueAt") ?: args.opt("due_at") ?: args.opt("deadline") ?: return null
        return when (raw) {
            is Number -> raw.toLong().takeIf { it > 0L }
            is String -> {
                val trimmed = raw.trim()
                if (trimmed.isBlank()) return null
                trimmed.toLongOrNull()?.takeIf { it > 0L }
                    ?: runCatching { java.time.Instant.parse(trimmed).toEpochMilli() }.getOrNull()
                    ?: runCatching { java.time.OffsetDateTime.parse(trimmed).toInstant().toEpochMilli() }.getOrNull()
                    ?: runCatching {
                        java.time.LocalDateTime.parse(trimmed)
                            .atZone(java.time.ZoneId.of("Asia/Ho_Chi_Minh"))
                            .toInstant()
                            .toEpochMilli()
                    }.getOrNull()
            }
            else -> null
        }
    }

    suspend fun listTodos(): TodoActionResult {
        val pendingList = withContext(ioDispatcher) {
            db?.todoDao()?.getPending()?.map {
                JSONObject().put("id", it.id).put("title", it.title)
            } ?: inMemoryTodos.map { (id, title) ->
                JSONObject().put("id", id).put("title", title)
            }
        }

        val array = JSONArray()
        pendingList.forEach { array.put(it) }

        return TodoActionResult(
            data = JSONObject()
                .put("success", true)
                .put("count", array.length())
                .put("todos", array)
                .put(
                    "message",
                    if (array.length() == 0) "Không có việc cần làm nào chưa hoàn thành."
                    else "Danh sách các việc cần làm chưa hoàn thành."
                ),
            auditInput = "",
            auditDecision = "ALLOWED"
        )
    }

    suspend fun completeTodo(args: JSONObject): TodoActionResult {
        val idLong = parseId(args.opt("id"))
        val title = args.optString("title").trim()

        var markedId = -1L
        withContext(ioDispatcher) {
            if (idLong > 0L) {
                val updated = db?.todoDao()?.markCompleted(idLong) ?: 0
                if (updated > 0) {
                    markedId = idLong
                } else if (db == null) {
                    val match = inMemoryTodos.firstOrNull { it.first == idLong }
                    if (match != null) {
                        inMemoryTodos.remove(match)
                        markedId = match.first
                    }
                }
            } else if (title.isNotBlank()) {
                val pending = db?.todoDao()?.getPending()
                val match = pending?.firstOrNull { it.title.contains(title, ignoreCase = true) }
                if (match != null) {
                    db.todoDao().markCompleted(match.id)
                    markedId = match.id
                } else {
                    val inMemMatch = inMemoryTodos.firstOrNull { it.second.contains(title, ignoreCase = true) }
                    if (inMemMatch != null) {
                        inMemoryTodos.remove(inMemMatch)
                        markedId = inMemMatch.first
                    }
                }
            }
        }

        val data = if (markedId > 0L) {
            JSONObject()
                .put("success", true)
                .put("id", markedId)
                .put("message", "Đã đánh dấu hoàn thành việc cần làm.")
        } else {
            JSONObject()
                .put("success", false)
                .put("message", "Không tìm thấy việc cần làm phù hợp để hoàn thành.")
        }

        return TodoActionResult(
            data = data,
            auditInput = "id=$idLong, title=$title",
            auditDecision = "ALLOWED"
        )
    }

    suspend fun deleteTodo(args: JSONObject): TodoActionResult {
        val idLong = parseId(args.opt("id"))
        val title = args.optString("title").trim()

        val data = try {
            var deletedCount = 0
            if (db != null) {
                withContext(ioDispatcher) {
                    if (idLong > 0L) {
                        deletedCount = db.todoDao().deleteById(idLong)
                    } else if (title.isNotBlank()) {
                        deletedCount = db.todoDao().deleteByTitle(title)
                    }
                }
            } else {
                val before = inMemoryTodos.size
                if (idLong > 0L) {
                    inMemoryTodos.removeAll { it.first == idLong }
                } else if (title.isNotBlank()) {
                    inMemoryTodos.removeAll { it.second.contains(title, ignoreCase = true) }
                }
                deletedCount = before - inMemoryTodos.size
            }

            if (deletedCount > 0) {
                JSONObject()
                    .put("success", true)
                    .put("deletedCount", deletedCount)
                    .put("title", title)
                    .put("message", "Đã xóa việc cần làm khỏi danh sách.")
            } else {
                JSONObject()
                    .put("success", false)
                    .put("message", "Không tìm thấy việc cần làm để xóa.")
            }
        } catch (e: Exception) {
            JSONObject()
                .put("success", false)
                .put("message", "Lỗi khi xóa việc cần làm: ${e.message}")
        }

        return TodoActionResult(
            data = data,
            auditInput = "id=$idLong, title=$title",
            auditDecision = "ALLOWED"
        )
    }

    private fun parseId(raw: Any?): Long = when (raw) {
        is Number -> raw.toLong()
        is String -> raw.toLongOrNull() ?: -1L
        else -> -1L
    }

    private fun errorAction(message: String, auditInput: String, decision: String): TodoActionResult =
        TodoActionResult(
            data = JSONObject().put("success", false).put("message", message),
            auditInput = auditInput,
            auditDecision = decision
        )
}
