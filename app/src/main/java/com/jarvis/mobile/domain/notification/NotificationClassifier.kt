package com.jarvis.mobile.domain.notification

import android.util.Log
import com.jarvis.mobile.domain.brain.Brain
import com.jarvis.mobile.domain.model.UserInput

class NotificationClassifier {

    companion object {
        private const val TAG = "NotificationClassifier"

        private val AD_KEYWORDS = listOf(
            "khuyến mãi", "ưu đãi", "lãi suất", "vay vốn", "tri ân",
            "chúc mừng sinh nhật", "quà tặng", "voucher", "vouchers",
            "sale", "đăng ký ngay", "giảm giá", "chiết khấu", "mở thẻ ngay"
        )

        private val TRANS_IN_KEYWORDS = listOf(
            "cộng", "ghi có", "nhận được tiền", "biến động tăng",
            "chuyển tiền đến", "vừa chuyển cho bạn", "tiền vào", "nạp tiền thành công"
        )

        private val TRANS_OUT_KEYWORDS = listOf(
            "trừ", "ghi nợ", "thanh toán", "biến động giảm",
            "chuyển tiền đi", "tiền ra", "rút tiền thành công", "chuyển khoản thành công"
        )

        private val MESSAGING_PACKAGES = setOf(
            "com.zing.zalo",
            "com.facebook.orca",
            "org.telegram.messenger",
            "com.whatsapp",
            "com.google.android.apps.messaging",
            "com.samsung.android.messaging",
            "org.thoughtcrime.securesms"
        )
    }

    fun quickClassify(packageName: String, title: String, text: String): NotificationCategory {
        val content = "$title $text".lowercase()

        // Check for Advertisement first
        if (AD_KEYWORDS.any { content.contains(it) }) {
            return NotificationCategory.ADVERTISEMENT
        }

        // Check for Transaction In
        if (TRANS_IN_KEYWORDS.any { content.contains(it) } || content.contains("+")) {
            return NotificationCategory.TRANSACTION_IN
        }

        // Check for Transaction Out
        if (TRANS_OUT_KEYWORDS.any { content.contains(it) } || content.contains("-")) {
            return NotificationCategory.TRANSACTION_OUT
        }

        // Check for Messaging Apps
        val isMessaging = MESSAGING_PACKAGES.any { packageName.lowercase().contains(it.lowercase()) }
        if (isMessaging) {
            return NotificationCategory.REAL_MESSAGE
        }

        return NotificationCategory.UNKNOWN
    }

    suspend fun classifyWithLLM(text: String, brain: Brain?): NotificationCategory {
        if (brain == null || text.isBlank()) return NotificationCategory.UNKNOWN
        val prompt = """
            Hãy phân loại thông báo sau thành đúng 1 trong các nhóm [ADVERTISEMENT, TRANSACTION_IN, TRANSACTION_OUT, REAL_MESSAGE, UNKNOWN]. Chỉ trả về duy nhất tên nhóm.
            Nội dung thông báo: $text
        """.trimIndent()

        return try {
            val input = UserInput(text = prompt, source = "PROACTIVE", channel = "background")
            val reply = brain.ask(input)
            val response = reply.text.uppercase()
            when {
                response.contains("ADVERTISEMENT") -> NotificationCategory.ADVERTISEMENT
                response.contains("TRANSACTION_IN") -> NotificationCategory.TRANSACTION_IN
                response.contains("TRANSACTION_OUT") -> NotificationCategory.TRANSACTION_OUT
                response.contains("REAL_MESSAGE") -> NotificationCategory.REAL_MESSAGE
                else -> NotificationCategory.REAL_MESSAGE
            }
        } catch (e: Exception) {
            Log.w(TAG, "classifyWithLLM failed: ${e.message}")
            NotificationCategory.UNKNOWN
        }
    }
}
