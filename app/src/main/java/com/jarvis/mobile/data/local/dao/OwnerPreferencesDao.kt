package com.jarvis.mobile.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.jarvis.mobile.data.local.entity.OwnerPreferenceEntity

@Dao
interface OwnerPreferencesDao {

    @Query("SELECT * FROM owner_preferences WHERE ownerId = :ownerId")
    suspend fun getPreferencesForOwner(ownerId: Int): List<OwnerPreferenceEntity>

    @Query("SELECT * FROM owner_preferences")
    suspend fun getAllPreferences(): List<OwnerPreferenceEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPreference(preference: OwnerPreferenceEntity)

    @Query("DELETE FROM owner_preferences WHERE ownerId = :ownerId")
    suspend fun deletePreferencesForOwner(ownerId: Int)
}
