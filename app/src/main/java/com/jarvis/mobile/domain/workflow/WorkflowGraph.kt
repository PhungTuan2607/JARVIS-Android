package com.jarvis.mobile.domain.workflow

import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

data class WorkflowGraph(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val triggerType: String = "time",
    val triggerValue: String = "08:00",
    val steps: List<WorkflowStep>,
    val startStepId: String
) {
    fun toJson(): String {
        val json = JSONObject()
        json.put("id", id)
        json.put("name", name)
        json.put("triggerType", triggerType)
        json.put("triggerValue", triggerValue)
        json.put("startStepId", startStepId)
        val stepsArray = JSONArray()
        for (step in steps) {
            val stepObj = JSONObject()
            stepObj.put("id", step.id)
            stepObj.put("toolName", step.toolName)
            stepObj.put("args", step.args)
            if (step.condition != null) stepObj.put("condition", step.condition)
            if (step.nextStepIdIfTrue != null) stepObj.put("nextStepIdIfTrue", step.nextStepIdIfTrue)
            if (step.nextStepIdIfFalse != null) stepObj.put("nextStepIdIfFalse", step.nextStepIdIfFalse)
            stepsArray.put(stepObj)
        }
        json.put("steps", stepsArray)
        return json.toString()
    }

    companion object {
        fun fromJson(jsonStr: String): WorkflowGraph {
            val json = JSONObject(jsonStr)
            val stepsList = mutableListOf<WorkflowStep>()
            val stepsArray = json.optJSONArray("steps") ?: JSONArray()
            for (i in 0 until stepsArray.length()) {
                val stepObj = stepsArray.getJSONObject(i)
                val argsRaw = stepObj.opt("args")
                val argsStr = when (argsRaw) {
                    is JSONObject -> argsRaw.toString()
                    is String -> argsRaw
                    else -> "{}"
                }
                stepsList.add(
                    WorkflowStep(
                        id = stepObj.getString("id"),
                        toolName = stepObj.getString("toolName"),
                        args = argsStr,
                        condition = if (stepObj.has("condition") && !stepObj.isNull("condition")) stepObj.getString("condition") else null,
                        nextStepIdIfTrue = if (stepObj.has("nextStepIdIfTrue") && !stepObj.isNull("nextStepIdIfTrue")) stepObj.getString("nextStepIdIfTrue") else null,
                        nextStepIdIfFalse = if (stepObj.has("nextStepIdIfFalse") && !stepObj.isNull("nextStepIdIfFalse")) stepObj.getString("nextStepIdIfFalse") else null
                    )
                )
            }
            val startId = json.optString("startStepId").takeIf { it.isNotBlank() }
                ?: stepsList.firstOrNull()?.id
                ?: ""
            return WorkflowGraph(
                id = json.optString("id", UUID.randomUUID().toString()),
                name = json.optString("name", ""),
                triggerType = json.optString("triggerType", "time"),
                triggerValue = json.optString("triggerValue", "08:00"),
                steps = stepsList,
                startStepId = startId
            )
        }
    }
}
