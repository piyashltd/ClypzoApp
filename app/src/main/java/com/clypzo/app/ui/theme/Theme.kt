package com.clypzo.app.ui.theme

import android.app.Activity
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat

/**
 * Clypzo brand accents: deep teal into cyan. Kept as named values for the
 * logo gradient; everything else should read from MaterialTheme.colorScheme.
 */
val ClypzoAccent = Color(0xFF00C853)
val ClypzoAccent2 = Color(0xFF69F0AE)

/**
 * Pure Material 3 tonal scheme seeded from deep teal (#006874) with a cyan
 * primary in dark mode and a mint tertiary. Full role set (containers,
 * inverse, surface-container ramp) so every M3 component — navigation bar,
 * chips, sheets, segmented buttons, cards — tones consistently in both
 * Day and Night instead of falling back to the default purple baseline.
 */
private val DarkColors = darkColorScheme(
    primary = Color(0xFF00C853),
    onPrimary = Color(0xFF003314),
    primaryContainer = Color(0xFF005C2E),
    onPrimaryContainer = Color(0xFFB9F6CA),
    inversePrimary = Color(0xFF007A3D),
    secondary = Color(0xFF9AA4B2),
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
    background = Color(0xFF0D0F14),
    onBackground = Color(0xFFFFFFFF),
    surface = Color(0xFF151922),
    onSurface = Color(0xFFFFFFFF),
    surfaceVariant = Color(0xFF3F484B),
    onSurfaceVariant = Color(0xFF9AA4B2),
    outline = Color(0xFF899396),
    outlineVariant = Color(0xFF3F484B),
    scrim = Color.Black,
    inverseSurface = Color(0xFFDCE9EB),
    inverseOnSurface = Color(0xFF263336),
    surfaceDim = Color(0xFF0A1416),
    surfaceBright = Color(0xFF2B3A3D),
    surfaceContainerLowest = Color(0xFF050E10),
    surfaceContainerLow = Color(0xFF151922),
    surfaceContainer = Color(0xFF1C212D),
    surfaceContainerHigh = Color(0xFF232A38),
    surfaceContainerHighest = Color(0xFF2B3342),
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

/**
 * TV (10-foot) palette: a deeper, cinematic near-black teal than the phone
 * dark scheme, with a brighter cyan primary so the focus ring and selected
 * rail pill read across the room. The gradient background itself is drawn
 * by the TV shell in MainActivity from these tones; every screen surface
 * stays transparent over it. Light mode on TV keeps the phone light scheme
 * (only the larger TV typography below applies), so the Dark/System/Day
 * toggle behaves the same on both form factors.
 */
private val TvDarkColors = DarkColors.copy(
    primary = Color(0xFF63E2EE),
    onPrimary = Color(0xFF00282E),
    primaryContainer = Color(0xFF00525C),
    onPrimaryContainer = Color(0xFFB3F2F9),
    tertiary = Color(0xFF8AE8D2),
    background = Color(0xFF04090B),
    onBackground = Color(0xFFE6F2F4),
    surface = Color(0xFF04090B),
    onSurface = Color(0xFFE6F2F4),
    surfaceVariant = Color(0xFF334144),
    onSurfaceVariant = Color(0xFFC3D2D5),
    outline = Color(0xFF7E9296),
    outlineVariant = Color(0xFF334144),
    surfaceDim = Color(0xFF04090B),
    surfaceBright = Color(0xFF24353A),
    surfaceContainerLowest = Color(0xFF020607),
    surfaceContainerLow = Color(0xFF0A1518),
    surfaceContainer = Color(0xFF0F1D21),
    surfaceContainerHigh = Color(0xFF18282D),
    surfaceContainerHighest = Color(0xFF22363C),
)

/**
 * 10-foot typography: every role scaled up from the M3 defaults so titles,
 * meta and controls stay legible from the sofa. Applied only on TV; the
 * phone keeps the default M3 type scale untouched.
 */
private val TvTypography = Typography(
    displayLarge = TextStyle(
        fontWeight = FontWeight.ExtraBold, fontSize = 57.sp, lineHeight = 64.sp,
    ),
    displayMedium = TextStyle(
        fontWeight = FontWeight.ExtraBold, fontSize = 45.sp, lineHeight = 52.sp,
    ),
    displaySmall = TextStyle(
        fontWeight = FontWeight.ExtraBold, fontSize = 40.sp, lineHeight = 46.sp,
    ),
    headlineLarge = TextStyle(
        fontWeight = FontWeight.Bold, fontSize = 36.sp, lineHeight = 42.sp,
    ),
    headlineMedium = TextStyle(
        fontWeight = FontWeight.Bold, fontSize = 32.sp, lineHeight = 38.sp,
    ),
    headlineSmall = TextStyle(
        fontWeight = FontWeight.Bold, fontSize = 27.sp, lineHeight = 33.sp,
    ),
    titleLarge = TextStyle(
        fontWeight = FontWeight.Bold, fontSize = 24.sp, lineHeight = 30.sp,
    ),
    titleMedium = TextStyle(
        fontWeight = FontWeight.SemiBold, fontSize = 19.sp, lineHeight = 25.sp,
    ),
    titleSmall = TextStyle(
        fontWeight = FontWeight.SemiBold, fontSize = 16.sp, lineHeight = 22.sp,
    ),
    bodyLarge = TextStyle(fontSize = 18.sp, lineHeight = 25.sp),
    bodyMedium = TextStyle(fontSize = 16.sp, lineHeight = 22.sp),
    bodySmall = TextStyle(fontSize = 14.sp, lineHeight = 19.sp),
    labelLarge = TextStyle(
        fontWeight = FontWeight.Bold, fontSize = 16.sp, lineHeight = 21.sp,
    ),
    labelMedium = TextStyle(
        fontWeight = FontWeight.SemiBold, fontSize = 14.sp, lineHeight = 18.sp,
    ),
    labelSmall = TextStyle(
        fontWeight = FontWeight.SemiBold, fontSize = 12.sp, lineHeight = 16.sp,
    ),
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
enum class ThemePalette(val label: String) {
    EMERALD("Emerald"), PURPLE("Purple"), OCEAN("Ocean"), SUNSET("Sunset")
}

@Composable
fun ClypzoTheme(
    mode: ThemeMode = ThemeMode.DARK,
    palette: ThemePalette = ThemePalette.EMERALD,
    isTv: Boolean = false,
    content: @Composable () -> Unit,
) {
    val dark = when (mode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val baseColors = when {
        isTv && dark -> TvDarkColors
        dark -> DarkColors
        else -> LightColors
    }
    val colors = when (palette) {
        ThemePalette.EMERALD -> baseColors
        ThemePalette.PURPLE -> baseColors.copy(
            primary = Color(0xFFB388FF), onPrimary = Color(0xFF2A0052),
            primaryContainer = Color(0xFF4A148C), onPrimaryContainer = Color(0xFFEDE7F6),
            background = if (dark) Color(0xFF120A1F) else baseColors.background,
            surface = if (dark) Color(0xFF1B1230) else baseColors.surface,
            surfaceContainer = if (dark) Color(0xFF251A3F) else baseColors.surfaceContainer,
            surfaceContainerHigh = if (dark) Color(0xFF30224F) else baseColors.surfaceContainerHigh,
        )
        ThemePalette.OCEAN -> baseColors.copy(
            primary = Color(0xFF40C4FF), onPrimary = Color(0xFF00344D),
            primaryContainer = Color(0xFF01579B), onPrimaryContainer = Color(0xFFE1F5FE),
            background = if (dark) Color(0xFF06121C) else baseColors.background,
            surface = if (dark) Color(0xFF0B1D2B) else baseColors.surface,
            surfaceContainer = if (dark) Color(0xFF102A3D) else baseColors.surfaceContainer,
            surfaceContainerHigh = if (dark) Color(0xFF17364D) else baseColors.surfaceContainerHigh,
        )
        ThemePalette.SUNSET -> baseColors.copy(
            primary = Color(0xFFFFAB40), onPrimary = Color(0xFF4A2400),
            primaryContainer = Color(0xFF7A3B00), onPrimaryContainer = Color(0xFFFFF3E0),
            background = if (dark) Color(0xFF1A1008) else baseColors.background,
            surface = if (dark) Color(0xFF271A10) else baseColors.surface,
            surfaceContainer = if (dark) Color(0xFF342416) else baseColors.surfaceContainer,
            surfaceContainerHigh = if (dark) Color(0xFF42301E) else baseColors.surfaceContainerHigh,
        )
    }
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
        // TV gets the 10-foot type scale; phone keeps M3 defaults.
        typography = if (isTv) TvTypography else Typography(),
        content = content,
    )
}
