package com.jarvis.mobile.domain.notification

import com.jarvis.mobile.voice.persona.VoicePersona

/**
 * Formats spoken notification text with strict Guest vs Owner privacy separation.
 * - Guest (unverified): generic alerts only, never exposes sender, content, amount, or counterparty.
 * - Owner (verified session): structured banking alerts, app/sender/message (short full, long summarized).
 * - Advertisements: always suppressed (returns null).
 */
object NotificationSpeechFormatter {

    private const val SHORT_MESSAGE_WORD_LIMIT = 15

    private val AMOUNT_REGEX = Regex(
        """([+-]?\s*(?:\d{1,3}(?:[.,]\d{3})+|\d+)(?:[.,]\d+)?\s*(?:đ|vnd|vnđ|đồng))\b""",
        RegexOption.IGNORE_CASE
    )

    private val FROM_COUNTERPARTY_REGEX = Regex(
        """(?:từ|tu|from)\s+([^.,;:\n]{2,40})""",
        RegexOption.IGNORE_CASE
    )

    private val TO_COUNTERPARTY_REGEX = Regex(
        """(?:cho|tới|đến|to)\s+([^.,;:\n]{2,40})""",
        RegexOption.IGNORE_CASE
    )

    data class TransactionDetails(
        val amount: String?,
        val counterparty: String?
    )

    fun resolveAppLabel(packageName: String): String {
        val pkg = packageName.lowercase()
        return when {
            pkg.contains("zalo") -> "Zalo"
            pkg.contains("orca") || pkg.contains("messenger") -> "Messenger"
            pkg.contains("google.android.apps.messaging") ||
                pkg.contains("samsung.android.messaging") ||
                pkg.contains(".mms") ||
                pkg.contains("sms") -> "tin nhắn SMS"
            pkg.contains("telegram") -> "Telegram"
            pkg.contains("whatsapp") -> "WhatsApp"
            pkg.contains("vcb") || pkg.contains("vietcombank") -> "Vietcombank"
            pkg.contains("mbmobile") || pkg.contains("mbbank") -> "MB Bank"
            pkg.contains("techcombank") -> "Techcombank"
            else -> "ứng dụng"
        }
    }

    fun extractTransactionDetails(text: String, isIncoming: Boolean): TransactionDetails {
        val amountRaw = AMOUNT_REGEX.find(text)?.groupValues?.get(1)
            ?.trim()
            ?.removePrefix("+")
            ?.removePrefix("-")
            ?.replace(Regex("""\s+"""), " ")
            ?.trim()
        val counterpartyRegex = if (isIncoming) FROM_COUNTERPARTY_REGEX else TO_COUNTERPARTY_REGEX
        val counterparty = counterpartyRegex.find(text)?.groupValues?.get(1)
            ?.trim()
            ?.replace(
                Regex(
                    """\s*(?:nội\s*dung|nd|số\s*dư|sd|lúc|vào\s*lúc|mã\s*gd|gd|ref|tk\s*đích|tại|tai|qua|bằng)\b.*$""",
                    RegexOption.IGNORE_CASE
                ),
                ""
            )
            ?.trim(' ', '.', ',', ':', ';', '-', '–')
            ?.takeIf { it.isNotBlank() && it.length <= 36 }
        return TransactionDetails(amount = amountRaw, counterparty = counterparty)
    }

    fun summarizeMessage(text: String, maxWords: Int = SHORT_MESSAGE_WORD_LIMIT): String {
        val clean = text.replace(Regex("""\s+"""), " ").trim()
        if (clean.isBlank()) return ""
        val words = clean.split(" ")
        if (words.size <= maxWords) return clean
        val firstSentence = clean.split(Regex("""[.!?]""")).firstOrNull()?.trim().orEmpty()
        val firstSentenceWords = if (firstSentence.isNotBlank()) firstSentence.split(" ").size else Int.MAX_VALUE
        if (firstSentenceWords in 3..maxWords) {
            return firstSentence
        }
        return words.take(maxWords).joinToString(" ") + "..."
    }

    fun formatSpeech(
        category: NotificationCategory,
        packageName: String,
        title: String,
        text: String,
        isOwner: Boolean,
        address: String = VoicePersona.resolveCapitalizedAddress(null, null)
    ): String? {
        if (category == NotificationCategory.ADVERTISEMENT) return null

        if (!isOwner) {
            return when (category) {
                NotificationCategory.TRANSACTION_IN -> "$address, tài khoản vừa có biến động tăng."
                NotificationCategory.TRANSACTION_OUT -> "$address, tài khoản vừa bị trừ tiền."
                NotificationCategory.REAL_MESSAGE -> "$address, có tin nhắn mới."
                NotificationCategory.GENERAL, NotificationCategory.UNKNOWN -> "$address, có thông báo mới."
                NotificationCategory.ADVERTISEMENT -> null
            }
        }

        val appLabel = resolveAppLabel(packageName)
        return when (category) {
            NotificationCategory.TRANSACTION_IN -> {
                val raw = text.ifBlank { title }
                val details = extractTransactionDetails(raw, isIncoming = true)
                when {
                    details.amount != null && details.counterparty != null ->
                        "$address, tôi đã nhận được ${details.amount} từ ${details.counterparty}."
                    details.amount != null ->
                        "$address, tài khoản vừa nhận được ${details.amount}."
                    else ->
                        "$address, $appLabel vừa ghi nhận một khoản tiền vào tài khoản."
                }
            }
            NotificationCategory.TRANSACTION_OUT -> {
                val raw = text.ifBlank { title }
                val details = extractTransactionDetails(raw, isIncoming = false)
                when {
                    details.amount != null && details.counterparty != null ->
                        "$address, giao dịch chuyển ${details.amount} cho ${details.counterparty} đã hoàn tất."
                    details.amount != null ->
                        "$address, tài khoản vừa thanh toán ${details.amount}."
                    else ->
                        "$address, $appLabel vừa ghi nhận một giao dịch trừ tiền."
                }
            }
            NotificationCategory.REAL_MESSAGE -> {
                val sender = title.trim()
                val summary = summarizeMessage(text, maxWords = 12)
                when {
                    sender.isNotBlank() && summary.isNotBlank() ->
                        "$address, $sender vừa nhắn: $summary"
                    sender.isNotBlank() ->
                        "$address, $sender vừa gửi tin nhắn qua $appLabel."
                    summary.isNotBlank() ->
                        "$address, có tin nhắn mới: $summary"
                    else ->
                        "$address, có tin nhắn mới từ $appLabel."
                }
            }
            NotificationCategory.GENERAL, NotificationCategory.UNKNOWN -> {
                val combined = listOf(title.trim(), text.trim()).filter { it.isNotBlank() }.joinToString(": ")
                val summary = summarizeMessage(combined, maxWords = 12)
                if (summary.isNotBlank()) {
                    "$address, $appLabel: $summary"
                } else {
                    "$address, có thông báo mới từ $appLabel."
                }
            }
            NotificationCategory.ADVERTISEMENT -> null
        }
    }
}
