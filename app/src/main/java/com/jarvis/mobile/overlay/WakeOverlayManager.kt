package com.jarvis.mobile.overlay

import android.content.Context
import android.content.Intent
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
import android.widget.TextView
import com.jarvis.mobile.R
import com.jarvis.mobile.voice.service.JarvisState

/**
 * Manages SYSTEM_ALERT_WINDOW overlays:
 * 1. Wake Popup Overlay: floating banner showing live user/Jarvis subtitles & state indicator.
 * 2. Corner Dot Overlay: 12dp dot on top-right corner indicating session state
 *    (Green = Owner, White = Public, Red = Verifying).
 */
class WakeOverlayManager(private val context: Context) {

    companion object {
        private const val TAG = "WakeOverlayManager"
        private const val AUTO_HIDE_DELAY_MS = 3000L

        // Colors for Corner Dot
        const val COLOR_GREEN = 0xFF22C55E.toInt() // Owner active
        const val COLOR_WHITE = 0xFFFFFFFF.toInt() // Public
        const val COLOR_RED = 0xFFEF4444.toInt()   // Verifying
    }

    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val handler = Handler(Looper.getMainLooper())

    // Popup View & Views
    private var popupView: View? = null
    private var tvStatusIndicator: TextView? = null
    private var tvUserSubtitle: TextView? = null
    private var tvJarvisSubtitle: TextView? = null
    private var btnClosePopup: View? = null
    private var isPopupShowing = false

    // Corner Dot View
    private var cornerDotView: View? = null
    private var isDotShowing = false
    private var currentDotColor = COLOR_WHITE

    // Auto-hide Runnable for Popup
    private val autoHideRunnable = Runnable {
        hidePopup()
    }

    /**
     * Checks if SYSTEM_ALERT_WINDOW permission is granted.
     */
    fun hasOverlayPermission(): Boolean {
        return Settings.canDrawOverlays(context)
    }

    /**
     * Requests SYSTEM_ALERT_WINDOW permission if not granted.
     */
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

    /**
     * Updates overlay state based on JarvisState and session verification parameters.
     */
    fun updateState(
        state: JarvisState,
        isVerifying: Boolean,
        isOwnerActive: Boolean
    ) {
        if (!hasOverlayPermission()) {
            return
        }

        handler.post {
            // 1. Calculate Corner Dot Color
            val newDotColor = when {
                isVerifying -> COLOR_RED
                isOwnerActive -> COLOR_GREEN
                else -> COLOR_WHITE
            }
            updateCornerDotColor(newDotColor)

            // 2. Handle Popup State
            when (state) {
                is JarvisState.Listening -> {
                    handler.removeCallbacks(autoHideRunnable)
                    showPopup()
                    setStatusIndicator("🎤 Đang nghe...")
                    val userText = state.partialText
                    setUserSubtitle(if (userText.isNotBlank()) "Bạn: $userText" else "Bạn: ...")
                }

                is JarvisState.Thinking -> {
                    handler.removeCallbacks(autoHideRunnable)
                    showPopup()
                    setStatusIndicator("💭 Đang suy nghĩ...")
                    val promptText = state.prompt
                    if (promptText.isNotBlank()) {
                        setJarvisSubtitle("JARVIS: $promptText")
                    }
                }

                is JarvisState.Speaking -> {
                    handler.removeCallbacks(autoHideRunnable)
                    showPopup()
                    setStatusIndicator("🔊 Đang trả lời...")
                    if (state.text.isNotBlank()) {
                        setJarvisSubtitle("JARVIS: ${state.text}")
                    }
                }

                is JarvisState.Handoff -> {
                    handler.removeCallbacks(autoHideRunnable)
                    showPopup()
                    setStatusIndicator("⚡ J.A.R.V.I.S")
                    setUserSubtitle("Bạn: ...")
                    setJarvisSubtitle("")
                }

                is JarvisState.WaitingApproval -> {
                    handler.removeCallbacks(autoHideRunnable)
                    showPopup()
                    setStatusIndicator("⚠️ Chờ xác nhận")
                    setJarvisSubtitle(state.message.ifBlank { state.pendingActionName })
                }

                is JarvisState.Error -> {
                    showPopup()
                    setStatusIndicator("⚠️ Lỗi")
                    setJarvisSubtitle(state.message)
                    scheduleAutoHide()
                }

                is JarvisState.Standby, is JarvisState.Muted -> {
                    if (isPopupShowing) {
                        setStatusIndicator("✓ Hoàn thành")
                        scheduleAutoHide()
                    } else {
                        updateCornerDotVisibility()
                    }
                }

                else -> {
                    if (isPopupShowing) {
                        scheduleAutoHide()
                    } else {
                        updateCornerDotVisibility()
                    }
                }
            }
        }
    }

