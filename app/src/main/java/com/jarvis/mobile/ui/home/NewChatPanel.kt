package com.jarvis.mobile.ui.home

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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jarvis.mobile.domain.model.SessionSummary
import java.text.SimpleDateFormat
import java.util.Locale

// ---------- Đoạn mới (H6 — đồng bộ chặt chẽ LogPanel) ----------

@Composable
internal fun NewChatPanel(
    current: SessionSummary?,
    messageCount: Int,
    onNew: () -> Unit,
    onBack: () -> Unit = {},
    isDocked: Boolean = true,
) {
    val fmt = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }
    val haptic = LocalHapticFeedback.current
    val timeSec = rememberWobbleTime("newChatCircuit")
    val seq = rememberHudSequence(isDocked)
    val isEmpty = messageCount == 0

    Box(Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 14.dp),
        ) {
            HudSplitCircuit(
                height = 44.dp,
                active = !isEmpty,
                grow = seq.stem1,
                timeSec = timeSec,
                spreadFraction = 0.26f,
                seed = 1.6f,
            )

            // Current Session HUD Card (chỉ nở sau khi sợi mọc xong)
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
                    .background(if (isEmpty) JC.Card else JC.ChipOn.copy(alpha = 0.45f))
                    .border(
                        width = if (isEmpty) 1.dp else 1.2.dp,
                        color = if (isEmpty) JC.Line.copy(alpha = 0.55f) else JC.Blue.copy(alpha = 0.72f),
                        shape = RoundedCornerShape(12.dp),
                    )
                    .padding(14.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(5.dp).background(if (isEmpty) JC.Off else JC.Blue, CircleShape))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = "ĐOẠN HIỆN TẠI",
                            color = if (isEmpty) JC.TextDim else JC.BlueLight,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.sp,
                            letterSpacing = 1.6.sp,
                        )
                    }
                    Text(
                        text = if (isEmpty) "ĐOẠN TRỐNG" else "ĐANG CHAT",
                        color = if (isEmpty) JC.TextDim else JC.BlueLight,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 9.sp,
                        letterSpacing = 1.sp,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(if (isEmpty) JC.ChipOff else JC.ChipOn)
                            .border(1.dp, if (isEmpty) JC.Line else JC.BorderOn, RoundedCornerShape(6.dp))
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }

                Text(
                    text = current?.title ?: "Chưa có tin nhắn",
                    color = JC.TextMain,
                    fontSize = 15.5.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 10.dp),
                )

                val meta = if (isEmpty) {
                    "0 TIN · SẴN SÀNG BẮT ĐẦU"
                } else {
                    val start = current?.let { " · BẮT ĐẦU " + fmt.format(it.startedAt) }.orEmpty()
                    "$messageCount TIN$start"
                }
                Text(
                    text = meta,
                    color = JC.TextDim,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp,
                    letterSpacing = 0.8.sp,
                    modifier = Modifier.padding(top = 5.dp),
                )

                Spacer(Modifier.height(12.dp))
                RowDivider()
                Spacer(Modifier.height(10.dp))

                Text(
                    text = if (isEmpty) {
                        "Bạn đang ở một phiên trò chuyện mới. Hãy nói hoặc mở Bàn phím để bắt đầu."
                    } else {
                        "Đoạn này sẽ được lưu vào Nhật ký. JARVIS sẽ mở phiên mới không còn ngữ cảnh cũ (có thể mở lại bất cứ lúc nào)."
                    },
                    color = JC.IconDim,
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                )
            }
        }

        // Bottom Gradient + Sleek HUD Actions (đồng bộ 12.dp radius)
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .graphicsLayer {
                    alpha = seq.card2
                    translationY = (16.dp * (1f - seq.card2)).toPx()
                }
                .background(
                    Brush.verticalGradient(
                        0f to JC.Bg.copy(alpha = 0f),
                        0.38f to JC.Bg,
                    )
                )
                .padding(start = 14.dp, end = 14.dp, top = 36.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(44.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (isEmpty) JC.ChipOff else JC.ChipOn)
                    .border(
                        width = if (isEmpty) 1.dp else 1.2.dp,
                        color = if (isEmpty) JC.Line.copy(alpha = 0.55f) else JC.Blue,
                        shape = RoundedCornerShape(12.dp),
                    )
                    .clickable(enabled = !isEmpty) {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onNew()
                    },
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    Icons.Filled.Add,
                    contentDescription = null,
                    tint = if (isEmpty) JC.Off else JC.BlueLight,
                    modifier = Modifier.size(17.dp),
                )
                Spacer(Modifier.width(7.dp))
                Text(
                    text = if (isEmpty) "ĐANG Ở ĐOẠN TRỐNG" else "BẮT ĐẦU ĐOẠN MỚI",
                    color = if (isEmpty) JC.Off else JC.TextMain,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    letterSpacing = 1.3.sp,
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(40.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .border(1.dp, JC.Line.copy(alpha = 0.65f), RoundedCornerShape(12.dp))
                    .clickable {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onBack()
                    },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "QUAY LẠI",
                    color = JC.TextDim,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.5.sp,
                    letterSpacing = 1.3.sp,
                )
            }
        }
    }
}
