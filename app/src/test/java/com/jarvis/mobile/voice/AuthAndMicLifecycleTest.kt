package com.jarvis.mobile.voice

import com.jarvis.mobile.domain.model.WakeSettings
import com.jarvis.mobile.tools.ToolExecutor
import com.jarvis.mobile.voice.service.JarvisService
import com.jarvis.mobile.voice.service.JarvisState
import com.jarvis.mobile.voice.service.WakeSource
import com.jarvis.mobile.voice.verifier.ONNXSpeakerVerifier
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AuthAndMicLifecycleTest {

    @Test
    fun wakeSourceVerifiesPreRollOnlyForWakeWord() {
        assertTrue(WakeSource.WAKE_WORD.allowsSpeakerVerification())

        assertFalse(WakeSource.UI_MIC.allowsSpeakerVerification())
        assertFalse(WakeSource.CLAP.allowsSpeakerVerification())
        assertFalse(WakeSource.MEDIA_BUTTON.allowsSpeakerVerification())
        assertFalse(WakeSource.UNKNOWN.allowsSpeakerVerification())
    }

    @Test
    fun wakeSourceFromStringMapsLegacyNamesSafely() {
        assertEquals(WakeSource.WAKE_WORD, WakeSource.fromString("WAKE_WORD"))
        assertEquals(WakeSource.CLAP, WakeSource.fromString("CLAP"))
        assertEquals(WakeSource.MEDIA_BUTTON, WakeSource.fromString("MEDIA_BUTTON"))
        assertEquals(WakeSource.MEDIA_BUTTON, WakeSource.fromString("HEADSET"))
        assertEquals(WakeSource.UI_MIC, WakeSource.fromString("UI_MIC"))
        assertEquals(WakeSource.UNKNOWN, WakeSource.fromString("OTHER"))
    }

    @Test
    fun adaptiveThresholdAdjustsWithNoiseFloorAndClamps() {
        val verifier = ONNXSpeakerVerifier(context = null)

        // Default baseline = 0.85
        assertEquals(0.85f, ONNXSpeakerVerifier.DEFAULT_OWNER_THRESHOLD, 0.0001f)
        assertEquals(0.85f, verifier.computeAdaptiveThreshold(250.0), 0.0001f)

        // High noise floor must not raise the calibrated owner threshold.
        assertEquals(0.85f, verifier.computeAdaptiveThreshold(450.0), 0.0001f)

        // Low noise floor -> -0.05 (0.80)
        assertEquals(0.80f, verifier.computeAdaptiveThreshold(80.0), 0.0001f)

        // High noise keeps the custom base instead of adding a penalty.
        val highBaseVerifier = ONNXSpeakerVerifier(context = null, ownerThresholdScore = 0.93f)
        assertEquals(0.93f, highBaseVerifier.computeAdaptiveThreshold(500.0), 0.0001f)

        // Clamp lower bound at MIN_ADAPTIVE_THRESHOLD (0.28f, supports real-world CAM++ calibration)
        val lowBaseVerifier = ONNXSpeakerVerifier(context = null, ownerThresholdScore = 0.30f)
        assertEquals(0.28f, lowBaseVerifier.computeAdaptiveThreshold(50.0), 0.0001f)
    }

    @Test
    fun sensitiveToolsRequireReverifyAfter60Seconds() {
        val executor = ToolExecutor()
        val verifiedAt = 10_000L

        listOf("send_email", "place_call", "delete_note", "toggle_setting").forEach { tool ->
            assertFalse(
                "$tool should not require reverify within 60s",
                executor.requiresSensitiveReverify(tool, verifiedAt, nowElapsedMs = verifiedAt + 30_000L)
            )
            assertTrue(
                "$tool should require reverify after 60s",
                executor.requiresSensitiveReverify(tool, verifiedAt, nowElapsedMs = verifiedAt + 61_000L)
            )
        }

        // Non-sensitive Level 0 tool does not require reverify
        assertFalse(
            executor.requiresSensitiveReverify("get_weather", verifiedAt, nowElapsedMs = verifiedAt + 120_000L)
        )
    }

    @Test
    fun sensitiveToolExecuteBlocksCachedSessionAfter60Seconds() = runBlocking {
        val executor = ToolExecutor()
        val verifiedAt = 1_000L
        val now = verifiedAt + 75_000L

        val result = executor.execute(
            name = "send_email",
            args = JSONObject().put("to", "a@b.com").put("subject", "Test"),
            speakerScore = 0.95f,
            isOwner = true,
            isSessionApproved = true,
            isVoiceInput = true,
            isBiometricVerified = false,
            ownerVerifiedAtElapsedMs = verifiedAt,
            currentElapsedMs = now
        )

        assertFalse(result.data.optBoolean("success", true))
        assertTrue(result.data.optBoolean("requires_reverify", false))
        assertTrue(result.data.optBoolean("requires_confirmation", false))
    }

    @Test
    fun missingOwnerVerificationTimestampFailsClosedForSensitiveTools() {
        val executor = ToolExecutor()

        assertTrue(
            executor.requiresSensitiveReverify(
                toolName = "send_email",
                ownerVerifiedAtElapsedMs = 0L,
                nowElapsedMs = 100_000L
            )
        )
        assertFalse(
            executor.requiresSensitiveReverify(
                toolName = "get_weather",
                ownerVerifiedAtElapsedMs = 0L,
                nowElapsedMs = 100_000L
            )
        )
    }

    @Test
    fun wakeSettingsDefaultToOptInDisabled() {
        val defaults = WakeSettings()
        assertFalse(defaults.enabled)
        assertFalse(defaults.background)
        assertFalse(defaults.alwaysOnBackground)
    }

    @Test
    fun notificationStatusReflectsOwnerPublicAndVerifyingStates() {
        val verifying = JarvisService.formatNotificationStatus(
            state = JarvisState.Handoff,
            isVerifying = true,
            isOwnerActive = false,
            remainingMinutes = 0
        )
        assertEquals("Đang xác thực giọng nói...", verifying)

        val ownerActive = JarvisService.formatNotificationStatus(
            state = JarvisState.Standby,
            isVerifying = false,
            isOwnerActive = true,
            remainingMinutes = 12
        )
        assertEquals("Đã mở khóa — phiên còn 12 phút", ownerActive)

        val ownerHeadset = JarvisService.formatNotificationStatus(
            state = JarvisState.Standby,
            isVerifying = false,
            isOwnerActive = true,
            remainingMinutes = 0,
            isHeadsetPersistent = true
        )
        assertEquals("Đã mở khóa — qua tai nghe (không giới hạn)", ownerHeadset)

        val publicMode = JarvisService.formatNotificationStatus(
            state = JarvisState.Standby,
            isVerifying = false,
            isOwnerActive = false,
            remainingMinutes = 0
        )
        assertEquals("Chế độ công khai — sẵn sàng nghe lệnh", publicMode)
    }

    @Test
    fun ownerRemainingMinutesCountdownComputesProperly() {
        val ttl = JarvisService.OWNER_SESSION_TTL_MS // 60 minutes
        val verifiedAt = 10_000L

        assertEquals(60L * 60 * 1000L, ttl)
        assertEquals(60, JarvisService.computeOwnerRemainingMinutes(verifiedAt, verifiedAt + 1_000L, ttl))
        assertEquals(59, JarvisService.computeOwnerRemainingMinutes(verifiedAt, verifiedAt + 61_000L, ttl))
        assertEquals(1, JarvisService.computeOwnerRemainingMinutes(verifiedAt, verifiedAt + ttl - 1_000L, ttl))
        assertEquals(0, JarvisService.computeOwnerRemainingMinutes(verifiedAt, verifiedAt + ttl, ttl))
        assertEquals(0, JarvisService.computeOwnerRemainingMinutes(0L, verifiedAt + 1_000L, ttl))
    }

    @Test
    fun ownerSessionSlidingWindowExtendsAndCapsAtMaxAge() {
        val verifiedAt = 10_000L
        val ttl = JarvisService.OWNER_SESSION_TTL_MS // 60 minutes
        val maxAge = JarvisService.OWNER_SESSION_MAX_AGE_MS // 4 hours

        val initialExpiry = JarvisService.computeOwnerExpiresAt(verifiedAt, verifiedAt, ttl, maxAge)
        assertEquals(verifiedAt + ttl, initialExpiry)

        // Activity at +45m slides expiry to +105m
        val activeAt = verifiedAt + 45L * 60 * 1000L
        val slidExpiry = JarvisService.computeOwnerExpiresAt(verifiedAt, activeAt, ttl, maxAge)
        assertEquals(activeAt + ttl, slidExpiry)

        // Activity at +3h50m caps expiry at +4h max age
        val lateActivity = verifiedAt + (maxAge - 10L * 60 * 1000L)
        val cappedExpiry = JarvisService.computeOwnerExpiresAt(verifiedAt, lateActivity, ttl, maxAge)
        assertEquals(verifiedAt + maxAge, cappedExpiry)

        val state = com.jarvis.mobile.voice.service.OwnerSessionState(
            isAuthenticated = true,
            ownerId = 1,
            source = WakeSource.WAKE_WORD,
            verifiedAtElapsedMs = verifiedAt,
            lastActivityAtElapsedMs = activeAt,
            expiresAtElapsedMs = slidExpiry
        )
        assertTrue(state.isValidAt(activeAt + 59L * 60 * 1000L))
        assertFalse(state.isValidAt(slidExpiry))
        assertEquals(1, state.remainingMinutesAt(activeAt + 59L * 60 * 1000L))

        val nonSpeechState = state.copy(source = WakeSource.CLAP)
        assertFalse(nonSpeechState.isValidAt(activeAt + 1_000L))
        assertEquals(0, nonSpeechState.remainingMinutesAt(activeAt + 1_000L))
    }

    @Test
    fun ownerSessionHeadsetPersistentBypasses60MinuteAndMaxAgeLimits() {
        val verifiedAt = 10_000L
        val ttl = JarvisService.OWNER_SESSION_TTL_MS
        val maxAge = JarvisService.OWNER_SESSION_MAX_AGE_MS

        val persistentExpiry = JarvisService.computeOwnerExpiresAt(
            verifiedAtElapsedMs = verifiedAt,
            lastActivityAtElapsedMs = verifiedAt,
            ttlMs = ttl,
            maxAgeMs = maxAge,
            isHeadsetPersistent = true
        )
        assertEquals(Long.MAX_VALUE, persistentExpiry)

        val persistentState = com.jarvis.mobile.voice.service.OwnerSessionState(
            isAuthenticated = true,
            ownerId = 1,
            source = WakeSource.WAKE_WORD,
            verifiedAtElapsedMs = verifiedAt,
            lastActivityAtElapsedMs = verifiedAt,
            expiresAtElapsedMs = persistentExpiry,
            isHeadsetPersistent = true
        )
        // Still valid well past 60m and 4h max age
        assertTrue(persistentState.isValidAt(verifiedAt + 12L * 60 * 60 * 1000L))
        assertEquals(Int.MAX_VALUE, persistentState.remainingMinutesAt(verifiedAt + 12L * 60 * 60 * 1000L))

        // After disconnecting trusted headset, downgrading restores the 60m window
        val disconnectedAt = verifiedAt + 5L * 60 * 60 * 1000L
        val downgradedState = persistentState.copy(
            lastActivityAtElapsedMs = disconnectedAt,
            expiresAtElapsedMs = disconnectedAt + ttl,
            isHeadsetPersistent = false
        )
        assertTrue(downgradedState.isValidAt(disconnectedAt + 59L * 60 * 1000L))
        assertEquals(1, downgradedState.remainingMinutesAt(disconnectedAt + 59L * 60 * 1000L))
        assertFalse(downgradedState.isValidAt(disconnectedAt + ttl))
    }

    @Test
    fun hapticPatternsExposeSingleAndDoublePulse() {
        assertEquals(2, JarvisService.HapticPattern.values().size)
        assertEquals(JarvisService.HapticPattern.TICK, JarvisService.HapticPattern.valueOf("TICK"))
        assertEquals(JarvisService.HapticPattern.DOUBLE_PULSE, JarvisService.HapticPattern.valueOf("DOUBLE_PULSE"))
    }
}
