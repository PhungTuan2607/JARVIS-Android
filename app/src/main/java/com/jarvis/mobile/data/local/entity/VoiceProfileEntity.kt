package com.jarvis.mobile.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "voice_profiles")
data class VoiceProfileEntity(
    @PrimaryKey
    val id: String = "default",
    val name: String,
    val speed: Float = 1.0f,
    val pitch: Float = 1.0f,
    val isDefault: Boolean = true
)
