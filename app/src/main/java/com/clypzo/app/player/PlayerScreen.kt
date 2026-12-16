@file:OptIn(androidx.media3.common.util.UnstableApi::class)

package com.clypzo.app.player

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.graphics.Typeface
import android.media.AudioManager
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.onSizeChanged
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Audiotrack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ClosedCaption
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.HighQuality
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material.icons.filled.BrightnessMedium
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.changedToDown
import androidx.compose.ui.input.pointer.changedToUpOrCanceled
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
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
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.PlayerView
import com.clypzo.app.download.DownloadEngine
import com.clypzo.app.download.DownloadRepository
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

/** One playable episode, handed from the detail page to the fullscreen player. */
data class PlayerEpisodeRef(
    val season: Int,
    val number: Int,
    val title: String,
    val m3u8Url: String,
)

/**
 * Shared inline <-> fullscreen state.
 *
 * MainActivity swaps the whole composition between DetailScreen and
 * PlayerScreen, so neither screen can keep the other's state in `remember`.
 * The detail page writes the inline position/episode/playlist here before
 * opening fullscreen; the player reads it on entry (seek + Next Episode) and
 * writes the final position/episode back on exit, and the recreated detail
 * page consumes it to restore the inline player where the user left off.
 * Main-thread only, like the rest of the UI state.
 */
object PlayerHandoff {

    data class Snapshot(
        val contentKey: String,
        val title: String,
        val url: String,
        val positionMs: Long,
        val wasPlaying: Boolean,
        val season: Int?,
        val number: Int?,
        val episodes: List<PlayerEpisodeRef>,
        val returnPending: Boolean,
    )

    private var snapshot: Snapshot? = null

    fun prepareFromInline(
        contentKey: String,
        title: String,
        url: String,
        positionMs: Long,
        wasPlaying: Boolean,
        season: Int?,
        number: Int?,
        episodes: List<PlayerEpisodeRef>,
    ) {
        snapshot = Snapshot(
            contentKey = contentKey,
            title = title,
            url = url,
            positionMs = positionMs.coerceAtLeast(0L),
            wasPlaying = wasPlaying,
            season = season,
            number = number,
            episodes = episodes,
            returnPending = false,
        )
    }

    /**
     * Snapshot for a player opening [url], or null when this playback did not
     * come from the inline player (e.g. Downloads). If [url] is another
     * episode from the handed-over playlist (caller swapped episodes), the
     * snapshot follows it and the start position resets to zero.
     */
    fun snapshotForPlayback(url: String): Snapshot? {
        val current = snapshot ?: return null
        if (current.url == url) {
            val updated = current.copy(returnPending = false)
            snapshot = updated
            return updated
        }
        val episode = current.episodes.firstOrNull { it.m3u8Url == url } ?: return null
        val updated = current.copy(
            title = episode.title,
            url = episode.m3u8Url,
            positionMs = 0L,
            wasPlaying = true,
            season = episode.season,
            number = episode.number,
            returnPending = false,
        )
        snapshot = updated
        return updated
    }

    /** Records where fullscreen playback ended so the detail page can resume. */
    fun recordExit(
        contentKey: String?,
        title: String,
        url: String,
        season: Int?,
        number: Int?,
        positionMs: Long,
        wasPlaying: Boolean,
    ) {
        val current = snapshot ?: return
        if (contentKey == null || current.contentKey != contentKey) return
        snapshot = current.copy(
            title = title,
            url = url,
            positionMs = positionMs.coerceAtLeast(0L),
            wasPlaying = wasPlaying,
            season = season,
            number = number,
            returnPending = true,
        )
    }

    fun peekReturn(contentKey: String): Snapshot? =
        snapshot?.takeIf { it.returnPending && it.contentKey == contentKey }

    fun consumeReturn(contentKey: String) {
        if (peekReturn(contentKey) != null) snapshot = null
    }

    fun clear() {
        snapshot = null
    }
}

private enum class PlayerMenu { NONE, QUALITY, AUDIO, SUBTITLES, SPEED }

private enum class GestureIndicator { NONE, BRIGHTNESS, VOLUME }

private enum class SubtitleSize(val label: String, val fraction: Float) {
    SMALL("Small", 0.040f),
    MEDIUM("Medium", 0.0533f),
    LARGE("Large", 0.070f),
    EXTRA_LARGE("Extra large", 0.090f),
}

/** Mutable playback identity, readable from dispose callbacks without stale state. */
private class PlaybackSession(
    val contentKey: String?,
    var title: String,
    var url: String,
    var season: Int?,
    var number: Int?,
)

/**
 * Fullscreen professional player (MX Player style, English labels).
 *
 * Always enters landscape + immersive with short-edges cutout layout and
 * restores orientation, system bars, cutout mode and brightness on exit.
 * [PlayerView] runs with `useController = false`; every control is Compose:
 * gradient top/bottom bars, center -10/play/+10, seek bar with times, value
 * chips (quality/audio/subtitles/speed) opening track menus backed by
 * [DefaultTrackSelector] (works for online and downloaded playback alike),
 * lock mode, brightness/volume edge swipes, accumulating double-tap skip,
 * hold-for-2x, Next Episode, error + Retry, buffering spinner and 3s
 * auto-hide. No toasts.
 *
 * The original four parameters keep their meaning, so existing callers
 * (inline fullscreen, Downloads play) compile unchanged. The optional
 * parameters let a caller pass the start position / next-episode handling /
 * exit position explicitly; when they are not supplied, [PlayerHandoff]
 * carries the same information between DetailScreen and here.
 *
 * When [downloadId] is non-null the stream is read through a
 * [CacheDataSource] over the download engine's shared cache, so a completed
 * download plays with no network. The exact URI that was downloaded (variant
 * playlist) is looked up from the repository so the playlist URI matches the
 * cache keys; if that lookup misses, [m3u8Url] is used. Anything not in cache
 * falls back to the network (and is written into the cache) instead of
 * failing.
 */
