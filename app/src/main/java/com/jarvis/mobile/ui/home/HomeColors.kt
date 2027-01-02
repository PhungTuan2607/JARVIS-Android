package com.jarvis.mobile.ui.home

import androidx.compose.ui.graphics.Color
import com.jarvis.mobile.ui.components.OrbState
import com.jarvis.mobile.voice.service.JarvisState

/** Bảng màu giao diện JARVIS (nền tối, xanh dương). */
internal object JC {
    val Bg = Color(0xFF03070D)
    val Blue = Color(0xFF3FA9FF)
    val BlueLight = Color(0xFF8CCBFF)
    val Pale = Color(0xFFC8E1FF)
    val TextMain = Color(0xFFE8F2FF)
    val TextBody = Color(0xFFD6E6F8)
    val TextDim = Color(0xFF7B98B8)
    val IconDim = Color(0xFF83A4C7)
    val Line = Color(0xFF1C3354)
    val Divider = Color(0xFF0E1C2E)
    val Card = Color(0xFF071220)
    val CardBorder = Color(0xFF102338)
    val ChipOff = Color(0xFF0B1626)
    val ChipOn = Color(0xFF0F2A4A)
    val BorderOn = Color(0xFF1F4A7A)
    val OnBlue = Color(0xFF021022)
    val Off = Color(0xFF3A5470)
    val Amber = Color(0xFFFFB547)
    val Green = Color(0xFF4ADE80)
    val Teal = Color(0xFF00E0B0)
    val Purple = Color(0xFF9B5AFF)
    val Red = Color(0xFFFF6B6B)
    val RedDim = Color(0xFFC25656)
}

/** Màu theo trạng thái — đồng bộ 4 màu chuẩn từ VoiceOrbPreview.kt (Blue, Purple, Teal, Orange). */
fun stateColor(s: OrbState): Color = when (s) {
    OrbState.Standby -> Color(0xFF3FA9FF)         // Blue (JarvisBlue)
    OrbState.Listening -> Color(0xFF9B5AFF)       // Purple
    OrbState.Thinking -> Color(0xFFFF8A3D)        // Orange
    OrbState.Speaking -> Color(0xFF00E0B0)        // Teal
    OrbState.Muted -> Color(0xFF3A5470)
    OrbState.Error -> Color(0xFFFF5A5F)
    OrbState.Offline -> Color(0xFF6B7280)
    OrbState.LocalOnly -> Color(0xFF00E0B0)       // Teal
    OrbState.WaitingApproval -> Color(0xFFFF8A3D) // Orange
}

fun JarvisState.toOrbState(): OrbState = when (this) {
    is JarvisState.Standby, is JarvisState.Handoff -> OrbState.Standby
    is JarvisState.Listening -> OrbState.Listening
    is JarvisState.Thinking -> OrbState.Thinking
    is JarvisState.Speaking -> OrbState.Speaking
    is JarvisState.Muted -> OrbState.Muted
    is JarvisState.Error -> OrbState.Error
    is JarvisState.Offline -> OrbState.Offline
    is JarvisState.LocalOnly -> OrbState.LocalOnly
    is JarvisState.WaitingApproval -> OrbState.WaitingApproval
}

internal fun stateLabel(s: OrbState) = when (s) {
    OrbState.Standby -> "STANDBY"
    OrbState.Listening -> "LISTENING"
    OrbState.Thinking -> "THINKING"
    OrbState.Speaking -> "SPEAKING"
    OrbState.Muted -> "MUTED"
    OrbState.Error -> "ERROR"
    OrbState.Offline -> "OFFLINE"
    OrbState.LocalOnly -> "LOCAL"
    OrbState.WaitingApproval -> "APPROVAL"
}
