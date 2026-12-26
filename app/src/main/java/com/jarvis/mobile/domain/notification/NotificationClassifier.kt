package com.jarvis.mobile.domain.notification

import android.util.Log
import com.jarvis.mobile.domain.brain.Brain
import com.jarvis.mobile.domain.model.UserInput

class NotificationClassifier {

    companion object {
        private const val TAG = "NotificationClassifier"

        // Explicit promo / ad keywords (pure advertising, discounts, loan offers, marketing)
        private val PURE_AD_KEYWORDS = listOf(
            "khuyến mãi", "ưu đãi", "lãi suất", "vay vốn", "vay tiền", "tri ân",
            "quà tặng", "nhận quà", "voucher", "vouchers", "chiết khấu", "mở thẻ ngay",
            "trúng thưởng", "hoàn tiền ngay", "đăng ký ngay", "đăng nhập nhận",
            "nhận ngay", "giảm giá", "hoàn tiền", "miễn phí", "flash sale", "freeship",
            "mã giảm giá", "mã ưu đãi", "quảng cáo", "khai trương", "cơ hội cuối",
            "săn deal", "deal hời", "đặt ngay", "mua ngay", "qc", "ad"
        )

        private val TRANS_IN_KEYWORDS = listOf(
            "cộng", "ghi có", "nhận được", "biến động tăng",
            "chuyển tiền đến", "vừa chuyển cho bạn", "tiền vào", "nạp tiền thành công", "nhận tiền"
        )

        private val TRANS_OUT_KEYWORDS = listOf(
            "trừ", "ghi nợ", "thanh toán", "biến động giảm",
            "chuyển tiền đi", "tiền ra", "rút tiền thành công", "chuyển khoản thành công"
        )

        private val CURRENCY_REGEX = Regex(
            """(?<![\p{L}\d])(?:\d{1,3}(?:[.,]\d{3})+|\d+)(?:[.,]\d+)?\s*(?:đ|vnd|vnđ|đồng)\b""",
            RegexOption.IGNORE_CASE
        )

        private val SIGNED_AMOUNT_REGEX = Regex(
            """(?<![\p{L}\d])([+-])\s*(\d[\d.,]*)\s*(?:đ|vnd|vnđ|đồng)\b""",
            RegexOption.IGNORE_CASE
        )

        private val PERCENT_REGEX = Regex("""\b\d+(?:[.,]\d+)?\s*%""")

        private val MESSAGING_PACKAGES = setOf(
            "com.zing.zalo",
            "com.facebook.orca",
            "org.telegram.messenger",
            "com.whatsapp",
            "com.google.android.apps.messaging",
            "com.samsung.android.messaging",
            "org.thoughtcrime.securesms",
            "com.viber.voip",
            "com.skype.raider",
            "jp.naver.line.android"
        )
    }

    fun quickClassify(packageName: String, title: String, text: String): NotificationCategory {
        val content = "$title $text".lowercase()
        val normalizedWords = " " + content.replace(Regex("""[^\p{L}\p{N}%]+"""), " ").trim() + " "
        fun hasPhrase(phrases: List<String>): Boolean =
            phrases.any { normalizedWords.contains(" $it ") }

        // 1. Real Transaction Check (Highest priority: Bank transactions with + / - / cộng / trừ / amount are NEVER skipped!)
        val hasCurrencyAmount = CURRENCY_REGEX.containsMatchIn(content)
        val signedAmount = SIGNED_AMOUNT_REGEX.find(content)?.groupValues?.get(1)
        val hasAmount = hasCurrencyAmount || signedAmount != null
        val isTransIn = hasPhrase(TRANS_IN_KEYWORDS)
        val isTransOut = hasPhrase(TRANS_OUT_KEYWORDS)
        val hasAccountOrBalance = normalizedWords.contains(" tài khoản ") ||
            normalizedWords.contains(" số dư ") ||
            normalizedWords.contains(" biến động ") ||
            normalizedWords.contains(" giao dịch ")
        val hasPromoLanguage = hasPhrase(PURE_AD_KEYWORDS) ||
            PERCENT_REGEX.containsMatchIn(content) ||
            normalizedWords.contains(" giảm giá ") ||
            normalizedWords.contains(" hoàn tiền ")
        val strongTransaction = hasAmount && (isTransIn || isTransOut) &&
            (hasAccountOrBalance || (signedAmount != null && !hasPromoLanguage))

        if (strongTransaction || (hasAmount && !hasPromoLanguage && (isTransIn || isTransOut))) {
            if (signedAmount == "-") {
                Log.d(TAG, "Classified as TRANSACTION_OUT from pkg=$packageName: title=$title text=$text")
                return NotificationCategory.TRANSACTION_OUT
            }
            if (isTransIn && (!isTransOut || signedAmount == "+")) {
                Log.d(TAG, "Classified as TRANSACTION_IN from pkg=$packageName: title=$title text=$text")
                return NotificationCategory.TRANSACTION_IN
            }
            if (isTransOut) {
                Log.d(TAG, "Classified as TRANSACTION_OUT from pkg=$packageName: title=$title text=$text")
                return NotificationCategory.TRANSACTION_OUT
            }
        }

        // 2. Pure Advertisement / Promo Check (Only skip if it's explicitly promo/ad text AND not a real transaction)
        val containsPureAd = hasPhrase(PURE_AD_KEYWORDS)
        if (containsPureAd) {
            Log.i(TAG, "Classified as ADVERTISEMENT (promo keyword detected) from pkg=$packageName: title=$title text=$text")
            return NotificationCategory.ADVERTISEMENT
        }

        // 3. Messaging Apps Check (Messenger, Zalo, Telegram, WhatsApp, SMS, Viber, Line, etc.)
        val isMessaging = MESSAGING_PACKAGES.any { packageName.lowercase().contains(it.lowercase()) }
        if (isMessaging) {
            Log.d(TAG, "Classified as REAL_MESSAGE from pkg=$packageName: title=$title text=$text")
            return NotificationCategory.REAL_MESSAGE
        }

        // 4. General App Notifications
        Log.d(TAG, "Classified as GENERAL from pkg=$packageName: title=$title text=$text")
        return NotificationCategory.GENERAL
    }

    suspend fun classifyWithLLM(text: String, brain: Brain?): NotificationCategory {
        if (brain == null || text.isBlank()) return NotificationCategory.GENERAL
        val prompt = """
            Hãy phân loại thông báo sau thành đúng 1 trong các nhóm [ADVERTISEMENT, TRANSACTION_IN, TRANSACTION_OUT, REAL_MESSAGE, GENERAL]. Chỉ trả về duy nhất tên nhóm.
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
                else -> NotificationCategory.GENERAL
            }
        } catch (e: Exception) {
            Log.w(TAG, "classifyWithLLM failed: ${e.message}")
            NotificationCategory.GENERAL
        }
    }
}
