package com.jarvis.mobile.overlay

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import kotlin.math.abs
import kotlin.math.sin

/**
 * Lightweight 5-bar animated waveform for the Dynamic Island overlay.
 * Responds to live microphone level (Listening) or runs a gentle synthetic wave (Speaking).
 */
class JarvisWaveformView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private val barCount = 5
    private val barHeights = FloatArray(barCount) { 0.25f }
    private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF9B5AFF.toInt()
        style = Paint.Style.FILL
    }
    private val rect = RectF()

    private var accentColor: Int = 0xFF9B5AFF.toInt()
    private var targetLevel: Float = 0f
    private var isAnimatingMode: Boolean = false
    private var isSyntheticWave: Boolean = false
    private var phase: Float = 0f

    private val tickRunnable = object : Runnable {
        override fun run() {
            if (!isAnimatingMode) return
            phase += 0.35f
            for (i in 0 until barCount) {
                val baseWave = abs(sin(phase + i * 0.85f))
                val goal = if (isSyntheticWave) {
                    (0.28f + baseWave * 0.72f).coerceIn(0.2f, 1f)
                } else {
                    val lv = targetLevel.coerceIn(0.08f, 1f)
                    (0.20f + baseWave * lv * 0.85f).coerceIn(0.18f, 1f)
                }
                barHeights[i] += (goal - barHeights[i]) * 0.45f
            }
            invalidate()
            postDelayed(this, 45L)
        }
    }

    fun setBarColor(color: Int) {
        accentColor = color
        barPaint.color = color
        invalidate()
    }

    fun setAudioLevel(level: Float) {
        targetLevel = level.coerceIn(0f, 1f)
    }

    fun setMode(active: Boolean, synthetic: Boolean = false) {
        isSyntheticWave = synthetic
        if (active && !isAnimatingMode) {
            isAnimatingMode = true
            removeCallbacks(tickRunnable)
            post(tickRunnable)
        } else if (!active && isAnimatingMode) {
            isAnimatingMode = false
            removeCallbacks(tickRunnable)
            for (i in 0 until barCount) barHeights[i] = 0.22f
            invalidate()
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val density = resources.displayMetrics.density
        val barWidth = 3f * density
        val gap = 3f * density
        val totalWidth = barCount * barWidth + (barCount - 1) * gap
        val startX = (w - totalWidth) / 2f
        val radius = barWidth / 2f

        for (i in 0 until barCount) {
            val bh = (h * barHeights[i]).coerceAtLeast(barWidth)
            val left = startX + i * (barWidth + gap)
            val top = (h - bh) / 2f
            rect.set(left, top, left + barWidth, top + bh)
            canvas.drawRoundRect(rect, radius, radius, barPaint)
        }
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        isAnimatingMode = false
        removeCallbacks(tickRunnable)
    }
}
