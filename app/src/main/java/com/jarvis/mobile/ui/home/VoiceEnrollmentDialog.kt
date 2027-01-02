package com.jarvis.mobile.ui.home

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.jarvis.mobile.voice.verifier.EnrollmentQualityEvaluator
import java.util.Locale

// Canonical VoiceOrbPreview.kt colors
private val OrbBlue = Color(0xFF3FA9FF)
private val OrbPurple = Color(0xFF9B5AFF)
private val OrbTeal = Color(0xFF00E0B0)
private val OrbOrange = Color(0xFFFF8A3D)
private val OrbRed = Color(0xFFFF5A5F)
private val SurfaceDark = Color(0xFF081423)
private val CardDark = Color(0xFF0E1E32)

data class EnrollmentPhrasePrompt(
    val index: Int,
    val title: String,
    val promptText: String,
    val hint: String,
    val isWakePhrase: Boolean
)

val DEFAULT_ENROLLMENT_PROMPTS = listOf(
    EnrollmentPhrasePrompt(0, "MẪU 1 · WAKE WORD", "Hey Jarvis", "Nói rõ cụm từ tiếng Anh như lúc gọi bình thường", true),
    EnrollmentPhrasePrompt(1, "MẪU 2 · TIẾNG VIỆT", "Jarvis ơi", "Gọi tự nhiên với ngữ điệu tiếng Việt của bạn", true),
    EnrollmentPhrasePrompt(2, "MẪU 3 · LỆNH NGẮN", "Hey Jarvis, mấy giờ rồi?", "Kết hợp từ khóa và câu hỏi ngắn", true),
    EnrollmentPhrasePrompt(3, "MẪU 4 · TỰ NHIÊN", "Hôm nay trời đẹp, tôi đang thiết lập giọng nói", "Giọng nói chuyện bình thường để tăng độ ổn định", false),
    EnrollmentPhrasePrompt(4, "MẪU 5 · TỰ NHIÊN", "Hôm nay thời tiết thế nào nhỉ?", "Đọc chậm rãi, cách mic 20–30 cm", false)
)

enum class EnrollmentWizardStep {
    NOISE_CHECK,
    RECORDING_SAMPLES,
    CALIBRATION_TEST,
    COMPLETED
}

data class EnrollmentSampleResult(
    val index: Int,
    val accepted: Boolean,
    val avgDbfs: Double,
    val peakDbfs: Double,
    val snrDb: Double,
    val durationMs: Long,
    val isClipping: Boolean,
    val issue: String?,
    val recognizedText: String = "",
    val matchStatus: EnrollmentQualityEvaluator.MatchStatus? = null,
    val matchedAlias: String? = null
)

data class EnrollmentWizardUiState(
    val step: EnrollmentWizardStep = EnrollmentWizardStep.NOISE_CHECK,
    val ownerId: Int = 1,
    val ownerName: String = "Hồ sơ 1",
    val isBusy: Boolean = false,
    val liveDbfs: Double = -96.0,
    val noiseFloorRms: Double = 50.0,
    val noiseFloorDbfs: Double = -56.0,
    val noiseEnv: EnrollmentQualityEvaluator.NoiseEnvironment = EnrollmentQualityEvaluator.NoiseEnvironment.QUIET,
    val hasCheckedNoise: Boolean = false,
    val currentSampleIndex: Int = 0,
    val sampleResults: Map<Int, EnrollmentSampleResult> = emptyMap(),
    val calibrationScore: Float? = null,
    val recommendedThreshold: Float? = null,
    val calibrationRecognizedText: String = "",
    val calibrationAliasUsed: String? = null,
    val errorMessage: String? = null,
    val successMessage: String? = null
)

