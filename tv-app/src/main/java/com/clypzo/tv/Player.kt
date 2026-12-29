package com.clypzo.tv

import android.view.KeyEvent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.delay

data class PlayRequest(
    val detail: ContentDetail,
    val episode: Episode?, // null = movie
    val url: String,
    val startPositionMs: Long = 0,
)

private data class TrackOption(val label: String, val group: Tracks.Group?, val index: Int)

@Composable
fun TvPlayer(
    request: PlayRequest,
    accent: Color,
    autoNext: Boolean,
    onProgress: (Long, Long) -> Unit,
    onNextEpisode: () -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val player = remember {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(MediaItem.fromUri(request.url))
            if (request.startPositionMs > 0) seekTo(request.startPositionMs)
            prepare(); playWhenReady = true
        }
    }
    var controlsVisible by remember { mutableStateOf(true) }
    var panel by remember { mutableStateOf<String?>(null) } // quality|audio|subtitle|speed
    var isPlaying by remember { mutableStateOf(true) }
    var position by remember { mutableLongStateOf(0L) }
    var duration by remember { mutableLongStateOf(0L) }
    var tracks by remember { mutableStateOf<Tracks?>(null) }
    var ended by remember { mutableStateOf(false) }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) { isPlaying = playing }
            override fun onTracksChanged(t: Tracks) { tracks = t }
            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_ENDED) {
                    ended = true
                    if (autoNext) onNextEpisode()
                }
            }
        }
        player.addListener(listener)
        onDispose {
            onProgress(player.currentPosition, player.duration.coerceAtLeast(0))
            player.removeListener(listener); player.release()
        }
    }
    LaunchedEffect(player) {
        while (true) {
            position = player.currentPosition
            duration = player.duration.coerceAtLeast(0)
            if (position > 0) onProgress(position, duration)
            delay(1000)
        }
    }
    LaunchedEffect(controlsVisible, panel) {
        if (controlsVisible && panel == null) { delay(5000); controlsVisible = false }
    }

    fun togglePlay() { if (player.isPlaying) player.pause() else player.play(); controlsVisible = true }

    Box(
        Modifier.fillMaxSize().background(Color.Black)
            .onPreviewKeyEvent { e ->
                if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (e.nativeKeyEvent.keyCode) {
                    KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER,
                    KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> { togglePlay(); true }
                    KeyEvent.KEYCODE_DPAD_LEFT -> { player.seekTo((player.currentPosition - 10_000).coerceAtLeast(0)); controlsVisible = true; true }
                    KeyEvent.KEYCODE_DPAD_RIGHT -> { player.seekTo(player.currentPosition + 10_000); controlsVisible = true; true }
                    KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> { controlsVisible = true; false }
                    KeyEvent.KEYCODE_BACK -> {
                        if (panel != null) { panel = null; true }
                        else if (controlsVisible) { controlsVisible = false; true }
                        else { onBack(); true }
                    }
                    else -> false
                }
            }
            .focusable(),
    ) {
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    this.player = player
                    useController = false
                    setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING)
                }
            },
            modifier = Modifier.fillMaxSize(),
        )

        if (controlsVisible || panel != null) {
            Box(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.55f), Color.Transparent, Color.Black.copy(alpha = 0.8f)))
                )
            )
            Column(Modifier.fillMaxSize().padding(horizontal = 56.dp, vertical = 36.dp)) {
                Text(request.detail.summary.title, color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.Bold)
                request.episode?.let {
                    Text("Season ${it.season}  Episode ${it.number}", color = accent, fontSize = 17.sp)
                }
                Spacer(Modifier.weight(1f))
                // Seek bar
                val fraction = if (duration > 0) position.toFloat() / duration else 0f
                Box(Modifier.fillMaxWidth().height(5.dp).background(Color.White.copy(alpha = 0.3f), RoundedCornerShape(3.dp))) {
                    Box(Modifier.fillMaxWidth(fraction.coerceIn(0f, 1f)).fillMaxHeight().background(accent, RoundedCornerShape(3.dp)))
                }
                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("${fmtTime(position)} / ${fmtTime(duration)}", color = Color.White, fontSize = 16.sp)
                    Spacer(Modifier.weight(1f))
                    PlayerButton(if (isPlaying) "Pause" else "Play", accent) { togglePlay() }
                    Spacer(Modifier.width(10.dp))
                    PlayerButton("-10s", accent) { player.seekTo((player.currentPosition - 10_000).coerceAtLeast(0)) }
                    Spacer(Modifier.width(10.dp))
                    PlayerButton("+10s", accent) { player.seekTo(player.currentPosition + 10_000) }
                    if (request.episode != null) {
                        Spacer(Modifier.width(10.dp))
                        PlayerButton("Next Episode", accent) { onNextEpisode() }
                    }
                }
                Spacer(Modifier.height(12.dp))
                Row {
                    listOf("Quality", "Audio", "Subtitles", "Speed").forEach { name ->
                        PlayerButton(name, accent, selected = panel == name.lowercase()) {
                            panel = if (panel == name.lowercase()) null else name.lowercase()
                        }
                        Spacer(Modifier.width(10.dp))
                    }
                }
                panel?.let { p ->
                    Spacer(Modifier.height(14.dp))
                    TrackPanel(p, tracks, player, accent) { panel = null }
                }
            }
        }
        if (ended && !autoNext) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("Finished", color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(16.dp))
                    Row {
                        if (request.episode != null) {
                            PlayerButton("Next Episode", accent) { onNextEpisode() }
                            Spacer(Modifier.width(12.dp))
                        }
                        PlayerButton("Back", accent) { onBack() }
                    }
                }
            }
        }
    }
}

