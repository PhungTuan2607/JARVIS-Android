package com.jarvis.mobile.ui.home

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Checkbox
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import kotlin.math.floor
import kotlin.math.hypot
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jarvis.mobile.data.local.entity.MemoryEntity
import com.jarvis.mobile.data.local.entity.NoteEntity
import com.jarvis.mobile.data.local.entity.ReminderEntity
import com.jarvis.mobile.data.local.entity.TodoEntity
import com.jarvis.mobile.domain.model.ChatMessage
import com.jarvis.mobile.domain.model.HomeActions
import com.jarvis.mobile.domain.model.HomeUiState
import com.jarvis.mobile.domain.model.QuickCall
import com.jarvis.mobile.domain.model.SessionPreview
import com.jarvis.mobile.domain.model.SessionSummary
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

private const val DAY = 24L * 60 * 60 * 1000

private fun startOfDay(t: Long): Long = Calendar.getInstance().apply {
    timeInMillis = t; set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
}.timeInMillis

private val hm = SimpleDateFormat("HH:mm", Locale.getDefault())
private val dm = SimpleDateFormat("dd/MM", Locale.getDefault())

internal fun shortTime(t: Long, now: Long = System.currentTimeMillis()) =
    if (startOfDay(t) == startOfDay(now)) hm.format(t) else dm.format(t)

private data class LogLeaf(
    val tabIndex: Int,
    val label: String,
    val count: Int? = null,
)

private data class LogCluster(
    val id: Int,
    val title: String,
    val leaves: List<LogLeaf>,
)

/**
 * Vẽ đường năng lượng gợn nhiều lớp + bụi hạt li ti đồng bộ đúng chất VoiceOrb.
 * - Nhánh đang sáng: 5 lớp sóng mảnh lệch pha + bụi hạt nhỏ trôi dọc đường dẫn.
 * - Nhánh mờ: 1 nét mảnh tĩnh màu JC.Line.
 */
