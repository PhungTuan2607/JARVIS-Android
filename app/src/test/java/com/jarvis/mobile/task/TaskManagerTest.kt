package com.jarvis.mobile.task

import com.jarvis.mobile.data.local.dao.TaskDao
import com.jarvis.mobile.data.local.entity.TaskEntity
import com.jarvis.mobile.domain.task.TaskManager
import com.jarvis.mobile.tools.ToolExecutor
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TaskManagerTest {

    private class FakeTaskDao : TaskDao {
        val tasks = mutableMapOf<String, TaskEntity>()

        override suspend fun insertTask(task: TaskEntity) {
            tasks[task.id] = task
        }

        override suspend fun updateTaskStatus(
            taskId: String,
            status: String,
            progress: Int,
            result: String?,
            updatedAt: Long
        ) {
            val existing = tasks[taskId]
            if (existing != null) {
                tasks[taskId] = existing.copy(
                    status = status,
                    progress = progress,
                    result = result,
                    updatedAt = updatedAt
                )
            }
        }

        override fun getActiveTasks(): Flow<List<TaskEntity>> {
            return flowOf(tasks.values.filter { it.status in listOf("CREATED", "RUNNING", "WAITING_APPROVAL") })
        }

        override fun observeAllTasks(): Flow<List<TaskEntity>> {
            return flowOf(tasks.values.toList())
        }

        override suspend fun getAllTasks(): List<TaskEntity> = tasks.values.toList()

        override suspend fun getTaskById(taskId: String): TaskEntity? = tasks[taskId]

        override suspend fun deleteTaskById(taskId: String): Int {
            return if (tasks.remove(taskId) != null) 1 else 0
        }

        override suspend fun clearFinishedTasks(): Int {
            val finishedStatuses = setOf("SUCCEEDED", "FAILED", "CANCELLED")
            val toRemove = tasks.values.filter { it.status in finishedStatuses }.map { it.id }
            toRemove.forEach { tasks.remove(it) }
            return toRemove.size
        }
    }

    @Test
    fun `createTask inserts new task with CREATED status`() = runBlocking {
        val fakeDao = FakeTaskDao()
        val manager = TaskManager(fakeDao)

        val taskId = manager.createTask("Nghiên cứu thị trường")
        assertNotNull(taskId)

        val stored = fakeDao.getTaskById(taskId)
        assertNotNull(stored)
        assertEquals("Nghiên cứu thị trường", stored?.title)
        assertEquals("CREATED", stored?.status)
        assertEquals(0, stored?.progress)
    }

    @Test
    fun `updateTask updates progress and result correctly`() = runBlocking {
        val fakeDao = FakeTaskDao()
        val manager = TaskManager(fakeDao)

        val taskId = manager.createTask("Viết báo cáo")
        manager.updateTask(taskId, "RUNNING", 50)

        var stored = fakeDao.getTaskById(taskId)
        assertEquals("RUNNING", stored?.status)
        assertEquals(50, stored?.progress)

        manager.updateTask(taskId, "SUCCEEDED", 100, "Hoàn tất báo cáo")
        stored = fakeDao.getTaskById(taskId)
        assertEquals("SUCCEEDED", stored?.status)
        assertEquals(100, stored?.progress)
        assertEquals("Hoàn tất báo cáo", stored?.result)
    }

    @Test
    fun `execute_long_task tool creates task and returns success`() = runBlocking {
        val fakeDao = FakeTaskDao()
        val manager = TaskManager(fakeDao)
        val toolExecutor = ToolExecutor(db = null, taskManager = manager)

        val args = JSONObject().put("title", "Tác vụ thử nghiệm")
        val res = toolExecutor.execute("execute_long_task", args, isOwner = true)

        assertTrue(res.data.optBoolean("success"))
        val taskId = res.data.optString("taskId")
        assertTrue(taskId.isNotBlank())

        val stored = fakeDao.getTaskById(taskId)
        assertNotNull(stored)
        assertEquals("Tác vụ thử nghiệm", stored?.title)
    }
}
