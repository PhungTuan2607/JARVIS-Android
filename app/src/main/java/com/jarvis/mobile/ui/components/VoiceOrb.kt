package com.jarvis.mobile.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.jarvis.mobile.ui.theme.JarvisTheme
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** Trạng thái hiển thị của vòng hạt, ánh xạ từ JarvisState. */
enum class OrbState { Standby, Listening, Thinking, Speaking, Muted, Error, Offline, LocalOnly, WaitingApproval }

/** Kiểu lõi: lưới lục giác phẳng, hoặc quả cầu tổ ông xoay 3D. */
enum class OrbCore { Flat, Sphere }

val JarvisBlue = Color(0xFF3FA9FF)
private val MutedGray = Color(0xFF35506E)
private val ErrorRed = Color(0xFFFF5A5A)

/**
 * Vòng hạt giọng nói (phương án E1): vòng ngoài 5 lớp gợn mạnh + hạt văng theo âm lượng,
 * vòng trong mảnh, lõi lưới lục giác sáng lên khi có tiếng.
 *
 * @param level  mức âm 0..1 từ mic (Listening/Standby). Speaking mà level ~ 0 thì tự tạo nhịp giả lập.
 * @param tint   màu chính của vòng.
 * @param wobble hệ số độ gợn (1 = như bản thiết kế; 0.5 dịu hơn, 1.5 mạnh hơn).
 */
@Composable
fun VoiceOrb(
    level: Float,
    state: OrbState,
    modifier: Modifier = Modifier,
    size: Dp = 340.dp,
    tint: Color = JarvisBlue,
    wobble: Float = 1f,
    core: OrbCore = OrbCore.Sphere,
) {
    val time by rememberInfiniteTransition(label = "orb").animateFloat(
        initialValue = 0f,
        targetValue = 1000f,
        animationSpec = infiniteRepeatable(tween(1_000_000, easing = LinearEasing)),
        label = "time",
    ) // đơn vị: giây

    val smooth by animateFloatAsState(
        targetValue = level.coerceIn(0f, 1f),
        animationSpec = spring(stiffness = Spring.StiffnessMedium),
        label = "level",
    )
    val color by animateColorAsState(
        when (state) {
            OrbState.Error -> ErrorRed
            OrbState.Muted -> MutedGray
            else -> tint
        },
        label = "color",
    )

    Spacer(
        modifier
            .size(size)
            .semantics { contentDescription = "Vòng hiển thị giọng nói: ${state.name}" }
            .drawWithCache {
                val c = Offset(this.size.width / 2f, this.size.height / 2f)
                val r = this.size.minDimension / 2f * 0.74f
                val coreR = r * 0.36f
                val hexPath = buildHexMesh(c, coreR, hexSize = r * 0.055f)
                val corePath = Path().apply {
                    addOval(Rect(c.x - coreR, c.y - coreR, c.x + coreR, c.y + coreR))
                }
                val px = 1.dp.toPx()

                onDrawBehind {
                    val t = time
                    val e = (energy(state, smooth, t) * wobble).coerceIn(0f, 1f)

                    // Quầng sáng nền
                    drawCircle(
                        Brush.radialGradient(
                            listOf(color.copy(alpha = 0.10f + 0.22f * e), Color.Transparent),
                            center = c, radius = r * 1.35f,
                        ),
                        radius = r * 1.35f, center = c,
                    )

                    // Vòng ngoài: 5 lớp gợn lệch pha
                    for (layer in 0 until 5) {
                        drawPath(
                            wobblePath(c, r * (1f - layer * 0.025f), t, e, layer * 1.3f),
                            color.copy(alpha = 0.55f - layer * 0.09f),
                            style = Stroke(width = (2.2f - layer * 0.35f) * px),
                        )
                    }

                    // Hạt bám theo vòng ngoài, văng xa khi có tiếng
                    val n = 320
                    val frame = floor(t * 8f).toInt() % 60
                    for (i in 0 until n) {
                        val a = (i.toFloat() / n) * 2f * PI.toFloat()
                        val j = hash(i * 7 + frame)
                        val rr = radiusAt(a, r, t, e, 0f) + (j - 0.5f) * r * (0.03f + 0.16f * e)
                        drawCircle(
                            color.copy(alpha = (0.25f + 0.55f * j * (0.4f + e)).coerceAtMost(1f)),
                            radius = (0.6f + 1.0f * j) * px,
                            center = Offset(c.x + cos(a) * rr, c.y + sin(a) * rr),
                        )
                    }

                    // Vòng trong (gợn nhẹ) và vòng bao lõi
                    val innerR = radiusAt(0.5f, r * 0.6f, t, e, 9f)
                    drawCircle(color.copy(alpha = 0.30f), innerR, c, style = Stroke(1f * px))
                    drawCircle(color.copy(alpha = 0.15f), coreR * 1.12f, c, style = Stroke(1f * px))

                    // Thinking: 3 cung quay
                    if (state == OrbState.Thinking) {
                        val start = (t * 140f) % 360f
                        val ir = r * 0.6f
                        for (k in 0 until 3) {
                            drawArc(
                                color.copy(alpha = 0.85f),
                                startAngle = start + k * 120f, sweepAngle = 38f,
                                useCenter = false,
                                topLeft = Offset(c.x - ir, c.y - ir),
                                size = Size(ir * 2, ir * 2),
                                style = Stroke(2.5f * px),
                            )
                        }
                    }

                    if (core == OrbCore.Sphere) {
                        drawHoneycombSphere(c, coreR * 1.06f, t, e, color, px)
                    } else {
                        // Lõi lưới lục giác
                        clipPath(corePath) {
                            drawCircle(
                                Brush.radialGradient(
                                    listOf(color.copy(alpha = 0.12f + 0.30f * e), Color.Transparent),
                                    center = c, radius = coreR,
                                ),
                                radius = coreR, center = c,
                            )
                            drawPath(hexPath, color.copy(alpha = 0.18f + 0.50f * e), style = Stroke(0.8f * px))
                        }
                    }
                }
            }
    )
}

