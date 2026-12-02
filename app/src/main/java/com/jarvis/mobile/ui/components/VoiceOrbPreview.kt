package com.jarvis.mobile.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jarvis.mobile.ui.theme.JarvisTheme

private val DarkBg = Color(0xFF050D19)

// ============================================================
// ① PREVIEW CHÍNH — sửa số ở đây để tinh chỉnh thiết kế
// ============================================================
@Preview(name = "🎛 Chỉnh sửa", showBackground = true, backgroundColor = 0xFF050D19)
@Composable
private fun DesignTweak() = JarvisTheme {
    VoiceOrb(
        level  = 0.6f,               // 0..1 — âm lượng mic
        state  = OrbState.Listening, // Standby/Listening/Thinking/Speaking/Muted/Error
        size   = 340.dp,
        tint   = JarvisBlue,         // thử: Color(0xFF9B5AFF), Color(0xFF00E0B0)
        wobble = 1f,                 // 0.5 = dịu, 1.5 = mạnh
        core   = OrbCore.Sphere,     // Sphere | Flat
    )
}

// ============================================================
// ② SO SÁNH CORE — Sphere vs Flat cạnh nhau
// ============================================================
@Preview(name = "② Sphere vs Flat", showBackground = true, backgroundColor = 0xFF050D19, widthDp = 760)
@Composable
private fun CoreComparison() = JarvisTheme {
    Row(
        modifier = Modifier.background(DarkBg).padding(12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Labeled("Sphere", Modifier.weight(1f)) {
            VoiceOrb(0.6f, OrbState.Listening, size = 320.dp, core = OrbCore.Sphere)
        }
        Labeled("Flat", Modifier.weight(1f)) {
            VoiceOrb(0.6f, OrbState.Listening, size = 320.dp, core = OrbCore.Flat)
        }
    }
}

// ============================================================
// ③ SO SÁNH WOBBLE — 0.5 / 1 / 1.5
// ============================================================
@Preview(name = "③ Wobble", showBackground = true, backgroundColor = 0xFF050D19, widthDp = 780)
@Composable
private fun WobbleComparison() = JarvisTheme {
    Row(
        modifier = Modifier.background(DarkBg).padding(12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        listOf(0.5f, 1f, 1.5f).forEach { w ->
            Labeled("w=$w", Modifier.weight(1f)) {
                VoiceOrb(0.6f, OrbState.Listening, size = 240.dp, wobble = w)
            }
        }
    }
}

// ============================================================
// ④ CÁC STATE — xem màu & năng lượng
// ============================================================
@Preview(name = "④ States", showBackground = true, backgroundColor = 0xFF050D19, widthDp = 780, heightDp = 540)
@Composable
private fun StateComparison() = JarvisTheme {
    Column(
        modifier = Modifier.background(DarkBg).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(
                OrbState.Standby   to 0f,
                OrbState.Listening to 0.6f,
                OrbState.Thinking  to 0f,
            ).forEach { (s, l) ->
                Labeled(s.name, Modifier.weight(1f)) {
                    VoiceOrb(l, s, size = 220.dp)
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(
                OrbState.Speaking to 0f,  // nhịp giả lập
                OrbState.Muted    to 0f,
                OrbState.Error    to 0f,
            ).forEach { (s, l) ->
                Labeled(s.name, Modifier.weight(1f)) {
                    VoiceOrb(l, s, size = 220.dp)
                }
            }
        }
    }
}

// ============================================================
// ⑤ MÀU — thử các tint khác nhau
// ============================================================
@Preview(name = "⑤ Tints", showBackground = true, backgroundColor = 0xFF050D19, widthDp = 780)
@Composable
private fun TintComparison() = JarvisTheme {
    Row(
        modifier = Modifier.background(DarkBg).padding(12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        listOf(
            "Blue"   to JarvisBlue,
            "Purple" to Color(0xFF9B5AFF),
            "Teal"   to Color(0xFF00E0B0),
            "Orange" to Color(0xFFFF8A3D),
        ).forEach { (name, c) ->
            Labeled(name, Modifier.weight(1f)) {
                VoiceOrb(0.6f, OrbState.Listening, size = 180.dp, tint = c)
            }
        }
    }
}

// ============================================================
// ⑥ SCALE — orb ở nhiều kích thước
// ============================================================
@Preview(name = "⑥ Scale", showBackground = true, backgroundColor = 0xFF050D19, widthDp = 780)
@Composable
private fun ScaleComparison() = JarvisTheme {
    Row(
        modifier = Modifier.background(DarkBg).padding(12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        listOf(80.dp, 140.dp, 220.dp, 340.dp).forEach { s ->
            Labeled("${s.value.toInt()}dp", Modifier) {
                VoiceOrb(0.6f, OrbState.Listening, size = s)
            }
        }
    }
}

// ============================================================
// Helper nhỏ — gắn nhãn dưới mỗi orb
// ============================================================
@Composable
private fun Labeled(
    text: String,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        content()
        Text(text, color = Color(0xFF88A6C4), fontSize = 11.sp, modifier = Modifier.padding(top = 4.dp))
    }
}
