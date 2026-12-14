package com.jarvis.mobile.data.local.converter

import androidx.room.TypeConverter
import com.jarvis.mobile.domain.health.HealthStatus

class HealthStatusConverter {
    @TypeConverter
    fun fromHealthStatus(status: HealthStatus?): String? {
        return status?.name
    }

    @TypeConverter
    fun toHealthStatus(value: String?): HealthStatus? {
        if (value.isNullOrBlank()) return HealthStatus.HEALTHY
        return try {
            HealthStatus.valueOf(value)
        } catch (_: Exception) {
            HealthStatus.HEALTHY
        }
    }
}