/** Quả cầu tổ ông (kiểu quả bóng đá, không có cực) xoay chậm, đều một chiều; mặt trước sáng hơn, mặt sau mờ. Giọng nói chỉ làm sáng hơn, không đổi tốc độ. */
private fun DrawScope.drawHoneycombSphere(
    c: Offset, rs: Float, t: Float, e: Float, color: Color, px: Float,
) {
    val rot = t * 0.25f // xoay đều, khoảng 25 giây một vòng
    val tilt = 0.38f
    val ct = cos(tilt); val st = sin(tilt)

    // Thân cầu: sáng lệch góc trên trái để có khối 3D
    drawCircle(
        Brush.radialGradient(
            0f to color.copy(alpha = 0.30f + 0.25f * e),
            0.6f to color.copy(alpha = 0.08f + 0.10f * e),
            1f to color.copy(alpha = 0.02f),
            center = Offset(c.x - rs * 0.35f, c.y - rs * 0.35f), radius = rs * 1.3f,
        ),
        radius = rs, center = c,
    )

    // Lưới tổ ông chia đều (kiểu quả bóng đá), không có cực nên không chụm/méo ở đâu cả
    val buckets = Array(4) { Path() }
    val ed = HoneycombMesh.edges
    val cr = cos(rot); val sr = sin(rot)
    var i = 0
    while (i < ed.size) {
        // Điểm 1
        var x = ed[i]; var y = ed[i + 1]; var z = ed[i + 2]
        var xr = x * cr + z * sr; var zr = -x * sr + z * cr
        val ax = c.x + xr * rs; val ay = c.y - (y * ct - zr * st) * rs; val az = y * st + zr * ct
        // Điểm 2
        x = ed[i + 3]; y = ed[i + 4]; z = ed[i + 5]
        xr = x * cr + z * sr; zr = -x * sr + z * cr
        val bx = c.x + xr * rs; val by = c.y - (y * ct - zr * st) * rs; val bz = y * st + zr * ct
        val zAvg = (az + bz) / 2f
        val b = when { zAvg < 0f -> 0; zAvg < 0.4f -> 1; zAvg < 0.75f -> 2; else -> 3 }
        buckets[b].moveTo(ax, ay)
        buckets[b].lineTo(bx, by)
        i += 6
    }
    val alphas = floatArrayOf(0.07f, 0.22f + 0.2f * e, 0.38f + 0.3f * e, 0.55f + 0.4f * e)
    for (b in 0 until 4) {
        drawPath(
            buckets[b], color.copy(alpha = alphas[b].coerceAtMost(1f)),
            style = Stroke(width = (if (b == 0) 0.5f else 0.7f + 0.25f * b) * px),
        )
    }
    // Viền và điểm bóng
    drawCircle(color.copy(alpha = 0.45f + 0.3f * e), rs, c, style = Stroke(1.2f * px))
    val hl = Offset(c.x - rs * 0.4f, c.y - rs * 0.45f)
    drawCircle(
        Brush.radialGradient(listOf(Color.White.copy(alpha = 0.20f), Color.Transparent), center = hl, radius = rs * 0.4f),
        radius = rs, center = c,
    )
}

