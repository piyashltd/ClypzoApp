@file:OptIn(androidx.media3.common.util.UnstableApi::class)

package com.clypzo.app.player

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.ui.PlayerView
import com.clypzo.app.download.DownloadEngine
import com.clypzo.app.download.DownloadRepository
import java.util.Locale

/**
 * Full-screen HLS player.
 *
 * Playback controls (play/pause, seek bar, buffering spinner) come from
 * Media3's [PlayerView] controller. The custom top bar adds back + title,
 * playback speed, quality/audio/subtitle track selection and a landscape
 * fullscreen toggle.
 *
 * When [downloadId] is non-null the stream is read through a [CacheDataSource]
 * over the download engine's shared cache, so a completed download plays with
 * no network. The exact URI that was downloaded (variant playlist) is looked
 * up from the repository so the playlist URI matches the cache keys; if that
 * lookup misses, [m3u8Url] is used. Anything not in cache falls back to the
 * network (and is written into the cache) instead of failing.
 */
@Composable
fun PlayerScreen(
    title: String,
    m3u8Url: String,
    downloadId: String?,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }

    val trackSelector = remember { DefaultTrackSelector(context) }
    val player = remember(m3u8Url, downloadId) {
        buildPlayer(context, trackSelector, m3u8Url, downloadId)
    }

    var speed by remember { mutableStateOf(1f) }
    var showSpeedDialog by remember { mutableStateOf(false) }
    var showTracksDialog by remember { mutableStateOf(false) }
    var isFullscreen by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    // Bumped whenever the available/selected tracks change, to recompose dialogs.
    var tracksVersion by remember { mutableStateOf(0) }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                errorMessage = error.message ?: "Playback error"
            }

            override fun onTracksChanged(tracks: Tracks) {
                tracksVersion++
            }
        }
        player.addListener(listener)
        onDispose {
            player.removeListener(listener)
            player.release()
        }
    }

    // Always leave the activity the way we found it.
    DisposableEffect(activity) {
        onDispose {
            if (activity != null) {
                activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                setSystemBarsVisible(activity, visible = true)
            }
        }
    }

    fun toggleFullscreen() {
        isFullscreen = !isFullscreen
        if (activity != null) {
            activity.requestedOrientation = if (isFullscreen) {
                ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            } else {
                ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            }
            setSystemBarsVisible(activity, visible = !isFullscreen)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black),
    ) {
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    this.player = player
                    useController = true
                    controllerShowTimeoutMs = 3_000
                    keepScreenOn = true
                    layoutParams = FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT,
                    )
                }
            },
            update = { view -> view.player = player },
            modifier = Modifier.fillMaxSize(),
        )

        // Custom top bar: back + title on the left, actions on the right.
        Row(
            modifier = Modifier
                .align(Alignment.TopStart)
                .fillMaxWidth()
                .background(Color.Black.copy(alpha = 0.45f))
                .padding(horizontal = 4.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(onClick = onBack) {
                Text("‹ Back", color = Color.White)
            }
            Text(
                text = title,
                color = Color.White,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = { showSpeedDialog = true }) {
                Text(formatSpeed(speed), color = Color.White)
            }
            TextButton(onClick = { showTracksDialog = true }) {
                Text("Tracks", color = Color.White)
            }
            TextButton(onClick = { toggleFullscreen() }) {
                Text(if (isFullscreen) "⤡" else "⤢", color = Color.White)
            }
        }

        val error = errorMessage
        if (error != null) {
            Column(
                modifier = Modifier
                    .align(Alignment.Center)
                    .background(Color.Black.copy(alpha = 0.75f))
                    .padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = "Could not play this video",
                    color = Color.White,
                    style = MaterialTheme.typography.titleMedium,
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = error,
                    color = Color.White.copy(alpha = 0.8f),
                    style = MaterialTheme.typography.bodySmall,
                )
                Spacer(modifier = Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.Center) {
                    TextButton(
                        onClick = {
                            errorMessage = null
                            player.prepare()
                            player.play()
                        }
                    ) { Text("Retry", color = Color.White) }
                    TextButton(onClick = onBack) { Text("Back", color = Color.White) }
                }
            }
        }
    }

    if (showSpeedDialog) {
        AlertDialog(
            onDismissRequest = { showSpeedDialog = false },
            title = { Text("Playback speed") },
            text = {
                Column {
                    for (option in listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f)) {
                        SelectableRow(
                            label = formatSpeed(option),
                            selected = option == speed,
                            onClick = {
                                speed = option
                                player.setPlaybackSpeed(option)
                                showSpeedDialog = false
                            },
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showSpeedDialog = false }) { Text("Close") }
            },
        )
    }

    if (showTracksDialog) {
        TrackSelectionDialog(
            player = player,
            trackSelector = trackSelector,
            tracksVersion = tracksVersion,
            onChanged = { tracksVersion++ },
            onDismiss = { showTracksDialog = false },
        )
    }
}

