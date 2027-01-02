package com.jarvis.mobile.automation

import java.util.Locale

sealed class SecurityCheckResult {
    object Allowed : SecurityCheckResult()
    data class Denied(val reason: String) : SecurityCheckResult()
    data class RequiresConfirmation(val actionDescription: String) : SecurityCheckResult()
}

object AutomationSecurity {

    val denyList: Set<String> get() = BANKING_AND_GOV_PACKAGES

    private val BANKING_AND_GOV_PACKAGES = setOf(
        "com.vnpay",
        "com.momo",
        "vn.com.techcombank",
        "com.mbmobile",
        "com.vietcombank",
        "vn.vnpay.bidv",
        "com.msb.psb",
        "com.zalopay",
        "vn.gov.vneid",
        "com.vpbank.mpos",
        "com.vpbank.neo",
        "com.vpb.neo",
        "com.tpb.mbanking",
        "com.acb.mobile",
        "vn.com.sacombank.mbanking",
        "com.seabank.mbanking",
        "com.mbv.vn.mbplus",
        "com.agribank.mobilebanking"
    )

    private val BANKING_PACKAGE_TOKENS = listOf(
        "vietinbank", "hdbank", "eximbank", "lienviet", "vpbank", "tpbank",
        "sacombank", "seabank", "techcombank", "vietcombank", "agribank", "bidv",
        "vneid", "momo", "zalopay", "vnpay", "mbmobile", "mbplus", "msb",
        "acb", "shb", "ocb", "abbank", "pvcombank", "kienlongbank", "namabank",
        "bacabank", "timo", "cake"
    )

    private val PACKAGE_NAME_REGEX = Regex("""^[A-Za-z][A-Za-z0-9_]*(\.[A-Za-z0-9_]+)+$""")
    private val COMPONENT_NAME_REGEX = Regex("""^[A-Za-z0-9_.]+/[A-Za-z0-9_.$]+$""")

    private val CONFIRMATION_KEYWORDS = listOf(
        "xóa", "delete", "gửi", "send", "đăng", "post", "chuyển", "thanh toán",
        "xóa dữ liệu", "clear data", "mua", "buy", "đặt hàng", "order",
        "xác nhận", "confirm", "pay", "transfer", "gọi", "call", "hủy", "cancel"
    )

    fun isValidPackageName(packageName: String): Boolean =
        PACKAGE_NAME_REGEX.matches(packageName.trim())

    fun isValidComponentName(component: String): Boolean =
        COMPONENT_NAME_REGEX.matches(component.trim())

    fun isPackageDenied(packageName: String): Boolean {
        val pkg = packageName.trim().lowercase(Locale.ROOT)
        // Unknown/invalid package is treated as denied: automation must fail closed.
        if (!PACKAGE_NAME_REGEX.matches(pkg)) return true
        if (BANKING_AND_GOV_PACKAGES.any { pkg == it || pkg.startsWith("$it.") }) return true
        val segments = pkg.split('.')
        return BANKING_PACKAGE_TOKENS.any { token ->
            segments.any { seg -> seg == token || (token.length >= 6 && seg.contains(token)) }
        }
    }

    fun checkSecurity(
        action: JarvisAction,
        currentPackage: String,
        targetNode: NodeSnapshot? = null,
        confirmationEnabled: Boolean = true
    ): SecurityCheckResult {
        // E1: Deny-list Check
        if (action is JarvisAction.OpenApp) {
            if (!isValidPackageName(action.packageName)) {
                return SecurityCheckResult.Denied(
                    "Tên gói ứng dụng không hợp lệ (${action.packageName})."
                )
            }
            if (isPackageDenied(action.packageName)) {
                return SecurityCheckResult.Denied(
                    "Tôi không thể tự động điều khiển ứng dụng tài chính/hành chính (${action.packageName}), bạn vui lòng tự thao tác."
                )
            }
        }

        if (!isValidPackageName(currentPackage)) {
            return SecurityCheckResult.Denied(
                "Không xác định chắc chắn ứng dụng đang mở (windowPackage='${currentPackage}'). Từ chối tự động hóa để bảo đảm an toàn."
            )
        }

        if (isPackageDenied(currentPackage)) {
            return SecurityCheckResult.Denied(
                "Đang ở ứng dụng nhạy cảm ($currentPackage). Tôi không thể thực thi tự động hóa tại đây để bảo vệ an toàn cho bạn."
            )
        }

        // E2: Confirmation Gate Check
        if (confirmationEnabled) {
            val description = getSensitiveActionDescription(action, targetNode)
            if (description != null) {
                return SecurityCheckResult.RequiresConfirmation(description)
            }
        }

        return SecurityCheckResult.Allowed
    }

    private fun getSensitiveActionDescription(action: JarvisAction, targetNode: NodeSnapshot?): String? {
        val nodeText = (targetNode?.text.orEmpty() + " " + targetNode?.contentDescription.orEmpty()).lowercase(Locale.ROOT)

        val isSensitiveNodeText = CONFIRMATION_KEYWORDS.any { nodeText.contains(it) }

        return when (action) {
            is JarvisAction.ClickText -> {
                val textLower = action.text.lowercase(Locale.ROOT)
                if (CONFIRMATION_KEYWORDS.any { textLower.contains(it) }) {
                    "Nhấp vào nút '${action.text}'"
                } else null
            }
            is JarvisAction.ClickNode -> {
                if (isSensitiveNodeText) {
                    "Thực hiện nút '${targetNode?.text?.ifBlank { targetNode.contentDescription } ?: "chỉ mục ${action.index}"}'"
                } else null
            }
            is JarvisAction.TypeText -> {
                if (isSensitiveNodeText || action.text.contains("send", ignoreCase = true)) {
                    "Nhập văn bản '${action.text}'"
                } else null
            }
            else -> null
        }
    }

    fun wrapUiSnapshot(snapshotText: String): String {
        return "<ui_screen_data>\n$snapshotText\n</ui_screen_data>"
    }
}
