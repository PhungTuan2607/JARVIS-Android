package com.jarvis.mobile.domain.notification

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationSpeechFormatterTest {

    @Test
    fun advertisementIsAlwaysSuppressed() {
        val guest = NotificationSpeechFormatter.formatSpeech(
            category = NotificationCategory.ADVERTISEMENT,
            packageName = "com.shopee.vn",
            title = "Flash sale giảm giá 50%",
            text = "Voucher freeship ngay hôm nay",
            isOwner = false
        )
        val owner = NotificationSpeechFormatter.formatSpeech(
            category = NotificationCategory.ADVERTISEMENT,
            packageName = "com.shopee.vn",
            title = "Flash sale giảm giá 50%",
            text = "Voucher freeship ngay hôm nay",
            isOwner = true
        )
        assertNull(guest)
        assertNull(owner)
    }

    @Test
    fun guestModeHidesSenderAmountAndContent() {
        val txIn = NotificationSpeechFormatter.formatSpeech(
            category = NotificationCategory.TRANSACTION_IN,
            packageName = "com.VCB",
            title = "Vietcombank",
            text = "+500,000 VND từ NGUYEN VAN A",
            isOwner = false
        )
        assertEquals("Thưa quý khách, tài khoản vừa có biến động tăng.", txIn)
        assertFalse(txIn!!.contains("500"))
        assertFalse(txIn.contains("NGUYEN"))

        val txOut = NotificationSpeechFormatter.formatSpeech(
            category = NotificationCategory.TRANSACTION_OUT,
            packageName = "com.mbmobile",
            title = "MB Bank",
            text = "-150.000đ cho QUAN CA PHE",
            isOwner = false
        )
        assertEquals("Thưa quý khách, tài khoản vừa bị trừ tiền.", txOut)
        assertFalse(txOut!!.contains("150"))

        val msg = NotificationSpeechFormatter.formatSpeech(
            category = NotificationCategory.REAL_MESSAGE,
            packageName = "com.zing.zalo",
            title = "Minh",
            text = "Tối nay đi ăn nhé",
            isOwner = false
        )
        assertEquals("Thưa quý khách, có tin nhắn mới.", msg)
        assertFalse(msg!!.contains("Minh"))
        assertFalse(msg.contains("Zalo"))
    }

    @Test
    fun ownerModeReadsStructuredBankingAndSummarizesLongMessages() {
        val txIn = NotificationSpeechFormatter.formatSpeech(
            category = NotificationCategory.TRANSACTION_IN,
            packageName = "com.VCB",
            title = "Vietcombank",
            text = "+500,000 VND từ Nguyen Van A",
            isOwner = true
        )
        assertEquals("Thưa quý khách, tài khoản vừa nhận 500,000 VND từ Nguyen Van A.", txIn)

        val shortMsg = NotificationSpeechFormatter.formatSpeech(
            category = NotificationCategory.REAL_MESSAGE,
            packageName = "com.facebook.orca",
            title = "Lan",
            text = "Mai họp lúc 9 giờ nhé",
            isOwner = true,
            address = "Thưa ngài"
        )
        assertEquals("Thưa ngài, có tin nhắn từ Messenger của Lan: Mai họp lúc 9 giờ nhé", shortMsg)

        val longText = "Hôm nay chúng ta sẽ họp bàn rất kỹ về kế hoạch triển khai tính năng mới trong quý tới cùng toàn bộ đội ngũ kỹ thuật và sản phẩm."
        val longMsg = NotificationSpeechFormatter.formatSpeech(
            category = NotificationCategory.REAL_MESSAGE,
            packageName = "com.zing.zalo",
            title = "Sếp",
            text = longText,
            isOwner = true,
            address = "Thưa ngài"
        )
        assertTrue(longMsg!!.startsWith("Thưa ngài, có tin nhắn từ Zalo của Sếp:"))
        assertTrue(longMsg.endsWith("..."))
    }
}
