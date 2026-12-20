package com.jarvis.mobile.domain.task

import com.jarvis.mobile.data.local.dao.TaskDao
import com.jarvis.mobile.data.local.entity.TaskEntity
import com.jarvis.mobile.domain.model.AgentPlan
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import java.util.UUID

class TaskManager(
    private val taskDao: TaskDao? = null
) {

    suspend fun createTask(title: String, plan: AgentPlan? = null): String {
        val taskId = UUID.randomUUID().toString()
        val now = System.currentTimeMillis()
        val task = TaskEntity(
            id = taskId,
            title = title.ifBlank { "Tác vụ chạy ngầm" },
            status = "CREATED",
            progress = 0,
            result = null,
            createdAt = now,
            updatedAt = now,
            plan = plan
        )
        taskDao?.insertTask(task)
        return taskId
    }

    suspend fun updateTask(
        taskId: String,
        status: String,
        progress: Int,
        result: String? = null,
        plan: AgentPlan? = null
    ) {
        val now = System.currentTimeMillis()
        val existing = taskDao?.getTaskById(taskId)
        if (existing != null) {
            val updated = existing.copy(
                status = status,
                progress = progress,
                result = result ?: existing.result,
                plan = plan ?: existing.plan,
                updatedAt = now
            )
            taskDao.insertTask(updated)
        } else {
            taskDao?.updateTaskStatus(
                taskId = taskId,
                status = status,
                progress = progress,
                result = result,
                updatedAt = now
            )
        }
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
