package com.jarvis.mobile.domain.model

import org.json.JSONObject

data class UserInput(
    val text: String,
    val history: List<ChatMessage> = emptyList(),
    val speakerScore: Float = 1.0f,
    // Authentication is established by the caller (for example, the voice
    // verification/session layer). An input is never trusted as owner by
    // default.
    val isOwner: Boolean = false,
    val ownerId: Int? = null,
    val source: String = "UI",
    val imageData: ByteArray? = null,
    val channel: String = "text",
    val ownerVerifiedAtElapsedMs: Long = 0L,
    val speakerContextNote: String = ""
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (javaClass != other?.javaClass) return false

        other as UserInput

        if (text != other.text) return false
        if (history != other.history) return false
        if (speakerScore != other.speakerScore) return false
        if (isOwner != other.isOwner) return false
        if (ownerId != other.ownerId) return false
        if (source != other.source) return false
        if (ownerVerifiedAtElapsedMs != other.ownerVerifiedAtElapsedMs) return false
        if (imageData != null) {
            if (other.imageData == null) return false
            if (!imageData.contentEquals(other.imageData)) return false
        } else if (other.imageData != null) return false

        return true
    }

    override fun hashCode(): Int {
        var result = text.hashCode()
        result = 31 * result + history.hashCode()
        result = 31 * result + speakerScore.hashCode()
        result = 31 * result + isOwner.hashCode()
        result = 31 * result + (ownerId ?: 0)
        result = 31 * result + source.hashCode()
        result = 31 * result + ownerVerifiedAtElapsedMs.hashCode()
        result = 31 * result + (imageData?.contentHashCode() ?: 0)
        return result
    }
}

data class BrainReply(
    val text: String,
    val executedTools: List<String> = emptyList(),
    val isError: Boolean = false,
    val requiresConfirmation: Boolean = false,
    val requiresBiometric: Boolean = false,
    val pendingActionName: String? = null,
    val pendingArgs: JSONObject? = null,
    val isLocalOnly: Boolean = false,
    val spokenText: String = text,
    val endSession: Boolean = false
)
