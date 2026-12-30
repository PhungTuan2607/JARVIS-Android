package com.jarvis.mobile.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import com.jarvis.mobile.ui.home.JC

private val JarvisColors = darkColorScheme(
    primary = JC.Blue,
    secondary = JC.Teal,
    tertiary = JC.Purple,
    background = JC.Bg,
    surface = JC.Card,
    surfaceVariant = JC.ChipOff,
    outline = JC.Line,
    error = JC.Red,
    onPrimary = JC.OnBlue,
    onBackground = JC.TextMain,
    onSurface = JC.TextMain,
    onSurfaceVariant = JC.TextDim,
)

@Composable
fun JarvisTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = JarvisColors, content = content)
}
