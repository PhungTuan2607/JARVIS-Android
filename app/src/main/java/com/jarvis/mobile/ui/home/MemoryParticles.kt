package com.jarvis.mobile.ui.home

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import com.jarvis.mobile.domain.model.ChatMessage
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** Số tin cũ tối đa bay quanh vòng hạt. */
internal const val MAX_ORBIT = 8

internal class MemoryParticle(val id: Long, val fromUser: Boolean) {
    var angle = Float.NaN      // góc trên quỹ đạo, NaN = chưa gán
    var arrive = 1f            // 0..1, < 1 = đang bay từ phụ đề lên quỹ đạo
    var delay = 0f             // giây chờ trước khi bắt đầu bay lên
    var from = Offset.Zero     // điểm xuất phát (vị trí dòng phụ đề)
    var alpha = 1f             // dùng cho hạt đang tan biến
}

/**
 * Trạng thái các "hạt ký ức". Không phải snapshot state: được cập nhật mỗi khung hình
 * trong vòng withFrameNanos và chỉ được đọc trong DrawScope, tất cả trên main thread.
 */
internal class MemoryField {
    var live: List<MemoryParticle> = emptyList()
        private set
    val dying = ArrayList<MemoryParticle>()
    private var initialized = false

    /** Đồng bộ với danh sách tin cũ. Tin mới xuất hiện sẽ bay lên từ vị trí phụ đề nếu animate = true. */
    fun sync(orbit: List<ChatMessage>, userFrom: Offset, replyFrom: Offset, animate: Boolean) {
        val byId = live.associateBy { it.id }
        val ids = orbit.mapTo(HashSet()) { it.id }
        live.filter { it.id !in ids }.forEach { if (!it.angle.isNaN()) dying += it }
        live = orbit.map { m ->
            byId[m.id] ?: MemoryParticle(m.id, m.fromUser).apply {
                if (animate && initialized) {
                    arrive = 0f
                    from = if (m.fromUser) userFrom else replyFrom
                    delay = if (m.fromUser) 0f else 0.12f
                }
            }
        }
        initialized = true
    }

    fun step(dt: Float) {
        val n = live.size
        live.forEachIndexed { i, pt ->
            val target = (-PI / 2 + (i + 0.5) / n * 2 * PI).toFloat()
            pt.angle = if (pt.angle.isNaN()) target else pt.angle + (target - pt.angle) * min(1f, dt * 2.5f)
            if (pt.arrive < 1f) {
                if (pt.delay > 0f) pt.delay -= dt else pt.arrive = min(1f, pt.arrive + dt / 1.1f)
            }
        }
        dying.forEach { it.alpha -= dt * 0.9f }
        dying.removeAll { it.alpha <= 0f }
    }
}

/** Vị trí đã đo (toạ độ trong khung màn hình chính) của bong bóng chat và hai dòng phụ đề. */
internal class AnchorBook {
    var origin = Offset.Zero
    val bubbles = HashMap<Long, Offset>()
    var captionUser = Offset.Zero
    var captionReply = Offset.Zero
}

internal fun smooth(a: Float, b: Float, x: Float): Float {
    val k = ((x - a) / (b - a)).coerceIn(0f, 1f)
    return k * k * (3 - 2 * k)
}

internal fun lerpF(a: Float, b: Float, k: Float) = a + (b - a) * k

/** Tiến độ bay của tin thứ i (0 = cũ nhất) khi kéo xuống p: tin mới nhất bay trước. */
internal fun flightProgress(i: Int, n: Int, p: Float): Float {
    val rank = n - 1 - i
    val d = rank.toFloat() / max(1, n) * 0.45f
    return ((p - d) / 0.55f).coerceIn(0f, 1f)
}

/** Độ hiện của bong bóng chat thứ i: hạt chạm tới nơi thì bong bóng mới hiện. */
internal fun bubbleAlpha(i: Int, n: Int, p: Float) = smooth(0.78f, 1f, flightProgress(i, n, p))