internal fun DrawScope.drawWobbleCircuitPath(
    path: Path,
    isActive: Boolean,
    timeSec: Float,
    alpha: Float,
    seed: Float = 0f,
    particleDensity: Int = 44,
    grow: Float = 1f,
) {
    val g = grow.coerceIn(0f, 1f)
    if (g <= 0.01f) return
    val px = 1.dp.toPx()
    val measure = PathMeasure()
    measure.setPath(path, false)
    val length = measure.length
    if (length < 1f) return

    val steps = (length / (6f * px)).toInt().coerceIn(20, 56)
    val endIdx = (steps * g).toInt().coerceIn(1, steps)
    val pts = Array(endIdx + 1) { i -> measure.getPosition((i.toFloat() / steps) * length) }

    if (!isActive) {
        val seg = Path()
        for (i in 0..endIdx) {
            val p = pts[i]
            if (i == 0) seg.moveTo(p.x, p.y) else seg.lineTo(p.x, p.y)
        }
        drawPath(
            path = seg,
            color = JC.Line.copy(alpha = 0.28f * alpha),
            style = Stroke(width = 1f * px, cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
        return
    }

    val normals = Array(endIdx + 1) { i ->
        val prev = pts[(i - 1).coerceAtLeast(0)]
        val next = pts[(i + 1).coerceAtMost(endIdx)]
        val dx = next.x - prev.x
        val dy = next.y - prev.y
        val len = hypot(dx, dy).coerceAtLeast(0.001f)
        Offset(-dy / len, dx / len)
    }

    // 4 lớp sóng gợn mảnh lệch pha (đồng bộ VoiceOrb, nhẹ GPU)
    for (layer in 0 until 4) {
        val layerSeed = seed + layer * 1.3f
        val wavePath = Path()
        for (i in 0..endIdx) {
            val f = i.toFloat() / steps
            val envF = (f / g.coerceAtLeast(0.05f)).coerceIn(0f, 1f)
            // Ép biên độ = 0 ở 2 đầu đoạn đang mọc để bám khít nút
            val env = sin(envF * PI.toFloat())
            val wave = sin(f * 10f - timeSec * 0.45f + layerSeed) * 0.45f +
                sin(f * 18f + timeSec * 0.75f + layerSeed * 1.7f) * 0.35f +
                sin(f * 27f - timeSec * 1.0f + layerSeed * 0.8f) * 0.20f
            val amp = (1.8f + layer * 0.65f) * px * env
            val p = pts[i] + normals[i] * (wave * amp)
            if (i == 0) wavePath.moveTo(p.x, p.y) else wavePath.lineTo(p.x, p.y)
        }
        drawPath(
            path = wavePath,
            color = JC.Blue.copy(alpha = (0.55f - layer * 0.10f) * alpha),
            style = Stroke(
                width = (1.55f - layer * 0.22f) * px,
                cap = StrokeCap.Round,
                join = StrokeJoin.Round,
            ),
        )
    }

    // Hạt bụi li ti bám quanh phần đường dẫn đã mọc tới
    val frame = floor(timeSec * 2f).toInt() % 60
    for (i in 0 until particleDensity) {
        val rawF = ((i.toFloat() / particleDensity) + timeSec * 0.02f + seed * 0.1f) % 1f
        if (rawF > g) continue
        val idx = (rawF * steps).toInt().coerceIn(0, endIdx)
        val envF = (rawF / g.coerceAtLeast(0.05f)).coerceIn(0f, 1f)
        val env = sin(envF * PI.toFloat())
        val v = sin((i * 17 + frame) * 12.9898f) * 43758.547f
        val j = v - floor(v)
        val spread = (j - 0.5f) * 8.5f * px * (0.2f + 0.8f * env)
        val center = pts[idx] + normals[idx] * spread
        drawCircle(
            color = JC.BlueLight.copy(alpha = (0.18f + 0.50f * j * env) * alpha),
            radius = (0.55f + 0.80f * j) * px,
            center = center,
        )
    }
}

/** Tab Nhật ký: Cây thế giới đối xứng tỏa trực tiếp từ nút Log trên đỉnh. */
@Composable
internal fun LogPanel(
    ui: HomeUiState,
    actions: HomeActions,
    onResumed: () -> Unit,
    isDocked: Boolean = true,
    isOwnerSessionActive: Boolean = false,
    isOwnerVoiceEnrolled: Boolean = false,
    wizardState: EnrollmentWizardUiState = EnrollmentWizardUiState(),
) {
    var selectedCluster by rememberSaveable { mutableStateOf<Int?>(null) }
    var activeTab by rememberSaveable { mutableStateOf<Int?>(null) }

    val clusters = remember(
        ui.sessions.size,
        ui.memories.size,
        ui.documents.size,
        ui.tasks.size,
        ui.workflows.size,
    ) {
        listOf(
            LogCluster(
                id = 0,
                title = "DỮ LIỆU",
                leaves = listOf(
                    LogLeaf(0, "Hội thoại", ui.sessions.size),
                    LogLeaf(1, "Trí nhớ", ui.memories.size),
                    LogLeaf(4, "Tri thức", ui.documents.size),
                ),
            ),
            LogCluster(
                id = 1,
                title = "ĐIỀU KHIỂN",
                leaves = listOf(
                    LogLeaf(3, "Công việc"),
                    LogLeaf(5, "Tiến trình", ui.tasks.size),
                    LogLeaf(6, "Tự động", ui.workflows.size),
                ),
            ),
            LogCluster(
                id = 2,
                title = "HỆ THỐNG",
                leaves = listOf(
                    LogLeaf(2, "Hệ thống"),
                    LogLeaf(8, "Sức khỏe"),
                    LogLeaf(7, "Riêng tư"),
                ),
            ),
        )
    }

    val preview = ui.preview
    if (preview != null) {
        SessionPreviewView(preview, onBack = actions::onClosePreview, onResume = {
            actions.onResumeSession(preview.session.id); onResumed()
        }, onRename = { actions.onRenameSession(preview.session.id, it) }, onDelete = {
            actions.onDeleteSession(preview.session.id); actions.onClosePreview()
        })
        return
    }

    BackHandler(enabled = activeTab != null) {
        activeTab = null
    }

    val wobbleTransition = rememberInfiniteTransition(label = "logTreeWobble")
    val timeSec by wobbleTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1000f,
        animationSpec = infiniteRepeatable(tween(1_000_000, easing = LinearEasing)),
        label = "wobbleTime",
    )

    // Pha mọc tuần tự chặt chẽ:
    // 1) Đợi nút ( ↺ ) đáp xuống (isDocked) -> wobble tầng 1 mọc 0..1 -> 3 cụm nở 0..1
    // 2) Chọn 1 cụm -> wobble tầng 2 mọc 0..1 -> 3 nhánh phụ nở 0..1
    val tier1Grow = remember { Animatable(0f) }
    val tier1Bloom = remember { Animatable(0f) }
    LaunchedEffect(isDocked) {
        if (isDocked) {
            if (tier1Grow.value < 1f) {
                tier1Grow.animateTo(1f, tween(280, easing = LinearEasing))
            }
            if (tier1Bloom.value < 1f) {
                tier1Bloom.animateTo(1f, tween(180))
            }
        } else {
            tier1Bloom.snapTo(0f)
            tier1Grow.snapTo(0f)
        }
    }

    val currentTab = activeTab
    val effectiveCluster = when {
        currentTab != null -> clusters.firstOrNull { c -> c.leaves.any { it.tabIndex == currentTab } }?.id
        else -> selectedCluster
    }

    val tier2Grow = remember { Animatable(0f) }
    val tier2Bloom = remember { Animatable(0f) }
    LaunchedEffect(effectiveCluster) {
        if (effectiveCluster != null) {
            tier2Bloom.snapTo(0f)
            tier2Grow.snapTo(0f)
            tier2Grow.animateTo(1f, tween(280, easing = LinearEasing))
            tier2Bloom.animateTo(1f, tween(180))
        } else {
            tier2Bloom.snapTo(0f)
            tier2Grow.snapTo(0f)
        }
    }

    Column(Modifier.fillMaxSize()) {
        LogWorldTreeHeader(
            clusters = clusters,
            selectedCluster = effectiveCluster,
            activeTab = currentTab,
            timeSec = timeSec,
            tier1Grow = tier1Grow.value,
            tier1Bloom = tier1Bloom.value,
            tier2Grow = tier2Grow.value,
            tier2Bloom = tier2Bloom.value,
            onSelectCluster = { id ->
                if (tier1Bloom.value < 0.6f) return@LogWorldTreeHeader
                if (activeTab != null && effectiveCluster == id) {
                    activeTab = null
                } else if (activeTab != null) {
                    activeTab = null
                    selectedCluster = id
                } else {
                    selectedCluster = if (selectedCluster == id) null else id
                }
            },
            onSelectLeaf = { clusterId, tabIdx ->
                if (tier2Bloom.value < 0.6f) return@LogWorldTreeHeader
                selectedCluster = clusterId
                activeTab = tabIdx
            },
        )

        if (currentTab != null) {
            when (currentTab) {
                0 -> ConversationsTab(ui, actions, onResumed)
                1 -> MemoryPanel(ui, actions)
                2 -> SystemTab(ui, actions)
                3 -> TasksTab(ui, actions)
                4 -> KnowledgeBasePanel(ui, actions)
                5 -> TaskPanel(ui, actions)
                6 -> AutomationPanel(ui, actions)
                7 -> PrivacyPanel(
                    ui = ui,
                    actions = actions,
                    isOwnerSessionActive = isOwnerSessionActive,
                    isOwnerVoiceEnrolled = isOwnerVoiceEnrolled,
                    wizardState = wizardState,
                )
                else -> HealthPanel(ui, actions)
            }
        }
    }
}

/**
 * Cây thế giới 3 nhánh đối xứng thống nhất (không bị nhảy layout giữa cây và nội dung):
 *   ( ↺ )
 *   ╱ │ ╲
 * [DỮ LIỆU] [ĐIỀU KHIỂN] [HỆ THỐNG]  (cụm khác mờ 35%, vẫn chạm đổi được)
 *   ╱ │ ╲
 * [Hội thoại] [Trí nhớ] [Tri thức]   (khi đã chọn 1 nhánh: 2 nhánh kia thu gọn + mờ, vẫn chạm đổi được)
 */
@Composable
private fun LogWorldTreeHeader(
    clusters: List<LogCluster>,
    selectedCluster: Int?,
    activeTab: Int?,
    timeSec: Float,
    tier1Grow: Float,
    tier1Bloom: Float,
    tier2Grow: Float,
    tier2Bloom: Float,
    onSelectCluster: (Int) -> Unit,
    onSelectLeaf: (clusterId: Int, tabIndex: Int) -> Unit,
) {
    val hPad = 14.dp
    val gap = 8.dp
    // LogPanel bắt đầu đúng đáy nút ( ↺ ) (y = 76.dp) -> clusterTop = 42.dp (giữ đúng vị trí cũ trên màn)
    val clusterTop = 42.dp
    val clusterHeight = if (activeTab != null) 38.dp else 52.dp
    val clusterToLeaves = 24.dp
    val leavesTop = clusterTop + clusterHeight + clusterToLeaves
    val leafHeight = if (activeTab != null) 38.dp else 48.dp

    val activeCluster = clusters.firstOrNull { it.id == selectedCluster }
    val showLeaves = activeCluster != null
    val headerHeight = if (showLeaves) leavesTop + leafHeight + 8.dp else clusterTop + clusterHeight + 16.dp

    Box(
        Modifier
            .fillMaxWidth()
            .height(headerHeight),
    ) {
        // 1 Canvas duy nhất vẽ liền mạch từ rootY = 0f (đáy nút ( ↺ )) -> 3 cụm -> 3 nhánh con
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width
            val hPadPx = hPad.toPx()
            val gapPx = gap.toPx()
            val rootX = w / 2f
            val rootY = 0f
            val cTopPx = clusterTop.toPx()
            val cBottomPx = cTopPx + clusterHeight.toPx()
            val cMidY = (rootY + cTopPx) * 0.56f
            val cardW = (w - hPadPx * 2f - gapPx * 2f) / 3f

            // Tầng 1: ( ↺ ) -> 3 cụm (mọc tuần tự 0..1)
            clusters.forEachIndexed { i, cluster ->
                val isLit = selectedCluster == null || selectedCluster == cluster.id
                val cx = hPadPx + cardW * i + gapPx * i + cardW / 2f
                val path = Path().apply {
                    moveTo(rootX, rootY)
                    cubicTo(rootX, cMidY, cx, cMidY, cx, cTopPx)
                }
                drawWobbleCircuitPath(
                    path = path,
                    isActive = isLit,
                    timeSec = timeSec,
                    alpha = if (isLit) 1f else 0.7f,
                    seed = i * 2.1f,
                    particleDensity = 16,
                    grow = tier1Grow,
                )
            }

            // Tầng 2: cụm đang chọn -> 3 nhánh con ngang hàng (mọc tuần tự 0..1)
            if (activeCluster != null && tier2Grow > 0.01f) {
                val cIdx = clusters.indexOfFirst { it.id == activeCluster.id }.coerceAtLeast(0)
                val startX = hPadPx + cardW * cIdx + gapPx * cIdx + cardW / 2f
                val targetY = leavesTop.toPx()
                val lMidY = (cBottomPx + targetY) * 0.56f

                val totalLeafW = w - hPadPx * 2f - gapPx * 2f
                val weights = activeCluster.leaves.map { leaf ->
                    when {
                        activeTab == null -> 1f
                        leaf.tabIndex == activeTab -> 1.9f
                        else -> 0.55f
                    }
                }
                val sumW = weights.sum()
                var cursorX = hPadPx
                activeCluster.leaves.forEachIndexed { i, leaf ->
                    val segW = totalLeafW * (weights[i] / sumW)
                    val cx = cursorX + segW / 2f
                    cursorX += segW + gapPx

                    val isLeafActive = activeTab == null || leaf.tabIndex == activeTab
                    val path = Path().apply {
                        moveTo(startX, cBottomPx)
                        cubicTo(startX, lMidY, cx, lMidY, cx, targetY)
                    }
                    drawWobbleCircuitPath(
                        path = path,
                        isActive = isLeafActive,
                        timeSec = timeSec,
                        alpha = if (isLeafActive) 1f else 0.7f,
                        seed = 5.0f + i * 1.7f,
                        particleDensity = 14,
                        grow = tier2Grow,
                    )
                }
            }
        }

        // Hàng 3 cụm (chỉ nở ra SAU KHI wobble tầng 1 chạm 100%)
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = hPad, end = hPad, top = clusterTop),
            horizontalArrangement = Arrangement.spacedBy(gap),
        ) {
            clusters.forEach { cluster ->
                val isLit = selectedCluster == null || selectedCluster == cluster.id
                val isSelected = selectedCluster == cluster.id
                val targetAlpha by animateFloatAsState(
                    targetValue = if (isLit) 1f else 0.35f,
                    animationSpec = tween(220),
                    label = "clusterAlpha_${cluster.id}",
                )
                val renderAlpha = targetAlpha * tier1Bloom
                Box(
                    Modifier
                        .weight(1f)
                        .height(clusterHeight)
                        .graphicsLayer {
                            alpha = renderAlpha
                            val sc = 0.88f + 0.12f * tier1Bloom
                            scaleX = sc
                            scaleY = sc
                        }
                        .background(
                            if (isSelected) JC.ChipOn else JC.Card,
                            RoundedCornerShape(14.dp),
                        )
                        .border(
                            width = if (isSelected) 1.2.dp else 1.dp,
                            color = (if (isLit) JC.Blue else JC.Line).copy(alpha = if (isSelected) 0.9f else 0.55f),
                            shape = RoundedCornerShape(14.dp),
                        )
                        .clickable(enabled = tier1Bloom > 0.6f) { onSelectCluster(cluster.id) }
                        .padding(horizontal = 6.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = cluster.title,
                        color = JC.TextMain,
                        fontFamily = FontFamily.Monospace,
                        fontSize = if (activeTab != null) 10.sp else 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 1.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        // Hàng 3 nhánh con (chỉ nở ra SAU KHI wobble tầng 2 chạm 100%)
        if (activeCluster != null) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(start = hPad, end = hPad, top = leavesTop),
                horizontalArrangement = Arrangement.spacedBy(gap),
            ) {
                activeCluster.leaves.forEach { leaf ->
                    val isLeafActive = activeTab == null || leaf.tabIndex == activeTab
                    val isSelectedLeaf = leaf.tabIndex == activeTab
                    val targetWeight = when {
                        activeTab == null -> 1f
                        isSelectedLeaf -> 1.9f
                        else -> 0.55f
                    }
                    val animWeight by animateFloatAsState(
                        targetValue = targetWeight,
                        animationSpec = tween(240),
                        label = "leafWeight_${leaf.tabIndex}",
                    )
                    val targetLeafAlpha by animateFloatAsState(
                        targetValue = if (isLeafActive) 1f else 0.35f,
                        animationSpec = tween(220),
                        label = "leafAlpha_${leaf.tabIndex}",
                    )
                    val renderLeafAlpha = targetLeafAlpha * tier2Bloom
                    Row(
                        Modifier
                            .weight(animWeight)
                            .height(leafHeight)
                            .graphicsLayer {
                                alpha = renderLeafAlpha
                                val sc = 0.86f + 0.14f * tier2Bloom
                                scaleX = sc
                                scaleY = sc
                            }
                            .background(
                                if (isSelectedLeaf) JC.ChipOn else JC.Card,
                                RoundedCornerShape(12.dp),
                            )
                            .border(
                                width = if (isSelectedLeaf) 1.2.dp else 1.dp,
                                color = (if (isLeafActive) JC.Blue else JC.Line).copy(alpha = if (isSelectedLeaf) 0.9f else 0.5f),
                                shape = RoundedCornerShape(12.dp),
                            )
                            .clickable(enabled = tier2Bloom > 0.6f) { onSelectLeaf(activeCluster.id, leaf.tabIndex) }
                            .padding(horizontal = if (isSelectedLeaf || activeTab == null) 8.dp else 4.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (isSelectedLeaf) {
                            Box(
                                Modifier
                                    .size(5.dp)
                                    .background(JC.Blue, CircleShape),
                            )
                            Spacer(Modifier.width(5.dp))
                        }
                        Text(
                            text = leaf.label,
                            color = if (isLeafActive) JC.TextMain else JC.IconDim,
                            fontSize = if (activeTab == null) 12.sp else if (isSelectedLeaf) 12.sp else 9.5.sp,
                            fontWeight = if (isSelectedLeaf || activeTab == null) FontWeight.Medium else FontWeight.Normal,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (leaf.count != null && (activeTab == null || isSelectedLeaf)) {
                            Text(
                                text = " ${leaf.count}",
                                color = JC.BlueLight,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 10.sp,
                            )
                        }
                    }
                }
            }
        }
    }
}

private enum class AddWorkItemType { TODO, NOTE, REMINDER }

@Composable
private fun WorkSectionHeader(title: String, onAdd: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 4.dp, end = 4.dp, top = 14.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            title,
            color = JC.TextDim,
            fontFamily = FontFamily.Monospace,
            fontSize = 11.sp,
            letterSpacing = 2.sp,
            modifier = Modifier.weight(1f)
        )
        Row(
            modifier = Modifier
                .background(JC.ChipOff, RoundedCornerShape(8.dp))
                .border(1.dp, JC.Line, RoundedCornerShape(8.dp))
                .clickable(onClick = onAdd)
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Filled.Add, contentDescription = "Thêm", tint = JC.BlueLight, modifier = Modifier.size(14.dp))
            Spacer(Modifier.width(3.dp))
            Text("Thêm", color = JC.BlueLight, fontSize = 11.sp, fontWeight = FontWeight.Medium)
        }
    }
}

