package com.jarvis.mobile.ui.home

import android.annotation.SuppressLint
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.jarvis.mobile.domain.model.OwnerUiModel
import dev.jeziellago.compose.markdowntext.MarkdownText
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Image
import com.jarvis.mobile.domain.model.HomeActions
import com.jarvis.mobile.domain.model.HomeUiState
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.SuggestionChipDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.res.stringResource
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jarvis.mobile.BuildConfig
import com.jarvis.mobile.R
import com.jarvis.mobile.domain.model.ChatMessage
import com.jarvis.mobile.domain.model.SessionSummary
import com.jarvis.mobile.domain.model.SttEngineType
import com.jarvis.mobile.domain.model.VoiceSettings
import com.jarvis.mobile.domain.model.WakeSettings
import com.jarvis.mobile.presentation.HomeViewModel
import com.jarvis.mobile.voice.service.JarvisState
import java.text.SimpleDateFormat
import java.util.Locale
import kotlin.math.roundToInt

// ---------- Thành phần dùng chung ----------

@Composable
internal fun SectionLabel(text: String, trailing: String? = null, @SuppressLint("ModifierParameter") modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, color = JC.TextDim, fontFamily = FontFamily.Monospace, fontSize = 11.sp, letterSpacing = 2.sp, modifier = Modifier.weight(1f))
        if (trailing != null) Text(trailing, color = JC.TextDim, fontFamily = FontFamily.Monospace, fontSize = 11.sp)
    }
}

@Composable
internal fun PanelCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier
            .padding(horizontal = 16.dp)
            .fillMaxWidth()
            .background(JC.Card, RoundedCornerShape(16.dp))
            .border(1.dp, JC.CardBorder, RoundedCornerShape(16.dp)),
        content = content,
    )
}

@Composable
internal fun RowDivider() = Box(Modifier.fillMaxWidth().height(1.dp).background(JC.Divider))

@Composable
private fun PermissionStatusRow(label: String, granted: Boolean, onTap: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onTap).padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, color = JC.TextMain, fontSize = 12.sp, modifier = Modifier.weight(1f))
        Text(
            if (granted) "✓ Đã cấp" else "Mở cài đặt",
            color = if (granted) JC.Green else JC.Amber,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold
        )
    }
}

@Composable
internal fun SwitchRow(title: String, subtitle: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable { onChange(!checked) }.padding(horizontal = 16.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = JC.TextMain, fontSize = 15.sp)
            if (subtitle != null) Text(subtitle, color = JC.TextDim, fontSize = 12.sp, modifier = Modifier.padding(top = 3.dp))
        }
        Switch(
            checked = checked,
            onCheckedChange = onChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = JC.Blue, checkedTrackColor = JC.ChipOn, checkedBorderColor = JC.Blue,
                uncheckedThumbColor = JC.Off, uncheckedTrackColor = JC.ChipOff, uncheckedBorderColor = JC.Line,
            ),
        )
    }
}

@Composable
internal fun JarvisSlider(value: Float, onChange: (Float) -> Unit, range: ClosedFloatingPointRange<Float> = 0f..1f) {
    Slider(
        value = value, onValueChange = onChange, valueRange = range,
        colors = SliderDefaults.colors(thumbColor = JC.TextMain, activeTrackColor = JC.Blue, inactiveTrackColor = JC.Divider),
        modifier = Modifier.padding(horizontal = 8.dp),
    )
}

