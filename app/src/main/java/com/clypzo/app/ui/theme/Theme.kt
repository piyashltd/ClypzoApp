package com.clypzo.app.ui.theme

import android.app.Activity
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat

/**
 * Clypzo brand accents: deep teal into cyan. Kept as named values for the
 * logo gradient; everything else should read from MaterialTheme.colorScheme.
 */
val ClypzoAccent = Color(0xFF007A87)
val ClypzoAccent2 = Color(0xFF00C2CB)

/**
 * Pure Material 3 tonal scheme seeded from deep teal (#006874) with a cyan
 * primary in dark mode and a mint tertiary. Full role set (containers,
 * inverse, surface-container ramp) so every M3 component — navigation bar,
 * chips, sheets, segmented buttons, cards — tones consistently in both
 * Day and Night instead of falling back to the default purple baseline.
 */
private val DarkColors = darkColorScheme(
    primary = Color(0xFF5AD6E3),
    onPrimary = Color(0xFF00363D),
    primaryContainer = Color(0xFF004E57),
    onPrimaryContainer = Color(0xFFA8EEF6),
    inversePrimary = Color(0xFF006874),
    secondary = Color(0xFFAECDD3),
    onSecondary = Color(0xFF19363C),
    secondaryContainer = Color(0xFF2F4B51),
    onSecondaryContainer = Color(0xFFCAE7ED),
    tertiary = Color(0xFF7ADBC8),
    onTertiary = Color(0xFF00382E),
    tertiaryContainer = Color(0xFF005144),
    onTertiaryContainer = Color(0xFF96F7E0),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6),
    background = Color(0xFF0A1416),
    onBackground = Color(0xFFDCE9EB),
    surface = Color(0xFF0A1416),
    onSurface = Color(0xFFDCE9EB),
    surfaceVariant = Color(0xFF3F484B),
    onSurfaceVariant = Color(0xFFBFC8CB),
    outline = Color(0xFF899396),
    outlineVariant = Color(0xFF3F484B),
    scrim = Color.Black,
    inverseSurface = Color(0xFFDCE9EB),
    inverseOnSurface = Color(0xFF263336),
    surfaceDim = Color(0xFF0A1416),
    surfaceBright = Color(0xFF2B3A3D),
    surfaceContainerLowest = Color(0xFF050E10),
    surfaceContainerLow = Color(0xFF121E20),
    surfaceContainer = Color(0xFF162225),
    surfaceContainerHigh = Color(0xFF202D30),
    surfaceContainerHighest = Color(0xFF2B383B),
)

private val LightColors = lightColorScheme(
    primary = Color(0xFF006874),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFA8EEF6),
    onPrimaryContainer = Color(0xFF001F24),
    inversePrimary = Color(0xFF5AD6E3),
    secondary = Color(0xFF4A6369),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFCDE7ED),
    onSecondaryContainer = Color(0xFF051F24),
    tertiary = Color(0xFF006B5A),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFF8EF7DE),
    onTertiaryContainer = Color(0xFF00201A),
    error = Color(0xFFBA1A1A),
    onError = Color.White,
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410002),
    background = Color(0xFFF2FAFB),
    onBackground = Color(0xFF141E20),
    surface = Color(0xFFF2FAFB),
    onSurface = Color(0xFF141E20),
    surfaceVariant = Color(0xFFDAE4E7),
    onSurfaceVariant = Color(0xFF3F484B),
    outline = Color(0xFF6F797C),
    outlineVariant = Color(0xFFBFC8CB),
    scrim = Color.Black,
    inverseSurface = Color(0xFF293336),
    inverseOnSurface = Color(0xFFEAF2F4),
    surfaceDim = Color(0xFFD2DBDD),
    surfaceBright = Color(0xFFF2FAFB),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFECF5F6),
    surfaceContainer = Color(0xFFE6EFF1),
    surfaceContainerHigh = Color(0xFFE0E9EB),
    surfaceContainerHighest = Color(0xFFDAE4E7),
)

/** Soft, poster-friendly corners across M3 components. */
private val ClypzoShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp),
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
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                // Bars already match the background; no extra contrast scrim.
                window.isStatusBarContrastEnforced = false
                window.isNavigationBarContrastEnforced = false
            }
            val controller = WindowCompat.getInsetsController(window, view)
            controller.isAppearanceLightStatusBars = !dark
            controller.isAppearanceLightNavigationBars = !dark
        }
    }
    MaterialTheme(
        colorScheme = colors,
        shapes = ClypzoShapes,
        content = content,
    )
}
