package com.jarvis.mobile.ui.home

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.jarvis.mobile.BuildConfig
import com.jarvis.mobile.domain.model.WakeSettings
import kotlin.math.roundToInt

/**
 * Nhánh năng lượng đối xứng 2 sợi bezier cong nhẹ từ nút vệ tinh xuống 2 biên thẻ HUD
 * — đồng bộ 100% chất đường mạch gợn của LogPanel.
 */
@Composable
internal fun HudSplitCircuit(
    height: Dp,
    active: Boolean,
    grow: Float,
    timeSec: Float,
    spreadFraction: Float = 0.28f,
    seed: Float = 0.7f,
) {
    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(height),
    ) {
        val cx = size.width / 2f
        val endOffset = size.width * spreadFraction
        val h = size.height

        listOf(-1f to seed, 1f to seed + 2.3f).forEach { (dir, s) ->
            val endX = cx + dir * endOffset
            val path = Path().apply {
                moveTo(cx, 0f)
                cubicTo(
                    cx, h * 0.45f,
                    endX, h * 0.45f,
                    endX, h,
                )
            }
            drawWobbleCircuitPath(
                path = path,
                isActive = active,
                timeSec = timeSec,
                alpha = if (active) 1f else 0.7f,
                seed = s,
                particleDensity = 18,
                grow = grow,
            )
        }
    }
}

/**
 * Nhịp nở tuần tự giống hệt LogPanel:
 * đợi nút vệ tinh đáp (isDocked) -> sợi 1 mọc 0..1 -> card 1 nở 0..1 -> sợi 2 mọc 0..1 -> card 2 nở 0..1.
 */
internal class HudSequenceState(
    val stem1: Float,
    val card1: Float,
    val stem2: Float,
    val card2: Float,
)

@Composable
internal fun rememberHudSequence(isDocked: Boolean): HudSequenceState {
    val s1 = remember { Animatable(0f) }
    val c1 = remember { Animatable(0f) }
    val s2 = remember { Animatable(0f) }
    val c2 = remember { Animatable(0f) }

    LaunchedEffect(isDocked) {
        if (isDocked) {
            if (s1.value < 1f) s1.animateTo(1f, tween(240, easing = LinearEasing))
            if (c1.value < 1f) c1.animateTo(1f, tween(170))
            if (s2.value < 1f) s2.animateTo(1f, tween(200, easing = LinearEasing))
            if (c2.value < 1f) c2.animateTo(1f, tween(170))
        } else {
            c2.snapTo(0f)
            s2.snapTo(0f)
            c1.snapTo(0f)
            s1.snapTo(0f)
        }
    }
    return HudSequenceState(s1.value, c1.value, s2.value, c2.value)
}

@Composable
internal fun rememberWobbleTime(label: String): Float {
    val transition = rememberInfiniteTransition(label = label)
    val timeSec by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1000f,
        animationSpec = infiniteRepeatable(tween(1_000_000, easing = LinearEasing)),
        label = "${label}_t",
    )
    return timeSec
}

@Composable
internal fun hudSwitchColors() = SwitchDefaults.colors(
    checkedThumbColor = JC.Blue,
    checkedTrackColor = JC.ChipOn,
    checkedBorderColor = JC.Blue,
    uncheckedThumbColor = JC.Off,
    uncheckedTrackColor = JC.ChipOff,
    uncheckedBorderColor = JC.Line,
)

// ---------- ON STREAM / Wake word (H3 — đồng bộ chặt chẽ LogPanel) ----------

