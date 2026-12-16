package com.clypzo.app.ui

import android.app.UiModeManager
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

/**
 * Android TV (Leanback) support, built only on the Compose UI/foundation
 * APIs already in the app — no androidx.tv dependency.
 *
 * Detection is done once in MainActivity and published through [LocalIsTv];
 * every TV-only layout tweak (overlay rail, overscan padding, bigger type,
 * wider cards) reads that local, so the phone UI is untouched.
 *
 * Motion rules for the whole TV UI (the v2.3 jitter fix): focus changes
 * animate ONLY transform (graphicsLayer scale/translation) and alpha, with
 * short tweens — never font size/weight, icon size or padding, which
 * reflow text and shift neighbours. No underdamped springs on focus: the
 * overshoot read as shaking when moving card to card. Scroll reveal is
 * visibility-gated (see [tvBringIntoViewOnFocus]) so an already-visible
 * card never triggers a scroll.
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

/** Collapsed overlay-rail width; content keeps this much fixed start inset. */
val TvRailCollapsedWidth = 76.dp

/** Expanded overlay-rail width (drawn over the content, never pushes it). */
val TvRailExpandedWidth = 252.dp

/** Horizontal content inset inside the TV content area (overscan-safe). */
val TvContentPaddingH = 32.dp

/** Focus scale/alpha tween: quick, critically damped by construction. */
internal fun tvFocusTween() = tween<Float>(durationMillis = 180, easing = FastOutSlowInEasing)

/**
 * Cinematic TV backdrop: a deep teal-black vertical gradient with a soft
 * cyan glow toward the top end, derived from the active colour scheme so
 * the Day theme gets the same treatment in light tones. Drawn once by the
 * TV shell behind the rail + content; screens stay transparent over it.
 */
@Composable
fun TvCinematicBackground(modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val topGlow = lerp(scheme.background, scheme.primary, 0.16f)
    val mid = lerp(scheme.background, scheme.surfaceContainerLow, 0.55f)
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    0f to mid,
                    0.55f to scheme.background,
                    1f to scheme.surfaceContainerLowest,
                )
            )
            .background(
                Brush.radialGradient(
                    colors = listOf(
                        topGlow.copy(alpha = 0.55f),
                        Color.Transparent,
                    ),
                    center = Offset(2100f, -200f),
                    radius = 1700f,
                )
            ),
    )
}

/**
 * Draws the single, unmistakable TV focus border used across the app: a
 * white outer ring with a teal (theme primary) ring just inside it, both
 * inside the element's bounds so lazy rows/grids never clip it. The white
 * ring reads on dark artwork/backgrounds, the teal ring reads on light
 * themes and on white focused buttons. [alpha] fades the ring in/out so
 * focus changes never pop.
 */
private fun DrawScope.drawTvFocusBorder(
    cornerRadius: Dp,
    ringWidth: Dp,
    teal: Color,
    emphasized: Boolean,
    alpha: Float,
) {
    if (alpha <= 0.01f) return
    val outerWidth = (if (emphasized) 3.dp else 2.dp).toPx()
    val innerWidth = ringWidth.toPx()
    val radiusPx = cornerRadius.toPx()
    drawRoundRect(
        color = Color.White.copy(alpha = alpha),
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
        color = teal.copy(alpha = alpha),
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
 * the focus target, the artwork owns the border, YouTube-style). The ring
 * fades with a short tween; layout never changes. No-op on phones.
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
    val alpha by animateFloatAsState(
        targetValue = if (focused) 1f else 0f,
        animationSpec = tween(durationMillis = 150, easing = FastOutSlowInEasing),
        label = "tvFocusBorderAlpha",
    )
    if (!tv) return this
    return this.drawWithContent {
        drawContent()
        drawTvFocusBorder(cornerRadius, ringWidth, teal, emphasized, alpha)
    }
}

/**
 * Visible D-pad focus indication for TV: the white+teal double ring drawn
 * inside the element's bounds (fading in) plus a gentle transform scale-up
 * while focused. The focused element is also raised (zIndex) so its scaled
 * edge draws above neighbours instead of sliding underneath them — one
 * clear focus at a time, never two half-hidden rings.
 *
 * Apply it BEFORE `clickable {}` (or as the `modifier` of a Material3
 * button/chip/card): those already own a focus target, and this modifier
 * observes it via `hasFocus`. Adding a second focus target around a
 * clickable would swallow the D-pad center / Enter key before it reaches
 * the clickable, so [makeFocusable] stays false for clickable elements and
 * is only set for elements that have no click handling of their own.
 * [onFocusedChange] lets the caller react to focus (button colours)
 * without adding a second onFocusChanged observer — react with colour or
 * alpha only, never size, or the row will reflow (v2.3 jitter).
 *
 * On phones this is a no-op (the modifier is returned unchanged), so touch
 * behaviour and layout are exactly as before.
 */
