package com.clypzo.tv

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Cinematic opening splash, coloured by the ACTIVE interface preset:
 * whichever theme is saved in Settings, the splash uses that
 * preset's background, accent, secondary accent, text colours and
 * corner style (Ambient Glass ice blue, Cinema Dark crimson, Otaku
 * orange, Regal gold, Aurora mint, Neon magenta). The preset is
 * restored from storage before first render, so the splash already
 * matches the theme the app is about to open in.
 *
 * Sequence (~1.8s): dark screen, red glow, the red NetCut "N"
 * zooms in, "NetCut TV" letters stagger in, tagline fades, progress line fills,
 * then the whole splash fades out over the already-loading Home.
 * Any remote key (or Back) skips it instantly. It holds focus while
 * visible so D-pad presses cannot navigate the page behind it; the
 * caller moves focus to the content entry when it finishes.
 */
@Composable
internal fun TvSplash(config: UiPresetConfig, onFinished: () -> Unit) {
    var finished by remember { mutableStateOf(false) }
    fun finish() {
        if (!finished) {
            finished = true
            onFinished()
        }
    }
    BackHandler { finish() }

    val progress = remember { Animatable(0f) }
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        runCatching { focusRequester.requestFocus() }
        progress.animateTo(1f, tween(durationMillis = 1800))
        finish()
    }
    val t = progress.value
    // Phase helpers: each element eases in over its own slice of t.
    fun phase(start: Float, end: Float): Float =
        ((t - start) / (end - start)).coerceIn(0f, 1f)
    val exitAlpha = 1f - phase(0.86f, 1f)
    val logoIn = phase(0.02f, 0.34f)
    val taglineIn = phase(0.52f, 0.72f)
    val accent = config.accent
    val secondary = config.secondaryAccent
    // Letter colour on the accent disc: dark text on light accents
    // (gold/mint/ice), white on saturated ones (crimson/orange/magenta).
    val luminance = 0.299f * accent.red + 0.587f * accent.green + 0.114f * accent.blue
    val onAccent = if (luminance > 0.45f) Color.Black else Color.White

    Box(
        Modifier.fillMaxSize()
            .background(config.background)
            .focusRequester(focusRequester)
            .onPreviewKeyEvent { event ->
                // Any remote key skips the splash; consume it so the
                // press cannot also act on the page behind.
                if (event.type == KeyEventType.KeyDown) {
                    finish()
                    true
                } else {
                    true
                }
            }
            .focusable()
            .graphicsLayer { alpha = exitAlpha },
        contentAlignment = Alignment.Center,
    ) {
        // Accent glow behind the logo, tinted by the active theme.
        Box(
            Modifier.fillMaxSize().background(
                Brush.radialGradient(
                    listOf(accent.copy(alpha = 0.30f * logoIn), Color.Transparent),
                    radius = 1150f,
                )
            )
        )
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(
                    listOf(Color.Transparent, config.background.copy(alpha = 0.85f))
                )
            )
        )
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            // Red NetCut "N": cinematic zoom-in with a soft settle.
            val logoScale = 0.55f + 0.45f * logoIn
            Box(
                Modifier.size(132.dp)
                    .graphicsLayer {
                        scaleX = logoScale
                        scaleY = logoScale
                        alpha = logoIn
                    }
                    .clip(RoundedCornerShape(config.cornerFor(40.dp)))
                    .background(Color.Black.copy(alpha = 0.72f))
                    .border(
                        2.dp, NetCutBrand.Red.copy(alpha = 0.65f),
                        RoundedCornerShape(config.cornerFor(40.dp)),
                    ),
                contentAlignment = Alignment.Center,
            ) {
                NetCutNLogo(Modifier.size(118.dp), fontSize = 104)
            }
            Spacer(Modifier.height(26.dp))
            // "NetCut TV" letter by letter; "Cut" carries brand red.
            Row {
                "NetCut TV".forEachIndexed { index, letter ->
                    val letterIn = phase(0.22f + index * 0.04f, 0.42f + index * 0.04f)
                    Text(
                        letter.toString(),
                        color = if (index in 3..5) NetCutBrand.Red else config.textPrimary,
                        fontSize = 58.sp,
                        fontWeight = FontWeight.Black,
                        modifier = Modifier.graphicsLayer {
                            alpha = letterIn
                            translationY = (1f - letterIn) * 26f
                        },
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            Text(
                "সব গল্প, এক স্ক্রিনে",
                color = config.textSecondary, fontSize = 20.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.graphicsLayer { alpha = taglineIn },
            )
            Spacer(Modifier.height(30.dp))
            // Thin progress line in the theme accent.
            Box(
                Modifier.width(220.dp).height(4.dp)
                    .clip(RoundedCornerShape(50))
                    .background(Color.White.copy(alpha = 0.14f))
            ) {
                Box(
                    Modifier.fillMaxWidth(phase(0.05f, 0.86f)).height(4.dp)
                        .clip(RoundedCornerShape(50))
                        .background(Brush.horizontalGradient(listOf(NetCutBrand.Red, NetCutBrand.DarkRed)))
                )
            }
            Spacer(Modifier.height(16.dp))
            Text(
                config.displayName.uppercase(),
                color = accent.copy(alpha = 0.9f), fontSize = 13.sp,
                fontWeight = FontWeight.Bold, letterSpacing = 3.sp,
                modifier = Modifier.graphicsLayer { alpha = taglineIn },
            )
        }
        Text(
            "NetCut TV",
            color = config.textSecondary.copy(alpha = 0.75f),
            fontSize = 13.sp, fontWeight = FontWeight.Bold, letterSpacing = 4.sp,
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 34.dp)
                .graphicsLayer { alpha = taglineIn },
        )
    }
}