@Composable
internal fun WakePanel(
    s: WakeSettings,
    onChange: (WakeSettings) -> Unit,
    isDocked: Boolean = true,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val haptic = LocalHapticFeedback.current
    val timeSec = rememberWobbleTime("wakeCircuit")
    val seq = rememberHudSequence(isDocked)

    var permissions by remember { mutableStateOf(PermissionStatusHelper.readAll(context)) }
    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                permissions = PermissionStatusHelper.readAll(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val missingCount = permissions.count { !it.granted }
    var advExpanded by rememberSaveable { mutableStateOf(false) }

    val cardBorder by animateColorAsState(
        targetValue = if (s.enabled) JC.Blue.copy(alpha = 0.72f) else JC.Line.copy(alpha = 0.55f),
        animationSpec = tween(220),
        label = "wakeCardBorder",
    )
    val liveDotColor by animateColorAsState(
        targetValue = if (s.enabled) JC.Blue else JC.Off,
        animationSpec = tween(220),
        label = "wakeDot",
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 14.dp)
            .padding(bottom = 32.dp),
    ) {
        HudSplitCircuit(
            height = 42.dp,
            active = s.enabled,
            grow = seq.stem1,
            timeSec = timeSec,
            spreadFraction = 0.26f,
            seed = 0.7f,
        )

        // Master ON STREAM Card (ẩn hoàn toàn khi seq.card1 == 0f, nở mượt giống LogPanel)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .graphicsLayer {
                    alpha = seq.card1
                    val sc = 0.90f + 0.10f * seq.card1
                    scaleX = sc
                    scaleY = sc
                }
                .clip(RoundedCornerShape(12.dp))
                .background(if (s.enabled) JC.ChipOn.copy(alpha = 0.65f) else JC.Card)
                .border(if (s.enabled) 1.2.dp else 1.dp, cardBorder, RoundedCornerShape(12.dp))
                .padding(horizontal = 14.dp, vertical = 11.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(5.dp).background(liveDotColor, CircleShape))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = if (s.enabled) "ON STREAM · ACTIVE" else "ON STREAM · PAUSED",
                            color = if (s.enabled) JC.BlueLight else JC.TextDim,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.sp,
                            letterSpacing = 1.6.sp,
                        )
                    }
                    Spacer(Modifier.height(3.dp))
                    Text(
                        text = if (s.enabled) "Đang nghe \"Jarvis\"" else "Đã tạm dừng Wake word",
                        color = JC.TextMain,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                    )
                }
                Switch(
                    checked = s.enabled,
                    onCheckedChange = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onChange(s.copy(enabled = it))
                    },
                    colors = hudSwitchColors(),
                )
            }

            if (missingCount > 0) {
                Spacer(Modifier.height(9.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(JC.Amber.copy(alpha = 0.10f))
                        .border(1.dp, JC.Amber.copy(alpha = 0.40f), RoundedCornerShape(8.dp))
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "⚠ THIẾU $missingCount QUYỀN CHẠY NỀN",
                        color = JC.Amber,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 9.5.sp,
                        letterSpacing = 0.8.sp,
                    )
                    Text(
                        text = "LOG › RIÊNG TƯ",
                        color = JC.BlueLight,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 9.5.sp,
                        letterSpacing = 0.6.sp,
                    )
                }
            }
        }

        HudSplitCircuit(
            height = 24.dp,
            active = s.enabled,
            grow = seq.stem2,
            timeSec = timeSec,
            spreadFraction = 0.30f,
            seed = 3.4f,
        )

        // Core Listening Controls + Collapsible Sensitivity
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .graphicsLayer {
                    alpha = seq.card2
                    val sc = 0.92f + 0.08f * seq.card2
                    scaleX = sc
                    scaleY = sc
                },
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(JC.Card)
                    .border(1.dp, JC.Line.copy(alpha = 0.55f), RoundedCornerShape(12.dp)),
            ) {
                SwitchRow(
                    "Chạy nền",
                    "Nghe cả khi ở app khác hoặc tắt màn hình",
                    s.background || s.alwaysOnBackground,
                ) {
                    onChange(s.copy(background = it, alwaysOnBackground = it))
                }
                RowDivider()
                SwitchRow(
                    "Xác minh danh tính (Giọng / Khuôn mặt)",
                    "Mở quét mặt nếu giọng chưa khớp",
                    s.ownerOnly,
                ) {
                    onChange(s.copy(ownerOnly = it))
                }
                RowDivider()
                SwitchRow(
                    "Nút tai nghe Bluetooth",
                    null,
                    s.headsetButton,
                ) {
                    onChange(s.copy(headsetButton = it))
                }
                if (BuildConfig.ENABLE_LIVE_MODE) {
                    RowDivider()
                    SwitchRow(
                        "Chế độ Live Mode",
                        "Đàm thoại trực tiếp thời gian thực",
                        s.liveMode,
                    ) {
                        onChange(s.copy(liveMode = it))
                    }
                }
            }

            val sensPct = (s.sensitivity * 100).roundToInt()
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(JC.Card)
                    .border(1.dp, if (advExpanded) JC.Blue.copy(alpha = 0.55f) else JC.Line.copy(alpha = 0.45f), RoundedCornerShape(12.dp)),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            advExpanded = !advExpanded
                        }
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "NÂNG CAO · ĐỘ NHẠY",
                        color = JC.TextDim,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp,
                        letterSpacing = 1.4.sp,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = "$sensPct%",
                        color = JC.BlueLight,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp,
                    )
                    Spacer(Modifier.width(4.dp))
                    Icon(
                        imageVector = if (advExpanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                        contentDescription = if (advExpanded) "Thu gọn" else "Mở rộng",
                        tint = JC.IconDim,
                        modifier = Modifier.size(17.dp),
                    )
                }
                AnimatedVisibility(
                    visible = advExpanded,
                    enter = fadeIn() + expandVertically(),
                    exit = fadeOut() + shrinkVertically(),
                ) {
                    Column(Modifier.padding(bottom = 10.dp)) {
                        RowDivider()
                        Spacer(Modifier.height(4.dp))
                        JarvisSlider(s.sensitivity, { onChange(s.copy(sensitivity = it)) })
                        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                            Text("Ít nhầm", color = JC.TextDim, fontSize = 11.sp, modifier = Modifier.weight(1f))
                            Text("Dễ gọi", color = JC.TextDim, fontSize = 11.sp)
                        }
                    }
                }
            }
        }
    }
}
