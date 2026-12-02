package com.jarvis.mobile.voice.stt

import com.jarvis.mobile.data.local.JarvisDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Custom Vocabulary Post-STT Text Corrector (Section 3.9 of JARVIS_PROJECT.md).
 * Automatically replaces spoken misheard phonetic forms with exact technical terms and names
 * before passing user prompt to Gemini AI.
 */
class CustomVocabularyCorrector(
    private val db: JarvisDatabase? = null
) {

    companion object {
        // Built-in default technical term replacements
        private val BUILTIN_VOCABULARY = mapOf(
            "Laravel" to listOf("la ra ven", "la ra vell", "lara ven", "la-ra-ven"),
            "VS Code" to listOf("vi es cốt", "vi es code", "vi ét cốt", "vi-es-cốt"),
            "API" to listOf("a p i", "a pi i", "ây pi ai"),
            "MySQL" to listOf("mai es quyl", "mai es kiu en", "mai ét quy en", "mai-es-kiu-en"),
            "GitHub" to listOf("gít háp", "gít hớp", "git hap"),
            "Android" to listOf("an roi", "ăn roi", "an droi"),
            "Gemini" to listOf("ge mi ni", "ghe mi ni")
        )
    }

    suspend fun correct(rawText: String): String = withContext(Dispatchers.IO) {
        if (rawText.isBlank()) return@withContext rawText

        var result = rawText

        // 1. Apply built-in technical vocabulary replacements
        BUILTIN_VOCABULARY.forEach { (term, spokenForms) ->
            for (form in spokenForms) {
                if (form.length >= 2) {
                    val regex = Regex("(?iu)\\b${Regex.escape(form)}\\b")
                    result = result.replace(regex, term)
                }
            }
        }

        // 2. Apply user-registered custom vocabulary from database
        try {
            val customItems = db?.vocabularyDao()?.getAll().orEmpty()
            for (item in customItems) {
                val term = item.term.trim()
                val forms = item.spokenForms.split(",").map { it.trim() }.filter { it.length >= 2 }
                for (form in forms) {
                    val regex = Regex("(?iu)\\b${Regex.escape(form)}\\b")
                    result = result.replace(regex, term)
                }
            }
        } catch (_: Exception) {}

        result
    }
}
