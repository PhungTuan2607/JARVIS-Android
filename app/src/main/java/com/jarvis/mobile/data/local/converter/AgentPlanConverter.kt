package com.jarvis.mobile.data.local.converter

import androidx.room.TypeConverter
import com.google.gson.Gson
import com.jarvis.mobile.domain.model.AgentPlan

class AgentPlanConverter {
    private val gson = Gson()

    @TypeConverter
    fun fromAgentPlan(plan: AgentPlan?): String? {
        return plan?.let { gson.toJson(it) }
    }

    @TypeConverter
    fun toAgentPlan(json: String?): AgentPlan? {
        if (json.isNullOrBlank()) return null
        return try {
            gson.fromJson(json, AgentPlan::class.java)
        } catch (_: Exception) {
            null
        }
    }
}