@Composable
fun VoiceEnrollmentWizardDialog(
    state: EnrollmentWizardUiState,
    onDismiss: () -> Unit,
    onMeasureNoise: () -> Unit,
    onProceedToSamples: () -> Unit,
    onRecordSample: (Int) -> Unit,
    onNextSampleOrCalibrate: () -> Unit,
    onRunCalibrationTest: () -> Unit,
    onConfirmSave: () -> Unit
) {
    val accent by animateColorAsState(
        targetValue = when {
            state.errorMessage != null -> OrbRed
            state.step == EnrollmentWizardStep.COMPLETED -> OrbTeal
            state.isBusy && state.step == EnrollmentWizardStep.RECORDING_SAMPLES -> OrbPurple
            state.isBusy && state.step == EnrollmentWizardStep.CALIBRATION_TEST -> OrbOrange
            state.step == EnrollmentWizardStep.CALIBRATION_TEST -> OrbOrange
            else -> OrbBlue
        },
        label = "wizard_accent"
    )

    Dialog(
        onDismissRequest = { if (!state.isBusy) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .heightIn(max = 640.dp)
                .clip(RoundedCornerShape(24.dp))
                .background(SurfaceDark)
                .border(1.2.dp, accent.copy(alpha = 0.7f), RoundedCornerShape(24.dp))
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .clip(CircleShape)
                            .background(accent)
                    )
                    Text(
                        text = "ĐĂNG KÝ GIỌNG · ${state.ownerName.uppercase(Locale.getDefault())}",
                        color = accent,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.sp
                    )
                }
                TextButton(
                    onClick = onDismiss,
                    enabled = !state.isBusy,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                ) {
                    Text("Đóng", color = JC.TextDim, fontSize = 12.sp)
                }
            }

            when (state.step) {
                EnrollmentWizardStep.NOISE_CHECK -> NoiseCheckStep(
                    state = state,
                    accent = accent,
                    onMeasureNoise = onMeasureNoise,
                    onProceed = onProceedToSamples
                )
                EnrollmentWizardStep.RECORDING_SAMPLES -> RecordingSamplesStep(
                    state = state,
                    accent = accent,
                    onRecordSample = onRecordSample,
                    onNext = onNextSampleOrCalibrate
                )
                EnrollmentWizardStep.CALIBRATION_TEST -> CalibrationTestStep(
                    state = state,
                    accent = accent,
                    onRunTest = onRunCalibrationTest,
                    onConfirmSave = onConfirmSave
                )
                EnrollmentWizardStep.COMPLETED -> CompletedStep(
                    message = state.successMessage ?: "Đã lưu mẫu giọng thành công.",
                    threshold = state.recommendedThreshold,
                    onClose = onDismiss
                )
            }

            state.errorMessage?.let { err ->
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(OrbRed.copy(alpha = 0.14f))
                        .border(1.dp, OrbRed.copy(alpha = 0.4f), RoundedCornerShape(12.dp))
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    Text(err, color = OrbRed, fontSize = 12.sp)
                }
            }
        }
    }
}

