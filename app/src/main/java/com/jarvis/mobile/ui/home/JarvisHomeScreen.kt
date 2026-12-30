package com.jarvis.mobile.ui.home

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import org.json.JSONObject
import androidx.activity.compose.BackHandler
import androidx.compose.ui.platform.LocalContext
import androidx.fragment.app.FragmentActivity
import com.jarvis.mobile.core.security.BiometricPromptHelper
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.AddComment
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Sensors
import androidx.compose.material.icons.filled.SensorsOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.TextButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import com.jarvis.mobile.R
import com.jarvis.mobile.BuildConfig
import com.jarvis.mobile.presentation.HomeViewModel
import androidx.compose.ui.unit.sp
import com.jarvis.mobile.domain.model.ChatMessage
import com.jarvis.mobile.domain.model.HomeActions
import com.jarvis.mobile.domain.model.HomeUiState
import com.jarvis.mobile.ui.components.OrbState
import com.jarvis.mobile.ui.components.VoiceOrb
import com.jarvis.mobile.voice.service.JarvisState
import com.jarvis.mobile.voice.tts.AndroidTextToSpeech
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.time.Duration.Companion.milliseconds

fun Context.findActivity(): Activity? {
    var ctx = this
    while (ctx is ContextWrapper) {
        if (ctx is Activity) return ctx
        ctx = ctx.baseContext
    }
    return null
}

/** 5 nút vệ tinh của menu vòng, theo thứ tự từ đỉnh, chiều kim đồng hồ. */
enum class HomePanel { Wake, NewChat, Log, Voice, Keyboard }

private data class Turn(val key: Long?, val user: String, val reply: String, val messages: List<ChatMessage>)
private data class Split(val orbit: List<ChatMessage>, val current: Turn)

private fun splitTurns(all: List<ChatMessage>): Split {
    if (all.isEmpty()) return Split(emptyList(), Turn(null, "", "", emptyList()))
    var start = all.indexOfLast { it.fromUser }
    if (start < 0) start = all.lastIndex
    val cur = all.subList(start, all.size).toList()
    return Split(
        orbit = all.subList(0, start).takeLast(MAX_ORBIT),
        current = Turn(cur.first().id, cur.firstOrNull { it.fromUser }?.text.orEmpty(), cur.lastOrNull { !it.fromUser }?.text.orEmpty(), cur),
    )
}

private fun backEase(x: Float, c: Float = 1.7f) = 1 + (c + 1) * (x - 1).pow(3) + c * (x - 1).pow(2)
private fun easeOut3(x: Float) = 1 - (1 - x).pow(3)

/**
 * Màn hình chính (thiết kế G1, G2, H1–H6, I1, J0–J4).
 * - Không có nút nào trên top bar: chỉ vòng hạt, nhãn trạng thái, phụ đề, hạt ký ức.
 * - Chạm vòng tròn: 5 nút trôi chậm ra quanh vòng, lõi thành nút mic. Đang SPEAKING thì chạm lần đầu = dừng nói.
 * - Chạm 1 nút: nút bay lên giữa phía trên, nội dung hiện bên dưới. Chạm lại nút đó hoặc Back: quay lại menu.
 * - Kéo xuống (menu đóng): hạt ký ức rơi thành bong bóng chat của đoạn hiện tại.
 * - Màu vòng hạt / nhãn / hạt JARVIS đổi theo trạng thái, chuyển mượt 0,4 s.
 * - Cảnh mở app chạy 1 lần khi mở app; chạm màn hình để bỏ qua.
 */
