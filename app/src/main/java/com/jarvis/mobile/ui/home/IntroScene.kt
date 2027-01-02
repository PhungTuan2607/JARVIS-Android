package com.jarvis.mobile.ui.home

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PointMode
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import java.nio.ByteBuffer
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/*
 * Cảnh mở app (thiết kế I1 — nhịp gốc 11.2s, khóa kích thước Orb 100%). Thời gian it tính bằng giây:
 *  0.3–1.6   vòng hạt hiện dần (giữ nguyên 100%), 0.9–2.15 gợn mạnh rồi lặng
 *  2.7–3.85  bầy hạt quét trái → phải, chữ J A R V I S lóe lên lần lượt theo bầy hạt
 *  3.85–4.2  bầy hạt về mép trái · 4.2–5.0 viết đủ JARVIS bằng hạt
 *  3.6–6.6   tiêu đề "JARVIS" + "Just A Rather Very Intelligent System" ở trên
 *  5.7–7.0   chữ tan ra nhẹ và đều (không phanh khựng, không phóng nhanh)
 *  6.2–9.5   5 nút menu bay ra đúng vị trí rồi mờ đi (vẽ trong JarvisHomeScreen)
 *  9.2–11.2  hạt ký ức, nhãn trạng thái, phụ đề hiện dần
 */
internal const val INTRO_END = 11.2f

/** Biến thể giữ trong process: cảnh mở chỉ chạy 1 lần mỗi lần mở app (không chạy lại khi xoay màn hình). */
internal object IntroGate { var played = false }

internal fun introSmooth(a: Float, b: Float, x: Float): Float {
    val k = ((x - a) / (b - a)).coerceIn(0f, 1f)
    return k * k * (3 - 2 * k)
}

private fun easeOut3(x: Float) = 1 - (1 - x).pow(3)

/** Giữ cố định kích thước vòng hạt 100% xuyên suốt intro → standby → mở menu. */
internal fun introOrbScale(@Suppress("UNUSED_PARAMETER") it: Float): Float = 1f

/** Độ gợn liên tục (không làm tròn bậc 0.1) để chuyển mượt sang Standby (wobble = 1.0). */
internal fun introWobble(it: Float): Float {
    val pulse = introSmooth(0.9f, 1.25f, it) * (1f - introSmooth(1.8f, 2.15f, it))
    val scanLift = introSmooth(2.6f, 3.0f, it) * (1f - introSmooth(5.8f, 6.6f, it))
    return 0.3f + 1.7f * pulse + 0.8f * scanLift + 0.7f * introSmooth(5.8f, 6.6f, it)
}

/** Bộ đệm tái sử dụng mỗi frame để tránh cấp phát Path / ArrayList liên tục khi vẽ intro. */
internal class IntroScratch {
    val ornatePath = Path()
    val lines = Array(8) { ArrayList<Offset>(256) }
    val dots = Array(4) { ArrayList<Offset>(256) }
    val tickPts = Array(4) { ArrayList<Offset>(64) }

    fun clear() {
        ornatePath.reset()
        lines.forEach { it.clear() }
        dots.forEach { it.clear() }
        tickPts.forEach { it.clear() }
    }
}

/** Các điểm tạo thành chữ JARVIS (toạ độ dp, tâm ở giữa chữ). */
internal class IntroText(val n: Int, val x: FloatArray, val y: FloatArray, val h: FloatArray, val w: Float)

internal fun buildIntroText(): IntroText? = try {
    val wPx = 320; val hPx = 96
    val bmp = Bitmap.createBitmap(wPx, hPx, Bitmap.Config.ALPHA_8)
    val c = Canvas(bmp)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        textSize = 64f
        style = Paint.Style.FILL_AND_STROKE
        strokeWidth = 2.4f
        strokeJoin = Paint.Join.ROUND
    }
    val word = "JARVIS"; val gap = 8f
    val ws = word.map { paint.measureText(it.toString()) }
    val sc = min(1.4f, 246f / (ws.sum() + gap * (word.length - 1)))
    // Chữ nghiêng (giống canvas setTransform(sc, 0, -0.26sc, sc, 28, 66))
    c.setMatrix(Matrix().apply { setValues(floatArrayOf(sc, -0.26f * sc, 28f, 0f, sc, 66f, 0f, 0f, 1f)) })
    var x = 0f
    word.forEachIndexed { i, ch -> c.drawText(ch.toString(), x, 0f, paint); x += ws[i] + gap }
    val buf = ByteBuffer.allocate(bmp.rowBytes * hPx)
    bmp.copyPixelsToBuffer(buf)
    val row = bmp.rowBytes
    fun a(xx: Int, yy: Int) = buf.get(yy * row + xx).toInt() and 0xFF
    var x0 = Int.MAX_VALUE; var x1 = Int.MIN_VALUE; var y0 = Int.MAX_VALUE; var y1 = Int.MIN_VALUE
    for (yy in 0 until hPx) for (xx in 0 until wPx) if (a(xx, yy) > 110) {
        x0 = min(x0, xx); x1 = max(x1, xx); y0 = min(y0, yy); y1 = max(y1, yy)
    }
    bmp.recycle()
    if (x1 < x0) null else {
        val mx = (x0 + x1) / 2f; val my = (y0 + y1) / 2f
        val px = ArrayList<Float>(); val py = ArrayList<Float>()
        var yy = y0.toFloat()
        while (yy <= y1) {
            var xx = x0.toFloat()
            while (xx <= x1) {
                val rx = xx.roundToInt(); val ry = yy.roundToInt()
                if (rx < wPx && ry < hPx && a(rx, ry) > 110) { px += rx - mx; py += ry - my }
                xx += 1.5f
            }
            yy += 2.4f
        }
        val n = px.size
        val h = FloatArray(n) { i -> val v = sin(i * 78.233 + 1.7) * 43758.5453; (v - floor(v)).toFloat() }
        IntroText(n, px.toFloatArray(), py.toFloatArray(), h, (x1 - x0).toFloat())
    }
} catch (_: Throwable) { null }

