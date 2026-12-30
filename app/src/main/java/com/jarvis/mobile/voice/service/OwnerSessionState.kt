package com.jarvis.mobile.voice.service

/**
 * Immutable snapshot of the active owner authentication session.
 *
 * - [verifiedAtElapsedMs]: timestamp of the last actual biometric/speaker verification.
 *   Used by sensitive tools for strict fresh-verification checks (e.g. 60s window).
 * - [lastActivityAtElapsedMs]: timestamp of the last authenticated owner interaction
 *   (sliding window).
 * - [expiresAtElapsedMs]: computed expiration timestamp based on sliding TTL and max age.
 */
data class OwnerSessionState(
    val isAuthenticated: Boolean = false,
    val ownerId: Int? = null,
    val source: WakeSource = WakeSource.UNKNOWN,
    val verifiedAtElapsedMs: Long = 0L,
    val lastActivityAtElapsedMs: Long = 0L,
    val expiresAtElapsedMs: Long = 0L
) {
    fun isValidAt(nowElapsedMs: Long): Boolean {
        if (!isAuthenticated || ownerId == null || verifiedAtElapsedMs <= 0L) return false
        if (!source.allowsSpeakerVerification()) return false
        return nowElapsedMs in verifiedAtElapsedMs until expiresAtElapsedMs
    }

    fun remainingMinutesAt(nowElapsedMs: Long): Int {
        if (!isValidAt(nowElapsedMs)) return 0
        val remainingMs = expiresAtElapsedMs - nowElapsedMs
        return kotlin.math.ceil(remainingMs / 60_000.0).toInt().coerceAtLeast(1)
    }
}