@Composable
fun PlayerScreen(
    title: String,
    m3u8Url: String,
    downloadId: String?,
    onBack: () -> Unit,
    startPositionMs: Long = 0L,
    startPlaying: Boolean = true,
    nextEpisodeTitle: String? = null,
    onNextEpisode: (() -> Unit)? = null,
    onExitPosition: ((positionMs: Long, wasPlaying: Boolean) -> Unit)? = null,
) {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val prefs = remember(context) {
        context.getSharedPreferences("clypzo_player", Context.MODE_PRIVATE)
    }
    val audioManager = remember(context) {
        context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    }

    // Inline handoff (position, episode, playlist). Downloads never use it.
    val handoff = remember(m3u8Url, downloadId) {
        if (downloadId != null) {
            PlayerHandoff.clear()
            null
        } else {
            PlayerHandoff.snapshotForPlayback(m3u8Url)
        }
    }
    val episodes = remember(handoff) { handoff?.episodes ?: emptyList() }
    val resolvedStartPositionMs =
        if (startPositionMs > 0L) startPositionMs else handoff?.positionMs ?: 0L
    val resolvedStartPlaying =
        if (startPositionMs > 0L || handoff == null) startPlaying else handoff.wasPlaying

    val session = remember(m3u8Url, downloadId) {
        PlaybackSession(
            contentKey = handoff?.contentKey,
            title = title,
            url = m3u8Url,
            season = handoff?.season,
            number = handoff?.number,
        )
    }
    var exitRecorded by remember(m3u8Url, downloadId) { mutableStateOf(false) }

    var speed by remember {
        val saved = prefs.getFloat("playback_speed", 1f)
        mutableFloatStateOf(if (saved in SPEED_OPTIONS) saved else 1f)
    }
    var subtitleSize by remember {
        val saved = prefs.getString("subtitle_size", SubtitleSize.MEDIUM.name)
        mutableStateOf(
            SubtitleSize.entries.firstOrNull { it.name == saved } ?: SubtitleSize.MEDIUM
        )
    }

    val trackSelector = remember { DefaultTrackSelector(context) }
    val player = remember(m3u8Url, downloadId) {
        buildPlayer(
            context = context,
            trackSelector = trackSelector,
            m3u8Url = m3u8Url,
            downloadId = downloadId,
            startPositionMs = resolvedStartPositionMs,
            startPlaying = resolvedStartPlaying,
            speed = speed,
        )
    }

    var currentTitle by remember(m3u8Url, downloadId) { mutableStateOf(title) }
    var currentEpisodeKey by remember(m3u8Url, downloadId) {
        mutableStateOf<Pair<Int?, Int?>>(handoff?.season to handoff?.number)
    }
    var isPlaying by remember(m3u8Url, downloadId) {
        mutableStateOf(resolvedStartPlaying)
    }
    var playbackState by remember(m3u8Url, downloadId) {
        mutableIntStateOf(Player.STATE_BUFFERING)
    }
    var positionMs by remember(m3u8Url, downloadId) {
        mutableLongStateOf(resolvedStartPositionMs)
    }
    var durationMs by remember(m3u8Url, downloadId) {
        mutableLongStateOf(C.TIME_UNSET)
    }
    var scrubPositionMs by remember(m3u8Url, downloadId) {
        mutableStateOf<Long?>(null)
    }
    var errorMessage by remember(m3u8Url, downloadId) {
        mutableStateOf<String?>(null)
    }
    var tracksVersion by remember { mutableIntStateOf(0) }
    var pendingVideoHeight by remember { mutableStateOf<Int?>(null) }

    var controlsVisible by remember { mutableStateOf(true) }
    var interactionTick by remember { mutableIntStateOf(0) }
    var openMenu by remember { mutableStateOf(PlayerMenu.NONE) }
    var locked by remember { mutableStateOf(false) }

    // Double-tap skip accumulation.
    var skipTotalSeconds by remember { mutableIntStateOf(0) }
    var skipSide by remember { mutableIntStateOf(1) } // -1 left, +1 right
    var skipSequenceActive by remember { mutableStateOf(false) }
    var skipTick by remember { mutableIntStateOf(0) }
    // Pending single tap, flushed after the double-tap window.
    var pendingTapSide by remember { mutableStateOf<Int?>(null) } // -1, 0 center, +1
    var pendingTapAtMs by remember { mutableLongStateOf(0L) }
    var pendingTapTick by remember { mutableIntStateOf(0) }

    var holdingFor2x by remember { mutableStateOf(false) }
    var gestureIndicator by remember { mutableStateOf(GestureIndicator.NONE) }
    var gestureFraction by remember { mutableFloatStateOf(0f) }
    var gestureDragging by remember { mutableStateOf(false) }

    var playerView by remember { mutableStateOf<PlayerView?>(null) }

    val nextHandoffEpisode = remember(episodes, currentEpisodeKey) {
        val index = episodes.indexOfFirst {
            it.season == currentEpisodeKey.first && it.number == currentEpisodeKey.second
        }
        if (index >= 0) episodes.getOrNull(index + 1) else null
    }
    val hasNextEpisode = onNextEpisode != null || nextHandoffEpisode != null
    val nextLabel = nextHandoffEpisode?.title ?: nextEpisodeTitle
    val isBuffering = playbackState == Player.STATE_BUFFERING && errorMessage == null
    val isEnded = playbackState == Player.STATE_ENDED

    // ---- helpers (capture state delegates, so they always read fresh values) ----

    fun pokeControls() {
        if (pendingTapSide != null) {
            pendingTapSide = null
            pendingTapTick++
        }
        controlsVisible = true
        interactionTick++
    }

    fun resetHideTimer() {
        interactionTick++
    }

    fun seekBy(deltaMs: Long) {
        try {
            val target = (player.currentPosition + deltaMs).coerceAtLeast(0L)
            val duration = player.duration
            player.seekTo(
                if (duration != C.TIME_UNSET && duration > 0) {
                    target.coerceAtMost(duration)
                } else {
                    target
                }
            )
            positionMs = player.currentPosition.coerceAtLeast(0L)
        } catch (_: Exception) {
            // Player released mid-gesture; nothing to seek.
        }
    }

    fun togglePlayPause() {
        try {
            if (player.playbackState == Player.STATE_ENDED) {
                player.seekTo(0L)
                player.play()
            } else if (player.isPlaying) {
                player.pause()
            } else {
                player.play()
            }
        } catch (_: Exception) {
        }
        pokeControls()
    }

    fun recordExitOnce() {
        if (exitRecorded) return
        exitRecorded = true
        val position = try {
            player.currentPosition.coerceAtLeast(0L)
        } catch (_: Exception) {
            0L
        }
        val wasPlaying = try {
            player.isPlaying ||
                (player.playWhenReady &&
                    player.playbackState != Player.STATE_ENDED)
        } catch (_: Exception) {
            false
        }
        PlayerHandoff.recordExit(
            contentKey = session.contentKey,
            title = session.title,
            url = session.url,
            season = session.season,
            number = session.number,
            positionMs = position,
            wasPlaying = wasPlaying,
        )
        onExitPosition?.invoke(position, wasPlaying)
    }

    fun exitPlayer() {
        recordExitOnce()
        onBack()
    }

    fun playNextEpisode() {
        val next = nextHandoffEpisode
        if (onNextEpisode != null) {
            recordExitOnce()
            onNextEpisode.invoke()
            return
        }
        if (next == null) return
        try {
            // Overrides reference the old episode's track groups. Clear them;
            // preferred audio/subtitle languages and the quality cap survive,
            // and the chosen quality height is re-applied when tracks arrive.
            val builder = trackSelector.buildUponParameters()
            builder.clearOverridesOfType(C.TRACK_TYPE_VIDEO)
            builder.clearOverridesOfType(C.TRACK_TYPE_AUDIO)
            builder.clearOverridesOfType(C.TRACK_TYPE_TEXT)
            trackSelector.setParameters(builder)
        } catch (_: Exception) {
        }
        errorMessage = null
        scrubPositionMs = null
        positionMs = 0L
        durationMs = C.TIME_UNSET
        session.title = next.title
        session.url = next.m3u8Url
        session.season = next.season
        session.number = next.number
        currentTitle = next.title
        currentEpisodeKey = next.season to next.number
        try {
            player.setMediaSource(createMediaSource(context, next.m3u8Url, null))
            player.prepare()
            player.setPlaybackSpeed(speed)
            player.playWhenReady = true
        } catch (e: Exception) {
            errorMessage = e.message ?: "Playback error"
        }
        pokeControls()
    }

    fun applyPendingQuality() {
        val wantedHeight = pendingVideoHeight ?: return
        val option = collectTrackOptions(player).firstOrNull {
            it.type == C.TRACK_TYPE_VIDEO && it.format.height == wantedHeight
        } ?: return
        // Clear first so the tracks-changed callback from applying the
        // override does not loop. If no exact height exists in this episode,
        // pendingVideoHeight stays set and the max-size cap still applies.
        pendingVideoHeight = null
        try {
            val builder = trackSelector.buildUponParameters()
            builder.setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, false)
            builder.setOverrideForType(
                TrackSelectionOverride(option.group.mediaTrackGroup, option.indexInGroup)
            )
            trackSelector.setParameters(builder)
        } catch (_: Exception) {
        }
    }

    fun applyTrackOverride(option: TrackOption) {
        try {
            val builder = trackSelector.buildUponParameters()
            builder.setTrackTypeDisabled(option.type, false)
            builder.setOverrideForType(
                TrackSelectionOverride(option.group.mediaTrackGroup, option.indexInGroup)
            )
            when (option.type) {
                C.TRACK_TYPE_VIDEO -> {
                    pendingVideoHeight = option.format.height.takeIf { it > 0 }
                    if (option.format.width > 0 && option.format.height > 0) {
                        builder.setMaxVideoSize(option.format.width, option.format.height)
                    }
                }
                C.TRACK_TYPE_AUDIO ->
                    option.format.language?.let { builder.setPreferredAudioLanguage(it) }
                C.TRACK_TYPE_TEXT ->
                    option.format.language?.let { builder.setPreferredTextLanguage(it) }
            }
            trackSelector.setParameters(builder)
        } catch (_: Exception) {
            // Track vanished between listing and tapping; ignore.
        }
        tracksVersion++
        openMenu = PlayerMenu.NONE
        pokeControls()
    }

    fun applyAuto(type: Int) {
        try {
            val builder = trackSelector.buildUponParameters()
            builder.clearOverridesOfType(type)
            builder.setTrackTypeDisabled(type, false)
            if (type == C.TRACK_TYPE_VIDEO) {
                builder.clearVideoSizeConstraints()
                pendingVideoHeight = null
            }
            trackSelector.setParameters(builder)
        } catch (_: Exception) {
        }
        tracksVersion++
        openMenu = PlayerMenu.NONE
        pokeControls()
    }

    fun applySubtitlesOff() {
        try {
            val builder = trackSelector.buildUponParameters()
            builder.clearOverridesOfType(C.TRACK_TYPE_TEXT)
            builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
            trackSelector.setParameters(builder)
        } catch (_: Exception) {
        }
        tracksVersion++
        openMenu = PlayerMenu.NONE
        pokeControls()
    }

    fun applySpeed(option: Float) {
        speed = option
        try {
            player.setPlaybackSpeed(option)
        } catch (_: Exception) {
        }
        prefs.edit().putFloat("playback_speed", option).apply()
        openMenu = PlayerMenu.NONE
        pokeControls()
    }

    fun applySubtitleSize(option: SubtitleSize) {
        subtitleSize = option
        prefs.edit().putString("subtitle_size", option.name).apply()
        pokeControls()
    }

    // ---- tap / double-tap logic ----

    fun executeSingleTap() {
        if (openMenu != PlayerMenu.NONE) {
            openMenu = PlayerMenu.NONE
            pokeControls()
        } else {
            controlsVisible = !controlsVisible
            if (controlsVisible) interactionTick++
        }
    }

    fun handleTap(side: Int) {
        if (locked || errorMessage != null) return
        val now = SystemClock.uptimeMillis()
        val pendingSide = pendingTapSide
        val pendingFresh = pendingSide != null && now - pendingTapAtMs <= DOUBLE_TAP_WINDOW_MS
        when {
            // Further taps on the same side keep adding 10s each.
            side != 0 && skipSequenceActive && side == skipSide -> {
                skipTotalSeconds += 10
                skipTick++
                seekBy(side * 10_000L)
                resetHideTimer()
            }
            // Second tap on a side: double-tap skip of 10s, sequence starts.
            side != 0 && pendingFresh && pendingSide == side -> {
                pendingTapSide = null
                pendingTapTick++
                skipSide = side
                skipTotalSeconds = 10
                skipSequenceActive = true
                skipTick++
                seekBy(side * 10_000L)
                resetHideTimer()
            }
            // Double-tap center toggles play/pause.
            side == 0 && pendingFresh && pendingSide == 0 -> {
                pendingTapSide = null
                pendingTapTick++
                togglePlayPause()
            }
            else -> {
                // Flush an older pending tap as a single tap, then wait to
                // see whether this tap becomes a double tap.
                if (pendingSide != null) {
                    pendingTapSide = null
                    pendingTapTick++
                    executeSingleTap()
                }
                skipSequenceActive = false
                skipTotalSeconds = 0
                pendingTapSide = side
                pendingTapAtMs = now
                pendingTapTick++
            }
        }
    }

    // ---- hold-for-2x ----

    var wasPlayingBeforeHold by remember { mutableStateOf(false) }

    fun startHold() {
        if (locked || errorMessage != null || holdingFor2x) return
        wasPlayingBeforeHold = try {
            player.isPlaying
        } catch (_: Exception) {
            false
        }
        holdingFor2x = true
        try {
            player.setPlaybackSpeed(2f)
            if (!player.isPlaying) player.play()
        } catch (_: Exception) {
        }
    }

    fun endHold() {
        if (!holdingFor2x) return
        holdingFor2x = false
        try {
            player.setPlaybackSpeed(speed)
            if (!wasPlayingBeforeHold) player.pause()
        } catch (_: Exception) {
        }
    }

    // ---- brightness / volume ----

    fun currentBrightness(): Float {
        val windowBrightness = activity?.window?.attributes?.screenBrightness ?: -1f
        if (windowBrightness >= 0f) return windowBrightness.coerceIn(0.01f, 1f)
        val system = try {
            Settings.System.getInt(
                context.contentResolver,
                Settings.System.SCREEN_BRIGHTNESS,
                128,
            )
        } catch (_: Exception) {
            128
        }
        return (system / 255f).coerceIn(0.01f, 1f)
    }

    fun setBrightness(fraction: Float) {
        val value = fraction.coerceIn(0.01f, 1f)
        try {
            val window = activity?.window ?: return
            val attributes = window.attributes
            attributes.screenBrightness = value
            window.attributes = attributes
        } catch (_: Exception) {
        }
        gestureIndicator = GestureIndicator.BRIGHTNESS
        gestureFraction = value
    }

    fun currentVolumeFraction(): Float {
        val manager = audioManager ?: return 0f
        val max = manager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        if (max <= 0) return 0f
        return manager.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / max
    }

    fun setVolume(fraction: Float) {
        val value = fraction.coerceIn(0f, 1f)
        val manager = audioManager
        if (manager != null) {
            try {
                val max = manager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                manager.setStreamVolume(
                    AudioManager.STREAM_MUSIC,
                    (value * max).roundToInt().coerceIn(0, max),
                    0,
                )
            } catch (_: Exception) {
            }
        }
        gestureIndicator = GestureIndicator.VOLUME
        gestureFraction = value
    }

    // ---- effects ----

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                errorMessage = error.message ?: "Playback error"
                controlsVisible = true
                openMenu = PlayerMenu.NONE
                locked = false
            }

            override fun onTracksChanged(tracks: Tracks) {
                tracksVersion++
                applyPendingQuality()
            }

            override fun onPlaybackStateChanged(state: Int) {
                playbackState = state
                if (state == Player.STATE_READY ||
                    state == Player.STATE_BUFFERING
                ) {
                    errorMessage = null
                }
            }

            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }
        }
        player.addListener(listener)
        onDispose {
            // System-back path: MainActivity removes this screen without
            // calling onBack, so record the exit here before releasing.
            recordExitOnce()
            player.removeListener(listener)
            player.release()
        }
    }

    // Landscape + immersive + cutout on entry; restore everything on exit.
    DisposableEffect(activity) {
        if (activity == null) {
            onDispose { }
        } else {
            val window = activity.window
            val originalOrientation = activity.requestedOrientation
            val originalCutoutMode = if (Build.VERSION.SDK_INT >= 28) {
                window.attributes.layoutInDisplayCutoutMode
            } else {
                0
            }
            val originalBrightness = window.attributes.screenBrightness
            try {
                activity.requestedOrientation =
                    ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                if (Build.VERSION.SDK_INT >= 28) {
                    val attributes = window.attributes
                    attributes.layoutInDisplayCutoutMode =
                        WindowManager.LayoutParams
                            .LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                    window.attributes = attributes
                }
                setSystemBarsVisible(activity, visible = false)
            } catch (_: Exception) {
                // Fullscreen dressing is cosmetic; never crash playback.
            }
            onDispose {
                try {
                    activity.requestedOrientation = originalOrientation
                    val attributes = window.attributes
                    if (Build.VERSION.SDK_INT >= 28) {
                        attributes.layoutInDisplayCutoutMode = originalCutoutMode
                    }
                    attributes.screenBrightness = originalBrightness
                    window.attributes = attributes
                    setSystemBarsVisible(activity, visible = true)
                } catch (_: Exception) {
                }
            }
        }
    }

    DisposableEffect(player, locked) {
        onDispose {
            if (holdingFor2x) endHold()
            gestureDragging = false
        }
    }

    // Pause when the app goes to background; resume if it was playing.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, player) {
        var wasPlaying = false
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> {
                    wasPlaying = try {
                        player.isPlaying
                    } catch (_: Exception) {
                        false
                    }
                    try {
                        player.pause()
                    } catch (_: Exception) {
                    }
                }
                Lifecycle.Event.ON_RESUME -> if (wasPlaying) {
                    try {
                        player.play()
                    } catch (_: Exception) {
                    }
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Position/duration polling for the seek bar and time labels.
    LaunchedEffect(player) {
        while (true) {
            try {
                positionMs = player.currentPosition.coerceAtLeast(0L)
                durationMs = player.duration
                playbackState = player.playbackState
                isPlaying = player.isPlaying
            } catch (_: Exception) {
                break
            }
            delay(200L)
        }
    }

    // Auto-hide controls after 3s while playing with no menu open.
    LaunchedEffect(controlsVisible, interactionTick, isPlaying, openMenu, locked) {
        if (controlsVisible && isPlaying && openMenu == PlayerMenu.NONE && !locked) {
            delay(3_000L)
            controlsVisible = false
        }
    }

    // Flush a pending single tap once the double-tap window passes.
    LaunchedEffect(pendingTapTick) {
        val side = pendingTapSide ?: return@LaunchedEffect
        delay(DOUBLE_TAP_WINDOW_MS + 20L)
        if (pendingTapSide == side) {
            pendingTapSide = null
            executeSingleTap()
        }
    }

    // Skip indicator / accumulation window expiry.
    LaunchedEffect(skipTick) {
        if (skipTotalSeconds > 0) {
            delay(SKIP_ACCUMULATION_WINDOW_MS)
            skipTotalSeconds = 0
            skipSequenceActive = false
        }
    }

    // Hide the brightness/volume indicator shortly after the swipe ends.
    LaunchedEffect(gestureDragging, gestureIndicator) {
        if (!gestureDragging && gestureIndicator != GestureIndicator.NONE) {
            delay(600L)
            gestureIndicator = GestureIndicator.NONE
        }
    }

    // Subtitle appearance (style + text size from the subtitles menu).
    LaunchedEffect(playerView, subtitleSize) {
        val subtitleView = playerView?.subtitleView ?: return@LaunchedEffect
        try {
            subtitleView.setApplyEmbeddedStyles(false)
            subtitleView.setApplyEmbeddedFontSizes(false)
            subtitleView.setStyle(
                CaptionStyleCompat(
                    android.graphics.Color.WHITE,
                    android.graphics.Color.TRANSPARENT,
                    android.graphics.Color.TRANSPARENT,
                    CaptionStyleCompat.EDGE_TYPE_OUTLINE,
                    android.graphics.Color.BLACK,
                    Typeface.DEFAULT,
                )
            )
            subtitleView.setFractionalTextSize(subtitleSize.fraction)
        } catch (_: Exception) {
        }
    }

    BackHandler {
        when {
            openMenu != PlayerMenu.NONE -> {
                openMenu = PlayerMenu.NONE
                pokeControls()
            }
            locked -> {
                // Stay locked; the unlock button is already on screen.
                resetHideTimer()
            }
            else -> exitPlayer()
        }
    }

    // ---- derived labels for the value chips ----

    // tracksVersion bumps on every track change, refreshing these reads.
    val trackOptions = remember(player, tracksVersion) { collectTrackOptions(player) }
    val selectedVideo = remember(player, tracksVersion) {
        selectedFormat(player, C.TRACK_TYPE_VIDEO)
    }
    val selectedAudio = remember(player, tracksVersion) {
        selectedFormat(player, C.TRACK_TYPE_AUDIO)
    }
    val selectedText = remember(player, tracksVersion) {
        selectedFormat(player, C.TRACK_TYPE_TEXT)
    }
    val subtitlesOff = remember(trackSelector, tracksVersion) {
        isTrackTypeDisabled(trackSelector, C.TRACK_TYPE_TEXT)
    }
    val qualityChip = selectedVideo?.let { format ->
        if (format.height > 0) "${format.height}p" else null
    } ?: "Quality"
    val audioChip = selectedAudio?.let { format ->
        languageCode(format.language)
            ?: format.label?.takeIf { it.isNotBlank() }?.take(12)
    } ?: "Audio"
    val subtitleChip = when {
        subtitlesOff -> "CC Off"
        selectedText != null -> "CC " + (
            languageCode(selectedText.language)
                ?: selectedText.label?.takeIf { it.isNotBlank() }?.take(8)
                ?: "On"
            )
        else -> "CC"
    }

    val displayPositionMs = scrubPositionMs ?: positionMs
    val seekFraction = if (durationMs != C.TIME_UNSET && durationMs > 0) {
        (displayPositionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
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
                    useController = false
                    keepScreenOn = true
                    layoutParams = FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT,
                    )
                    playerView = this
                }
            },
            update = { view ->
                view.player = player
                playerView = view
            },
            onRelease = { view -> view.player = null },
            modifier = Modifier.fillMaxSize(),
        )

        // Gesture layer: tap / double-tap skip / hold 2x / edge swipes.
        // Sits under the controls, so buttons and the seek bar win touches;
        // consumed downs are ignored here.
        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(player, locked) {
                    if (locked) return@pointerInput
                    awaitPointerEventScope {
                        while (true) {
                            // Wait for an unconsumed finger down.
                            var downChange: androidx.compose.ui.input.pointer.PointerInputChange? =
                                null
                            while (downChange == null) {
                                val event = awaitPointerEvent()
                                val candidate =
                                    event.changes.firstOrNull { it.changedToDown() }
                                if (candidate != null && !candidate.isConsumed) {
                                    downChange = candidate
                                }
                            }
                            val down = downChange ?: continue
                            val pointerId = down.id
                            val startX = down.position.x
                            val startY = down.position.y
                            val startTimeMs = down.uptimeMillis
                            val startOnLeftHalf = startX < size.width / 2f
                            // Presses that start on visible controls, the menu
                            // or the error overlay belong to those controls,
                            // not to the video gestures.
                            val inControlZone =
                                openMenu != PlayerMenu.NONE ||
                                    errorMessage != null ||
                                    (controlsVisible && (
                                        startY < 76.dp.toPx() ||
                                            startY > size.height - 118.dp.toPx() ||
                                            (abs(startX - size.width / 2f) <
                                                140.dp.toPx() &&
                                                abs(startY - size.height / 2f) <
                                                56.dp.toPx())
                                        ))
                            // 0 undecided, 1 vertical swipe, 2 hold, 3 ignore.
                            var mode = if (inControlZone) 3 else 0
                            var startBrightness = 0f
                            var startVolume = 0f
                            var lastEventTimeMs = startTimeMs
                            var upTimeMs = startTimeMs
                            var cancelled = false

                            while (true) {
                                val event = if (mode == 0) {
                                    val remainingMs = HOLD_THRESHOLD_MS -
                                        (lastEventTimeMs - startTimeMs)
                                    withTimeoutOrNull(remainingMs.coerceAtLeast(1L)) {
                                        awaitPointerEvent()
                                    }
                                } else {
                                    awaitPointerEvent()
                                }
                                if (event == null) {
                                    // Finger still down past the hold threshold.
                                    mode = 2
                                    startHold()
                                    continue
                                }
                                val change =
                                    event.changes.firstOrNull { it.id == pointerId }
                                        ?: continue
                                lastEventTimeMs = change.uptimeMillis
                                if (event.changes.any {
                                        it.id != pointerId && it.changedToDown()
                                    }
                                ) {
                                    if (mode == 2) endHold()
                                    if (mode == 1) gestureDragging = false
                                    mode = 3
                                }
                                if (change.changedToUpOrCanceled()) {
                                    upTimeMs = change.uptimeMillis
                                    cancelled = change.isConsumed
                                    break
                                }
                                val dx = change.position.x - startX
                                val dy = change.position.y - startY
                                when (mode) {
                                    0 -> {
                                        val slop = viewConfiguration.touchSlop
                                        if (abs(dy) > slop && abs(dy) > abs(dx) * 1.2f) {
                                            mode = 1
                                            gestureDragging = true
                                            startBrightness = currentBrightness()
                                            startVolume = currentVolumeFraction()
                                            val delta = -dy / size.height.coerceAtLeast(1)
                                            if (startOnLeftHalf) {
                                                setBrightness(startBrightness + delta)
                                            } else {
                                                setVolume(startVolume + delta)
                                            }
                                            change.consume()
                                        } else if (abs(dx) > slop) {
                                            mode = 3
                                        }
                                    }
                                    1 -> {
                                        val delta = -dy / size.height.coerceAtLeast(1)
                                        if (startOnLeftHalf) {
                                            setBrightness(startBrightness + delta)
                                        } else {
                                            setVolume(startVolume + delta)
                                        }
                                        change.consume()
                                    }
                                    2 -> change.consume()
                                }
                            }

                            when (mode) {
                                2 -> endHold()
                                1 -> gestureDragging = false
                                0 -> {
                                    if (!cancelled &&
                                        upTimeMs - startTimeMs < TAP_MAX_DURATION_MS
                                    ) {
                                        val fraction = if (size.width > 0) {
                                            startX / size.width
                                        } else {
                                            0.5f
                                        }
                                        handleTap(
                                            when {
                                                fraction < 0.4f -> -1
                                                fraction > 0.6f -> 1
                                                else -> 0
                                            }
                                        )
                                    }
                                }
                                else -> Unit
                            }
                        }
                    }
                },
        )

        // Hold-for-2x: flashing frame + indicator.
        if (holdingFor2x) {
            val transition = rememberInfiniteTransition(label = "hold2x")
            val frameAlpha by transition.animateFloat(
                initialValue = 0.25f,
                targetValue = 0.95f,
                animationSpec = infiniteRepeatable(
                    animation = tween(durationMillis = 450),
                    repeatMode = RepeatMode.Reverse,
                ),
                label = "hold2xAlpha",
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .border(
                        width = 3.dp,
                        color = MaterialTheme.colorScheme.primary.copy(alpha = frameAlpha),
                    ),
            )
            Row(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .windowInsetsPadding(WindowInsets.displayCutout)
                    .padding(top = 20.dp)
                    .clip(RoundedCornerShape(50))
                    .background(Color.Black.copy(alpha = 0.55f))
                    .padding(horizontal = 14.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    Icons.Filled.FastForward,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "2x",
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp,
                )
            }
        }

        // Double-tap skip indicator (accumulated total).
        if (skipTotalSeconds > 0 && !locked) {
            Column(
                modifier = Modifier
                    .align(
                        if (skipSide < 0) Alignment.CenterStart
                        else Alignment.CenterEnd
                    )
                    .windowInsetsPadding(WindowInsets.displayCutout)
                    .padding(horizontal = 56.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.4f))
                    .padding(horizontal = 18.dp, vertical = 14.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(
                    if (skipSide < 0) Icons.Filled.Replay10
                    else Icons.Filled.Forward10,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(36.dp),
                )
                Text(
                    text = (if (skipSide < 0) "-" else "+") + "${skipTotalSeconds}s",
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp,
                )
            }
        }

        // Brightness / volume indicator.
        if (gestureIndicator != GestureIndicator.NONE && !locked) {
            val onLeft = gestureIndicator == GestureIndicator.BRIGHTNESS
            Column(
                modifier = Modifier
                    .align(if (onLeft) Alignment.CenterStart else Alignment.CenterEnd)
                    .windowInsetsPadding(WindowInsets.displayCutout)
                    .padding(horizontal = 40.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color.Black.copy(alpha = 0.45f))
                    .padding(horizontal = 12.dp, vertical = 14.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(
                    if (onLeft) Icons.Filled.BrightnessMedium
                    else Icons.Filled.VolumeUp,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(22.dp),
                )
                Spacer(modifier = Modifier.height(10.dp))
                Box(
                    modifier = Modifier
                        .width(6.dp)
                        .height(130.dp)
                        .clip(RoundedCornerShape(50))
                        .background(Color.White.copy(alpha = 0.25f)),
                    contentAlignment = Alignment.BottomCenter,
                ) {
                    Box(
                        modifier = Modifier
                            .width(6.dp)
                            .height((130f * gestureFraction.coerceIn(0f, 1f)).dp)
                            .clip(RoundedCornerShape(50))
                            .background(Color.White),
                    )
                }
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = "${(gestureFraction * 100).roundToInt()}%",
                    color = Color.White,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }

        val showControls = controlsVisible && !locked && errorMessage == null

        // Top gradient bar: back + title + lock.
        AnimatedVisibility(
            visible = showControls,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.TopStart),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(96.dp)
                    .background(
                        Brush.verticalGradient(
                            listOf(Color.Black.copy(alpha = 0.65f), Color.Transparent)
                        )
                    ),
            ) {
                Row(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .fillMaxWidth()
                        .windowInsetsPadding(WindowInsets.displayCutout)
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = { exitPlayer() }) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back",
                            tint = Color.White,
                        )
                    }
                    Text(
                        text = currentTitle,
                        color = Color.White,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(
                        onClick = {
                            pokeControls()
                            locked = true
                            openMenu = PlayerMenu.NONE
                        }
                    ) {
                        Icon(
                            Icons.Filled.Lock,
                            contentDescription = "Lock controls",
                            tint = Color.White,
                        )
                    }
                }
            }
        }

        // Center controls: -10 / play-pause (buffering ring) / +10.
        AnimatedVisibility(
            visible = showControls,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.Center),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(30.dp),
            ) {
                CenterControlButton(
                    onClick = {
                        seekBy(-10_000L)
                        pokeControls()
                    },
                ) {
                    Icon(
                        Icons.Filled.Replay10,
                        contentDescription = "Back 10 seconds",
                        tint = Color.White,
                        modifier = Modifier.size(34.dp),
                    )
                }
                Box(contentAlignment = Alignment.Center) {
                    if (isBuffering) {
                        CircularProgressIndicator(
                            color = Color.White,
                            strokeWidth = 3.dp,
                            modifier = Modifier.size(78.dp),
                        )
                    }
                    IconButton(
                        onClick = { togglePlayPause() },
                        modifier = Modifier
                            .size(72.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.45f))
                            .border(
                                width = 1.dp,
                                color = Color.White.copy(alpha = 0.25f),
                                shape = CircleShape,
                            ),
                    ) {
                        Icon(
                            when {
                                isEnded -> Icons.Filled.Replay
                                isPlaying -> Icons.Filled.Pause
                                else -> Icons.Filled.PlayArrow
                            },
                            contentDescription = when {
                                isEnded -> "Replay"
                                isPlaying -> "Pause"
                                else -> "Play"
                            },
                            tint = Color.White,
                            modifier = Modifier.size(40.dp),
                        )
                    }
                }
                CenterControlButton(
                    onClick = {
                        seekBy(10_000L)
                        pokeControls()
                    },
                ) {
                    Icon(
                        Icons.Filled.Forward10,
                        contentDescription = "Forward 10 seconds",
                        tint = Color.White,
                        modifier = Modifier.size(34.dp),
                    )
                }
            }
        }

        // Buffering spinner when controls are hidden or locked.
        if (isBuffering && !showControls) {
            CircularProgressIndicator(
                color = Color.White,
                strokeWidth = 3.dp,
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(52.dp),
            )
        }

        // Bottom gradient bar: seek + times, then value chips / Next Episode.
        AnimatedVisibility(
            visible = showControls,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.BottomStart),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(132.dp)
                    .background(
                        Brush.verticalGradient(
                            listOf(Color.Transparent, Color.Black.copy(alpha = 0.75f))
                        )
                    ),
            ) {
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .windowInsetsPadding(WindowInsets.displayCutout)
                        .padding(horizontal = 18.dp, vertical = 10.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = formatTime(displayPositionMs),
                            color = Color.White,
                            fontSize = 13.sp,
                            fontFamily = FontFamily.Monospace,
                        )
                        Slider(
                            value = seekFraction,
                            onValueChange = { fraction ->
                                if (durationMs != C.TIME_UNSET && durationMs > 0) {
                                    scrubPositionMs =
                                        (fraction * durationMs).toLong()
                                    resetHideTimer()
                                }
                            },
                            onValueChangeFinished = {
                                val target = scrubPositionMs
                                scrubPositionMs = null
                                if (target != null) {
                                    try {
                                        player.seekTo(target)
                                        positionMs = target
                                    } catch (_: Exception) {
                                    }
                                }
                                pokeControls()
                            },
                            enabled = durationMs != C.TIME_UNSET && durationMs > 0,
                            colors = SliderDefaults.colors(
                                thumbColor = Color.White,
                                activeTrackColor = MaterialTheme.colorScheme.primary,
                                inactiveTrackColor = Color.White.copy(alpha = 0.3f),
                                disabledThumbColor = Color.White.copy(alpha = 0.5f),
                                disabledActiveTrackColor =
                                    MaterialTheme.colorScheme.primary.copy(alpha = 0.5f),
                                disabledInactiveTrackColor =
                                    Color.White.copy(alpha = 0.2f),
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .padding(horizontal = 10.dp),
                        )
                        Text(
                            text = formatTime(durationMs),
                            color = Color.White.copy(alpha = 0.85f),
                            fontSize = 13.sp,
                            fontFamily = FontFamily.Monospace,
                        )
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (hasNextEpisode) {
                            ValueChip(
                                label = "Next Ep",
                                icon = {
                                    Icon(
                                        Icons.Filled.SkipNext,
                                        contentDescription = null,
                                        tint = Color.White,
                                        modifier = Modifier.size(17.dp),
                                    )
                                },
                                onClick = { playNextEpisode() },
                            )
                            if (!nextLabel.isNullOrBlank()) {
                                Text(
                                    text = nextLabel,
                                    color = Color.White.copy(alpha = 0.75f),
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                            } else {
                                Spacer(modifier = Modifier.weight(1f))
                            }
                        } else {
                            Spacer(modifier = Modifier.weight(1f))
                        }
                        ValueChip(
                            label = qualityChip,
                            icon = {
                                Icon(
                                    Icons.Filled.HighQuality,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(17.dp),
                                )
                            },
                            onClick = {
                                openMenu = PlayerMenu.QUALITY
                                pokeControls()
                            },
                        )
                        ValueChip(
                            label = audioChip,
                            icon = {
                                Icon(
                                    Icons.Filled.Audiotrack,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(17.dp),
                                )
                            },
                            onClick = {
                                openMenu = PlayerMenu.AUDIO
                                pokeControls()
                            },
                        )
                        ValueChip(
                            label = subtitleChip,
                            icon = {
                                Icon(
                                    Icons.Filled.ClosedCaption,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(17.dp),
                                )
                            },
                            onClick = {
                                openMenu = PlayerMenu.SUBTITLES
                                pokeControls()
                            },
                        )
                        ValueChip(
                            label = formatSpeed(speed),
                            icon = {
                                Icon(
                                    Icons.Filled.Speed,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(17.dp),
                                )
                            },
                            onClick = {
                                openMenu = PlayerMenu.SPEED
                                pokeControls()
                            },
                        )
                    }
                }
            }
        }

        // Locked: only the unlock button.
        if (locked && errorMessage == null) {
            IconButton(
                onClick = {
                    locked = false
                    pokeControls()
                },
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .windowInsetsPadding(WindowInsets.displayCutout)
                    .padding(start = 18.dp)
                    .size(52.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.45f))
                    .border(
                        width = 1.dp,
                        color = Color.White.copy(alpha = 0.25f),
                        shape = CircleShape,
                    ),
            ) {
                Icon(
                    Icons.Filled.LockOpen,
                    contentDescription = "Unlock controls",
                    tint = Color.White,
                )
            }
        }

        // Track / speed menu sheet (right side, over a dim scrim).
        if (openMenu != PlayerMenu.NONE && !locked && errorMessage == null) {
            val scrimInteraction = remember { MutableInteractionSource() }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.35f))
                    .clickable(
                        interactionSource = scrimInteraction,
                        indication = null,
                    ) {
                        openMenu = PlayerMenu.NONE
                        pokeControls()
                    },
            )
            Column(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .fillMaxHeight()
                    .width(340.dp)
                    .background(Color(0xF2141418))
                    .windowInsetsPadding(WindowInsets.displayCutout)
                    .padding(horizontal = 18.dp, vertical = 14.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = when (openMenu) {
                            PlayerMenu.QUALITY -> "Quality"
                            PlayerMenu.AUDIO -> "Audio"
                            PlayerMenu.SUBTITLES -> "Subtitles"
                            PlayerMenu.SPEED -> "Playback speed"
                            PlayerMenu.NONE -> ""
                        },
                        color = Color.White,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(
                        onClick = {
                            openMenu = PlayerMenu.NONE
                            pokeControls()
                        }
                    ) {
                        Icon(
                            Icons.Filled.Close,
                            contentDescription = "Close menu",
                            tint = Color.White,
                        )
                    }
                }
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState()),
                ) {
                    when (openMenu) {
                        PlayerMenu.QUALITY -> {
                            val options = trackOptions.filter {
                                it.type == C.TRACK_TYPE_VIDEO
                            }
                            if (options.isEmpty()) {
                                MenuEmptyText("No quality options yet. Wait for the video to load.")
                            } else {
                                MenuRow(
                                    label = "Auto",
                                    sublabel = selectedVideo
                                        ?.takeIf { it.height > 0 }
                                        ?.let { "Now playing ${it.height}p" },
                                    selected = !hasOverride(
                                        trackSelector, C.TRACK_TYPE_VIDEO
                                    ),
                                    onClick = { applyAuto(C.TRACK_TYPE_VIDEO) },
                                )
                                options.forEach { option ->
                                    MenuRow(
                                        label = trackLabel(option),
                                        sublabel = trackSublabel(option),
                                        selected = option.selected,
                                        onClick = { applyTrackOverride(option) },
                                    )
                                }
                            }
                        }
                        PlayerMenu.AUDIO -> {
                            val options = trackOptions.filter {
                                it.type == C.TRACK_TYPE_AUDIO
                            }
                            if (options.isEmpty()) {
                                MenuEmptyText("No audio tracks in this video.")
                            } else {
                                MenuRow(
                                    label = "Auto",
                                    sublabel = null,
                                    selected = !hasOverride(
                                        trackSelector, C.TRACK_TYPE_AUDIO
                                    ),
                                    onClick = { applyAuto(C.TRACK_TYPE_AUDIO) },
                                )
                                options.forEach { option ->
                                    MenuRow(
                                        label = trackLabel(option),
                                        sublabel = trackSublabel(option),
                                        selected = option.selected,
                                        onClick = { applyTrackOverride(option) },
                                    )
                                }
                            }
                        }
                        PlayerMenu.SUBTITLES -> {
                            val options = trackOptions.filter {
                                it.type == C.TRACK_TYPE_TEXT
                            }
                            if (options.isEmpty()) {
                                MenuEmptyText("No subtitle tracks in this video.")
                            } else {
                                MenuRow(
                                    label = "Off",
                                    sublabel = null,
                                    selected = subtitlesOff,
                                    onClick = { applySubtitlesOff() },
                                )
                                MenuRow(
                                    label = "Auto",
                                    sublabel = null,
                                    selected = !subtitlesOff && !hasOverride(
                                        trackSelector, C.TRACK_TYPE_TEXT
                                    ),
                                    onClick = { applyAuto(C.TRACK_TYPE_TEXT) },
                                )
                                options.forEach { option ->
                                    MenuRow(
                                        label = trackLabel(option),
                                        sublabel = trackSublabel(option),
                                        selected = option.selected && !subtitlesOff,
                                        onClick = { applyTrackOverride(option) },
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(10.dp))
                            HorizontalDivider(color = Color.White.copy(alpha = 0.15f))
                            Text(
                                text = "Text size",
                                color = Color.White,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(top = 14.dp, bottom = 4.dp),
                            )
                            SubtitleSize.entries.forEach { option ->
                                MenuRow(
                                    label = option.label,
                                    sublabel = null,
                                    selected = option == subtitleSize,
                                    onClick = { applySubtitleSize(option) },
                                )
                            }
                        }
                        PlayerMenu.SPEED -> {
                            SPEED_OPTIONS.forEach { option ->
                                MenuRow(
                                    label = formatSpeed(option),
                                    sublabel = if (option == 1f) "Normal" else null,
                                    selected = option == speed,
                                    onClick = { applySpeed(option) },
                                )
                            }
                        }
                        PlayerMenu.NONE -> Unit
                    }
                }
            }
        }

        // Error overlay with Retry.
        val error = errorMessage
        if (error != null) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.6f))
                    .windowInsetsPadding(WindowInsets.displayCutout)
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Icon(
                    Icons.Filled.ErrorOutline,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(44.dp),
                )
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = "Could not play this video",
                    color = Color.White,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = error,
                    color = Color.White.copy(alpha = 0.8f),
                    style = MaterialTheme.typography.bodySmall,
                )
                Spacer(modifier = Modifier.height(16.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Button(
                        onClick = {
                            errorMessage = null
                            try {
                                player.prepare()
                                player.playWhenReady = true
                            } catch (_: Exception) {
                            }
                            pokeControls()
                        }
                    ) {
                        Text("Retry")
                    }
                    TextButton(onClick = { exitPlayer() }) {
                        Text("Back", color = Color.White)
                    }
                }
            }
        }
    }
}

