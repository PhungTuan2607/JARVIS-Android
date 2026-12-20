package com.jarvis.mobile.search

import com.jarvis.mobile.domain.model.SearchResult
import com.jarvis.mobile.domain.search.CitationValidator
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CitationValidatorTest {

    private val validator = CitationValidator()

    private val sampleSources = listOf(
        SearchResult(
            sourceId = "s1",
            title = "Nguồn 1",
            url = "https://example.com/1",
            snippet = "Nội dung 1",
            provider = "test"
        ),
        SearchResult(
            sourceId = "s2",
            title = "Nguồn 2",
            url = "https://example.com/2",
            snippet = "Nội dung 2",
            provider = "test"
        )
    )

    @Test
    fun `validate with valid citations returns true`() {
        val answer = "Theo báo cáo [1], thị trường tăng trưởng mạnh. Chi tiết hơn ở [2]."
        val result = validator.validate(answer, sampleSources)
        assertTrue(result)
    }

    @Test
    fun `validate with hallucinated citation index returns false`() {
        val answer = "Theo báo cáo [1] và nguồn bí mật [3], dự báo khả quan."
        val result = validator.validate(answer, sampleSources)
        assertFalse(result)
    }

    @Test
    fun `validate with zero or negative index returns false`() {
        val answer = "Thông tin này từ nguồn [0]."
        val result = validator.validate(answer, sampleSources)
        assertFalse(result)
    }

    @Test
    fun `validate without citations returns true`() {
        val answer = "Thưa ngài, hôm nay thời tiết đẹp và không có mưa."
        val result = validator.validate(answer, sampleSources)
        assertTrue(result)
    }

    @Test
    fun `validate citations when source list is empty returns false`() {
        val answer = "Theo nghiên cứu [1]..."
        val result = validator.validate(answer, emptyList())
        assertFalse(result)
    }

    @Test
    fun `validate empty text returns true`() {
        val result = validator.validate("", sampleSources)
        assertTrue(result)
    }
}