@Composable
private fun TasksTab(ui: HomeUiState, actions: HomeActions) {
    val context = LocalContext.current
    var noteToExport by remember { mutableStateOf<NoteEntity?>(null) }
    var addDialogType by remember { mutableStateOf<AddWorkItemType?>(null) }

    val createDocLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/plain")
    ) { uri: Uri? ->
        val targetNote = noteToExport
        if (uri != null && targetNote != null) {
            actions.onSaveNoteToUri(targetNote, uri) { success ->
                val msg = if (success) "Đã lưu file thành công" else "Lưu file thất bại"
                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
            }
        }
        noteToExport = null
    }

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item { WorkSectionHeader("VIỆC CẦN LÀM") { addDialogType = AddWorkItemType.TODO } }
        if (ui.todos.isEmpty()) item { EmptyTaskMessage("Chưa có việc cần làm") }
        items(ui.todos, key = { "todo-${it.id}" }) { todo -> TodoTaskRow(todo, actions) }

        item { WorkSectionHeader("GHI CHÚ") { addDialogType = AddWorkItemType.NOTE } }
        if (ui.notes.isEmpty()) item { EmptyTaskMessage("Chưa có ghi chú") }
        items(ui.notes, key = { "note-${it.id}" }) { note ->
            NoteTaskRow(
                note = note,
                onExport = { target ->
                    noteToExport = target
                    val sanitizedTitle = target.title.ifBlank { "Ghi_chu" }
                        .replace(Regex("""[^\w\s\-]"""), "_")
                        .replace(Regex("""\s+"""), "_")
                    createDocLauncher.launch("$sanitizedTitle.txt")
                },
                onDelete = { actions.onDeleteNote(note.id) }
            )
        }

        item { WorkSectionHeader("NHẮC NHỞ") { addDialogType = AddWorkItemType.REMINDER } }
        if (ui.reminders.isEmpty()) item { EmptyTaskMessage("Chưa có lời nhắc") }
        items(ui.reminders, key = { "reminder-${it.id}" }) { reminder ->
            ReminderTaskRow(
                reminder = reminder,
                onComplete = { actions.onCompleteReminder(reminder.id) },
                onDelete = { actions.onDeleteReminder(reminder.id) }
            )
        }
    }

    addDialogType?.let { type ->
        var inputTitle by remember(type) { mutableStateOf("") }
        var inputContent by remember(type) { mutableStateOf("") }
        var minutesAhead by remember(type) { mutableStateOf("60") }

        val dialogTitle = when (type) {
            AddWorkItemType.TODO -> "Thêm việc cần làm"
            AddWorkItemType.NOTE -> "Thêm ghi chú"
            AddWorkItemType.REMINDER -> "Thêm nhắc nhở"
        }

        androidx.compose.material3.AlertDialog(
            onDismissRequest = { addDialogType = null },
            containerColor = JC.Card,
            title = { Text(dialogTitle, color = JC.TextMain, fontSize = 16.sp, fontWeight = FontWeight.SemiBold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = inputTitle,
                        onValueChange = { inputTitle = it },
                        label = {
                            Text(
                                when (type) {
                                    AddWorkItemType.TODO -> "Nội dung việc cần làm"
                                    AddWorkItemType.NOTE -> "Tiêu đề"
                                    AddWorkItemType.REMINDER -> "Nội dung nhắc nhở"
                                }
                            )
                        },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (type == AddWorkItemType.NOTE) {
                        OutlinedTextField(
                            value = inputContent,
                            onValueChange = { inputContent = it },
                            label = { Text("Nội dung ghi chú") },
                            minLines = 2,
                            maxLines = 5,
                            modifier = Modifier.fillMaxWidth()
                        )
                    } else if (type == AddWorkItemType.REMINDER) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            listOf("15" to "+15p", "60" to "+1h", "180" to "+3h", "1440" to "+1 ngày").forEach { (mins, label) ->
                                val selected = minutesAhead == mins
                                Text(
                                    label,
                                    color = if (selected) JC.TextMain else JC.IconDim,
                                    fontSize = 11.sp,
                                    modifier = Modifier
                                        .weight(1f)
                                        .background(if (selected) JC.ChipOn else JC.ChipOff, RoundedCornerShape(8.dp))
                                        .border(1.dp, if (selected) JC.Blue else JC.Line, RoundedCornerShape(8.dp))
                                        .clickable { minutesAhead = mins }
                                        .padding(vertical = 8.dp),
                                    textAlign = androidx.compose.ui.text.style.TextAlign.Center
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                androidx.compose.material3.TextButton(
                    onClick = {
                        when (type) {
                            AddWorkItemType.TODO -> if (inputTitle.isNotBlank()) actions.onAddTodo(inputTitle)
                            AddWorkItemType.NOTE -> if (inputTitle.isNotBlank() || inputContent.isNotBlank()) {
                                actions.onAddNote(inputTitle, inputContent)
                            }
                            AddWorkItemType.REMINDER -> if (inputTitle.isNotBlank()) {
                                val mins = minutesAhead.toLongOrNull() ?: 60L
                                val target = System.currentTimeMillis() + mins * 60_000L
                                actions.onAddReminder(inputTitle, target, isAlarm = false)
                            }
                        }
                        addDialogType = null
                    }
                ) {
                    Text("Lưu", color = JC.BlueLight, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(onClick = { addDialogType = null }) {
                    Text("Hủy", color = JC.TextDim)
                }
            }
        )
    }
}

@Composable
private fun EmptyTaskMessage(text: String) {
    Text(text, color = JC.TextDim, fontSize = 13.sp, modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp))
}

@Composable
private fun TodoTaskRow(todo: TodoEntity, actions: HomeActions) {
    Row(
        Modifier.fillMaxWidth().background(JC.Card, RoundedCornerShape(12.dp)).padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = todo.isCompleted, onCheckedChange = { checked -> if (checked) actions.onCompleteTodo(todo.id) })
        Text(todo.title, color = if (todo.isCompleted) JC.TextDim else JC.TextBody, fontSize = 14.sp, modifier = Modifier.weight(1f))
        IconButton(onClick = { actions.onDeleteTodo(todo.id) }) { Icon(Icons.Filled.Delete, contentDescription = "Xóa việc", tint = JC.IconDim) }
    }
}

@Composable
private fun NoteTaskRow(note: NoteEntity, onExport: (NoteEntity) -> Unit, onDelete: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().background(JC.Card, RoundedCornerShape(12.dp)).padding(start = 12.dp, top = 10.dp, end = 4.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(note.title, color = JC.TextMain, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            if (note.content.isNotBlank()) {
                Text(note.content, color = JC.TextBody, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp))
            }
        }
        IconButton(onClick = { onExport(note) }) {
            Icon(Icons.Filled.Share, contentDescription = "Xuất ghi chú", tint = JC.IconDim)
        }
        IconButton(onClick = onDelete) {
            Icon(Icons.Filled.Delete, contentDescription = "Xóa ghi chú", tint = JC.IconDim)
        }
    }
}

@Composable
private fun ReminderTaskRow(reminder: ReminderEntity, onComplete: () -> Unit, onDelete: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().background(JC.Card, RoundedCornerShape(12.dp)).padding(start = 6.dp, top = 8.dp, end = 4.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Checkbox(
            checked = reminder.isCompleted,
            onCheckedChange = { checked -> if (checked) onComplete() }
        )
        Column(Modifier.weight(1f)) {
            Text(
                SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault()).format(reminder.targetEpochMillis),
                color = if (reminder.isCompleted) JC.TextDim else JC.BlueLight,
                fontSize = 12.sp,
                fontFamily = FontFamily.Monospace
            )
            Text(
                reminder.title,
                color = if (reminder.isCompleted) JC.TextDim else JC.TextBody,
                fontSize = 14.sp,
                modifier = Modifier.padding(top = 2.dp)
            )
        }
        IconButton(onClick = onDelete) {
            Icon(Icons.Filled.Delete, contentDescription = "Xóa nhắc nhở", tint = JC.IconDim)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ConversationsTab(ui: HomeUiState, actions: HomeActions, onResumed: () -> Unit) {
    var sheetFor by remember { mutableStateOf<SessionSummary?>(null) }
    val now = System.currentTimeMillis()
    val today = startOfDay(now)
    val groups = remember(ui.sessions) {
        ui.sessions.groupBy {
            val d = startOfDay(it.lastAt)
            when { d == today -> "HÔM NAY"; d == today - DAY -> "HÔM QUA"; else -> "TRƯỚC ĐÓ" }
        }.toList().sortedBy { listOf("HÔM NAY", "HÔM QUA", "TRƯỚC ĐÓ").indexOf(it.first) }
    }
    Box(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 96.dp)) {
            item { SearchField(ui.searchQuery, actions::onSearch) }
            if (ui.quickCalls.isNotEmpty() && ui.searchQuery.isBlank()) item { QuickCallsCard(ui.quickCalls) }
            if (ui.sessions.isEmpty()) item {
                Text(
                    if (ui.searchQuery.isBlank()) "Chưa có đoạn chat nào" else "Không tìm thấy",
                    color = JC.TextDim, fontSize = 14.sp, modifier = Modifier.fillMaxWidth().padding(32.dp),
                )
            }
            groups.forEach { (label, list) ->
                item(key = "h_$label") { SectionLabel(label) }
                items(list, key = { it.id }) { s ->
                    SessionRow(
                        s, now,
                        Modifier.combinedClickable(onClick = { actions.onOpenPreview(s.id) }, onLongClick = { sheetFor = s }),
                    )
                }
            }
        }
        // Nút Đoạn mới
        Row(
            Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 20.dp, bottom = 28.dp)
                .height(52.dp)
                .background(JC.Blue, RoundedCornerShape(26.dp))
                .clickable { actions.onNewSession(); onResumed() }
                .padding(start = 16.dp, end = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Filled.Add, contentDescription = null, tint = JC.OnBlue)
            Spacer(Modifier.width(8.dp))
            Text("Đoạn mới", color = JC.OnBlue, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        }
        sheetFor?.let { s ->
            SessionActionsSheet(
                s,
                onDismiss = { sheetFor = null },
                onRename = { actions.onRenameSession(s.id, it); sheetFor = null },
                onDelete = { actions.onDeleteSession(s.id); sheetFor = null },
            )
        }
    }
}

@Composable
private fun SearchField(query: String, onQuery: (String) -> Unit) {
    Row(
        Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp).fillMaxWidth().height(44.dp)
            .border(1.dp, JC.Line, RoundedCornerShape(22.dp)).padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Filled.Search, contentDescription = null, tint = JC.TextDim, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(10.dp))
        Box(Modifier.weight(1f)) {
            if (query.isEmpty()) Text("Tìm trong các đoạn chat", color = JC.TextDim, fontSize = 14.sp)
            BasicTextField(
                value = query, onValueChange = onQuery, singleLine = true,
                textStyle = TextStyle(color = JC.TextMain, fontSize = 14.sp),
                cursorBrush = SolidColor(JC.Blue), modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

private fun stripGreetingPrefix(text: String): String =
    text.trimStart().replace(Regex("^(Thưa ngài|Dạ thưa ngài|Dạ)[,:]\\s*", RegexOption.IGNORE_CASE), "")

@Composable
private fun QuickCallsCard(list: List<QuickCall>) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    var selectedCall by remember { mutableStateOf<QuickCall?>(null) }
    val visibleList = if (expanded) list.take(5) else list.take(2)

    Column(
        Modifier
            .padding(start = 16.dp, end = 16.dp, top = 14.dp)
            .fillMaxWidth()
            .background(JC.Card, RoundedCornerShape(16.dp))
            .border(1.dp, JC.CardBorder, RoundedCornerShape(16.dp))
            .padding(bottom = 8.dp),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .clickable { if (list.size > 2) expanded = !expanded }
                .padding(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Filled.Bolt, contentDescription = null, tint = JC.BlueLight, modifier = Modifier.size(14.dp))
            Spacer(Modifier.width(6.dp))
            Text(
                "GỌI NHANH (${list.size})",
                color = JC.BlueLight,
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp,
                letterSpacing = 1.6.sp,
                modifier = Modifier.weight(1f),
            )
            Text(
                if (list.size > 2) (if (expanded) "thu gọn ▴" else "xem thêm ▾") else "tự xóa 24h",
                color = JC.TextDim,
                fontFamily = FontFamily.Monospace,
                fontSize = 10.sp,
            )
        }
        visibleList.forEachIndexed { idx, q ->
            if (idx > 0) {
                Box(Modifier.fillMaxWidth().padding(horizontal = 14.dp).height(1.dp).background(JC.Divider))
            }
            Column(
                Modifier
                    .fillMaxWidth()
                    .clickable { selectedCall = q }
                    .padding(horizontal = 14.dp, vertical = 9.dp),
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        q.question,
                        color = JC.TextMain,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(shortTime(q.at), color = JC.TextDim, fontFamily = FontFamily.Monospace, fontSize = 11.sp)
                }
                Text(
                    stripGreetingPrefix(q.answer),
                    color = JC.IconDim,
                    fontSize = 12.5.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    lineHeight = 17.sp,
                    modifier = Modifier.padding(top = 3.dp),
                )
            }
        }
    }

    selectedCall?.let { q ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { selectedCall = null },
            containerColor = JC.Card,
            title = { Text(q.question, color = JC.TextMain, fontSize = 16.sp, fontWeight = FontWeight.SemiBold) },
            text = { Text(q.answer, color = JC.TextBody, fontSize = 14.sp, lineHeight = 20.sp) },
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = { selectedCall = null }) {
                    Text("Đóng", color = JC.BlueLight)
                }
            },
        )
    }
}