@Composable
internal fun PrimaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, icon: @Composable (() -> Unit)? = null) {
    val bg = if (enabled) JC.Blue else JC.Blue.copy(alpha = 0.4f)
    Row(
        modifier
            .fillMaxWidth()
            .height(54.dp)
            .background(bg.copy(alpha = 0.12f), RoundedCornerShape(30.dp))
            .padding(3.dp)
            .background(bg, RoundedCornerShape(27.dp))
            .then(if (enabled) Modifier.clickable(onClick = onClick) else Modifier),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) { icon(); Spacer(Modifier.size(10.dp)) }
        Text(text, color = if (enabled) JC.OnBlue else JC.OnBlue.copy(alpha = 0.5f), fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
internal fun FullReportDialog(
    markdownText: String,
    onDismiss: () -> Unit
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(JC.Bg)
                .padding(16.dp)
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "Báo cáo nghiên cứu chi tiết",
                        color = JC.TextMain,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold
                    )
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Filled.Close, contentDescription = "Đóng", tint = JC.TextMain)
                    }
                }
                RowDivider()
                Spacer(modifier = Modifier.height(12.dp))
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                ) {
                    SelectionContainer {
                        MarkdownText(
                            markdown = markdownText,
                            color = JC.TextMain,
                            fontSize = 15.sp
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun ChatBubbleStatic(m: ChatMessage) {
    val shape = if (m.fromUser) RoundedCornerShape(16.dp, 16.dp, 5.dp, 16.dp) else RoundedCornerShape(16.dp, 16.dp, 16.dp, 5.dp)
    var showFullDialog by remember { mutableStateOf(false) }

    if (showFullDialog) {
        FullReportDialog(markdownText = m.text, onDismiss = { showFullDialog = false })
    }

    val isLongAssistantMessage = !m.fromUser && (m.text.length > 400 || m.text.contains("#"))
    val previewText = if (!m.fromUser && m.text.length > 400) {
        m.text.take(400).trimEnd() + "…"
    } else {
        m.text
    }

    Box(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Box(
            Modifier
                .align(if (m.fromUser) Alignment.CenterEnd else Alignment.CenterStart)
                .widthIn(max = 320.dp)
                .then(if (m.fromUser) Modifier.background(JC.ChipOn, shape) else Modifier.border(1.dp, JC.Line, shape))
                .padding(horizontal = 13.dp, vertical = 9.dp),
        ) {
            Column {
                SelectionContainer {
                    if (m.fromUser) {
                        Text(m.text, color = JC.TextMain, fontSize = 14.sp, lineHeight = 20.sp)
                    } else {
                        MarkdownText(
                            markdown = previewText,
                            color = JC.TextBody,
                            fontSize = 14.sp
                        )
                    }
                }
                if (isLongAssistantMessage) {
                    Spacer(Modifier.height(6.dp))
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable { showFullDialog = true }
                            .padding(vertical = 4.dp),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "Xem toàn màn hình ↗",
                            color = JC.Blue,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }
        }
    }
}

private fun pct(v: Float) = "${(v * 100).roundToInt()}%"

// ---------- ON STREAM (H3) ----------

@Composable
internal fun WakePanel(s: WakeSettings, onChange: (WakeSettings) -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = 8.dp, bottom = 32.dp)) {
        PanelCard {
            SwitchRow("Wake word", "Gọi \"Jarvis\" để bắt đầu nói", s.enabled) { onChange(s.copy(enabled = it)) }
            RowDivider()
            SwitchRow("Chạy nền", "Nghe cả khi ở app khác hoặc tắt màn hình", s.background || s.alwaysOnBackground) {
                onChange(s.copy(background = it, alwaysOnBackground = it))
            }
            RowDivider()
            SwitchRow("Xác thực chủ nhân (CAM++ / Face)", "Bật: bung popup quét mặt nếu giọng chưa khớp. Tắt: vào thẳng Public", s.ownerOnly) { onChange(s.copy(ownerOnly = it)) }
            RowDivider()
            SwitchRow("Chế độ khách (Guest Mode)", "Tắt hẳn mic ngầm; chỉ nghe khi bấm nút trên màn hình", s.guestModeEnabled) { onChange(s.copy(guestModeEnabled = it)) }
            if (BuildConfig.ENABLE_LIVE_MODE) {
                RowDivider()
                SwitchRow("Chế độ Live Mode", "Đàm thoại trực tiếp thời gian thực", s.liveMode) { onChange(s.copy(liveMode = it)) }
            }
        }
        val level = when { s.sensitivity < 0.34f -> "Thấp"; s.sensitivity > 0.66f -> "Cao"; else -> "Vừa" }
        SectionLabel("ĐỘ NHẠY", level)
        PanelCard(Modifier) {
            Spacer(Modifier.height(4.dp))
            JarvisSlider(s.sensitivity, { onChange(s.copy(sensitivity = it)) })
            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 12.dp)) {
                Text("Ít nhầm", color = JC.TextDim, fontSize = 11.sp, modifier = Modifier.weight(1f))
                Text("Dễ gọi", color = JC.TextDim, fontSize = 11.sp)
            }
        }
        SectionLabel("KÍCH HOẠT KHÁC")
        PanelCard {
            SwitchRow("Nút tai nghe Bluetooth", null, s.headsetButton) { onChange(s.copy(headsetButton = it)) }
        }
        val qCtx = androidx.compose.ui.platform.LocalContext.current
        val routines = remember { com.jarvis.mobile.bixby.BixbyQuickCommands.listAll(qCtx) }
        SectionLabel("KIỂM TRA QUYỀN CHẠY NỀN")
        val hasMic = androidx.core.content.ContextCompat.checkSelfPermission(qCtx, android.Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED
        val hasOverlay = android.provider.Settings.canDrawOverlays(qCtx)
        val hasBgLoc = android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.Q ||
            androidx.core.content.ContextCompat.checkSelfPermission(qCtx, android.Manifest.permission.ACCESS_BACKGROUND_LOCATION) == android.content.pm.PackageManager.PERMISSION_GRANTED
        val hasNotifAccess = android.provider.Settings.Secure.getString(qCtx.contentResolver, "enabled_notification_listeners")
            ?.contains(qCtx.packageName) == true
        val pm = qCtx.getSystemService(android.content.Context.POWER_SERVICE) as? android.os.PowerManager
        val isBatteryFree = pm?.isIgnoringBatteryOptimizations(qCtx.packageName) == true
        val hasShizuku = com.jarvis.mobile.automation.ShizukuManager.hasPermission()
        PanelCard {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                PermissionStatusRow("Micro (RECORD_AUDIO)", hasMic) {
                    qCtx.startActivity(android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.parse("package:${qCtx.packageName}")).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
                }
                RowDivider()
                PermissionStatusRow("Hiển thị đè (Overlay / Face popup)", hasOverlay) {
                    qCtx.startActivity(android.content.Intent(android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION, android.net.Uri.parse("package:${qCtx.packageName}")).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
                }
                RowDivider()
                PermissionStatusRow("Truy cập thông báo", hasNotifAccess) {
                    qCtx.startActivity(android.content.Intent(android.provider.Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
                }
                RowDivider()
                PermissionStatusRow("Pin không hạn chế (qua đêm)", isBatteryFree) {
                    qCtx.startActivity(android.content.Intent(android.provider.Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
                }
                RowDivider()
                PermissionStatusRow("Vị trí chạy nền (Luôn cho phép)", hasBgLoc) {
                    qCtx.startActivity(android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.parse("package:${qCtx.packageName}")).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
                }
                RowDivider()
                PermissionStatusRow("Shizuku (không cần Trợ năng)", hasShizuku) {
                    com.jarvis.mobile.automation.ShizukuManager.openShizukuApp(qCtx)
                }
            }
        }
        SectionLabel("LỆNH NHANH / ROUTINES (BIXBY)")
        PanelCard {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                routines.forEachIndexed { idx, r ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(r.name, color = JC.TextMain, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                            Text(
                                "Nói: \"${r.triggerPhrase}\" · ${r.steps.size} bước" +
                                    if (r.conditionEvent.isNotBlank()) " · Tự chạy: ${r.conditionEvent}" else "",
                                color = JC.TextDim,
                                fontSize = 11.sp
                            )
                        }
                    }
                    if (idx < routines.lastIndex) RowDivider()
                }
            }
        }
    }
}

// ---------- Giọng JARVIS (H4) ----------

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun VoicePanel(
    s: VoiceSettings,
    sttEngine: SttEngineType = SttEngineType.AUTO,
    onChange: (VoiceSettings) -> Unit,
    onSttEngineChange: (SttEngineType) -> Unit = {},
    onVoiceProfileSelected: (String) -> Unit = {},
    onAddVocabulary: (term: String, spokenForms: String, onResult: (String) -> Unit) -> Unit = { _, _, _ -> },
    onDeleteOwnerVoice: (ownerId: Int, onResult: (String) -> Unit) -> Unit = { _, _ -> },
    onCancelOwnerEnrollment: () -> Unit = {},
    isOwnerVoiceEnrolled: Boolean = false,
    ownerList: List<OwnerUiModel> = emptyList(),
    wizardState: EnrollmentWizardUiState = EnrollmentWizardUiState(),
    onOpenEnrollmentWizard: (ownerId: Int, ownerName: String) -> Unit = { _, _ -> },
    onMeasureEnrollmentNoise: () -> Unit = {},
    onProceedToEnrollmentSamples: () -> Unit = {},
    onRecordEnrollmentSample: (Int) -> Unit = {},
    onNextEnrollmentSampleOrCalibrate: () -> Unit = {},
    onRunEnrollmentCalibrationTest: () -> Unit = {},
    onConfirmSaveEnrollment: (onResult: (String) -> Unit) -> Unit = {}
) {
    var vocabTerm by remember { mutableStateOf("") }
    var vocabForms by remember { mutableStateOf("") }
    var vocabMsg by remember { mutableStateOf<String?>(null) }
    var showEnrollmentDialog by remember { mutableStateOf(false) }
    var ownerStatusMsg by remember { mutableStateOf<String?>(null) }

    fun closeEnrollmentDialog() {
        onCancelOwnerEnrollment()
        showEnrollmentDialog = false
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = 8.dp, bottom = 32.dp)) {
        PanelCard {
            SwitchRow("Đọc câu trả lời", "Tắt: JARVIS chỉ trả lời bằng chữ", s.speak) { onChange(s.copy(speak = it)) }
        }
        SectionLabel("BỘ NHẬN DẠNG GIỌNG NÓI (STT ENGINE)")
        PanelCard {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                SttEngineType.values().forEachIndexed { index, engine ->
                    val isSelected = sttEngine == engine
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSttEngineChange(engine) }
                            .padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = engine.label,
                                color = if (isSelected) JC.TextMain else JC.BlueLight,
                                fontSize = 14.sp,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = engine.description,
                                color = JC.TextDim,
                                fontSize = 11.sp
                            )
                        }
                        if (isSelected) {
                            Box(
                                modifier = Modifier
                                    .size(10.dp)
                                    .background(JC.Blue, CircleShape)
                            )
                        }
                    }
                    if (index < SttEngineType.values().size - 1) {
                        RowDivider()
                    }
                }
            }
        }
        SectionLabel("ÂM LƯỢNG", pct(s.volume))
        PanelCard { Spacer(Modifier.height(4.dp)); JarvisSlider(s.volume, { onChange(s.copy(volume = it)) }); Spacer(Modifier.height(6.dp)) }
        SectionLabel("TỐC ĐỘ ĐỌC", String.format(Locale.US, "%.1f×", s.rate))
        PanelCard { Spacer(Modifier.height(4.dp)); JarvisSlider(s.rate, { onChange(s.copy(rate = (it * 10).roundToInt() / 10f)) }, 0.5f..2f); Spacer(Modifier.height(6.dp)) }
        SectionLabel("CAO ĐỘ (PITCH)", String.format(Locale.US, "%.1f×", s.pitch))
        PanelCard { Spacer(Modifier.height(4.dp)); JarvisSlider(s.pitch, { onChange(s.copy(pitch = (it * 10).roundToInt() / 10f)) }, 0.5f..2f); Spacer(Modifier.height(6.dp)) }
        if (s.voices.isNotEmpty()) {
            SectionLabel("GIỌNG (VOICE PROFILE)")
            FlowRow(
                modifier = Modifier.padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                s.voices.forEach { v ->
                    val on = v.id == s.voiceId
                    Box(
                        Modifier
                            .background(if (on) JC.ChipOn else Color.Transparent, RoundedCornerShape(17.dp))
                            .border(1.dp, if (on) JC.Blue else JC.Line, RoundedCornerShape(17.dp))
                            .clickable {
                                onVoiceProfileSelected(v.id)
                            }
                            .padding(vertical = 8.dp, horizontal = 14.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            v.label,
                            color = if (on) JC.TextMain else JC.BlueLight,
                            fontSize = 13.sp,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        }

        SectionLabel("THÊM TỪ VỰNG RIÊNG")
        PanelCard {
            Column(Modifier.padding(16.dp)) {
                OutlinedTextField(
                    value = vocabTerm,
                    onValueChange = { vocabTerm = it },
                    placeholder = { Text("Từ chuẩn (VD: Laravel, VS Code)", color = JC.TextDim, fontSize = 13.sp) },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = JC.Blue, unfocusedBorderColor = JC.Line, focusedTextColor = JC.TextMain, unfocusedTextColor = JC.TextMain),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = vocabForms,
                    onValueChange = { vocabForms = it },
                    placeholder = { Text("Phát âm sai (VD: la ra ven, lara ven)", color = JC.TextDim, fontSize = 13.sp) },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = JC.Blue, unfocusedBorderColor = JC.Line, focusedTextColor = JC.TextMain, unfocusedTextColor = JC.TextMain),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(10.dp))
                PrimaryButton("Lưu từ vựng", onClick = {
                    if (vocabTerm.isNotBlank()) {
                        onAddVocabulary(vocabTerm.trim(), vocabForms.trim()) { res ->
                            vocabMsg = res
                            vocabTerm = ""
                            vocabForms = ""
                        }
                    }
                })
                vocabMsg?.let {
                    Text(it, color = JC.Amber, fontSize = 11.sp, modifier = Modifier.padding(top = 6.dp))
                }
            }
        }

        SectionLabel("XÁC THỰC KHUÔN MẶT & THIẾT BỊ TIN CẬY")
        val faceCtx = androidx.compose.ui.platform.LocalContext.current
        var faceRefreshTick by remember { mutableStateOf(0) }
        val faceTemplates = remember(showEnrollmentDialog, faceRefreshTick) {
            com.jarvis.mobile.security.FaceEmbeddingStore.loadAllTemplates(faceCtx)
        }
        val trustedBtName = remember {
            com.jarvis.mobile.security.TrustedBluetoothHelper.getConnectedTrustedDeviceName(faceCtx)
        }
        PanelCard {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Trusted Bluetooth (Buds3 Pro)", color = JC.TextMain, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        Text(
                            if (trustedBtName != null) "Đang kết nối: $trustedBtName (Tự mở Owner)" else "Chưa kết nối tai nghe tin cậy",
                            color = if (trustedBtName != null) JC.Green else JC.TextDim,
                            fontSize = 12.sp
                        )
                    }
                }
                RowDivider()
                val faceOwners = listOf(1, 2).map { id ->
                    val name = ownerList.firstOrNull { it.id == id }?.name ?: "Chủ nhân $id"
                    val tpl = faceTemplates.firstOrNull { it.ownerId == id }
                    Triple(id, name, tpl)
                }
                faceOwners.forEach { (id, name, tpl) ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Face ID #$id — $name", color = JC.TextMain, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                            Text(
                                if (tpl != null) "Đã đăng ký (${tpl.backend}, ${tpl.dimension}d)" else "Chưa đăng ký khuôn mặt",
                                color = if (tpl != null) JC.Green else JC.TextDim,
                                fontSize = 12.sp
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            TextButton(onClick = {
                                faceCtx.startActivity(
                                    com.jarvis.mobile.security.FaceVerifyActivity.createEnrollIntent(
                                        faceCtx,
                                        ownerId = id,
                                        ownerLabel = name
                                    )
                                )
                            }) {
                                Text(if (tpl != null) "Quét lại" else "Đăng ký", color = JC.Blue, fontSize = 12.sp)
                            }
                            if (tpl != null) {
                                TextButton(onClick = {
                                    com.jarvis.mobile.security.FaceEmbeddingStore.clear(faceCtx, id)
                                    faceRefreshTick++
                                }) {
                                    Text("Xóa", color = JC.Red, fontSize = 12.sp)
                                }
                            }
                        }
                    }
                }
                if (faceTemplates.isNotEmpty()) {
                    RowDivider()
                    TextButton(
                        onClick = {
                            faceCtx.startActivity(
                                com.jarvis.mobile.security.FaceVerifyActivity.createVerifyIntent(
                                    faceCtx,
                                    System.currentTimeMillis()
                                )
                            )
                        },
                        modifier = Modifier.align(Alignment.End)
                    ) {
                        Text("Thử nhận diện (ID 1 & 2)", color = JC.Green, fontSize = 12.sp)
                    }
                }
            }
        }

        SectionLabel("MẪU GIỌNG CHỦ NHÂN (TỐI ĐA 2)")
        PanelCard {
            Column(Modifier.padding(16.dp)) {
                val displayOwners = if (ownerList.isNotEmpty()) ownerList else listOf(
                    OwnerUiModel(1, "Chủ nhân 1", isOwnerVoiceEnrolled)
                )

                displayOwners.forEach { owner ->
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                owner.name,
                                color = JC.TextMain,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                if (owner.isEnrolled) {
                                    val threshStr = owner.threshold?.let { String.format(Locale.US, "%.2f", it) } ?: "0.55"
                                    "CAM++ · Đã đăng ký (Ngưỡng thực tế: $threshStr)"
                                } else {
                                    "Trạng thái: Chưa đăng ký"
                                },
                                color = if (owner.isEnrolled) JC.Green else JC.TextDim,
                                fontSize = 12.sp
                            )
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextButton(
                                onClick = {
                                    onOpenEnrollmentWizard(owner.id, owner.name)
                                    showEnrollmentDialog = true
                                }
                            ) {
                                Text(if (owner.isEnrolled) "Ghi lại" else "Ghi mẫu", color = JC.Blue, fontSize = 12.sp)
                            }
                            if (owner.isEnrolled) {
                                TextButton(
                                    onClick = {
                                        onDeleteOwnerVoice(owner.id) { res -> ownerStatusMsg = res }
                                    }
                                ) {
                                    Text("Xóa", color = JC.RedDim, fontSize = 12.sp)
                                }
                            }
                        }
                    }
                    RowDivider()
                }

                val enrolledCount = displayOwners.count { it.isEnrolled }
                val canAddMore = enrolledCount < 2
                Spacer(Modifier.height(8.dp))
                PrimaryButton(
                    text = "Thêm Owner (Tối đa 2)",
                    enabled = canAddMore,
                    onClick = {
                        val nextId = if (!displayOwners.any { it.id == 1 && it.isEnrolled }) 1 else 2
                        onOpenEnrollmentWizard(nextId, "Chủ nhân $nextId")
                        showEnrollmentDialog = true
                    }
                )

                ownerStatusMsg?.let {
                    Text(it, color = JC.Amber, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp))
                }
            }
        }
    }

    if (showEnrollmentDialog) {
        VoiceEnrollmentWizardDialog(
            state = wizardState,
            onDismiss = ::closeEnrollmentDialog,
            onMeasureNoise = onMeasureEnrollmentNoise,
            onProceedToSamples = onProceedToEnrollmentSamples,
            onRecordSample = onRecordEnrollmentSample,
            onNextSampleOrCalibrate = onNextEnrollmentSampleOrCalibrate,
            onRunCalibrationTest = onRunEnrollmentCalibrationTest,
            onConfirmSave = {
                onConfirmSaveEnrollment { res ->
                    ownerStatusMsg = res
                }
            }
        )
    }
}

