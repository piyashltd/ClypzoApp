package com.clypzo.app.player

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput

/**
 * Prompt Phase 7 gesture surface. The production player keeps its richer
 * brightness/volume/seek gesture handling; this overlay provides the same
 * tap contract for embed/simple playback surfaces.
 */
@Composable
fun PlayerGestureOverlay(
    onToggleControls: () -> Unit,
    onSeekBack: () -> Unit,
    onSeekForward: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier.fillMaxSize().pointerInput(Unit) {
            detectTapGestures(
                onTap = { onToggleControls() },
                onDoubleTap = { offset ->
                    if (offset.x < size.width / 2f) onSeekBack() else onSeekForward()
                },
            )
        }
    )
}