@Composable
private fun NoiseCheckStep(
    state: EnrollmentWizardUiState,
    accent: Color,
    onMeasureNoise: () -> Unit,
    onProceed: () -> Unit
) {
    val (envLabel, envColor) = when (state.noiseEnv) {
        EnrollmentQualityEvaluator.NoiseEnvironment.QUIET -> "Yên tĩnh · Rất tốt" to OrbTeal
        EnrollmentQualityEvaluator.NoiseEnvironment.MODERATE -> "Trung bình · Dùng được" to OrbOrange
        EnrollmentQualityEvaluator.NoiseEnvironment.NOISY -> "Khá ồn · Nên tìm chỗ yên tĩnh hơn" to OrbRed
    }

    Text(
        "Bước 1/3 · Kiểm tra môi trường",
        color = JC.TextMain,
        fontSize = 17.sp,
        fontWeight = FontWeight.SemiBold
    )
    Text(
        "Giữ điện thoại cách miệng 20–30 cm và nói tự nhiên như lúc gọi thường ngày.",
        color = JC.TextDim,
        fontSize = 12.sp
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(CardDark)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text("Độ ồn nền", color = JC.TextDim, fontSize = 12.sp)
            Text(
                if (state.hasCheckedNoise) {
                    "${String.format(Locale.US, "%.1f", state.noiseFloorDbfs)} dBFS · $envLabel"
                } else {
                    "Chưa đo"
                },
                color = if (state.hasCheckedNoise) envColor else JC.TextDim,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium
            )
        }
        DbfsMeterBar(dbfs = if (state.isBusy) state.liveDbfs else state.noiseFloorDbfs)
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        OutlinedButton(
            onClick = onMeasureNoise,
            enabled = !state.isBusy,
            modifier = Modifier.weight(1f)
        ) {
            Text(if (state.isBusy) "Đang đo..." else "Đo lại độ ồn", color = accent, fontSize = 12.sp)
        }
        Button(
            onClick = onProceed,
            enabled = !state.isBusy,
            colors = ButtonDefaults.buttonColors(containerColor = OrbBlue),
            modifier = Modifier.weight(1f)
        ) {
            Text("Bắt đầu ghi 5 mẫu", color = Color(0xFF04101B), fontSize = 12.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun RecordingSamplesStep(
    state: EnrollmentWizardUiState,
    accent: Color,
    onRecordSample: (Int) -> Unit,
    onNext: () -> Unit
) {
    val prompt = DEFAULT_ENROLLMENT_PROMPTS[state.currentSampleIndex.coerceIn(0, DEFAULT_ENROLLMENT_PROMPTS.lastIndex)]
    val result = state.sampleResults[prompt.index]

    Text(
        "Bước 2/3 · Thu 5 mẫu giọng (${state.currentSampleIndex + 1}/5)",
        color = JC.TextMain,
        fontSize = 16.sp,
        fontWeight = FontWeight.SemiBold
    )

    // 5-dot stepper
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        DEFAULT_ENROLLMENT_PROMPTS.forEach { p ->
            val r = state.sampleResults[p.index]
            val dotColor = when {
                p.index == state.currentSampleIndex && state.isBusy -> OrbPurple
                r?.accepted == true -> OrbTeal
                r != null && !r.accepted -> OrbRed
                p.index == state.currentSampleIndex -> OrbBlue
                else -> Color(0xFF233850)
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(6.dp)
                    .clip(RoundedCornerShape(99.dp))
                    .background(dotColor)
            )
        }
    }

    // Prompt card
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(CardDark)
            .border(1.dp, accent.copy(alpha = 0.35f), RoundedCornerShape(16.dp))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            prompt.title,
            color = accent,
            fontFamily = FontFamily.Monospace,
            fontSize = 10.sp,
            letterSpacing = 1.sp
        )
        Text(
            "\"${prompt.promptText}\"",
            color = JC.TextMain,
            fontSize = 18.sp,
            fontWeight = FontWeight.SemiBold
        )
        Text(prompt.hint, color = JC.TextDim, fontSize = 12.sp)

        Spacer(Modifier.height(4.dp))
        DbfsMeterBar(dbfs = if (state.isBusy) state.liveDbfs else (result?.peakDbfs ?: -96.0))
        Text(
            text = if (state.isBusy) {
                "Đang thu âm... ${String.format(Locale.US, "%.0f", state.liveDbfs)} dBFS"
            } else {
                "Mục tiêu âm lượng: -25 đến -6 dBFS (không vỡ tiếng)"
            },
            color = if (state.isBusy) OrbPurple else JC.TextDim,
            fontSize = 11.sp
        )
    }

    // Quality feedback chips after recording
    if (result != null && !state.isBusy) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            QualityChip("SNR +${String.format(Locale.US, "%.0f", result.snrDb)} dB", if (result.snrDb >= 8.0) OrbTeal else OrbRed)
            QualityChip("${String.format(Locale.US, "%.1f", result.durationMs / 1000.0)}s", OrbBlue)
            QualityChip(
                if (result.isClipping) "Vỡ tiếng" else "Âm sạch",
                if (result.isClipping) OrbRed else OrbTeal
            )
        }

        if (!result.accepted) {
            val issueMsg = when (result.issue) {
                "too_short" -> "Mẫu quá ngắn. Vui lòng đọc trọn câu rồi ghi lại."
                "too_quiet" -> "Âm lượng hơi nhỏ. Nói to và gần mic hơn chút."
                "low_snr" -> "Ồn nền cao so với giọng nói. Vui lòng ghi lại."
                "clipping" -> "Âm bị vỡ (quá sát mic). Đưa máy ra xa 20–30 cm."
                else -> "Chất lượng chưa đạt. Vui lòng ghi lại mẫu này."
            }
            Text(issueMsg, color = OrbOrange, fontSize = 12.sp)
        } else if (result.matchStatus == EnrollmentQualityEvaluator.MatchStatus.ALIAS_CONFIRMED && result.matchedAlias != null) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(OrbOrange.copy(alpha = 0.14f))
                    .padding(horizontal = 10.dp, vertical = 6.dp)
            ) {
                Text(
                    "STT nghe thành \"${result.matchedAlias}\" — đã khớp gần đúng từ khóa Jarvis.",
                    color = OrbOrange,
                    fontSize = 11.sp
                )
            }
        }
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        OutlinedButton(
            onClick = { onRecordSample(prompt.index) },
            enabled = !state.isBusy,
            modifier = Modifier.weight(1f)
        ) {
            Text(
                when {
                    state.isBusy -> "Đang thu..."
                    result != null -> "Ghi lại mẫu này"
                    else -> "Bắt đầu thu"
                },
                color = if (state.isBusy) JC.TextDim else accent,
                fontSize = 12.sp
            )
        }
        Button(
            onClick = onNext,
            enabled = !state.isBusy && result?.accepted == true,
            colors = ButtonDefaults.buttonColors(containerColor = OrbTeal),
            modifier = Modifier.weight(1f)
        ) {
            Text(
                if (state.currentSampleIndex >= DEFAULT_ENROLLMENT_PROMPTS.lastIndex) "Test & Hiệu chỉnh" else "Tiếp theo",
                color = Color(0xFF04101B),
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

@Composable
private fun CalibrationTestStep(
    state: EnrollmentWizardUiState,
    accent: Color,
    onRunTest: () -> Unit,
    onConfirmSave: () -> Unit
) {
    Text(
        "Bước 3/3 · Test thử & Tự xác nhận",
        color = JC.TextMain,
        fontSize = 16.sp,
        fontWeight = FontWeight.SemiBold
    )
    Text(
        "Nói thử \"Hey Jarvis\" 1 lần tự nhiên để app đo điểm CAM++ thực tế và tự đặt ngưỡng phù hợp (chống lỗi gào không nhận).",
        color = JC.TextDim,
        fontSize = 12.sp
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(CardDark)
            .border(1.dp, accent.copy(alpha = 0.4f), RoundedCornerShape(16.dp))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        if (state.calibrationScore == null) {
            Text(
                if (state.isBusy) "Đang nghe \"Hey Jarvis\"..." else "Bấm nút bên dưới rồi nói \"Hey Jarvis\"",
                color = if (state.isBusy) OrbOrange else JC.TextMain,
                fontSize = 14.sp,
                textAlign = TextAlign.Center
            )
            DbfsMeterBar(dbfs = state.liveDbfs)
        } else {
            val score = state.calibrationScore
            val threshold = state.recommendedThreshold ?: 0.35f
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("Điểm giọng bạn (CAM++)", color = JC.TextDim, fontSize = 12.sp)
                Text(String.format(Locale.US, "%.2f", score), color = OrbTeal, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            }
            LinearProgressIndicator(
                progress = { score.coerceIn(0f, 1f) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(8.dp)
                    .clip(RoundedCornerShape(99.dp)),
                color = OrbTeal,
                trackColor = Color(0xFF1A2D44)
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("Ngưỡng đề xuất thực tế", color = JC.TextDim, fontSize = 12.sp)
                Text(String.format(Locale.US, "%.2f", threshold), color = OrbOrange, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            }
            if (state.calibrationAliasUsed != null) {
                Text(
                    "Ghi chú STT: bị bẻ thành \"${state.calibrationAliasUsed}\" (vẫn xác nhận hợp lệ qua âm học).",
                    color = OrbOrange,
                    fontSize = 11.sp,
                    textAlign = TextAlign.Center
                )
            }
        }
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        OutlinedButton(
            onClick = onRunTest,
            enabled = !state.isBusy,
            modifier = Modifier.weight(1f)
        ) {
            Text(
                when {
                    state.isBusy -> "Đang đo..."
                    state.calibrationScore != null -> "Thử lại"
                    else -> "Nói thử \"Hey Jarvis\""
                },
                color = accent,
                fontSize = 12.sp
            )
        }
        Button(
            onClick = onConfirmSave,
            enabled = !state.isBusy && state.calibrationScore != null,
            colors = ButtonDefaults.buttonColors(containerColor = OrbTeal),
            modifier = Modifier.weight(1f)
        ) {
            Text("Xác nhận & Lưu", color = Color(0xFF04101B), fontSize = 12.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun CompletedStep(
    message: String,
    threshold: Float?,
    onClose: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text("HOÀN TẤT", color = OrbTeal, fontFamily = FontFamily.Monospace, fontSize = 12.sp, letterSpacing = 1.5.sp)
        Text(message, color = JC.TextMain, fontSize = 15.sp, textAlign = TextAlign.Center)
        threshold?.let {
            Text(
                "Ngưỡng CAM++ thực tế đã lưu: ${String.format(Locale.US, "%.2f", it)}",
                color = JC.TextDim,
                fontSize = 12.sp
            )
        }
        Button(
            onClick = onClose,
            colors = ButtonDefaults.buttonColors(containerColor = OrbTeal),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("Xong", color = Color(0xFF04101B), fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun DbfsMeterBar(dbfs: Double) {
    val norm = ((dbfs + 70.0) / 70.0).toFloat().coerceIn(0f, 1f)
    val barColor = when {
        dbfs > -1.0 -> OrbRed
        dbfs >= -30.0 -> OrbTeal
        dbfs >= -45.0 -> OrbOrange
        else -> OrbBlue
    }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(10.dp)
            .clip(RoundedCornerShape(99.dp))
            .background(Color(0xFF1A2D44))
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth(norm)
                .fillMaxHeight()
                .clip(RoundedCornerShape(99.dp))
                .background(barColor)
        )
    }
}

@Composable
private fun QualityChip(text: String, color: Color) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(99.dp))
            .background(color.copy(alpha = 0.14f))
            .border(1.dp, color.copy(alpha = 0.45f), RoundedCornerShape(99.dp))
            .padding(horizontal = 10.dp, vertical = 4.dp)
    ) {
        Text(text, color = color, fontSize = 11.sp, fontWeight = FontWeight.Medium)
    }
}