@Composable
fun JarvisHomeScreen(
    ui: HomeUiState,
    actions: HomeActions,
    isOwnerSessionActive: Boolean,
    enrollmentState: HomeViewModel.EnrollmentUiState,
    isOwnerVoiceEnrolled: Boolean,
    modifier: Modifier = Modifier,
    wizardState: EnrollmentWizardUiState = EnrollmentWizardUiState()
) {
    val orbState = ui.state.toOrbState()
    val tint by animateColorAsState(stateColor(orbState), tween(400), label = "stateTint")
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val density = LocalDensity.current

    // ---------- Cảnh mở app ----------
    val intro = remember { Animatable(if (IntroGate.played) INTRO_END else 0f) }
    LaunchedEffect(Unit) {
        if (!IntroGate.played) {
            intro.animateTo(INTRO_END, tween((INTRO_END * 1000).toInt(), easing = LinearEasing))
            IntroGate.played = true
        }
    }
    val ti = intro.value
    val introRunning = ti < INTRO_END
    val introText = remember { buildIntroText() }
    fun skipIntro() {
        if (!introRunning) return
        scope.launch {
            intro.snapTo(INTRO_END)
            IntroGate.played = true
        }
    }

    // ---------- Đồng hồ khung hình + hạt ký ức ----------
    val field = remember { MemoryField() }
    val anchors = remember { AnchorBook() }
    var frameNanos by remember { mutableLongStateOf(0L) }
    val startNanos = remember { System.nanoTime() }
    fun clock() = (frameNanos - startNanos).coerceAtLeast(0L) / 1e9f

    // ---------- Kéo xuống ----------
    val pull = remember { Animatable(0f) }
    val p = pull.value
    val ep = introSmooth(0f, 1f, p)
    fun settle(target: Float) {
        scope.launch { pull.animateTo(target, spring(dampingRatio = 0.9f, stiffness = Spring.StiffnessLow)) }
    }

    // ---------- Menu vòng + panel ----------
    var menuOpen by remember { mutableStateOf(false) }
    val menu = remember { Animatable(0f) }
    LaunchedEffect(menuOpen) {
        if (menuOpen) menu.animateTo(1f, tween(((1f - menu.value) * 1100).toInt().coerceAtLeast(1), easing = LinearEasing))
        else menu.animateTo(0f, tween((menu.value * 350).toInt().coerceAtLeast(1), easing = LinearEasing))
    }
    var panel by remember { mutableStateOf<HomePanel?>(null) }
    var shownPanel by remember { mutableStateOf<HomePanel?>(null) }
    var dismissedApprovalIds by remember { mutableStateOf(emptySet<Long>()) }
    val pan = remember { Animatable(0f) }
    LaunchedEffect(panel) {
        if (panel != null) {
            shownPanel = panel
            pan.animateTo(1f, tween(420, easing = FastOutSlowInEasing))
        } else {
            pan.animateTo(0f, tween(320, easing = FastOutSlowInEasing))
            shownPanel = null
        }
    }
    var menuPoke by remember { mutableIntStateOf(0) }
    LaunchedEffect(menuOpen, panel, menuPoke) {
        if (menuOpen && panel == null) { delay(10000.milliseconds); menuOpen = false }
    }
    fun closeAll() { panel = null; menuOpen = false }
    val mm = menu.value
    val mmE = introSmooth(0f, 1f, mm)
    val pe = introSmooth(0f, 1f, pan.value)
    // Tạm dừng loop vẽ hạt nền khi panel đang mở kín để tránh tốn GPU và giật/delay.
    val panelCoversHome = shownPanel != null && pan.value >= 0.99f
    LaunchedEffect(panelCoversHome) {
        if (panelCoversHome) return@LaunchedEffect
        var last = 0L
        while (true) withFrameNanos { now ->
            val dt = if (last == 0L) 0.016f else ((now - last) / 1e9f).coerceAtMost(0.05f)
            last = now
            field.step(dt)
            frameNanos = now
        }
    }

    BackHandler(enabled = ui.preview != null || panel != null || menuOpen || pull.targetValue > 0f) {
        when {
            ui.preview != null -> actions.onClosePreview()
            panel != null -> panel = null
            menuOpen -> menuOpen = false
            else -> settle(0f)
        }
    }

    // ---------- Phụ đề lượt hiện tại ----------
    val split = remember(ui.messages) { splitTurns(ui.messages) }
    var shownTurn by remember { mutableStateOf(split.current) }
    val captionFade = remember { Animatable(1f) }
    LaunchedEffect(split) {
        val changed = shownTurn.key != null && shownTurn.key != split.current.key
        field.sync(split.orbit, anchors.captionUser, anchors.captionReply, animate = changed && pull.value == 0f && !introRunning)
        if (changed) {
            captionFade.animateTo(0f, tween(300))
            shownTurn = split.current
            captionFade.animateTo(1f, tween(450))
        } else {
            shownTurn = split.current
            if (captionFade.value < 1f) captionFade.animateTo(1f, tween(300))
        }
    }

    fun onOrbTap() {
        if (introRunning) { skipIntro(); return }
        if (pull.value > 0.01f) return
        if (orbState == OrbState.Speaking && !menuOpen) { actions.onStopSpeaking(); return }
        menuOpen = !menuOpen
    }
    fun onSatellite(k: HomePanel) {
        menuPoke++
        panel = if (panel == k) null else k
    }

    fun LayoutCoordinates.centerInBox(): Offset =
        positionInRoot() + Offset(size.width / 2f, size.height / 2f) - anchors.origin

    val boxModifier = modifier
        .fillMaxSize()
        .background(JC.Bg)
        .systemBarsPadding()
        .onGloballyPositioned { anchors.origin = it.positionInRoot() }
        .pointerInput(Unit) {
            val range = 340.dp.toPx()
            var start = 0f
            var active = false
            detectVerticalDragGestures(
                onDragStart = { start = pull.value; active = !menuOpen && panel == null && intro.value >= INTRO_END },
                onDragEnd = {
                    if (active) {
                        val v = pull.value
                        settle(if (start < 0.5f) (if (v > 0.25f) 1f else 0f) else (if (v < 0.75f) 0f else 1f))
                    }
                },
                onDragCancel = { if (active) settle(if (start < 0.5f) 0f else 1f) },
                onVerticalDrag = { change, dy ->
                    if (!active) return@detectVerticalDragGestures
                    change.consume()
                    scope.launch { pull.snapTo((pull.value + dy / range).coerceIn(0f, 1f)) }
                }
            )
        }

    BoxWithConstraints(modifier = boxModifier) {
        val w = this.maxWidth
        val h = this.maxHeight
        val orbSize = minOf(340.dp, w - 40.dp, h * 0.42f)
        val cyClosed = h * 0.4265f
        val orbTop = cyClosed - orbSize / 2f
        val openOrb = 143.dp
        val cyOpen = 24.dp + openOrb / 2f
        val iS = if (introRunning) introOrbScale(ti) else 1f
        val iO = if (introRunning) introSmooth(0.3f, 1.6f, ti) else 1f
        val iP = if (introRunning) introSmooth(9.2f, 10.6f, ti) else 1f
        val iL = if (introRunning) introSmooth(9.3f, 10.7f, ti) else 1f
        val iC = if (introRunning) introSmooth(9.6f, 11.2f, ti) else 1f
        val s = lerpF(1f, openOrb / orbSize, ep) * lerpF(1f, 0.74f, mmE) * lerpF(1f, 0.6f, pe)
        val cy = lerp(cyClosed, cyOpen, ep)
        val captionTop = cyClosed + orbSize / 2f + 34.dp
        val listTop = cyOpen + openOrb / 2f + 32.dp
        val listHeight = (h - 24.dp - listTop).coerceAtLeast(0.dp)
        val wPx = with(density) { w.toPx() }
        val dp1 = density.density

        if (!introRunning && shownPanel == null) {
            OwnerSessionBadge(
                isActive = isOwnerSessionActive,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 8.dp, end = 12.dp)
                    .graphicsLayer { alpha = 1f - pe },
            )
        }

        // Quầng sáng nền trong cảnh mở
        if (introRunning) {
            val ga = introSmooth(0.3f, 1.6f, ti) * (1 - introSmooth(5.8f, 6.9f, ti))
            Canvas(Modifier.fillMaxSize().graphicsLayer { alpha = ga }) {
                val c = Offset(size.width / 2, cy.toPx())
                drawCircle(Brush.radialGradient(listOf(tint.copy(alpha = 0.20f), tint.copy(alpha = 0f)), center = c, radius = size.width * 0.75f), size.width * 0.75f, c)
            }
        }

        // Vòng hạt (ngừng compose/vẽ khi panel đã phủ kín để giải phóng GPU)
        if (!panelCoversHome) {
            Box(
                Modifier
                    .align(Alignment.TopCenter)
                    .offset(y = orbTop)
                    .size(orbSize)
                    .graphicsLayer {
                        val k = s * iS
                        scaleX = k; scaleY = k
                        translationY = (cy - cyClosed).toPx()
                        alpha = (1 - pe) * iO
                    }
                    .clickable(
                        enabled = !menuOpen && panel == null && p < 0.01f,
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClickLabel = "Mở menu",
                        onClick = ::onOrbTap,
                    ),
            ) {
                VoiceOrb(
                    level = ui.audioLevel, state = orbState, size = orbSize, tint = tint,
                    wobble = if (introRunning) introWobble(ti) else 1f,
                )
            }
        }

        // Nhãn trạng thái + chấm wake word
        Row(
            Modifier
                .align(Alignment.TopCenter)
                .offset(y = cy + orbSize * s / 2 - 6.dp)
                .graphicsLayer {
                    val k = lerpF(1f, 0.78f, ep)
                    scaleX = k; scaleY = k
                    transformOrigin = TransformOrigin(0.5f, 0f)
                    alpha = (1 - mmE) * (1 - pe) * iL
                },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(6.dp).background(if (ui.wake.enabled) tint else Color(0xFF22364D), CircleShape))
            Text(
                "  " + stateLabel(orbState), color = tint, fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Medium, fontSize = 15.sp, letterSpacing = 6.sp,
            )
        }

        // Phụ đề
        val errorText = (ui.state as? JarvisState.Error)?.message
        var lastErrorAutoRetryAt by remember { mutableLongStateOf(0L) }
        LaunchedEffect(ui.state) {
            if (ui.state is JarvisState.Error) {
                val now = System.currentTimeMillis()
                if (now - lastErrorAutoRetryAt > 10_000L) {
                    lastErrorAutoRetryAt = now
                    delay(2000.milliseconds)
                    actions.onMic()
                }
            }
        }
        val thinkingPrompt = (ui.state as? JarvisState.Thinking)?.prompt
        val userLine = ui.partialText.ifBlank { shownTurn.user }
        val rawReply = if (errorText != null) {
            "Vừa có lỗi: $errorText\nĐang tự bật lại mic…"
        } else if (thinkingPrompt?.isNotBlank() == true) thinkingPrompt
            else if (ui.partialText.isNotBlank()) ""
            else shownTurn.reply
        val replyLine = if (orbState == OrbState.Speaking || ui.state is JarvisState.Speaking) {
            AndroidTextToSpeech.stripMarkdown(rawReply)
        } else {
            rawReply
        }
        val listening = orbState == OrbState.Listening && ui.partialText.isNotBlank()
        Column(
            Modifier
                .fillMaxWidth()
                .offset(y = captionTop)
                .height((h - 40.dp - captionTop).coerceAtLeast(0.dp))
                .padding(horizontal = 32.dp)
                .graphicsLayer {
                    alpha = (1f - introSmooth(0f, 0.35f, p)) * captionFade.value * (1 - 0.75f * mmE) * (1 - introSmooth(0f, 0.5f, pan.value)) * iC
                    translationY = (30.dp * ep).toPx()
                },
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.Top),
        ) {
            Text(
                userLine, textAlign = TextAlign.Center, maxLines = 3,
                color = if (listening) Color(0xFFA9C4FF) else JC.TextDim,
                fontSize = if (listening) 20.sp else 14.sp,
                modifier = Modifier.onGloballyPositioned { anchors.captionUser = it.centerInBox() },
            )
            SelectionContainer {
                Text(
                    replyLine, textAlign = TextAlign.Center,
                    maxLines = if (replyLine.length > 300) 15 else 6,
                    overflow = TextOverflow.Ellipsis,
                    color = when {
                        errorText != null -> Color(0xFFFF8A8D)
                        orbState == OrbState.Thinking -> Color(0xFFB9A27A)
                        else -> JC.TextMain
                    },
                    fontSize = if (replyLine.length > 200) 14.sp else 21.sp,
                    lineHeight = if (replyLine.length > 200) 20.sp else 29.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.onGloballyPositioned { anchors.captionReply = it.centerInBox() },
                )
            }
        }

        // Danh sách chat khi kéo xuống
        val orbit = split.orbit
        val edge = with(density) { 14.dp.toPx() }
        val pullScroll = rememberScrollState()
        LaunchedEffect(p) {
            if (p < 0.05f && pullScroll.value != 0) pullScroll.scrollTo(0)
        }
        Column(
            Modifier
                .fillMaxWidth()
                .offset(y = listTop)
                .height(listHeight)
                .padding(horizontal = 16.dp)
                .clipToBounds()
                .then(
                    if (p > 0.95f) Modifier.verticalScroll(pullScroll, reverseScrolling = true)
                    else Modifier
                ),
            verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.Bottom),
        ) {
            orbit.forEachIndexed { i, m ->
                FlyingBubble(m, bubbleAlpha(i, orbit.size, p)) { c ->
                    val ctr = c.centerInBox()
                    val half = c.size.width / 2f - edge
                    anchors.bubbles[m.id] = Offset(if (m.fromUser) ctr.x + half else ctr.x - half, ctr.y)
                }
            }
            split.current.messages.forEach { m -> FlyingBubble(m, introSmooth(0.55f, 1f, p)) {} }
        }
        LaunchedEffect(orbit) { anchors.bubbles.keys.retainAll(orbit.mapTo(HashSet()) { it.id }) }

        // Hạt ký ức + lớp hiệu ứng cảnh mở
        Canvas(Modifier.fillMaxSize()) {
            val t = clock()
            val c = Offset(size.width / 2f, cy.toPx())
            if (introRunning) drawIntroScene(introText, ti, c.x, c.y, dp1, tint)
            val a = (1 - pe) * iP
            if (a > 0.01f) {
                drawContext.canvas.saveLayer(Rect(Offset.Zero, size), Paint().apply { alpha = a })
                drawMemoryParticles(field, anchors, t, pull.value, c, (orbSize * (165f / 340f) * s).toPx(), dp1, tint, JC.Pale)
                drawContext.canvas.restore()
            }
        }

        // Tiêu đề cảnh mở
        if (introRunning) {
            val head = 0.75f * introSmooth(3.6f, 4.4f, ti) * (1 - introSmooth(5.8f, 6.6f, ti))
            val sub = 0.9f * introSmooth(4.1f, 4.9f, ti) * (1 - introSmooth(5.8f, 6.6f, ti))
            Text(
                "JARVIS", color = JC.BlueLight, fontStyle = FontStyle.Italic, fontWeight = FontWeight.SemiBold,
                fontSize = 12.sp, letterSpacing = 5.sp, textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().offset(y = 36.dp).graphicsLayer { alpha = head },
            )
            Text(
                buildAnnotatedString {
                    listOf("J" to "UST ", "A" to " ", "R" to "ATHER ", "V" to "ERY ", "I" to "NTELLIGENT ", "S" to "YSTEM").forEach { (b, rest) ->
                        withStyle(SpanStyle(color = JC.BlueLight, fontWeight = FontWeight.Medium)) { append(b) }
                        append(rest)
                    }
                },
                color = JC.TextDim, fontFamily = FontFamily.Monospace, fontSize = 8.5.sp, letterSpacing = 2.4.sp,
                textAlign = TextAlign.Center, maxLines = 1,
                modifier = Modifier.fillMaxWidth().offset(y = 58.dp).graphicsLayer { alpha = sub },
            )
        }

        // Lớp chạm nền khi menu mở (chạm ra ngoài = đóng)
        if (menuOpen && panel == null) {
            Box(Modifier.fillMaxSize().clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { menuOpen = false })
        }

        // Nội dung panel
        shownPanel?.let { sp ->
            val logDocked = sp == HomePanel.Log && pan.value >= 0.99f
            Box(
                Modifier
                    .fillMaxSize()
                    // LogPanel đặt top = 76.dp (đúng đáy nút ( ↺ ) ở 48.dp + bán kính 28.dp)
                    // để sợi wobble nằm 100% trong khung, không bao giờ bị cắt khi alpha < 1f.
                    .padding(top = if (sp == HomePanel.Log) 76.dp else 96.dp)
                    .graphicsLayer {
                        if (sp == HomePanel.Log) {
                            alpha = 1f
                            translationY = 0f
                        } else {
                            alpha = introSmooth(0.35f, 1f, pan.value)
                            translationY = (36.dp * (1 - pe)).toPx()
                        }
                    },
            ) {
                when (sp) {
                    HomePanel.Wake -> WakePanel(ui.wake, actions::onWakeChange)
                    HomePanel.Voice -> VoicePanel(
                        s = ui.voice,
                        sttEngine = ui.sttEngine,
                        onChange = actions::onVoiceChange,
                        onSttEngineChange = actions::onSttEngineChange,
                        onVoiceProfileSelected = actions::onVoiceProfileSelected,
                        onAddVocabulary = actions::onAddVocabulary,
                        onDeleteOwnerVoice = actions::onDeleteOwnerVoice,
                        onCancelOwnerEnrollment = actions::onCancelOwnerEnrollment,
                        isOwnerVoiceEnrolled = isOwnerVoiceEnrolled,
                        ownerList = ui.ownerList,
                        wizardState = wizardState,
                        onOpenEnrollmentWizard = actions::onOpenEnrollmentWizard,
                        onMeasureEnrollmentNoise = actions::onMeasureEnrollmentNoise,
                        onProceedToEnrollmentSamples = actions::onProceedToEnrollmentSamples,
                        onRecordEnrollmentSample = actions::onRecordEnrollmentSample,
                        onNextEnrollmentSampleOrCalibrate = actions::onNextEnrollmentSampleOrCalibrate,
                        onRunEnrollmentCalibrationTest = actions::onRunEnrollmentCalibrationTest,
                        onConfirmSaveEnrollment = actions::onConfirmSaveEnrollment
                    )
                    HomePanel.Keyboard -> KeyboardPanel(ui, actions)
                    HomePanel.NewChat -> NewChatPanel(ui.currentSession, ui.messages.size) { actions.onNewSession(); closeAll() }
                    HomePanel.Log -> LogPanel(ui, actions, onResumed = ::closeAll, isDocked = logDocked)
                }
            }
        }

        // Nút vệ tinh + nút mic ở lõi
        val introMenu = introRunning && ti in 6.1f..9.6f
        if (mm > 0f || shownPanel != null || introMenu) {
            val cxPx = wPx / 2
            HomePanel.entries.forEachIndexed { i, k ->
                val (icon, on, off) = when (k) {
                    HomePanel.Wake -> Triple(if (ui.wake.enabled) Icons.Filled.Sensors else Icons.Filled.SensorsOff, ui.wake.enabled, !ui.wake.enabled)
                    HomePanel.NewChat -> Triple(Icons.Filled.AddComment, false, false)
                    HomePanel.Log -> Triple(Icons.Filled.History, false, false)
                    HomePanel.Voice -> Triple(if (ui.voice.speak) Icons.AutoMirrored.Filled.VolumeUp else Icons.AutoMirrored.Filled.VolumeOff, !ui.voice.speak, false)
                    HomePanel.Keyboard -> Triple(Icons.Filled.Keyboard, false, false)
                }
                val label = when (k) {
                    HomePanel.Wake -> "Wake word"; HomePanel.NewChat -> "Đoạn mới"; HomePanel.Log -> "Nhật ký"
                    HomePanel.Voice -> "Giọng JARVIS"; HomePanel.Keyboard -> "Bàn phím"
                }
                Satellite(
                    icon = icon, label = label, on = on || shownPanel == k, off = off,
                    enabled = !introRunning && (if (shownPanel != null) shownPanel == k else mm > 0.1f),
                    onClick = { onSatellite(k) },
                    modifier = Modifier
                        .offset {
                            // Read the frame clock in the placement lambda so the
                            // satellite position can update without recomposing its parent.
                            val t = (frameNanos - startNanos).coerceAtLeast(0L) / 1e9f
                            val cyPx = cy.toPx()
                            val a0 = (-PI / 2 + i * 2 * PI / 5).toFloat()
                            var x: Float; var y: Float
                            if (introMenu && mm == 0f) {
                                val ki = ((ti - (6.2f + i * 0.12f)) / 1.2f).coerceIn(0f, 1f)
                                val ei = easeOut3(ki); val bi = backEase(ki)
                                val r = lerpF(116f, 160f, bi).dp.toPx(); val ai = a0 - 0.9f * (1 - ei)
                                x = cxPx + cos(ai) * r + sin(ti * 0.8f + i * 1.3f) * 3.dp.toPx() * ei
                                y = cyPx + sin(ai) * r + cos(ti * 0.6f + i * 2.1f) * 4.dp.toPx() * ei
                            } else {
                                val kk = ((mm - i * 0.09f) / 0.64f).coerceIn(0f, 1f)
                                val eo = easeOut3(kk); val fl = eo * (1 - pe)
                                val r = 160.dp.toPx() * eo
                                x = cxPx + cos(a0) * r + sin(t * 0.8f + i * 1.3f) * 3.dp.toPx() * fl
                                y = cyPx + sin(a0) * r + cos(t * 0.6f + i * 2.1f) * 4.dp.toPx() * fl
                                if (shownPanel == k) {
                                    x = lerpF(x, cxPx, pe)
                                    y = lerpF(y, 48.dp.toPx(), backEase(min(1f, pan.value)))
                                }
                            }
                            IntOffset((x - 28.dp.toPx()).roundToInt(), (y - 28.dp.toPx()).roundToInt())
                        }
                        .graphicsLayer {
                            if (introMenu && mm == 0f) {
                                val ki = ((ti - (6.2f + i * 0.12f)) / 1.2f).coerceIn(0f, 1f)
                                val fo = introSmooth(8.5f + i * 0.05f, 9.5f + i * 0.05f, ti)
                                alpha = min(1f, ki * 3) * (1 - fo)
                                val sc = (0.3f + 0.7f * backEase(ki)) * (1 - 0.18f * fo); scaleX = sc; scaleY = sc
                            } else {
                                val kk = ((mm - i * 0.09f) / 0.64f).coerceIn(0f, 1f)
                                val eo = easeOut3(kk)
                                var op = min(1f, kk * 1.3f); var sc = 0.3f + 0.7f * eo
                                if (shownPanel == k) sc *= 1 + 0.12f * sin(PI.toFloat() * pe)
                                else if (shownPanel != null) { op *= 1 - pe; sc *= 1 - 0.3f * pe }
                                alpha = op; scaleX = sc; scaleY = sc
                            }
                        },
                )
            }
            // Nút mic ở lõi
            val km = easeOut3(min(1f, mm / 0.6f))
            Box(
                Modifier
                    .offset { IntOffset((wPx / 2 - 42.dp.toPx()).roundToInt(), (cy.toPx() - 42.dp.toPx()).roundToInt()) }
                    .size(84.dp)
                    .graphicsLayer { alpha = km * (1 - pe); val sc = 0.5f + 0.5f * km; scaleX = sc; scaleY = sc }
                    .background(JC.Blue.copy(alpha = 0.16f), CircleShape)
                    .padding(6.dp)
                    .background(JC.Blue, CircleShape)
                    .clickable(enabled = mm > 0.6f && shownPanel == null) { menuOpen = false; actions.onMic() }
                    .semantics { contentDescription = "Nói" },
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Filled.Mic, contentDescription = null, tint = JC.OnBlue, modifier = Modifier.size(30.dp)) }
        }

        // Nút nhanh Wake/Mic ở vùng ngón cái (1/3 dưới màn hình) khi menu đóng
        if (!introRunning && shownPanel == null && !menuOpen && p < 0.05f) {
            val isSpeaking = orbState == OrbState.Speaking
            Row(
                Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 22.dp)
                    .graphicsLayer { alpha = (1f - introSmooth(0f, 0.05f, p)) * (1f - pe) * iC }
                    .clip(CircleShape)
                    .background(JC.Blue.copy(alpha = 0.14f))
                    .border(1.dp, tint.copy(alpha = 0.45f), CircleShape)
                    .clickable {
                        if (isSpeaking) actions.onStopSpeaking() else actions.onMic()
                    }
                    .padding(horizontal = 20.dp, vertical = 12.dp)
                    .semantics {
                        contentDescription = if (isSpeaking) "Dừng nói" else "Kích hoạt giọng nói"
                    },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Filled.Mic,
                    contentDescription = null,
                    tint = tint,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = if (isSpeaking) "DỪNG NÓI" else "NÓI NGAY",
                    color = tint,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Medium,
                    fontSize = 12.sp,
                    letterSpacing = 2.sp,
                )
            }
        }

        // Chạm bất kỳ đâu trong cảnh mở = bỏ qua
        if (introRunning && ti < 9.2f) {
            Box(Modifier.fillMaxSize().clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { skipIntro() })
        }

        val pendingBioAction = ui.pendingBiometricAction
        if (pendingBioAction != null) {
            LaunchedEffect(pendingBioAction) {
                val activity = context.findActivity() as? FragmentActivity
                if (activity == null) {
                    actions.onBiometricAuthResult(false)
                    return@LaunchedEffect
                }
                val helper = BiometricPromptHelper(activity)
                if (!helper.canAuthenticate()) {
                    actions.onBiometricNotSupported()
                    return@LaunchedEffect
                }
                val desc = pendingBioAction.description.ifBlank {
                    formatApprovalMessage(pendingBioAction.toolName, pendingBioAction.argsJson)
                }
                val ok = helper.authenticate(
                    title = "Xác thực chủ nhân",
                    subtitle = desc,
                    description = "Vui lòng xác thực vân tay/khuôn mặt/PIN để tiếp tục."
                )
                actions.onBiometricAuthResult(ok)
            }
        }

        val approval = ui.pendingApprovals.firstOrNull { it.id !in dismissedApprovalIds }
        if (approval != null && !ui.isInteractingViaVoice && !ui.isVoiceMode && !ui.isWaitingForVoiceConfirm && ui.state !is JarvisState.WaitingApproval) {
            AlertDialog(
                onDismissRequest = {},
                title = { Text("Yêu cầu phê duyệt") },
                text = {
                    val action = formatApprovalMessage(approval.toolName, approval.details)
                    Text("JARVIS xin phép: $action. Bạn đồng ý không?")
                },
                confirmButton = {
                    TextButton(onClick = {
                        dismissedApprovalIds = dismissedApprovalIds + approval.id
                        actions.onApproveAction(approval.id)
                    }) { Text("Duyệt") }
                },
                dismissButton = {
                    TextButton(onClick = {
                        dismissedApprovalIds = dismissedApprovalIds + approval.id
                        actions.onRejectAction(approval.id)
                    }) { Text("Từ chối") }
                }
            )
        }
    }
}

