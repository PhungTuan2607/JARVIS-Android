package com.jarvis.mobile.voice.persona

/**
 * Centralized Voice Persona resolver for J.A.R.V.I.S assistant.
 * Handles dynamic honorific titles ("ngài", "cô chủ", "quý khách") and address prefixes.
 */
object VoicePersona {

    /**
     * Resolves owner/user title based on ownerId or custom speaker name:
     * - name present and not blank -> name
     * - ownerId 1 -> "ngài" (Owner 1)
     * - ownerId 2 -> "cô chủ" (Owner 2)
     * - null / other -> "quý khách" (Guest / Unverified User)
     */
    fun resolveOwnerTitle(ownerId: Int?, name: String? = null): String {
        if (!name.isNullOrBlank()) {
            return name
        }
        return when (ownerId) {
            1 -> "ngài"
            2 -> "cô chủ"
            else -> "quý khách"
        }
    }

    /**
     * Resolves full address prefix (e.g., "thưa ngài", "thưa cô chủ", "thưa quý khách", "thưa Anh").
     */
    fun resolveAddress(ownerId: Int?, name: String? = null): String {
        val title = resolveOwnerTitle(ownerId, name)
        return if (title == "quý khách") "thưa quý khách" else "thưa $title"
    }

    /**
     * Resolves capitalized full address prefix (e.g., "Thưa ngài", "Thưa cô chủ", "Thưa quý khách", "Thưa Anh").
     */
    fun resolveCapitalizedAddress(ownerId: Int?, name: String? = null): String {
        val addr = resolveAddress(ownerId, name)
        return addr.replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }
    }
}
