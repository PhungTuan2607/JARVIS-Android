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
            "Gemini" to listOf("ge mi ni", "ghe mi ni"),
            "DeepSeek" to listOf("dipsic", "đít xích", "đi ship", "đíp xích", "đíp sích", "dip sic", "dip seek", "clip sex", "deep sick"),
            "SpaceX" to listOf("space x", "sờ pây ích", "spây ích", "speak x", "spây x", "sờ péc ích"),
            "Anthropic" to listOf("ăn rubik", "an tro pic", "an thô píc", "an-trô-píc", "anthropic", "ăn trô píc", "an tho píc"),
            "Elon Musk" to listOf("y lò mote", "i lon mớt", "i lon mút", "ê lon mớt", "elon mot", "i lòn mớt"),
            "OpenAI" to listOf("open ai", "âu pần ây ai", "ô pần ây ai", "ô pân ai"),
            "ChatGPT" to listOf("chat gpt", "chát gi pi ti", "chát gờ pê tê", "chát ji pi ti"),
            "Claude" to listOf("clót", "clau đơ", "clâu", "claud"),
            "Qwen" to listOf("quên", "cờ quen", "quy en"),
            "Llama" to listOf("la ma", "lơ la ma"),
            "Mistral" to listOf("mít trò", "mít trồ", "mis tral"),
            "Perplexity" to listOf("pơ pléc xi ti", "pơ plếch xi ti"),
            "Nvidia" to listOf("en vi đi a", "nờ vi đi a", "in vi đi a"),
            "Microsoft" to listOf("mai cờ rô xốp", "mai crô sọp", "mai cô xốp"),
            "Grok" to listOf("gờ róc", "gróc", "gờ rốc"),
            "xAI" to listOf("x ai", "ích ây ai"),
            "Cursor" to listOf("cơ sơ", "cơ sờ", "cớt sơ"),
            "Copilot" to listOf("cô pai lợt", "co pai lót", "cô pai lót")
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
