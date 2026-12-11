package com.hotspothelper.app.ui

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import com.hotspothelper.core.model.settings.ThemeChoice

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

// Dark with true black surfaces: saves power on OLED screens.
private val Black = Dark.copy(
    background = Color.Black,
    surface = Color.Black,
    surfaceContainerLowest = Color.Black,
    surfaceContainerLow = Color(0xFF0A0C0E),
    surfaceContainer = Color(0xFF111416),
    surfaceContainerHigh = Color(0xFF181C1F),
    surfaceContainerHighest = Color(0xFF202528),
)

// Every role is a red or black, so nothing on screen emits blue or green light.
private val RedLight = darkColorScheme(
    primary = Color(0xFFFF3B30),
    onPrimary = Color.Black,
    primaryContainer = Color(0xFF4A0000),
    onPrimaryContainer = Color(0xFFFF6B60),
    inversePrimary = Color(0xFF8A0000),
    secondary = Color(0xFFD02A20),
    onSecondary = Color.Black,
    secondaryContainer = Color(0xFF3A0000),
    onSecondaryContainer = Color(0xFFFF5A50),
    tertiary = Color(0xFFFF6B60),
    onTertiary = Color.Black,
    tertiaryContainer = Color(0xFF3A0000),
    onTertiaryContainer = Color(0xFFFF6B60),
    error = Color(0xFFFF1A1A),
    onError = Color.Black,
    errorContainer = Color(0xFF5C0000),
    onErrorContainer = Color(0xFFFF8A80),
    background = Color.Black,
    onBackground = Color(0xFFE0302A),
    surface = Color.Black,
    onSurface = Color(0xFFE0302A),
    surfaceVariant = Color(0xFF240000),
    onSurfaceVariant = Color(0xFFA82820),
    surfaceTint = Color(0xFFFF3B30),
    inverseSurface = Color(0xFFE0302A),
    inverseOnSurface = Color.Black,
    outline = Color(0xFF7A1A14),
    outlineVariant = Color(0xFF3D0A08),
    scrim = Color.Black,
    surfaceBright = Color(0xFF2A0000),
    surfaceDim = Color.Black,
    surfaceContainerLowest = Color.Black,
    surfaceContainerLow = Color(0xFF0C0000),
    surfaceContainer = Color(0xFF140000),
    surfaceContainerHigh = Color(0xFF1C0000),
    surfaceContainerHighest = Color(0xFF260000),
)

// Whether a choice draws dark; drives the status bar icon color too.
// @param choice ThemeChoice - the saved theme
@Composable
fun ThemeChoice.isDark(): Boolean = when (this) {
    ThemeChoice.SYSTEM -> isSystemInDarkTheme()
    ThemeChoice.LIGHT -> false
    ThemeChoice.DARK, ThemeChoice.BLACK, ThemeChoice.RED_LIGHT -> true
}

@Composable
private fun ThemeChoice.colors(): ColorScheme = when (this) {
    ThemeChoice.SYSTEM -> {
        val dark = isSystemInDarkTheme()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val context = LocalContext.current
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        } else {
            if (dark) Dark else Light
        }
    }
    ThemeChoice.DARK -> Dark
    ThemeChoice.LIGHT -> Light
    ThemeChoice.BLACK -> Black
    ThemeChoice.RED_LIGHT -> RedLight
}

// @param choice ThemeChoice - saved theme; screenshots and tests pass a fixed one
@Composable
fun HotspotTheme(choice: ThemeChoice = ThemeChoice.SYSTEM, content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = choice.colors(), content = content)
}
