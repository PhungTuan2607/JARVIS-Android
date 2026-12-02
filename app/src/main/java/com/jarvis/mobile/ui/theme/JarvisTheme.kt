package com.jarvis.mobile.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val JarvisColors = darkColorScheme(
    primary = Color(0xFF42D9FF),
    background = Color(0xFF050D19),
    surface = Color(0xFF0D1B2A),
    onPrimary = Color(0xFF00131C),
    onBackground = Color(0xFFE5F4FF),
    onSurface = Color(0xFFE5F4FF)
)

@Composable
fun JarvisTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = JarvisColors, content = content)
}
