package com.clypzo.tv

import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween

/**
 * Shared iOS-like motion language for the TV UI.
 *
 * Focus and panel movement use a soft, slightly under-damped spring
 * (the familiar iOS settle) instead of linear tweens, while colour and
 * backdrop changes use short ease-out fades. Specs are shared constants
 * so every screen moves the same way and no screen invents its own
 * timing. All animated properties are draw-only (scale/alpha/offset in
 * graphicsLayer), never layout size, so motion cannot shift the page.
 */
internal object TvMotion {
    /** Focus zoom / nav indicator: soft spring, no overshoot wobble. */
    fun <T> focusSpring(): FiniteAnimationSpec<T> = spring(
        dampingRatio = 0.82f,
        stiffness = Spring.StiffnessMediumLow,
    )

    /** Panel / shelf entrance: a touch firmer so it lands cleanly. */
    fun <T> panelSpring(): FiniteAnimationSpec<T> = spring(
        dampingRatio = 0.88f,
        stiffness = Spring.StiffnessMedium,
    )

    /** Screen change: gentle fade + rise, iOS push feel. */
    fun <T> screenSpring(): FiniteAnimationSpec<T> = spring(
        dampingRatio = 0.9f,
        stiffness = Spring.StiffnessMediumLow,
    )

    /** Colour / border / backdrop fades. */
    fun <T> fade(durationMs: Int = 220): FiniteAnimationSpec<T> =
        tween(durationMillis = durationMs)

    /** Hero backdrop crossfade while idle-rotating. */
    fun <T> backdropFade(): FiniteAnimationSpec<T> = tween(durationMillis = 750)
}
