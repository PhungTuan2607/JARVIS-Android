package com.jarvis.mobile.tools

import com.jarvis.mobile.domain.model.UserInput
import com.jarvis.mobile.service.JarvisNotificationListener
import com.jarvis.mobile.service.NotificationItem
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MultimodalDeviceToolsTest {

    @Test
    fun `UserInput equals and hashCode handles imageData correctly`() {
        val bytes1 = byteArrayOf(1, 2, 3, 4)
        val bytes2 = byteArrayOf(1, 2, 3, 4)
        val input1 = UserInput(text = "Hello", imageData = bytes1)
        val input2 = UserInput(text = "Hello", imageData = bytes2)

        assertEquals(input1, input2)
        assertEquals(input1.hashCode(), input2.hashCode())
    }

    @Test
    fun `read_notifications tool returns recent notifications`() = runBlocking {
        JarvisNotificationListener.recentNotifications.clear()
        JarvisNotificationListener.recentNotifications.add(
            NotificationItem(
                packageName = "com.whatsapp",
                title = "Nguyễn Văn A",
                text = "Xin chào J.A.R.V.I.S",
                time = System.currentTimeMillis()
            )
        )

        val toolExecutor = ToolExecutor(db = null)
        val result = toolExecutor.execute("read_notifications", JSONObject(), isOwner = true)

        assertTrue(result.data.optBoolean("success"))
        val notifs = result.data.optJSONArray("notifications")
        assertNotNull(notifs)
        assertEquals(1, notifs?.length())
        assertEquals("Nguyễn Văn A", notifs?.optJSONObject(0)?.optString("title"))
    }
}