private fun bez(a: Offset, c: Offset, b: Offset, k: Float): Offset {
    val u = 1 - k
    return Offset(u * u * a.x + 2 * u * k * c.x + k * k * b.x, u * u * a.y + 2 * u * k * c.y + k * k * b.y)
}

/**
 * Vẽ hạt ký ức.
 * @param p tiến độ kéo xuống 0..1
 * @param center tâm vòng hạt hiện tại (đã tính thu nhỏ / trượt lên)
 * @param orbitR bán kính quỹ đạo hiện tại (px)
 * @param dp số px trong 1dp
 */
internal fun DrawScope.drawMemoryParticles(
    field: MemoryField,
    anchors: AnchorBook,
    t: Float,
    p: Float,
    center: Offset,
    orbitR: Float,
    dp: Float,
    blue: Color,
    pale: Color,
) {
    val rot = t * 0.06f
    fun dot(c: Offset, r: Float, col: Color, a: Float) {
        if (a <= 0.01f) return
        val glow = r * 4.5f
        drawCircle(
            Brush.radialGradient(listOf(col.copy(alpha = a * 0.45f), col.copy(alpha = 0f)), center = c, radius = glow),
            radius = glow, center = c,
        )
        drawCircle(col.copy(alpha = a), radius = r, center = c)
    }

    // Tin cũ nhất bị đẩy ra: trôi ra ngoài và mờ dần
    field.dying.forEach { pt ->
        val a = pt.alpha.coerceIn(0f, 1f)
        val rr = orbitR + (1 - a) * 18 * dp
        dot(
            center + Offset(cos(pt.angle + rot) * rr, sin(pt.angle + rot) * rr),
            1.5f * dp, if (pt.fromUser) pale else blue, a * 0.4f,
        )
    }

    val n = field.live.size
    field.live.forEachIndexed { i, pt ->
        if (pt.angle.isNaN()) return@forEachIndexed
        val col = if (pt.fromUser) pale else blue
        val rec = if (n > 1) i / (n - 1f) else 1f
        val baseR = (1.4f + 2.2f * rec) * dp
        val baseA = 0.4f + 0.55f * rec
        val rr = orbitR * (1f + 0.018f * sin(t * 1.3f + i * 1.7f))
        val orbitPos = center + Offset(cos(pt.angle + rot) * rr, sin(pt.angle + rot) * rr)

        // Tin vừa xong: phụ đề co lại thành hạt và bay lên quỹ đạo
        if (pt.arrive < 1f) {
            val k = smooth(0f, 1f, pt.arrive)
            val c = Offset(lerpF(pt.from.x, orbitPos.x, 0.2f), min(pt.from.y, orbitPos.y) - 60 * dp)
            val q = bez(pt.from, c, orbitPos, k)
            if (pt.arrive > 0f) {
                val q0 = bez(pt.from, c, orbitPos, smooth(0f, 1f, max(0f, pt.arrive - 0.08f)))
                drawLine(col.copy(alpha = 0.35f), q0, q, strokeWidth = 1.2f * dp)
            }
            dot(q, baseR * (1 + 1.2f * (1 - k)), col, baseA)
            return@forEachIndexed
        }

        // Kéo xuống: hạt rơi theo đường cong tới chỗ bong bóng của nó
        val q = flightProgress(i, n, p)
        val target = anchors.bubbles[pt.id]
        var pos = orbitPos
        if (q > 0f && target != null) {
            val kq = smooth(0f, 1f, q)
            val c = Offset(lerpF(orbitPos.x, target.x, 0.25f), target.y - 30 * dp)
            pos = bez(orbitPos, c, target, kq)
            if (q < 1f) {
                val p0 = bez(orbitPos, c, target, smooth(0f, 1f, max(0f, q - 0.07f)))
                drawLine(col.copy(alpha = 0.3f * (1 - kq)), p0, pos, strokeWidth = 1.2f * dp)
            }
        }
        dot(pos, baseR * (1 + 1.6f * smooth(0.7f, 1f, q)), col, baseA * (1 - smooth(0.85f, 1f, q)))
    }
}