internal fun formatApprovalMessage(toolName: String, jsonPayload: String): String {
    val json = try {
        if (jsonPayload.isNotBlank()) JSONObject(jsonPayload) else null
    } catch (_: Exception) {
        null
    }
    return when (toolName) {
        "forget_memory" -> {
            val key = json?.optString("key", "").orEmpty().trim()
            if (key.isNotBlank()) "Xóa mục trí nhớ '$key'" else "Xóa mục trí nhớ"
        }
        "delete_all_memories" -> "Xóa toàn bộ trí nhớ"
        "wipe_data" -> "Xóa toàn bộ dữ liệu ứng dụng (KHÔNG THỂ HOÀN TÁC)"
        "export_master_key" -> "Xuất khóa chính (dữ liệu nhạy cảm)"
        "create_automation", "create_workflow" -> {
            val name = json?.optString("name", "")
                ?.ifBlank { json.optString("title", "") }
                ?.ifBlank { json.optString("prompt", "") }
                .orEmpty().trim()
            val time = json?.optString("time", "")
                ?.ifBlank { json.optString("triggerTime", "08:00") }
                .orEmpty().trim().ifBlank { "08:00" }
            if (name.isNotBlank()) "Tạo tự động hóa: $name vào lúc $time"
            else "Thực hiện hành động: $toolName"
        }
        "delete_automation", "delete_workflow" -> {
            val name = json?.optString("name", "")
                ?.ifBlank { json.optString("title", "") }
                ?.ifBlank { json.optString("id", "") }
                ?.ifBlank { json.optString("prompt", "") }
                .orEmpty().trim()
            if (name.isNotBlank()) "Xóa tự động hóa: $name"
            else "Thực hiện hành động: $toolName"
        }
        "place_call" -> {
            val phone = json?.optString("phoneNumber", "")
                ?.ifBlank { json.optString("phone", "") }
                ?.ifBlank { json.optString("number", "") }
                .orEmpty().trim()
            if (phone.isNotBlank()) "Gọi điện đến số $phone"
            else "Thực hiện cuộc gọi"
        }
        else -> "Thực hiện hành động: $toolName"
    }
}

