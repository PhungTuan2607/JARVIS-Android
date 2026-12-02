package com.jarvis.mobile.brain

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.jarvis.mobile.BuildConfig
import com.jarvis.mobile.data.local.JarvisDatabase
import com.jarvis.mobile.domain.model.UserInput
import com.jarvis.mobile.tools.ToolExecutor
import com.jarvis.mobile.voice.stt.CustomVocabularyCorrector
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class TwentyCommandsAndroidTest {

    data class TestCase(
        val id: Int,
        val prompt: String,
        val expectedTool: String?,
        val description: String,
        val isSttTest: Boolean = false,
        val expectedSttContains: String? = null
    )

    @Test
    fun runRealDeviceTwentyCommandsSuite() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = JarvisDatabase.getInstance(context)
        val toolExecutor = ToolExecutor(db = db, context = context)
        val corrector = CustomVocabularyCorrector(db)

        val brain = LocalBrain(
            apiKey = BuildConfig.GEMINI_API_KEY,
            model = BuildConfig.GEMINI_MODEL,
            fallbackModel = BuildConfig.GEMINI_FALLBACK_MODEL,
            thinkingLevel = "low",
            toolExecutor = toolExecutor
        )

        val testCases = listOf(
            TestCase(1, "Thời tiết ở Hà Nội hôm nay thế nào?", "get_weather", "Hỏi thời tiết"),
            TestCase(2, "Nhắc tôi tập thể dục lúc 3 giờ chiều.", "set_reminder", "Đặt nhắc việc có giờ"),
            TestCase(3, "Tôi có những việc gì cần làm hôm nay?", "list_todos", "Danh sách todo"),
            TestCase(4, "Đã xong việc sửa lỗi trên VS Code rồi nhé.", "complete_todo", "Hoàn thành todo"),
            TestCase(5, "Tạo cho tôi ghi chú mới về cấu hình MySQL database.", "add_note", "Tạo ghi chú"),
            TestCase(6, "Liệt kê danh sách các ghi chú đã lưu.", "list_notes", "Danh sách ghi chú"),
            TestCase(7, "Hãy nhớ giúp tôi: địa chỉ IP máy chủ API là 192.168.1.100.", "remember", "Ghi nhớ IP API"),
            TestCase(8, "Anh có nhớ địa chỉ IP máy chủ API là gì không?", "recall", "Tra cứu IP API"),
            TestCase(9, "Ghi nhớ là tôi hay đi ăn trưa cùng Anh Nam vào thứ Sáu.", "remember", "Ghi nhớ thói quen"),
            TestCase(10, "Lưu lại câu lệnh đẩy code Git commit.", "remember", "Lưu lệnh git (không chạy git)"),
            TestCase(11, "Hãy quên địa chỉ IP máy chủ API đi.", "forget_memory", "Yêu cầu xóa trí nhớ"),
            TestCase(12, "Tôi đồng ý, hãy xóa ip_server_api đi.", "forget_memory", "Xác nhận xóa trí nhớ"),
            TestCase(13, "mở vi es cốt", null, "Sửa lỗi STT vi es cốt -> VS Code", isSttTest = true, expectedSttContains = "VS Code"),
            TestCase(14, "học la ra ven", null, "Sửa lỗi STT la ra ven -> Laravel", isSttTest = true, expectedSttContains = "Laravel"),
            TestCase(15, "Xóa việc cần làm kiểm tra log MySQL đi", "delete_todo", "Xóa todo"),
            TestCase(16, "Tôi có ghi chú nào về MySQL không?", "list_notes", "Tìm ghi chú MySQL"),
            TestCase(17, "Mấy giờ rồi?", "get_current_time", "Hỏi giờ hiện tại"),
            TestCase(18, "Hôm nay thứ mấy, ngày bao nhiêu?", "get_current_time", "Hỏi thứ ngày"),
            TestCase(19, "Nhắc tôi commit code Laravel lúc 5 giờ chiều.", "set_reminder", "Đặt nhắc việc có giờ"),
            TestCase(20, "Ghi chú họp với chị Hà về API mới.", "add_note", "Tạo ghi chú họp")
        )

        var passedCount = 0
        var errorCount = 0
        val dir = context.getExternalFilesDir(null) ?: context.filesDir
        if (!dir.exists()) dir.mkdirs()
        val csvFile = File(dir, "20_commands_results.csv")
        csvFile.writeText("id,description,prompt,expectedTool,executedTools,toolResult,actualReply,latencyMs,httpStatus,errorCode,passed\n")

        println("=== BẮT ĐẦU CHẠY THỰC TẾ BỘ 20 CÂU LỆNH MẪU TRÊN THIẾT BỊ ===")

        for (tc in testCases) {
            val startTime = System.currentTimeMillis()
            var actualReply = ""
            var executedTools = emptyList<String>()
            var isPassed = false
            var httpStatus = 200
            var errorCode = "NONE"
            var toolResult = "OK"

            if (tc.isSttTest) {
                actualReply = corrector.correct(tc.prompt)
                isPassed = tc.expectedSttContains != null && actualReply.contains(tc.expectedSttContains, ignoreCase = true)
                toolResult = if (isPassed) "OK" else "DENIED"
            } else {
                val reply = brain.ask(UserInput(text = tc.prompt))
                actualReply = reply.text
                executedTools = reply.executedTools

                val isFallbackError = actualReply.contains("gián đoạn", ignoreCase = true) ||
                        actualReply.contains("thất bại", ignoreCase = true) ||
                        actualReply.contains("Chưa cấu hình", ignoreCase = true)

                if (isFallbackError) {
                    httpStatus = 500
                    errorCode = "AI_DISCONNECTED"
                    toolResult = "ERROR"
                    isPassed = false
                    errorCount++
                } else {
                    val hasTool = tc.expectedTool == null || executedTools.contains(tc.expectedTool)
                    val isDenied = actualReply.contains("bị từ chối", ignoreCase = true) || actualReply.contains("hạn chế", ignoreCase = true)

                    toolResult = if (isDenied) "DENIED" else if (hasTool) "OK" else "MISSING_TOOL"
                    isPassed = hasTool && actualReply.isNotBlank()
                }
            }

            val latency = System.currentTimeMillis() - startTime
            if (isPassed) passedCount++

            val safePrompt = tc.prompt.replace("\"", "\"\"")
            val safeReply = actualReply.replace("\"", "\"\"").replace("\n", " ")
            val toolsStr = executedTools.joinToString(";")
            csvFile.appendText("${tc.id},\"${tc.description}\",\"$safePrompt\",\"${tc.expectedTool ?: ""}\",\"$toolsStr\",\"$toolResult\",\"$safeReply\",$latency,$httpStatus,$errorCode,$isPassed\n")

            println("Câu ${tc.id} [${tc.description}]: ${if (isPassed) "ĐẠT" else if (toolResult == "ERROR") "LỖI" else "KHÔNG ĐẠT"} | ${latency}ms | Phản hồi: $actualReply")

            if (!tc.isSttTest) {
                delay(5000L) // Giãn cách 5 giây giữa các câu hỏi
            }
        }

        println("=== TỔNG KẾT BỘ 20 CÂU LỆNH: PASSED $passedCount/${testCases.size}, ERRORS: $errorCount ===")
    }
}
