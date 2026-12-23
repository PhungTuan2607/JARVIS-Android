package com.jarvis.mobile.domain.notification

import android.util.Log
import com.jarvis.mobile.automation.AutomationSecurity
import com.jarvis.mobile.domain.brain.Brain
import com.jarvis.mobile.domain.model.UserInput

class NotificationClassifier {

    companion object {
        private const val TAG = "NotificationClassifier"

        private val AD_KEYWORDS = listOf(
            "khuyến mãi", "ưu đãi", "lãi suất", "vay vốn", "vay", "tri ân",
            "chúc mừng sinh nhật", "chúc mừng", "quà tặng", "nhận quà", "voucher", "vouchers",
            "sale", "đăng ký ngay", "giảm giá", "chiết khấu", "mở thẻ ngay", "mở thẻ", "đăng nhập",
            "sắp hết hạn", "trúng thưởng", "mở tài khoản"
        )

        private val TRANS_IN_KEYWORDS = listOf(
            "cộng", "ghi có", "nhận được tiền", "biến động tăng",
            "chuyển tiền đến", "vừa chuyển cho bạn", "tiền vào", "nạp tiền thành công"
        )

        private val TRANS_OUT_KEYWORDS = listOf(
            "trừ", "ghi nợ", "thanh toán", "biến động giảm",
            "chuyển tiền đi", "tiền ra", "rút tiền thành công", "chuyển khoản thành công"
        )

        private val CURRENCY_REGEX = Regex("""[+-]?\s*\d+[\d.,]*\s*(đ|vnd|vnđ|dồng|đồng|d)""", RegexOption.IGNORE_CASE)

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
        val isBankPkg = AutomationSecurity.isPackageDenied(packageName)

        // Check for Advertisement / Bank Promo first
        val containsAdKeyword = AD_KEYWORDS.any { content.contains(it) }
        if (containsAdKeyword) {
            if (isBankPkg) {
                Log.i(TAG, "SKIP bank promo text from pkg=$packageName: title=$title text=$text")
            }
            return NotificationCategory.ADVERTISEMENT
        }

        // For Bank App notifications: require explicit currency/amount pattern and real transaction keyword
        if (isBankPkg) {
            val hasAmount = CURRENCY_REGEX.containsMatchIn(content) || content.contains("+") || content.contains("-")
            val isTransIn = TRANS_IN_KEYWORDS.any { content.contains(it) }
            val isTransOut = TRANS_OUT_KEYWORDS.any { content.contains(it) }

            if (!hasAmount || (!isTransIn && !isTransOut)) {
                Log.i(TAG, "SKIP bank promo text from pkg=$packageName (no transaction amount/keyword): title=$title text=$text")
                return NotificationCategory.ADVERTISEMENT
            }

            if (isTransIn) return NotificationCategory.TRANSACTION_IN
            return NotificationCategory.TRANSACTION_OUT
        }

        // Non-bank notifications
        if (TRANS_IN_KEYWORDS.any { content.contains(it) } || content.contains("+")) {
            return NotificationCategory.TRANSACTION_IN
        }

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
