package com.jarvis.mobile.ui.home

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jarvis.mobile.domain.model.HomeActions
import com.jarvis.mobile.domain.model.HomeUiState
import com.jarvis.mobile.voice.service.JarvisState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs

private data class KeyboardLeaf(
    val label: String,
    val prompt: String = "",
    val pickImage: Boolean = false,
)

private data class KeyboardCluster(
    val id: Int,
    val title: String,
    val leaves: List<KeyboardLeaf>,
)

@Composable
private fun rememberImageThumbnail(uri: Uri?, maxSizePx: Int = 256): Bitmap? {
    val context = LocalContext.current
    val bitmap by produceState<Bitmap?>(initialValue = null, uri, maxSizePx) {
        value = if (uri == null) null else withContext(Dispatchers.IO) {
            runCatching {
                val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                context.contentResolver.openInputStream(uri)?.use {
                    BitmapFactory.decodeStream(it, null, boundsOpts)
                }
                var sample = 1
                val largest = maxOf(boundsOpts.outWidth, boundsOpts.outHeight)
                while (largest / sample > maxSizePx * 2) {
                    sample *= 2
                }
                val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sample }
                context.contentResolver.openInputStream(uri)?.use {
                    BitmapFactory.decodeStream(it, null, decodeOpts)
                }
            }.getOrNull()
        }
    }
    return bitmap
}

/**
 * Cây lệnh nhanh 3 nhánh đối xứng (đồng bộ trực tiếp DNA của LogPanel):
 *       ( ⌨ )
 *      ╱  │  ╲
 * [HỎI & PHÂN TÍCH] [LỊCH TRÌNH] [ĐIỀU KHIỂN]
 *      ╱  │  ╲
 *  3 lệnh mẫu (chạm để điền prefix hoặc mở chọn ảnh)
 */
