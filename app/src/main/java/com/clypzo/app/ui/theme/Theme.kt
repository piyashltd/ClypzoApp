package com.clypzo.app.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

/** Site-matching accent (Clypzo Purple) with a cyan secondary. */
val ClypzoAccent = Color(0xFF7C4DFF)
val ClypzoAccent2 = Color(0xFF00BCD4)

private val DarkColors = darkColorScheme(
    primary = ClypzoAccent,
    onPrimary = Color.White,
    secondary = ClypzoAccent2,
    onSecondary = Color.Black,
    background = Color(0xFF0B0814),
    onBackground = Color(0xFFF8FAFC),
    surface = Color(0xFF151022),
    onSurface = Color(0xFFF8FAFC),
    surfaceVariant = Color(0xFF211839),
    onSurfaceVariant = Color(0xFFCBD5E1),
    outline = Color(0xFF3B2D5C),
)

private val LightColors = lightColorScheme(
    primary = Color(0xFF5E35B1),
    onPrimary = Color.White,
    secondary = Color(0xFF00838F),
    onSecondary = Color.White,
    background = Color(0xFFF6F7FB),
    onBackground = Color(0xFF14101F),
    surface = Color.White,
    onSurface = Color(0xFF14101F),
    surfaceVariant = Color(0xFFE7E3F5),
    onSurfaceVariant = Color(0xFF44405A),
    outline = Color(0xFFB9B0D6),
)

enum class ThemeMode { SYSTEM, LIGHT, DARK }

@Composable
fun ClypzoTheme(mode: ThemeMode = ThemeMode.DARK, content: @Composable () -> Unit) {
    val dark = when (mode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val colors = if (dark) DarkColors else LightColors
    // Status/navigation bars follow the app theme (not just the system
    // Day/Night), with readable icons: dark icons on light, light on dark.
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            window.statusBarColor = colors.background.toArgb()
            window.navigationBarColor = colors.background.toArgb()
            val controller = WindowCompat.getInsetsController(window, view)
            controller.isAppearanceLightStatusBars = !dark
            controller.isAppearanceLightNavigationBars = !dark
        }
    }
    MaterialTheme(
        colorScheme = colors,
        content = content,
    )
}
