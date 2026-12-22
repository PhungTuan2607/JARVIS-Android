package com.jarvis.mobile.voice.persona

/**
 * Centralized Voice Persona resolver for J.A.R.V.I.S assistant.
 * Handles dynamic honorific titles ("ngài", "cô chủ", "quý khách") and address prefixes.
 */
object VoicePersona {

    /**
     * Resolves owner/user title based on ownerId or custom speaker name:
     * - null -> "quý khách" (Guest / Unverified User)
     * - 1 -> "ngài" (Owner 1)
     * - 2 -> "cô chủ" (Owner 2)
     * - default -> "chủ nhân"
     */
    fun resolveOwnerTitle(ownerId: Int?, speakerName: String? = null): String {
        if (!speakerName.isNullOrBlank() && speakerName != "Người lạ" && !speakerName.startsWith("Chủ nhân (id=")) {
            return speakerName
        }
        return when (ownerId) {
            null -> "quý khách"
            1 -> "ngài"
            2 -> "cô chủ"
            else -> "chủ nhân"
        }
    }

    /**
     * Resolves full address prefix (e.g., "thưa ngài", "thưa cô chủ", "thưa quý khách").
     */
    fun resolveAddress(ownerId: Int?, speakerName: String? = null): String {
        val title = resolveOwnerTitle(ownerId, speakerName)
        return if (title == "quý khách") "thưa quý khách" else "thưa $title"
    }

    /**
     * Resolves capitalized full address prefix (e.g., "Thưa ngài", "Thưa cô chủ", "Thưa quý khách").
     */
    fun resolveCapitalizedAddress(ownerId: Int?, speakerName: String? = null): String {
        val addr = resolveAddress(ownerId, speakerName)
        return addr.replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }
    }
}
