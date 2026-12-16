package com.clypzo.app.ui

import android.app.UiModeManager
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.focusable
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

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
 * Visible D-pad focus indication for TV: a teal (theme primary) ring drawn
 * inside the element's bounds plus a gentle scale-up while focused.
 *
 * Apply it BEFORE `clickable {}` (or as the `modifier` of a Material3
 * button/chip/card): those already own a focus target, and this modifier
 * observes it via `hasFocus`, so the ring also shows when a focusable child
 * (e.g. the Watch button inside the hero slide) holds focus. Adding a
 * second focus target around a clickable would swallow the D-pad center /
 * Enter key before it reaches the clickable, so [makeFocusable] stays false
 * for clickable elements and is only set for elements that have no click
 * handling of their own.
 *
 * On phones this is a no-op (the modifier is returned unchanged), so touch
 * behaviour and layout are exactly as before.
 */
@Composable
fun Modifier.tvFocusRing(
    cornerRadius: Dp = 12.dp,
    focusedScale: Float = 1.05f,
    ringWidth: Dp = 3.dp,
    // Named makeFocusable (not focusable) so it cannot shadow the
    // Modifier.focusable() extension called below.
    makeFocusable: Boolean = false,
): Modifier {
    val tv = LocalIsTv.current
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (focused) focusedScale else 1f,
        animationSpec = spring(dampingRatio = 0.75f, stiffness = 500f),
        label = "tvFocusScale",
    )
    val ringColor = MaterialTheme.colorScheme.primary
    if (!tv) return this
    return this
        .onFocusChanged { state -> focused = state.isFocused || state.hasFocus }
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
        .drawWithContent {
            drawContent()
            if (focused) {
                val strokePx = ringWidth.toPx()
                val inset = strokePx / 2f
                drawRoundRect(
                    color = ringColor,
                    topLeft = Offset(inset, inset),
                    size = Size(
                        width = (size.width - strokePx).coerceAtLeast(0f),
                        height = (size.height - strokePx).coerceAtLeast(0f),
                    ),
                    cornerRadius = CornerRadius(
                        x = cornerRadius.toPx(),
                        y = cornerRadius.toPx(),
                    ),
                    style = Stroke(width = strokePx),
                )
            }
        }
        .then(if (makeFocusable) Modifier.focusable() else Modifier)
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
 * (e.g. the Home item in the side rail, the search field, the selected
 * quality card in the download sheet). Apply to the focusable element
 * itself (clickable / button / text field). No-op on phones, and a failed
 * request (element not placed yet, focus already elsewhere) is ignored —
 * the first D-pad press then lands on the nearest focusable as usual.
 */
@Composable
fun Modifier.tvInitialFocus(enabled: Boolean = true): Modifier {
    val tv = LocalIsTv.current
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(tv, enabled) {
        if (tv && enabled) {
            runCatching { focusRequester.requestFocus() }
        }
    }
    return if (tv) this.focusRequester(focusRequester) else this
}