    private fun setStatusIndicator(status: String) {
        tvStatusIndicator?.text = status
    }

    fun setUserSubtitle(text: String) {
        if (!hasOverlayPermission()) return
        handler.post {
            tvUserSubtitle?.text = text
            if (text.isNotBlank() && !isPopupShowing) {
                showPopup()
            }
        }
    }

    fun setJarvisSubtitle(text: String) {
        if (!hasOverlayPermission()) return
        handler.post {
            tvJarvisSubtitle?.text = text
            if (text.isNotBlank() && !isPopupShowing) {
                showPopup()
            }
        }
    }

    private fun scheduleAutoHide() {
        handler.removeCallbacks(autoHideRunnable)
        handler.postDelayed(autoHideRunnable, AUTO_HIDE_DELAY_MS)
    }

    /**
     * Shows the Wake Popup Overlay and hides the Corner Dot.
     */
    fun showPopup() {
        if (!hasOverlayPermission()) return
        handler.post {
            if (popupView == null) {
                createPopupView()
            }

            if (!isPopupShowing && popupView != null) {
                try {
                    val density = context.resources.displayMetrics.density
                    val params = WindowManager.LayoutParams(
                        WindowManager.LayoutParams.MATCH_PARENT,
                        WindowManager.LayoutParams.WRAP_CONTENT,
                        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                        PixelFormat.TRANSLUCENT
                    ).apply {
                        gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                        y = (40 * density).toInt()
                    }

                    windowManager.addView(popupView, params)
                    isPopupShowing = true
                    Log.i(TAG, "Wake popup overlay shown")
                } catch (e: Exception) {
                    Log.e(TAG, "Failed to show popup overlay: ${e.message}")
                }
            }

            // Hide Corner Dot when popup is visible
            hideCornerDot()
        }
    }

    /**
     * Hides the Wake Popup Overlay and restores the Corner Dot.
     */
    fun hidePopup() {
        handler.post {
            handler.removeCallbacks(autoHideRunnable)
            if (isPopupShowing && popupView != null) {
                try {
                    windowManager.removeView(popupView)
                    Log.i(TAG, "Wake popup overlay hidden")
                } catch (e: Exception) {
                    Log.e(TAG, "Failed to hide popup overlay: ${e.message}")
                } finally {
                    isPopupShowing = false
                }
            }
            popupView = null

            // Show Corner Dot when popup is hidden
            updateCornerDotVisibility()
        }
    }

    private fun createPopupView() {
        try {
            val inflater = LayoutInflater.from(context)
            popupView = inflater.inflate(R.layout.overlay_wake_popup, null)
            tvStatusIndicator = popupView?.findViewById(R.id.tvStatusIndicator)
            tvUserSubtitle = popupView?.findViewById(R.id.tvUserSubtitle)
            tvJarvisSubtitle = popupView?.findViewById(R.id.tvJarvisSubtitle)
            btnClosePopup = popupView?.findViewById(R.id.btnClosePopup)

            btnClosePopup?.setOnClickListener {
                hidePopup()
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error inflating overlay_wake_popup layout: ${e.message}")
        }
    }

    /**
     * Corner Dot Overlay Implementation
     */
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
            if (!isPopupShowing) {
                showCornerDot()
            } else {
                hideCornerDot()
            }
        }
    }

    private fun showCornerDot() {
        if (!hasOverlayPermission() || isPopupShowing) return

        if (cornerDotView == null) {
            val density = context.resources.displayMetrics.density
            val sizePx = (12 * density).toInt()

            cornerDotView = View(context).apply {
                val bg = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(currentDotColor)
                }
                background = bg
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
                Log.d(TAG, "Corner dot overlay shown with color $currentDotColor")
            } catch (e: Exception) {
                Log.e(TAG, "Failed to show corner dot: ${e.message}")
            }
        } else {
            val bg = cornerDotView?.background as? GradientDrawable
            bg?.setColor(currentDotColor)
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
        hidePopup()
        hideCornerDot()
    }
}