private fun buildPlayer(
    context: Context,
    trackSelector: DefaultTrackSelector,
    m3u8Url: String,
    downloadId: String?,
): ExoPlayer {
    val httpFactory = DownloadEngine.httpDataSourceFactory()
    val dataSourceFactory: DataSource.Factory
    val streamUrl: String
    if (downloadId != null) {
        // Offline: same SimpleCache the DownloadManager wrote to.
        streamUrl = DownloadRepository.get(context).downloadedUriFor(downloadId) ?: m3u8Url
        dataSourceFactory = CacheDataSource.Factory()
            .setCache(DownloadEngine.downloadCache(context))
            .setUpstreamDataSourceFactory(httpFactory)
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
    } else {
        streamUrl = m3u8Url
        dataSourceFactory = httpFactory
    }
    val mediaItem = MediaItem.Builder()
        .setUri(streamUrl)
        .setMimeType(MimeTypes.APPLICATION_M3U8)
        .build()
    val mediaSource = HlsMediaSource.Factory(dataSourceFactory).createMediaSource(mediaItem)
    return ExoPlayer.Builder(context)
        .setTrackSelector(trackSelector)
        .build()
        .apply {
            setMediaSource(mediaSource)
            prepare()
            playWhenReady = true
        }
}

// ---- track selection ----

private data class TrackOption(
    val type: Int,
    val group: Tracks.Group,
    val indexInGroup: Int,
    val label: String,
    val selected: Boolean,
)

@Composable
private fun TrackSelectionDialog(
    player: ExoPlayer,
    trackSelector: DefaultTrackSelector,
    tracksVersion: Int,
    onChanged: () -> Unit,
    onDismiss: () -> Unit,
) {
    // tracksVersion changes on every track change, so options/selection refresh.
    val options = remember(player.currentTracks, tracksVersion) { collectTrackOptions(player) }
    val videoOptions = options.filter { it.type == C.TRACK_TYPE_VIDEO }
    val audioOptions = options.filter { it.type == C.TRACK_TYPE_AUDIO }
    val textOptions = options.filter { it.type == C.TRACK_TYPE_TEXT }

    fun applyOverride(option: TrackOption) {
        try {
            val builder = trackSelector.buildUponParameters()
            builder.setTrackTypeDisabled(option.type, false)
            builder.setOverrideForType(
                TrackSelectionOverride(option.group.mediaTrackGroup, option.indexInGroup)
            )
            trackSelector.setParameters(builder)
        } catch (e: Exception) {
            // Track vanished between listing and tapping; ignore.
        }
        onChanged()
    }

    fun applyAuto(type: Int) {
        try {
            val builder = trackSelector.buildUponParameters()
            builder.clearOverridesOfType(type)
            builder.setTrackTypeDisabled(type, false)
            trackSelector.setParameters(builder)
        } catch (e: Exception) {
        }
        onChanged()
    }

    fun applySubtitlesOff() {
        try {
            val builder = trackSelector.buildUponParameters()
            builder.clearOverridesOfType(C.TRACK_TYPE_TEXT)
            builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
            trackSelector.setParameters(builder)
        } catch (e: Exception) {
        }
        onChanged()
    }

    fun hasOverride(type: Int): Boolean = try {
        trackSelector.parameters.overrides.values.any { it.mediaTrackGroup.type == type }
    } catch (e: Exception) {
        false
    }

    fun subtitlesDisabled(): Boolean = try {
        trackSelector.parameters.disabledTrackTypes.contains(C.TRACK_TYPE_TEXT)
    } catch (e: Exception) {
        false
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Quality, audio & subtitles") },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                if (options.isEmpty()) {
                    Text("No tracks available yet. Wait for the video to start loading.")
                }
                if (videoOptions.isNotEmpty()) {
                    TrackSectionTitle("Quality")
                    SelectableRow(
                        label = "Auto",
                        selected = !hasOverride(C.TRACK_TYPE_VIDEO),
                        onClick = { applyAuto(C.TRACK_TYPE_VIDEO) },
                    )
                    for (option in videoOptions) {
                        SelectableRow(
                            label = option.label,
                            selected = option.selected,
                            onClick = { applyOverride(option) },
                        )
                    }
                }
                if (audioOptions.isNotEmpty()) {
                    TrackSectionTitle("Audio")
                    SelectableRow(
                        label = "Auto",
                        selected = !hasOverride(C.TRACK_TYPE_AUDIO),
                        onClick = { applyAuto(C.TRACK_TYPE_AUDIO) },
                    )
                    for (option in audioOptions) {
                        SelectableRow(
                            label = option.label,
                            selected = option.selected,
                            onClick = { applyOverride(option) },
                        )
                    }
                }
                if (textOptions.isNotEmpty()) {
                    TrackSectionTitle("Subtitles")
                    SelectableRow(
                        label = "Off",
                        selected = subtitlesDisabled(),
                        onClick = { applySubtitlesOff() },
                    )
                    SelectableRow(
                        label = "Auto",
                        selected = !subtitlesDisabled() && !hasOverride(C.TRACK_TYPE_TEXT),
                        onClick = { applyAuto(C.TRACK_TYPE_TEXT) },
                    )
                    for (option in textOptions) {
                        SelectableRow(
                            label = option.label,
                            selected = option.selected && !subtitlesDisabled(),
                            onClick = { applyOverride(option) },
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Done") }
        },
    )
}

@Composable
private fun TrackSectionTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(top = 14.dp, bottom = 4.dp),
    )
}

