package com.jarvis.mobile.search

import com.jarvis.mobile.data.local.dao.ResearchReportDao
import com.jarvis.mobile.data.local.entity.ResearchReportEntity
import com.jarvis.mobile.domain.brain.LlmRequest
import com.jarvis.mobile.domain.brain.LlmResult
import com.jarvis.mobile.domain.brain.ModelRouter
import com.jarvis.mobile.domain.brain.ModelTier
import com.jarvis.mobile.domain.brain.RoutedLlmResult
import com.jarvis.mobile.domain.model.SearchResult
import com.jarvis.mobile.domain.search.CitationValidator
import com.jarvis.mobile.domain.search.ResearchOrchestrator
import com.jarvis.mobile.domain.search.SearchOrchestrator
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.anyOrNull
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.mock
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

class ResearchOrchestratorTest {

    private val modelRouter: ModelRouter = mock()
    private val searchOrchestrator: SearchOrchestrator = mock()
    private val citationValidator: CitationValidator = CitationValidator()
    private val researchReportDao: ResearchReportDao = mock()

    private lateinit var orchestrator: ResearchOrchestrator

    @Before
    fun setUp() {
        orchestrator = ResearchOrchestrator(
            modelRouter = modelRouter,
            searchOrchestrator = searchOrchestrator,
            citationValidator = citationValidator,
            researchReportDao = researchReportDao
        )
    }

    @Test
    fun conductResearchCompletesPipelineAndSavesReport() = runBlocking {
        val userQuery = "Nghiên cứu về xe điện Tesla vs VinFast"

        val fakeSearchHits = listOf(
            SearchResult(sourceId = "s1", title = "Tesla Specs", url = "https://tesla.com", snippet = "Tesla Model 3 giá 1 tỷ", provider = "fake"),
            SearchResult(sourceId = "s2", title = "VinFast Specs", url = "https://vinfast.vn", snippet = "VinFast VF8 giá 1.1 tỷ", provider = "fake")
        )
        whenever(searchOrchestrator.search(any(), anyOrNull(), anyOrNull())).thenReturn(fakeSearchHits)

        val planJson = """
            {
              "subQuestions": ["Giá bán Tesla vs VinFast?", "Thông số kỹ thuật?"],
              "searchQueries": ["gia xe tesla vinfast", "thong so tesla vf8"]
            }
        """.trimIndent()

        val evidenceJson = """
            [
              {"sourceId": "s1", "claim": "Tesla Model 3 giá 1 tỷ", "stance": "SUPPORT", "confidence": 0.9},
              {"sourceId": "s2", "claim": "VinFast VF8 giá 1.1 tỷ", "stance": "CONTRADICT", "confidence": 0.85}
            ]
        """.trimIndent()

        val crossCheckText = "Mâu thuẫn về mức giá: Tesla 1 tỷ vs VinFast 1.1 tỷ."
        val reportMarkdown = """
            # Báo cáo nghiên cứu: $userQuery
            ## 1. Tóm tắt
            Cả hai xe đều trong phân khúc 1 tỷ [1].
            ## 2. Mâu thuẫn
            Mức giá chênh lệch giữa các nguồn [2].
        """.trimIndent()

        whenever(modelRouter.routeAndGenerate(any<LlmRequest>(), any(), any())).thenAnswer { invocation ->
            val req = invocation.getArgument<LlmRequest>(0)
            val text = when {
                req.systemInstruction.contains("chuyên gia nghiên cứu") -> planJson
                req.systemInstruction.contains("trích xuất các luận điểm") -> evidenceJson
                req.systemInstruction.contains("báo cáo nghiên cứu") -> reportMarkdown
                else -> crossCheckText
            }
            RoutedLlmResult(
                result = LlmResult(text),
                tier = ModelTier.CLOUD,
                usedFallback = false
            )
        }

        whenever(researchReportDao.insertReport(any())).thenReturn(101L)

        val report = orchestrator.conductResearch(userQuery)

        assertEquals(101L, report.id)
        assertEquals(userQuery, report.query)
        assertTrue(report.reportMarkdown.contains("Báo cáo nghiên cứu"))

        val captor = argumentCaptor<ResearchReportEntity>()
        verify(researchReportDao).insertReport(captor.capture())
        assertEquals(userQuery, captor.firstValue.query)
    }

    @Test
    fun conductResearchHandlesLlmFailuresWithFallbacks() = runBlocking {
        val userQuery = "So sánh chi tiết iPhone và Samsung"

        whenever(searchOrchestrator.search(any(), anyOrNull(), anyOrNull())).thenReturn(emptyList())
        whenever(modelRouter.routeAndGenerate(any<LlmRequest>(), any(), any())).thenThrow(RuntimeException("LLM Unavailable"))

        val report = orchestrator.conductResearch(userQuery)

        assertNotNull(report)
        assertEquals(userQuery, report.query)
        assertTrue(report.reportMarkdown.contains("# Báo cáo nghiên cứu: $userQuery"))
    }
}
