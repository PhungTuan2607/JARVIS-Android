package com.jarvis.mobile.ui.home

import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.fragment.app.FragmentActivity
import androidx.health.connect.client.PermissionController
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.jarvis.mobile.core.security.BiometricPromptHelper
import com.jarvis.mobile.domain.health.HealthConnectManager
import com.jarvis.mobile.domain.model.HomeActions
import com.jarvis.mobile.domain.model.HomeUiState
import com.jarvis.mobile.domain.model.OwnerUiModel
import com.jarvis.mobile.security.FaceEmbeddingStore
import com.jarvis.mobile.security.FaceVerifyActivity
import com.jarvis.mobile.security.TrustedBluetoothHelper
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class PrivacyAppInfo(
    val packageName: String,
    val name: String,
    val category: String
)

val POPULAR_APPS = listOf(
    PrivacyAppInfo("com.zing.zalo", "Zalo", "App nhắn tin"),
    PrivacyAppInfo("com.facebook.orca", "Facebook Messenger", "App nhắn tin"),
    PrivacyAppInfo("org.telegram.messenger", "Telegram", "App nhắn tin"),
    PrivacyAppInfo("com.whatsapp", "WhatsApp", "App nhắn tin"),
    PrivacyAppInfo("com.google.android.apps.messaging", "Tin nhắn SMS", "App nhắn tin"),
    PrivacyAppInfo("com.VCB", "Vietcombank", "Ngân hàng"),
    PrivacyAppInfo("vn.com.techcombank.bb.app", "Techcombank", "Ngân hàng"),
    PrivacyAppInfo("com.mbmobile", "MB Bank", "Ngân hàng"),
    PrivacyAppInfo("com.mservice.momopay", "Ví MoMo", "Ví điện tử")
)

fun isNotificationServiceEnabled(context: Context): Boolean {
    val pkgName = context.packageName
    val flat = Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners")
    return flat != null && flat.contains(pkgName)
}

@Composable
private fun PrivacyAccordion(
    title: String,
    badge: String,
    dotColor: Color,
    badgeColor: Color,
    expanded: Boolean,
    borderAccent: Color = JC.Line,
    onToggle: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    val haptic = LocalHapticFeedback.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(JC.Card)
            .border(1.dp, if (expanded) borderAccent else JC.CardBorder, RoundedCornerShape(12.dp)),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onToggle()
                }
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(6.dp).background(dotColor, CircleShape))
            Spacer(Modifier.width(8.dp))
            Text(
                text = title,
                color = JC.TextMain,
                fontFamily = FontFamily.Monospace,
                fontSize = 10.5.sp,
                letterSpacing = 1.2.sp,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = badge,
                color = badgeColor,
                fontFamily = FontFamily.Monospace,
                fontSize = 9.5.sp,
                letterSpacing = 0.8.sp,
            )
            Spacer(Modifier.width(4.dp))
            Icon(
                imageVector = if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                contentDescription = if (expanded) "Thu gọn" else "Mở rộng",
                tint = JC.IconDim,
                modifier = Modifier.size(18.dp),
            )
        }
        AnimatedVisibility(
            visible = expanded,
            enter = fadeIn() + expandVertically(),
            exit = fadeOut() + shrinkVertically(),
        ) {
            Column(
                modifier = Modifier.padding(start = 14.dp, end = 14.dp, bottom = 14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                RowDivider()
                content()
            }
        }
    }
}