/**
 * Embedded 16:9 watch player for the detail page. Custom Compose controls
 * (PlayerView controller off): tap to show/hide, double-tap sides to skip
 * 10s, center play/pause, bottom seek bar with times and a fullscreen
 * button that hands off to [PlayerScreen]. The caller owns [player]
 * (creation, media item, release); this only observes and controls it.
 */
@Composable
fun InlineWatchPlayer(
    player: ExoPlayer,
    onFullscreen: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var isPlaying by remember(player) { mutableStateOf(false) }
    var playbackState by remember(player) { mutableIntStateOf(Player.STATE_IDLE) }
    var positionMs by remember(player) { mutableLongStateOf(0L) }
    var durationMs by remember(player) { mutableLongStateOf(C.TIME_UNSET) }
    var scrubPositionMs by remember(player) { mutableStateOf<Long?>(null) }
    var errorMessage by remember(player) { mutableStateOf<String?>(null) }
    var controlsVisible by remember(player) { mutableStateOf(true) }
    var interactionTick by remember(player) { mutableIntStateOf(0) }
    var widthPx by remember { mutableIntStateOf(0) }
    var heightPx by remember { mutableIntStateOf(0) }
    val density = LocalDensity.current
    val bottomZonePx = with(density) { 64.dp.toPx() }
    val centerZonePx = with(density) { 44.dp.toPx() }

    fun pokeControls() {
        controlsVisible = true
        interactionTick++
    }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                errorMessage = error.message ?: "Playback error"
                controlsVisible = true
            }

            override fun onPlaybackStateChanged(state: Int) {
                playbackState = state
                if (state == Player.STATE_READY ||
                    state == Player.STATE_BUFFERING
                ) {
                    errorMessage = null
                }
            }

            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener) }
    }

    LaunchedEffect(player) {
        while (true) {
            try {
                positionMs = player.currentPosition.coerceAtLeast(0L)
                durationMs = player.duration
                playbackState = player.playbackState
                isPlaying = player.isPlaying
            } catch (_: Exception) {
                break
            }
            delay(250L)
        }
    }

    LaunchedEffect(controlsVisible, interactionTick, isPlaying) {
        if (controlsVisible && isPlaying) {
            delay(3_000L)
            controlsVisible = false
        }
    }

    val isBuffering = playbackState == Player.STATE_BUFFERING && errorMessage == null
    val isEnded = playbackState == Player.STATE_ENDED
    val displayPositionMs = scrubPositionMs ?: positionMs
    val seekFraction = if (durationMs != C.TIME_UNSET && durationMs > 0) {
        (displayPositionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }

    Box(
        modifier = modifier
            .background(Color.Black)
            .onSizeChanged {
                widthPx = it.width
                heightPx = it.height
            },
    ) {
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    this.player = player
                    useController = false
                    keepScreenOn = true
                    layoutParams = FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT,
                    )
                }
            },
            update = { view -> view.player = player },
            onRelease = { view -> view.player = null },
            modifier = Modifier.fillMaxSize(),
        )

        // Tap toggles controls; double-tap sides skip, center play/pause.
        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(player) {
                    fun inControlZone(offset: androidx.compose.ui.geometry.Offset): Boolean {
                        if (errorMessage != null) return true
                        if (controlsVisible && heightPx > 0 &&
                            offset.y > heightPx - bottomZonePx
                        ) {
                            return true
                        }
                        val centerButtonShown = controlsVisible || !isPlaying
                        return centerButtonShown && widthPx > 0 && heightPx > 0 &&
                            abs(offset.x - widthPx / 2f) < centerZonePx &&
                            abs(offset.y - heightPx / 2f) < centerZonePx
                    }
                    detectTapGestures(
                        onTap = { offset ->
                            if (!inControlZone(offset)) {
                                controlsVisible = !controlsVisible
                                if (controlsVisible) interactionTick++
                            }
                        },
                        onDoubleTap = { offset ->
                            if (inControlZone(offset)) return@detectTapGestures
                            val fraction = if (widthPx > 0) {
                                offset.x / widthPx
                            } else {
                                0.5f
                            }
                            try {
                                when {
                                    fraction < 0.4f ->
                                        player.seekTo(
                                            (player.currentPosition - 10_000L)
                                                .coerceAtLeast(0L)
                                        )
                                    fraction > 0.6f -> {
                                        val target = player.currentPosition + 10_000L
                                        val duration = player.duration
                                        player.seekTo(
                                            if (duration != C.TIME_UNSET &&
                                                duration > 0
                                            ) {
                                                target.coerceAtMost(duration)
                                            } else {
                                                target
                                            }
                                        )
                                    }
                                    player.isPlaying -> player.pause()
                                    else -> player.play()
                                }
                            } catch (_: Exception) {
                            }
                            pokeControls()
                        },
                    )
                },
        )

        val showControls = controlsVisible && errorMessage == null

        // Center play/pause (with buffering ring), shown with controls or
        // whenever playback is paused/ended so the state is obvious.
        if (showControls || !isPlaying) {
            Box(
                modifier = Modifier.align(Alignment.Center),
                contentAlignment = Alignment.Center,
            ) {
                if (isBuffering) {
                    CircularProgressIndicator(
                        color = Color.White,
                        strokeWidth = 3.dp,
                        modifier = Modifier.size(66.dp),
                    )
                }
                IconButton(
                    onClick = {
                        try {
                            when {
                                isEnded -> {
                                    player.seekTo(0L)
                                    player.play()
                                }
                                isPlaying -> player.pause()
                                else -> player.play()
                            }
                        } catch (_: Exception) {
                        }
                        pokeControls()
                    },
                    modifier = Modifier
                        .size(60.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.45f))
                        .border(
                            width = 1.dp,
                            color = Color.White.copy(alpha = 0.25f),
                            shape = CircleShape,
                        ),
                ) {
                    Icon(
                        when {
                            isEnded -> Icons.Filled.Replay
                            isPlaying -> Icons.Filled.Pause
                            else -> Icons.Filled.PlayArrow
                        },
                        contentDescription = when {
                            isEnded -> "Replay"
                            isPlaying -> "Pause"
                            else -> "Play"
                        },
                        tint = Color.White,
                        modifier = Modifier.size(34.dp),
                    )
                }
            }
        } else if (isBuffering) {
            CircularProgressIndicator(
                color = Color.White,
                strokeWidth = 3.dp,
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(44.dp),
            )
        }

        // Bottom gradient bar: seek + times + fullscreen.
        AnimatedVisibility(
            visible = showControls,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.BottomStart),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(84.dp)
                    .background(
                        Brush.verticalGradient(
                            listOf(Color.Transparent, Color.Black.copy(alpha = 0.7f))
                        )
                    ),
            ) {
                Row(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = formatTime(displayPositionMs),
                        color = Color.White,
                        fontSize = 12.sp,
                        fontFamily = FontFamily.Monospace,
                    )
                    Slider(
                        value = seekFraction,
                        onValueChange = { fraction ->
                            if (durationMs != C.TIME_UNSET && durationMs > 0) {
                                scrubPositionMs = (fraction * durationMs).toLong()
                                interactionTick++
                            }
                        },
                        onValueChangeFinished = {
                            val target = scrubPositionMs
                            scrubPositionMs = null
                            if (target != null) {
                                try {
                                    player.seekTo(target)
                                    positionMs = target
                                } catch (_: Exception) {
                                }
                            }
                            pokeControls()
                        },
                        enabled = durationMs != C.TIME_UNSET && durationMs > 0,
                        colors = SliderDefaults.colors(
                            thumbColor = Color.White,
                            activeTrackColor = MaterialTheme.colorScheme.primary,
                            inactiveTrackColor = Color.White.copy(alpha = 0.3f),
                            disabledThumbColor = Color.White.copy(alpha = 0.5f),
                            disabledActiveTrackColor =
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.5f),
                            disabledInactiveTrackColor =
                                Color.White.copy(alpha = 0.2f),
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 8.dp),
                    )
                    Text(
                        text = formatTime(durationMs),
                        color = Color.White.copy(alpha = 0.85f),
                        fontSize = 12.sp,
                        fontFamily = FontFamily.Monospace,
                    )
                    IconButton(onClick = onFullscreen) {
                        Icon(
                            Icons.Filled.Fullscreen,
                            contentDescription = "Fullscreen",
                            tint = Color.White,
                        )
                    }
                }
            }
        }

        // Error overlay with Retry.
        val error = errorMessage
        if (error != null) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.6f))
                    .padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Text(
                    text = "Could not play this video",
                    color = Color.White,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = error,
                    color = Color.White.copy(alpha = 0.8f),
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(modifier = Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = {
                            errorMessage = null
                            try {
                                player.prepare()
                                player.playWhenReady = true
                            } catch (_: Exception) {
                            }
                            pokeControls()
                        }
                    ) {
                        Text("Retry")
                    }
                    TextButton(onClick = onFullscreen) {
                        Text("Fullscreen", color = Color.White)
                    }
                }
            }
        }
    }
}

