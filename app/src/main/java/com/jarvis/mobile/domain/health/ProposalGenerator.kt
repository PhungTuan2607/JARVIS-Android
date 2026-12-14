package com.jarvis.mobile.domain.health

import android.content.Context
import android.util.Log
import com.jarvis.mobile.data.local.JarvisDatabase
import com.jarvis.mobile.data.local.dao.ImprovementProposalDao
import com.jarvis.mobile.data.local.entity.CapabilityGapEntity
import com.jarvis.mobile.data.local.entity.ImprovementProposalEntity
import com.jarvis.mobile.domain.brain.ModelRouter
import org.json.JSONObject

class ProposalGenerator(
    private val healthMonitor: HealthMonitor,
    private val modelRouter: ModelRouter? = null,
    private val proposalDao: ImprovementProposalDao
) {
    constructor(context: Context, db: JarvisDatabase, modelRouter: ModelRouter? = null) : this(
        healthMonitor = HealthMonitor(context, db),
        modelRouter = modelRouter,
        proposalDao = db.improvementProposalDao()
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
            val prompt = """
                Bạn là kiến trúc sư. Đây là vấn đề ${gap.description} xảy ra ${gap.frequency} lần trong 7 ngày qua. Hãy đề xuất một cải tiến theo JSON schema sau: {"title":"...", "description":"...", "evidence":"...", "impact":"...", "cost":"...", "requiredPermissions":"...", "testPlan":"...", "rollbackPlan":"..."}.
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
                            title = jsonObj.optString("title", "Cải tiến ${gap.capabilityName}"),
                            description = jsonObj.optString("description", gap.description),
                            evidenceJson = jsonObj.optString(
                                "evidence",
                                JSONObject()
                                    .put("gapId", gap.id)
                                    .put("capabilityName", gap.capabilityName)
                                    .put("frequency", gap.frequency)
                                    .put("severity", gap.severity)
                                    .toString()
                            ),
                            impact = jsonObj.optString("impact", "Nâng cao độ ổn định cho ${gap.capabilityName}"),
                            cost = jsonObj.optString("cost", "Low"),
                            requiredPermissions = jsonObj.optString("requiredPermissions", "None"),
                            testPlan = jsonObj.optString("testPlan", "Chạy unit test và kiểm tra log execution"),
                            rollbackPlan = jsonObj.optString("rollbackPlan", "Khôi phục phiên bản code trước đó"),
                            status = "PENDING",
                            createdAt = System.currentTimeMillis()
                        )
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "Lỗi khi gọi LLM cho proposal: ${e.message}")
                }
            }

            if (proposal == null) {
                // Fallback structured proposal
                val evidence = JSONObject()
                    .put("gapId", gap.id)
                    .put("capabilityName", gap.capabilityName)
                    .put("frequency", gap.frequency)
                    .put("severity", gap.severity)
                    .toString()

                proposal = ImprovementProposalEntity(
                    title = "Cải tiến khả năng: ${gap.capabilityName}",
                    description = "Tối ưu hóa và xử lý lỗi lặp lại cho '${gap.capabilityName}' (${gap.frequency} lần thất bại trong 7 ngày).",
                    evidenceJson = evidence,
                    impact = "Nâng cao tỷ lệ thành công cho tính năng '${gap.capabilityName}'",
                    cost = "Low",
                    requiredPermissions = "None",
                    testPlan = "Chạy thử nghiệm kiểm tra tính năng '${gap.capabilityName}'",
                    rollbackPlan = "Hoàn tác thay đổi cấu hình tính năng",
                    status = "PENDING",
                    createdAt = System.currentTimeMillis()
                )
            }

            proposalDao.insert(proposal)
            generated.add(proposal)
        }

        Log.d("ProposalGenerator", "Generated ${generated.size} proposals")
        return generated
    }
}
