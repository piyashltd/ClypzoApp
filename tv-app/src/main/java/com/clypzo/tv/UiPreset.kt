package com.clypzo.tv

import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Interface & theme presets: each one changes BOTH the layout
 * structure (navigation position, card shape/density, focus style)
 * and the visual theme (colours, corner radii), not just a colour
 * swap. Business logic, API, playback, search, watchlist, history
 * and subtitles are untouched -- screens read tokens from
 * [UiPresetState] / [LocalUiPreset] and keep their own state.
 *
 * The selected preset persists in SharedPreferences via [Store]
 * (`ui_preset`); first installs and unknown values fall back to
 * [UiPreset.AMBIENT_GLASS]. Switching is a live state update: the
 * whole composition (including the player HUD accent) re-renders
 * with the new tokens, tab/backstack/browse state is preserved
 * because it lives above the themed surfaces.
 */
enum class UiPreset { CINEMA_DARK, AMBIENT_GLASS, OTAKU_GRID, REGAL_GOLD, AURORA_WAVE, NEON_ARCADE }

enum class TvNavStyle { COLLAPSIBLE_LEFT_RAIL, FLOATING_TOP_PILL, ICON_ONLY_LEFT_RAIL, BOTTOM_DOCK, RIGHT_RAIL, TOP_STRIP }

enum class TvCardStyle { POSTER_SHELF, GLASS_POSTER, COMPACT_POSTER_GRID, REGAL_POSTER, AURORA_POSTER, NEON_POSTER }

data class UiPresetConfig(
    val preset: UiPreset,
    val displayName: String,
    val description: String,
    val background: Color,
    val surface: Color,
    val accent: Color,
    val secondaryAccent: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    /** Base corner radius for cards/panels (8-10 / 14-18 / 4-6 dp). */
    val corner: Dp,
    val focusScale: Float,
    val focusBorder: Dp,
    val navStyle: TvNavStyle,
    val cardStyle: TvCardStyle,
) {
    /**
     * Scale an existing hardcoded radius into this preset's range so
     * every surface (detail, search, watchlist, player panels)
     * follows the preset without per-screen rewrites.
     */
    fun cornerFor(base: Dp): Dp {
        val factor = when (preset) {
            UiPreset.CINEMA_DARK -> 0.72f
            UiPreset.AMBIENT_GLASS -> 1.25f
            UiPreset.OTAKU_GRID -> 0.38f
            UiPreset.REGAL_GOLD -> 0.9f
            UiPreset.AURORA_WAVE -> 1.45f
            UiPreset.NEON_ARCADE -> 0.28f
        }
        val scaled = base.value * factor
        val range = when (preset) {
            UiPreset.CINEMA_DARK -> 6f..12f
            UiPreset.AMBIENT_GLASS -> 10f..20f
            UiPreset.OTAKU_GRID -> 4f..7f
            UiPreset.REGAL_GOLD -> 8f..14f
            UiPreset.AURORA_WAVE -> 14f..24f
            UiPreset.NEON_ARCADE -> 2f..5f
        }
        return scaled.coerceIn(range.start, range.endInclusive).dp
    }
}

object UiPresets {
    val cinemaDark = UiPresetConfig(
        preset = UiPreset.CINEMA_DARK,
        displayName = "Cinema Dark",
        description = "Classic OTT: expanding left rail, hero spotlight, poster shelves",
        background = Color(0xFF0B0D12),
        surface = Color(0xE6161A23),
        accent = Color(0xFFE50914),
        secondaryAccent = Color(0xFFF5F7FA),
        textPrimary = Color(0xFFF5F7FA),
        textSecondary = Color(0xFFA1A8B3),
        corner = 9.dp,
        focusScale = 1.045f,
        focusBorder = 3.dp,
        navStyle = TvNavStyle.COLLAPSIBLE_LEFT_RAIL,
        cardStyle = TvCardStyle.POSTER_SHELF,
    )

    val ambientGlass = UiPresetConfig(
        preset = UiPreset.AMBIENT_GLASS,
        displayName = "Ambient Glass",
        description = "Default glass: floating top text nav, original vertical posters",
        background = Color(0xFF0D1321),
        // Frosted glass: white 8% fill (border drawn at 16% in cards).
        surface = Color(0x14FFFFFF),
        accent = Color(0xFF38BDF8),
        secondaryAccent = Color(0xFFF8FAFC),
        textPrimary = Color(0xFFF8FAFC),
        textSecondary = Color(0xFF94A3B8),
        corner = 16.dp,
        focusScale = 1.035f,
        focusBorder = 2.dp,
        navStyle = TvNavStyle.FLOATING_TOP_PILL,
        cardStyle = TvCardStyle.GLASS_POSTER,
    )

