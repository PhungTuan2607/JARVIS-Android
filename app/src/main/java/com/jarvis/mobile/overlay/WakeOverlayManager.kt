package com.jarvis.mobile.overlay

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.transition.AutoTransition
import android.transition.TransitionManager
import android.util.Log
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.animation.AccelerateInterpolator
import android.view.animation.DecelerateInterpolator
import android.view.animation.LinearInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.TextView
import com.jarvis.mobile.MainActivity
import com.jarvis.mobile.R
import com.jarvis.mobile.domain.notification.NotificationCategory
import com.jarvis.mobile.voice.service.JarvisState

/**
 * Manages SYSTEM_ALERT_WINDOW overlays using a Dynamic Island design
 * synchronized with the 4 canonical VoiceOrbPreview.kt colors:
 * - Blue   (#3FA9FF): Standby / Handoff / Cloud API
 * - Purple (#9B5AFF): Listening
 * - Orange (#FF8A3D): Thinking / WaitingApproval
 * - Teal   (#00E0B0): Speaking / Local LLM
 */
class WakeOverlayManager(private val context: Context) {

    companion object {
        private const val TAG = "WakeOverlayManager"
        private const val AUTO_HIDE_DELAY_MS = 2800L
        private const val SWITCH_NOTICE_MS = 2400L
        private const val MAX_VISIBLE_TURNS = 2

        // Exact palette from VoiceOrbPreview.kt / HomeColors.kt
        const val COLOR_BLUE = 0xFF3FA9FF.toInt()
        const val COLOR_PURPLE = 0xFF9B5AFF.toInt()
        const val COLOR_TEAL = 0xFF00E0B0.toInt()
        const val COLOR_ORANGE = 0xFFFF8A3D.toInt()
        const val COLOR_MUTED = 0xFF3A5470.toInt()
        const val COLOR_ERROR = 0xFFFF5A5F.toInt()
        const val COLOR_OFFLINE = 0xFF6B7280.toInt()

        // Role badge color
        const val COLOR_GREEN = 0xFF36C99A.toInt() // Verified session

        private const val SURFACE_DARK = 0xF0071220.toInt()
    }

    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val handler = Handler(Looper.getMainLooper())

    private data class ChatTurn(var user: String = "", var jarvis: String = "")

    // Dynamic Island views
    private var popupWrapper: View? = null
    private var popupRoot: View? = null
    private var viewOrbDot: View? = null
    private var tvStatusIndicator: TextView? = null
    private var tvLlmBadge: TextView? = null
    private var tvRoleBadge: TextView? = null
    private var waveformView: JarvisWaveformView? = null
    private var tvLlmSwitchNotice: TextView? = null
    private var dividerSubtitle: View? = null
    private var turnOlderContainer: View? = null
    private var tvOlderUser: TextView? = null
    private var tvOlderJarvis: TextView? = null
    private var dividerTurnGap: View? = null
    private var turnCurrentContainer: View? = null
    private var tvUserSubtitle: TextView? = null
    private var tvJarvisSubtitle: TextView? = null
    private var btnClosePopup: View? = null

    private val conversationTurns = ArrayDeque<ChatTurn>(MAX_VISIBLE_TURNS)
    private var lastTurnStateWasListening = false

    private var orbPulseAnimator: ObjectAnimator? = null
    private var isPopupShowing = false
    private var isLocalLlm = false
    private var lastShownLocalLlm: Boolean? = null

    // Notification overlay views
    private var notifWrapper: View? = null
    private var notifRoot: View? = null
    private var viewNotifDot: View? = null
    private var tvNotifCategory: TextView? = null
    private var tvNotifApp: TextView? = null
    private var tvNotifTime: TextView? = null
    private var tvNotifTitle: TextView? = null
    private var tvNotifBody: TextView? = null
    private var btnNotifSecondary: TextView? = null
    private var btnNotifPrimary: TextView? = null
    private var viewNotifProgress: View? = null
    private var notifDotPulseAnimator: ObjectAnimator? = null
    private var notifProgressAnimator: ValueAnimator? = null
    private var isNotifShowing = false
    private val notifAutoHideRunnable = Runnable { hideNotificationPopup() }