@Composable
fun PrivacyPanel(
    ui: HomeUiState,
    actions: HomeActions,
    isOwnerSessionActive: Boolean = false,
    isOwnerVoiceEnrolled: Boolean = false,
    wizardState: EnrollmentWizardUiState = EnrollmentWizardUiState(),
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val dateFormat = remember { SimpleDateFormat("dd/MM HH:mm:ss", Locale.getDefault()) }

    fun requireAuthForSensitiveAction(reason: String, onVerified: () -> Unit) {
        val activity = context as? FragmentActivity
        if (activity == null) {
            onVerified()
            return
        }
        val helper = BiometricPromptHelper(activity, allowDeviceCredential = true)
        if (!helper.canAuthenticate()) {
            onVerified()
            return
        }
        scope.launch {
            val ok = helper.authenticate(
                title = "Xác minh danh tính",
                subtitle = reason,
                description = "Xác thực bằng vân tay, khuôn mặt hoặc PIN để thay đổi hồ sơ bảo mật."
            )
            if (ok) onVerified()
        }
    }

    var bgPermissions by remember { mutableStateOf(PermissionStatusHelper.readAll(context)) }
    var notifGranted by remember { mutableStateOf(isNotificationServiceEnabled(context)) }
    var faceRefreshTick by remember { mutableStateOf(0) }
    var showEnrollmentDialog by remember { mutableStateOf(false) }
    var ownerStatusMsg by remember { mutableStateOf<String?>(null) }

    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                bgPermissions = PermissionStatusHelper.readAll(context)
                notifGranted = isNotificationServiceEnabled(context)
                faceRefreshTick++
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val bgGrantedCount = bgPermissions.count { it.granted }
    val allBgGranted = bgGrantedCount == bgPermissions.size
    val allCorePermsOk = allBgGranted && notifGranted

    // Chỉ mở 1 accordion tại 1 thời điểm; tự mở QUYỀN HỆ THỐNG nếu còn thiếu quyền.
    var openSection by rememberSaveable {
        mutableStateOf(if (allCorePermsOk) "" else "permissions")
    }
    fun toggleSection(key: String) {
        openSection = if (openSection == key) "" else key
    }

    val healthConnectManager = remember(context) { HealthConnectManager(context) }
    val requestPermissionActivityContract = remember { PermissionController.createRequestPermissionResultContract() }
    val healthPermissionLauncher = rememberLauncherForActivityResult(
        contract = requestPermissionActivityContract
    ) {
        actions.onRefreshHealthConnectStatus()
    }

    val (startHour, endHour) = ui.quietHours
    val ownerList = ui.ownerList
    val faceTemplates = remember(showEnrollmentDialog, faceRefreshTick) {
        FaceEmbeddingStore.loadAllTemplates(context)
    }
    var trustedBtEnabled by remember { mutableStateOf(TrustedBluetoothHelper.isEnabled(context)) }
    var trustedBtList by remember { mutableStateOf(TrustedBluetoothHelper.getTrustedNames(context)) }
    val connectedBtDevices = remember(faceRefreshTick) {
        TrustedBluetoothHelper.getConnectedBluetoothDeviceNames(context)
    }
    val trustedBtName = remember(faceRefreshTick, trustedBtEnabled, trustedBtList) {
        TrustedBluetoothHelper.getConnectedTrustedDeviceName(context)
    }
    val displayOwners = if (ownerList.isNotEmpty()) ownerList else listOf(
        OwnerUiModel(1, "Hồ sơ 1", isOwnerVoiceEnrolled)
    )
    val enrolledVoiceCount = displayOwners.count { it.isEnrolled }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(JC.Bg),
        contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 72.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // 1. QUYỀN HỆ THỐNG (Quyền chạy nền + Đọc thông báo + Health Connect)
        item(key = "acc_permissions") {
            val totalGranted = bgGrantedCount + if (notifGranted) 1 else 0
            val totalCount = bgPermissions.size + 1
            PrivacyAccordion(
                title = "QUYỀN HỆ THỐNG",
                badge = "$totalGranted/$totalCount",
                dotColor = if (allCorePermsOk) JC.Green else JC.Amber,
                badgeColor = if (allCorePermsOk) JC.Green else JC.Amber,
                borderAccent = if (allCorePermsOk) JC.Line else JC.Amber.copy(alpha = 0.5f),
                expanded = openSection == "permissions",
                onToggle = { toggleSection("permissions") },
            ) {
                Text(
                    "QUYỀN CHẠY NỀN",
                    color = JC.TextDim,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 9.5.sp,
                    letterSpacing = 1.4.sp,
                )
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    bgPermissions.forEachIndexed { idx, perm ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(JC.Bg)
                                .clickable { PermissionStatusHelper.openSettings(context, perm.type) }
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(perm.label, color = JC.TextMain, fontSize = 12.5.sp, modifier = Modifier.weight(1f))
                            Text(
                                text = if (perm.granted) "ĐÃ CẤP" else "CẤP NGAY →",
                                color = if (perm.granted) JC.Green else JC.Amber,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 9.5.sp,
                            )
                        }
                    }
                }

                RowDivider()
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Quyền đọc thông báo", color = JC.TextMain, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                        Text(
                            if (notifGranted) "Đã cấp quyền" else "Chưa cấp quyền",
                            color = if (notifGranted) JC.Green else JC.Red,
                            fontSize = 11.sp,
                        )
                    }
                    TextButton(onClick = {
                        context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                    }) {
                        Text("Cài đặt", color = JC.BlueLight, fontSize = 12.sp)
                    }
                }

                RowDivider()
                val isHcAvailable = ui.isHealthConnectAvailable
                val isHcGranted = ui.isHealthConnectGranted
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("Health Connect", color = JC.TextMain, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                            Text(
                                when {
                                    !isHcAvailable -> "Không khả dụng trên thiết bị này"
                                    isHcGranted -> "Đã cấp quyền"
                                    else -> "Chưa cấp quyền"
                                },
                                color = when {
                                    !isHcAvailable -> JC.Amber
                                    isHcGranted -> JC.Green
                                    else -> JC.Red
                                },
                                fontSize = 11.sp,
                            )
                        }
                        Switch(
                            checked = ui.isHealthConnectEnabled,
                            onCheckedChange = { actions.onToggleHealthConnect(it) },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = JC.OnBlue,
                                checkedTrackColor = JC.Blue,
                                uncheckedThumbColor = JC.Off,
                                uncheckedTrackColor = JC.ChipOff,
                            ),
                        )
                    }
                    if (isHcAvailable && !isHcGranted) {
                        Button(
                            onClick = {
                                healthPermissionLauncher.launch(healthConnectManager.getRequiredPermissions())
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = JC.Green),
                            shape = RoundedCornerShape(8.dp),
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                                contentDescription = null,
                                modifier = Modifier.size(15.dp),
                                tint = Color.White,
                            )
                            Spacer(Modifier.width(6.dp))
                            Text("Cấp quyền Health", color = Color.White, fontSize = 12.5.sp)
                        }
                    }
                    ui.healthSummaryText?.let { summary ->
                        Text(summary, color = JC.BlueLight, fontSize = 11.5.sp)
                    }
                }
            }
        }

        // 2. BẢO MẬT & HỒ SƠ (Phiên hiện tại + Trusted Bluetooth + Thẻ hồ sơ Face/Giọng)
        item(key = "acc_owner_security") {
            PrivacyAccordion(
                title = "BẢO MẬT & HỒ SƠ",
                badge = "FACE ${faceTemplates.size} · VOICE $enrolledVoiceCount/2",
                dotColor = JC.Blue,
                badgeColor = JC.BlueLight,
                expanded = openSection == "security",
                onToggle = { toggleSection("security") },
            ) {
                // Trạng thái phiên hiện tại
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(JC.Bg)
                        .border(1.dp, JC.CardBorder, RoundedCornerShape(10.dp))
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        Box(
                            Modifier
                                .size(8.dp)
                                .background(if (isOwnerSessionActive) JC.Green else JC.TextDim, CircleShape)
                        )
                        Column {
                            Text(
                                text = if (isOwnerSessionActive) "Phiên đã mở khóa" else "Chế độ Khách (chưa xác minh)",
                                color = JC.TextMain,
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = if (isOwnerSessionActive) {
                                    "Có thể dùng tính năng cá nhân & bảo mật"
                                } else {
                                    "Giới hạn truy cập ghi chú, lịch và dữ liệu riêng"
                                },
                                color = JC.TextDim,
                                fontSize = 10.5.sp,
                            )
                        }
                    }
                    TextButton(onClick = { actions.onOpenOwnerVerification() }) {
                        Text(
                            if (isOwnerSessionActive) "Xác minh lại" else "Xác minh",
                            color = JC.BlueLight,
                            fontSize = 12.sp,
                        )
                    }
                }

                // Trusted Bluetooth (có công tắc bật/tắt & quản lý thiết bị)
                RowDivider()
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("Tai nghe tin cậy (Bluetooth)", color = JC.TextMain, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                            Text(
                                when {
                                    !trustedBtEnabled -> "Đã tắt tự mở khóa qua tai nghe"
                                    trustedBtName != null -> "Đang kết nối: $trustedBtName · Tự mở khóa phiên"
                                    else -> "Chưa kết nối thiết bị trong danh sách tin cậy"
                                },
                                color = if (trustedBtEnabled && trustedBtName != null) JC.Green else JC.TextDim,
                                fontSize = 11.sp,
                            )
                        }
                        Switch(
                            checked = trustedBtEnabled,
                            onCheckedChange = { enable ->
                                requireAuthForSensitiveAction(
                                    if (enable) "Bật tự mở khóa qua Bluetooth tin cậy" else "Tắt Bluetooth tin cậy"
                                ) {
                                    TrustedBluetoothHelper.setEnabled(context, enable)
                                    trustedBtEnabled = enable
                                }
                            },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = JC.OnBlue,
                                checkedTrackColor = JC.Blue,
                                uncheckedThumbColor = JC.Off,
                                uncheckedTrackColor = JC.ChipOff,
                            ),
                        )
                    }
                    if (trustedBtEnabled) {
                        Text(
                            "Lưu ý: khi tai nghe tin cậy đang kết nối, phiên cá nhân sẽ không tự hết hạn.",
                            color = JC.Amber,
                            fontSize = 10.5.sp,
                        )
                        if (connectedBtDevices.isNotEmpty()) {
                            connectedBtDevices.forEach { devName ->
                                val isTrusted = trustedBtList.any { key ->
                                    devName.lowercase(Locale.ROOT).contains(key)
                                }
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(JC.Bg)
                                        .padding(horizontal = 10.dp, vertical = 6.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        devName,
                                        color = JC.TextMain,
                                        fontSize = 12.sp,
                                        modifier = Modifier.weight(1f),
                                    )
                                    TextButton(onClick = {
                                        requireAuthForSensitiveAction(
                                            if (isTrusted) "Gỡ '$devName' khỏi danh sách tin cậy"
                                            else "Thêm '$devName' vào danh sách tin cậy"
                                        ) {
                                            if (isTrusted) {
                                                TrustedBluetoothHelper.removeTrustedDevice(context, devName)
                                            } else {
                                                TrustedBluetoothHelper.addTrustedDevice(context, devName)
                                            }
                                            trustedBtList = TrustedBluetoothHelper.getTrustedNames(context)
                                        }
                                    }) {
                                        Text(
                                            if (isTrusted) "Gỡ bỏ" else "Tin cậy",
                                            color = if (isTrusted) JC.Red else JC.BlueLight,
                                            fontSize = 11.5.sp,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Thẻ hồ sơ gộp (Khuôn mặt + Giọng nói)
                RowDivider()
                Text(
                    "HỒ SƠ NGƯỜI DÙNG (TỐI ĐA 2)",
                    color = JC.TextDim,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 9.5.sp,
                    letterSpacing = 1.4.sp,
                )
                listOf(1, 2).forEach { id ->
                    val voiceOwner = displayOwners.firstOrNull { it.id == id }
                    val rawName = voiceOwner?.name?.takeIf { it.isNotBlank() } ?: "Hồ sơ $id"
                    val displayName = rawName
                        .replace("Chủ nhân 1", "Hồ sơ 1")
                        .replace("Chủ nhân 2", "Hồ sơ 2")
                    val faceTpl = faceTemplates.firstOrNull { it.ownerId == id }
                    val voiceEnrolled = voiceOwner?.isEnrolled == true
                    val initial = displayName.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "$id"

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(JC.Bg)
                            .border(1.dp, JC.CardBorder, RoundedCornerShape(10.dp))
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(CircleShape)
                                    .background(if (faceTpl != null || voiceEnrolled) JC.Blue.copy(alpha = 0.2f) else JC.ChipOff)
                                    .border(1.dp, if (faceTpl != null || voiceEnrolled) JC.Blue else JC.CardBorder, CircleShape),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = initial,
                                    color = if (faceTpl != null || voiceEnrolled) JC.BlueLight else JC.TextDim,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = displayName,
                                    color = JC.TextMain,
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    text = "Khuôn mặt: ${if (faceTpl != null) "Đã lưu" else "Chưa có"} · Giọng nói: ${if (voiceEnrolled) "Đã lưu" else "Chưa có"}",
                                    color = if (faceTpl != null || voiceEnrolled) JC.Green else JC.TextDim,
                                    fontSize = 11.sp,
                                )
                            }
                        }

                        // Hành động Khuôn mặt
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = if (faceTpl != null) "Khuôn mặt · Đã đăng ký" else "Khuôn mặt · Chưa đăng ký",
                                color = JC.TextBody,
                                fontSize = 12.sp,
                                modifier = Modifier.weight(1f),
                            )
                            Row {
                                TextButton(onClick = {
                                    val launchEnroll = {
                                        context.startActivity(
                                            FaceVerifyActivity.createEnrollIntent(
                                                context,
                                                ownerId = id,
                                                ownerLabel = displayName
                                            )
                                        )
                                    }
                                    if (faceTpl != null) {
                                        requireAuthForSensitiveAction("Quét lại khuôn mặt $displayName", launchEnroll)
                                    } else {
                                        launchEnroll()
                                    }
                                }) {
                                    Text(if (faceTpl != null) "Quét lại" else "Đăng ký", color = JC.Blue, fontSize = 12.sp)
                                }
                                if (faceTpl != null) {
                                    TextButton(onClick = {
                                        requireAuthForSensitiveAction("Xóa khuôn mặt $displayName") {
                                            FaceEmbeddingStore.clear(context, id)
                                            faceRefreshTick++
                                        }
                                    }) {
                                        Text("Xóa", color = JC.Red, fontSize = 12.sp)
                                    }
                                }
                            }
                        }

                        // Hành động Giọng nói
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = if (voiceEnrolled) "Giọng nói · Đã đăng ký" else "Giọng nói · Chưa đăng ký",
                                color = JC.TextBody,
                                fontSize = 12.sp,
                                modifier = Modifier.weight(1f),
                            )
                            Row {
                                TextButton(onClick = {
                                    val openWizard = {
                                        actions.onOpenEnrollmentWizard(id, displayName)
                                        showEnrollmentDialog = true
                                    }
                                    if (voiceEnrolled) {
                                        requireAuthForSensitiveAction("Ghi lại mẫu giọng $displayName", openWizard)
                                    } else {
                                        openWizard()
                                    }
                                }) {
                                    Text(if (voiceEnrolled) "Ghi lại" else "Ghi mẫu", color = JC.Blue, fontSize = 12.sp)
                                }
                                if (voiceEnrolled) {
                                    TextButton(onClick = {
                                        requireAuthForSensitiveAction("Xóa mẫu giọng $displayName") {
                                            actions.onDeleteOwnerVoice(id) { res -> ownerStatusMsg = res }
                                        }
                                    }) {
                                        Text("Xóa", color = JC.RedDim, fontSize = 12.sp)
                                    }
                                }
                            }
                        }
                    }
                }
                if (faceTemplates.isNotEmpty()) {
                    TextButton(
                        onClick = {
                            context.startActivity(
                                FaceVerifyActivity.createVerifyIntent(context, System.currentTimeMillis())
                            )
                        },
                        modifier = Modifier.align(Alignment.End),
                    ) {
                        Text("Thử nhận diện khuôn mặt", color = JC.Green, fontSize = 12.sp)
                    }
                }
                PrimaryButton(
                    text = "Thêm hồ sơ (tối đa 2)",
                    enabled = enrolledVoiceCount < 2,
                    onClick = {
                        val nextId = if (!displayOwners.any { it.id == 1 && it.isEnrolled }) 1 else 2
                        actions.onOpenEnrollmentWizard(nextId, "Hồ sơ $nextId")
                        showEnrollmentDialog = true
                    },
                )
                ownerStatusMsg?.let {
                    Text(it, color = JC.Amber, fontSize = 11.sp)
                }
            }
        }

        // 3. CHỦ ĐỘNG & THÔNG BÁO (Quiet Hours + Calendar Triggers + Allowed Apps)
        item(key = "acc_proactive") {
            val quietLabel = String.format(Locale.getDefault(), "%02d–%02dH", startHour, endHour)
            PrivacyAccordion(
                title = "CHỦ ĐỘNG & THÔNG BÁO",
                badge = quietLabel,
                dotColor = JC.Purple,
                badgeColor = JC.BlueLight,
                expanded = openSection == "proactive",
                onToggle = { toggleSection("proactive") },
            ) {
                Text(
                    "Khung giờ yên tĩnh: ${String.format(Locale.getDefault(), "%02d:00", startHour)} → ${String.format(Locale.getDefault(), "%02d:00", endHour)}",
                    color = JC.TextMain,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Medium,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Từ: ", color = JC.TextDim, fontSize = 12.sp)
                        IconButton(onClick = {
                            actions.onUpdateQuietHours(if (startHour > 0) startHour - 1 else 23, endHour)
                        }, modifier = Modifier.size(28.dp)) {
                            Text("<", color = JC.BlueLight, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                        }
                        Text(String.format(Locale.getDefault(), "%02d:00", startHour), color = JC.BlueLight, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        IconButton(onClick = {
                            actions.onUpdateQuietHours((startHour + 1) % 24, endHour)
                        }, modifier = Modifier.size(28.dp)) {
                            Text(">", color = JC.BlueLight, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Đến: ", color = JC.TextDim, fontSize = 12.sp)
                        IconButton(onClick = {
                            actions.onUpdateQuietHours(startHour, if (endHour > 0) endHour - 1 else 23)
                        }, modifier = Modifier.size(28.dp)) {
                            Text("<", color = JC.BlueLight, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                        }
                        Text(String.format(Locale.getDefault(), "%02d:00", endHour), color = JC.BlueLight, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        IconButton(onClick = {
                            actions.onUpdateQuietHours(startHour, (endHour + 1) % 24)
                        }, modifier = Modifier.size(28.dp)) {
                            Text(">", color = JC.BlueLight, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }

                RowDivider()
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Calendar Triggers", color = JC.TextMain, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                        Text("Nhắc trước 30 phút cho sự kiện sắp tới", color = JC.TextDim, fontSize = 11.sp)
                    }
                    Switch(
                        checked = ui.isCalendarTriggersEnabled,
                        onCheckedChange = { actions.onToggleCalendarTriggers(it) },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = JC.OnBlue,
                            checkedTrackColor = JC.Blue,
                            uncheckedThumbColor = JC.Off,
                            uncheckedTrackColor = JC.ChipOff,
                        ),
                    )
                }

                RowDivider()
                Text(
                    "ỨNG DỤNG CHO PHÉP LỌC THÔNG BÁO",
                    color = JC.TextDim,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 9.5.sp,
                    letterSpacing = 1.4.sp,
                )
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    POPULAR_APPS.forEach { app ->
                        val isAllowed = ui.allowedApps.any { allowed ->
                            app.packageName.lowercase().contains(allowed.lowercase())
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(JC.Bg)
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(app.name, color = JC.TextMain, fontSize = 12.5.sp, fontWeight = FontWeight.Medium)
                                Text("${app.category} · ${app.packageName}", color = JC.TextDim, fontSize = 10.5.sp)
                            }
                            Switch(
                                checked = isAllowed,
                                onCheckedChange = { actions.onToggleAllowedApp(app.packageName, it) },
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = JC.OnBlue,
                                    checkedTrackColor = JC.Green,
                                    uncheckedThumbColor = JC.Off,
                                    uncheckedTrackColor = JC.ChipOff,
                                ),
                            )
                        }
                    }
                }
            }
        }

        // 4. NHẬT KÝ RIÊNG TƯ (Proactive Audit Log)
        item(key = "acc_audit_log") {
            PrivacyAccordion(
                title = "NHẬT KÝ RIÊNG TƯ",
                badge = "${ui.proactiveAuditLogs.size}",
                dotColor = JC.IconDim,
                badgeColor = JC.TextDim,
                expanded = openSection == "audit",
                onToggle = { toggleSection("audit") },
            ) {
                if (ui.proactiveAuditLogs.isEmpty()) {
                    Text(
                        "Chưa có nhật ký sự kiện proactive nào.",
                        color = JC.TextDim,
                        fontSize = 12.5.sp,
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        ui.proactiveAuditLogs.take(10).forEach { log ->
                            val dateStr = dateFormat.format(Date(log.timestamp))
                            val isAllowed = log.decision == "ALLOWED"
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(JC.Bg)
                                    .padding(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            text = log.action.removePrefix("PROACTIVE_"),
                                            color = JC.TextMain,
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Medium,
                                        )
                                        Spacer(Modifier.width(6.dp))
                                        Text(
                                            text = if (isAllowed) "TRIGGERED" else "SKIPPED",
                                            color = if (isAllowed) JC.Green else JC.Amber,
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 9.5.sp,
                                        )
                                    }
                                    Text(log.details, color = JC.TextDim, fontSize = 11.sp)
                                }
                                Spacer(Modifier.width(6.dp))
                                Text(dateStr, color = JC.TextDim, fontFamily = FontFamily.Monospace, fontSize = 9.5.sp)
                            }
                        }
                    }
                }
            }
        }
    }

    if (showEnrollmentDialog) {
        VoiceEnrollmentWizardDialog(
            state = wizardState,
            onDismiss = {
                actions.onCancelOwnerEnrollment()
                showEnrollmentDialog = false
            },
            onMeasureNoise = actions::onMeasureEnrollmentNoise,
            onProceedToSamples = actions::onProceedToEnrollmentSamples,
            onRecordSample = actions::onRecordEnrollmentSample,
            onNextSampleOrCalibrate = actions::onNextEnrollmentSampleOrCalibrate,
            onRunCalibrationTest = actions::onRunEnrollmentCalibrationTest,
            onConfirmSave = {
                actions.onConfirmSaveEnrollment { res -> ownerStatusMsg = res }
            },
        )
    }
}
