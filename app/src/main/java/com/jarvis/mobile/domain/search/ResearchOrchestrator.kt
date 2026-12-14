package com.jarvis.mobile.domain.search

import android.util.Log
import com.jarvis.mobile.data.local.dao.ResearchReportDao
import com.jarvis.mobile.data.local.entity.ResearchReportEntity
import com.jarvis.mobile.domain.brain.LlmRequest
import com.jarvis.mobile.domain.brain.ModelRouter
import com.jarvis.mobile.domain.model.EvidenceItem
import com.jarvis.mobile.domain.model.EvidenceStance
import com.jarvis.mobile.domain.model.ResearchPlan
import com.jarvis.mobile.domain.model.SearchResult
import kotlinx.coroutines.delay
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.util.Locale

class ResearchOrchestrator(
    private val modelRouter: ModelRouter,
    private val searchOrchestrator: SearchOrchestrator,
    private val citationValidator: CitationValidator = CitationValidator(),
    private val researchReportDao: ResearchReportDao? = null
) {
    companion object {
        private const val TAG = "ResearchOrchestrator"

        const val RESEARCH_PLANNER_PROMPT =
            "Bạn là một chuyên gia nghiên cứu. Hãy chia câu hỏi sau thành 3-5 câu hỏi con chi tiết để tìm kiếm."

        const val RESEARCH_EXTRACTOR_PROMPT =
            "Từ kết quả tìm kiếm sau, hãy trích xuất các luận điểm (claim) và đánh dấu xem nó ủng hộ hay phản đối chủ đề chính."

        const val RESEARCH_REPORT_PROMPT =
            "Tổng hợp các bằng chứng sau thành một báo cáo nghiên cứu. Nêu rõ các điểm mâu thuẫn giữa các nguồn. Chèn trích dẫn [1], [2]."

        fun isResearchIntent(text: String): Boolean {
            val q = text.lowercase(Locale.getDefault())
            return q.contains("so sánh") ||
                   q.contains("nghiên cứu") ||
                   q.contains("đánh giá chi tiết") ||
                   q.contains("tìm hiểu về") ||
                   q.contains("phân tích")
        }
    }

    suspend fun conductResearch(
        userQuery: String,
        onStatusUpdate: ((String) -> Unit)? = null
    ): ResearchReportEntity {
        Log.e("RESEARCH_DEBUG", "1. Bắt đầu Research. Gọi Planner...")
        onStatusUpdate?.invoke("Đang nghiên cứu sâu...")

        // Step 1: Planner
        onStatusUpdate?.invoke("Đang lập kế hoạch nghiên cứu...")
        val plan = createResearchPlan(userQuery)
        Log.d(TAG, "ResearchPlan created with ${plan.subQuestions.size} subQuestions and ${plan.searchQueries.size} searchQueries")

        delay(2000L)

        // Step 2: Search & Extract
        Log.e("RESEARCH_DEBUG", "2. Bắt đầu Search & Extract...")
        onStatusUpdate?.invoke("Đang thu thập và trích xuất dữ liệu...")
        val allSearchResults = mutableListOf<SearchResult>()
        val allEvidence = mutableListOf<EvidenceItem>()

        val queriesToRun = if (plan.searchQueries.isNotEmpty()) plan.searchQueries else plan.subQuestions
        for (query in queriesToRun) {
            val results = searchOrchestrator.search(query)
            allSearchResults.addAll(results)
        }

        val deduplicatedResults = allSearchResults.distinctBy { it.url.ifBlank { it.sourceId } }

        if (deduplicatedResults.isNotEmpty()) {
            val extractedEvidence = extractEvidence(userQuery, deduplicatedResults)
            allEvidence.addAll(extractedEvidence)
        }

        delay(2000L)

        // Step 3: Cross-check
        Log.e("RESEARCH_DEBUG", "3. Bắt đầu Cross-check...")
        onStatusUpdate?.invoke("Đang đối chiếu chéo các nguồn...")
        val crossCheckAnalysis = crossCheckEvidence(userQuery, allEvidence)

        delay(2000L)

        // Step 4: Report Generator
        Log.e("RESEARCH_DEBUG", "4. Bắt đầu Report Generator...")
        onStatusUpdate?.invoke("Đang tổng hợp báo cáo nghiên cứu...")
        val reportMarkdown = generateReport(
            userQuery = userQuery,
            plan = plan,
            evidence = allEvidence,
            sources = deduplicatedResults,
            crossCheckAnalysis = crossCheckAnalysis
        )

        // Step 5: Save
        Log.e("RESEARCH_DEBUG", "5. Báo cáo hoàn tất. Lưu vào DB...")
        val reportEntity = ResearchReportEntity(
            query = userQuery,
            reportMarkdown = reportMarkdown,
            createdAt = System.currentTimeMillis()
        )

        val savedId = try {
            researchReportDao?.insertReport(reportEntity) ?: 0L
        } catch (e: Exception) {
            Log.e(TAG, "Failed to save research report to DB: ${e.message}", e)
            0L
        }

        return reportEntity.copy(id = savedId)
    }

    private suspend fun createResearchPlan(userQuery: String): ResearchPlan {
        val promptText = """
            $RESEARCH_PLANNER_PROMPT
            
            Câu hỏi của người dùng: "$userQuery"
            
            Hãy trả về kết quả dưới dạng JSON duy nhất theo định dạng:
            {
              "subQuestions": ["câu hỏi con 1", "câu hỏi con 2", "câu hỏi con 3"],
              "searchQueries": ["từ khóa tìm kiếm 1", "từ khóa tìm kiếm 2", "từ khóa tìm kiếm 3"]
            }
        """.trimIndent()

        val request = LlmRequest(prompt = promptText, systemInstruction = RESEARCH_PLANNER_PROMPT)
        return try {
            val routed = modelRouter.routeAndGenerate(request)
            parsePlanJson(routed.result.text)
        } catch (e: Exception) {
            Log.e("RESEARCH_DEBUG", "Lỗi Parse JSON: ${e.message}")
            try {
                delay(1000L)
                val retryPrompt = "$promptText\n\nLƯU Ý: Chỉ trả về JSON thuần, không kèm markdown."
                val retryRequest = LlmRequest(prompt = retryPrompt, systemInstruction = RESEARCH_PLANNER_PROMPT)
                val routedRetry = modelRouter.routeAndGenerate(retryRequest)
                parsePlanJson(routedRetry.result.text)
            } catch (e2: Exception) {
                Log.e("RESEARCH_DEBUG", "Lỗi Parse JSON sau khi thử lại: ${e2.message}")
                fallbackResearchPlan(userQuery)
            }
        }
    }

    private fun parsePlanJson(jsonText: String): ResearchPlan {
        val cleanJsonText = extractJson(jsonText)
        val jsonObj = JSONObject(cleanJsonText)
        val subQArray = jsonObj.optJSONArray("subQuestions") ?: JSONArray()
        val searchQArray = jsonObj.optJSONArray("searchQueries") ?: JSONArray()

        val subQuestions = (0 until subQArray.length()).map { subQArray.getString(it) }
        val searchQueries = (0 until searchQArray.length()).map { searchQArray.getString(it) }

        if (subQuestions.isEmpty() && searchQueries.isEmpty()) {
            throw JSONException("JSON does not contain subQuestions or searchQueries")
        }
        return ResearchPlan(
            subQuestions = if (subQuestions.isNotEmpty()) subQuestions else listOf("Tổng quan"),
            searchQueries = if (searchQueries.isNotEmpty()) searchQueries else listOf("Nghiên cứu")
        )
    }

    private fun fallbackResearchPlan(userQuery: String): ResearchPlan {
        return ResearchPlan(
            subQuestions = listOf(
                "Tổng quan và bối cảnh của $userQuery là gì?",
                "Các chi tiết và bằng chứng quan trọng liên quan đến $userQuery?",
                "Các quan điểm mâu thuẫn hoặc ưu nhược điểm về $userQuery?"
            ),
            searchQueries = listOf(
                userQuery,
                "$userQuery thông tin chi tiết",
                "$userQuery đánh giá so sánh"
            )
        )
    }

    private suspend fun extractEvidence(
        mainTopic: String,
        sources: List<SearchResult>
    ): List<EvidenceItem> {
        val sourcesText = sources.mapIndexed { index, src ->
            "Nguồn [${index + 1}] (ID: ${src.sourceId}, Title: ${src.title}): ${src.snippet}"
        }.joinToString("\n\n")

        val promptText = """
            Chủ đề chính: "$mainTopic"
            
            $RESEARCH_EXTRACTOR_PROMPT
            
            Dưới đây là các nguồn tìm kiếm:
            $sourcesText
            
            Trả về duy nhất một JSON array chứa các bằng chứng theo cấu trúc:
            [
              {
                "sourceId": "Nguồn 1",
                "claim": "Luận điểm được trích xuất",
                "stance": "SUPPORT" hoặc "CONTRADICT",
                "confidence": 0.9
              }
            ]
        """.trimIndent()

        val request = LlmRequest(prompt = promptText, systemInstruction = RESEARCH_EXTRACTOR_PROMPT)
        return try {
            val routed = modelRouter.routeAndGenerate(request)
            parseEvidenceJson(routed.result.text)
        } catch (e: Exception) {
            Log.e("RESEARCH_DEBUG", "Lỗi Parse JSON: ${e.message}")
            try {
                delay(1000L)
                val retryPrompt = "$promptText\n\nLƯU Ý: Chỉ trả về JSON thuần, không kèm markdown."
                val retryRequest = LlmRequest(prompt = retryPrompt, systemInstruction = RESEARCH_EXTRACTOR_PROMPT)
                val routedRetry = modelRouter.routeAndGenerate(retryRequest)
                parseEvidenceJson(routedRetry.result.text)
            } catch (e2: Exception) {
                Log.e("RESEARCH_DEBUG", "Lỗi Parse JSON sau khi thử lại: ${e2.message}")
                fallbackEvidenceList(sources)
            }
        }
    }

    private fun parseEvidenceJson(jsonText: String): List<EvidenceItem> {
        val cleanJsonText = extractJson(jsonText)
        val jsonArray = JSONArray(cleanJsonText)
        val list = mutableListOf<EvidenceItem>()

        for (i in 0 until jsonArray.length()) {
            val obj = jsonArray.optJSONObject(i) ?: continue
            val sourceId = obj.optString("sourceId", "Nguồn ${i + 1}")
            val claim = obj.optString("claim", "").trim()
            val stanceStr = obj.optString("stance", "SUPPORT").uppercase(Locale.getDefault())
            val confidence = obj.optDouble("confidence", 0.8).toFloat()

            if (claim.isNotBlank()) {
                val stance = if (stanceStr == "CONTRADICT") EvidenceStance.CONTRADICT else EvidenceStance.SUPPORT
                list.add(EvidenceItem(sourceId, claim, stance, confidence))
            }
        }

        if (list.isEmpty()) {
            throw JSONException("JSON array contains no valid evidence items")
        }
        return list
    }

    private fun fallbackEvidenceList(sources: List<SearchResult>): List<EvidenceItem> {
        return sources.mapIndexed { index, src ->
            EvidenceItem(
                sourceId = src.sourceId.ifBlank { "[${index + 1}]" },
                claim = src.snippet.take(200),
                stance = EvidenceStance.SUPPORT,
                confidence = 0.8f
            )
        }
    }

    private suspend fun crossCheckEvidence(
        mainTopic: String,
        evidence: List<EvidenceItem>
    ): String {
        if (evidence.isEmpty()) return "Không tìm thấy bằng chứng nào để đối chiếu."

        val evidenceListText = evidence.joinToString("\n") {
            "- [Nguồn: ${it.sourceId}] [Thái độ: ${it.stance}] (Độ tin cậy: ${it.confidence}): ${it.claim}"
        }

        val promptText = """
            Chủ đề: "$mainTopic"
            
            Dưới đây là các bằng chứng đã thu thập từ nhiều nguồn:
            $evidenceListText
            
            Hãy đối chiếu chéo các bằng chứng trên và chỉ ra:
            1. Các điểm đồng thuận giữa các nguồn.
            2. Các điểm mâu thuẫn, chênh lệch thông tin (ví dụ: thông số, giá cả, thời gian, ý kiến trái chiều).
            3. Đánh giá sơ bộ về độ tin cậy của thông tin.
        """.trimIndent()

        val request = LlmRequest(prompt = promptText)
        return try {
            val routed = modelRouter.routeAndGenerate(request)
            routed.result.text
        } catch (e: Exception) {
            Log.w(TAG, "Cross-check LLM call failed: ${e.message}")
            "Không thể thực hiện phân tích đối chiếu chéo do lỗi kết nối LLM."
        }
    }

    private suspend fun generateReport(
        userQuery: String,
        plan: ResearchPlan,
        evidence: List<EvidenceItem>,
        sources: List<SearchResult>,
        crossCheckAnalysis: String
    ): String {
        val sourcesListText = sources.mapIndexed { index, src ->
            "[${index + 1}] ${src.title} - ${src.url}"
        }.joinToString("\n")

        val evidenceText = evidence.joinToString("\n") {
            "- [${it.stance}] ${it.claim} (Nguồn: ${it.sourceId})"
        }

        val promptText = """
            $RESEARCH_REPORT_PROMPT
            
            Mục tiêu nghiên cứu: "$userQuery"
            
            Các câu hỏi nghiên cứu con:
            ${plan.subQuestions.joinToString("\n") { "- $it" }}
            
            Các bằng chứng trích xuất:
            $evidenceText
            
            Phân tích mâu thuẫn & đối chiếu chéo:
            $crossCheckAnalysis
            
            Danh sách nguồn tham khảo:
            $sourcesListText
            
            Hãy tạo một báo cáo Markdown hoàn chỉnh gồm các mục:
            # Báo cáo nghiên cứu: $userQuery
            ## 1. Tóm tắt tổng quan
            ## 2. Chi tiết phân tích theo chủ đề
            ## 3. Mâu thuẫn & Phân tích đối chiếu chéo
            ## 4. Kết luận & Khuyến nghị
            ## 5. Trích dẫn & Nguồn tham khảo
            
            Yêu cầu:
            - Chèn trích dẫn dạng [1], [2] tương ứng đúng vị trí trong nội dung.
            - Nêu rõ ràng các điểm mâu thuẫn giữa các nguồn nếu có.
        """.trimIndent()

        val request = LlmRequest(prompt = promptText, systemInstruction = RESEARCH_REPORT_PROMPT)
        val reportText = try {
            val routed = modelRouter.routeAndGenerate(request)
            routed.result.text
        } catch (e: Exception) {
            Log.w(TAG, "Report generator LLM call failed: ${e.message}")
            buildFallbackReportMarkdown(userQuery, plan, evidence, sources, crossCheckAnalysis)
        }

        citationValidator.validate(reportText, sources.size)
        return reportText
    }

    private fun buildFallbackReportMarkdown(
        userQuery: String,
        plan: ResearchPlan,
        evidence: List<EvidenceItem>,
        sources: List<SearchResult>,
        crossCheckAnalysis: String
    ): String {
        val sb = StringBuilder()
        sb.append("# Báo cáo nghiên cứu: $userQuery\n\n")
        sb.append("## 1. Tóm tắt tổng quan\n")
        sb.append("Báo cáo nghiên cứu tự động về chủ đề \"$userQuery\".\n\n")
        sb.append("## 2. Chi tiết phân tích theo chủ đề\n")
        for (q in plan.subQuestions) {
            sb.append("- **$q**\n")
        }
        sb.append("\n**Bằng chứng thu thập:**\n")
        for ((idx, item) in evidence.withIndex()) {
            sb.append("${idx + 1}. [${item.stance}] ${item.claim}\n")
        }
        sb.append("\n## 3. Mâu thuẫn & Phân tích đối chiếu chéo\n")
        sb.append("$crossCheckAnalysis\n\n")
        sb.append("## 4. Kết luận & Khuyến nghị\n")
        sb.append("Dựa trên thông tin đã thu thập, nội dung được tổng hợp từ các nguồn khả dụng.\n\n")
        sb.append("## 5. Trích dẫn & Nguồn tham khảo\n")
        for ((idx, src) in sources.withIndex()) {
            sb.append("[${idx + 1}] ${src.title} - ${src.url}\n")
        }
        return sb.toString()
    }

    private fun extractJson(raw: String): String {
        if (raw.isBlank()) return ""
        var clean = raw.trim()
        if (clean.contains("```")) {
            clean = clean.replace(Regex("""```[a-zA-Z]*"""), "").replace("```", "").trim()
        }
        val firstBrace = clean.indexOf('{')
        val lastBrace = clean.lastIndexOf('}')
        if (firstBrace >= 0 && lastBrace > firstBrace) {
            return clean.substring(firstBrace, lastBrace + 1).trim()
        }
        val firstBracket = clean.indexOf('[')
        val lastBracket = clean.lastIndexOf(']')
        if (firstBracket >= 0 && lastBracket > firstBracket) {
            return clean.substring(firstBracket, lastBracket + 1).trim()
        }
        return clean
    }
}
