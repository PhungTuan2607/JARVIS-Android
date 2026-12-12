package com.jarvis.mobile.domain.task

import com.jarvis.mobile.data.local.dao.TaskDao
import com.jarvis.mobile.data.local.entity.TaskEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import java.util.UUID

class TaskManager(
    private val taskDao: TaskDao? = null
) {

    suspend fun createTask(title: String): String {
        val taskId = UUID.randomUUID().toString()
        val now = System.currentTimeMillis()
        val task = TaskEntity(
            id = taskId,
            title = title.ifBlank { "Tác vụ chạy ngầm" },
            status = "CREATED",
            progress = 0,
            result = null,
            createdAt = now,
            updatedAt = now
        )
        taskDao?.insertTask(task)
        return taskId
    }

    suspend fun updateTask(taskId: String, status: String, progress: Int, result: String? = null) {
        val now = System.currentTimeMillis()
        taskDao?.updateTaskStatus(
            taskId = taskId,
            status = status,
            progress = progress,
            result = result,
            updatedAt = now
        )
    }

    fun observeActiveTasks(): Flow<List<TaskEntity>> {
        return taskDao?.getActiveTasks() ?: emptyFlow()
    }

    fun observeAllTasks(): Flow<List<TaskEntity>> {
        return taskDao?.observeAllTasks() ?: emptyFlow()
    }

    suspend fun getAllTasks(): List<TaskEntity> {
        return taskDao?.getAllTasks().orEmpty()
    }
}
