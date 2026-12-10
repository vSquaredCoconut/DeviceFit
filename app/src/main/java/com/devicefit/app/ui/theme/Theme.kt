package com.devicefit.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val Teal = Color(0xFF0F766E)
val Ink = Color(0xFF111827)
val Muted = Color(0xFF6B7280)
val Line = Color(0xFFE5E7EB)
val Canvas = Color(0xFFF5F6F8)

private val LightColors = lightColorScheme(
    primary = Teal,
    onPrimary = Color.White,
    background = Canvas,
    onBackground = Ink,
    surface = Color.White,
    onSurface = Ink,
    surfaceVariant = Color(0xFFF1F3F5),
    onSurfaceVariant = Muted,
    outline = Line,
    error = Color(0xFFB91C1C)
)

@Composable
fun DeviceFitTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = LightColors, content = content)
}