@Composable
private fun KeyboardWorldTreeHeader(
    clusters: List<KeyboardCluster>,
    selectedCluster: Int?,
    compact: Boolean,
    timeSec: Float,
    tier1Grow: Float,
    tier1Bloom: Float,
    tier2Grow: Float,
    tier2Bloom: Float,
    onSelectCluster: (Int) -> Unit,
    onSelectLeaf: (KeyboardLeaf) -> Unit,
) {
    val hPad = 14.dp
    val gap = 8.dp
    // KeyboardPanel bắt đầu đúng đáy nút ( ⌨ ) ở y = 76.dp
    val clusterTop = if (compact) 28.dp else 40.dp
    val clusterHeight = if (compact) 34.dp else 48.dp
    val clusterToLeaves = if (compact) 18.dp else 24.dp
    val leavesTop = clusterTop + clusterHeight + clusterToLeaves
    val leafHeight = if (compact) 36.dp else 44.dp

    val activeCluster = clusters.firstOrNull { it.id == selectedCluster }
    val showLeaves = activeCluster != null
    val totalHeight = if (showLeaves) leavesTop + leafHeight + 6.dp else clusterTop + clusterHeight + 6.dp
    val density = LocalDensity.current

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .height(totalHeight),
    ) {
        val totalPx = with(density) { maxWidth.toPx() }
        val hPadPx = with(density) { hPad.toPx() }
        val gapPx = with(density) { gap.toPx() }
        val topY = 0f
        val cTopPx = with(density) { clusterTop.toPx() }
        val cBotPx = with(density) { (clusterTop + clusterHeight).toPx() }
        val lTopPx = with(density) { leavesTop.toPx() }

        val availW = (totalPx - hPadPx * 2 - gapPx * 2).coerceAtLeast(1f)
        val cWeights = clusters.map { c ->
            when {
                selectedCluster == null -> 1f
                c.id == selectedCluster -> if (compact) 1.5f else 1.7f
                else -> 0.72f
            }
        }
        val cWeightSum = cWeights.sum().coerceAtLeast(0.01f)
        val cCentersX = FloatArray(clusters.size)
        var cursorX = hPadPx
        for (i in clusters.indices) {
            val w = availW * (cWeights[i] / cWeightSum)
            cCentersX[i] = cursorX + w / 2f
            cursorX += w + gapPx
        }

        // Lớp sợi wobble năng lượng dùng chung drawWobbleCircuitPath từ LogPanel.kt
        Canvas(Modifier.fillMaxSize()) {
            val root = Offset(size.width / 2f, topY)
            // Tầng 1: từ đáy nút ( ⌨ ) xuống 3 cụm
            clusters.forEachIndexed { i, c ->
                val end = Offset(cCentersX[i], cTopPx)
                val path = Path().apply {
                    moveTo(root.x, root.y)
                    cubicTo(
                        root.x, root.y + (cTopPx - root.y) * 0.45f,
                        end.x, end.y - (cTopPx - root.y) * 0.40f,
                        end.x, end.y,
                    )
                }
                val isActive = selectedCluster == null || c.id == selectedCluster
                drawWobbleCircuitPath(
                    path = path,
                    isActive = isActive,
                    timeSec = timeSec,
                    alpha = if (compact && selectedCluster == null) 0.55f else 1f,
                    seed = i * 2.1f,
                    particleDensity = 20,
                    grow = tier1Grow,
                )
            }

            // Tầng 2: từ cụm đang chọn xuống 3 lệnh con
            if (activeCluster != null) {
                val activeIdx = clusters.indexOfFirst { it.id == activeCluster.id }.coerceAtLeast(0)
                val parentStart = Offset(cCentersX[activeIdx], cBotPx)
                val leafCount = activeCluster.leaves.size
                val leafW = (totalPx - hPadPx * 2 - gapPx * (leafCount - 1)) / leafCount.coerceAtLeast(1)
                for (j in 0 until leafCount) {
                    val endX = hPadPx + leafW * j + leafW / 2f + gapPx * j
                    val end = Offset(endX, lTopPx)
                    val path = Path().apply {
                        moveTo(parentStart.x, parentStart.y)
                        cubicTo(
                            parentStart.x, parentStart.y + (lTopPx - cBotPx) * 0.45f,
                            end.x, end.y - (lTopPx - cBotPx) * 0.40f,
                            end.x, end.y,
                        )
                    }
                    drawWobbleCircuitPath(
                        path = path,
                        isActive = true,
                        timeSec = timeSec,
                        alpha = 1f,
                        seed = 6f + j * 1.9f,
                        particleDensity = 16,
                        grow = tier2Grow,
                    )
                }
            }
        }

        // Hàng node tầng 1
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = hPad, end = hPad, top = clusterTop),
            horizontalArrangement = Arrangement.spacedBy(gap),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            clusters.forEachIndexed { i, cluster ->
                val isSelected = selectedCluster == cluster.id
                val isActive = selectedCluster == null || isSelected
                val animWeight by animateFloatAsState(
                    targetValue = cWeights[i],
                    animationSpec = tween(240),
                    label = "kbClusterWeight_${cluster.id}",
                )
                val targetAlpha by animateFloatAsState(
                    targetValue = if (isActive) 1f else 0.35f,
                    animationSpec = tween(220),
                    label = "kbClusterAlpha_${cluster.id}",
                )
                val renderAlpha = targetAlpha * tier1Bloom
                Row(
                    modifier = Modifier
                        .weight(animWeight)
                        .height(clusterHeight)
                        .graphicsLayer {
                            alpha = renderAlpha
                            val sc = 0.86f + 0.14f * tier1Bloom
                            scaleX = sc
                            scaleY = sc
                        }
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (isSelected) JC.ChipOn else JC.Card)
                        .border(
                            width = if (isSelected) 1.2.dp else 1.dp,
                            color = (if (isActive) JC.Blue else JC.Line).copy(
                                alpha = if (isSelected) 0.9f else 0.55f
                            ),
                            shape = RoundedCornerShape(12.dp),
                        )
                        .clickable(enabled = tier1Bloom > 0.6f) { onSelectCluster(cluster.id) }
                        .padding(horizontal = if (isSelected || selectedCluster == null) 8.dp else 4.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (isSelected) {
                        Box(Modifier.size(5.dp).background(JC.Blue, CircleShape))
                        Spacer(Modifier.width(5.dp))
                    }
                    Text(
                        text = cluster.title,
                        color = if (isActive) JC.TextMain else JC.IconDim,
                        fontFamily = FontFamily.Monospace,
                        fontSize = when {
                            selectedCluster != null && !isSelected -> 8.5.sp
                            compact -> 9.5.sp
                            else -> 10.sp
                        },
                        fontWeight = if (isSelected || selectedCluster == null) FontWeight.Medium else FontWeight.Normal,
                        letterSpacing = 0.8.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        // Hàng node tầng 2
        if (activeCluster != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = hPad, end = hPad, top = leavesTop),
                horizontalArrangement = Arrangement.spacedBy(gap),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                activeCluster.leaves.forEach { leaf ->
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .height(leafHeight)
                            .graphicsLayer {
                                alpha = tier2Bloom
                                val sc = 0.86f + 0.14f * tier2Bloom
                                scaleX = sc
                                scaleY = sc
                            }
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (leaf.pickImage) JC.ChipOn else JC.Card)
                            .border(
                                width = 1.dp,
                                color = if (leaf.pickImage) JC.BorderOn else JC.Line.copy(alpha = 0.75f),
                                shape = RoundedCornerShape(12.dp),
                            )
                            .clickable(enabled = tier2Bloom > 0.6f) { onSelectLeaf(leaf) }
                            .padding(horizontal = 6.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (leaf.pickImage) {
                            Icon(
                                Icons.Filled.Image,
                                contentDescription = null,
                                tint = JC.BlueLight,
                                modifier = Modifier.size(13.dp),
                            )
                            Spacer(Modifier.width(4.dp))
                        }
                        Text(
                            text = leaf.label,
                            color = JC.BlueLight,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TypingIndicatorBubble(state: JarvisState) {
    val tint = stateColor(state.toOrbState())
    val label = if (state is JarvisState.Speaking) "ĐANG TRẢ LỜI..." else "ĐANG SUY NGHĨ..."
    val transition = rememberInfiniteTransition(label = "typing")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = 3f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1100, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "typingPhase",
    )
    Row(
        modifier = Modifier
            .background(JC.Card.copy(alpha = 0.92f), RoundedCornerShape(12.dp, 12.dp, 12.dp, 4.dp))
            .border(1.dp, tint.copy(alpha = 0.55f), RoundedCornerShape(12.dp, 12.dp, 12.dp, 4.dp))
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
            repeat(3) { i ->
                val dist = abs(phase - i).coerceAtMost(1f)
                val dotAlpha = 0.3f + 0.7f * (1f - dist)
                Box(
                    Modifier
                        .size(6.dp)
                        .alpha(dotAlpha)
                        .background(tint, CircleShape)
                )
            }
        }
        Text(
            text = label,
            color = tint,
            fontFamily = FontFamily.Monospace,
            fontSize = 10.sp,
            letterSpacing = 1.4.sp,
            fontWeight = FontWeight.Medium,
        )
    }
}

@Composable
private fun KeyboardStatusStrip(state: JarvisState) {
    val label: String? = when (state) {
        is JarvisState.Offline -> "OFFLINE · MỘT SỐ TÍNH NĂNG BỊ GIỚI HẠN"
        is JarvisState.LocalOnly -> "LOCAL ONLY · CHẾ ĐỘ NỘI BỘ"
        is JarvisState.WaitingApproval -> "APPROVAL · ĐANG CHỜ XÁC NHẬN"
        is JarvisState.Error -> "ERROR · ${state.message.uppercase()}"
        else -> null
    }
    AnimatedVisibility(visible = label != null, enter = fadeIn(), exit = fadeOut()) {
        val tint = stateColor(state.toOrbState())
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 4.dp)
                .background(tint.copy(alpha = 0.10f), RoundedCornerShape(10.dp))
                .border(1.dp, tint.copy(alpha = 0.40f), RoundedCornerShape(10.dp))
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            Box(Modifier.size(6.dp).background(tint, CircleShape))
            Text(
                text = label.orEmpty(),
                color = tint,
                fontFamily = FontFamily.Monospace,
                fontSize = 10.sp,
                letterSpacing = 1.2.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

// ---------- Bàn phím (H5 — thiết kế đồng bộ LogPanel, Phương án A) ----------

@Composable
internal fun KeyboardPanel(
    ui: HomeUiState,
    actions: HomeActions,
    onClose: () -> Unit,
    isDocked: Boolean = true,
) {
    var textFieldValue by rememberSaveable(stateSaver = TextFieldValue.Saver) {
        mutableStateOf(TextFieldValue(""))
    }
    var selectedCluster by rememberSaveable { mutableStateOf<Int?>(null) }
    var isInputFocused by remember { mutableStateOf(false) }

    val focus = remember { FocusRequester() }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current

    val messages = ui.messages
    val state = ui.state
    val selectedImageUri = ui.selectedImageUri
    val thumbnailBitmap = rememberImageThumbnail(selectedImageUri)

    val isBusy = state is JarvisState.Thinking || state is JarvisState.Speaking
    val sendEnabled = (textFieldValue.text.isNotBlank() || selectedImageUri != null) && !isBusy

    val clusters = remember {
        listOf(
            KeyboardCluster(
                id = 0,
                title = "HỎI & PHÂN TÍCH",
                leaves = listOf(
                    KeyboardLeaf("Tóm tắt", prompt = "Tóm tắt giúp tôi: "),
                    KeyboardLeaf("Dịch nhanh", prompt = "Dịch sang tiếng Việt: "),
                    KeyboardLeaf("Phân tích ảnh", pickImage = true),
                ),
            ),
            KeyboardCluster(
                id = 1,
                title = "LỊCH TRÌNH",
                leaves = listOf(
                    KeyboardLeaf("Báo thức", prompt = "Đặt báo thức 7h sáng mai"),
                    KeyboardLeaf("Nhắc nhở", prompt = "Nhắc tôi sau 30 phút: "),
                    KeyboardLeaf("Lịch hôm nay", prompt = "Hôm nay tôi có việc và lịch gì?"),
                ),
            ),
            KeyboardCluster(
                id = 2,
                title = "ĐIỀU KHIỂN",
                leaves = listOf(
                    KeyboardLeaf("Việc cần làm", prompt = "Thêm việc cần làm: "),
                    KeyboardLeaf("Ghi chú", prompt = "Ghi chú lại: "),
                    KeyboardLeaf("Thiết bị", prompt = "Kiểm tra pin và trạng thái máy"),
                ),
            ),
        )
    }

    val wobbleTransition = rememberInfiniteTransition(label = "kbTreeWobble")
    val timeSec by wobbleTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1000f,
        animationSpec = infiniteRepeatable(tween(1_000_000, easing = LinearEasing)),
        label = "kbWobbleTime",
    )

    val tier1Grow = remember { Animatable(0f) }
    val tier1Bloom = remember { Animatable(0f) }
    LaunchedEffect(isDocked) {
        if (isDocked) {
            if (tier1Grow.value < 1f) tier1Grow.animateTo(1f, tween(280, easing = LinearEasing))
            if (tier1Bloom.value < 1f) tier1Bloom.animateTo(1f, tween(180))
        } else {
            tier1Bloom.snapTo(0f)
            tier1Grow.snapTo(0f)
        }
    }

    val tier2Grow = remember { Animatable(0f) }
    val tier2Bloom = remember { Animatable(0f) }
    LaunchedEffect(selectedCluster) {
        if (selectedCluster != null) {
            tier2Bloom.snapTo(0f)
            tier2Grow.snapTo(0f)
            tier2Grow.animateTo(1f, tween(260, easing = LinearEasing))
            tier2Bloom.animateTo(1f, tween(180))
        } else {
            tier2Bloom.snapTo(0f)
            tier2Grow.snapTo(0f)
        }
    }

    LaunchedEffect(messages.size, isBusy) {
        if (messages.isNotEmpty() || isBusy) {
            listState.animateScrollToItem(0)
        }
    }

    val showScrollToBottom by remember {
        derivedStateOf { listState.firstVisibleItemIndex > 1 }
    }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        uri?.let { actions.onSelectImage(it) }
    }

    val send = {
        if (sendEnabled) {
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            actions.onSend(textFieldValue.text.trim())
            textFieldValue = TextFieldValue("")
            selectedCluster = null
            scope.launch { listState.animateScrollToItem(0) }
        }
    }

    val onLeafTap: (KeyboardLeaf) -> Unit = { leaf ->
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        if (leaf.pickImage) {
            photoPickerLauncher.launch(
                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
            )
        } else {
            textFieldValue = TextFieldValue(
                text = leaf.prompt,
                selection = TextRange(leaf.prompt.length),
            )
            runCatching { focus.requestFocus() }
        }
    }

    val hasConversation = messages.isNotEmpty() || isBusy

    Column(Modifier.fillMaxSize().imePadding()) {
        KeyboardWorldTreeHeader(
            clusters = clusters,
            selectedCluster = selectedCluster,
            compact = hasConversation,
            timeSec = timeSec,
            tier1Grow = tier1Grow.value,
            tier1Bloom = tier1Bloom.value,
            tier2Grow = tier2Grow.value,
            tier2Bloom = tier2Bloom.value,
            onSelectCluster = { id ->
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                selectedCluster = if (selectedCluster == id) null else id
            },
            onSelectLeaf = onLeafTap,
        )

        KeyboardStatusStrip(state)

        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (!hasConversation) {
                Box(
                    modifier = Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 16.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = if (selectedCluster == null) {
                            "CHỌN 1 NHÁNH ĐỂ MỞ LỆNH NHANH HOẶC NHẬP BÊN DƯỚI"
                        } else {
                            "CHỌN 1 TÁC VỤ ĐỂ ĐIỀN VÀO COMMAND DOCK"
                        },
                        color = JC.TextDim,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp,
                        letterSpacing = 1.6.sp,
                        lineHeight = 16.sp,
                    )
                }
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 8.dp, bottom = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    reverseLayout = true,
                ) {
                    if (isBusy) {
                        item(key = "__typing_indicator__") {
                            Box(Modifier.fillMaxWidth().animateItem()) {
                                TypingIndicatorBubble(state)
                            }
                        }
                    }
                    items(messages.asReversed(), key = { it.id }) { msg ->
                        Box(Modifier.animateItem()) {
                            ChatBubbleStatic(msg, onSpeak = actions::onSpeakMessage)
                        }
                    }
                }
            }

            androidx.compose.animation.AnimatedVisibility(
                visible = showScrollToBottom,
                enter = fadeIn() + scaleIn(),
                exit = fadeOut() + scaleOut(),
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 14.dp, bottom = 8.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(JC.Card)
                        .border(1.dp, JC.BorderOn, RoundedCornerShape(10.dp))
                        .clickable {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            scope.launch { listState.animateScrollToItem(0) }
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Filled.KeyboardArrowDown,
                        contentDescription = "Xuống tin mới nhất",
                        tint = JC.BlueLight,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }

        // Gradient đáy + Command Dock góc 14.dp (đồng bộ LogPanel / SessionPreviewView)
        val dockBorderColor by animateColorAsState(
            targetValue = when {
                isBusy -> stateColor(state.toOrbState()).copy(alpha = 0.7f)
                isInputFocused -> JC.Blue
                else -> JC.Line
            },
            animationSpec = tween(220),
            label = "kbDockBorder",
        )
        val actionBg by animateColorAsState(
            targetValue = when {
                isBusy -> JC.Red.copy(alpha = 0.18f)
                sendEnabled -> JC.Blue
                else -> JC.ChipOn
            },
            animationSpec = tween(180),
            label = "kbActionBg",
        )
        val actionBorder by animateColorAsState(
            targetValue = when {
                isBusy -> JC.Red
                sendEnabled -> JC.Blue
                else -> JC.BorderOn
            },
            animationSpec = tween(180),
            label = "kbActionBorder",
        )

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        0f to JC.Bg.copy(alpha = 0f),
                        0.35f to JC.Bg,
                    )
                )
                .padding(start = 14.dp, end = 14.dp, top = 8.dp, bottom = 12.dp),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(JC.Card)
                    .border(1.dp, dockBorderColor, RoundedCornerShape(14.dp))
                    .padding(6.dp),
            ) {
                AnimatedVisibility(visible = selectedImageUri != null) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 4.dp, end = 4.dp, top = 2.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Box(Modifier.size(54.dp)) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(JC.ChipOff)
                                    .border(1.dp, JC.Line, RoundedCornerShape(10.dp)),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (thumbnailBitmap != null) {
                                    Image(
                                        bitmap = thumbnailBitmap.asImageBitmap(),
                                        contentDescription = "Ảnh đã chọn",
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                } else {
                                    Icon(
                                        Icons.Filled.Image,
                                        contentDescription = null,
                                        tint = JC.Blue,
                                        modifier = Modifier.size(20.dp),
                                    )
                                }
                            }
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .size(20.dp)
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(Color(0xD903070D))
                                    .border(1.dp, JC.Line, RoundedCornerShape(6.dp))
                                    .clickable {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        actions.onClearImage()
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    Icons.Filled.Close,
                                    contentDescription = "Xóa ảnh",
                                    tint = JC.TextMain,
                                    modifier = Modifier.size(12.dp),
                                )
                            }
                        }
                        Text(
                            "ẢNH ĐÃ ĐÍNH KÈM · SẴN SÀNG GỬI",
                            color = JC.TextDim,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.sp,
                            letterSpacing = 1.2.sp,
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Bottom,
                ) {
                    IconButton(
                        onClick = {
                            photoPickerLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        },
                        modifier = Modifier.size(40.dp),
                    ) {
                        Icon(
                            Icons.Filled.Image,
                            contentDescription = "Đính kèm ảnh",
                            tint = if (selectedImageUri != null) JC.Blue else JC.IconDim,
                            modifier = Modifier.size(20.dp),
                        )
                    }

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 40.dp, max = 120.dp)
                            .padding(horizontal = 4.dp, vertical = 9.dp),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        if (textFieldValue.text.isEmpty()) {
                            Text(
                                "Hỏi J.A.R.V.I.S...",
                                color = JC.TextDim,
                                fontSize = 14.5.sp,
                            )
                        }
                        BasicTextField(
                            value = textFieldValue,
                            onValueChange = { textFieldValue = it },
                            textStyle = TextStyle(
                                color = JC.TextMain,
                                fontSize = 14.5.sp,
                                lineHeight = 20.sp,
                            ),
                            cursorBrush = SolidColor(JC.Blue),
                            maxLines = 5,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                            keyboardActions = KeyboardActions(onSend = { send() }),
                            modifier = Modifier
                                .fillMaxWidth()
                                .focusRequester(focus)
                                .onFocusChanged { isInputFocused = it.isFocused },
                        )
                    }

                    AnimatedVisibility(
                        visible = textFieldValue.text.isNotEmpty(),
                        enter = fadeIn() + scaleIn(),
                        exit = fadeOut() + scaleOut(),
                    ) {
                        IconButton(
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                textFieldValue = TextFieldValue("")
                            },
                            modifier = Modifier.size(34.dp).padding(bottom = 2.dp),
                        ) {
                            Icon(
                                Icons.Filled.Close,
                                contentDescription = "Xóa nội dung",
                                tint = JC.IconDim,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }

                    val showQuickMic = !isBusy && textFieldValue.text.isBlank() && selectedImageUri == null
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(actionBg)
                            .border(1.dp, actionBorder, RoundedCornerShape(12.dp))
                            .clickable(enabled = isBusy || sendEnabled || showQuickMic) {
                                when {
                                    isBusy -> {
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                        actions.onStopSpeaking()
                                    }
                                    showQuickMic -> {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        onClose()
                                    }
                                    else -> send()
                                }
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        val actionKey = when {
                            isBusy -> "stop"
                            showQuickMic -> "mic"
                            else -> "send"
                        }
                        AnimatedContent(
                            targetState = actionKey,
                            transitionSpec = { (fadeIn() + scaleIn()) togetherWith (fadeOut() + scaleOut()) },
                            label = "kbActionIcon",
                        ) { key ->
                            when (key) {
                                "stop" -> Icon(
                                    Icons.Filled.Stop,
                                    contentDescription = "Dừng",
                                    tint = JC.Red,
                                    modifier = Modifier.size(19.dp),
                                )
                                "mic" -> Icon(
                                    Icons.Filled.Mic,
                                    contentDescription = "Chuyển sang giọng nói",
                                    tint = JC.BlueLight,
                                    modifier = Modifier.size(19.dp),
                                )
                                else -> Icon(
                                    Icons.AutoMirrored.Filled.Send,
                                    contentDescription = "Gửi",
                                    tint = if (sendEnabled) JC.OnBlue else JC.Off,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