/** Biểu tượng đoạn chat: vòng nhỏ có các hạt, nhiều tin thì nhiều hạt. */
@Composable
private fun SessionGlyph(count: Int, live: Boolean) {
    val k = (count / 2).coerceIn(2, 8)
    Box(
        Modifier.size(36.dp)
            .background(if (live) Color(0xFF0A1E36) else Color.Transparent, CircleShape)
            .border(1.dp, if (live) JC.BorderOn else JC.Line, CircleShape),
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val c = Offset(size.width / 2, size.height / 2); val r = size.width * 11f / 36f; val u = size.width / 36f
            for (i in 0 until k) {
                val a = -PI / 2 + i * 2 * PI / k; val f = i / max(1f, k - 1f)
                drawCircle(JC.Blue.copy(alpha = 0.35f + 0.6f * f), (1.3f + 1.2f * f) * u, c + Offset((cos(a) * r).toFloat(), (sin(a) * r).toFloat()))
            }
            drawCircle(if (live) JC.Blue else JC.BorderOn, 4 * u, c, style = Stroke(1.2f * u))
        }
    }
}

@Composable
private fun SessionRow(s: SessionSummary, now: Long, modifier: Modifier) {
    Row(modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp)) {
        SessionGlyph(s.messageCount, s.isCurrent)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(s.title, color = JC.TextMain, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (s.preview.isNotBlank()) {
                Text(s.preview, color = JC.IconDim, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 3.dp))
            }
            Row(Modifier.padding(top = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("${shortTime(s.lastAt, now)} · ${s.messageCount} tin", color = JC.TextDim, fontFamily = FontFamily.Monospace, fontSize = 11.sp)
                val daysLeft = ((s.expiresAt - now) / DAY).toInt()
                when {
                    s.isCurrent -> Badge("ĐANG CHAT", JC.Blue, JC.ChipOn, JC.BorderOn)
                    daysLeft in 0..7 -> Badge("còn ${max(1, daysLeft)} ngày", JC.Amber, JC.Amber.copy(alpha = 0.10f), null)
                }
            }
        }
    }
}

