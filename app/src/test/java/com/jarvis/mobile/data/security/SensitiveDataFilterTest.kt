package com.jarvis.mobile.data.security

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SensitiveDataFilterTest {

    @Test
    fun blocksHyphenatedCreditCardAndCardsWithIncidentalLetters() {
        assertTrue(SensitiveDataFilter.isSensitiveData("4111-1111-1111-1111"))
        assertTrue(SensitiveDataFilter.isSensitiveData("Card 4111 1111 1111 1111 ok"))
        assertTrue(SensitiveDataFilter.isSensitiveData("Số thẻ của tôi để nhớ là 4111-1111-1111-1111"))
    }

    @Test
    fun allowsNormalPhoneNumbersDatesAndCurrency() {
        assertFalse(SensitiveDataFilter.isSensitiveData("Gọi cho tôi 0912345678"))
        assertFalse(SensitiveDataFilter.isSensitiveData("Họp vào ngày 26/11/2026"))
        assertFalse(SensitiveDataFilter.isSensitiveData("Thanh toán 500000đ tiền điện"))
        assertFalse(SensitiveDataFilter.isSensitiveData("Mua cà phê 45k"))
    }
}
