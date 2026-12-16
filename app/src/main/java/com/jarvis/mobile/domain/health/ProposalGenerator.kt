package com.jarvis.mobile.domain.health

import android.content.Context
import android.util.Log
import com.jarvis.mobile.data.local.JarvisDatabase
import com.jarvis.mobile.data.local.dao.ImprovementProposalDao
import com.jarvis.mobile.data.local.dao.ProposalHistoryDao
import com.jarvis.mobile.data.local.entity.CapabilityGapEntity
import com.jarvis.mobile.data.local.entity.ImprovementProposalEntity
import com.jarvis.mobile.data.local.entity.ProposalHistoryEntity
import com.jarvis.mobile.domain.brain.ModelRouter
import org.json.JSONArray
import org.json.JSONObject

class ProposalGenerator(
    private val healthMonitor: HealthMonitor,
    private val modelRouter: ModelRouter? = null,
    private val proposalDao: ImprovementProposalDao,
    private val historyDao: ProposalHistoryDao? = null
) {
    constructor(context: Context, db: JarvisDatabase, modelRouter: ModelRouter? = null) : this(
        healthMonitor = HealthMonitor(context, db),
        modelRouter = modelRouter,
        proposalDao = db.improvementProposalDao(),
        historyDao = db.proposalHistoryDao()
    )

    companion object {
        private const val TAG = "ProposalGenerator"
    }

    suspend fun generateProposals(gaps: List<CapabilityGapEntity>): List<ImprovementProposalEntity> {
        val eligibleGaps = gaps.filter {
            val s = it.severity.uppercase()
            s == "LOW" || s == "MEDIUM" || s == "HIGH" || s == "CRITICAL"
        }

        val generated = mutableListOf<ImprovementProposalEntity>()

        for (gap in eligibleGaps) {
            val evidenceObj = JSONObject()
                .put("gapId", gap.id)
                .put("capabilityName", gap.capabilityName)
                .put("description", gap.description)
                .put("frequency", gap.frequency)
                .put("lastOccurredAt", gap.lastOccurredAt)
                .put("severity", gap.severity)
                .put("errorSamples", JSONArray().put("Error: Capability '${gap.capabilityName}' failed ${gap.frequency} times"))

            val defaultTestPlan = "Gây lỗi ${gap.capabilityName} ${gap.frequency} lần, verify gap frequency >= ${gap.frequency}, restart app, verify proposal persists"
            val defaultRollbackPlan = "Set status = REJECTED, log rollback, không cần xóa proposal khỏi DB."

            val prompt = """
                Bạn là kiến trúc sư hệ thống JARVIS. Có vấn đề capability gap '${gap.capabilityName}' (${gap.description}) xuất hiện ${gap.frequency} lần trong 7 ngày qua (nghiêm trọng: ${gap.severity}, xuất hiện gần nhất: ${gap.lastOccurredAt}).
                Hãy đề xuất cải tiến bằng JSON theo schema:
                {
                  "title": "...",
                  "description": "...",
                  "impact": "...",
                  "cost": "Low/Medium/High",
                  "requiredPermissions": "...",
                  "testPlan": "...",
                  "rollbackPlan": "..."
                }
            """.trimIndent()

            var proposal: ImprovementProposalEntity? = null

            if (modelRouter != null) {
                try {
                    val responseText = modelRouter.routeAndGenerate(prompt, emptyList()).text
                    val jsonStart = responseText.indexOf('{')
                    val jsonEnd = responseText.lastIndexOf('}')
                    if (jsonStart >= 0 && jsonEnd > jsonStart) {
                        val jsonStr = responseText.substring(jsonStart, jsonEnd + 1)
                        val jsonObj = JSONObject(jsonStr)
                        proposal = ImprovementProposalEntity(
                            title = jsonObj.optString("title", "Cải tiến khả năng: ${gap.capabilityName}"),
                            description = jsonObj.optString("description", "Tối ưu hóa và xử lý lỗi lặp lại cho '${gap.capabilityName}' (${gap.frequency} lần thất bại)."),
                            evidenceJson = evidenceObj.toString(),
                            impact = jsonObj.optString("impact", "Nâng cao độ ổn định cho ${gap.capabilityName}"),
                            cost = jsonObj.optString("cost", "Low"),
                            requiredPermissions = jsonObj.optString("requiredPermissions", "None"),
                            testPlan = jsonObj.optString("testPlan", defaultTestPlan),
                            rollbackPlan = jsonObj.optString("rollbackPlan", defaultRollbackPlan),
                            status = "PENDING",
                            createdAt = System.currentTimeMillis()
                        )
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "Lỗi khi gọi LLM cho proposal: ${e.message}")
                }
            }

            if (proposal == null) {
                proposal = ImprovementProposalEntity(
                    title = "Cải tiến khả năng: ${gap.capabilityName}",
                    description = "Tối ưu hóa và xử lý lỗi lặp lại cho '${gap.capabilityName}' (${gap.frequency} lần thất bại trong 7 ngày).",
                    evidenceJson = evidenceObj.toString(),
                    impact = "Nâng cao tỷ lệ thành công cho tính năng '${gap.capabilityName}'",
                    cost = "Low",
                    requiredPermissions = "None",
                    testPlan = defaultTestPlan,
                    rollbackPlan = defaultRollbackPlan,
                    status = "PENDING",
                    createdAt = System.currentTimeMillis()
                )
            }

            val docId = proposalDao.insert(proposal)
            val savedProposal = proposal.copy(id = docId)

            historyDao?.insert(
                ProposalHistoryEntity(
                    proposalId = docId,
                    changeType = "CREATED",
                    changedAt = savedProposal.createdAt,
                    changedBy = "system",
                    notes = "Tự động tạo đề xuất cải tiến từ capability gap '${gap.capabilityName}'"
                )
            )

            generated.add(savedProposal)
        }

        Log.d(TAG, "Generated ${generated.size} proposals")
        return generated
    }
}
