package com.jarvis.mobile.data.security

import java.util.Locale

/**
 * Filter to detect and block sensitive data (passwords, credit card numbers, OTPs, API keys)
 * before persisting to AI memories, notes, or todo items (Section 4.2 & 6.1 of JARVIS_PROJECT.md).
 * Prevents false positives for phone numbers, dates, and monetary amounts.
 */
object SensitiveDataFilter {

    private val API_KEY_REGEX = Regex("""(?i)(AIzaSy[A-Za-z0-9_-]{33}|sk-(?:proj-|svcacct-)?[A-Za-z0-9_-]{24,}|tvly-[A-Za-z0-9_-]{20,}|ghp_[A-Za-z0-9]{36}|bearer\s+[A-Za-z0-9\._-]{20,})""")
    private val PASSWORD_KEYWORD_REGEX = Regex("""(?i)(mật\s*khẩu|password|passcode|secret\s*key|access\s*token)\s*[:=]\s*\S+""")
    private val OTP_REGEX = Regex("""(?i)\b(mã\s*otp|otp\s*code|mã\s*xác\s*nhận|xác\s*thực)\b.*?\b\d{4,8}\b""")
    private val CREDIT_CARD_REGEX = Regex("""\b(?:\d[ -]*?){13,19}\b""")

    fun isSensitiveData(input: String): Boolean {
        if (input.isBlank()) return false

        // 1. API Keys & Secrets
        if (API_KEY_REGEX.containsMatchIn(input) || PASSWORD_KEYWORD_REGEX.containsMatchIn(input)) {
            return true
        }

        // 2. OTP Codes
        if (OTP_REGEX.containsMatchIn(input)) {
            return true
        }

        // 3. Credit Card check with Luhn validation
        val cardMatches = CREDIT_CARD_REGEX.findAll(input)
        for (match in cardMatches) {
            val digits = match.value.filter { it.isDigit() }
            if (digits.length in 13..19 && isValidLuhn(digits)) {
                // Ensure it's not a false positive like date/phone/amount
                if (!isWhitelistedNumericPattern(input, match.value, digits, match.range.first)) {
                    return true
                }
            }
        }

        return false
    }

    private fun isWhitelistedNumericPattern(
        fullInput: String,
        matchText: String,
        digits: String,
        matchStartIndex: Int = -1
    ): Boolean {
        val trimmedMatch = matchText.trim()

        // Whitelist phone numbers (starts with 0 or 84)
        if (digits.startsWith("0") && digits.length in 10..11) return true
        if (digits.startsWith("84") && digits.length in 11..12) return true

        // Whitelist date formats strictly (e.g. 26/11/2026 or 2026-11-26), NOT hyphenated credit cards
        val dateRegex = Regex("""^(?:\d{1,2}[/-]\d{1,2}[/-]\d{2,4}|\d{4}[/-]\d{1,2}[/-]\d{1,2})$""")
        if (dateRegex.matches(trimmedMatch)) return true

        // Whitelist currency suffix directly attached to the matched number (e.g. 100.000đ, 500k, 10 triệu)
        val matchIndex = if (matchStartIndex >= 0) matchStartIndex else fullInput.indexOf(matchText)
        if (matchIndex >= 0) {
            val afterStart = matchIndex + matchText.length
            val after = fullInput.substring(afterStart, (afterStart + 10).coerceAtMost(fullInput.length))
                .lowercase(Locale.getDefault())
            val currencySuffixRegex = Regex("""^\s*(?:đ|vnd|usd|k|triệu|tỷ)\b""")
            if (currencySuffixRegex.containsMatchIn(after)) return true
        }

        return false
    }

    private fun isValidLuhn(numberStr: String): Boolean {
        var sum = 0
        var alternate = false
        for (i in numberStr.length - 1 downTo 0) {
            var n = numberStr[i] - '0'
            if (alternate) {
                n *= 2
                if (n > 9) n -= 9
            }
            sum += n
            alternate = !alternate
        }
        return (sum % 10 == 0)
    }
}