@Composable
private fun TrackPanel(panel: String, tracks: Tracks?, player: ExoPlayer, accent: Color, onDone: () -> Unit) {
    if (panel == "speed") {
        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            items(listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f)) { speed ->
                PlayerButton("${speed}x", accent) {
                    player.playbackParameters = PlaybackParameters(speed); onDone()
                }
            }
        }
        return
    }
    val type = when (panel) {
        "quality" -> C.TRACK_TYPE_VIDEO
        "audio" -> C.TRACK_TYPE_AUDIO
        else -> C.TRACK_TYPE_TEXT
    }
    val options = remember(tracks, panel) {
        val list = mutableListOf<TrackOption>()
        if (panel == "quality") list += TrackOption("Auto", null, -1)
        if (panel == "subtitle") list += TrackOption("Off", null, -1)
        tracks?.groups?.filter { it.type == type }?.forEach { group ->
            for (i in 0 until group.length) {
                if (!group.isTrackSupported(i)) continue
                val format = group.getTrackFormat(i)
                val label = when (panel) {
                    "quality" -> if (format.height > 0) "${format.height}p" else "Video"
                    "audio" -> format.label ?: format.language ?: "Audio ${i + 1}"
                    else -> format.label ?: format.language ?: "Subtitle ${i + 1}"
                }
                list += TrackOption(label, group, i)
            }
        }
        list.distinctBy { it.label }
    }
    if (options.isEmpty()) {
        Text("No ${panel} tracks in this stream", color = Color.White.copy(alpha = 0.8f), fontSize = 16.sp)
        return
    }
    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        items(options) { option ->
            PlayerButton(option.label, accent) {
                val builder = player.trackSelectionParameters.buildUpon()
                if (option.group == null) {
                    builder.clearOverridesOfType(type)
                    if (panel == "subtitle") builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                } else {
                    if (panel == "subtitle") builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                    builder.setOverrideForType(
                        TrackSelectionOverride(option.group.mediaTrackGroup, listOf(option.index))
                    )
                }
                player.trackSelectionParameters = builder.build()
                onDone()
            }
        }
    }
}

@Composable
fun PlayerButton(label: String, accent: Color, selected: Boolean = false, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Box(
        Modifier
            .background(
                when { focused -> accent; selected -> accent.copy(alpha = 0.35f); else -> Color.White.copy(alpha = 0.14f) },
                RoundedCornerShape(10.dp),
            )
            .border(2.dp, if (focused) Color.White else Color.Transparent, RoundedCornerShape(10.dp))
            .onFocusChanged { focused = it.isFocused }
            .focusable()
            .clickable { onClick() }
            .padding(horizontal = 18.dp, vertical = 10.dp),
    ) {
        Text(label, color = if (focused) Color.Black else Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
    }
}

private fun fmtTime(ms: Long): String {
    if (ms <= 0) return "0:00"
    val totalSec = ms / 1000
    val h = totalSec / 3600; val m = (totalSec % 3600) / 60; val s = totalSec % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}