@Composable
private fun Badge(text: String, fg: Color, bg: Color, border: Color?) {
    Spacer(Modifier.width(8.dp))
    Text(
        text, color = fg, fontFamily = FontFamily.Monospace, fontSize = 10.sp, letterSpacing = 1.sp,
        modifier = Modifier.background(bg, RoundedCornerShape(6.dp))
            .then(if (border != null) Modifier.border(1.dp, border, RoundedCornerShape(6.dp)) else Modifier)
            .padding(horizontal = 6.dp, vertical = 2.dp),
    )
}

/** Xem trước một đoạn chat, nút "Tiếp tục đoạn này" (F3). */
@Composable
private fun SessionPreviewView(
    p: SessionPreview,
    onBack: () -> Unit,
    onResume: () -> Unit,
    onRename: (String) -> Unit,
    onDelete: () -> Unit,
) {
    var sheet by remember { mutableStateOf(false) }
    val s = p.session
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Quay lại", tint = JC.BlueLight) }
                Spacer(Modifier.weight(1f))
                IconButton(onClick = { sheet = true }) { Icon(Icons.Filled.Edit, contentDescription = "Đổi tên hoặc xóa", tint = JC.IconDim) }
            }
            Column(Modifier.padding(horizontal = 20.dp)) {
                Text(s.title, color = JC.TextMain, fontSize = 22.sp, fontWeight = FontWeight.SemiBold, lineHeight = 29.sp)
                Text(
                    "${shortTime(s.lastAt)} · ${s.messageCount} tin · tự xóa ${dm.format(s.expiresAt)}",
                    color = JC.TextDim, fontFamily = FontFamily.Monospace, fontSize = 11.sp, modifier = Modifier.padding(top = 8.dp),
                )
            }
            LazyColumn(
                Modifier.weight(1f).fillMaxWidth().padding(horizontal = 16.dp),
                reverseLayout = true,
                contentPadding = PaddingValues(top = 12.dp, bottom = 140.dp),
            ) {
                items(p.messages.asReversed(), key = { it.id }) { ChatBubbleStatic(it) }
            }
        }
        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                .background(Brush.verticalGradient(0f to JC.Bg.copy(alpha = 0f), 0.38f to JC.Bg))
                .padding(start = 20.dp, end = 20.dp, top = 40.dp, bottom = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            PrimaryButton("Tiếp tục đoạn này", onResume, icon = { Icon(Icons.Filled.Mic, contentDescription = null, tint = JC.OnBlue) })
            Text(
                "Đoạn này sẽ ra màn hình chính, JARVIS nhớ nội dung đã nói",
                color = JC.TextDim, fontSize = 12.sp, modifier = Modifier.padding(top = 12.dp),
            )
        }
        if (sheet) SessionActionsSheet(s, onDismiss = { sheet = false }, onRename = { onRename(it); sheet = false }, onDelete = { sheet = false; onDelete() })
    }
}

