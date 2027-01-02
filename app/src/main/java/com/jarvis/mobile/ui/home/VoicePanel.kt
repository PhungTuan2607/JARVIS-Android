package com.jarvis.mobile.ui.home

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jarvis.mobile.domain.model.SttEngineType
import com.jarvis.mobile.domain.model.VoiceSettings
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

// ---------- Giọng JARVIS (H4 — đồng bộ chặt chẽ LogPanel) ----------

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun VoicePanel(
    s: VoiceSettings,
    sttEngine: SttEngineType = SttEngineType.AUTO,
    onChange: (VoiceSettings) -> Unit,
    onSttEngineChange: (SttEngineType) -> Unit = {},
    onVoiceProfileSelected: (String) -> Unit = {},
    onAddVocabulary: (term: String, spokenForms: String, onResult: (String) -> Unit) -> Unit = { _, _, _ -> },
    onTestVoice: (() -> Unit)? = null,
    isDocked: Boolean = true,
) {
    val haptic = LocalHapticFeedback.current
    val timeSec = rememberWobbleTime("voiceCircuit")
    val seq = rememberHudSequence(isDocked)

    var advExpanded by rememberSaveable { mutableStateOf(false) }
    var isTesting by remember { mutableStateOf(false) }
    var vocabTerm by remember { mutableStateOf("") }
    var vocabForms by remember { mutableStateOf("") }
    var vocabMsg by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(isTesting) {
        if (isTesting) {
            delay(2200)
            isTesting = false
        }
    }

    val accentColor by animateColorAsState(
        targetValue = when {
            !s.speak -> JC.Line.copy(alpha = 0.55f)
            isTesting -> JC.Teal
            else -> JC.Blue.copy(alpha = 0.72f)
        },
        animationSpec = tween(220),
        label = "voiceCardBorder",
    )
    val dotColor by animateColorAsState(
        targetValue = when {
            !s.speak -> JC.Off
            isTesting -> JC.Teal
            else -> JC.Blue
        },
        animationSpec = tween(220),
        label = "voiceDot",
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
            active = s.speak,
            grow = seq.stem1,
            timeSec = timeSec,
            spreadFraction = 0.26f,
            seed = 1.2f,
        )

        // Master VOICE OUTPUT Card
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
                .background(if (s.speak) JC.ChipOn.copy(alpha = 0.65f) else JC.Card)
                .border(if (s.speak) 1.2.dp else 1.dp, accentColor, RoundedCornerShape(12.dp))
                .padding(horizontal = 14.dp, vertical = 12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(5.dp).background(dotColor, CircleShape))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = when {
                                !s.speak -> "VOICE OUTPUT · MUTED"
                                isTesting -> "VOICE OUTPUT · SPEAKING"
                                else -> "VOICE OUTPUT · ON"
                            },
                            color = when {
                                !s.speak -> JC.TextDim
                                isTesting -> JC.Teal
                                else -> JC.BlueLight
                            },
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.sp,
                            letterSpacing = 1.6.sp,
                        )
                    }
                    Spacer(Modifier.height(3.dp))
                    Text(
                        text = if (s.speak) "Đọc câu trả lời" else "Đã tắt giọng đọc",
                        color = JC.TextMain,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                    )
                    Text(
                        text = if (s.speak) "JARVIS phản hồi bằng giọng nói" else "Chỉ trả lời bằng chữ",
                        color = JC.TextDim,
                        fontSize = 11.5.sp,
                        modifier = Modifier.padding(top = 1.dp),
                    )
                }
                Switch(
                    checked = s.speak,
                    onCheckedChange = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        if (!it) isTesting = false
                        onChange(s.copy(speak = it))
                    },
                    colors = hudSwitchColors(),
                )
            }

            if (onTestVoice != null) {
                Spacer(Modifier.height(11.dp))
                RowDivider()
                Spacer(Modifier.height(11.dp))

                val waveTransition = rememberInfiniteTransition(label = "voiceTestWave")
                val wavePhase by waveTransition.animateFloat(
                    initialValue = 0f,
                    targetValue = 5f,
                    animationSpec = infiniteRepeatable(tween(850, easing = LinearEasing), RepeatMode.Restart),
                    label = "wavePhase",
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(38.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (s.speak) JC.Card else JC.ChipOff)
                        .border(
                            1.dp,
                            when {
                                !s.speak -> JC.Line.copy(alpha = 0.45f)
                                isTesting -> JC.Teal
                                else -> JC.BorderOn
                            },
                            RoundedCornerShape(10.dp),
                        )
                        .clickable(enabled = s.speak) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            isTesting = true
                            onTestVoice()
                        },
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.height(14.dp),
                    ) {
                        val idle = listOf(0.45f, 0.75f, 1f, 0.6f, 0.4f)
                        repeat(5) { i ->
                            val frac = if (isTesting) {
                                val dist = abs(wavePhase - i).coerceAtMost(1.2f)
                                0.35f + 0.65f * (1f - dist / 1.2f)
                            } else {
                                idle[i]
                            }
                            Box(
                                modifier = Modifier
                                    .width(2.dp)
                                    .height((13f * frac).dp)
                                    .clip(RoundedCornerShape(1.dp))
                                    .background(
                                        when {
                                            !s.speak -> JC.Off
                                            isTesting -> JC.Teal
                                            else -> JC.BlueLight
                                        }
                                    )
                            )
                        }
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = if (isTesting) "ĐANG PHÁT THỬ..." else "NGHE THỬ GIỌNG",
                        color = when {
                            !s.speak -> JC.Off
                            isTesting -> JC.Teal
                            else -> JC.BlueLight
                        },
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp,
                        letterSpacing = 1.4.sp,
                    )
                }
            }
        }

        HudSplitCircuit(
            height = 24.dp,
            active = s.speak,
            grow = seq.stem2,
            timeSec = timeSec,
            spreadFraction = 0.28f,
            seed = 4.1f,
        )

        // Collapsible Advanced Section + footer note
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .graphicsLayer {
                    alpha = seq.card2
                    val sc = 0.92f + 0.08f * seq.card2
                    scaleX = sc
                    scaleY = sc
                },
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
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
                        text = "NÂNG CAO · ÂM LƯỢNG / GIỌNG / STT",
                        color = JC.TextDim,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp,
                        letterSpacing = 1.3.sp,
                        modifier = Modifier.weight(1f),
                    )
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
                    Column(Modifier.padding(bottom = 14.dp)) {
                        RowDivider()

                        Row(
                            Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("ÂM LƯỢNG", color = JC.TextDim, fontFamily = FontFamily.Monospace, fontSize = 10.sp, letterSpacing = 1.4.sp, modifier = Modifier.weight(1f))
                            Text("${(s.volume * 100).roundToInt()}%", color = JC.BlueLight, fontFamily = FontFamily.Monospace, fontSize = 10.sp)
                        }
                        JarvisSlider(s.volume, { onChange(s.copy(volume = it)) })

                        Row(
                            Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("TỐC ĐỘ ĐỌC", color = JC.TextDim, fontFamily = FontFamily.Monospace, fontSize = 10.sp, letterSpacing = 1.4.sp, modifier = Modifier.weight(1f))
                            Text(String.format(Locale.US, "%.1f×", s.rate), color = JC.BlueLight, fontFamily = FontFamily.Monospace, fontSize = 10.sp)
                        }
                        JarvisSlider(s.rate, { onChange(s.copy(rate = (it * 10).roundToInt() / 10f)) }, 0.5f..2f)

                        Row(
                            Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("CAO ĐỘ (PITCH)", color = JC.TextDim, fontFamily = FontFamily.Monospace, fontSize = 10.sp, letterSpacing = 1.4.sp, modifier = Modifier.weight(1f))
                            Text(String.format(Locale.US, "%.1f×", s.pitch), color = JC.BlueLight, fontFamily = FontFamily.Monospace, fontSize = 10.sp)
                        }
                        JarvisSlider(s.pitch, { onChange(s.copy(pitch = (it * 10).roundToInt() / 10f)) }, 0.5f..2f)

                        Spacer(Modifier.height(6.dp))
                        RowDivider()
                        Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                            Text("BỘ NHẬN DẠNG (STT)", color = JC.TextDim, fontFamily = FontFamily.Monospace, fontSize = 10.sp, letterSpacing = 1.4.sp, modifier = Modifier.padding(bottom = 6.dp))
                            SttEngineType.entries.forEachIndexed { index, engine ->
                                val isSelected = sttEngine == engine
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { onSttEngineChange(engine) }
                                        .padding(vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = engine.label,
                                            color = if (isSelected) JC.TextMain else JC.BlueLight,
                                            fontSize = 13.sp,
                                            fontWeight = if (isSelected) FontWeight.Medium else FontWeight.Normal,
                                        )
                                        Text(text = engine.description, color = JC.TextDim, fontSize = 11.sp)
                                    }
                                    if (isSelected) {
                                        Box(Modifier.size(6.dp).background(JC.Blue, CircleShape))
                                    }
                                }
                                if (index < SttEngineType.entries.lastIndex) RowDivider()
                            }
                        }

                        if (s.voices.isNotEmpty()) {
                            RowDivider()
                            Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                                Text("VOICE PROFILE", color = JC.TextDim, fontFamily = FontFamily.Monospace, fontSize = 10.sp, letterSpacing = 1.4.sp, modifier = Modifier.padding(bottom = 8.dp))
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    s.voices.forEach { v ->
                                        val on = v.id == s.voiceId
                                        Box(
                                            Modifier
                                                .clip(RoundedCornerShape(10.dp))
                                                .background(if (on) JC.ChipOn else Color.Transparent)
                                                .border(1.dp, if (on) JC.Blue else JC.Line, RoundedCornerShape(10.dp))
                                                .clickable { onVoiceProfileSelected(v.id) }
                                                .padding(vertical = 6.dp, horizontal = 11.dp),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Text(
                                                v.label,
                                                color = if (on) JC.TextMain else JC.BlueLight,
                                                fontSize = 12.sp,
                                                textAlign = TextAlign.Center,
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        RowDivider()
                        Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                            Text("TỪ VỰNG RIÊNG", color = JC.TextDim, fontFamily = FontFamily.Monospace, fontSize = 10.sp, letterSpacing = 1.4.sp, modifier = Modifier.padding(bottom = 8.dp))
                            OutlinedTextField(
                                value = vocabTerm,
                                onValueChange = { vocabTerm = it },
                                placeholder = { Text("Từ chuẩn (VD: Laravel, VS Code)", color = JC.TextDim, fontSize = 12.sp) },
                                singleLine = true,
                                shape = RoundedCornerShape(10.dp),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = JC.Blue,
                                    unfocusedBorderColor = JC.Line,
                                    focusedTextColor = JC.TextMain,
                                    unfocusedTextColor = JC.TextMain,
                                ),
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Spacer(Modifier.height(8.dp))
                            OutlinedTextField(
                                value = vocabForms,
                                onValueChange = { vocabForms = it },
                                placeholder = { Text("Phát âm sai (VD: la ra ven)", color = JC.TextDim, fontSize = 12.sp) },
                                singleLine = true,
                                shape = RoundedCornerShape(10.dp),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = JC.Blue,
                                    unfocusedBorderColor = JC.Line,
                                    focusedTextColor = JC.TextMain,
                                    unfocusedTextColor = JC.TextMain,
                                ),
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Spacer(Modifier.height(10.dp))
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(40.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(JC.ChipOn)
                                    .border(1.dp, JC.Blue, RoundedCornerShape(10.dp))
                                    .clickable {
                                        if (vocabTerm.isNotBlank()) {
                                            onAddVocabulary(vocabTerm.trim(), vocabForms.trim()) { res ->
                                                vocabMsg = res
                                                vocabTerm = ""
                                                vocabForms = ""
                                            }
                                        }
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    "LƯU TỪ VỰNG",
                                    color = JC.BlueLight,
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 10.5.sp,
                                    letterSpacing = 1.4.sp,
                                )
                            }
                            vocabMsg?.let {
                                Text(it, color = JC.Amber, fontSize = 11.sp, modifier = Modifier.padding(top = 6.dp))
                            }
                        }
                    }
                }
            }

            Text(
                text = "FACE ID · CAM++ · BLUETOOTH → LOG › RIÊNG TƯ",
                color = JC.TextDim,
                fontFamily = FontFamily.Monospace,
                fontSize = 9.sp,
                letterSpacing = 1.1.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}
