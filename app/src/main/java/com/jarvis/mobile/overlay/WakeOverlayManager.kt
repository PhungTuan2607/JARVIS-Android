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
import android.util.Log
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.WindowManager
import android.view.animation.AccelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.TextView
import com.jarvis.mobile.MainActivity
import com.jarvis.mobile.R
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

        // Exact palette from VoiceOrbPreview.kt / HomeColors.kt
        const val COLOR_BLUE = 0xFF3FA9FF.toInt()
        const val COLOR_PURPLE = 0xFF9B5AFF.toInt()
        const val COLOR_TEAL = 0xFF00E0B0.toInt()
        const val COLOR_ORANGE = 0xFFFF8A3D.toInt()
        const val COLOR_MUTED = 0xFF3A5470.toInt()
        const val COLOR_ERROR = 0xFFFF5A5F.toInt()
        const val COLOR_OFFLINE = 0xFF6B7280.toInt()

        // Corner Dot colors
        const val COLOR_GREEN = 0xFF36C99A.toInt() // Owner active
        const val COLOR_WHITE = 0xFFFFFFFF.toInt() // Public
        const val COLOR_RED = 0xFFFF5A5F.toInt()   // Verifying

        private const val SURFACE_DARK = 0xF0071220.toInt()
    }

    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val handler = Handler(Looper.getMainLooper())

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
    private var tvUserSubtitle: TextView? = null
    private var tvJarvisSubtitle: TextView? = null
    private var btnClosePopup: View? = null

    private var orbPulseAnimator: ObjectAnimator? = null
    private var isPopupShowing = false
    private var isLocalLlm = false
    private var lastShownLocalLlm: Boolean? = null

    // Corner Dot View
    private var cornerDotView: View? = null
    private var isDotShowing = false
    private var currentDotColor = COLOR_WHITE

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
                hideCornerDot()
            }
            return
        }

        if (lastShownLocalLlm != localLlmActive) {
            updateLlmMode(localLlmActive)
        }

        handler.post {
            val newDotColor = when {
                isVerifying -> COLOR_RED
                isOwnerActive -> COLOR_GREEN
                else -> COLOR_WHITE
            }
            updateCornerDotColor(newDotColor)

            val accent = colorForState(state)
            when (state) {
                is JarvisState.Listening -> {
                    handler.removeCallbacks(autoHideRunnable)
                    showPopup()
                    applyIslandTheme(accent, "LISTENING", isOwnerActive, pulseOrb = true)
                    waveformView?.visibility = View.VISIBLE
                    waveformView?.setBarColor(accent)
                    waveformView?.setMode(active = true, synthetic = false)
                    val userText = state.partialText
                    setSubtitleViews(
                        user = if (userText.isNotBlank()) "Bạn: $userText" else "Bạn: ...",
                        jarvis = ""
                    )
                }

                is JarvisState.Thinking -> {
                    handler.removeCallbacks(autoHideRunnable)
                    showPopup()
                    applyIslandTheme(accent, "THINKING", isOwnerActive, pulseOrb = true)
                    waveformView?.setMode(active = false)
                    waveformView?.visibility = View.GONE
                    setSubtitleViews(user = "", jarvis = state.prompt)
                }

                is JarvisState.Speaking -> {
                    handler.removeCallbacks(autoHideRunnable)
                    showPopup()
                    applyIslandTheme(accent, "SPEAKING", isOwnerActive, pulseOrb = true)
                    waveformView?.visibility = View.VISIBLE
                    waveformView?.setBarColor(accent)
                    waveformView?.setMode(active = true, synthetic = true)
                    setSubtitleViews(user = "", jarvis = state.text)
                }

                is JarvisState.Handoff -> {
                    handler.removeCallbacks(autoHideRunnable)
                    showPopup()
                    applyIslandTheme(accent, "J.A.R.V.I.S", isOwnerActive, pulseOrb = true)
                    waveformView?.setMode(active = false)
                    waveformView?.visibility = View.GONE
                    setSubtitleViews(user = "Bạn: ...", jarvis = "")
                }

                is JarvisState.WaitingApproval -> {
                    handler.removeCallbacks(autoHideRunnable)
                    showPopup()
                    applyIslandTheme(accent, "APPROVAL", isOwnerActive, pulseOrb = true)
                    waveformView?.setMode(active = false)
                    waveformView?.visibility = View.GONE
                    setSubtitleViews(user = "", jarvis = state.message.ifBlank { state.pendingActionName })
                }

                is JarvisState.Error -> {
                    showPopup()
                    applyIslandTheme(accent, "ERROR", isOwnerActive, pulseOrb = false)
                    waveformView?.setMode(active = false)
                    waveformView?.visibility = View.GONE
                    setSubtitleViews(user = "", jarvis = state.message)
                    scheduleAutoHide()
                }

                is JarvisState.Standby, is JarvisState.Muted -> {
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
                    } else {
                        updateCornerDotVisibility()
                    }
                }

                else -> {
                    waveformView?.setMode(active = false)
                    waveformView?.visibility = View.GONE
                    if (isPopupShowing) {
                        scheduleAutoHide()
                    } else {
                        updateCornerDotVisibility()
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
            text = if (isOwnerActive) "OWNER" else "PUBLIC"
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

    private fun setSubtitleViews(user: String, jarvis: String) {
        val hasUser = user.isNotBlank()
        val hasJarvis = jarvis.isNotBlank()
        dividerSubtitle?.visibility = if (hasUser || hasJarvis) View.VISIBLE else View.GONE
        tvUserSubtitle?.apply {
            text = user
            visibility = if (hasUser) View.VISIBLE else View.GONE
        }
        tvJarvisSubtitle?.apply {
            text = jarvis
            visibility = if (hasJarvis) View.VISIBLE else View.GONE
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
            tvUserSubtitle?.text = text
            tvUserSubtitle?.visibility = if (text.isNotBlank()) View.VISIBLE else View.GONE
            if (text.isNotBlank() && !isPopupShowing) showPopup()
        }
    }

    fun setJarvisSubtitle(text: String) {
        if (!hasOverlayPermission()) return
        handler.post {
            tvJarvisSubtitle?.text = text
            tvJarvisSubtitle?.visibility = if (text.isNotBlank()) View.VISIBLE else View.GONE
            if (text.isNotBlank() && !isPopupShowing) showPopup()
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

            hideCornerDot()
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
                updateCornerDotVisibility()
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
            popupWrapper = null
            popupRoot = null
            updateCornerDotVisibility()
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
            tvUserSubtitle = root.findViewById(R.id.tvUserSubtitle)
            tvJarvisSubtitle = root.findViewById(R.id.tvJarvisSubtitle)
            btnClosePopup = root.findViewById(R.id.btnClosePopup)

            btnClosePopup?.setOnClickListener { hidePopup() }
            applyLlmBadge()
        } catch (e: Exception) {
            Log.e(TAG, "Error inflating overlay_wake_popup layout: ${e.message}")
        }
    }

    private fun updateCornerDotColor(color: Int) {
        currentDotColor = color
        cornerDotView?.let { dot ->
            val bg = dot.background as? GradientDrawable ?: GradientDrawable().apply {
                shape = GradientDrawable.OVAL
            }
            bg.setColor(color)
            dot.background = bg
        }
        updateCornerDotVisibility()
    }

    private fun updateCornerDotVisibility() {
        if (!hasOverlayPermission()) return
        handler.post {
            if (!isPopupShowing) showCornerDot() else hideCornerDot()
        }
    }

    private fun showCornerDot() {
        if (!hasOverlayPermission() || isPopupShowing || isAppInForeground()) return

        if (cornerDotView == null) {
            val density = context.resources.displayMetrics.density
            val sizePx = (12 * density).toInt()
            cornerDotView = View(context).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(currentDotColor)
                }
            }
            val marginPx = (16 * density).toInt()
            val params = WindowManager.LayoutParams(
                sizePx,
                sizePx,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.END
                x = marginPx
                y = marginPx
            }
            try {
                windowManager.addView(cornerDotView, params)
                isDotShowing = true
            } catch (e: Exception) {
                Log.e(TAG, "Failed to show corner dot: ${e.message}")
            }
        } else {
            (cornerDotView?.background as? GradientDrawable)?.setColor(currentDotColor)
        }
    }

    private fun hideCornerDot() {
        if (isDotShowing && cornerDotView != null) {
            try {
                windowManager.removeView(cornerDotView)
            } catch (e: Exception) {
                Log.e(TAG, "Failed to hide corner dot: ${e.message}")
            } finally {
                isDotShowing = false
                cornerDotView = null
            }
        }
    }

    fun destroy() {
        handler.removeCallbacks(autoHideRunnable)
        handler.removeCallbacks(hideSwitchNoticeRunnable)
        startOrbPulse(false)
        hidePopup()
        hideCornerDot()
    }
}
