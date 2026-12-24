package com.jarvis.mobile.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.jarvis.mobile.data.local.entity.OwnerTemplateEntity

@Dao
interface OwnerTemplateDao {

    @Query("SELECT * FROM owner_templates ORDER BY id ASC")
    suspend fun getAllTemplates(): List<OwnerTemplateEntity>

    @Query("SELECT * FROM owner_templates WHERE id = :id LIMIT 1")
    suspend fun getTemplateById(id: Int): OwnerTemplateEntity?

    @Query("SELECT COUNT(*) FROM owner_templates")
    suspend fun getCount(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTemplate(template: OwnerTemplateEntity): Long

    @Query("DELETE FROM owner_templates WHERE id = :id")
    suspend fun deleteTemplateById(id: Int): Int

    @Query("DELETE FROM owner_templates")
    suspend fun deleteAllTemplates()
}
