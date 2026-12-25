package com.jarvis.mobile.domain.notification

import com.jarvis.mobile.domain.brain.Brain
import com.jarvis.mobile.domain.model.BrainReply
import com.jarvis.mobile.service.JarvisNotificationListener
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever

class NotificationFilterTest {

    private val classifier = NotificationClassifier()

    @Test
    fun testQuickClassifyAdvertisement() {
        val result = classifier.quickClassify(
            packageName = "com.banking.app",
            title = "Ưu đãi cực HOT",
            text = "Nhận ngay voucher khuyến mãi giảm giá 50% khi mở thẻ ngay"
        )
        assertEquals(NotificationCategory.ADVERTISEMENT, result)
    }

    @Test
    fun testQuickClassifyTransactionIn() {
        val result = classifier.quickClassify(
            packageName = "com.VCB",
            title = "Biến động số dư",
            text = "Tài khoản 12345 cộng 500,000 VND từ NGUYEN VAN A. Ghi có thành công."
        )
        assertEquals(NotificationCategory.TRANSACTION_IN, result)
    }

    @Test
    fun testQuickClassifyTransactionInWithCongratulationWord() {
        val result = classifier.quickClassify(
            packageName = "com.mbmobile",
            title = "MB Bank",
            text = "Chúc mừng! Tài khoản 12345 cộng 1,000,000 VND. Số dư 5,000,000 VND."
        )
        assertEquals(NotificationCategory.TRANSACTION_IN, result)
    }

    @Test
    fun testQuickClassifyTransactionOut() {
        val result = classifier.quickClassify(
            packageName = "com.mbmobile",
            title = "Biến động số dư",
            text = "Tài khoản 67890 trừ 100,000 VND. Thanh toán dịch vụ."
        )
        assertEquals(NotificationCategory.TRANSACTION_OUT, result)
    }

    @Test
    fun testQuickClassifyRealMessage() {
        val result = classifier.quickClassify(
            packageName = "com.facebook.orca",
            title = "Messenger",
            text = "Nguyễn Văn A: Chào bạn, hôm nay có rảnh không?"
        )
        assertEquals(NotificationCategory.REAL_MESSAGE, result)
    }

    @Test
    fun testQuickClassifyGeneralAppNotification() {
        val result = classifier.quickClassify(
            packageName = "com.some.randomApp",
            title = "Thông báo hệ thống",
            text = "Phiên bản mới đã sẵn sàng"
        )
        assertEquals(NotificationCategory.GENERAL, result)
    }

    @Test
    fun testClassifyWithLLM() = runBlocking {
        val mockBrain: Brain = mock()
        whenever(mockBrain.ask(any())).thenReturn(BrainReply("TRANSACTION_IN"))

        val category = classifier.classifyWithLLM("Tài khoản nhận được 1.000.000đ", mockBrain)
        assertEquals(NotificationCategory.TRANSACTION_IN, category)
    }

    @Test
    fun promoWithSignedAmountIsStillAdvertisement() {
        val result = classifier.quickClassify(
            packageName = "com.mbmobile",
            title = "MB Bank ưu đãi",
            text = "Nhận ngay +50.000đ khi đăng ký thẻ tín dụng, giảm giá đến 50%"
        )
        assertEquals(NotificationCategory.ADVERTISEMENT, result)
    }

    @Test
    fun realTransactionWithAccountAndBalanceIsNotSwallowedByPromoWords() {
        val result = classifier.quickClassify(
            packageName = "com.mbmobile",
            title = "Biến động số dư",
            text = "Tài khoản 12345 cộng 1,000,000 VND. Số dư 5,000,000 VND. Ưu đãi hoàn tiền."
        )
        assertEquals(NotificationCategory.TRANSACTION_IN, result)
    }

    @Test
    fun emptyNotificationAllowlistDeniesAllButExplicitWildcardOrShell() {
        assertFalse(JarvisNotificationListener.isPackageAllowed("com.zing.zalo", emptySet()))
        assertFalse(JarvisNotificationListener.isPackageAllowed("com.evil.zalo", setOf("com.zing.zalo")))
        assertTrue(JarvisNotificationListener.isPackageAllowed("com.zing.zalo", setOf("com.zing.zalo")))
        assertTrue(JarvisNotificationListener.isPackageAllowed("com.zing.zalo", setOf("*")))
        assertTrue(JarvisNotificationListener.isPackageAllowed("com.android.shell", emptySet()))
    }
}
