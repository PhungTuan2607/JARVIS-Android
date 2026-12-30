package com.jarvis.mobile.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.jarvis.mobile.data.local.entity.TaskEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface TaskDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTask(task: TaskEntity)

    @Query("UPDATE tasks SET status = :status, progress = :progress, result = :result, updatedAt = :updatedAt WHERE id = :taskId")
    suspend fun updateTaskStatus(
        taskId: String,
        status: String,
        progress: Int,
        result: String?,
        updatedAt: Long = System.currentTimeMillis()
    )

    @Query("SELECT * FROM tasks WHERE status IN ('CREATED', 'RUNNING', 'WAITING_APPROVAL') ORDER BY updatedAt DESC")
    fun getActiveTasks(): Flow<List<TaskEntity>>

    @Query("SELECT * FROM tasks ORDER BY updatedAt DESC")
    fun observeAllTasks(): Flow<List<TaskEntity>>

    @Query("SELECT * FROM tasks ORDER BY updatedAt DESC")
    suspend fun getAllTasks(): List<TaskEntity>

    @Query("SELECT * FROM tasks WHERE id = :taskId LIMIT 1")
    suspend fun getTaskById(taskId: String): TaskEntity?

    @Query("DELETE FROM tasks WHERE id = :taskId")
    suspend fun deleteTaskById(taskId: String): Int

    @Query("DELETE FROM tasks WHERE status IN ('SUCCEEDED', 'FAILED', 'CANCELLED')")
    suspend fun clearFinishedTasks(): Int
}
