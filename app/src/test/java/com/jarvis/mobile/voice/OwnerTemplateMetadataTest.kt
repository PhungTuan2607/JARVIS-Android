package com.jarvis.mobile.voice

import com.jarvis.mobile.data.local.entity.OwnerTemplateEntity
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OwnerTemplateMetadataTest {

    @Test
    fun legacyMigratedTemplateIsExplicitlyUntrustedWhileFreshEnrollmentIsTrusted() {
        val legacy = OwnerTemplateEntity(
            id = 1,
            name = "Legacy owner",
            embedding = byteArrayOf(1, 2, 3),
            backend = "UNKNOWN",
            dimension = 0,
            metadataTrusted = false
        )
        val fresh = OwnerTemplateEntity(
            id = 1,
            name = "Fresh owner",
            embedding = byteArrayOf(1, 2, 3)
        )

        assertFalse(legacy.metadataTrusted)
        assertTrue(fresh.metadataTrusted)
    }
}
