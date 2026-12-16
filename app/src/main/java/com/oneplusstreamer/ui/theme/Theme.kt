package com.oneplusstreamer.ui.theme

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val Black = Color(0xFF000000)
private val Surface = Color(0xFF101010)
private val Elevated = Color(0xFF1A1012)
private val StreamerRed = Color(0xFFFF1735)
private val SoftRed = Color(0xFFFF5368)

private val StreamerColors = darkColorScheme(
    primary = StreamerRed,
    onPrimary = Color.White,
    secondary = SoftRed,
    background = Black,
    onBackground = Color.White,
    surface = Surface,
    onSurface = Color.White,
    surfaceVariant = Elevated,
    onSurfaceVariant = Color(0xFFB8B0B2),
    outline = Color(0xFF382126),
    error = Color(0xFFFF6677)
)

@Composable
fun StreamerTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = StreamerColors, content = content)
}