@Composable
fun Modifier.tvFocusRing(
    cornerRadius: Dp = 12.dp,
    focusedScale: Float = 1.04f,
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
        animationSpec = tvFocusTween(),
        label = "tvFocusScale",
    )
    val ringAlpha by animateFloatAsState(
        targetValue = if (focused) 1f else 0f,
        animationSpec = tween(durationMillis = 150, easing = FastOutSlowInEasing),
        label = "tvFocusRingAlpha",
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
            drawTvFocusBorder(
                cornerRadius, ringWidth, ringColor, emphasized, ringAlpha,
            )
        }
        .then(if (makeFocusable) Modifier.focusable() else Modifier)
}

/**
 * Reveal-on-focus, visibility-gated. Compose's own focus relocation
 * already scrolls a newly focused element into view with a minimal
 * animated scroll; v2.3 ALSO requested bringIntoView on every focus
 * (with an expanded rect), so the LazyRow and LazyColumn both scrolled
 * on every card move — and a second time when the focus font-size change
 * re-measured the card — which is what shook.
 *
 * This version waits for that built-in reveal to settle, then checks the
 * element's actual window bounds: only if it is still (partially) outside
 * the overscan-safe viewport does it request one bringIntoView. A card
 * that is already fully visible triggers no scroll at all, and a
 * horizontal move never scrolls the page vertically because the rect
 * asked for is already vertically inside. [topInset] expands the checked
 * and revealed rect upward (the hero Watch button passes the hero height
 * so focusing it scrolls the whole hero back into view; poster cards
 * pass 0 — revealing the card is enough, the row title follows).
 * No-op on phones.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Modifier.tvBringIntoViewOnFocus(topInset: Dp = 0.dp): Modifier {
    val tv = LocalIsTv.current
    val requester = remember { BringIntoViewRequester() }
    val density = LocalDensity.current
    val configuration = LocalConfiguration.current
    var focused by remember { mutableStateOf(false) }
    // Plain holder, not snapshot state: bounds update on every scroll
    // frame and must not recompose or restart the effect.
    val coordsHolder = remember { object { var coords: LayoutCoordinates? = null } }
    LaunchedEffect(tv, focused, topInset) {
        if (!tv || !focused) return@LaunchedEffect
        // Let Compose's built-in focus relocation finish first; in the
        // common case the element is fully visible by now and we do
        // nothing at all.
        delay(280L)
        val coords = coordsHolder.coords ?: return@LaunchedEffect
        if (!coords.isAttached) return@LaunchedEffect
        val bounds = coords.boundsInWindow()
        val topInsetPx = with(density) { topInset.toPx() }
        val safeLeft = with(density) { (TvRailCollapsedWidth + 8.dp).toPx() }
        val safeRight = with(density) {
            (configuration.screenWidthDp.dp - 20.dp).toPx()
        }
        val safeTop = with(density) { 12.dp.toPx() }
        val safeBottom = with(density) {
            (configuration.screenHeightDp.dp - 12.dp).toPx()
        }
        val threshold = with(density) { 2.dp.toPx() }
        val fullyVisible =
            bounds.left >= safeLeft - threshold &&
                bounds.right <= safeRight + threshold &&
                bounds.top - topInsetPx >= safeTop - threshold &&
                bounds.bottom <= safeBottom + threshold
        if (fullyVisible) return@LaunchedEffect
        try {
            requester.bringIntoView(
                Rect(
                    left = 0f,
                    top = -topInsetPx,
                    right = coords.size.width.toFloat(),
                    bottom = coords.size.height.toFloat(),
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Scroll parent gone mid-request; focus itself is fine.
        }
    }
    if (!tv) return this
    return this
        .bringIntoViewRequester(requester)
        .onGloballyPositioned { coordsHolder.coords = it }
        .onFocusChanged { state ->
            focused = state.isFocused || state.hasFocus
        }
}

/**
 * Explicit ▲ target on TV: pressing Up from this element goes straight to
 * [target] instead of relying on spatial search. Used by the first poster
 * row so ▲ always returns to the hero Watch button (and its
 * bringIntoView scrolls the hero back), even when the hero is partly
 * scrolled out. If the target is not composed, focus simply stays.
 * No-op on phones or when [target] is null.
 */
@Composable
fun Modifier.tvFocusUpTo(target: FocusRequester?): Modifier {
    val tv = LocalIsTv.current
    if (!tv || target == null) return this
    return this.focusProperties { up = target }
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
 * as soon as focus lands. Callers that must win deterministically over a
 * long load (hero Watch) pass a larger [retryCount]; callers that must not
 * steal focus back after the user moved away keep the short default and
 * gate [enabled] on a one-shot memory (see HomeScreen).
 */
@Composable
fun Modifier.tvInitialFocus(
    enabled: Boolean = true,
    retryCount: Int = 8,
): Modifier {
    val tv = LocalIsTv.current
    val focusRequester = remember { FocusRequester() }
    var focused by remember { mutableStateOf(false) }
    LaunchedEffect(tv, enabled) {
        if (tv && enabled) {
            repeat(retryCount) {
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
