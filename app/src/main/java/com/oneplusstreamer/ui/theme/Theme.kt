package com.oneplusstreamer.ui.theme

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val Black = Color(0xFF000000)
private val Surface = Color(0xFF101010)
private val Elevated = Color(0xFF181818)
private val Green = Color(0xFF32C878)

private val StreamerColors = darkColorScheme(
    primary = Green,
    onPrimary = Black,
    secondary = Color(0xFF929292),
    background = Black,
    onBackground = Color.White,
    surface = Surface,
    onSurface = Color.White,
    surfaceVariant = Elevated,
    onSurfaceVariant = Color(0xFFB0B0B0),
    outline = Color(0xFF292929),
    error = Color(0xFFE05252)
)

@Composable
fun StreamerTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = StreamerColors, content = content)
}
