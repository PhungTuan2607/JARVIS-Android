package com.jarvis.mobile.domain.model

enum class EvidenceStance {
    SUPPORT,
    CONTRADICT
}

data class EvidenceItem(
    val sourceId: String,
    val claim: String,
    val stance: EvidenceStance,
    val confidence: Float
)

data class ResearchPlan(
    val subQuestions: List<String>,
    val searchQueries: List<String>
)
