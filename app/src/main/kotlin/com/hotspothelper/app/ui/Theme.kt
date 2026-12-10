package com.hotspothelper.app.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

// Dark first: the app is mostly read in dim rooms next to a laptop or console.
private val Dark = darkColorScheme(
    primary = Color(0xFF7FD8E6),
    onPrimary = Color(0xFF00363D),
    primaryContainer = Color(0xFF004F58),
    onPrimaryContainer = Color(0xFF9EEFFD),
    secondary = Color(0xFFB1CBD0),
    tertiary = Color(0xFFFFB68C),
    error = Color(0xFFFFB4AB),
    background = Color(0xFF101418),
    surface = Color(0xFF101418),
    surfaceContainer = Color(0xFF1B2024),
    surfaceContainerHigh = Color(0xFF252B2F),
    surfaceContainerHighest = Color(0xFF30363A),
)

private val Light = lightColorScheme(
    primary = Color(0xFF006874),
    primaryContainer = Color(0xFF9EEFFD),
    tertiary = Color(0xFF8C4E28),
)

// @param dark Boolean - follows the system unless a screenshot or test fixes it
@Composable
fun HotspotTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (dark) Dark else Light, content = content)
}