/**
 * Lưới tổ ông trên mặt cầu đơn vị: đối ngẫu của khối 20 mặt chia nhỏ (đa diện Goldberg),
 * gồm các ô lục giác đều nhau và 12 ô ngũ giác, không có cực.
 * edges: mỗi cạnh 6 số (x1, y1, z1, x2, y2, z2). Tính một lần.
 */
private object HoneycombMesh {
    val edges: FloatArray by lazy { build(FREQUENCY) }
    private const val FREQUENCY = 3 // tăng lên 4 nếu muốn ô nhỏ và dày hơn

    private fun build(f: Int): FloatArray {
        val g = ((1 + sqrt(5.0)) / 2).toFloat()
        val v = arrayOf(
            floatArrayOf(-1f, g, 0f), floatArrayOf(1f, g, 0f), floatArrayOf(-1f, -g, 0f), floatArrayOf(1f, -g, 0f),
            floatArrayOf(0f, -1f, g), floatArrayOf(0f, 1f, g), floatArrayOf(0f, -1f, -g), floatArrayOf(0f, 1f, -g),
            floatArrayOf(g, 0f, -1f), floatArrayOf(g, 0f, 1f), floatArrayOf(-g, 0f, -1f), floatArrayOf(-g, 0f, 1f),
        )
        val faces = arrayOf(
            intArrayOf(0, 11, 5), intArrayOf(0, 5, 1), intArrayOf(0, 1, 7), intArrayOf(0, 7, 10), intArrayOf(0, 10, 11),
            intArrayOf(1, 5, 9), intArrayOf(5, 11, 4), intArrayOf(11, 10, 2), intArrayOf(10, 7, 6), intArrayOf(7, 1, 8),
            intArrayOf(3, 9, 4), intArrayOf(3, 4, 2), intArrayOf(3, 2, 6), intArrayOf(3, 6, 8), intArrayOf(3, 8, 9),
            intArrayOf(4, 9, 5), intArrayOf(2, 4, 11), intArrayOf(6, 2, 10), intArrayOf(8, 6, 7), intArrayOf(9, 8, 1),
        )
        fun norm(p: FloatArray): FloatArray {
            val l = sqrt(p[0] * p[0] + p[1] * p[1] + p[2] * p[2])
            return floatArrayOf(p[0] / l, p[1] / l, p[2] / l)
        }
        val pts = ArrayList<FloatArray>()
        val index = HashMap<Triple<Int, Int, Int>, Int>()
        fun idx(p: FloatArray): Int {
            val n = norm(p)
            val key = Triple((n[0] * 1000).roundToInt(), (n[1] * 1000).roundToInt(), (n[2] * 1000).roundToInt())
            return index.getOrPut(key) { pts.add(n); pts.size - 1 }
        }
        // 1) Chia mỗi mặt tam giác thành f*f tam giác nhỏ, đẩy lên mặt cầu
        val tris = ArrayList<IntArray>()
        for (fc in faces) {
            val a = v[fc[0]]; val b = v[fc[1]]; val c = v[fc[2]]
            fun p(i: Int, j: Int) = idx(FloatArray(3) { k -> a[k] + (b[k] - a[k]) * i / f + (c[k] - a[k]) * j / f })
            for (i in 0 until f) for (j in 0 until f - i) {
                tris.add(intArrayOf(p(i, j), p(i + 1, j), p(i, j + 1)))
                if (i + j < f - 1) tris.add(intArrayOf(p(i + 1, j), p(i + 1, j + 1), p(i, j + 1)))
            }
        }
        // 2) Đối ngẫu: tâm mỗi tam giác là một đỉnh tổ ông; hai tam giác chung cạnh → một cạnh tổ ông
        val cent = tris.map { t -> norm(FloatArray(3) { k -> pts[t[0]][k] + pts[t[1]][k] + pts[t[2]][k] }) }
        val edgeTris = HashMap<Long, MutableList<Int>>()
        tris.forEachIndexed { ti, t ->
            for (e in 0 until 3) {
                val u = t[e]; val w = t[(e + 1) % 3]
                val key = (minOf(u, w).toLong() shl 32) or maxOf(u, w).toLong()
                edgeTris.getOrPut(key) { mutableListOf() }.add(ti)
            }
        }
        val out = ArrayList<Float>(edgeTris.size * 6)
        for (list in edgeTris.values) if (list.size == 2) {
            cent[list[0]].forEach { out.add(it) }
            cent[list[1]].forEach { out.add(it) }
        }
        return out.toFloatArray()
    }
}