@Composable
private fun OwnerSessionBadge(isActive: Boolean, modifier: Modifier = Modifier) {
    val label = stringResource(
        if (isActive) R.string.owner_session_active else R.string.owner_session_expired
    )
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(if (isActive) Color(0xFF123B35) else Color(0xFF263244))
            .border(1.dp, if (isActive) Color(0xFF36C99A) else Color(0xFF627087), RoundedCornerShape(50))
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Box(Modifier.size(6.dp).background(if (isActive) Color(0xFF36C99A) else Color(0xFF8793A5), CircleShape))
        Text(label, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun Satellite(
    icon: ImageVector,
    label: String,
    on: Boolean,
    off: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier,
) {
    val bg = if (on) JC.ChipOn else JC.Card
    val border = when { on -> JC.Blue; off -> Color(0xFF14283F); else -> JC.BorderOn }
    val fg = when { on -> JC.TextMain; off -> JC.Off; else -> JC.BlueLight }
    Box(
        modifier
            .size(56.dp)
            .background(bg, CircleShape)
            .border(1.dp, border, CircleShape)
            .clickable(enabled = enabled, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) { Icon(icon, contentDescription = null, tint = fg, modifier = Modifier.size(22.dp)) }
}

@Composable
private fun FlyingBubble(m: ChatMessage, alpha: Float, onPlaced: (LayoutCoordinates) -> Unit) {
    val shape = if (m.fromUser) RoundedCornerShape(16.dp, 16.dp, 5.dp, 16.dp) else RoundedCornerShape(16.dp, 16.dp, 16.dp, 5.dp)
    Box(Modifier.fillMaxWidth()) {
        Box(
            Modifier
                .align(if (m.fromUser) Alignment.CenterEnd else Alignment.CenterStart)
                .widthIn(max = 320.dp)
                .onGloballyPositioned(onPlaced)
                .graphicsLayer {
                    this.alpha = alpha
                    translationY = (8.dp * (1 - alpha)).toPx()
                    val k = lerpF(0.94f, 1f, alpha); scaleX = k; scaleY = k
                }
                .then(if (m.fromUser) Modifier.background(JC.ChipOn, shape) else Modifier.border(1.dp, JC.Line, shape))
                .padding(horizontal = 13.dp, vertical = 9.dp),
        ) {
            SelectionContainer {
                Text(
                    m.text,
                    color = if (m.fromUser) JC.TextMain else JC.TextBody,
                    fontSize = 14.sp,
                    lineHeight = 20.sp,
                    maxLines = 5,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
