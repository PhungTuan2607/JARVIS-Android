package com.jarvis.mobile.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.jarvis.mobile.data.local.entity.WorkflowEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface WorkflowDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertWorkflow(workflow: WorkflowEntity)

    @Update
    suspend fun updateWorkflow(workflow: WorkflowEntity)

    @Query("UPDATE workflows SET isEnabled = :isEnabled WHERE id = :id")
    suspend fun updateEnabledStatus(id: String, isEnabled: Boolean)

    @Query("UPDATE workflows SET lastRunAt = :lastRunAt WHERE id = :id")
    suspend fun updateLastRunAt(id: String, lastRunAt: Long)

    @Query("UPDATE workflows SET graphJson = :graphJson WHERE id = :id")
    suspend fun updateGraphJson(id: String, graphJson: String?)

    @Query("DELETE FROM workflows WHERE id = :id")
    suspend fun deleteWorkflow(id: String)

    @Query("SELECT * FROM workflows WHERE id = :id LIMIT 1")
    suspend fun getWorkflowById(id: String): WorkflowEntity?

    @Query("SELECT * FROM workflows WHERE name = :name LIMIT 1")
    suspend fun getWorkflowByName(name: String): WorkflowEntity?

    @Query("SELECT * FROM workflows WHERE isEnabled = 1")
    suspend fun getEnabledWorkflows(): List<WorkflowEntity>

    @Query("SELECT * FROM workflows ORDER BY createdAt DESC")
    fun observeAllWorkflows(): Flow<List<WorkflowEntity>>

    @Query("SELECT * FROM workflows ORDER BY createdAt DESC")
    suspend fun getAllWorkflows(): List<WorkflowEntity>
}