    val otakuGrid = UiPresetConfig(
        preset = UiPreset.OTAKU_GRID,
        displayName = "Otaku Grid",
        description = "Compact explorer: icon rail, dense poster grid, badges",
        background = Color(0xFF000000),
        surface = Color(0xE6121218),
        accent = Color(0xFFFF6B00),
        secondaryAccent = Color(0xFF00E5FF),
        textPrimary = Color(0xFFFFFFFF),
        textSecondary = Color(0xFF9CA3AF),
        corner = 5.dp,
        focusScale = 1.025f,
        focusBorder = 2.5.dp,
        navStyle = TvNavStyle.ICON_ONLY_LEFT_RAIL,
        cardStyle = TvCardStyle.COMPACT_POSTER_GRID,
    )

    val regalGold = UiPresetConfig(
        preset = UiPreset.REGAL_GOLD,
        displayName = "Regal Theatre",
        description = "Grand theatre: bottom dock nav, burgundy and gold, larger posters",
        background = Color(0xFF160A0E),
        surface = Color(0xE62A1218),
        accent = Color(0xFFF2C14E),
        secondaryAccent = Color(0xFFB03060),
        textPrimary = Color(0xFFFFF6E5),
        textSecondary = Color(0xFFC9A9A0),
        corner = 12.dp,
        focusScale = 1.05f,
        focusBorder = 3.dp,
        navStyle = TvNavStyle.BOTTOM_DOCK,
        cardStyle = TvCardStyle.REGAL_POSTER,
    )

    val auroraWave = UiPresetConfig(
        preset = UiPreset.AURORA_WAVE,
        displayName = "Aurora Wave",
        description = "Calm aurora: right-side labelled rail, mint and violet glass",
        background = Color(0xFF07131F),
        surface = Color(0x1A2EE6A8),
        accent = Color(0xFF2EE6A8),
        secondaryAccent = Color(0xFF8B7CFF),
        textPrimary = Color(0xFFF2FFFA),
        textSecondary = Color(0xFF9FB8C8),
        corner = 20.dp,
        focusScale = 1.04f,
        focusBorder = 2.dp,
        navStyle = TvNavStyle.RIGHT_RAIL,
        cardStyle = TvCardStyle.AURORA_POSTER,
    )

    val neonArcade = UiPresetConfig(
        preset = UiPreset.NEON_ARCADE,
        displayName = "Neon Arcade",
        description = "Arcade neon: full-width top strip, magenta and cyan, sharp cards",
        background = Color(0xFF0A0618),
        surface = Color(0xE61B1035),
        accent = Color(0xFFFF2E9A),
        secondaryAccent = Color(0xFF00E5FF),
        textPrimary = Color(0xFFFFFFFF),
        textSecondary = Color(0xFFB8A9D9),
        corner = 3.dp,
        focusScale = 1.03f,
        focusBorder = 2.5.dp,
        navStyle = TvNavStyle.TOP_STRIP,
        cardStyle = TvCardStyle.NEON_POSTER,
    )

    val all: List<UiPresetConfig> = listOf(cinemaDark, ambientGlass, otakuGrid, regalGold, auroraWave, neonArcade)

    fun configFor(preset: UiPreset): UiPresetConfig =
        all.first { it.preset == preset }

    /** Stored value -> preset; unknown/missing falls back to Ambient Glass. */
    fun fromStored(value: String?): UiPreset =
        UiPreset.values().firstOrNull { it.name == value } ?: UiPreset.AMBIENT_GLASS
}

/**
 * Live preset state. Read inside composition (directly or through
 * the Bg/Panel/Muted token getters) so switching re-renders every
 * screen, detail and player HUD included, with no Activity recreate.
 */
object UiPresetState {
    var config: UiPresetConfig by mutableStateOf(UiPresets.ambientGlass)
        private set

    fun apply(preset: UiPreset) {
        config = UiPresets.configFor(preset)
    }
}

val LocalUiPreset = compositionLocalOf { UiPresets.ambientGlass }

/** Preset-scaled corner radius for an existing hardcoded radius. */
internal fun presetCorner(base: Dp): Dp = UiPresetState.config.cornerFor(base)