// ---------- Đoạn mới (H6) ----------

@Composable
internal fun NewChatPanel(current: SessionSummary?, messageCount: Int, onNew: () -> Unit) {
    val fmt = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }
    Column(Modifier.fillMaxSize().padding(top = 8.dp)) {
        PanelCard {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 18.dp)) {
                Text("ĐOẠN HIỆN TẠI", color = JC.TextDim, fontFamily = FontFamily.Monospace, fontSize = 10.sp, letterSpacing = 2.sp)
                Text(
                    current?.title ?: "Chưa có tin nhắn",
                    color = JC.TextMain, fontSize = 18.sp, fontWeight = FontWeight.SemiBold,
                    maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 8.dp),
                )
                val start = current?.let { " · bắt đầu " + fmt.format(it.startedAt) }.orEmpty()
                Text("$messageCount tin$start", color = JC.TextDim, fontFamily = FontFamily.Monospace, fontSize = 11.sp, modifier = Modifier.padding(top = 8.dp))
                Text(
                    "Đoạn này sẽ được lưu vào Nhật ký. JARVIS bắt đầu đoạn mới, không nhớ nội dung đoạn cũ (trừ khi bạn mở lại để tiếp tục).",
                    color = JC.IconDim, fontSize = 13.sp, lineHeight = 20.sp, modifier = Modifier.padding(top = 12.dp),
                )
            }
        }
        PrimaryButton(
            "Bắt đầu đoạn mới", onNew,
            Modifier.padding(start = 16.dp, end = 16.dp, top = 18.dp),
            icon = { Icon(Icons.Filled.Add, contentDescription = null, tint = JC.OnBlue) },
        )
    }
}