/** Bảng nhấn giữ: đổi tên / xóa (F5). */
@Composable
private fun SessionActionsSheet(s: SessionSummary, onDismiss: () -> Unit, onRename: (String) -> Unit, onDelete: () -> Unit) {
    var name by rememberSaveable(s.id) { mutableStateOf(s.title) }
    var confirmDelete by remember(s.id) { mutableStateOf(false) }
    Box(Modifier.fillMaxSize().background(Color(0xB8010409)).clickable(onClick = onDismiss)) {
        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                .background(JC.Card, RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
                .border(1.dp, JC.Line, RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
                .imePadding()
                .padding(start = 20.dp, end = 20.dp, top = 10.dp, bottom = 28.dp),
        ) {
            Box(Modifier.align(Alignment.CenterHorizontally).size(40.dp, 4.dp).background(JC.Line, RoundedCornerShape(2.dp)))
            Spacer(Modifier.height(16.dp))
            Text("ĐỔI TÊN", color = JC.TextDim, fontFamily = FontFamily.Monospace, fontSize = 10.sp, letterSpacing = 2.sp)
            OutlinedTextField(
                value = name, onValueChange = { name = it }, singleLine = true,
                shape = RoundedCornerShape(14.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = JC.Blue, unfocusedBorderColor = JC.Line,
                    focusedTextColor = JC.TextMain, unfocusedTextColor = JC.TextMain, cursorColor = JC.Blue,
                ),
                modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
            )
            Text("Tên do JARVIS tự đặt từ nội dung, có thể sửa", color = JC.TextDim, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp))
            Row(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlineAction("Hủy", Modifier.weight(1f), onDismiss)
                Box(
                    Modifier.weight(1f).height(48.dp).background(JC.Blue, RoundedCornerShape(14.dp))
                        .clickable { name.trim().takeIf { it.isNotEmpty() }?.let(onRename) },
                    contentAlignment = Alignment.Center,
                ) { Text("Lưu tên", color = JC.OnBlue, fontSize = 14.sp, fontWeight = FontWeight.SemiBold) }
            }
            Box(Modifier.fillMaxWidth().padding(top = 20.dp, bottom = 6.dp).height(1.dp).background(JC.CardBorder))
            Row(
                Modifier.fillMaxWidth().height(48.dp).clickable { if (confirmDelete) onDelete() else confirmDelete = true },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Filled.Delete, contentDescription = null, tint = JC.Red, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(10.dp))
                Text(if (confirmDelete) "Chạm lần nữa để xóa" else "Xóa đoạn chat", color = JC.Red, fontSize = 15.sp, modifier = Modifier.weight(1f))
                Text("tự xóa ${dm.format(s.expiresAt)}", color = JC.TextDim, fontFamily = FontFamily.Monospace, fontSize = 11.sp)
            }
        }
    }
}

