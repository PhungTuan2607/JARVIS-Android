package com.jarvis.mobile.voice.persona

/**
 * Centralized Voice Persona resolver for J.A.R.V.I.S assistant.
 * Handles dynamic honorific titles ("ngài", "cô chủ", "quý khách", "Sir", "Madam", "Guest")
 * and address prefixes in both Vietnamese and English.
 */
object VoicePersona {

    /**
     * Resolves owner/user title based on ownerId or custom speaker name and language ("vi" or "en"):
     * - name present and not blank -> name
     * - VI: ownerId 1 -> "ngài", 2 -> "cô chủ", else -> "quý khách"
     * - EN: ownerId 1 -> "Sir", 2 -> "Madam", else -> "Guest"
     */
    fun resolveOwnerTitle(ownerId: Int?, name: String? = null, lang: String = "vi"): String {
        if (!name.isNullOrBlank()) {
            return name
        }
        val isEnglish = lang.lowercase().startsWith("en")
        return when (ownerId) {
            1 -> if (isEnglish) "Sir" else "ngài"
            2 -> if (isEnglish) "Madam" else "cô chủ"
            else -> if (isEnglish) "Guest" else "quý khách"
        }
    }

    /**
     * Resolves full address prefix (e.g., "thưa ngài", "thưa cô chủ", "thưa quý khách", "Dear Sir").
     */
    fun resolveAddress(ownerId: Int?, name: String? = null, lang: String = "vi"): String {
        val title = resolveOwnerTitle(ownerId, name, lang)
        val isEnglish = lang.lowercase().startsWith("en")
        return if (isEnglish) {
            if (title == "Guest") "Dear Guest" else "Dear $title"
        } else {
            if (title == "quý khách") "thưa quý khách" else "thưa $title"
        }
    }

    /**
     * Resolves capitalized full address prefix (e.g., "Thưa ngài", "Thưa cô chủ", "Thưa quý khách", "Dear Sir").
     */
    fun resolveCapitalizedAddress(ownerId: Int?, name: String? = null, lang: String = "vi"): String {
        val addr = resolveAddress(ownerId, name, lang)
        return addr.replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }
    }
}
