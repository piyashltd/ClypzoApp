package com.clypzo.tv

import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type

/**
 * Modal D-pad focus trap (Filter panel, update dialog).
 *
 * The pinned Compose BOM (2024.09.00, ui 1.7.x) supports
 * `focusProperties { exit = { FocusRequester.Cancel } }`: any focus
 * search that would leave this focus group -- Up, Down, Left, Right
 * and Next/Previous alike -- is cancelled, so focus can never fall
 * through to the page (or the nav) underneath a modal surface. The
 * scrim behind the modal stays a plain background: it is never
 * clickable/focusable, so there is no invisible focus target.
 *
 * Apply to the modal card/panel itself, not to the scrim.
 */
@OptIn(ExperimentalComposeUiApi::class)
internal fun Modifier.tvModalFocusTrap(): Modifier =
    this
        .focusProperties { exit = { FocusRequester.Cancel } }
        .focusGroup()

/**
 * Explicit content -> nav edge key for one focusable element.
 *
 * Spatial focus search alone is not deterministic at screen edges
 * (a header button may find a card below instead of the nav, a
 * bottom-dock screen may have no candidate below the last row at
 * all), so the element that sits on a content edge declares which
 * edges it owns and the current [TvNavStyle] decides which of those
 * edges leads to the nav:
 *
 * - top nav (floating pill / top strip): Up from a [top] element
 * - left rail (collapsible / icon only): Left from a [left] element
 * - right rail: Right from a [right] element
 * - bottom dock: Down from a [bottom] element (the header when
 *   nothing focusable sits below it, otherwise the last row, so
 *   there is always a deterministic path down to the dock)
 *
 * Non-edge directions are left to normal spatial search, so e.g.
 * Up from a first-row card still lands on the header controls and
 * only the header's own Up exits to the nav.
 */
internal fun Modifier.tvContentEdge(
    navStyle: TvNavStyle,
    onFocusNav: () -> Unit,
    top: Boolean = false,
    bottom: Boolean = false,
    left: Boolean = false,
    right: Boolean = false,
): Modifier = onPreviewKeyEvent { event ->
    if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
    val exitsToNav = when (event.key) {
        Key.DirectionUp -> top &&
            (navStyle == TvNavStyle.FLOATING_TOP_PILL ||
                navStyle == TvNavStyle.TOP_STRIP)
        Key.DirectionDown -> bottom && navStyle == TvNavStyle.BOTTOM_DOCK
        Key.DirectionLeft -> left &&
            (navStyle == TvNavStyle.COLLAPSIBLE_LEFT_RAIL ||
                navStyle == TvNavStyle.ICON_ONLY_LEFT_RAIL)
        Key.DirectionRight -> right && navStyle == TvNavStyle.RIGHT_RAIL
        else -> false
    }
    if (exitsToNav) {
        onFocusNav()
        true
    } else {
        false
    }
}