// ---------- Bàn phím (H5) ----------

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun KeyboardPanel(ui: HomeUiState, actions: HomeActions) {
    var text by rememberSaveable { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        uri?.let { actions.onSelectImage(it) }
    }

    val messages = ui.messages
    val state = ui.state
    val selectedImageUri = ui.selectedImageUri

    val sendEnabled = (text.isNotBlank() || selectedImageUri != null) && state !is JarvisState.Thinking && state !is JarvisState.Speaking
    val send = {
        if (sendEnabled) {
            actions.onSend(text.trim())
            text = ""
        }
    }
    val quickPrompts = remember {
        listOf(
            "Thời tiết hôm nay thế nào?",
            "Đặt báo thức 7h sáng mai",
            "Thêm việc cần làm: Mua sữa",
            "Giá vàng hôm nay",
        )
    }
    Column(Modifier.fillMaxSize().imePadding()) {
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth().padding(horizontal = 16.dp),
            reverseLayout = true,
        ) {
            items(messages.asReversed(), key = { it.id }) { ChatBubbleStatic(it) }
        }
        if (messages.isEmpty()) {
            FlowRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                quickPrompts.forEach { prompt ->
                    SuggestionChip(
                        onClick = {
                            text = prompt
                            runCatching { focus.requestFocus() }
                        },
                        label = {
                            Text(
                                text = prompt,
                                color = JC.BlueLight,
                                fontSize = 13.sp,
                            )
                        },
                        shape = RoundedCornerShape(17.dp),
                        colors = SuggestionChipDefaults.suggestionChipColors(
                            containerColor = JC.Bg,
                        ),
                        border = SuggestionChipDefaults.suggestionChipBorder(
                            enabled = true,
                            borderColor = JC.Line,
                        ),
                    )
                }
            }
        }

        if (selectedImageUri != null) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp)
                    .background(JC.Card, RoundedCornerShape(12.dp))
                    .border(1.dp, JC.CardBorder, RoundedCornerShape(12.dp))
                    .padding(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    Icons.Filled.Image,
                    contentDescription = null,
                    tint = JC.Blue,
                    modifier = Modifier.size(24.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    "Đã chọn 1 hình ảnh",
                    color = JC.TextMain,
                    fontSize = 13.sp,
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = actions::onClearImage, modifier = Modifier.size(24.dp)) {
                    Icon(
                        Icons.Filled.Close,
                        contentDescription = "Xóa ảnh",
                        tint = JC.IconDim
                    )
                }
            }
        }

        RowDivider()
        Row(
            Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(
                onClick = {
                    photoPickerLauncher.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                    )
                },
                modifier = Modifier.size(44.dp)
            ) {
                Icon(
                    Icons.Filled.Image,
                    contentDescription = "Gửi ảnh",
                    tint = if (selectedImageUri != null) JC.Blue else JC.IconDim
                )
            }
            Spacer(Modifier.width(4.dp))
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                placeholder = { Text("Hỏi J.A.R.V.I.S...", color = JC.TextDim) },
                singleLine = true,
                shape = RoundedCornerShape(24.dp),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { send() }),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = JC.Blue, unfocusedBorderColor = JC.Line,
                    focusedTextColor = JC.TextMain, unfocusedTextColor = JC.TextMain, cursorColor = JC.Blue,
                    focusedContainerColor = JC.Bg, unfocusedContainerColor = JC.Bg,
                ),
                modifier = Modifier.weight(1f).focusRequester(focus),
            )
            Spacer(Modifier.size(8.dp))
            val isBusy = state is JarvisState.Thinking || state is JarvisState.Speaking
            val sendBg = when {
                isBusy -> JC.ChipOn
                sendEnabled -> JC.Blue
                else -> JC.ChipOff
            }
            val sendBorder = if (isBusy) JC.BorderOn else if (sendEnabled) JC.Blue else JC.Line
            IconButton(
                enabled = sendEnabled,
                onClick = { send() },
                modifier = Modifier
                    .size(48.dp)
                    .background(sendBg, CircleShape)
                    .border(1.dp, sendBorder, CircleShape),
            ) {
                if (isBusy) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        color = JC.BlueLight,
                        strokeWidth = 2.dp,
                    )
                } else {
                    Icon(
                        Icons.AutoMirrored.Filled.Send,
                        contentDescription = "Gửi",
                        tint = if (sendEnabled) JC.OnBlue else JC.Off,
                    )
                }
            }
        }
    }
}
