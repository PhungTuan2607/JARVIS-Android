package com.jarvis.mobile.brain

import com.jarvis.mobile.data.local.entity.MemoryEntity
import com.jarvis.mobile.policy.Decision
import com.jarvis.mobile.policy.PolicyEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MemoryGroundingTest {

    @Test
    fun testMemoryEntityFields() {
        val mem = MemoryEntity(
            key = "favorite_coffee",
            value = "Cà phê đen không đường",
            type = "preference",
            confidence = 0.95f,
            source = "user_stated",
            tier = "core",
            importance = 0.8f
        )

        assertEquals("favorite_coffee", mem.key)
        assertEquals("preference", mem.type)
        assertEquals(0.95f, mem.confidence, 0.01f)
        assertEquals("user_stated", mem.source)
        assertEquals("core", mem.tier)
        assertTrue(mem.supersededBy.isEmpty())
    }

    @Test
    fun testMemoryPolicyEvaluation() {
        val policy = PolicyEngine()
        
        // recall is LEVEL_0_VIEW -> ALLOW
        val recallDecision = policy.evaluate("recall", isOwner = true)
        assertEquals(Decision.ALLOW, recallDecision)

        // remember is LEVEL_1_MILD -> ALLOW
        val rememberDecision = policy.evaluate("remember", isOwner = true)
        assertEquals(Decision.ALLOW, rememberDecision)

        // forget_memory is LEVEL_2_SENSITIVE -> CONFIRM_REQUIRED if unconfirmed
        val forgetUnconfirmed = policy.evaluate("forget_memory", isOwner = true, isConfirmedArg = false)
        assertEquals(Decision.CONFIRM_REQUIRED, forgetUnconfirmed)

        // forget_memory is LEVEL_2_SENSITIVE -> ALLOW if confirmed
        val forgetConfirmed = policy.evaluate("forget_memory", isOwner = true, isConfirmedArg = true, hasSessionConfirmation = true)
        assertEquals(Decision.ALLOW, forgetConfirmed)
    }

    @Test
    fun testConsecutiveSupersedesAndRecallHistory() {
        val list = mutableListOf<MemoryEntity>()

        fun updateMemorySimulated(
            key: String,
            newValue: String,
            type: String = "preference",
            source: String = "user_stated",
            tier: String? = null,
            importance: Float? = null,
            confidence: Float? = null
        ) {
            val existingIndex = list.indexOfFirst { it.key == key }
            if (existingIndex >= 0) {
                val existing = list[existingIndex]
                val histKey = "$key@${existing.updatedAt}"
                list.add(
                    existing.copy(
                        key = histKey,
                        supersededBy = key,
                        updatedAt = existing.updatedAt
                    )
                )
                val finalTier = tier ?: existing.tier
                val finalImportance = importance ?: existing.importance
                val finalConfidence = confidence ?: existing.confidence

                list[existingIndex] = MemoryEntity(
                    key = key,
                    value = newValue,
                    type = type,
                    source = source,
                    tier = finalTier,
                    importance = finalImportance,
                    confidence = finalConfidence,
                    supersededBy = "",
                    updatedAt = existing.updatedAt + 1000L
                )
            } else {
                list.add(
                    MemoryEntity(
                        key = key,
                        value = newValue,
                        type = type,
                        source = source,
                        tier = tier ?: "core",
                        importance = importance ?: 0.8f,
                        confidence = confidence ?: 0.9f,
                        supersededBy = "",
                        updatedAt = 1000L
                    )
                )
            }
        }

        // Initial insert
        updateMemorySimulated("favorite_coffee", "Cà phê đen")
        assertEquals(1, list.size)
        assertEquals("core", list[0].tier)

        // 1st update
        updateMemorySimulated("favorite_coffee", "Cà phê sữa")
        assertEquals(2, list.size)

        // 2nd update
        updateMemorySimulated("favorite_coffee", "Cà phê phin")
        assertEquals(3, list.size)

        // Check active record
        val active = list.first { it.key == "favorite_coffee" }
        assertEquals("Cà phê phin", active.value)
        assertEquals("core", active.tier) // Preserved core tier

        // Check 2 old historical versions
        val history = list.filter { it.supersededBy == "favorite_coffee" }
        assertEquals(2, history.size)

        // Recall default -> 1 active
        val defaultRecall = list.filter { it.key.startsWith("favorite_coffee") && it.supersededBy.isEmpty() }
        assertEquals(1, defaultRecall.size)

        // Recall with include_history -> all 3
        val fullRecall = list.filter { it.key.startsWith("favorite_coffee") }
        assertEquals(3, fullRecall.size)
    }
}
