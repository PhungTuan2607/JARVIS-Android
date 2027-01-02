package com.jarvis.mobile.voice.persona

import com.jarvis.mobile.domain.context.ContextSnapshot

/**
 * Centralized Voice Persona resolver for J.A.R.V.I.S assistant.
 *
 * Locked-in Persona v2.0 decisions:
 * - Classic honorifics: VI "ngài" / "cô chủ" / "quý khách", EN "Sir" / "Madam" / "Guest".
 * - Self-reference: always "tôi" (VI) / "I" (EN).
 * - Never append "ạ" at the end of Vietnamese sentences.
 * - Background/proactive events (unauthenticated speaker): always use "Thưa quý khách"
 *   consistently — never leak Owner 1's name and never mix "quý khách" with "ngài".
 */
enum class PersonaToneMode {
    NORMAL,
    ALERT,
    CRITICAL,
    NIGHT
}

enum class PersonaChannel {
    VOICE,
    TEXT,
    LIVE,
    BACKGROUND
}

data class PersonaContext(
    val ownerId: Int? = null,
    val speakerName: String? = null,
    val isOwner: Boolean = false,
    val lang: String = "vi",
    val toneMode: PersonaToneMode = PersonaToneMode.NORMAL,
    val channel: PersonaChannel = PersonaChannel.VOICE,
    val speakerLabel: String? = null,
    val estimatedGender: String? = null,
    val speechEnergy: String? = null,
    val contextSnapshot: ContextSnapshot? = null
) {
    /**
     * Effective ownerId used for honorific resolution.
     * Guests and unauthenticated background contexts resolve as null ("quý khách" / "Guest").
     */
    val effectiveOwnerId: Int?
        get() = if (isOwner) ownerId else null

    val effectiveSpeakerName: String?
        get() = if (isOwner) speakerName?.takeIf { it.isNotBlank() } else null
}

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

    fun resolveTitle(ctx: PersonaContext): String =
        resolveOwnerTitle(ctx.effectiveOwnerId, ctx.effectiveSpeakerName, ctx.lang)

    fun resolveAddress(ctx: PersonaContext): String =
        resolveAddress(ctx.effectiveOwnerId, ctx.effectiveSpeakerName, ctx.lang)

    fun resolveCapitalizedAddress(ctx: PersonaContext): String =
        resolveCapitalizedAddress(ctx.effectiveOwnerId, ctx.effectiveSpeakerName, ctx.lang)

    /**
     * Resolves the consistent butler farewell used when ending a voice session
     * (never uses "ạ").
     */
    fun resolveFarewell(ctx: PersonaContext, hourOfDay: Int? = null): String {
        val title = resolveTitle(ctx)
        val isEnglish = ctx.lang.lowercase().startsWith("en")
        if (isEnglish) {
            val wish = when (hourOfDay) {
                in 5..11 -> "Have a pleasant morning"
                in 12..17 -> "Have a good afternoon"
                in 18..21 -> "Have a good evening"
                in 22..23, in 0..4 -> "Have a restful night"
                else -> "Have a good day"
            }
            return "Understood, $title. $wish."
        }
        val wish = when (hourOfDay) {
            in 5..11 -> "chúc $title một buổi sáng tốt lành"
            in 12..17 -> "chúc $title một buổi chiều tốt lành"
            in 18..21 -> "chúc $title một buổi tối tốt lành"
            in 22..23, in 0..4 -> "chúc $title ngủ ngon"
            else -> "chúc $title một ngày tốt lành"
        }
        return "Vâng, $wish."
    }
}
