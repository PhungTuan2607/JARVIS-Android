package com.jarvis.mobile.domain.search

import com.jarvis.mobile.domain.model.SearchResult

class CitationValidator {

    fun validate(answer: String, sources: List<SearchResult>): Boolean {
        return validate(answer, sources.size)
    }

    fun validate(answer: String, maxSourceCount: Int): Boolean {
        if (answer.isBlank()) return true
        val regex = Regex("""\[(\d+)]""")
        val matches = regex.findAll(answer).toList()

        if (matches.isEmpty()) {
            return true
        }

        if (maxSourceCount <= 0) {
            return false
        }

        for (match in matches) {
            val indexStr = match.groupValues.getOrNull(1) ?: continue
            val index = indexStr.toIntOrNull() ?: return false
            if (index < 1 || index > maxSourceCount) {
                return false
            }
        }
        return true
    }
}
