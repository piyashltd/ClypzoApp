package com.clypzo.tv

import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

/**
 * Display-size metrics for Android TV / Google TV.
 *
 * TVs report very different dp sizes (a 720p panel, a 1080p panel at
 * xhdpi, and a 4K panel can all land far apart), so fixed card sizes
 * either waste a big screen or overflow a small one. Metrics are
 * derived once from the window size at the app root and shared via
 * [LocalTvLayout]: bigger displays get more, slightly smaller cards
 * per row; smaller displays keep cards readable instead of shrinking
 * text below TV distance.
 */
data class TvLayoutMetrics(
    val menuWidth: Dp,
    val topInset: Dp,
    val bottomInset: Dp = 0.dp,
    val navOnRight: Boolean = false,
    val pagePadding: Dp,
    val posterWidth: Dp,
    val gridColumns: Int,
    val searchColumns: Int,
    val titleSize: TextUnit,
    val heroTitleSize: TextUnit,
    val detailTitleSize: TextUnit,
    val rowTitleSize: TextUnit,
    val cardTitleSize: TextUnit,
    val cardMetaSize: TextUnit,
    val bodySize: TextUnit,
    val heroTextWidth: Dp,
    val detailTextWidth: Dp,
) {
    val posterHeight: Dp get() = posterWidth * 1.5f
    val continueWidth: Dp get() = posterWidth * 1.75f
    val continueHeight: Dp get() = continueWidth * 0.5625f
    val ottWidth: Dp get() = posterWidth * 1.24f
    val ottHeight: Dp get() = ottWidth * 0.57f
    val episodeWidth: Dp get() = posterWidth * 1.24f
}

fun tvLayoutMetrics(widthDp: Float, heightDp: Float, preset: UiPreset = UiPreset.AMBIENT_GLASS): TvLayoutMetrics {
    val baseColumns = when {
        widthDp >= 1700f -> 9
        widthDp >= 1350f -> 8
        widthDp >= 1050f -> 7
        widthDp >= 800f -> 6
        widthDp >= 620f -> 5
        else -> 4
    }
    // Density per preset: Otaku/Neon compact (+1 column), Regal
    // Theatre grand (-1, larger posters), others standard.
    val columns = when (preset) {
        UiPreset.OTAKU_GRID, UiPreset.NEON_ARCADE -> baseColumns + 1
        UiPreset.REGAL_GOLD -> (baseColumns - 1).coerceAtLeast(4)
        else -> baseColumns
    }
    // Reserved content inset for navigation. Ambient Glass uses a
    // floating top text pill (no side inset); Cinema/Otaku reserve a
    // fixed rail inset and the rail itself overlays when it expands,
    // so focus never pushes the page sideways.
    val menuWidth = when (preset) {
        UiPreset.AMBIENT_GLASS, UiPreset.REGAL_GOLD, UiPreset.NEON_ARCADE -> 0.dp
        UiPreset.OTAKU_GRID -> 84.dp
        UiPreset.CINEMA_DARK -> 96.dp
        // Aurora right rail carries icon + label, so it is wider.
        UiPreset.AURORA_WAVE -> 136.dp
    }
    val pagePadding = when {
        widthDp >= 1350f -> 56.dp
        widthDp >= 800f -> 42.dp
        else -> 28.dp
    }
    // Ambient top pill: 18dp top margin + 58dp pill = bottom edge at
    // 76dp. Screens add pagePadding (or 0.8x) on top of this inset,
    // so the inset is only the remainder up to a ~96dp content top --
    // a full 92dp inset plus pagePadding pushed every title far below
    // the nav bar (Md.'s TV photo, 2026-12-30).
    val topInset = when (preset) {
        UiPreset.AMBIENT_GLASS -> (96f - pagePadding.value).coerceAtLeast(0f).dp
        // Neon top strip is 62dp tall; content top lands at ~86dp.
        UiPreset.NEON_ARCADE -> (86f - pagePadding.value).coerceAtLeast(0f).dp
        else -> 0.dp
    }
    // Regal bottom dock overlays the bottom edge; scrollable content
    // reserves this so the last row can clear the dock.
    val bottomInset = if (preset == UiPreset.REGAL_GOLD) 108.dp else 0.dp
    // Fit `columns` posters (plus gaps and a peek of the next card)
    // into the content area beside the side menu.
    val contentWidth = widthDp - menuWidth.value - pagePadding.value * 2
    val gap = 16f
    val fitted = (contentWidth - gap * columns) / (columns + 0.35f)
    val posterWidth = fitted.coerceIn(104f, 176f).roundToInt().dp
    val compact = widthDp < 800f || heightDp < 500f
    val large = widthDp >= 1350f
    return TvLayoutMetrics(
        menuWidth = menuWidth,
        topInset = topInset,
        bottomInset = bottomInset,
        navOnRight = preset == UiPreset.AURORA_WAVE,
        pagePadding = pagePadding,
        posterWidth = posterWidth,
        gridColumns = columns,
        searchColumns = (columns - 2).coerceAtLeast(3),
        titleSize = when { compact -> 30.sp; large -> 42.sp; else -> 38.sp },
        heroTitleSize = when { compact -> 34.sp; large -> 54.sp; else -> 46.sp },
        detailTitleSize = when { compact -> 38.sp; large -> 58.sp; else -> 52.sp },
        rowTitleSize = when { compact -> 20.sp; large -> 27.sp; else -> 24.sp },
        cardTitleSize = if (compact) 13.sp else 15.sp,
        cardMetaSize = if (compact) 11.sp else 12.sp,
        bodySize = if (compact) 15.sp else 17.sp,
        heroTextWidth = (contentWidth * 0.62f).coerceIn(420f, 760f).dp,
        detailTextWidth = (contentWidth * 0.72f).coerceIn(480f, 860f).dp,
    )
}

val LocalTvLayout = compositionLocalOf {
    tvLayoutMetrics(960f, 540f)
}
