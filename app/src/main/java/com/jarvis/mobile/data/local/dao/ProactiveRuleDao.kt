package com.jarvis.mobile.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.jarvis.mobile.data.local.entity.ProactiveRuleEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface ProactiveRuleDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertRule(rule: ProactiveRuleEntity)

    @Query("SELECT * FROM proactive_rules WHERE eventType = :eventType AND isEnabled = 1")
    suspend fun getEnabledRulesByEventType(eventType: String): List<ProactiveRuleEntity>

    @Query("SELECT * FROM proactive_rules ORDER BY id DESC")
    fun observeAllRules(): Flow<List<ProactiveRuleEntity>>

    @Query("SELECT * FROM proactive_rules ORDER BY id DESC")
    suspend fun getAllRules(): List<ProactiveRuleEntity>

    @Query("SELECT * FROM proactive_rules WHERE id = :id LIMIT 1")
    suspend fun getRuleById(id: String): ProactiveRuleEntity?

    @Query("SELECT * FROM proactive_rules WHERE name = :name LIMIT 1")
    suspend fun getRuleByName(name: String): ProactiveRuleEntity?

    @Query("DELETE FROM proactive_rules WHERE id = :id")
    suspend fun deleteRuleById(id: String): Int

    @Query("DELETE FROM proactive_rules WHERE name = :name OR id = :name")
    suspend fun deleteRuleByNameOrId(name: String): Int

    @Query("UPDATE proactive_rules SET lastTriggeredAt = :timestamp WHERE id = :id")
    suspend fun updateLastTriggeredAt(id: String, timestamp: Long)
}
