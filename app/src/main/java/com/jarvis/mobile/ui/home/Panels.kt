package com.jarvis.mobile.ui.home

import android.annotation.SuppressLint
import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Stop
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.runtime.DisposableEffect
import android.widget.Toast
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
internal fun ChatBubbleStatic(
    m: ChatMessage,
    onSpeak: ((String) -> Unit)? = null,
) {
    val shape = if (m.fromUser) RoundedCornerShape(12.dp, 12.dp, 4.dp, 12.dp) else RoundedCornerShape(12.dp, 12.dp, 12.dp, 4.dp)
    val timeSuffix = if (m.time > 0L) " · ${shortTime(m.time)}" else ""
    var showFullDialog by remember { mutableStateOf(false) }
    val clipboard = LocalClipboardManager.current
    val context = androidx.compose.ui.platform.LocalContext.current

    if (showFullDialog) {
        FullReportDialog(markdownText = m.text, onDismiss = { showFullDialog = false })
    }

    val isLongAssistantMessage = !m.fromUser && (m.text.length > 400 || m.text.contains("#"))
    val previewText = if (!m.fromUser && m.text.length > 400) {
        m.text.take(400).trimEnd() + "…"
    } else {
        m.text
    }

    Box(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        Box(
            Modifier
                .align(if (m.fromUser) Alignment.CenterEnd else Alignment.CenterStart)
                .widthIn(max = 320.dp)
                .then(
                    if (m.fromUser) Modifier.background(JC.ChipOn, shape).border(1.dp, JC.BorderOn, shape)
                    else Modifier.background(JC.Card.copy(alpha = 0.90f), shape).border(1.dp, JC.Line, shape)
                )
                .padding(horizontal = 12.dp, vertical = 8.dp),
        ) {
            Column {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    modifier = Modifier.padding(bottom = 3.dp),
                ) {
                    if (!m.fromUser) {
                        Box(Modifier.size(5.dp).background(JC.Blue, CircleShape))
                    }
                    Text(
                        text = (if (m.fromUser) "BẠN" else "JARVIS") + timeSuffix,
                        color = if (m.fromUser) JC.TextDim else JC.BlueLight,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 9.5.sp,
                        letterSpacing = 1.4.sp,
                    )
                }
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
                if (!m.fromUser) {
                    Spacer(Modifier.height(6.dp))
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.End),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(
                            onClick = {
                                clipboard.setText(AnnotatedString(m.text))
                                Toast.makeText(context, "Đã sao chép", Toast.LENGTH_SHORT).show()
                            },
                            modifier = Modifier.size(36.dp),
                        ) {
                            Icon(
                                Icons.Filled.ContentCopy,
                                contentDescription = "Sao chép",
                                tint = JC.IconDim,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                        if (onSpeak != null) {
                            IconButton(
                                onClick = { onSpeak(m.text) },
                                modifier = Modifier.size(36.dp),
                            ) {
                                Icon(
                                    Icons.AutoMirrored.Filled.VolumeUp,
                                    contentDescription = "Đọc lại",
                                    tint = JC.IconDim,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }
                        if (isLongAssistantMessage) {
                            Text(
                                "Xem toàn màn hình ↗",
                                color = JC.Blue,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier
                                    .clickable { showFullDialog = true }
                                    .padding(horizontal = 6.dp, vertical = 6.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

