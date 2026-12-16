package com.clypzo.app.ui

import android.app.UiModeManager
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

/**
 * Android TV (Leanback) support, built only on the Compose UI/foundation
 * APIs already in the app — no androidx.tv dependency.
 *
 * Detection is done once in MainActivity and published through [LocalIsTv];
 * every TV-only layout tweak (side rail, overscan padding, bigger type,
 * wider cards) reads that local, so the phone UI is untouched.
 */

/** True when running on an Android TV / Leanback device. */
fun isTv(context: Context): Boolean {
    val uiModeManager =
        context.getSystemService(Context.UI_MODE_SERVICE) as? UiModeManager
    if (uiModeManager?.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION) {
        return true
    }
    return context.packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)
}

/** Whether the current composition is running on a TV. Default: phone. */
val LocalIsTv = compositionLocalOf { false }

/**
 * Draws the single, unmistakable TV focus border used across the app: a
 * white outer ring with a teal (theme primary) ring just inside it, both
 * inside the element's bounds so lazy rows/grids never clip it. The white
 * ring reads on dark artwork/backgrounds, the teal ring reads on light
 * themes and on white focused buttons.
 */
private fun DrawScope.drawTvFocusBorder(
    cornerRadius: Dp,
    ringWidth: Dp,
    teal: Color,
    emphasized: Boolean,
) {
    val outerWidth = (if (emphasized) 3.dp else 2.dp).toPx()
    val innerWidth = ringWidth.toPx()
    val radiusPx = cornerRadius.toPx()
    drawRoundRect(
        color = Color.White,
        topLeft = Offset(outerWidth / 2f, outerWidth / 2f),
        size = Size(
            width = (size.width - outerWidth).coerceAtLeast(0f),
            height = (size.height - outerWidth).coerceAtLeast(0f),
        ),
        cornerRadius = CornerRadius(radiusPx, radiusPx),
        style = Stroke(width = outerWidth),
    )
    val innerInset = outerWidth + innerWidth / 2f
    val innerRadius = (radiusPx - outerWidth).coerceAtLeast(0f)
    drawRoundRect(
        color = teal,
        topLeft = Offset(innerInset, innerInset),
        size = Size(
            width = (size.width - outerWidth * 2f - innerWidth)
                .coerceAtLeast(0f),
            height = (size.height - outerWidth * 2f - innerWidth)
                .coerceAtLeast(0f),
        ),
        cornerRadius = CornerRadius(innerRadius, innerRadius),
        style = Stroke(width = innerWidth),
    )
}

/**
 * Focus border for an element whose focus state is tracked by its parent
 * (e.g. the poster artwork inside a clickable card column: the column owns
 * the focus target, the artwork owns the border, YouTube-style). No-op on
 * phones and while unfocused.
 */
@Composable
fun Modifier.tvFocusBorder(
    focused: Boolean,
    cornerRadius: Dp = 12.dp,
    ringWidth: Dp = 3.dp,
    emphasized: Boolean = true,
): Modifier {
    val tv = LocalIsTv.current
    val teal = MaterialTheme.colorScheme.primary
    if (!tv || !focused) return this
    return this.drawWithContent {
        drawContent()
        drawTvFocusBorder(cornerRadius, ringWidth, teal, emphasized)
    }
}

/**
 * Visible D-pad focus indication for TV: the white+teal double ring drawn
 * inside the element's bounds plus a gentle scale-up while focused. The
 * focused element is also raised (zIndex) so its scaled edge draws above
 * neighbours instead of sliding underneath them — one clear focus at a
 * time, never two half-hidden rings.
 *
 * Apply it BEFORE `clickable {}` (or as the `modifier` of a Material3
 * button/chip/card): those already own a focus target, and this modifier
 * observes it via `hasFocus`. Adding a second focus target around a
 * clickable would swallow the D-pad center / Enter key before it reaches
 * the clickable, so [makeFocusable] stays false for clickable elements and
 * is only set for elements that have no click handling of their own.
 * [onFocusedChange] lets the caller react to focus (bigger title, button
 * colours) without adding a second onFocusChanged observer.
 *
 * On phones this is a no-op (the modifier is returned unchanged), so touch
 * behaviour and layout are exactly as before.
 */