/** Độ "sống" 0..1 theo trạng thái. */
private fun energy(state: OrbState, level: Float, t: Float): Float = when (state) {
    OrbState.Standby -> 0.12f + 0.08f * sin(t * 1.6f) + level * 0.4f
    OrbState.Listening -> 0.15f + level * 0.85f
    OrbState.Thinking -> 0.35f + 0.08f * sin(t * 4f)
    OrbState.Speaking -> if (level > 0.02f) 0.2f + level * 0.8f
        else 0.3f + 0.7f * abs(sin(t * 7.3f) * sin(t * 2.1f + 1f)) // nhịp giả lập
    OrbState.Muted -> 0f
    OrbState.Error -> 0.2f
    OrbState.Offline -> 0.05f
    OrbState.LocalOnly -> 0.15f + 0.05f * sin(t * 2f)
    OrbState.WaitingApproval -> 0.3f + 0.1f * sin(t * 3f)
}.coerceIn(0f, 1f)

private fun radiusAt(a: Float, base: Float, t: Float, e: Float, s: Float): Float {
    val n = sin(2 * a + t * 0.9f + s) * 0.30f +
        sin(3 * a - t * 1.7f + s * 2) * 0.28f +
        sin(5 * a + t * 2.9f + s * 3) * 0.22f +
        sin(7 * a - t * 4.1f + s) * 0.12f +
        sin(11 * a + t * 6.3f + s * 4) * 0.08f
    return base * (1f + n * (0.03f + 0.22f * e))
}

private fun wobblePath(c: Offset, base: Float, t: Float, e: Float, seed: Float): Path {
    val path = Path()
    val steps = 180
    for (i in 0..steps) {
        val a = (i.toFloat() / steps) * 2f * PI.toFloat()
        val rr = radiusAt(a, base, t, e, seed)
        val x = c.x + cos(a) * rr
        val y = c.y + sin(a) * rr
        if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
    }
    path.close()
    return path
}

private fun buildHexMesh(c: Offset, radius: Float, hexSize: Float): Path {
    val path = Path()
    val h = sqrt(3f) * hexSize
    val cols = (radius / (1.5f * hexSize)).toInt() + 2
    val rows = (radius / h).toInt() + 2
    for (col in -cols..cols) {
        for (row in -rows..rows) {
            val x = c.x + col * 1.5f * hexSize
            val y = c.y + row * h + if (col % 2 != 0) h / 2f else 0f
            if (hypot(x - c.x, y - c.y) > radius + hexSize) continue
            for (k in 0..6) {
                val a = (PI / 3 * k).toFloat()
                val px = x + cos(a) * hexSize
                val py = y + sin(a) * hexSize
                if (k == 0) path.moveTo(px, py) else path.lineTo(px, py)
            }
        }
    }
    return path
}

private fun hash(i: Int): Float {
    val v = sin(i * 12.9898f) * 43758.547f
    return v - floor(v)
}