@Composable
internal fun OutlineAction(text: String, modifier: Modifier, onClick: () -> Unit, icon: (@Composable () -> Unit)? = null, color: Color = JC.BlueLight, enabled: Boolean = true) {
    Row(
        modifier.height(48.dp).border(1.dp, JC.Line, RoundedCornerShape(14.dp)).clickable(enabled = enabled, onClick = onClick),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) { icon(); Spacer(Modifier.width(8.dp)) }
        Text(text, color = color, fontSize = 14.sp, fontWeight = FontWeight.Medium)
    }
}

/** Tab Hệ thống (F4): thu gọn theo accordion (chỉ giữ Gemini summary + Dừng khẩn cấp luôn hiện). */
@Composable
private fun SystemTab(ui: HomeUiState, actions: HomeActions) {
    val context = LocalContext.current
    var isProcessing by remember { mutableStateOf(false) }
    var openAccordion by rememberSaveable { mutableStateOf("") }

    fun runProcessingAction(action: ((() -> Unit) -> Unit)) {
        if (isProcessing) return
        isProcessing = true
        action { isProcessing = false }
    }

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        ui.usage?.let { u ->
            item(key = "gemini_usage") {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .background(JC.Card, RoundedCornerShape(14.dp))
                        .border(1.dp, JC.CardBorder, RoundedCornerShape(14.dp))
                        .padding(14.dp),
                ) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "GEMINI HÔM NAY",
                            color = JC.TextDim,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.sp,
                            letterSpacing = 1.6.sp,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            String.format(Locale.US, "%.1fs TB", u.avgLatencyMs / 1000f),
                            color = if (u.avgLatencyMs > 5000) JC.Amber else JC.Green,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.sp,
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("${u.callsToday}/${u.dailyLimit}", color = JC.TextMain, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                            Text("lượt", color = JC.TextDim, fontSize = 10.sp)
                        }
                        Box(Modifier.width(1.dp).height(28.dp).background(JC.Divider))
                        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(String.format(Locale.US, "$%.4f", u.costUsd), color = JC.TextMain, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                            Text("chi phí", color = JC.TextDim, fontSize = 10.sp)
                        }
                        Box(Modifier.width(1.dp).height(28.dp).background(JC.Divider))
                        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                "${u.lastLatencyMs}ms",
                                color = if (u.lastLatencyMs > 3000) JC.Amber else JC.Green,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text("gần nhất", color = JC.TextDim, fontSize = 10.sp)
                        }
                    }
                    val frac = if (u.dailyLimit > 0) min(1f, u.callsToday / u.dailyLimit.toFloat()) else 0f
                    Box(Modifier.padding(top = 12.dp).fillMaxWidth().height(4.dp).background(JC.Divider, RoundedCornerShape(2.dp))) {
                        Box(Modifier.fillMaxWidth(max(0.02f, frac)).height(4.dp).background(JC.Blue, RoundedCornerShape(2.dp)))
                    }
                }
            }
        }

        item(key = "emergency_stop") {
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(46.dp)
                    .background(JC.Red.copy(alpha = 0.08f), RoundedCornerShape(12.dp))
                    .border(1.dp, JC.Red.copy(alpha = 0.55f), RoundedCornerShape(12.dp))
                    .clickable(onClick = actions::onEmergencyStop),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Filled.Warning, contentDescription = null, tint = JC.Red, modifier = Modifier.size(17.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    "DỪNG KHẨN CẤP",
                    color = JC.Red,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 1.2.sp,
                )
            }
        }

        if (ui.pendingApprovals.isNotEmpty()) {
            item(key = "approvals_card_header") {
                SectionLabel("CHỜ PHÊ DUYỆT (${ui.pendingApprovals.size})")
            }
            items(ui.pendingApprovals, key = { it.id }) { item ->
                Column(
                    Modifier
                        .fillMaxWidth()
                        .background(JC.Card, RoundedCornerShape(14.dp))
                        .border(1.dp, JC.Amber.copy(alpha = 0.5f), RoundedCornerShape(14.dp))
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                ) {
                    Text(item.toolName, color = JC.TextMain, fontFamily = FontFamily.Monospace, fontSize = 12.5.sp, fontWeight = FontWeight.Medium)
                    if (item.details.isNotBlank()) {
                        Text(formatApprovalMessage(item.toolName, item.details), color = JC.IconDim, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
                    }
                    Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlineAction("Từ chối", Modifier.weight(1f), {
                            runProcessingAction { onComplete -> actions.onRejectAction(item.id, onComplete) }
                        }, color = JC.Red, enabled = !isProcessing)
                        Box(
                            Modifier
                                .weight(1f)
                                .height(48.dp)
                                .background(JC.Blue, RoundedCornerShape(12.dp))
                                .clickable(enabled = !isProcessing) {
                                    runProcessingAction { onComplete -> actions.onApproveAction(item.id, onComplete) }
                                },
                            contentAlignment = Alignment.Center,
                        ) { Text("Duyệt", color = JC.OnBlue, fontSize = 14.sp, fontWeight = FontWeight.SemiBold) }
                    }
                }
            }
        }

        // Accordion 1: Bảo trì & Sao lưu
        item(key = "acc_maintenance") {
            val expanded = openAccordion == "maintenance"
            Column(
                Modifier
                    .fillMaxWidth()
                    .background(JC.Card, RoundedCornerShape(12.dp))
                    .border(1.dp, if (expanded) JC.Line else JC.CardBorder, RoundedCornerShape(12.dp)),
            ) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable { openAccordion = if (expanded) "" else "maintenance" }
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "BẢO TRÌ & SAO LƯU",
                        color = JC.BlueLight,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.5.sp,
                        letterSpacing = 1.3.sp,
                        modifier = Modifier.weight(1f),
                    )
                    Icon(
                        if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                        contentDescription = null,
                        tint = JC.IconDim,
                        modifier = Modifier.size(18.dp),
                    )
                }
                AnimatedVisibility(visible = expanded, enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
                    Column(
                        Modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        RowDivider()
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlineAction("Xuất sao lưu", Modifier.weight(1f), { runProcessingAction(actions::onExportBackup) }, { Icon(Icons.Filled.Upload, null, tint = JC.BlueLight, modifier = Modifier.size(16.dp)) }, enabled = !isProcessing)
                            OutlineAction("Khôi phục", Modifier.weight(1f), { runProcessingAction(actions::onRestoreBackup) }, { Icon(Icons.Filled.Download, null, tint = JC.BlueLight, modifier = Modifier.size(16.dp)) }, enabled = !isProcessing)
                        }
                        OutlineAction(
                            "Chạy dọn dẹp ngay",
                            Modifier.fillMaxWidth(),
                            {
                                actions.onRunCleanupNow()
                                Toast.makeText(context, "Đã kích hoạt dọn dẹp dữ liệu", Toast.LENGTH_SHORT).show()
                            },
                            { Icon(Icons.Filled.Delete, null, tint = JC.BlueLight, modifier = Modifier.size(16.dp)) },
                            enabled = !isProcessing,
                        )
                    }
                }
            }
        }

        // Accordion 2: Nhật ký lệnh
        item(key = "acc_tool_logs") {
            val expanded = openAccordion == "logs"
            Column(
                Modifier
                    .fillMaxWidth()
                    .background(JC.Card, RoundedCornerShape(12.dp))
                    .border(1.dp, if (expanded) JC.Line else JC.CardBorder, RoundedCornerShape(12.dp)),
            ) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable { openAccordion = if (expanded) "" else "logs" }
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "NHẬT KÝ LỆNH · ${ui.toolLogCount24h}/24H",
                        color = JC.BlueLight,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.5.sp,
                        letterSpacing = 1.3.sp,
                        modifier = Modifier.weight(1f),
                    )
                    Icon(
                        if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                        contentDescription = null,
                        tint = JC.IconDim,
                        modifier = Modifier.size(18.dp),
                    )
                }
                AnimatedVisibility(visible = expanded, enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
                    Column(
                        Modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        RowDivider()
                        if (ui.toolLogs.isEmpty()) {
                            Text("Chưa có lệnh nào", color = JC.TextDim, fontSize = 12.5.sp, modifier = Modifier.padding(vertical = 8.dp))
                        } else {
                            ui.toolLogs.take(30).forEach { l ->
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .background(JC.Bg, RoundedCornerShape(8.dp))
                                        .padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        Text(l.tool, color = JC.TextMain, fontFamily = FontFamily.Monospace, fontSize = 11.5.sp)
                                        if (l.detail.isNotBlank()) {
                                            Text(l.detail, color = JC.IconDim, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        }
                                    }
                                    val ok = l.decision.equals("ALLOWED", true)
                                    Text(
                                        l.decision,
                                        color = if (ok) JC.Green else JC.Red,
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 9.sp,
                                        modifier = Modifier
                                            .background((if (ok) JC.Green else JC.Red).copy(alpha = 0.10f), RoundedCornerShape(5.dp))
                                            .padding(horizontal = 5.dp, vertical = 2.dp),
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(shortTime(l.at), color = JC.TextDim, fontFamily = FontFamily.Monospace, fontSize = 9.5.sp)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Stat(value: String, label: String, size: Int, color: Color = JC.TextMain) {
    Column {
        Text(value, color = color, fontSize = size.sp, fontWeight = FontWeight.SemiBold)
        Text(label, color = JC.IconDim, fontSize = 13.sp, modifier = Modifier.padding(top = 2.dp))
    }
}
