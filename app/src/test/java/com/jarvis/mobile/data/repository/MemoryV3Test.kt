package com.jarvis.mobile.data.repository

import com.jarvis.mobile.data.local.entity.MemoryEntity
import com.jarvis.mobile.domain.model.MemoryType
import com.jarvis.mobile.policy.Decision
import com.jarvis.mobile.policy.PolicyEngine
import com.jarvis.mobile.policy.RiskLevel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MemoryV3Test {

    @Test
    fun testMemoryTypeEnumParsing() {
        assertEquals(MemoryType.FACT, MemoryType.fromValue("fact"))
        assertEquals(MemoryType.FACT, MemoryType.fromValue("FACT"))
        assertEquals(MemoryType.PREFERENCE, MemoryType.fromValue("preference"))
        assertEquals(MemoryType.EPISODE, MemoryType.fromValue("episode"))
        assertEquals(MemoryType.SEMANTIC, MemoryType.fromValue("semantic"))
        assertEquals(MemoryType.RULE, MemoryType.fromValue("rule"))
        assertEquals(MemoryType.FACT, MemoryType.fromValue("unknown_type"))
    }

    @Test
    fun testMemoryEntityNewFields() {
        val now = System.currentTimeMillis()
        val mem = MemoryEntity(
            subject = "su_kien_hop",
            content = "Họp với đối tác chiến lược",
            type = MemoryType.EPISODE,
            happenedAt = now,
            expiresAt = now + 86400000L,
            lastAccessedAt = now,
            accessCount = 5
        )

        assertEquals("su_kien_hop", mem.key)
        assertEquals("su_kien_hop", mem.subject)
        assertEquals("Họp với đối tác chiến lược", mem.value)
        assertEquals("Họp với đối tác chiến lược", mem.content)
        assertEquals(MemoryType.EPISODE, mem.memoryType)
        assertEquals("episode", mem.type)
        assertEquals(now, mem.happenedAt)
        assertEquals(now + 86400000L, mem.expiresAt)
        assertEquals(now, mem.lastAccessedAt)
        assertEquals(5, mem.accessCount)
    }

    @Test
    fun testRetentionPolicyLogic() {
        val now = System.currentTimeMillis()
        val ninetyDaysMs = 90L * 24 * 60 * 60 * 1000L
        val staleTime = now - ninetyDaysMs - 10000L

        val expiredMem = MemoryEntity(
            key = "expired_k",
            value = "val",
            expiresAt = now - 1000L,
            updatedAt = now
        )

        val staleLowImportanceMem = MemoryEntity(
            key = "stale_k",
            value = "val",
            importance = 0.2f,
            updatedAt = staleTime
        )

        val validMem = MemoryEntity(
            key = "valid_k",
            value = "val",
            importance = 0.8f,
            updatedAt = now
        )

        val list = mutableListOf(expiredMem, staleLowImportanceMem, validMem)

        // Filter out expired (expiresAt != null && expiresAt <= now) or stale low importance (importance < 0.3 && updatedAt <= now - 90d)
        val retained = list.filterNot { m ->
            (m.expiresAt != null && m.expiresAt <= now) ||
                    (m.importance < 0.3f && m.updatedAt <= now - ninetyDaysMs)
        }

        assertEquals(1, retained.size)
        assertEquals("valid_k", retained[0].key)
    }

    @Test
    fun testRecallByTypePolicyRisk() {
        val policy = PolicyEngine()
        assertEquals(RiskLevel.LEVEL_0_VIEW, policy.getRiskLevel("recall_by_type"))
        assertEquals(Decision.ALLOW, policy.evaluate("recall_by_type", isOwner = true))
        assertTrue(policy.isPersonalDataTool("recall_by_type"))
    }
}
