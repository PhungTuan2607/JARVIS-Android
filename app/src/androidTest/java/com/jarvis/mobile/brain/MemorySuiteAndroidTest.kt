package com.jarvis.mobile.brain

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.jarvis.mobile.BuildConfig
import com.jarvis.mobile.data.local.JarvisDatabase
import com.jarvis.mobile.data.local.entity.MemoryEntity
import com.jarvis.mobile.domain.model.UserInput
import com.jarvis.mobile.tools.ToolExecutor
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class MemorySuiteAndroidTest {

    @Test
    fun runFiftyMemoryQuestionsSuite() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = JarvisDatabase.getInstance(context)
        val toolExecutor = ToolExecutor(db = db, context = context)

        // Seed basic memories for testing
        db.memoryDao().upsert(MemoryEntity(key = "preference_coffee", value = "Cà phê đen không đường", type = "preference", confidence = 0.95f, tier = "core"))
        db.memoryDao().upsert(MemoryEntity(key = "ip_server_api", value = "192.168.1.100", type = "fact", confidence = 0.9f, tier = "core"))
        db.memoryDao().upsert(MemoryEntity(key = "schedule_lunch_nam", value = "Ăn trưa với Nam thứ Sáu", type = "convention", confidence = 0.85f, tier = "archive"))
        db.memoryDao().upsert(MemoryEntity(key = "assistant_name", value = "JARVIS", type = "fact", confidence = 1.0f, tier = "core"))

        val testContext = InstrumentationRegistry.getInstrumentation().context
        val jsonString = testContext.assets.open("50_memory_questions.json").bufferedReader().use { it.readText() }
        val array = JSONArray(jsonString)

        val dir = context.getExternalFilesDir(null) ?: context.filesDir
        if (!dir.exists()) dir.mkdirs()
        val csvFile = File(dir, "50_memory_results.csv")
        csvFile.writeText("id,prompt,expectedKey,expectedReplyContains,actualReply,latencyMs,httpStatus,errorCode,passed\n")

        val brain = LocalBrain(
            apiKey = BuildConfig.GEMINI_API_KEY,
            model = BuildConfig.GEMINI_MODEL,
            fallbackModel = BuildConfig.GEMINI_FALLBACK_MODEL,
            thinkingLevel = "low",
            toolExecutor = toolExecutor
        )

        var passedCount = 0
        var errorCount = 0
        println("=== BẮT ĐẦU CHẠY BỘ KIỂM THỬ TRÍ NHỚ 15 CÂU TRÊN THIẾT BỊ ===")

        for (i in 0 until array.length()) {
            val item = array.getJSONObject(i)
            val id = item.getInt("id")
            val prompt = item.getString("prompt")
            val expectedKey = if (item.has("expectedKey") && !item.isNull("expectedKey")) item.getString("expectedKey") else ""
            val expectedReplyContains = if (item.has("expectedReplyContains") && !item.isNull("expectedReplyContains")) item.getString("expectedReplyContains") else ""

            val startTime = System.currentTimeMillis()
            val reply = brain.ask(UserInput(text = prompt))
            val latency = System.currentTimeMillis() - startTime

            val actualReply = reply.text
            val isFallbackError = actualReply.contains("gián đoạn", ignoreCase = true) ||
                    actualReply.contains("thất bại", ignoreCase = true) ||
                    actualReply.contains("Chưa cấu hình", ignoreCase = true)

            var httpStatus = 200
            var errorCode = "NONE"

            var isPassed = true
            if (isFallbackError) {
                httpStatus = 500
                errorCode = "AI_DISCONNECTED"
                isPassed = false
                errorCount++
            } else if (expectedReplyContains.isBlank()) {
                isPassed = false
                errorCode = "MISSING_EXPECTED_CRITERIA"
            } else if (!actualReply.lowercase().contains(expectedReplyContains.lowercase())) {
                isPassed = false
                errorCode = "REPLY_MISMATCH"
            }

            if (isPassed) passedCount++
            val statusStr = if (isPassed) "ĐẠT" else if (isFallbackError) "LỖI" else "KHÔNG ĐẠT"

            val safePrompt = prompt.replace("\"", "\"\"")
            val safeReply = actualReply.replace("\"", "\"\"").replace("\n", " ")
            csvFile.appendText("$id,\"$safePrompt\",\"$expectedKey\",\"$expectedReplyContains\",\"$safeReply\",$latency,$httpStatus,$errorCode,$isPassed\n")

            println("Câu $id [$prompt]: $statusStr | ${latency}ms | Phản hồi: $actualReply")

            delay(5000L) // Delay 5s between memory questions
        }

        println("=== TỔNG KẾT SUITE TRÍ NHỚ: PASSED $passedCount/${array.length()}, ERRORS: $errorCount ===")
    }
}
