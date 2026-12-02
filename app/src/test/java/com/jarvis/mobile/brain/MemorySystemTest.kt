package com.jarvis.mobile.brain

import com.jarvis.mobile.data.local.entity.CapabilityGapEntity
import com.jarvis.mobile.data.local.entity.MemoryEntity
import com.jarvis.mobile.data.local.entity.MemoryEventEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class MemorySystemTest {

    @Test
    fun testMemoryEntityFields() {
        val memory = MemoryEntity(
            key = "preference_coffee",
            value = "Chủ nhân thích cà phê đen không đường",
            type = "preference",
            confidence = 0.95f,
            source = "user_stated",
            tier = "core",
            importance = 0.9f
        )

        assertEquals("preference_coffee", memory.key)
        assertEquals("preference", memory.type)
        assertEquals("core", memory.tier)
        assertEquals(0.95f, memory.confidence, 0.001f)
    }

    @Test
    fun testCapabilityGapEntityCreation() {
        val gap = CapabilityGapEntity(
            description = "Chưa có tool điều khiển TV thông minh",
            failCount = 1,
            exampleInput = "Bật TV phòng khách",
            priority = "medium"
        )

        assertNotNull(gap)
        assertEquals("Chưa có tool điều khiển TV thông minh", gap.description)
        assertEquals("medium", gap.priority)
    }

    @Test
    fun testMemoryEventEntityCreation() {
        val event = MemoryEventEntity(
            memoryKey = "preference_coffee",
            action = "update",
            reason = "Chủ nhân cập nhật sở thích mới"
        )

        assertEquals("preference_coffee", event.memoryKey)
        assertEquals("update", event.action)
    }
}