@Composable
private fun SelectableRow(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() }
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text = if (selected) "●  " else "○  ")
        Text(text = label, style = MaterialTheme.typography.bodyLarge)
    }
}

private fun collectTrackOptions(player: ExoPlayer): List<TrackOption> {
    val result = mutableListOf<TrackOption>()
    val tracks = try {
        player.currentTracks
    } catch (e: Exception) {
        return result
    }
    for (group in tracks.groups) {
        val type = group.type
        if (type != C.TRACK_TYPE_VIDEO && type != C.TRACK_TYPE_AUDIO && type != C.TRACK_TYPE_TEXT) {
            continue
        }
        for (index in 0 until group.length) {
            if (!group.isTrackSupported(index)) continue
            val format = group.getTrackFormat(index)
            result.add(
                TrackOption(
                    type = type,
                    group = group,
                    indexInGroup = index,
                    label = trackLabel(type, format, index),
                    selected = group.isTrackSelected(index),
                )
            )
        }
    }
    // Highest quality first.
    return result.sortedWith(
        compareBy<TrackOption> { it.type }
            .thenByDescending { it.group.getTrackFormat(it.indexInGroup).height }
            .thenByDescending { it.group.getTrackFormat(it.indexInGroup).bitrate }
    )
}

private fun trackLabel(type: Int, format: Format, indexInGroup: Int): String {
    return when (type) {
        C.TRACK_TYPE_VIDEO -> {
            val resolution = when {
                format.height > 0 -> "${format.height}p"
                format.width > 0 && format.height > 0 -> "${format.width}×${format.height}"
                else -> "Video ${indexInGroup + 1}"
            }
            if (format.bitrate > 0) {
                String.format(Locale.US, "%s · %.1f Mbps", resolution, format.bitrate / 1_000_000.0)
            } else {
                resolution
            }
        }
        C.TRACK_TYPE_AUDIO -> {
            val name = format.label?.takeIf { it.isNotBlank() }
                ?: format.language?.takeIf { it.isNotBlank() }?.uppercase(Locale.US)
                ?: "Audio ${indexInGroup + 1}"
            val channels = when (format.channelCount) {
                1 -> "Mono"
                2 -> "Stereo"
                6 -> "5.1"
                8 -> "7.1"
                else -> if (format.channelCount > 0) "${format.channelCount}ch" else ""
            }
            if (channels.isEmpty()) name else "$name · $channels"
        }
        else -> {
            format.label?.takeIf { it.isNotBlank() }
                ?: format.language?.takeIf { it.isNotBlank() }?.uppercase(Locale.US)
                ?: "Subtitle ${indexInGroup + 1}"
        }
    }
}

// ---- small helpers ----

private fun formatSpeed(speed: Float): String {
    val text = if (speed == speed.toInt().toFloat()) {
        speed.toInt().toString()
    } else {
        String.format(Locale.US, "%.2f", speed).trimEnd('0').trimEnd('.')
    }
    return "${text}x"
}

private fun Context.findActivity(): Activity? {
    var current: Context? = this
    while (current is ContextWrapper) {
        if (current is Activity) return current
        current = current.baseContext
    }
    return current as? Activity
}

private fun setSystemBarsVisible(activity: Activity, visible: Boolean) {
    try {
        val controller = WindowInsetsControllerCompat(activity.window, activity.window.decorView)
        if (visible) {
            controller.show(WindowInsetsCompat.Type.systemBars())
        } else {
            controller.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
        }
    } catch (e: Exception) {
        // Fullscreen bars are cosmetic; never crash playback over them.
    }
}