// ---- small shared controls ----

@Composable
private fun CenterControlButton(
    onClick: () -> Unit,
    content: @Composable () -> Unit,
) {
    IconButton(
        onClick = onClick,
        modifier = Modifier
            .size(56.dp)
            .clip(CircleShape)
            .background(Color.Black.copy(alpha = 0.35f)),
    ) {
        content()
    }
}

@Composable
private fun ValueChip(
    label: String,
    icon: @Composable () -> Unit,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(Color.Black.copy(alpha = 0.45f))
            .border(
                width = 1.dp,
                color = Color.White.copy(alpha = 0.2f),
                shape = RoundedCornerShape(50),
            )
            .clickable { onClick() }
            .padding(horizontal = 11.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        icon()
        Text(
            text = label,
            color = Color.White,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
    }
}

@Composable
private fun MenuRow(
    label: String,
    sublabel: String?,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable { onClick() }
            .padding(horizontal = 10.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = label,
                color = Color.White,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!sublabel.isNullOrBlank()) {
                Text(
                    text = sublabel,
                    color = Color.White.copy(alpha = 0.6f),
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (selected) {
            Icon(
                Icons.Filled.Check,
                contentDescription = "Selected",
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@Composable
private fun MenuEmptyText(text: String) {
    Text(
        text = text,
        color = Color.White.copy(alpha = 0.7f),
        style = MaterialTheme.typography.bodyMedium,
        modifier = Modifier.padding(horizontal = 10.dp, vertical = 14.dp),
    )
}

// ---- player construction ----

private fun buildPlayer(
    context: Context,
    trackSelector: DefaultTrackSelector,
    m3u8Url: String,
    downloadId: String?,
    startPositionMs: Long,
    startPlaying: Boolean,
    speed: Float,
): ExoPlayer {
    return ExoPlayer.Builder(context)
        .setTrackSelector(trackSelector)
        .build()
        .apply {
            setMediaSource(createMediaSource(context, m3u8Url, downloadId))
            prepare()
            if (startPositionMs > 0L) seekTo(startPositionMs)
            setPlaybackSpeed(speed)
            playWhenReady = startPlaying
        }
}

private fun createMediaSource(
    context: Context,
    m3u8Url: String,
    downloadId: String?,
): HlsMediaSource {
    val httpFactory = DownloadEngine.httpDataSourceFactory()
    val dataSourceFactory: DataSource.Factory
    val streamUrl: String
    if (downloadId != null) {
        // Offline: same SimpleCache the DownloadManager wrote to.
        streamUrl = DownloadRepository.get(context).downloadedUriFor(downloadId)
            ?: m3u8Url
        dataSourceFactory = CacheDataSource.Factory()
            .setCache(DownloadEngine.downloadCache(context))
            .setUpstreamDataSourceFactory(httpFactory)
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
    } else {
        streamUrl = m3u8Url
        dataSourceFactory = httpFactory
    }
    val mediaItemBuilder = MediaItem.Builder()
        .setUri(streamUrl)
        .setMimeType(MimeTypes.APPLICATION_M3U8)
    if (downloadId != null) {
        // Rendition-aware downloads: restrict the master playlist to the
        // downloaded video variant + audio/subtitle renditions so offline
        // audio/subtitle switching only offers cached tracks.
        val streamKeys =
            DownloadRepository.get(context).downloadedStreamKeysFor(downloadId)
        if (streamKeys.isNotEmpty()) {
            mediaItemBuilder.setStreamKeys(streamKeys)
        }
    }
    val mediaItem = mediaItemBuilder.build()
    return HlsMediaSource.Factory(dataSourceFactory).createMediaSource(mediaItem)
}

// ---- track selection ----

private data class TrackOption(
    val type: Int,
    val group: Tracks.Group,
    val indexInGroup: Int,
    val format: Format,
    val selected: Boolean,
)

private fun collectTrackOptions(player: ExoPlayer): List<TrackOption> {
    val result = mutableListOf<TrackOption>()
    val tracks = try {
        player.currentTracks
    } catch (_: Exception) {
        return result
    }
    for (group in tracks.groups) {
        val type = group.type
        if (type != C.TRACK_TYPE_VIDEO &&
            type != C.TRACK_TYPE_AUDIO &&
            type != C.TRACK_TYPE_TEXT
        ) {
            continue
        }
        for (index in 0 until group.length) {
            if (!group.isTrackSupported(index)) continue
            result.add(
                TrackOption(
                    type = type,
                    group = group,
                    indexInGroup = index,
                    format = group.getTrackFormat(index),
                    selected = group.isTrackSelected(index),
                )
            )
        }
    }
    // Highest quality first within each type.
    return result.sortedWith(
        compareBy<TrackOption> { it.type }
            .thenByDescending { it.format.height }
            .thenByDescending { it.format.bitrate }
    )
}

private fun selectedFormat(player: ExoPlayer, type: Int): Format? {
    return try {
        for (group in player.currentTracks.groups) {
            if (group.type != type) continue
            for (index in 0 until group.length) {
                if (group.isTrackSelected(index)) {
                    return group.getTrackFormat(index)
                }
            }
        }
        null
    } catch (_: Exception) {
        null
    }
}

private fun hasOverride(trackSelector: DefaultTrackSelector, type: Int): Boolean =
    try {
        trackSelector.parameters.overrides.values.any {
            it.mediaTrackGroup.type == type
        }
    } catch (_: Exception) {
        false
    }

private fun isTrackTypeDisabled(
    trackSelector: DefaultTrackSelector,
    type: Int,
): Boolean = try {
    trackSelector.parameters.disabledTrackTypes.contains(type)
} catch (_: Exception) {
    false
}

private fun trackLabel(option: TrackOption): String {
    val format = option.format
    return when (option.type) {
        C.TRACK_TYPE_VIDEO -> when {
            format.height > 0 -> "${format.height}p"
            format.width > 0 -> "${format.width}px wide"
            else -> "Video ${option.indexInGroup + 1}"
        }
        C.TRACK_TYPE_AUDIO ->
            format.label?.takeIf { it.isNotBlank() }
                ?: languageName(format.language)
                ?: "Audio ${option.indexInGroup + 1}"
        else ->
            format.label?.takeIf { it.isNotBlank() }
                ?: languageName(format.language)
                ?: "Subtitle ${option.indexInGroup + 1}"
    }
}

private fun trackSublabel(option: TrackOption): String? {
    val format = option.format
    val parts = mutableListOf<String>()
    when (option.type) {
        C.TRACK_TYPE_VIDEO -> {
            if (format.width > 0 && format.height > 0) {
                parts.add("${format.width} x ${format.height}")
            }
            if (format.bitrate > 0) {
                parts.add(
                    String.format(
                        Locale.US, "%.1f Mbps", format.bitrate / 1_000_000.0
                    )
                )
            }
        }
        C.TRACK_TYPE_AUDIO -> {
            languageName(format.language)?.let { name ->
                if (name != trackLabel(option)) parts.add(name)
            }
            when (format.channelCount) {
                1 -> parts.add("Mono")
                2 -> parts.add("Stereo")
                6 -> parts.add("5.1")
                8 -> parts.add("7.1")
                else -> if (format.channelCount > 0) {
                    parts.add("${format.channelCount} channels")
                }
            }
            if (format.bitrate > 0) {
                parts.add("${format.bitrate / 1000} kbps")
            }
        }
        else -> {
            languageName(format.language)?.let { name ->
                if (name != trackLabel(option)) parts.add(name)
            }
        }
    }
    return parts.takeIf { it.isNotEmpty() }?.joinToString(" · ")
}

/** "en" / "eng" -> "English"; null for missing or undetermined codes. */
private fun languageName(code: String?): String? {
    val cleaned = code?.trim()?.lowercase(Locale.US)
    if (cleaned.isNullOrBlank() || cleaned == "und" || cleaned == "unknown") {
        return null
    }
    return try {
        val name = Locale.forLanguageTag(cleaned)
            .getDisplayLanguage(Locale.ENGLISH)
        name.takeIf { it.isNotBlank() && !it.equals(cleaned, ignoreCase = true) }
            ?.replaceFirstChar { it.titlecase(Locale.ENGLISH) }
    } catch (_: Exception) {
        null
    }
}

/** "en" / "eng" -> "EN" for the value chips. */
private fun languageCode(code: String?): String? {
    val cleaned = code?.trim()?.lowercase(Locale.US)
    if (cleaned.isNullOrBlank() || cleaned == "und" || cleaned == "unknown") {
        return null
    }
    val normalized = try {
        Locale.forLanguageTag(cleaned).language
    } catch (_: Exception) {
        cleaned
    }
    return normalized.takeIf { it.isNotBlank() }?.uppercase(Locale.US)
}

// ---- small helpers ----

private val SPEED_OPTIONS = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f)
private const val DOUBLE_TAP_WINDOW_MS = 320L
private const val SKIP_ACCUMULATION_WINDOW_MS = 900L
private const val TAP_MAX_DURATION_MS = 400L
private const val HOLD_THRESHOLD_MS = 450L

private fun formatSpeed(speed: Float): String {
    val text = if (speed == speed.toInt().toFloat()) {
        speed.toInt().toString()
    } else {
        String.format(Locale.US, "%.2f", speed).trimEnd('0').trimEnd('.')
    }
    return "${text}x"
}

private fun formatTime(positionMs: Long): String {
    if (positionMs == C.TIME_UNSET || positionMs < 0L) return "--:--"
    val totalSeconds = positionMs / 1000L
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    return if (hours > 0) {
        String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format(Locale.US, "%d:%02d", minutes, seconds)
    }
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
        val controller =
            WindowInsetsControllerCompat(activity.window, activity.window.decorView)
        if (visible) {
            controller.show(WindowInsetsCompat.Type.systemBars())
        } else {
            controller.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
        }
    } catch (_: Exception) {
        // Fullscreen bars are cosmetic; never crash playback over them.
    }
}