    private val autoHideRunnable = Runnable { hidePopup() }
    private val hideSwitchNoticeRunnable = Runnable {
        tvLlmSwitchNotice?.visibility = View.GONE
    }

    private fun isAppInForeground(): Boolean = MainActivity.isForegroundVisible

    private fun getStatusBarHeightPx(): Int {
        val resId = context.resources.getIdentifier("status_bar_height", "dimen", "android")
        return if (resId > 0) context.resources.getDimensionPixelSize(resId)
        else (28 * context.resources.displayMetrics.density).toInt()
    }

    fun hasOverlayPermission(): Boolean = Settings.canDrawOverlays(context)

    fun checkAndRequestPermission() {
        if (!hasOverlayPermission()) {
            try {
                Log.i(TAG, "Requesting SYSTEM_ALERT_WINDOW permission")
                val intent = Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:${context.packageName}")
                ).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(intent)
            } catch (e: Exception) {
                Log.e(TAG, "Failed to request overlay permission: ${e.message}")
            }
        }
    }

    fun updateAudioLevel(level: Float) {
        if (!isPopupShowing) return
        handler.post {
            waveformView?.setAudioLevel(level)
        }
    }

    fun updateLlmMode(localActive: Boolean) {
        val changed = lastShownLocalLlm != null && lastShownLocalLlm != localActive
        isLocalLlm = localActive
        lastShownLocalLlm = localActive
        if (!hasOverlayPermission()) return
        handler.post {
            applyLlmBadge()
            if (changed && isPopupShowing) {
                showLlmSwitchNotice(localActive)
            }
        }
    }

    fun updateState(
        state: JarvisState,
        isVerifying: Boolean,
        isOwnerActive: Boolean,
        localLlmActive: Boolean = isLocalLlm
    ) {
        if (!hasOverlayPermission()) return

        // Dynamic Island overlay chỉ xuất hiện khi app ở background (không hiện ở foreground).
        if (isAppInForeground()) {
            handler.post {
                if (isPopupShowing) hidePopup()
            }
            return
        }

        if (lastShownLocalLlm != localLlmActive) {
            updateLlmMode(localLlmActive)
        }

        handler.post {
            val accent = colorForState(state)
            when (state) {
                is JarvisState.Listening -> {
                    handler.removeCallbacks(autoHideRunnable)
                    hideNotificationPopup()
                    showPopup()
                    applyIslandTheme(accent, "LISTENING", isOwnerActive, pulseOrb = true)
                    waveformView?.visibility = View.VISIBLE
                    waveformView?.setBarColor(accent)
                    waveformView?.setMode(active = true, synthetic = false)
                    val userText = state.partialText
                    updateTurnUser(
                        user = if (userText.isNotBlank()) "Bạn: $userText" else "Bạn: ...",
                        isNewListeningEntry = !lastTurnStateWasListening
                    )
                    lastTurnStateWasListening = true
                }

                is JarvisState.Thinking -> {
                    handler.removeCallbacks(autoHideRunnable)
                    hideNotificationPopup()
                    showPopup()
                    applyIslandTheme(accent, "THINKING", isOwnerActive, pulseOrb = true)
                    waveformView?.setMode(active = false)
                    waveformView?.visibility = View.GONE
                    lastTurnStateWasListening = false
                    updateTurnJarvis(
                        jarvis = state.prompt.ifBlank { "Đang suy nghĩ..." }.let {
                            if (it.startsWith("Jarvis:")) it else "Jarvis: $it"
                        }
                    )
                }

                is JarvisState.Speaking -> {
                    handler.removeCallbacks(autoHideRunnable)
                    hideNotificationPopup()
                    showPopup()
                    applyIslandTheme(accent, "SPEAKING", isOwnerActive, pulseOrb = true)
                    waveformView?.visibility = View.VISIBLE
                    waveformView?.setBarColor(accent)
                    waveformView?.setMode(active = true, synthetic = true)
                    lastTurnStateWasListening = false
                    updateTurnJarvis(
                        jarvis = state.text.let {
                            when {
                                it.isBlank() -> ""
                                it.startsWith("Jarvis:") -> it
                                else -> "Jarvis: $it"
                            }
                        }
                    )
                }

                is JarvisState.Handoff -> {
                    handler.removeCallbacks(autoHideRunnable)
                    hideNotificationPopup()
                    if (!isPopupShowing) {
                        conversationTurns.clear()
                    }
                    showPopup()
                    applyIslandTheme(accent, "J.A.R.V.I.S", isOwnerActive, pulseOrb = true)
                    waveformView?.setMode(active = false)
                    waveformView?.visibility = View.GONE
                    lastTurnStateWasListening = false
                    updateTurnUser(user = "Bạn: ...", isNewListeningEntry = true)
                }

                is JarvisState.WaitingApproval -> {
                    handler.removeCallbacks(autoHideRunnable)
                    showPopup()
                    applyIslandTheme(accent, "APPROVAL", isOwnerActive, pulseOrb = true)
                    waveformView?.setMode(active = false)
                    waveformView?.visibility = View.GONE
                    lastTurnStateWasListening = false
                    updateTurnJarvis(
                        jarvis = state.message.ifBlank { state.pendingActionName }.let {
                            if (it.startsWith("Jarvis:")) it else "Jarvis: $it"
                        }
                    )
                }

                is JarvisState.Error -> {
                    showPopup()
                    applyIslandTheme(accent, "ERROR", isOwnerActive, pulseOrb = false)
                    waveformView?.setMode(active = false)
                    waveformView?.visibility = View.GONE
                    lastTurnStateWasListening = false
                    updateTurnJarvis(
                        jarvis = state.message.let {
                            if (it.isBlank() || it.startsWith("Jarvis:")) it else "Jarvis: $it"
                        }
                    )
                    scheduleAutoHide()
                }

                is JarvisState.Standby, is JarvisState.Muted -> {
                    lastTurnStateWasListening = false
                    waveformView?.setMode(active = false)
                    waveformView?.visibility = View.GONE
                    if (isPopupShowing) {
                        applyIslandTheme(
                            if (state is JarvisState.Muted) COLOR_MUTED else COLOR_BLUE,
                            if (state is JarvisState.Muted) "MUTED" else "STANDBY",
                            isOwnerActive,
                            pulseOrb = false
                        )
                        scheduleAutoHide()
                    }
                }

                else -> {
                    lastTurnStateWasListening = false
                    waveformView?.setMode(active = false)
                    waveformView?.visibility = View.GONE
                    if (isPopupShowing) {
                        scheduleAutoHide()
                    }
                }
            }
        }
    }

    private fun colorForState(state: JarvisState): Int = when (state) {
        is JarvisState.Standby, is JarvisState.Handoff -> COLOR_BLUE
        is JarvisState.Listening -> COLOR_PURPLE
        is JarvisState.Thinking, is JarvisState.WaitingApproval -> COLOR_ORANGE
        is JarvisState.Speaking, is JarvisState.LocalOnly -> COLOR_TEAL
        is JarvisState.Muted -> COLOR_MUTED
        is JarvisState.Error -> COLOR_ERROR
        is JarvisState.Offline -> COLOR_OFFLINE
    }

    private fun applyIslandTheme(accent: Int, label: String, isOwnerActive: Boolean, pulseOrb: Boolean) {
        val density = context.resources.displayMetrics.density
        popupRoot?.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = 26f * density
            setColor(SURFACE_DARK)
            setStroke((1.5f * density).toInt().coerceAtLeast(1), withAlpha(accent, 210))
        }

        viewOrbDot?.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(accent)
        }
        startOrbPulse(pulseOrb)

        tvStatusIndicator?.apply {
            text = label
            setTextColor(accent)
        }

        applyLlmBadge()

        tvRoleBadge?.apply {
            text = if (isOwnerActive) "ĐÃ MỞ" else "KHÁCH"
            val roleColor = if (isOwnerActive) COLOR_GREEN else 0xFF94A3B8.toInt()
            setTextColor(roleColor)
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 99f * density
                setColor(withAlpha(roleColor, 40))
                setStroke((1f * density).toInt().coerceAtLeast(1), withAlpha(roleColor, 120))
            }
        }
    }

    private fun applyLlmBadge() {
        val density = context.resources.displayMetrics.density
        val color = if (isLocalLlm) COLOR_TEAL else COLOR_BLUE
        tvLlmBadge?.apply {
            text = if (isLocalLlm) "LOCAL" else "CLOUD"
            setTextColor(color)
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 99f * density
                setColor(withAlpha(color, 42))
                setStroke((1f * density).toInt().coerceAtLeast(1), withAlpha(color, 130))
            }
        }
    }

    private fun showLlmSwitchNotice(localActive: Boolean) {
        val density = context.resources.displayMetrics.density
        val color = if (localActive) COLOR_TEAL else COLOR_BLUE
        tvLlmSwitchNotice?.apply {
            text = if (localActive) {
                "Đã chuyển sang LOCAL LLM (xử lý ngoại tuyến)"
            } else {
                "Đã chuyển sang CLOUD API (Gemini)"
            }
            setTextColor(color)
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 10f * density
                setColor(withAlpha(color, 30))
                setStroke((1f * density).toInt().coerceAtLeast(1), withAlpha(color, 90))
            }
            visibility = View.VISIBLE
        }
        handler.removeCallbacks(hideSwitchNoticeRunnable)
        handler.postDelayed(hideSwitchNoticeRunnable, SWITCH_NOTICE_MS)
    }

    private fun updateTurnUser(user: String, isNewListeningEntry: Boolean) {
        var addedNewTurn = false
        val last = conversationTurns.lastOrNull()
        val shouldPushNew = when {
            last == null -> true
            isNewListeningEntry && (last.jarvis.isNotBlank() || last.user.isNotBlank()) -> true
            else -> false
        }
        if (shouldPushNew) {
            if (conversationTurns.size >= MAX_VISIBLE_TURNS) {
                conversationTurns.removeFirst()
            }
            conversationTurns.addLast(ChatTurn(user = user, jarvis = ""))
            addedNewTurn = true
        } else {
            last?.user = user
        }
        renderTurns(animateBounds = addedNewTurn, animateNewTurnEntry = addedNewTurn)
    }

    private fun updateTurnJarvis(jarvis: String) {
        if (jarvis.isBlank()) return
        val last = conversationTurns.lastOrNull()
        if (last == null) {
            conversationTurns.addLast(ChatTurn(user = "", jarvis = jarvis))
            renderTurns(animateBounds = true, animateNewTurnEntry = true)
        } else {
            val wasBlank = last.jarvis.isBlank()
            last.jarvis = jarvis
            renderTurns(animateBounds = wasBlank, animateNewTurnEntry = false)
        }
    }

    private fun renderTurns(animateBounds: Boolean, animateNewTurnEntry: Boolean) {
        val rootGroup = popupRoot as? ViewGroup
        if (animateBounds && rootGroup != null && isPopupShowing) {
            val transition = AutoTransition().apply {
                duration = 280L
                interpolator = DecelerateInterpolator()
            }
            TransitionManager.beginDelayedTransition(rootGroup, transition)
        }

        val hasAny = conversationTurns.isNotEmpty()
        dividerSubtitle?.visibility = if (hasAny) View.VISIBLE else View.GONE

        if (conversationTurns.size >= 2) {
            val older = conversationTurns[0]
            val current = conversationTurns[1]

            turnOlderContainer?.visibility = View.VISIBLE
            tvOlderUser?.apply {
                text = older.user
                visibility = if (older.user.isNotBlank()) View.VISIBLE else View.GONE
            }
            tvOlderJarvis?.apply {
                text = older.jarvis
                visibility = if (older.jarvis.isNotBlank()) View.VISIBLE else View.GONE
            }
            dividerTurnGap?.visibility = View.VISIBLE

            turnCurrentContainer?.visibility = View.VISIBLE
            tvUserSubtitle?.apply {
                text = current.user
                visibility = if (current.user.isNotBlank()) View.VISIBLE else View.GONE
            }
            tvJarvisSubtitle?.apply {
                text = current.jarvis
                visibility = if (current.jarvis.isNotBlank()) View.VISIBLE else View.GONE
            }
        } else if (conversationTurns.size == 1) {
            val current = conversationTurns[0]
            turnOlderContainer?.visibility = View.GONE
            dividerTurnGap?.visibility = View.GONE

            turnCurrentContainer?.visibility = View.VISIBLE
            tvUserSubtitle?.apply {
                text = current.user
                visibility = if (current.user.isNotBlank()) View.VISIBLE else View.GONE
            }
            tvJarvisSubtitle?.apply {
                text = current.jarvis
                visibility = if (current.jarvis.isNotBlank()) View.VISIBLE else View.GONE
            }
        } else {
            turnOlderContainer?.visibility = View.GONE
            dividerTurnGap?.visibility = View.GONE
            turnCurrentContainer?.visibility = View.GONE
            tvUserSubtitle?.visibility = View.GONE
            tvJarvisSubtitle?.visibility = View.GONE
        }

        if (animateNewTurnEntry) {
            val density = context.resources.displayMetrics.density
            turnCurrentContainer?.apply {
                alpha = 0f
                translationY = 10f * density
                animate()
                    .alpha(1f)
                    .translationY(0f)
                    .setDuration(260L)
                    .setInterpolator(DecelerateInterpolator())
                    .start()
            }
        }
    }

    private fun setSubtitleViews(user: String, jarvis: String) {
        if (user.isNotBlank()) {
            updateTurnUser(user, isNewListeningEntry = false)
        }
        if (jarvis.isNotBlank()) {
            updateTurnJarvis(jarvis)
        }
        if (user.isBlank() && jarvis.isBlank()) {
            conversationTurns.clear()
            renderTurns(animateBounds = false, animateNewTurnEntry = false)
        }
    }

    private fun startOrbPulse(enable: Boolean) {
        if (enable) {
            val dot = viewOrbDot ?: return
            if (orbPulseAnimator?.isRunning == true) return
            orbPulseAnimator = ObjectAnimator.ofFloat(dot, View.ALPHA, 1f, 0.35f).apply {
                duration = 650L
                repeatMode = ValueAnimator.REVERSE
                repeatCount = ValueAnimator.INFINITE
                start()
            }
        } else {
            orbPulseAnimator?.cancel()
            orbPulseAnimator = null
            viewOrbDot?.alpha = 1f
        }
    }

    private fun withAlpha(color: Int, alpha: Int): Int {
        return Color.argb(alpha.coerceIn(0, 255), Color.red(color), Color.green(color), Color.blue(color))
    }

    fun setUserSubtitle(text: String) {
        if (!hasOverlayPermission()) return
        handler.post {
            if (text.isNotBlank()) {
                updateTurnUser(text, isNewListeningEntry = false)
                if (!isPopupShowing) showPopup()
            }
        }
    }

    fun setJarvisSubtitle(text: String) {
        if (!hasOverlayPermission()) return
        handler.post {
            if (text.isNotBlank()) {
                updateTurnJarvis(text)
                if (!isPopupShowing) showPopup()
            }
        }
    }

    private fun scheduleAutoHide() {
        handler.removeCallbacks(autoHideRunnable)
        handler.postDelayed(autoHideRunnable, AUTO_HIDE_DELAY_MS)
    }

    fun showPopup() {
        if (!hasOverlayPermission() || isAppInForeground()) return
        handler.post {
            if (popupWrapper == null) {
                createPopupView()
            }

            val view = popupWrapper
            if (!isPopupShowing && view != null) {
                try {
                    val density = context.resources.displayMetrics.density
                    val statusBarHeight = getStatusBarHeightPx()
                    val params = WindowManager.LayoutParams(
                        WindowManager.LayoutParams.MATCH_PARENT,
                        WindowManager.LayoutParams.WRAP_CONTENT,
                        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                        PixelFormat.TRANSLUCENT
                    ).apply {
                        gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                        y = statusBarHeight + (8 * density).toInt()
                    }

                    popupRoot?.apply {
                        alpha = 0f
                        scaleX = 0.88f
                        scaleY = 0.88f
                        translationY = -20f * density
                    }

                    windowManager.addView(view, params)
                    isPopupShowing = true

                    popupRoot?.animate()
                        ?.alpha(1f)
                        ?.scaleX(1f)
                        ?.scaleY(1f)
                        ?.translationY(0f)
                        ?.setDuration(220L)
                        ?.setInterpolator(OvershootInterpolator(1.05f))
                        ?.start()

                    Log.i(TAG, "Dynamic Island overlay shown")
                } catch (e: Exception) {
                    Log.e(TAG, "Failed to show popup overlay: ${e.message}")
                }
            }
        }
    }

    fun hidePopup() {
        handler.post {
            handler.removeCallbacks(autoHideRunnable)
            handler.removeCallbacks(hideSwitchNoticeRunnable)
            startOrbPulse(false)
            waveformView?.setMode(active = false)
            val view = popupWrapper
            if (isPopupShowing && view != null) {
                val root = popupRoot
                if (root != null) {
                    val density = context.resources.displayMetrics.density
                    root.animate()
                        .alpha(0f)
                        .scaleX(0.9f)
                        .scaleY(0.9f)
                        .translationY(-18f * density)
                        .setDuration(170L)
                        .setInterpolator(AccelerateInterpolator())
                        .withEndAction {
                            removePopupViewNow(view)
                        }
                        .start()
                } else {
                    removePopupViewNow(view)
                }
            } else {
                popupWrapper = null
            }
        }
    }

    private fun removePopupViewNow(view: View) {
        try {
            windowManager.removeView(view)
            Log.i(TAG, "Dynamic Island overlay hidden")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to hide popup overlay: ${e.message}")
        } finally {
            isPopupShowing = false
            lastTurnStateWasListening = false
            conversationTurns.clear()
            popupWrapper = null
            popupRoot = null
            turnOlderContainer = null
            tvOlderUser = null
            tvOlderJarvis = null
            dividerTurnGap = null
            turnCurrentContainer = null
        }
    }

    private fun createPopupView() {
        try {
            val inflater = LayoutInflater.from(context)
            val root = inflater.inflate(R.layout.overlay_wake_popup, null)
            popupWrapper = root
            popupRoot = root.findViewById(R.id.popupRoot)
            viewOrbDot = root.findViewById(R.id.viewOrbDot)
            tvStatusIndicator = root.findViewById(R.id.tvStatusIndicator)
            tvLlmBadge = root.findViewById(R.id.tvLlmBadge)
            tvRoleBadge = root.findViewById(R.id.tvRoleBadge)
            waveformView = root.findViewById(R.id.waveformView)
            tvLlmSwitchNotice = root.findViewById(R.id.tvLlmSwitchNotice)
            dividerSubtitle = root.findViewById(R.id.dividerSubtitle)
            turnOlderContainer = root.findViewById(R.id.turnOlderContainer)
            tvOlderUser = root.findViewById(R.id.tvOlderUser)
            tvOlderJarvis = root.findViewById(R.id.tvOlderJarvis)
            dividerTurnGap = root.findViewById(R.id.dividerTurnGap)
            turnCurrentContainer = root.findViewById(R.id.turnCurrentContainer)
            tvUserSubtitle = root.findViewById(R.id.tvUserSubtitle)
            tvJarvisSubtitle = root.findViewById(R.id.tvJarvisSubtitle)
            btnClosePopup = root.findViewById(R.id.btnClosePopup)

            btnClosePopup?.setOnClickListener { hidePopup() }
            applyLlmBadge()
        } catch (e: Exception) {
            Log.e(TAG, "Error inflating overlay_wake_popup layout: ${e.message}")
        }
    }

    fun showNotificationPopup(
        category: NotificationCategory,
        appLabel: String,
        title: String,
        body: String,
        isApproval: Boolean = false,
        onPrimaryClick: (() -> Unit)? = null,
        onSecondaryClick: (() -> Unit)? = null
    ) {
        if (!hasOverlayPermission() || isAppInForeground()) return
        handler.post {
            // Do not interrupt an active voice popup unless it is an approval alert.
            if (isPopupShowing && !isApproval) return@post

            val density = context.resources.displayMetrics.density
            if (notifWrapper == null) {
                createNotificationPopupView()
            }
            val view = notifWrapper ?: return@post

            val (label, accent, primaryLabel, secondaryLabel, autoHideMs) = when {
                isApproval -> NotifStyle("CẦN PHÊ DUYỆT", COLOR_ORANGE, "Duyệt", "Từ chối", 0L)
                category == NotificationCategory.TRANSACTION_IN -> NotifStyle("TIỀN VÀO", COLOR_TEAL, "Đọc tóm tắt", "Ẩn", 6000L)
                category == NotificationCategory.TRANSACTION_OUT -> NotifStyle("TIỀN RA", COLOR_ORANGE, "Chi tiết", "Ẩn", 6000L)
                category == NotificationCategory.REAL_MESSAGE -> NotifStyle("TIN NHẮN", COLOR_BLUE, "Đọc to", "Bỏ qua", 5000L)
                else -> NotifStyle("THÔNG BÁO", COLOR_BLUE, "Đọc to", "Đóng", 5000L)
            }

            notifRoot?.background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 26f * density
                setColor(SURFACE_DARK)
                setStroke((1.5f * density).toInt().coerceAtLeast(1), withAlpha(accent, 210))
            }

            viewNotifDot?.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(accent)
            }
            notifDotPulseAnimator?.cancel()
            viewNotifDot?.let { dot ->
                notifDotPulseAnimator = ObjectAnimator.ofFloat(dot, View.ALPHA, 1f, 0.35f).apply {
                    duration = 650L
                    repeatMode = ValueAnimator.REVERSE
                    repeatCount = ValueAnimator.INFINITE
                    start()
                }
            }

            tvNotifCategory?.text = label
            tvNotifCategory?.setTextColor(accent)
            tvNotifApp?.text = if (appLabel.isNotBlank()) "· $appLabel" else ""
            tvNotifTime?.text = if (isApproval) "chờ" else "vừa xong"
            tvNotifTitle?.text = title.ifBlank { label }
            tvNotifBody?.text = body

            btnNotifPrimary?.apply {
                text = primaryLabel
                setTextColor(0xFF03101D.toInt())
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = 99f * density
                    setColor(accent)
                }
                setOnClickListener {
                    onPrimaryClick?.invoke()
                    hideNotificationPopup()
                }
            }

            btnNotifSecondary?.apply {
                text = secondaryLabel
                setTextColor(0xFF94A3B8.toInt())
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = 99f * density
                    setColor(withAlpha(0xFF94A3B8.toInt(), 30))
                    setStroke((1f * density).toInt().coerceAtLeast(1), withAlpha(0xFF94A3B8.toInt(), 75))
                }
                setOnClickListener {
                    onSecondaryClick?.invoke()
                    hideNotificationPopup()
                }
            }

            if (!isNotifShowing) {
                try {
                    val statusBarHeight = getStatusBarHeightPx()
                    val params = WindowManager.LayoutParams(
                        WindowManager.LayoutParams.MATCH_PARENT,
                        WindowManager.LayoutParams.WRAP_CONTENT,
                        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                        PixelFormat.TRANSLUCENT
                    ).apply {
                        gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                        y = statusBarHeight + (8 * density).toInt()
                    }
                    notifRoot?.apply {
                        alpha = 0f
                        scaleX = 0.92f
                        scaleY = 0.92f
                        translationY = -18f * density
                    }
                    windowManager.addView(view, params)
                    isNotifShowing = true
                    notifRoot?.animate()
                        ?.alpha(1f)
                        ?.scaleX(1f)
                        ?.scaleY(1f)
                        ?.translationY(0f)
                        ?.setDuration(240L)
                        ?.setInterpolator(OvershootInterpolator(1.04f))
                        ?.start()
                } catch (e: Exception) {
                    Log.e(TAG, "Failed to show notification popup: ${e.message}")
                }
            }

            // Progress bar + auto-hide
            handler.removeCallbacks(notifAutoHideRunnable)
            notifProgressAnimator?.cancel()
            val progressView = viewNotifProgress
            if (progressView != null) {
                progressView.setBackgroundColor(accent)
                progressView.pivotX = 0f
                if (autoHideMs > 0L) {
                    progressView.alpha = 1f
                    progressView.scaleX = 1f
                    notifProgressAnimator = ValueAnimator.ofFloat(1f, 0f).apply {
                        duration = autoHideMs
                        interpolator = LinearInterpolator()
                        addUpdateListener { anim ->
                            progressView.scaleX = anim.animatedValue as Float
                        }
                        start()
                    }
                    handler.postDelayed(notifAutoHideRunnable, autoHideMs)
                } else {
                    progressView.scaleX = 1f
                    progressView.alpha = 0.45f
                }
            }
        }
    }

    fun hideNotificationPopup() {
        handler.post {
            handler.removeCallbacks(notifAutoHideRunnable)
            notifDotPulseAnimator?.cancel()
            notifDotPulseAnimator = null
            notifProgressAnimator?.cancel()
            notifProgressAnimator = null
            val view = notifWrapper
            if (isNotifShowing && view != null) {
                val root = notifRoot
                if (root != null) {
                    val density = context.resources.displayMetrics.density
                    root.animate()
                        .alpha(0f)
                        .scaleX(0.94f)
                        .scaleY(0.94f)
                        .translationY(-16f * density)
                        .setDuration(170L)
                        .setInterpolator(AccelerateInterpolator())
                        .withEndAction { removeNotificationViewNow(view) }
                        .start()
                } else {
                    removeNotificationViewNow(view)
                }
            } else {
                notifWrapper = null
                notifRoot = null
            }
        }
    }

    private fun removeNotificationViewNow(view: View) {
        try {
            windowManager.removeView(view)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to hide notification popup: ${e.message}")
        } finally {
            isNotifShowing = false
            notifWrapper = null
            notifRoot = null
        }
    }

    private fun createNotificationPopupView() {
        try {
            val inflater = LayoutInflater.from(context)
            val root = inflater.inflate(R.layout.overlay_notification_popup, null)
            notifWrapper = root
            notifRoot = root.findViewById(R.id.notifPopupRoot)
            viewNotifDot = root.findViewById(R.id.viewNotifDot)
            tvNotifCategory = root.findViewById(R.id.tvNotifCategory)
            tvNotifApp = root.findViewById(R.id.tvNotifApp)
            tvNotifTime = root.findViewById(R.id.tvNotifTime)
            tvNotifTitle = root.findViewById(R.id.tvNotifTitle)
            tvNotifBody = root.findViewById(R.id.tvNotifBody)
            btnNotifSecondary = root.findViewById(R.id.btnNotifSecondary)
            btnNotifPrimary = root.findViewById(R.id.btnNotifPrimary)
            viewNotifProgress = root.findViewById(R.id.viewNotifProgress)
        } catch (e: Exception) {
            Log.e(TAG, "Error inflating overlay_notification_popup layout: ${e.message}")
        }
    }

    private data class NotifStyle(
        val label: String,
        val accent: Int,
        val primaryLabel: String,
        val secondaryLabel: String,
        val autoHideMs: Long
    )

    fun destroy() {
        handler.removeCallbacks(autoHideRunnable)
        handler.removeCallbacks(hideSwitchNoticeRunnable)
        handler.removeCallbacks(notifAutoHideRunnable)
        startOrbPulse(false)
        notifDotPulseAnimator?.cancel()
        notifProgressAnimator?.cancel()
        hidePopup()
        hideNotificationPopup()
    }
}