@Composable
fun Modifier.tvFocusRing(
    cornerRadius: Dp = 12.dp,
    focusedScale: Float = 1.05f,
    ringWidth: Dp = 3.dp,
    emphasized: Boolean = false,
    onFocusedChange: ((Boolean) -> Unit)? = null,
    // Named makeFocusable (not focusable) so it cannot shadow the
    // Modifier.focusable() extension called below.
    makeFocusable: Boolean = false,
): Modifier {
    val tv = LocalIsTv.current
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (focused) focusedScale else 1f,
        animationSpec = spring(dampingRatio = 0.8f, stiffness = 450f),
        label = "tvFocusScale",
    )
    val ringColor = MaterialTheme.colorScheme.primary
    if (!tv) return this
    return this
        .zIndex(if (focused) 1f else 0f)
        .onFocusChanged { state ->
            val nowFocused = state.isFocused || state.hasFocus
            if (nowFocused != focused) {
                focused = nowFocused
                onFocusedChange?.invoke(nowFocused)
            }
        }
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
        .drawWithContent {
            drawContent()
            if (focused) {
                drawTvFocusBorder(cornerRadius, ringWidth, ringColor, emphasized)
            }
        }
        .then(if (makeFocusable) Modifier.focusable() else Modifier)
}

/**
 * Scrolls this element fully into view when it gains D-pad focus on TV.
 * This is what makes ◀▶ auto-scroll a LazyRow (and ▲▼ scroll the page):
 * Compose's directional search can land on a partially visible neighbour,
 * and this then reveals it completely instead of leaving the ring half
 * off-screen. [topInset] expands the revealed rect upward (e.g. a content
 * row passes its title height so the row title scrolls in with the card).
 * No-op on phones.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Modifier.tvBringIntoViewOnFocus(topInset: Dp = 0.dp): Modifier {
    val tv = LocalIsTv.current
    val requester = remember { BringIntoViewRequester() }
    val density = LocalDensity.current
    var focused by remember { mutableStateOf(false) }
    var size by remember { mutableStateOf(IntSize.Zero) }
    LaunchedEffect(tv, focused, size, topInset) {
        if (tv && focused && size != IntSize.Zero) {
            val topInsetPx = with(density) { topInset.toPx() }
            try {
                requester.bringIntoView(
                    Rect(
                        left = 0f,
                        top = -topInsetPx,
                        right = size.width.toFloat(),
                        bottom = size.height.toFloat(),
                    )
                )
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Scroll parent gone mid-request; focus itself is fine.
            }
        }
    }
    if (!tv) return this
    return this
        .bringIntoViewRequester(requester)
        .onSizeChanged { size = it }
        .onFocusChanged { state ->
            focused = state.isFocused || state.hasFocus
        }
}

/**
 * Remembers the last focused child of a lazy row/grid/column on TV and
 * restores it when focus re-enters (▲ back into a row lands on the poster
 * you left, not the first one), so vertical navigation between rows keeps
 * its column instead of resetting or getting lost. Lazy containers are
 * already focus groups; this only adds the restoration. No-op on phones.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun Modifier.tvFocusRestorer(): Modifier {
    val tv = LocalIsTv.current
    return if (tv) this.focusRestorer() else this
}

/**
 * Marks a plain Row/Column as one D-pad focus group on TV (left/right
 * stays inside the group until its edge, then exits), for control rows
 * that are not lazy containers. No-op on phones.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Modifier.tvFocusGroup(): Modifier {
    val tv = LocalIsTv.current
    return if (tv) this.focusGroup() else this
}

/**
 * Keeps an element out of D-pad focus traversal on TV (still touchable).
 * For decorative/duplicate targets — hero dots, genre chips, checkboxes
 * inside an already-clickable row — that would otherwise add pointless
 * stops between real actions. No-op on phones.
 */
@Composable
fun Modifier.tvSkipFocus(): Modifier {
    val tv = LocalIsTv.current
    return if (tv) {
        this.focusProperties { canFocus = false }
    } else {
        this
    }
}

/**
 * Requests D-pad focus for this element when it first appears on TV
 * (e.g. the hero Watch button on Home, the first poster in a catalog, the
 * search field, the selected quality card in the download sheet). Apply to
 * the focusable element itself (clickable / button / text field). No-op on
 * phones.
 *
 * The request is retried briefly until it succeeds: on a screen transition
 * (or while a skeleton is being replaced by real content) the element may
 * not be placed/focusable on the very first frame, and a single failed
 * request used to leave focus on the side rail or nowhere. Retrying stops
 * as soon as focus lands, and the window is short (~0.5s) so it cannot
 * steal focus back after the user has deliberately moved away.
 */
@Composable
fun Modifier.tvInitialFocus(enabled: Boolean = true): Modifier {
    val tv = LocalIsTv.current
    val focusRequester = remember { FocusRequester() }
    var focused by remember { mutableStateOf(false) }
    LaunchedEffect(tv, enabled) {
        if (tv && enabled) {
            repeat(8) {
                if (focused) return@LaunchedEffect
                runCatching { focusRequester.requestFocus() }
                delay(60L)
            }
        }
    }
    return if (tv) {
        this.onFocusChanged { focused = it.isFocused }
            .focusRequester(focusRequester)
    } else {
        this
    }
}