private fun hh(n: Float): Float { val v = sin(n * 12.9898) * 43758.5453; return (v - floor(v)).toFloat() }
private fun lerpI(a: Float, b: Float, k: Float) = a + (b - a) * k

/**
 * Vẽ lớp hiệu ứng cảnh mở (vòng hoa văn, bầy hạt, chữ JARVIS bằng hạt).
 * @param cx, cy tâm vòng hạt (px) · @param dp số px mỗi dp · @param tint màu trạng thái
 */
internal fun DrawScope.drawIntroScene(
    tp: IntroText?,
    it: Float,
    cx: Float,
    cy: Float,
    dp: Float,
    tint: Color,
    scratch: IntroScratch = IntroScratch(),
) {
    scratch.clear()
    val sm = ::introSmooth
    val pale = Color(0xFFD2EBFF)
    val r1 = 126f * dp

    // Vòng hoa văn quanh lõi cầu
    val orn = 0.24f * sm(1.0f, 2.0f, it) * (1 - sm(5.8f, 6.6f, it))
    if (orn > 0.01f) {
        val path = scratch.ornatePath
        for (i in 0..144) {
            val a = i / 144f * 2 * PI.toFloat()
            val r = 0.5f * r1 + 3.4f * dp * abs(sin(a * 6 + it * 0.35f))
            val x = cx + cos(a) * r; val y = cy + sin(a) * r
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        drawPath(path, tint.copy(alpha = orn), style = Stroke(width = dp))
    }
    if (tp == null) return

    val tw = tp.w * dp
    val left = cx - tw / 2
    val p0 = 2.7f; val p1 = 3.85f
    val w0 = 4.2f; val w1 = 5.0f
    val dStart = 5.7f; val dEnd = 7.0f

    // Vệt sáng dưới chữ khi viết xong
    val pres = sm(4.3f, 5.0f, it) * (1 - sm(5.7f, 6.5f, it))
    if (pres > 0.01f) {
        translate(cx, cy) {
            scale(1f, 0.3f, pivot = Offset.Zero) {
                drawCircle(
                    Brush.radialGradient(listOf(tint.copy(alpha = 0.2f * pres), tint.copy(alpha = 0f)), center = Offset.Zero, radius = tw * 0.62f),
                    radius = tw * 0.62f, center = Offset.Zero,
                )
            }
        }
    }

    // Đầu bầy hạt
    val xl = left - 10 * dp; val xr = left + tw + 10 * dp
    val hx: Float; val hy: Float
    when {
        it < p0 -> { hx = xl; hy = cy + 6 * dp }
        it < p1 -> { val k = (it - p0) / (p1 - p0); hx = lerpI(xl, xr, k); hy = cy + sin(k * 9) * 4 * dp }
        it < w0 -> { hx = lerpI(xr, left - 6 * dp, sm(p1 + 0.04f, w0, it)); hy = cy }
        else -> { hx = left - 6 * dp + (tw + 12 * dp) * ((it - w0) / (w1 - w0)).coerceIn(0f, 1f); hy = cy }
    }
    val sa = sm(2.5f, 2.8f, it) * (1 - sm(w1, w1 + 0.5f, it)) *
        (1 - 0.85f * sm(3.75f, 3.9f, it) * (1 - sm(4.0f, 4.15f, it)))
    if (sa > 0.01f) {
        val wide = if (it < w0) 1.3f else 0.65f
        for (i in 0 until 72) {
            val a0 = hh(i * 3.7f) * 6.283f + it * (0.9f + hh(i.toFloat()) * 1.5f)
            val rr = hh(i * 5.1f + 1).pow(0.7f) * (if (it < w0) 15f else 9f) * dp
            val col = if (i % 4 != 0) tint else pale
            drawCircle(
                col.copy(alpha = sa * (0.3f + 0.5f * hh(i * 2.3f))),
                radius = (0.7f + hh(i * 1.9f) * 0.9f) * dp,
                center = Offset(hx + cos(a0) * rr * wide, hy + sin(a0) * rr * 0.8f),
            )
        }
        val glow = 5 * dp * 4.5f
        drawCircle(Brush.radialGradient(listOf(tint.copy(alpha = sa * 0.4f), tint.copy(alpha = 0f)), center = Offset(hx, hy), radius = glow), glow, Offset(hx, hy))
        drawCircle(tint.copy(alpha = sa * 0.9f), 5 * dp, Offset(hx, hy))
    }

    if (it > dEnd + 0.2f) return

    // Chữ JARVIS: lóe theo bầy hạt khi quét, bay vào thành nét, tan ra có quán tính + xoáy nhẹ
    val pass = it >= p0 - 0.2f && it <= p1 + 0.25f
    val lines = scratch.lines
    val dots = scratch.dots
    for (i in 0 until tp.n) {
        val h = tp.h[i]
        val tx = cx + tp.x[i] * dp; val ty = cy + tp.y[i] * dp
        val st = w0 + ((tp.x[i] + tp.w / 2) / tp.w).coerceIn(0f, 1f) * (w1 - w0) - 0.1f + h * 0.05f
        val k = sm(st, st + 0.28f + 0.12f * h, it)
        var x = 0f; var y = 0f; var a = 0f; var tickLen = 0f
        if (k > 0) {
            val e = easeOut3(k)
            x = lerpI(tx - 20 * dp + (hh(i + 9f) - 0.5f) * 16 * dp, tx, e)
            y = lerpI(cy + (hh(i + 17f) - 0.5f) * 44 * dp, ty, e) + sin(k * PI.toFloat()) * (hh(i + 29f) - 0.5f) * 14 * dp
            a = 0.25f + 0.75f * k
            tickLen = if (k > 0.97f) 1.7f * dp else 0f
        } else if (pass) {
            val dx = (hx - tx) / dp
            val w = sm(-12f, 4f, dx) * (1 - sm(10f, 44f, dx))
            if (w > 0.02f && hh(i * 1.7f + floor(it * 24)) < 0.35f + 0.65f * w) {
                x = tx + (hh(i + 5f) - 0.5f) * 2.5f * dp * (1 - w); y = ty; a = 0.9f * w; tickLen = 1.7f * dp
            }
        }
        if (a <= 0f) continue
        if (it > dStart) {
            val delay = h * 0.24f
            val lin = ((it - (dStart + delay)) / (dEnd - dStart - delay)).coerceIn(0f, 1f)
            if (lin > 0f) {
                // Trôi ra nhẹ và đều (không phóng nhanh đột ngột, không phanh khựng ở cuối)
                val drift = lin * 0.72f + (1f - (1f - lin).pow(2)) * 0.28f
                val baseAng = atan2(tp.y[i], tp.x[i]) + (hh(i + 41f) - 0.5f) * 0.9f
                val swirl = lin * 0.22f * (if (i % 2 == 0) 1f else -1f)
                val ang = baseAng + swirl
                val d = (38f + 102f * hh(i + 53f)) * dp * drift
                x += cos(ang) * d
                y += sin(ang) * d - lin * 10f * dp * (0.4f + 0.6f * h)
                a *= (1f - lin).pow(1.25f)
                tickLen *= (1f - lin * 1.6f).coerceIn(0f, 1f)
            }
        }
        if (a <= 0.01f) continue
        if (tickLen > 0.25f) {
            val sh = 0.5f + 0.5f * sin(tp.x[i] * 0.045f - it * 5.5f)
            y += sin(tp.x[i] * 0.09f + it * 7 + tp.y[i] * 0.7f) * 0.8f * dp
            val b = (if (sh > 0.62f) 4 else 0) + min(3, floor(a * 3.99f).toInt())
            lines[b] += Offset(x - tickLen, y); lines[b] += Offset(x + tickLen, y)
        } else {
            dots[min(3, floor(a * 3.99f).toInt())] += Offset(x, y)
        }
    }
    val lineBlue = Color(0xFF6EC3FF); val lineHi = Color(0xFFD7F0FF)
    lines.forEachIndexed { b, pts ->
        if (pts.isEmpty()) return@forEachIndexed
        val base = if (b >= 4) lineHi else lineBlue
        drawPoints(pts, PointMode.Lines, base.copy(alpha = min(1f, 0.22f + 0.24f * (b and 3))), strokeWidth = 1.1f * dp, cap = StrokeCap.Round)
    }
    dots.forEachIndexed { b, pts ->
        if (pts.isEmpty()) return@forEachIndexed
        drawPoints(pts, PointMode.Points, Color(0xFFBEE4FF).copy(alpha = (b + 0.5f) / 4f), strokeWidth = 2 * dp, cap = StrokeCap.Round)
    }
}
