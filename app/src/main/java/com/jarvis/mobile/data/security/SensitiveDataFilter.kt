package com.jarvis.mobile.data.security

import java.util.Locale

/**
 * Filter to detect and block sensitive data (passwords, credit card numbers, OTPs, API keys)
 * before persisting to AI memories, notes, or todo items (Section 4.2 & 6.1 of JARVIS_PROJECT.md).
 * Prevents false positives for phone numbers, dates, and monetary amounts.
 */
object SensitiveDataFilter {

    private val API_KEY_REGEX = Regex("""(?i)(AIzaSy[A-Za-z0-9_-]{33}|sk-[A-Za-z0-9]{32,}|ghp_[A-Za-z0-9]{36}|bearer\s+[A-Za-z0-9\._-]{20,})""")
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
                if (!isWhitelistedNumericPattern(input, match.value, digits)) {
                    return true
                }
            }
        }

        return false
    }

    private fun isWhitelistedNumericPattern(fullInput: String, matchText: String, digits: String): Boolean {
        val lower = fullInput.lowercase(Locale.getDefault())

        // Whitelist phone numbers (starts with 09, 08, 07, 03, 05 or +84)
        if (digits.startsWith("0") && digits.length in 10..11) return true
        if (digits.startsWith("84") && digits.length in 11..12) return true

        // Whitelist dates (e.g. 26/11/2026, 2026-11-26)
        if (lower.contains("/") || lower.contains("-") || lower.contains("tháng") || lower.contains("ngày")) return true

        // Whitelist monetary amounts (e.g. 100.000đ, 500k, 10 triệu)
        if (lower.contains("đ") || lower.contains("vnd") || lower.contains("k") || lower.contains("triệu") || lower.contains("tỷ")) return true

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
