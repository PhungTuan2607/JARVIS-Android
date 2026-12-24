package com.jarvis.mobile.data.local.entity

import androidx.room.Entity

/**
 * Preferences entity specific to each owner (ownerId = 1 or 2).
 */
@Entity(tableName = "owner_preferences", primaryKeys = ["ownerId", "key"])
data class OwnerPreferenceEntity(
    val ownerId: Int,
    val key: String,
    val value: String
)
