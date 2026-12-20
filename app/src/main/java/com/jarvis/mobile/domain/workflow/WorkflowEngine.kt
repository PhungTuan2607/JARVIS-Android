package com.jarvis.mobile.domain.workflow

import android.util.Log
import com.jarvis.mobile.domain.brain.LlmProvider
import com.jarvis.mobile.tools.ToolExecutor
import com.jarvis.mobile.tools.ToolExecutor.ToolResult
import kotlinx.coroutines.CancellationException
import org.json.JSONArray
import org.json.JSONObject

class WorkflowEngine(
    private val toolExecutor: ToolExecutor,
    private val llmProvider: LlmProvider? = null
) {
    companion object {
        private const val TAG = "WorkflowEngine"
        private const val MAX_STEPS = 50
    }

    /**
     * Executes a typed [WorkflowGraph] step-by-step.
     *
     * @param graph The workflow graph containing steps and conditional branches.
     * @param initialContext Initial execution context.
     * @return Execution context containing results, status, and executed step history.
     */
    suspend fun executeGraph(
        graph: WorkflowGraph,
        initialContext: JSONObject = JSONObject()
    ): JSONObject {
        val context = initialContext
        val executedSteps = JSONArray()
        val stepResults = JSONObject()
        context.put("executedSteps", executedSteps)
        context.put("stepResults", stepResults)

        var currentStepId: String? = graph.startStepId
        val visited = mutableSetOf<String>()
        var stepCount = 0
        var overallSuccess = true

        try {
            while (!currentStepId.isNullOrBlank() && stepCount < MAX_STEPS) {
                val step = graph.steps.find { it.id == currentStepId }
                if (step == null) {
                    Log.w(TAG, "Step with id '$currentStepId' not found in graph '${graph.name}'")
                    break
                }

                if (visited.contains(currentStepId)) {
                    Log.w(TAG, "Loop detected at step '$currentStepId' in graph '${graph.name}'")
                    break
                }
                visited.add(currentStepId)
                stepCount++
                executedSteps.put(currentStepId)

                Log.d(TAG, "Executing step '${step.id}' (tool=${step.toolName}) in graph '${graph.name}'")

                // Parse tool args
                val argsJson = try {
                    if (step.args.isNotBlank()) JSONObject(step.args) else JSONObject()
                } catch (e: Exception) {
                    Log.e(TAG, "Invalid args JSON in step '${step.id}': ${e.message}")
                    JSONObject()
                }

                // Execute tool
                val toolRes: ToolResult = try {
                    toolExecutor.execute(
                        name = step.toolName,
                        args = argsJson,
                        isOwner = true,
                        isSessionApproved = true
                    )
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.e(TAG, "Error executing tool '${step.toolName}' in step '${step.id}': ${e.message}", e)
                    ToolResult(JSONObject().put("success", false).put("message", e.message ?: "Execution error"))
                }

                val isStepSuccess = toolRes.data.optBoolean("success", false) || toolRes.data.optBoolean("ok", false)
                context.put("lastResult", toolRes.data)
                context.put(step.id, toolRes.data)
                context.put("lastStepId", step.id)
                context.put("lastSuccess", isStepSuccess)
                stepResults.put(step.id, toolRes.data)

                if (!isStepSuccess && step.condition == null) {
                    Log.w(TAG, "Step '${step.id}' failed and has no condition branch. Stopping workflow.")
                    overallSuccess = false
                    context.put("message", toolRes.data.optString("message", "Bước '${step.id}' thất bại"))
                    break
                }

                // Branching logic
                currentStepId = if (step.condition != null) {
                    val condResult = evaluateCondition(step.condition, context)
                    Log.d(TAG, "Condition '${step.condition}' evaluated to $condResult for step '${step.id}'")
                    if (condResult) step.nextStepIdIfTrue else step.nextStepIdIfFalse
                } else {
                    if (step.nextStepIdIfTrue != null) {
                        step.nextStepIdIfTrue
                    } else {
                        // Fallback to sequential next step only if it is not another branch's else-target
                        val currentIndex = graph.steps.indexOfFirst { it.id == step.id }
                        val candidateId = if (currentIndex >= 0 && currentIndex + 1 < graph.steps.size) {
                            graph.steps[currentIndex + 1].id
                        } else {
                            null
                        }
                        if (candidateId != null && graph.steps.none { it.nextStepIdIfFalse == candidateId }) {
                            candidateId
                        } else {
                            null
                        }
                    }
                }
            }
        } catch (e: CancellationException) {
            Log.w(TAG, "Workflow '${graph.name}' cancelled at step '$currentStepId'", e)
            throw e
        }

        context.put("success", overallSuccess)
        Log.d(TAG, "Workflow '${graph.name}' finished: success=$overallSuccess, stepsExecuted=${executedSteps.length()}")
        return context
    }

    private suspend fun evaluateCondition(condition: String, context: JSONObject): Boolean {
        val trimmed = condition.trim()
        if (trimmed.equals("true", ignoreCase = true)) return true
        if (trimmed.equals("false", ignoreCase = true)) return false

        val lastSuccess = context.optBoolean("lastSuccess", false)
        if (trimmed.equals("success", ignoreCase = true) || trimmed.equals("lastSuccess", ignoreCase = true)) {
            return lastSuccess
        }

        val lastResult = context.optJSONObject("lastResult")
        val answerText = lastResult?.optString("answer").orEmpty()
        val messageText = lastResult?.optString("message").orEmpty()
        val fullText = "$answerText $messageText".lowercase()

        // Code-based pattern matching
        if (trimmed.lowercase().startsWith("contains ")) {
            val keyword = trimmed.substring(9).trim().removeSurrounding("\"").removeSurrounding("'").lowercase()
            if (keyword.isNotEmpty() && fullText.contains(keyword)) {
                return true
            }
        }
        if (trimmed.lowercase().contains("có mưa") || trimmed.lowercase().contains("mưa")) {
            if (fullText.contains("mưa")) return true
        }

        // If LLM provider available, attempt LLM-based evaluation
        if (llmProvider != null && llmProvider.isReady()) {
            try {
                val prompt = "Cho dữ liệu ngữ cảnh JSON: ${context.toString()}\nHãy đánh giá điều kiện sau: '$condition'. Trả về chỉ ĐÚNG (TRUE) hoặc SAI (FALSE)."
                val llmRes = llmProvider.generate(prompt, emptyList())
                val reply = llmRes.text.trim().uppercase()
                if (reply.contains("TRUE") || reply.contains("ĐÚNG")) return true
                if (reply.contains("FALSE") || reply.contains("SAI")) return false
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "LLM condition evaluation failed: ${e.message}")
            }
        }

        // Fallback: evaluate basic boolean or keyword matching
        if (trimmed.isNotBlank() && fullText.contains(trimmed.lowercase())) {
            return true
        }

        return lastSuccess
    }
}
