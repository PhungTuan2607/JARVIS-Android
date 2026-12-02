package com.jarvis.mobile.voice

import com.jarvis.mobile.voice.service.BackgroundTaskQueue
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class LiveConversationTest {

    @Test
    fun testBackgroundTaskQueueEnqueue() = runBlocking {
        val queue = BackgroundTaskQueue()
        var startedMsg = ""
        var completedMsg = ""

        val task = BackgroundTaskQueue.BackgroundTask(
            id = "task_1",
            description = "Gửi tin nhắn mẫu",
            taskBlock = { "Đã gửi thành công" }
        )

        queue.enqueueTask(
            task = task,
            onStarted = { msg -> startedMsg = msg },
            onCompleted = { result -> completedMsg = result }
        )

        assertNotNull(startedMsg)
        assertEquals("Đang thực hiện công việc nền 'Gửi tin nhắn mẫu'. Tôi sẽ thông báo khi hoàn thành.", startedMsg)
    }
}
