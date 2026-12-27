@file:OptIn(
    androidx.media3.common.util.UnstableApi::class,
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.ui.ExperimentalComposeUiApi::class,
    androidx.compose.foundation.ExperimentalFoundationApi::class,
)

package com.clypzo.app.player

import com.clypzo.app.ui.AppIcons

import android.app.Activity
import android.app.PictureInPictureParams
import android.util.Rational
import android.app.UiModeManager
import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Typeface
import android.media.AudioManager
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import android.view.View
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
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.changedToDown
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.semantics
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
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.Tracks
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.PlayerView
import com.clypzo.app.data.ContentSummary
import com.clypzo.app.data.ContinueWatchingStore
import com.clypzo.app.download.DownloadEngine
import com.clypzo.app.download.DownloadRepository
import com.clypzo.app.subtitle.AssDocument
import com.clypzo.app.subtitle.AssParser
import com.clypzo.app.subtitle.AssSubtitleOverlay
import com.clypzo.app.subtitle.ExternalSubtitle
import com.clypzo.app.subtitle.SubtitleManifest
import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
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

/**
 * Process-wide holder for the ONE [ExoPlayer] shared by the inline detail
 * player and the fullscreen player of the same title, so going fullscreen
 * (and back) only swaps the [PlayerView] surface: no re-prepare, no
 * rebuffer, and position / play-pause / buffered data / audio / subtitle /
 * quality / speed all carry over untouched.
 *
 * MainActivity swaps the whole composition between DetailScreen and
 * PlayerScreen, disposing whichever screen leaves. Ownership rules:
 * - DetailScreen acquires the player for its content key and releases it
 *   when the detail page is really left.
 * - Opening fullscreen marks the entry retained, so the detail dispose
 *   that follows does NOT release it.
 * - Fullscreen exit only clears the retained flag; the recreated detail
 *   page re-acquires the same instance and releases it when left.
 * - Activity destroy releases everything (app end / recreate; the exit
 *   position is already in [PlayerHandoff] for a recreated detail page).
 * Entries are keyed by content id so a detail -> related-detail transition
 * (both pages briefly composed) never steals the other page's player.
 * Offline/download playback does not use this holder; it keeps its own
 * player and release path. Main-thread only, like the rest of the UI.
 */
object SharedPlayerHolder {

    private class Entry(val player: ExoPlayer) {
        var currentUrl: String? = null
        var retainedForFullscreen: Boolean = false
    }

    private val entries = HashMap<String, Entry>()

    // Parsed external-subtitle controllers, keyed by
    // title|isMovie|season|episode, so the ASS document (and the user's
    // language/Off choice) survives the inline <-> fullscreen swap with
    // no refetch or flicker. Cleared when a detail page releases.
    private val subtitleControllers = HashMap<String, ExternalSubtitleController>()

    /** The shared player for [contentKey], created on first use. */
    fun acquire(context: Context, contentKey: String): ExoPlayer =
        entries.getOrPut(contentKey) {
            Entry(createInlineWatchPlayer(context.applicationContext))
        }.player

    /** True when the shared player already holds [url] as its media item. */
    fun isCurrentMedia(contentKey: String, url: String): Boolean {
        val entry = entries[contentKey] ?: return false
        // Media item present covers buffering/ready/ended and the error
        // state (IDLE with playerError), which callers surface as Retry
        // instead of silently re-preparing.
        return entry.currentUrl == url && entry.player.currentMediaItem != null
    }

    /** Records which URL the shared player's media item now is. */
    fun setCurrentUrl(contentKey: String, url: String) {
        entries[contentKey]?.currentUrl = url
    }

    /** Fullscreen is opening: detail dispose must not release. */
    fun markFullscreen(contentKey: String) {
        entries[contentKey]?.retainedForFullscreen = true
    }

    /** Fullscreen closed back to detail: detail owns release again. */
    fun onFullscreenExit(contentKey: String) {
        entries[contentKey]?.retainedForFullscreen = false
    }

    /**
     * Detail page disposed. Releases unless fullscreen retained the
     * player; returns true when it released.
     */
    fun releaseOnDetailDispose(contentKey: String): Boolean {
        val entry = entries[contentKey] ?: return false
        if (entry.retainedForFullscreen) return false
        entries.remove(contentKey)
        runCatching { entry.player.release() }
        subtitleControllers.clear()
        return true
    }

    /** Activity destroyed: release every shared player, retained or not. */
    fun releaseAll() {
        val all = entries.values.toList()
        entries.clear()
        subtitleControllers.clear()
        all.forEach { runCatching { it.player.release() } }
    }

    internal fun subtitleController(
        key: String,
        initialOff: Boolean,
    ): ExternalSubtitleController =
        subtitleControllers.getOrPut(key) { ExternalSubtitleController(initialOff) }
}

private enum class PlayerSettingsTab(val label: String) {
    QUALITY("Quality"),
    AUDIO("Audio"),
    SUBTITLES("Subtitles"),
    SPEED("Speed"),
    RESIZE("Resize"),
}

private enum class SubtitleColor(val label: String, val argb: Int) {
    WHITE("White", 0xFFFFFFFF.toInt()),
    YELLOW("Yellow", 0xFFFFFF00.toInt()),
}

private enum class SubtitleBackground(val label: String) {
    NONE("None"),
    SHADOW("Shadow"),
    BOX("Box"),
}

private enum class ResizeModeOption(
    val label: String,
    val sublabel: String,
    val aspectRatio: Float?,
) {
    FIT("Fit", "Whole video, black bars if needed", null),
    CROP("Crop", "Fill the screen, edges may be cut", null),
    FILL("Fill", "Stretch to fill the screen", null),
    RATIO_16_9("16:9", "Force a 16:9 frame", 16f / 9f),
    RATIO_4_3("4:3", "Force a 4:3 frame", 4f / 3f),
}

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
 * gradient-only top/bottom bars (back+title+lock; seek bar, then
 * Play/Next/Quality/Audio/CC/Speed/Resize/Settings), center -10/play/+10,
 * fading controls, and a settings bottom sheet with
 * Quality/Audio/Subtitles/Speed/Resize checkmark tabs backed by
 * [DefaultTrackSelector] (works for online and downloaded playback alike).
 * Subtitles are force-enabled (saved/Bangla/English/first) unless the user
 * persisted Off, with persisted size/color/background style; resize
 * Fit/Crop/Fill/16:9/4:3 is persisted too. Lock mode, brightness/volume
 * edge swipes, accumulating double-tap skip, hold-for-2x, Next Episode,
 * error + Retry, buffering spinner and 3s auto-hide. No toasts.
 *
 * The original four parameters keep their meaning, so existing callers
 * (inline fullscreen, Downloads play) compile unchanged. The optional
 * parameters let a caller pass the start position / next-episode handling /
 * exit position explicitly; when they are not supplied, [PlayerHandoff]
 * carries the same information between DetailScreen and here.
 *
 * External ASS subtitles (manifest lookup by admin-bound [subtitleKey]
 * first, else clean [subtitleTitle], + [season]/[episode]/[isMovie]; or
 * saved files for [downloadId]) are the primary CC source; embedded
 * stream text tracks remain secondary.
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
    /** Clean content title for subtitle lookup; defaults to [title] minus SxxExx. */
    subtitleTitle: String? = null,
    /** Admin-bound subtitles.json key; wins over the title-derived key. */
    subtitleKey: String? = null,
    season: Int? = null,
    episode: Int? = null,
    isMovie: Boolean = false,
    /** Catalog summary; when present, progress feeds Continue Watching. */
    continueSummary: ContentSummary? = null,
) {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val prefs = remember(context) { playerPrefs(context) }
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

    // Subtitle identity: explicit params win, then the inline handoff, then
    // an SxxExx suffix parsed off the display title (Downloads legacy path).
    val subtitleBaseTitle = subtitleTitle?.takeIf { it.isNotBlank() }
        ?: stripEpisodeSuffix(title)
    val parsedEpisode = remember(title) { parseEpisodeSuffix(title) }
    val resolvedSeason = season ?: handoff?.season ?: parsedEpisode?.first
    val resolvedEpisode = episode ?: handoff?.number ?: parsedEpisode?.second
    val resolvedIsMovie = isMovie ||
        (resolvedSeason == null && resolvedEpisode == null && episodes.isEmpty())

    val session = remember(m3u8Url, downloadId) {
        PlaybackSession(
            contentKey = handoff?.contentKey,
            title = title,
            url = m3u8Url,
            season = resolvedSeason,
            number = resolvedEpisode,
        )
    }
    var exitRecorded by remember(m3u8Url, downloadId) { mutableStateOf(false) }

    var speed by remember {
        val saved = prefs.getFloat("playback_speed", 1f)
        mutableFloatStateOf(if (saved in SPEED_OPTIONS) saved else 1f)
    }
    var subtitleSize by remember {
        mutableStateOf(
            loadEnumPref(prefs, "subtitle_size", SubtitleSize.entries, SubtitleSize.MEDIUM)
        )
    }
    var subtitleColor by remember {
        mutableStateOf(
            loadEnumPref(prefs, "subtitle_color", SubtitleColor.entries, SubtitleColor.WHITE)
        )
    }
    var subtitleBackground by remember {
        mutableStateOf(
            loadEnumPref(
                prefs, "subtitle_background",
                SubtitleBackground.entries, SubtitleBackground.NONE,
            )
        )
    }
    // Persisted user choice: subtitles stay off across sessions only when the
    // user explicitly picked Off; otherwise a track is force-enabled below.
    var subtitlesOffPref by remember {
        mutableStateOf(readSubtitlesOffPref(prefs))
    }
    var subtitleLanguage by remember {
        mutableStateOf(readSubtitleLanguagePref(prefs))
    }
    var resizeMode by remember {
        mutableStateOf(
            loadEnumPref(prefs, "resize_mode", ResizeModeOption.entries, ResizeModeOption.FIT)
        )
    }

    // Inline <-> fullscreen share ONE ExoPlayer via SharedPlayerHolder
    // when this playback came from a detail page (handoff present, not a
    // download): entering fullscreen then only swaps the PlayerView
    // surface, with no re-prepare/rebuffer and every track/speed/buffer
    // state intact. Downloads (and any direct open without a handoff)
    // keep their own player, built and released exactly as before.
    val sharedContentKey = if (downloadId == null) handoff?.contentKey else null
    val player = remember(m3u8Url, downloadId) {
        if (sharedContentKey != null) {
            val shared = SharedPlayerHolder.acquire(context, sharedContentKey)
            SharedPlayerHolder.markFullscreen(sharedContentKey)
            if (SharedPlayerHolder.isCurrentMedia(sharedContentKey, m3u8Url)) {
                // Same episode/movie already loaded inline: do not touch
                // the media item, position, buffer or tracks. Only honor
                // the requested play/pause, plus restart/retry when the
                // user explicitly re-enters an ended/errored playback.
                try {
                    when {
                        shared.playbackState == Player.STATE_ENDED &&
                            resolvedStartPlaying -> {
                            val duration = shared.duration
                            val restartMs = if (duration != C.TIME_UNSET &&
                                duration > 0 &&
                                resolvedStartPositionMs >= duration - 500L
                            ) {
                                0L
                            } else {
                                resolvedStartPositionMs
                            }
                            shared.seekTo(restartMs)
                            shared.playWhenReady = true
                        }
                        shared.playerError != null && resolvedStartPlaying -> {
                            shared.prepare()
                            shared.playWhenReady = true
                        }
                        else -> shared.playWhenReady = resolvedStartPlaying
                    }
                } catch (_: Exception) {
                }
            } else {
                // Different episode (TV direct open, or playlist switch):
                // load it on the same instance.
                try {
                    shared.setMediaSource(
                        createMediaSource(context, m3u8Url, null)
                    )
                    shared.prepare()
                    if (resolvedStartPositionMs > 0L) {
                        shared.seekTo(resolvedStartPositionMs)
                    }
                    shared.setPlaybackSpeed(speed)
                    shared.playWhenReady = resolvedStartPlaying
                    SharedPlayerHolder.setCurrentUrl(sharedContentKey, m3u8Url)
                } catch (_: Exception) {
                }
            }
            shared
        } else {
            val trackSelector = DefaultTrackSelector(context).apply {
                // Without this, DefaultTrackSelector often selects NO text
                // track (no preferred language), which is why subtitles
                // never showed. Prefer saved/Bangla/English, allow
                // undetermined-language tracks, and honor a persisted Off.
                setParameters(
                    buildUponParameters().configureClypzoTrackSelection(prefs)
                )
            }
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
    }

    // The shared player may carry a speed set inline; reflect it exactly
    // instead of re-applying the persisted value over it.
    LaunchedEffect(player) {
        val actual = try {
            player.playbackParameters.speed
        } catch (_: Exception) {
            speed
        }
        if (actual in SPEED_OPTIONS) speed = actual
    }
    var currentTitle by remember(m3u8Url, downloadId) { mutableStateOf(title) }
    var currentEpisodeKey by remember(m3u8Url, downloadId) {
        mutableStateOf<Pair<Int?, Int?>>(resolvedSeason to resolvedEpisode)
    }
    // External ASS subtitles; re-looks-up when Next Episode changes the key.
    val externalSubtitles = rememberExternalSubtitles(
        context = context,
        prefs = prefs,
        title = subtitleBaseTitle,
        subtitleKey = subtitleKey,
        isMovie = resolvedIsMovie,
        season = currentEpisodeKey.first,
        episode = currentEpisodeKey.second,
        downloadId = downloadId,
    )
    var isPlaying by remember(m3u8Url, downloadId) {
        mutableStateOf(
            try {
                player.isPlaying
            } catch (_: Exception) {
                resolvedStartPlaying
            }
        )
    }
    var playbackState by remember(m3u8Url, downloadId) {
        mutableIntStateOf(
            try {
                player.playbackState
            } catch (_: Exception) {
                Player.STATE_BUFFERING
            }
        )
    }
    var positionMs by remember(m3u8Url, downloadId) {
        mutableLongStateOf(
            try {
                player.currentPosition.coerceAtLeast(0L)
            } catch (_: Exception) {
                resolvedStartPositionMs
            }
        )
    }
    var durationMs by remember(m3u8Url, downloadId) {
        mutableLongStateOf(
            try {
                player.duration
            } catch (_: Exception) {
                C.TIME_UNSET
            }
        )
    }
    var bufferedMs by remember(m3u8Url, downloadId) {
        mutableLongStateOf(
            try {
                player.bufferedPosition.coerceAtLeast(0L)
            } catch (_: Exception) {
                0L
            }
        )
    }
    var scrubPositionMs by remember(m3u8Url, downloadId) {
        mutableStateOf<Long?>(null)
    }
    var errorMessage by remember(m3u8Url, downloadId) {
        mutableStateOf<String?>(
            try {
                player.playerError?.message
            } catch (_: Exception) {
                null
            }
        )
    }
    var tracksVersion by remember { mutableIntStateOf(0) }
    var lastSubtitleForceKey by remember { mutableStateOf<String?>(null) }
    var pendingVideoHeight by remember { mutableStateOf<Int?>(null) }

    var controlsVisible by remember { mutableStateOf(true) }
    var interactionTick by remember { mutableIntStateOf(0) }
    var settingsTab by remember { mutableStateOf<PlayerSettingsTab?>(null) }
    var locked by remember { mutableStateOf(false) }

    // TV remote support (local UiModeManager check, no coupling to other
    // screens' TV helpers). The container takes focus while controls are
    // hidden so DPAD/media keys arrive here; Up/Down moves focus into the
    // controls (center play button). The focus flags tell the key handler
    // whether DPAD should move focus between controls instead of
    // seeking/toggling.
    val isTv = remember(context) { context.isTvDevice() }
    val containerFocusRequester = remember { FocusRequester() }
    val centerPlayFocusRequester = remember { FocusRequester() }
    val qualityChipFocusRequester = remember { FocusRequester() }
    val audioChipFocusRequester = remember { FocusRequester() }
    val subtitleChipFocusRequester = remember { FocusRequester() }
    val speedChipFocusRequester = remember { FocusRequester() }
    val resizeChipFocusRequester = remember { FocusRequester() }
    val settingsGearFocusRequester = remember { FocusRequester() }
    // Bottom controls row (Prev | Play/Pause | Next | Quality | Audio | CC |
    // Speed | Resize | Settings) and the seek bar get explicit requesters so
    // DPAD traversal is a deterministic chain, not spatial search.
    val prevEpisodeFocusRequester = remember { FocusRequester() }
    val bottomPlayFocusRequester = remember { FocusRequester() }
    val nextEpisodeFocusRequester = remember { FocusRequester() }
    val seekbarFocusRequester = remember { FocusRequester() }
    val episodeFocusRequesters = remember(episodes.size) {
        List(episodes.size) { FocusRequester() }
    }
    val episodeListState = rememberLazyListState()
    val unlockFocusRequester = remember { FocusRequester() }
    val retryFocusRequester = remember { FocusRequester() }
    var settingsReturnFocus by remember { mutableStateOf<FocusRequester?>(null) }
    var sheetWasOpen by remember { mutableStateOf(false) }
    // TV: fullscreen opens with focus on the row Play/Pause button.
    var pendingControlsFocus by remember { mutableStateOf(isTv) }
    var pendingSeekbarFocus by remember { mutableStateOf(false) }
    var seekbarFocused by remember { mutableStateOf(false) }
    var rowHasFocus by remember { mutableStateOf(false) }
    var lastRowFocus by remember { mutableStateOf<FocusRequester?>(null) }
    var episodeOverlayOpen by remember { mutableStateOf(false) }
    var episodeOverlayFocused by remember { mutableStateOf(false) }
    var remoteScrubActive by remember { mutableStateOf(false) }
    var scrubOriginMs by remember { mutableLongStateOf(0L) }
    var lastScrubAtMs by remember { mutableLongStateOf(0L) }
    var topControlsFocused by remember { mutableStateOf(false) }
    var centerControlsFocused by remember { mutableStateOf(false) }
    var bottomControlsFocused by remember { mutableStateOf(false) }
    var lastRemoteSeekAtMs by remember { mutableLongStateOf(0L) }

    fun controlsFocused(): Boolean =
        topControlsFocused || centerControlsFocused || bottomControlsFocused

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

    val currentEpisodeIndex = remember(episodes, currentEpisodeKey) {
        episodes.indexOfFirst {
            it.season == currentEpisodeKey.first && it.number == currentEpisodeKey.second
        }
    }
    val nextHandoffEpisode = remember(episodes, currentEpisodeIndex) {
        if (currentEpisodeIndex >= 0) {
            episodes.getOrNull(currentEpisodeIndex + 1)
        } else {
            null
        }
    }
    val prevHandoffEpisode = remember(episodes, currentEpisodeIndex) {
        if (currentEpisodeIndex > 0) {
            episodes.getOrNull(currentEpisodeIndex - 1)
        } else {
            null
        }
    }
    val hasNextEpisode = onNextEpisode != null || nextHandoffEpisode != null
    // Episode overlay needs the handed-over playlist; a lone onNextEpisode
    // callback, a movie, or an offline download has no list to show.
    val hasEpisodeOverlay = isTv && downloadId == null && !resolvedIsMovie &&
        episodes.size > 1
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

    /**
     * Modifier for one bottom-row control: remembers it as the last focused
     * row control (Up from hidden / seek bar returns here), keeps the
     * auto-hide timer fresh, and pins Left/Right to the row chain. Up/Down
     * are intercepted in the key handler (seek bar / episode overlay), so
     * spatial search must not also move focus to the center/top controls.
     */
    fun rowControlModifier(
        requester: FocusRequester,
        left: FocusRequester?,
        right: FocusRequester?,
    ): Modifier = Modifier
        .onFocusChanged {
            if (it.isFocused) {
                rowHasFocus = true
                lastRowFocus = requester
                resetHideTimer()
            } else if (lastRowFocus == requester) {
                rowHasFocus = false
            }
        }
        .focusProperties {
            this.left = left ?: FocusRequester.Cancel
            this.right = right ?: FocusRequester.Cancel
            up = FocusRequester.Cancel
            down = FocusRequester.Cancel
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

    fun saveContinueWatching() {
        val summary = continueSummary ?: return
        val position = try {
            player.currentPosition.coerceAtLeast(0L)
        } catch (_: Exception) {
            0L
        }
        val duration = try {
            player.duration
        } catch (_: Exception) {
            0L
        }
        if (position > 0L && duration > 0L) {
            ContinueWatchingStore.save(
                context = context,
                summary = summary,
                season = session.season,
                episode = session.number,
                positionMs = position,
                durationMs = duration,
            )
        }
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
        saveContinueWatching()
        onExitPosition?.invoke(position, wasPlaying)
    }

    fun exitPlayer() {
        recordExitOnce()
        onBack()
    }

    /**
     * Switches playback to [next] from the handed-over playlist (Next/Prev
     * Episode, media keys, episode overlay). Selecting the episode that is
     * already playing restarts it instead of re-preparing the same source.
     */
    fun playEpisode(next: PlayerEpisodeRef) {
        episodeOverlayOpen = false
        remoteScrubActive = false
        if (next.season == currentEpisodeKey.first &&
            next.number == currentEpisodeKey.second
        ) {
            try {
                player.seekTo(0L)
                player.play()
            } catch (_: Exception) {
            }
            pokeControls()
            if (isTv) {
                lastRowFocus = bottomPlayFocusRequester
                pendingControlsFocus = true
            }
            return
        }
        // Overrides reference the old episode's track groups. Clear them;
        // preferred audio/subtitle languages, the persisted subtitle Off
        // choice and the quality cap survive, the chosen quality height is
        // re-applied when tracks arrive, and a subtitle track is
        // force-enabled again for the new episode (unless Off).
        clearTrackOverrides(player)
        lastSubtitleForceKey = null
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
            sharedContentKey?.let {
                SharedPlayerHolder.setCurrentUrl(it, next.m3u8Url)
            }
            player.prepare()
            player.setPlaybackSpeed(speed)
            player.playWhenReady = true
        } catch (e: Exception) {
            errorMessage = e.message ?: "Playback error"
        }
        pokeControls()
        if (isTv) {
            lastRowFocus = bottomPlayFocusRequester
            pendingControlsFocus = true
        }
    }

    fun playNextEpisode() {
        if (onNextEpisode != null) {
            recordExitOnce()
            onNextEpisode.invoke()
            return
        }
        val next = nextHandoffEpisode ?: return
        playEpisode(next)
    }

    fun playPrevEpisode() {
        val prev = prevHandoffEpisode
        if (prev != null) {
            playEpisode(prev)
        } else {
            // No previous episode: media Previous restarts this one.
            try {
                player.seekTo(0L)
            } catch (_: Exception) {
            }
            pokeControls()
        }
    }

    // ---- TV scrub / episode overlay helpers ----

    /** Focus the last used bottom-row control, or Play/Pause first time. */
    fun focusControlsRow() {
        pokeControls()
        pendingControlsFocus = true
    }

    fun focusSeekbar() {
        pokeControls()
        pendingSeekbarFocus = true
    }

    fun openEpisodeOverlay() {
        if (!hasEpisodeOverlay) return
        episodeOverlayFocused = false
        episodeOverlayOpen = true
        controlsVisible = false
    }

    fun closeEpisodeOverlay() {
        episodeOverlayOpen = false
        focusControlsRow()
    }

    /**
     * Seek-bar scrub step (DPAD Left/Right or media rewind/fast-forward
     * while the seek bar is focused): moves only the preview target, 10s a
     * press, held-key repeats throttled. Playback itself does not move
     * until OK commits ([commitScrub]); Back cancels ([cancelScrub]).
     */
    fun scrubStep(side: Int, repeatCount: Int) {
        val now = SystemClock.uptimeMillis()
        if (repeatCount > 0 && now - lastScrubAtMs < 150L) return
        lastScrubAtMs = now
        val base = scrubPositionMs ?: try {
            player.currentPosition.coerceAtLeast(0L)
        } catch (_: Exception) {
            positionMs
        }
        if (!remoteScrubActive) {
            scrubOriginMs = base
            remoteScrubActive = true
        }
        var target = (base + side * 10_000L).coerceAtLeast(0L)
        val duration = try {
            player.duration
        } catch (_: Exception) {
            C.TIME_UNSET
        }
        if (duration != C.TIME_UNSET && duration > 0) {
            target = target.coerceAtMost(duration)
        }
        scrubPositionMs = target
        resetHideTimer()
    }

    /** OK on the seek bar: play from the preview target, focus the row. */
    fun commitScrub() {
        val target = scrubPositionMs
        scrubPositionMs = null
        remoteScrubActive = false
        try {
            if (target != null) {
                player.seekTo(target)
                positionMs = target
            }
            player.play()
        } catch (_: Exception) {
        }
        focusControlsRow()
    }

    /** Back / Up / Down leaving the seek bar: drop the preview, keep playing. */
    fun cancelScrub() {
        scrubPositionMs = null
        remoteScrubActive = false
    }

    // ---- TV remote / keyboard ----

    /** DPAD Left/Right (and media rewind/fast-forward): -/+10s with the
     *  same accumulating skip indicator as double-tap. Held-key repeats are
     *  throttled so a long press does not seek minutes. */
    fun remoteSeek(side: Int, repeatCount: Int) {
        val now = SystemClock.uptimeMillis()
        if (repeatCount > 0 && now - lastRemoteSeekAtMs < 250L) return
        lastRemoteSeekAtMs = now
        if (pendingTapSide != null) {
            pendingTapSide = null
            pendingTapTick++
        }
        if (skipSequenceActive && side == skipSide) {
            skipTotalSeconds += 10
        } else {
            skipSide = side
            skipTotalSeconds = 10
            skipSequenceActive = true
        }
        skipTick++
        seekBy(side * 10_000L)
        resetHideTimer()
    }

    /** Media play/pause/next/previous; fast-forward/rewind are contextual. */
    fun handleMediaTransport(key: Key, repeatCount: Int): Boolean = when (key) {
        Key.MediaPlayPause -> {
            if (repeatCount == 0) {
                togglePlayPause()
                if (!controlsFocused() && !seekbarFocused &&
                    !episodeOverlayOpen
                ) {
                    pendingControlsFocus = true
                }
            }
            true
        }
        Key.MediaPlay -> {
            try {
                player.play()
            } catch (_: Exception) {
            }
            pokeControls()
            true
        }
        Key.MediaPause -> {
            try {
                player.pause()
            } catch (_: Exception) {
            }
            pokeControls()
            true
        }
        Key.MediaNext -> {
            if (repeatCount == 0 && hasNextEpisode) playNextEpisode()
            true
        }
        Key.MediaPrevious -> {
            if (repeatCount == 0) playPrevEpisode()
            true
        }
        else -> false
    }

    /**
     * Remote keys for the fullscreen player (YouTube TV style ladder):
     *
     * - Controls hidden: Left/Right seek -/+10s (accumulating indicator),
     *   OK/Enter toggles play/pause, Up opens the controls on the last row
     *   control (Play/Pause first), Down opens them on the seek bar.
     * - Seek bar focused: Left/Right scrub the preview target, OK plays
     *   from it, Back cancels the scrub back to the controls row, Up/Down
     *   also return to the row (cancelling).
     * - Controls row focused: Left/Right walk Prev | Play/Pause | Next |
     *   Quality | Audio | CC | Speed | Resize | Settings (explicit focus
     *   chain), OK activates, Up goes to the seek bar, Down opens the
     *   episode overlay when a playlist exists.
     * - Episode overlay: Left/Right walk episodes, OK plays the chosen
     *   one, Up/Back close back to the controls.
     * - Media keys always work: play/pause/play/pause toggle or set state,
     *   next/previous switch episode, fast-forward/rewind seek (or scrub
     *   while the seek bar is focused).
     * - Back is stepwise: overlay -> controls; seek bar -> controls;
     *   controls visible -> hidden; hidden -> left to [BackHandler] to
     *   exit. The settings sheet is a dialog in its own window, so its
     *   keys (including Back to dismiss) never reach here.
     */
    fun handleRemoteKey(event: KeyEvent): Boolean {
        // Settings sheet is a dialog in its own window; never steal its keys.
        if (settingsTab != null) return false
        val key = event.key
        val centerKey = key == Key.DirectionCenter || key == Key.Enter ||
            key == Key.NumPadEnter || key == Key.Spacebar
        val dpadLeft = key == Key.DirectionLeft
        val dpadRight = key == Key.DirectionRight
        val upKey = key == Key.DirectionUp
        val downKey = key == Key.DirectionDown
        val backKey = key == Key.Back
        val playPauseKey = key == Key.MediaPlayPause
        val playKey = key == Key.MediaPlay
        val pauseKey = key == Key.MediaPause
        val nextKey = key == Key.MediaNext
        val previousKey = key == Key.MediaPrevious
        val rewindKey = key == Key.MediaRewind
        val fastForwardKey = key == Key.MediaFastForward
        val mediaKey = playPauseKey || playKey || pauseKey || nextKey ||
            previousKey || rewindKey || fastForwardKey
        if (!centerKey && !dpadLeft && !dpadRight && !upKey && !downKey &&
            !backKey && !mediaKey
        ) {
            return false
        }
        val dpadOrCenter = centerKey || dpadLeft || dpadRight || upKey || downKey
        if (locked || errorMessage != null) {
            if (!mediaKey) return false
            if (event.type == KeyEventType.KeyUp) return true
            if (event.type != KeyEventType.KeyDown) return false
            val lockedRepeat = event.nativeKeyEvent.repeatCount
            when {
                rewindKey -> remoteSeek(-1, lockedRepeat)
                fastForwardKey -> remoteSeek(1, lockedRepeat)
                else -> handleMediaTransport(key, lockedRepeat)
            }
            return true
        }
        // Keys this handler intercepts (vs. leaving to the focus system):
        // their KeyUp must be consumed too, or e.g. OK-up would click the
        // Play/Pause button focus just moved to after a scrub commit.
        val intercepted = when {
            backKey && !controlsVisible && !episodeOverlayOpen -> false
            mediaKey -> true
            episodeOverlayOpen -> upKey || downKey || backKey
            seekbarFocused && controlsVisible -> dpadOrCenter || backKey
            rowHasFocus && controlsVisible -> upKey || downKey || backKey
            controlsFocused() && controlsVisible -> backKey
            else -> true
        }
        if (event.type == KeyEventType.KeyUp) return intercepted
        if (event.type != KeyEventType.KeyDown) return false
        if (!intercepted) {
            // Row/overlay Left/Right and OK belong to the focused control;
            // still keep the controls alive while navigating.
            if (controlsVisible && dpadOrCenter) resetHideTimer()
            return false
        }
        val repeatCount = event.nativeKeyEvent.repeatCount
        return when {
            // Media keys work in every state above.
            playPauseKey || playKey || pauseKey || nextKey || previousKey ->
                handleMediaTransport(key, repeatCount)
            episodeOverlayOpen -> when {
                backKey || upKey -> {
                    if (repeatCount == 0) closeEpisodeOverlay()
                    true
                }
                downKey -> true // Bottom of the ladder; stay in the overlay.
                rewindKey -> {
                    remoteSeek(-1, repeatCount)
                    true
                }
                fastForwardKey -> {
                    remoteSeek(1, repeatCount)
                    true
                }
                else -> false
            }
            seekbarFocused && controlsVisible -> when {
                dpadLeft || rewindKey -> {
                    scrubStep(-1, repeatCount)
                    true
                }
                dpadRight || fastForwardKey -> {
                    scrubStep(1, repeatCount)
                    true
                }
                centerKey -> {
                    if (repeatCount == 0) commitScrub()
                    true
                }
                backKey || upKey || downKey -> {
                    if (repeatCount == 0) {
                        cancelScrub()
                        focusControlsRow()
                    }
                    true
                }
                else -> false
            }
            rowHasFocus && controlsVisible -> when {
                upKey -> {
                    if (repeatCount == 0) focusSeekbar()
                    true
                }
                downKey -> {
                    if (repeatCount == 0) openEpisodeOverlay()
                    true
                }
                backKey -> {
                    controlsVisible = false
                    runCatching { containerFocusRequester.requestFocus() }
                    true
                }
                rewindKey -> {
                    remoteSeek(-1, repeatCount)
                    true
                }
                fastForwardKey -> {
                    remoteSeek(1, repeatCount)
                    true
                }
                else -> false
            }
            // Controls hidden, or visible with focus on the container /
            // center / top controls.
            backKey -> if (controlsVisible) {
                controlsVisible = false
                runCatching { containerFocusRequester.requestFocus() }
                true
            } else {
                false // BackHandler exits the player.
            }
            centerKey -> {
                if (repeatCount == 0) {
                    togglePlayPause()
                    pendingControlsFocus = true
                }
                true
            }
            dpadLeft || rewindKey -> {
                remoteSeek(-1, repeatCount)
                true
            }
            dpadRight || fastForwardKey -> {
                remoteSeek(1, repeatCount)
                true
            }
            upKey -> {
                if (repeatCount == 0) focusControlsRow()
                true
            }
            downKey -> {
                if (repeatCount == 0) focusSeekbar()
                true
            }
            else -> false
        }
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
        selectTrack(player, option)
    }

    fun applyTrackOverride(option: TrackOption) {
        selectTrack(player, option)
        when (option.type) {
            C.TRACK_TYPE_VIDEO ->
                pendingVideoHeight = option.format.height.takeIf { it > 0 }
            C.TRACK_TYPE_AUDIO -> normalizedLanguage(option.format.language)?.let {
                prefs.edit().putString(PREF_AUDIO_LANGUAGE, it).apply()
            }
            C.TRACK_TYPE_TEXT -> {
                subtitlesOffPref = false
                subtitleLanguage = normalizedLanguage(option.format.language)
                externalSubtitles.selectedLang = null
                externalSubtitles.document = null
                externalSubtitles.off = false
                writeSubtitlePrefs(prefs, off = false, language = subtitleLanguage)
            }
        }
        tracksVersion++
        settingsTab = null
        pokeControls()
    }

    fun applyAuto(type: Int) {
        applyAutoTrack(player, type)
        if (type == C.TRACK_TYPE_VIDEO) pendingVideoHeight = null
        if (type == C.TRACK_TYPE_AUDIO) {
            prefs.edit().remove(PREF_AUDIO_LANGUAGE).apply()
        }
        tracksVersion++
        settingsTab = null
        pokeControls()
    }

    fun applySubtitlesOff() {
        applySubtitlesOffTrack(player)
        subtitlesOffPref = true
        markExternalSubtitlesOff(prefs, externalSubtitles)
        tracksVersion++
        settingsTab = null
        pokeControls()
    }

    fun applySpeed(option: Float) {
        speed = option
        try {
            player.setPlaybackSpeed(option)
        } catch (_: Exception) {
        }
        prefs.edit().putFloat("playback_speed", option).apply()
        settingsTab = null
        pokeControls()
    }

    // Style rows keep the sheet open so size/color/background can be combined.
    fun applySubtitleSize(option: SubtitleSize) {
        subtitleSize = option
        prefs.edit().putString("subtitle_size", option.name).apply()
        resetHideTimer()
    }

    fun applySubtitleColor(option: SubtitleColor) {
        subtitleColor = option
        prefs.edit().putString("subtitle_color", option.name).apply()
        resetHideTimer()
    }

    fun applySubtitleBackground(option: SubtitleBackground) {
        subtitleBackground = option
        prefs.edit().putString("subtitle_background", option.name).apply()
        resetHideTimer()
    }

    fun applyResizeMode(option: ResizeModeOption) {
        resizeMode = option
        prefs.edit().putString("resize_mode", option.name).apply()
        settingsTab = null
        pokeControls()
    }

    // ---- tap / double-tap logic ----

    fun executeSingleTap() {
        if (settingsTab != null) {
            settingsTab = null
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
                settingsTab = null
                locked = false
            }

            override fun onTracksChanged(tracks: Tracks) {
                tracksVersion++
                applyPendingQuality()
                lastSubtitleForceKey = ensureSubtitleTrackSelected(
                    player, subtitlesOffPref || externalSubtitles.selectedLang != null,
                    subtitleLanguage, lastSubtitleForceKey,
                )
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
            // calling onBack, so record the exit here first.
            recordExitOnce()
            player.removeListener(listener)
            if (sharedContentKey != null) {
                // Back to the detail page: keep the same instance (and
                // its buffer/position) for the inline player; detail
                // releases it when the page is really left.
                SharedPlayerHolder.onFullscreenExit(sharedContentKey)
            } else {
                player.release()
            }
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
                Lifecycle.Event.ON_DESTROY -> {
                    // App end / activity recreate while fullscreen: record
                    // the exit position for a recreated detail page, then
                    // release instead of leaking the retained instance.
                    recordExitOnce()
                    if (sharedContentKey != null) {
                        SharedPlayerHolder.releaseAll()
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
        var ticks = 0
        while (true) {
            // Continue Watching resume point, refreshed ~every 5s so a
            // crash/process death still leaves a recent stop point.
            if (++ticks % 34 == 0) saveContinueWatching()
            try {
                positionMs = player.currentPosition.coerceAtLeast(0L)
                bufferedMs = player.bufferedPosition.coerceAtLeast(0L)
                durationMs = player.duration
                playbackState = player.playbackState
                isPlaying = player.isPlaying
                lastSubtitleForceKey = ensureSubtitleTrackSelected(
                    player, subtitlesOffPref || externalSubtitles.selectedLang != null,
                    subtitleLanguage, lastSubtitleForceKey,
                )
            } catch (_: Exception) {
                break
            }
            delay(150L)
        }
    }

    // Auto-hide controls after 3s while playing with no menu open, on TV
    // even while remote focus sits in the controls row (each DPAD move
    // resets the timer via interactionTick). The seek bar (focused or
    // scrubbing), the settings sheet, the lock, and pause keep them up.
    LaunchedEffect(
        controlsVisible, interactionTick, isPlaying, settingsTab, locked,
        seekbarFocused, episodeOverlayOpen,
    ) {
        if (controlsVisible && isPlaying && settingsTab == null && !locked &&
            !(isTv && seekbarFocused) && !episodeOverlayOpen
        ) {
            delay(3_000L)
            controlsVisible = false
        }
    }

    // The settings sheet is a dialog and can bring the system bars back;
    // re-hide them whenever it closes so playback stays immersive. On TV,
    // focus returns to the chip/gear that opened the sheet.
    LaunchedEffect(settingsTab) {
        if (settingsTab != null) {
            sheetWasOpen = true
        } else {
            activity?.let { setSystemBarsVisible(it, visible = false) }
            if (sheetWasOpen) {
                sheetWasOpen = false
                if (isTv) {
                    delay(80L)
                    runCatching {
                        (settingsReturnFocus ?: lastRowFocus
                            ?: bottomPlayFocusRequester).requestFocus()
                    }
                }
            }
        }
    }

    // Focus was asked for inside the controls row (fullscreen entry, DPAD
    // Up, scrub commit/cancel, overlay close, episode switch): request it
    // once the controls are composed (they may have just been shown).
    LaunchedEffect(pendingControlsFocus, controlsVisible) {
        if (pendingControlsFocus && controlsVisible) {
            repeat(3) {
                delay(80L)
                runCatching {
                    (lastRowFocus ?: bottomPlayFocusRequester).requestFocus()
                }
                if (!rowHasFocus) {
                    runCatching { bottomPlayFocusRequester.requestFocus() }
                }
                // requestFocus() returns Unit in Compose UI 1.7, so
                // success is observed via the focus flag instead.
                val focused = rowHasFocus
                if (focused) {
                    pendingControlsFocus = false
                    return@LaunchedEffect
                }
            }
            pendingControlsFocus = false
            if (!rowHasFocus && isTv) {
                runCatching { containerFocusRequester.requestFocus() }
            }
        }
    }

    // DPAD Down from hidden asked for the seek bar.
    LaunchedEffect(pendingSeekbarFocus, controlsVisible) {
        if (pendingSeekbarFocus && controlsVisible) {
            repeat(3) {
                delay(80L)
                val focused = runCatching {
                    seekbarFocusRequester.requestFocus()
                    seekbarFocused
                }.getOrDefault(false)
                if (focused) {
                    pendingSeekbarFocus = false
                    return@LaunchedEffect
                }
            }
            pendingSeekbarFocus = false
        }
    }

    // Episode overlay opened: scroll the current episode into view, then
    // focus its card.
    LaunchedEffect(episodeOverlayOpen) {
        if (episodeOverlayOpen) {
            val index = currentEpisodeIndex.coerceAtLeast(0)
            repeat(3) {
                runCatching { episodeListState.scrollToItem(index) }
                delay(80L)
                runCatching {
                    episodeFocusRequesters.getOrNull(index)?.requestFocus()
                }
                if (episodeOverlayFocused) return@LaunchedEffect
            }
            if (!episodeOverlayFocused) {
                // Keep keys arriving at the container (Up/Back still close).
                runCatching { containerFocusRequester.requestFocus() }
            }
        }
    }

    // On TV the container takes focus whenever the controls are hidden so
    // remote keys arrive here; on entry the controls are visible and focus
    // goes to Play/Pause instead (pendingControlsFocus).
    LaunchedEffect(isTv) {
        if (isTv && !controlsVisible && !episodeOverlayOpen) {
            delay(80L)
            runCatching { containerFocusRequester.requestFocus() }
        }
    }

    // When controls hide on TV, focus falls back to the container (it may
    // have been on a control that just left composition).
    LaunchedEffect(controlsVisible) {
        if (!controlsVisible) {
            pendingControlsFocus = false
            pendingSeekbarFocus = false
            seekbarFocused = false
            rowHasFocus = false
            topControlsFocused = false
            centerControlsFocused = false
            bottomControlsFocused = false
            if (isTv && settingsTab == null && !locked && errorMessage == null &&
                !episodeOverlayOpen
            ) {
                delay(60L)
                runCatching { containerFocusRequester.requestFocus() }
            }
        }
    }

    // Locked / error states have a single obvious remote target.
    LaunchedEffect(locked) {
        if (locked && isTv) {
            delay(80L)
            runCatching { unlockFocusRequester.requestFocus() }
        }
    }
    LaunchedEffect(errorMessage) {
        if (errorMessage != null && isTv) {
            delay(80L)
            runCatching { retryFocusRequester.requestFocus() }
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

    // Subtitle appearance (size/color/background from the subtitles tab);
    // lifted above the bottom bar while controls are visible.
    LaunchedEffect(
        playerView, subtitleSize, subtitleColor, subtitleBackground, controlsVisible,
        externalSubtitles.document,
    ) {
        applySubtitleStyle(
            playerView, subtitleSize, subtitleColor, subtitleBackground,
            liftAboveControls = controlsVisible,
            externalActive = externalSubtitles.document != null,
        )
    }

    BackHandler {
        when {
            settingsTab != null -> {
                settingsTab = null
                pokeControls()
            }
            episodeOverlayOpen -> closeEpisodeOverlay()
            isTv && seekbarFocused && controlsVisible -> {
                cancelScrub()
                focusControlsRow()
            }
            locked -> {
                // Stay locked; the unlock button is already on screen.
                resetHideTimer()
            }
            isTv && controlsVisible && errorMessage == null -> {
                // Remote Back first hides the controls. The key handler
                // normally consumes this; this covers focus being elsewhere.
                // Phone back still exits immediately, as before.
                controlsVisible = false
                runCatching { containerFocusRequester.requestFocus() }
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
    val qualityChip = qualityChipLabel(selectedVideo)
    val audioChip = audioChipLabel(selectedAudio)
    val subtitleChip = externalSubtitleChipLabel(
        externalSubtitles, subtitlesOffPref, selectedText,
    )

    val displayPositionMs = scrubPositionMs ?: positionMs
    val seekFraction = if (durationMs != C.TIME_UNSET && durationMs > 0) {
        (displayPositionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }
    val bufferedFraction = if (durationMs != C.TIME_UNSET && durationMs > 0) {
        (bufferedMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .semantics { contentDescription = "Video player" }
            .focusRequester(containerFocusRequester)
            .onPreviewKeyEvent { handleRemoteKey(it) }
            .focusable(),
    ) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val ratio = resizeMode.aspectRatio
            val videoModifier = if (ratio == null) {
                Modifier.fillMaxSize()
            } else {
                // Largest box of the forced ratio that fits the screen.
                val screenRatio = if (maxHeight.value > 0f) {
                    maxWidth.value / maxHeight.value
                } else {
                    ratio
                }
                if (screenRatio > ratio) {
                    Modifier.height(maxHeight).width(maxHeight * ratio)
                } else {
                    Modifier.width(maxWidth).height(maxWidth / ratio)
                }
            }
            Box(modifier = Modifier.align(Alignment.Center).then(videoModifier)) {
                AndroidView(
                    factory = { ctx ->
                        PlayerView(ctx).apply {
                            this.player = player
                            useController = false
                            keepScreenOn = true
                            // Compose owns all controls and remote keys;
                            // the view must not take DPAD focus.
                            isFocusable = false
                            isFocusableInTouchMode = false
                            descendantFocusability =
                                ViewGroup.FOCUS_BLOCK_DESCENDANTS
                            this.resizeMode = resizeMode.playerViewResizeMode()
                            subtitleView?.visibility =
                                if (externalSubtitles.document != null) {
                                    View.GONE
                                } else {
                                    View.VISIBLE
                                }
                            layoutParams = FrameLayout.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT,
                            )
                            playerView = this
                        }
                    },
                    update = { view ->
                        view.player = player
                        view.resizeMode = resizeMode.playerViewResizeMode()
                        view.subtitleView?.visibility =
                            if (externalSubtitles.document != null) {
                                View.GONE
                            } else {
                                View.VISIBLE
                            }
                        playerView = view
                    },
                    onRelease = { view -> view.player = null },
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }

        // External ASS subtitle overlay, synced to the polled position.
        ExternalSubtitleLayer(
            controller = externalSubtitles,
            positionMs = scrubPositionMs ?: positionMs,
            size = subtitleSize,
            color = subtitleColor,
            background = subtitleBackground,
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
                                settingsTab != null ||
                                    errorMessage != null ||
                                    (controlsVisible && (
                                        startY < 76.dp.toPx() ||
                                            startY > size.height - 140.dp.toPx() ||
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
                                if (!change.pressed) {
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
                    AppIcons.FastForward,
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
                    .padding(
                        horizontal = if (isTv) 30.dp else 18.dp,
                        vertical = if (isTv) 22.dp else 14.dp,
                    ),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(
                    if (skipSide < 0) AppIcons.Replay10
                    else AppIcons.Forward10,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(if (isTv) 56.dp else 36.dp),
                )
                Text(
                    text = (if (skipSide < 0) "-" else "+") + "${skipTotalSeconds}s",
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    fontSize = if (isTv) 28.sp else 16.sp,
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
                    if (onLeft) AppIcons.BrightnessMedium
                    else AppIcons.VolumeUp,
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
            enter = fadeIn(tween(durationMillis = 250)),
            exit = fadeOut(tween(durationMillis = 250)),
            modifier = Modifier
                .align(Alignment.TopStart)
                .onFocusChanged {
                    topControlsFocused = it.hasFocus
                    if (it.hasFocus) resetHideTimer()
                },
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
                    IconButton(
                        onClick = { exitPlayer() },
                        modifier = Modifier.tvFocusRing(CircleShape, scale = 1.08f),
                    ) {
                        Icon(
                            AppIcons.ArrowBack,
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
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !isTv) {
                        TextButton(
                            onClick = {
                                pokeControls()
                                runCatching {
                                    activity?.enterPictureInPictureMode(
                                        PictureInPictureParams.Builder()
                                            .setAspectRatio(Rational(16, 9))
                                            .build()
                                    )
                                }
                            },
                        ) {
                            Text("PiP", color = Color.White, fontWeight = FontWeight.Bold)
                        }
                    }
                    IconButton(
                        onClick = {
                            pokeControls()
                            locked = true
                            settingsTab = null
                        },
                        modifier = Modifier.tvFocusRing(CircleShape, scale = 1.08f),
                    ) {
                        Icon(
                            AppIcons.Lock,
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
            enter = fadeIn(tween(durationMillis = 250)),
            exit = fadeOut(tween(durationMillis = 250)),
            modifier = Modifier
                .align(Alignment.Center)
                .onFocusChanged {
                    centerControlsFocused = it.hasFocus
                    if (it.hasFocus) resetHideTimer()
                },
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
                        AppIcons.Replay10,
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
                            .focusRequester(centerPlayFocusRequester)
                            .size(72.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.45f))
                            .border(
                                width = 1.dp,
                                color = Color.White.copy(alpha = 0.25f),
                                shape = CircleShape,
                            )
                            .tvFocusRing(CircleShape, scale = 1.08f),
                    ) {
                        Icon(
                            when {
                                isEnded -> AppIcons.Replay
                                isPlaying -> AppIcons.Pause
                                else -> AppIcons.PlayArrow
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
                        AppIcons.Forward10,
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

        // Seek-bar scrub preview: target time and offset from where the
        // scrub started; OK plays from there, Back cancels.
        if (isTv && seekbarFocused && showControls) {
            val scrubTarget = scrubPositionMs
            val scrubDeltaMs = if (scrubTarget != null) {
                scrubTarget - scrubOriginMs
            } else {
                0L
            }
            Row(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 148.dp)
                    .clip(RoundedCornerShape(50))
                    .background(Color.Black.copy(alpha = 0.65f))
                    .border(
                        width = 1.dp,
                        color = TvFocusRingColor.copy(alpha = 0.7f),
                        shape = RoundedCornerShape(50),
                    )
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = formatTime(scrubTarget ?: displayPositionMs),
                    color = Color.White,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace,
                )
                if (scrubTarget != null && scrubDeltaMs != 0L) {
                    Text(
                        text = (if (scrubDeltaMs > 0) "+" else "-") +
                            formatTime(kotlin.math.abs(scrubDeltaMs)),
                        color = TvFocusRingColor,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        fontFamily = FontFamily.Monospace,
                    )
                }
                Text(
                    text = if (scrubTarget != null) {
                        "OK to play \u00B7 Back to cancel"
                    } else {
                        "Left/Right to scrub"
                    },
                    color = Color.White.copy(alpha = 0.75f),
                    fontSize = 13.sp,
                )
            }
        }

        // Bottom gradient bar: seek + times, then value chips / Next Episode.
        AnimatedVisibility(
            visible = showControls,
            enter = fadeIn(tween(durationMillis = 250)),
            exit = fadeOut(tween(durationMillis = 250)),
            modifier = Modifier
                .align(Alignment.BottomStart)
                .onFocusChanged {
                    bottomControlsFocused = it.hasFocus
                    if (it.hasFocus) resetHideTimer()
                },
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(140.dp)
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
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                        )
                        MinimalSeekBar(
                            fraction = seekFraction,
                            bufferedFraction = bufferedFraction,
                            enabled = durationMs != C.TIME_UNSET && durationMs > 0,
                            focused = seekbarFocused,
                            onScrubFraction = { fraction ->
                                if (durationMs != C.TIME_UNSET && durationMs > 0) {
                                    scrubPositionMs =
                                        (fraction * durationMs).toLong()
                                    resetHideTimer()
                                }
                            },
                            onScrubFinished = {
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
                            modifier = Modifier
                                .weight(1f)
                                .padding(horizontal = 10.dp)
                                .focusRequester(seekbarFocusRequester)
                                .onFocusChanged {
                                    seekbarFocused = it.isFocused
                                    if (it.isFocused) {
                                        resetHideTimer()
                                    } else if (isTv && remoteScrubActive) {
                                        // Focus left without OK: drop preview.
                                        cancelScrub()
                                    }
                                }
                                .focusProperties {
                                    // DPAD is intercepted in the key handler
                                    // (scrub / back to row); no spatial moves.
                                    left = FocusRequester.Cancel
                                    right = FocusRequester.Cancel
                                    up = FocusRequester.Cancel
                                    down = FocusRequester.Cancel
                                }
                                .tvFocusRing(RoundedCornerShape(50)),
                        )
                        Text(
                            text = formatTime(durationMs),
                            color = Color.White.copy(alpha = 0.85f),
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                        )
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        if (isTv && prevHandoffEpisode != null) {
                            ValueChip(
                                label = "Prev Ep",
                                focusRequester = prevEpisodeFocusRequester,
                                modifier = rowControlModifier(
                                    prevEpisodeFocusRequester,
                                    left = null,
                                    right = bottomPlayFocusRequester,
                                ),
                                icon = {
                                    Icon(
                                        AppIcons.SkipNext,
                                        contentDescription = null,
                                        tint = Color.White,
                                        modifier = Modifier
                                            .size(17.dp)
                                            .graphicsLayer(rotationZ = 180f),
                                    )
                                },
                                onClick = { playPrevEpisode() },
                            )
                        }
                        IconButton(
                            onClick = { togglePlayPause() },
                            modifier = Modifier
                                .focusRequester(bottomPlayFocusRequester)
                                .then(
                                    rowControlModifier(
                                        bottomPlayFocusRequester,
                                        left = if (isTv &&
                                            prevHandoffEpisode != null
                                        ) {
                                            prevEpisodeFocusRequester
                                        } else {
                                            null
                                        },
                                        right = if (hasNextEpisode) {
                                            nextEpisodeFocusRequester
                                        } else {
                                            qualityChipFocusRequester
                                        },
                                    )
                                )
                                .size(40.dp)
                                .clip(CircleShape)
                                .background(Color.Black.copy(alpha = 0.45f))
                                .border(
                                    width = 1.dp,
                                    color = Color.White.copy(alpha = 0.2f),
                                    shape = CircleShape,
                                )
                                .tvFocusRing(CircleShape, scale = 1.08f),
                        ) {
                            Icon(
                                when {
                                    isEnded -> AppIcons.Replay
                                    isPlaying -> AppIcons.Pause
                                    else -> AppIcons.PlayArrow
                                },
                                contentDescription = when {
                                    isEnded -> "Replay"
                                    isPlaying -> "Pause"
                                    else -> "Play"
                                },
                                tint = Color.White,
                                modifier = Modifier.size(22.dp),
                            )
                        }
                        if (hasNextEpisode) {
                            ValueChip(
                                label = "Next Ep",
                                focusRequester = nextEpisodeFocusRequester,
                                modifier = rowControlModifier(
                                    nextEpisodeFocusRequester,
                                    left = bottomPlayFocusRequester,
                                    right = qualityChipFocusRequester,
                                ),
                                icon = {
                                    Icon(
                                        AppIcons.SkipNext,
                                        contentDescription = null,
                                        tint = Color.White,
                                        modifier = Modifier.size(17.dp),
                                    )
                                },
                                onClick = { playNextEpisode() },
                            )
                        }
                        Spacer(modifier = Modifier.weight(1f))
                        ValueChip(
                            label = qualityChip,
                            focusRequester = qualityChipFocusRequester,
                            modifier = rowControlModifier(
                                qualityChipFocusRequester,
                                left = if (hasNextEpisode) {
                                    nextEpisodeFocusRequester
                                } else {
                                    bottomPlayFocusRequester
                                },
                                right = audioChipFocusRequester,
                            ),
                            icon = {
                                Icon(
                                    AppIcons.HighQuality,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(17.dp),
                                )
                            },
                            onClick = {
                                settingsReturnFocus = qualityChipFocusRequester
                                settingsTab = PlayerSettingsTab.QUALITY
                                pokeControls()
                            },
                        )
                        ValueChip(
                            label = audioChip,
                            focusRequester = audioChipFocusRequester,
                            modifier = rowControlModifier(
                                audioChipFocusRequester,
                                left = qualityChipFocusRequester,
                                right = subtitleChipFocusRequester,
                            ),
                            icon = {
                                Icon(
                                    AppIcons.Audiotrack,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(17.dp),
                                )
                            },
                            onClick = {
                                settingsReturnFocus = audioChipFocusRequester
                                settingsTab = PlayerSettingsTab.AUDIO
                                pokeControls()
                            },
                        )
                        ValueChip(
                            label = subtitleChip,
                            focusRequester = subtitleChipFocusRequester,
                            modifier = rowControlModifier(
                                subtitleChipFocusRequester,
                                left = audioChipFocusRequester,
                                right = speedChipFocusRequester,
                            ),
                            icon = {
                                Icon(
                                    AppIcons.ClosedCaption,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(17.dp),
                                )
                            },
                            onClick = {
                                settingsReturnFocus = subtitleChipFocusRequester
                                settingsTab = PlayerSettingsTab.SUBTITLES
                                pokeControls()
                            },
                        )
                        ValueChip(
                            label = formatSpeed(speed),
                            focusRequester = speedChipFocusRequester,
                            modifier = rowControlModifier(
                                speedChipFocusRequester,
                                left = subtitleChipFocusRequester,
                                right = resizeChipFocusRequester,
                            ),
                            icon = {
                                Icon(
                                    AppIcons.Speed,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(17.dp),
                                )
                            },
                            onClick = {
                                settingsReturnFocus = speedChipFocusRequester
                                settingsTab = PlayerSettingsTab.SPEED
                                pokeControls()
                            },
                        )
                        ValueChip(
                            label = resizeMode.label,
                            focusRequester = resizeChipFocusRequester,
                            modifier = rowControlModifier(
                                resizeChipFocusRequester,
                                left = speedChipFocusRequester,
                                right = settingsGearFocusRequester,
                            ),
                            icon = {
                                Icon(
                                    AppIcons.AspectRatio,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(17.dp),
                                )
                            },
                            onClick = {
                                settingsReturnFocus = resizeChipFocusRequester
                                settingsTab = PlayerSettingsTab.RESIZE
                                pokeControls()
                            },
                        )
                        IconButton(
                            onClick = {
                                settingsReturnFocus = settingsGearFocusRequester
                                settingsTab = PlayerSettingsTab.QUALITY
                                pokeControls()
                            },
                            modifier = Modifier
                                .focusRequester(settingsGearFocusRequester)
                                .then(
                                    rowControlModifier(
                                        settingsGearFocusRequester,
                                        left = resizeChipFocusRequester,
                                        right = null,
                                    )
                                )
                                .size(40.dp)
                                .clip(CircleShape)
                                .background(Color.Black.copy(alpha = 0.45f))
                                .border(
                                    width = 1.dp,
                                    color = Color.White.copy(alpha = 0.2f),
                                    shape = CircleShape,
                                )
                                .tvFocusRing(CircleShape, scale = 1.08f),
                        ) {
                            Icon(
                                AppIcons.Settings,
                                contentDescription = "Settings",
                                tint = Color.White,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                }
            }
        }

        // Episode overlay (TV, Down from the controls row): episode cards
        // along the bottom, current episode highlighted and focused first.
        AnimatedVisibility(
            visible = episodeOverlayOpen && hasEpisodeOverlay,
            enter = fadeIn(tween(durationMillis = 200)) +
                slideInVertically(tween(durationMillis = 250)) { it },
            exit = fadeOut(tween(durationMillis = 200)) +
                slideOutVertically(tween(durationMillis = 250)) { it },
            modifier = Modifier.align(Alignment.BottomStart),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                Color.Transparent,
                                Color.Black.copy(alpha = 0.92f),
                            )
                        )
                    )
                    .windowInsetsPadding(WindowInsets.displayCutout)
                    .padding(horizontal = 28.dp, vertical = 18.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "Episodes",
                        color = Color.White,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Text(
                        text = "${episodes.size} episodes",
                        color = Color.White.copy(alpha = 0.65f),
                        fontSize = 14.sp,
                    )
                }
                Spacer(modifier = Modifier.height(14.dp))
                LazyRow(
                    state = episodeListState,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    itemsIndexed(episodes) { index, ep ->
                        val isCurrent = index == currentEpisodeIndex
                        Column(
                            modifier = Modifier
                                .width(176.dp)
                                .height(104.dp)
                                .focusRequester(
                                    episodeFocusRequesters[index]
                                )
                                .onFocusChanged {
                                    if (it.isFocused) {
                                        episodeOverlayFocused = true
                                    }
                                }
                                .focusProperties {
                                    left = episodeFocusRequesters
                                        .getOrNull(index - 1)
                                        ?: FocusRequester.Cancel
                                    right = episodeFocusRequesters
                                        .getOrNull(index + 1)
                                        ?: FocusRequester.Cancel
                                    up = FocusRequester.Cancel
                                    down = FocusRequester.Cancel
                                }
                                .clip(RoundedCornerShape(14.dp))
                                .background(
                                    if (isCurrent) {
                                        TvFocusRingColor.copy(alpha = 0.22f)
                                    } else {
                                        Color.White.copy(alpha = 0.08f)
                                    }
                                )
                                .border(
                                    width = if (isCurrent) 2.dp else 1.dp,
                                    color = if (isCurrent) {
                                        TvFocusRingColor
                                    } else {
                                        Color.White.copy(alpha = 0.18f)
                                    },
                                    shape = RoundedCornerShape(14.dp),
                                )
                                .tvFocusRing(
                                    RoundedCornerShape(14.dp), scale = 1.05f
                                )
                                .clickable { playEpisode(ep) }
                                .padding(14.dp),
                        ) {
                            Text(
                                text = "S${ep.season} E${ep.number}",
                                color = if (isCurrent) {
                                    TvFocusRingColor
                                } else {
                                    Color.White
                                },
                                fontSize = 17.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = ep.title,
                                color = Color.White.copy(alpha = 0.85f),
                                fontSize = 13.sp,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (isCurrent) {
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = "Playing",
                                    color = TvFocusRingColor,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                        }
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
                    if (isTv) pendingControlsFocus = true
                },
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .windowInsetsPadding(WindowInsets.displayCutout)
                    .padding(start = 18.dp)
                    .focusRequester(unlockFocusRequester)
                    .size(52.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.45f))
                    .border(
                        width = 1.dp,
                        color = Color.White.copy(alpha = 0.25f),
                        shape = CircleShape,
                    )
                    .tvFocusRing(CircleShape, scale = 1.08f),
            ) {
                Icon(
                    AppIcons.LockOpen,
                    contentDescription = "Unlock controls",
                    tint = Color.White,
                )
            }
        }

        // Settings bottom sheet (Quality/Audio/Subtitles/Speed/Resize tabs).
        val sheetTab = settingsTab
        if (sheetTab != null && !locked && errorMessage == null) {
            PlayerSettingsSheet(
                tab = sheetTab,
                showResize = true,
                trackOptions = trackOptions,
                selectedVideo = selectedVideo,
                hasVideoOverride = hasOverride(player, C.TRACK_TYPE_VIDEO),
                hasAudioOverride = hasOverride(player, C.TRACK_TYPE_AUDIO),
                subtitlesOff = subtitlesOffPref,
                externalSubtitles = externalSubtitles.options,
                externalSelectedLang = externalSubtitles.selectedLang,
                externalLoading = externalSubtitles.loading,
                onExternalSubtitle = { option ->
                    selectExternalSubtitle(prefs, externalSubtitles, option)
                    subtitlesOffPref = false
                    subtitleLanguage = subtitleLangCode(option.lang) ?: option.lang
                    // ASS overlay is primary: silence embedded text tracks.
                    applySubtitlesOffTrack(player)
                    tracksVersion++
                    settingsTab = null
                    pokeControls()
                },
                speed = speed,
                subtitleSize = subtitleSize,
                subtitleColor = subtitleColor,
                subtitleBackground = subtitleBackground,
                resizeMode = resizeMode,
                onTabChange = { settingsTab = it },
                onDismiss = {
                    settingsTab = null
                    pokeControls()
                },
                onAuto = { applyAuto(it) },
                onTrack = { applyTrackOverride(it) },
                onSubtitlesOff = { applySubtitlesOff() },
                onSpeed = { applySpeed(it) },
                onResize = { applyResizeMode(it) },
                onSubtitleSize = { applySubtitleSize(it) },
                onSubtitleColor = { applySubtitleColor(it) },
                onSubtitleBackground = { applySubtitleBackground(it) },
            )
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
                    AppIcons.ErrorOutline,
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
                            if (isTv) pendingControlsFocus = true
                        },
                        modifier = Modifier
                            .focusRequester(retryFocusRequester)
                            .tvFocusRing(RoundedCornerShape(50), scale = 1.05f),
                    ) {
                        Text("Retry")
                    }
                    TextButton(
                        onClick = { exitPlayer() },
                        modifier = Modifier
                            .tvFocusRing(RoundedCornerShape(50), scale = 1.05f),
                    ) {
                        Text("Back", color = Color.White)
                    }
                }
            }
        }
    }
}

/**
 * Minimal seek bar shared by inline and fullscreen: a 3dp track (4dp
 * while TV-focused), a light buffered layer under the played portion, a
 * small round handle, and a 28dp touch/focus strip so it stays easy to
 * scrub. Tap or drag scrubs (preview via [onScrubFraction], commit via
 * [onScrubFinished], same contract the Material Slider had). It lives
 * inside each screen's controls AnimatedVisibility, so it hides together
 * with the controls. On TV it is focusable: fullscreen intercepts DPAD
 * in its container key handler (scrub preview / OK commit / Back
 * cancel); inline passes [onRemoteSeek] for Left/Right -/+10s.
 */
@Composable
private fun MinimalSeekBar(
    fraction: Float,
    bufferedFraction: Float,
    enabled: Boolean,
    focused: Boolean,
    onScrubFraction: (Float) -> Unit,
    onScrubFinished: () -> Unit,
    modifier: Modifier = Modifier,
    onRemoteSeek: ((Int) -> Unit)? = null,
) {
    var widthPx by remember { mutableIntStateOf(0) }
    var internalFocused by remember { mutableStateOf(false) }
    val isFocused = focused || internalFocused
    // Latest callbacks without restarting the pointer loop mid-drag.
    val currentScrub by rememberUpdatedState(onScrubFraction)
    val currentFinished by rememberUpdatedState(onScrubFinished)
    val activeColor = MaterialTheme.colorScheme.primary
    val played = fraction.coerceIn(0f, 1f)
    val buffered = bufferedFraction.coerceIn(0f, 1f)

    Box(
        modifier = modifier
            .height(28.dp)
            .onSizeChanged { widthPx = it.width }
            .onFocusChanged { internalFocused = it.isFocused }
            .onPreviewKeyEvent { event ->
                val seek = onRemoteSeek
                if (seek == null || !enabled) {
                    false
                } else if (event.type == KeyEventType.KeyDown &&
                    (event.key == Key.DirectionLeft ||
                        event.key == Key.MediaRewind)
                ) {
                    seek(-1)
                    true
                } else if (event.type == KeyEventType.KeyDown &&
                    (event.key == Key.DirectionRight ||
                        event.key == Key.MediaFastForward)
                ) {
                    seek(1)
                    true
                } else {
                    false
                }
            }
            .focusable()
            .semantics {
                progressBarRangeInfo = ProgressBarRangeInfo(played, 0f..1f)
                setProgress { target ->
                    if (!enabled) {
                        false
                    } else {
                        currentScrub(target.coerceIn(0f, 1f))
                        currentFinished()
                        true
                    }
                }
            }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                awaitPointerEventScope {
                    while (true) {
                        val downEvent = awaitPointerEvent()
                        val down = downEvent.changes
                            .firstOrNull { it.changedToDown() } ?: continue
                        down.consume()
                        fun scrubAt(x: Float) {
                            if (widthPx > 0) {
                                currentScrub(
                                    (x / widthPx.toFloat()).coerceIn(0f, 1f)
                                )
                            }
                        }
                        scrubAt(down.position.x)
                        var finished = false
                        while (!finished) {
                            val event = awaitPointerEvent()
                            val change = event.changes
                                .firstOrNull { it.id == down.id } ?: break
                            change.consume()
                            scrubAt(change.position.x)
                            if (!change.pressed) finished = true
                        }
                        currentFinished()
                    }
                }
            },
        contentAlignment = Alignment.CenterStart,
    ) {
        // Track: faint remainder, light buffered, played portion.
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(if (isFocused) 4.dp else 3.dp)
                .clip(RoundedCornerShape(50))
                .background(Color.White.copy(alpha = 0.18f)),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(buffered)
                    .background(Color.White.copy(alpha = 0.38f)),
            )
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(played)
                    .background(
                        if (enabled) activeColor
                        else activeColor.copy(alpha = 0.5f)
                    ),
            )
        }
        // Small handle centred on the played edge.
        Box(
            modifier = Modifier
                .size(if (isFocused) 14.dp else 10.dp)
                .graphicsLayer {
                    translationX = widthPx * played - size.width / 2f
                }
                .clip(CircleShape)
                .background(
                    if (enabled) Color.White
                    else Color.White.copy(alpha = 0.5f)
                ),
        )
    }
}

/**
 * Embedded 16:9 watch player for the detail page. Custom Compose controls
 * (PlayerView controller off): tap to show/hide, double-tap sides to skip
 * 10s, center play/pause, bottom Quality/Audio/CC/Speed chips opening the
 * same settings bottom sheet as fullscreen, seek bar with times and a
 * fullscreen button that hands off to [PlayerScreen]. Subtitles are
 * force-enabled (saved/Bangla/English/first) unless the user persisted Off,
 * with the same persisted size/color/background style as fullscreen. The
 * caller owns [player] (creation via [createInlineWatchPlayer], media item,
 * release); this only observes and controls it.
 */
@Composable
fun InlineWatchPlayer(
    player: ExoPlayer,
    onFullscreen: () -> Unit,
    modifier: Modifier = Modifier,
    /** Clean content title for subtitle manifest lookup. */
    subtitleTitle: String? = null,
    /** Admin-bound subtitles.json key; wins over the title-derived key. */
    subtitleKey: String? = null,
    season: Int? = null,
    episode: Int? = null,
    isMovie: Boolean = false,
    downloadId: String? = null,
) {
    val context = LocalContext.current
    val prefs = remember(context) { playerPrefs(context) }
    // Seed from the player itself: returning from fullscreen reuses the
    // same instance, so the inline UI must show its real position/state
    // on the first frame, not idle/0 with a play button flash.
    var isPlaying by remember(player) {
        mutableStateOf(runCatching { player.isPlaying }.getOrDefault(false))
    }
    var playbackState by remember(player) {
        mutableIntStateOf(
            runCatching { player.playbackState }.getOrDefault(Player.STATE_IDLE)
        )
    }
    var positionMs by remember(player) {
        mutableLongStateOf(
            runCatching { player.currentPosition.coerceAtLeast(0L) }
                .getOrDefault(0L)
        )
    }
    var durationMs by remember(player) {
        mutableLongStateOf(
            runCatching { player.duration }.getOrDefault(C.TIME_UNSET)
        )
    }
    var bufferedMs by remember(player) {
        mutableLongStateOf(
            runCatching { player.bufferedPosition.coerceAtLeast(0L) }
                .getOrDefault(0L)
        )
    }
    var scrubPositionMs by remember(player) { mutableStateOf<Long?>(null) }
    var errorMessage by remember(player) {
        mutableStateOf(runCatching { player.playerError?.message }.getOrNull())
    }
    var controlsVisible by remember(player) { mutableStateOf(true) }
    var interactionTick by remember(player) { mutableIntStateOf(0) }
    var tracksVersion by remember(player) { mutableIntStateOf(0) }
    var lastSubtitleForceKey by remember(player) { mutableStateOf<String?>(null) }
    var settingsTab by remember(player) { mutableStateOf<PlayerSettingsTab?>(null) }
    var playerView by remember(player) { mutableStateOf<PlayerView?>(null) }

    // TV remote support, same approach as fullscreen. Unlike fullscreen the
    // container does not grab focus on entry (the detail page owns DPAD
    // navigation); focus reaches it by navigating onto the player, Down
    // enters the controls and Up/Back leaves again.
    val isTv = remember(context) { context.isTvDevice() }
    val containerFocusRequester = remember { FocusRequester() }
    val centerPlayFocusRequester = remember { FocusRequester() }
    val qualityChipFocusRequester = remember { FocusRequester() }
    val audioChipFocusRequester = remember { FocusRequester() }
    val subtitleChipFocusRequester = remember { FocusRequester() }
    val speedChipFocusRequester = remember { FocusRequester() }
    var settingsReturnFocus by remember { mutableStateOf<FocusRequester?>(null) }
    var sheetWasOpen by remember { mutableStateOf(false) }
    var pendingControlsFocus by remember { mutableStateOf(false) }
    var centerControlsFocused by remember { mutableStateOf(false) }
    var bottomControlsFocused by remember { mutableStateOf(false) }
    var lastRemoteSeekAtMs by remember { mutableLongStateOf(0L) }

    fun controlsFocused(): Boolean = centerControlsFocused || bottomControlsFocused

    var widthPx by remember { mutableIntStateOf(0) }
    var heightPx by remember { mutableIntStateOf(0) }
    val density = LocalDensity.current
    val bottomZonePx = with(density) { 122.dp.toPx() }
    val centerZonePx = with(density) { 44.dp.toPx() }

    var speed by remember(player) {
        val saved = prefs.getFloat("playback_speed", 1f)
        mutableFloatStateOf(if (saved in SPEED_OPTIONS) saved else 1f)
    }
    var subtitleSize by remember(player) {
        mutableStateOf(
            loadEnumPref(prefs, "subtitle_size", SubtitleSize.entries, SubtitleSize.MEDIUM)
        )
    }
    var subtitleColor by remember(player) {
        mutableStateOf(
            loadEnumPref(prefs, "subtitle_color", SubtitleColor.entries, SubtitleColor.WHITE)
        )
    }
    var subtitleBackground by remember(player) {
        mutableStateOf(
            loadEnumPref(
                prefs, "subtitle_background",
                SubtitleBackground.entries, SubtitleBackground.NONE,
            )
        )
    }
    var subtitlesOffPref by remember(player) {
        mutableStateOf(readSubtitlesOffPref(prefs))
    }
    var subtitleLanguage by remember(player) {
        mutableStateOf(readSubtitleLanguagePref(prefs))
    }

    // External ASS subtitles for the current title/episode (manifest
    // primary, embedded stream text tracks secondary).
    val externalSubtitles = rememberExternalSubtitles(
        context = context,
        prefs = prefs,
        title = subtitleTitle?.takeIf { it.isNotBlank() }.orEmpty(),
        subtitleKey = subtitleKey,
        isMovie = isMovie,
        season = season,
        episode = episode,
        downloadId = downloadId,
    )

    fun pokeControls() {
        controlsVisible = true
        interactionTick++
    }

    fun togglePlayPause() {
        try {
            when {
                playbackState == Player.STATE_ENDED -> {
                    player.seekTo(0L)
                    player.play()
                }
                player.isPlaying -> player.pause()
                else -> player.play()
            }
        } catch (_: Exception) {
        }
        pokeControls()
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
        }
    }

    // ---- TV remote / keyboard ----

    /** DPAD Left/Right (and media rewind/fast-forward): -/+10s. Inline has
     *  no skip indicator, so the controls are shown briefly instead. */
    fun remoteSeek(side: Int, repeatCount: Int) {
        val now = SystemClock.uptimeMillis()
        if (repeatCount > 0 && now - lastRemoteSeekAtMs < 250L) return
        lastRemoteSeekAtMs = now
        seekBy(side * 10_000L)
        pokeControls()
    }

    /**
     * Remote keys for the inline player, active only while focus is on the
     * player or its controls. Focus inside the controls: DPAD moves focus
     * and Center activates, as in fullscreen. Focus on the container:
     * Center toggles, Left/Right seek, Down shows controls and focuses the
     * play button, Up is left to focus search so the user can navigate off
     * the player, and Back hides visible controls (otherwise it is left to
     * the page). The settings sheet is a separate dialog window.
     */
    fun handleRemoteKey(event: KeyEvent): Boolean {
        if (settingsTab != null || errorMessage != null) return false
        val key = event.key
        val centerKey = key == Key.DirectionCenter || key == Key.Enter ||
            key == Key.NumPadEnter || key == Key.Spacebar
        val leftKey = key == Key.DirectionLeft || key == Key.MediaRewind
        val rightKey = key == Key.DirectionRight || key == Key.MediaFastForward
        val upKey = key == Key.DirectionUp
        val downKey = key == Key.DirectionDown
        val backKey = key == Key.Back
        val playPauseKey = key == Key.MediaPlayPause
        val playKey = key == Key.MediaPlay
        val pauseKey = key == Key.MediaPause
        if (!centerKey && !leftKey && !rightKey && !upKey && !downKey &&
            !backKey && !playPauseKey && !playKey && !pauseKey
        ) {
            return false
        }
        val dpadOrCenter = centerKey || upKey || downKey ||
            key == Key.DirectionLeft || key == Key.DirectionRight
        if (controlsFocused() && controlsVisible && dpadOrCenter) return false
        if (upKey) return false // Leave the player upwards.
        if (event.type == KeyEventType.KeyUp) return !backKey
        if (event.type != KeyEventType.KeyDown) return false
        val repeatCount = event.nativeKeyEvent.repeatCount
        return when {
            backKey -> if (controlsVisible) {
                controlsVisible = false
                runCatching { containerFocusRequester.requestFocus() }
                true
            } else {
                false // The page handles Back.
            }
            centerKey || playPauseKey -> {
                if (repeatCount == 0) togglePlayPause()
                true
            }
            playKey -> {
                try {
                    player.play()
                } catch (_: Exception) {
                }
                pokeControls()
                true
            }
            pauseKey -> {
                try {
                    player.pause()
                } catch (_: Exception) {
                }
                pokeControls()
                true
            }
            leftKey -> {
                remoteSeek(-1, repeatCount)
                true
            }
            rightKey -> {
                remoteSeek(1, repeatCount)
                true
            }
            downKey -> {
                pokeControls()
                pendingControlsFocus = true
                true
            }
            else -> false
        }
    }

    fun applyTrackOverride(option: TrackOption) {
        selectTrack(player, option)
        when (option.type) {
            C.TRACK_TYPE_AUDIO -> normalizedLanguage(option.format.language)?.let {
                prefs.edit().putString(PREF_AUDIO_LANGUAGE, it).apply()
            }
            C.TRACK_TYPE_TEXT -> {
                subtitlesOffPref = false
                subtitleLanguage = normalizedLanguage(option.format.language)
                externalSubtitles.selectedLang = null
                externalSubtitles.document = null
                externalSubtitles.off = false
                writeSubtitlePrefs(prefs, off = false, language = subtitleLanguage)
            }
            else -> Unit
        }
        tracksVersion++
        settingsTab = null
        pokeControls()
    }

    fun applyAuto(type: Int) {
        applyAutoTrack(player, type)
        if (type == C.TRACK_TYPE_AUDIO) {
            prefs.edit().remove(PREF_AUDIO_LANGUAGE).apply()
        }
        tracksVersion++
        settingsTab = null
        pokeControls()
    }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                errorMessage = error.message ?: "Playback error"
                controlsVisible = true
                settingsTab = null
            }

            override fun onTracksChanged(tracks: Tracks) {
                tracksVersion++
                lastSubtitleForceKey = ensureSubtitleTrackSelected(
                    player, subtitlesOffPref || externalSubtitles.selectedLang != null,
                    subtitleLanguage, lastSubtitleForceKey,
                )
            }

            override fun onMediaItemTransition(
                mediaItem: MediaItem?,
                reason: Int,
            ) {
                // Episode switch: overrides point at the old episode's track
                // groups. Clear them; preferred languages, the subtitle Off
                // choice and the quality cap survive, and subtitles are
                // force-enabled again for the new episode.
                clearTrackOverrides(player)
                lastSubtitleForceKey = null
                tracksVersion++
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

    // Speed: a fresh player gets the persisted speed; a shared player
    // returning from fullscreen already carries the chosen speed, so
    // reflect that in the chip instead of re-applying over it.
    LaunchedEffect(player) {
        try {
            val actual = player.playbackParameters.speed
            if (actual in SPEED_OPTIONS) speed = actual
        } catch (_: Exception) {
        }
    }

    LaunchedEffect(player) {
        while (true) {
            try {
                positionMs = player.currentPosition.coerceAtLeast(0L)
                bufferedMs = player.bufferedPosition.coerceAtLeast(0L)
                durationMs = player.duration
                playbackState = player.playbackState
                isPlaying = player.isPlaying
                lastSubtitleForceKey = ensureSubtitleTrackSelected(
                    player, subtitlesOffPref || externalSubtitles.selectedLang != null,
                    subtitleLanguage, lastSubtitleForceKey,
                )
            } catch (_: Exception) {
                break
            }
            delay(150L)
        }
    }

    LaunchedEffect(
        controlsVisible, interactionTick, isPlaying, settingsTab,
        controlsFocused(),
    ) {
        // On TV, controls stay up while remote focus is inside them.
        if (controlsVisible && isPlaying && settingsTab == null &&
            !(isTv && controlsFocused())
        ) {
            delay(3_000L)
            controlsVisible = false
        }
    }

    LaunchedEffect(
        playerView, subtitleSize, subtitleColor, subtitleBackground, controlsVisible,
        externalSubtitles.document,
    ) {
        applySubtitleStyle(
            playerView, subtitleSize, subtitleColor, subtitleBackground,
            liftAboveControls = controlsVisible,
            externalActive = externalSubtitles.document != null,
        )
    }

    // DPAD Down asked for focus inside the controls: request it once the
    // controls are composed (they may have just been shown).
    LaunchedEffect(pendingControlsFocus, controlsVisible) {
        if (pendingControlsFocus && controlsVisible) {
            repeat(3) {
                delay(80L)
                val focused = runCatching {
                    centerPlayFocusRequester.requestFocus()
                    // requestFocus() returns Unit in Compose UI 1.7, so
                    // success is observed via the focus flag instead.
                    centerControlsFocused
                }.getOrDefault(false)
                if (focused) {
                    pendingControlsFocus = false
                    return@LaunchedEffect
                }
            }
            pendingControlsFocus = false
        }
    }

    LaunchedEffect(controlsVisible) {
        if (!controlsVisible) {
            pendingControlsFocus = false
            centerControlsFocused = false
            bottomControlsFocused = false
        }
    }

    // On TV, focus returns to the chip that opened the settings sheet.
    LaunchedEffect(settingsTab) {
        if (settingsTab != null) {
            sheetWasOpen = true
        } else if (sheetWasOpen) {
            sheetWasOpen = false
            if (isTv) {
                delay(80L)
                runCatching {
                    (settingsReturnFocus ?: centerPlayFocusRequester)
                        .requestFocus()
                }
            }
        }
    }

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

    val isBuffering = playbackState == Player.STATE_BUFFERING && errorMessage == null
    val isEnded = playbackState == Player.STATE_ENDED
    val displayPositionMs = scrubPositionMs ?: positionMs
    val seekFraction = if (durationMs != C.TIME_UNSET && durationMs > 0) {
        (displayPositionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }
    val bufferedFraction = if (durationMs != C.TIME_UNSET && durationMs > 0) {
        (bufferedMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }

    Box(
        modifier = modifier
            .background(Color.Black)
            .semantics { contentDescription = "Video player" }
            .focusRequester(containerFocusRequester)
            .onPreviewKeyEvent { handleRemoteKey(it) }
            .focusable()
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
                    // Compose owns all controls and remote keys; the view
                    // must not take DPAD focus.
                    isFocusable = false
                    isFocusableInTouchMode = false
                    descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
                    resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                    subtitleView?.visibility =
                        if (externalSubtitles.document != null) {
                            View.GONE
                        } else {
                            View.VISIBLE
                        }
                    layoutParams = FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT,
                    )
                    playerView = this
                }
            },
            update = { view ->
                view.player = player
                view.resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                view.subtitleView?.visibility =
                    if (externalSubtitles.document != null) {
                        View.GONE
                    } else {
                        View.VISIBLE
                    }
                playerView = view
            },
            onRelease = { view -> view.player = null },
            modifier = Modifier.fillMaxSize(),
        )

        // External ASS subtitle overlay, synced to the polled position.
        ExternalSubtitleLayer(
            controller = externalSubtitles,
            positionMs = scrubPositionMs ?: positionMs,
            size = subtitleSize,
            color = subtitleColor,
            background = subtitleBackground,
        )

        // Tap toggles controls; double-tap sides skip, center play/pause.
        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(player) {
                    fun inControlZone(offset: androidx.compose.ui.geometry.Offset): Boolean {
                        if (errorMessage != null || settingsTab != null) return true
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
                modifier = Modifier
                    .align(Alignment.Center)
                    .onFocusChanged {
                        centerControlsFocused = it.hasFocus
                        if (it.hasFocus) interactionTick++
                    },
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
                    onClick = { togglePlayPause() },
                    modifier = Modifier
                        .focusRequester(centerPlayFocusRequester)
                        .size(60.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.45f))
                        .border(
                            width = 1.dp,
                            color = Color.White.copy(alpha = 0.25f),
                            shape = CircleShape,
                        )
                        .tvFocusRing(CircleShape, scale = 1.08f),
                ) {
                    Icon(
                        when {
                            isEnded -> AppIcons.Replay
                            isPlaying -> AppIcons.Pause
                            else -> AppIcons.PlayArrow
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

        // Bottom gradient bar: Quality/Audio/CC/Speed chips, then seek +
        // times + fullscreen.
        AnimatedVisibility(
            visible = showControls,
            enter = fadeIn(tween(durationMillis = 250)),
            exit = fadeOut(tween(durationMillis = 250)),
            modifier = Modifier
                .align(Alignment.BottomStart)
                .onFocusChanged {
                    bottomControlsFocused = it.hasFocus
                    if (it.hasFocus) interactionTick++
                },
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(122.dp)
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
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        ValueChip(
                            label = qualityChipLabel(selectedVideo),
                            focusRequester = qualityChipFocusRequester,
                            icon = {
                                Icon(
                                    AppIcons.HighQuality,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(16.dp),
                                )
                            },
                            onClick = {
                                settingsReturnFocus = qualityChipFocusRequester
                                settingsTab = PlayerSettingsTab.QUALITY
                                pokeControls()
                            },
                        )
                        ValueChip(
                            label = audioChipLabel(selectedAudio),
                            focusRequester = audioChipFocusRequester,
                            icon = {
                                Icon(
                                    AppIcons.Audiotrack,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(16.dp),
                                )
                            },
                            onClick = {
                                settingsReturnFocus = audioChipFocusRequester
                                settingsTab = PlayerSettingsTab.AUDIO
                                pokeControls()
                            },
                        )
                        ValueChip(
                            label = externalSubtitleChipLabel(
                                externalSubtitles, subtitlesOffPref, selectedText,
                            ),
                            focusRequester = subtitleChipFocusRequester,
                            icon = {
                                Icon(
                                    AppIcons.ClosedCaption,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(16.dp),
                                )
                            },
                            onClick = {
                                settingsReturnFocus = subtitleChipFocusRequester
                                settingsTab = PlayerSettingsTab.SUBTITLES
                                pokeControls()
                            },
                        )
                        ValueChip(
                            label = formatSpeed(speed),
                            focusRequester = speedChipFocusRequester,
                            icon = {
                                Icon(
                                    AppIcons.Speed,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(16.dp),
                                )
                            },
                            onClick = {
                                settingsReturnFocus = speedChipFocusRequester
                                settingsTab = PlayerSettingsTab.SPEED
                                pokeControls()
                            },
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = formatTime(displayPositionMs),
                            color = Color.White,
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                        )
                        MinimalSeekBar(
                            fraction = seekFraction,
                            bufferedFraction = bufferedFraction,
                            enabled = durationMs != C.TIME_UNSET && durationMs > 0,
                            focused = false,
                            onScrubFraction = { fraction ->
                                if (durationMs != C.TIME_UNSET && durationMs > 0) {
                                    scrubPositionMs = (fraction * durationMs).toLong()
                                    interactionTick++
                                }
                            },
                            onScrubFinished = {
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
                            // TV: Left/Right on the focused bar seeks
                            // -/+10s, as the old Slider's key handling did.
                            onRemoteSeek = { side -> remoteSeek(side, 0) },
                            modifier = Modifier
                                .weight(1f)
                                .padding(horizontal = 8.dp)
                                .tvFocusRing(RoundedCornerShape(50)),
                        )
                        Text(
                            text = formatTime(durationMs),
                            color = Color.White.copy(alpha = 0.85f),
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                        )
                        IconButton(
                            onClick = onFullscreen,
                            modifier = Modifier
                                .tvFocusRing(CircleShape, scale = 1.08f),
                        ) {
                            Icon(
                                AppIcons.Fullscreen,
                                contentDescription = "Fullscreen",
                                tint = Color.White,
                            )
                        }
                    }
                }
            }
        }

        // Same settings bottom sheet as fullscreen (no Resize inline: the
        // detail layout owns the 16:9 frame).
        val sheetTab = settingsTab
        if (sheetTab != null && errorMessage == null) {
            PlayerSettingsSheet(
                tab = sheetTab,
                showResize = false,
                trackOptions = trackOptions,
                selectedVideo = selectedVideo,
                hasVideoOverride = hasOverride(player, C.TRACK_TYPE_VIDEO),
                hasAudioOverride = hasOverride(player, C.TRACK_TYPE_AUDIO),
                subtitlesOff = subtitlesOffPref,
                externalSubtitles = externalSubtitles.options,
                externalSelectedLang = externalSubtitles.selectedLang,
                externalLoading = externalSubtitles.loading,
                onExternalSubtitle = { option ->
                    selectExternalSubtitle(prefs, externalSubtitles, option)
                    subtitlesOffPref = false
                    subtitleLanguage = subtitleLangCode(option.lang) ?: option.lang
                    // ASS overlay is primary: silence embedded text tracks.
                    applySubtitlesOffTrack(player)
                    tracksVersion++
                    settingsTab = null
                    pokeControls()
                },
                speed = speed,
                subtitleSize = subtitleSize,
                subtitleColor = subtitleColor,
                subtitleBackground = subtitleBackground,
                resizeMode = ResizeModeOption.FIT,
                onTabChange = { settingsTab = it },
                onDismiss = {
                    settingsTab = null
                    pokeControls()
                },
                onAuto = { applyAuto(it) },
                onTrack = { applyTrackOverride(it) },
                onSubtitlesOff = {
                    applySubtitlesOffTrack(player)
                    subtitlesOffPref = true
                    markExternalSubtitlesOff(prefs, externalSubtitles)
                    tracksVersion++
                    settingsTab = null
                    pokeControls()
                },
                onSpeed = { option ->
                    speed = option
                    try {
                        player.setPlaybackSpeed(option)
                    } catch (_: Exception) {
                    }
                    prefs.edit().putFloat("playback_speed", option).apply()
                    settingsTab = null
                    pokeControls()
                },
                onResize = { },
                onSubtitleSize = { option ->
                    subtitleSize = option
                    prefs.edit().putString("subtitle_size", option.name).apply()
                    interactionTick++
                },
                onSubtitleColor = { option ->
                    subtitleColor = option
                    prefs.edit().putString("subtitle_color", option.name).apply()
                    interactionTick++
                },
                onSubtitleBackground = { option ->
                    subtitleBackground = option
                    prefs.edit()
                        .putString("subtitle_background", option.name).apply()
                    interactionTick++
                },
            )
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
                        },
                        modifier = Modifier
                            .tvFocusRing(RoundedCornerShape(50), scale = 1.05f),
                    ) {
                        Text("Retry")
                    }
                    TextButton(
                        onClick = onFullscreen,
                        modifier = Modifier
                            .tvFocusRing(RoundedCornerShape(50), scale = 1.05f),
                    ) {
                        Text("Fullscreen", color = Color.White)
                    }
                }
            }
        }
    }
}

/**
 * Shared player settings bottom sheet with Quality / Audio / Subtitles /
 * Speed (/ Resize in fullscreen) tabs and checkmark lists. Selecting a
 * track, speed or resize mode is handled by the caller (which closes the
 * sheet); subtitle style rows keep it open so they can be combined.
 */
@Composable
private fun PlayerSettingsSheet(
    tab: PlayerSettingsTab,
    showResize: Boolean,
    trackOptions: List<TrackOption>,
    selectedVideo: Format?,
    hasVideoOverride: Boolean,
    hasAudioOverride: Boolean,
    subtitlesOff: Boolean,
    externalSubtitles: List<ExternalSubtitle> = emptyList(),
    externalSelectedLang: String? = null,
    externalLoading: Boolean = false,
    onExternalSubtitle: (ExternalSubtitle) -> Unit = {},
    speed: Float,
    subtitleSize: SubtitleSize,
    subtitleColor: SubtitleColor,
    subtitleBackground: SubtitleBackground,
    resizeMode: ResizeModeOption,
    onTabChange: (PlayerSettingsTab) -> Unit,
    onDismiss: () -> Unit,
    onAuto: (Int) -> Unit,
    onTrack: (TrackOption) -> Unit,
    onSubtitlesOff: () -> Unit,
    onSpeed: (Float) -> Unit,
    onResize: (ResizeModeOption) -> Unit,
    onSubtitleSize: (SubtitleSize) -> Unit,
    onSubtitleColor: (SubtitleColor) -> Unit,
    onSubtitleBackground: (SubtitleBackground) -> Unit,
) {
    val tabs = if (showResize) {
        PlayerSettingsTab.entries
    } else {
        PlayerSettingsTab.entries.filter { it != PlayerSettingsTab.RESIZE }
    }
    // On TV, initial focus lands on the selected tab so Left/Right switches
    // tabs and Down moves into the rows. Touch opening on phone is
    // unaffected (no focus request, no ring).
    val context = LocalContext.current
    val isTv = remember(context) { context.isTvDevice() }
    val selectedTabFocusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        if (isTv) {
            delay(100L)
            runCatching { selectedTabFocusRequester.requestFocus() }
        }
    }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = Color(0xFF141418),
        contentColor = Color.White,
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(start = 20.dp, end = 8.dp),
            ) {
                Text(
                    text = "Settings",
                    color = Color.White,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.tvFocusRing(CircleShape, scale = 1.08f),
                ) {
                    Icon(
                        AppIcons.Close,
                        contentDescription = "Close settings",
                        tint = Color.White,
                    )
                }
            }
            ScrollableTabRow(
                selectedTabIndex = tabs.indexOf(tab).coerceAtLeast(0),
                containerColor = Color.Transparent,
                contentColor = Color.White,
                edgePadding = 12.dp,
            ) {
                tabs.forEach { entry ->
                    Tab(
                        selected = entry == tab,
                        onClick = { onTabChange(entry) },
                        modifier = Modifier
                            .tvFocusRing(RoundedCornerShape(10.dp))
                            .then(
                                if (entry == tab) {
                                    Modifier.focusRequester(
                                        selectedTabFocusRequester
                                    )
                                } else {
                                    Modifier
                                }
                            ),
                        text = { Text(entry.label) },
                        selectedContentColor = MaterialTheme.colorScheme.secondary,
                        unselectedContentColor = Color.White.copy(alpha = 0.7f),
                    )
                }
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 300.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            ) {
                when (tab) {
                    PlayerSettingsTab.QUALITY -> {
                        val options = trackOptions.filter {
                            it.type == C.TRACK_TYPE_VIDEO
                        }
                        if (options.isEmpty()) {
                            MenuEmptyText(
                                "No quality options yet. Wait for the video to load."
                            )
                        } else {
                            MenuRow(
                                label = "Auto",
                                sublabel = selectedVideo
                                    ?.takeIf { it.height > 0 }
                                    ?.let { "Now playing ${it.height}p" },
                                selected = !hasVideoOverride,
                                onClick = { onAuto(C.TRACK_TYPE_VIDEO) },
                            )
                            options.forEach { option ->
                                MenuRow(
                                    label = trackLabel(option),
                                    sublabel = trackSublabel(option),
                                    selected = option.selected,
                                    onClick = { onTrack(option) },
                                )
                            }
                        }
                    }
                    PlayerSettingsTab.AUDIO -> {
                        val options = trackOptions.filter {
                            it.type == C.TRACK_TYPE_AUDIO
                        }
                        if (options.isEmpty()) {
                            MenuEmptyText("No audio tracks in this video.")
                        } else {
                            MenuRow(
                                label = "Auto",
                                sublabel = null,
                                selected = !hasAudioOverride,
                                onClick = { onAuto(C.TRACK_TYPE_AUDIO) },
                            )
                            options.forEach { option ->
                                MenuRow(
                                    label = trackLabel(option),
                                    sublabel = trackSublabel(option),
                                    selected = option.selected,
                                    onClick = { onTrack(option) },
                                )
                            }
                        }
                    }
                    PlayerSettingsTab.SUBTITLES -> {
                        val options = trackOptions.filter {
                            it.type == C.TRACK_TYPE_TEXT
                        }
                        if (externalSubtitles.isEmpty() && options.isEmpty()) {
                            MenuEmptyText(
                                if (externalLoading) {
                                    "Loading subtitles…"
                                } else {
                                    "No subtitles"
                                }
                            )
                        } else {
                            MenuRow(
                                label = "Off",
                                sublabel = null,
                                selected = subtitlesOff,
                                onClick = onSubtitlesOff,
                            )
                            // Manifest / saved ASS subtitles first (primary).
                            externalSubtitles.forEach { option ->
                                MenuRow(
                                    label = subtitleLangDisplayName(option.lang),
                                    sublabel = subtitleLangAbbrev(option.lang),
                                    selected = !subtitlesOff &&
                                        option.lang == externalSelectedLang,
                                    onClick = { onExternalSubtitle(option) },
                                )
                            }
                            // Embedded stream text tracks stay secondary.
                            options.forEach { option ->
                                MenuRow(
                                    label = trackLabel(option),
                                    sublabel = trackSublabel(option),
                                    selected = option.selected && !subtitlesOff &&
                                        externalSelectedLang == null,
                                    onClick = { onTrack(option) },
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        HorizontalDivider(color = Color.White.copy(alpha = 0.15f))
                        MenuSectionLabel("Text size")
                        SubtitleSize.entries.forEach { option ->
                            MenuRow(
                                label = option.label,
                                sublabel = null,
                                selected = option == subtitleSize,
                                onClick = { onSubtitleSize(option) },
                            )
                        }
                        MenuSectionLabel("Text color")
                        SubtitleColor.entries.forEach { option ->
                            MenuRow(
                                label = option.label,
                                sublabel = null,
                                selected = option == subtitleColor,
                                onClick = { onSubtitleColor(option) },
                            )
                        }
                        MenuSectionLabel("Background")
                        SubtitleBackground.entries.forEach { option ->
                            MenuRow(
                                label = option.label,
                                sublabel = when (option) {
                                    SubtitleBackground.NONE -> "Outline only"
                                    SubtitleBackground.SHADOW -> "Drop shadow"
                                    SubtitleBackground.BOX -> "Dark box behind text"
                                },
                                selected = option == subtitleBackground,
                                onClick = { onSubtitleBackground(option) },
                            )
                        }
                    }
                    PlayerSettingsTab.SPEED -> {
                        SPEED_OPTIONS.forEach { option ->
                            MenuRow(
                                label = formatSpeed(option),
                                sublabel = if (option == 1f) "Normal" else null,
                                selected = option == speed,
                                onClick = { onSpeed(option) },
                            )
                        }
                    }
                    PlayerSettingsTab.RESIZE -> {
                        ResizeModeOption.entries.forEach { option ->
                            MenuRow(
                                label = option.label,
                                sublabel = option.sublabel,
                                selected = option == resizeMode,
                                onClick = { onResize(option) },
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }
}

@Composable
private fun MenuSectionLabel(text: String) {
    Text(
        text = text,
        color = Color.White,
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(start = 10.dp, top = 14.dp, bottom = 4.dp),
    )
}

// ---- TV remote support ----

/** Teal focus ring color for DPAD navigation (brand accent). */
private val TvFocusRingColor = Color(0xFF00C2CB)

/** True on Android TV / Google TV (leanback), false on phone/tablet. */
private fun Context.isTvDevice(): Boolean {
    val uiModeManager =
        getSystemService(Context.UI_MODE_SERVICE) as? UiModeManager
    return uiModeManager?.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION
}

/**
 * Visible teal ring (and optional slight scale) while this control has
 * DPAD/keyboard focus. Touch never moves Compose focus, so the phone UI is
 * unchanged.
 */
@Composable
private fun Modifier.tvFocusRing(shape: Shape, scale: Float = 1f): Modifier {
    var focused by remember { mutableStateOf(false) }
    return this
        .onFocusChanged { focused = it.hasFocus }
        .then(
            if (focused && scale != 1f) {
                Modifier.graphicsLayer(scaleX = scale, scaleY = scale)
            } else {
                Modifier
            }
        )
        .then(
            if (focused) {
                Modifier
                    .background(TvFocusRingColor.copy(alpha = 0.22f), shape)
                    .border(2.dp, TvFocusRingColor, shape)
            } else {
                Modifier
            }
        )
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
            .background(Color.Black.copy(alpha = 0.35f))
            .tvFocusRing(CircleShape, scale = 1.08f),
    ) {
        content()
    }
}

@Composable
private fun ValueChip(
    label: String,
    icon: @Composable () -> Unit,
    onClick: () -> Unit,
    focusRequester: FocusRequester? = null,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = Modifier
            .then(modifier)
            .then(
                if (focusRequester != null) {
                    Modifier.focusRequester(focusRequester)
                } else {
                    Modifier
                }
            )
            .clip(RoundedCornerShape(50))
            .background(Color.Black.copy(alpha = 0.45f))
            .border(
                width = 1.dp,
                color = Color.White.copy(alpha = 0.2f),
                shape = RoundedCornerShape(50),
            )
            .tvFocusRing(RoundedCornerShape(50), scale = 1.05f)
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
    var focused by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(
                if (focused) {
                    TvFocusRingColor.copy(alpha = 0.18f)
                } else {
                    Color.Transparent
                }
            )
            .then(
                if (focused) {
                    Modifier.border(2.dp, TvFocusRingColor, RoundedCornerShape(10.dp))
                } else {
                    Modifier
                }
            )
            .onFocusChanged { focused = it.hasFocus }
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
                AppIcons.Check,
                contentDescription = "Selected",
                tint = MaterialTheme.colorScheme.secondary,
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

// ---- external ASS subtitles (manifest / downloaded files) ----

/**
 * State for external ASS subtitles, shared by the inline and fullscreen
 * players. [options] come from the subtitle manifest (or, for downloads,
 * saved .ass files); [document] is the parsed selection rendered by
 * [AssSubtitleOverlay]. Off and the chosen language persist in prefs
 * (subtitle_off / subtitle_lang, mirrored to the legacy subtitles_off /
 * subtitle_language keys the embedded-track logic already used).
 */
internal class ExternalSubtitleController(initialOff: Boolean) {
    var options by mutableStateOf<List<ExternalSubtitle>>(emptyList())
    var loading by mutableStateOf(false)
    var selectedLang by mutableStateOf<String?>(null)
    var document by mutableStateOf<AssDocument?>(null)
    var off by mutableStateOf(initialOff)
    /** Lookup key already resolved; a cached controller skips refetching. */
    var loadedKey: String? = null
    /** Language [document] was parsed for. */
    var documentLang: String? = null
}

private fun readSubtitlesOffPref(prefs: SharedPreferences): Boolean =
    prefs.getBoolean(PREF_SUBTITLE_OFF, prefs.getBoolean(PREF_SUBTITLES_OFF, false))

private fun readSubtitleLanguagePref(prefs: SharedPreferences): String? =
    (prefs.getString(PREF_SUBTITLE_LANGUAGE, null)
        ?: prefs.getString(PREF_SUBTITLE_LANG, null))
        ?.let { subtitleLangCode(it) ?: normalizedLanguage(it) }

private fun writeSubtitlePrefs(
    prefs: SharedPreferences,
    off: Boolean,
    language: String?,
) {
    prefs.edit()
        .putBoolean(PREF_SUBTITLE_OFF, off)
        .putBoolean(PREF_SUBTITLES_OFF, off)
        .putString(PREF_SUBTITLE_LANG, language)
        .putString(PREF_SUBTITLE_LANGUAGE, language)
        .apply()
}

private fun selectExternalSubtitle(
    prefs: SharedPreferences,
    controller: ExternalSubtitleController,
    option: ExternalSubtitle,
) {
    controller.off = false
    controller.selectedLang = option.lang
    writeSubtitlePrefs(
        prefs, off = false,
        language = subtitleLangCode(option.lang) ?: option.lang,
    )
}

private fun markExternalSubtitlesOff(
    prefs: SharedPreferences,
    controller: ExternalSubtitleController,
) {
    controller.off = true
    controller.selectedLang = null
    controller.document = null
    writeSubtitlePrefs(prefs, off = true, language = readSubtitleLanguagePref(prefs))
}

/**
 * Looks up external subtitles for [title]/[season]/[episode] and keeps the
 * parsed document for the selected language in sync. For [downloadId],
 * saved files under filesDir/subtitles/{downloadId}/ (language = filename
 * without extension) are listed first and the manifest is only a fallback.
 * Unless Off was persisted, a language is auto-selected: saved preference,
 * then Bangla, then English, then the first option.
 */
@Composable
private fun rememberExternalSubtitles(
    context: Context,
    prefs: SharedPreferences,
    title: String,
    subtitleKey: String? = null,
    isMovie: Boolean,
    season: Int?,
    episode: Int?,
    downloadId: String?,
): ExternalSubtitleController {
    // A bound key alone is enough identity to look up, even with no title.
    val boundKey = subtitleKey?.trim().orEmpty()
    val hasIdentity = title.isNotBlank() || boundKey.isNotEmpty()
    // Online controllers are cached in SharedPlayerHolder so the parsed
    // ASS document and language/Off choice survive inline <-> fullscreen
    // with no refetch/flicker. Downloads keep a per-composition controller.
    // The bound key is part of the identity: binding/unbinding a title in
    // admin must not serve the previous lookup from cache.
    val cacheKey = if (downloadId == null) {
        "$title|$boundKey|$isMovie|$season|$episode"
    } else {
        null
    }
    val controller = remember(cacheKey, downloadId) {
        if (cacheKey != null) {
            SharedPlayerHolder.subtitleController(
                cacheKey, readSubtitlesOffPref(prefs)
            )
        } else {
            ExternalSubtitleController(initialOff = readSubtitlesOffPref(prefs))
        }
    }

    LaunchedEffect(title, boundKey, isMovie, season, episode, downloadId) {
        // Already resolved for this title/episode (returning from
        // fullscreen or back to a previous episode): keep the document
        // and selection exactly as they are.
        if (cacheKey != null && controller.loadedKey == cacheKey) {
            // The persisted Off choice may have changed elsewhere (e.g.
            // the download player) since this controller was cached.
            val prefOff = readSubtitlesOffPref(prefs)
            if (controller.off == prefOff) return@LaunchedEffect
            controller.off = prefOff
            if (prefOff) {
                controller.selectedLang = null
                controller.document = null
                controller.documentLang = null
                return@LaunchedEffect
            }
            // Turned back on elsewhere: fall through and re-resolve.
            controller.loadedKey = null
        }
        // Never show the previous episode's subtitles on the new one.
        controller.document = null
        controller.documentLang = null
        controller.selectedLang = null
        controller.loading = true
        val offline = if (downloadId != null) {
            withContext(Dispatchers.IO) { offlineSubtitles(context, downloadId) }
        } else {
            emptyList()
        }
        val found = when {
            offline.isNotEmpty() -> offline
            !hasIdentity -> emptyList()
            // A series episode must be known before the manifest can match.
            !isMovie && episode == null -> emptyList()
            else -> runCatching {
                withContext(Dispatchers.IO) {
                    SubtitleManifest.lookup(
                        title, isMovie, season ?: 1, episode ?: 1,
                        subtitleKey = boundKey,
                    )
                }
            }.getOrDefault(emptyList())
        }
        controller.options = found
        // Only a lookup that actually ran counts as loaded; an unknown
        // episode/title retry must still fetch once identity is known.
        if (hasIdentity && (isMovie || episode != null)) {
            controller.loadedKey = cacheKey
        }
        controller.loading = false
        controller.selectedLang = if (controller.off || found.isEmpty()) {
            null
        } else {
            val preferred = readSubtitleLanguagePref(prefs)
            (found.firstOrNull { subtitleLangCode(it.lang) == preferred }
                ?: found.firstOrNull { subtitleLangCode(it.lang) == "bn" }
                ?: found.firstOrNull { subtitleLangCode(it.lang) == "en" }
                ?: found.first()).lang
        }
    }

    // Fetch + parse the selected .ass (cached on disk for online files).
    LaunchedEffect(
        title, boundKey, isMovie, season, episode, downloadId,
        controller.selectedLang, controller.options,
    ) {
        val option = controller.options.firstOrNull {
            it.lang == controller.selectedLang
        }
        if (option == null) {
            controller.document = null
            controller.documentLang = null
            return@LaunchedEffect
        }
        // Cached controller already holds this language's document.
        if (controller.document != null &&
            controller.documentLang == option.lang
        ) {
            return@LaunchedEffect
        }
        val parsed = runCatching {
            val text = withContext(Dispatchers.IO) {
                loadAssText(context, option.url)
            }
            withContext(Dispatchers.Default) { AssParser.parse(text) }
        }.getOrNull()
        if (controller.selectedLang == option.lang) {
            controller.document = parsed
            controller.documentLang = if (parsed != null) option.lang else null
            if (parsed == null) {
                // Fetch/parse failed: fall back to embedded tracks.
                controller.selectedLang = null
            }
        }
    }

    return controller
}

/** Saved subtitles for a download: filesDir/subtitles/{downloadId}/<lang>.ass. */
private fun offlineSubtitles(
    context: Context,
    downloadId: String,
): List<ExternalSubtitle> {
    val dir = File(File(context.filesDir, "subtitles"), downloadId)
    val files = dir.listFiles { file ->
        file.isFile && file.extension.equals("ass", ignoreCase = true)
    } ?: return emptyList()
    return files
        .sortedBy { it.nameWithoutExtension.lowercase(Locale.US) }
        .map { ExternalSubtitle(it.nameWithoutExtension, it.absolutePath) }
}

private val subtitleHttpClient: OkHttpClient = OkHttpClient.Builder()
    .connectTimeout(15, java.util.concurrent.TimeUnit.SECONDS)
    .readTimeout(20, java.util.concurrent.TimeUnit.SECONDS)
    .build()

/**
 * Reads .ass text from a local path / file:// URL, or downloads it over
 * HTTP with a disk cache (filesDir/subtitle_cache) so replays and the
 * inline <-> fullscreen switch do not refetch.
 */
private fun loadAssText(context: Context, url: String): String {
    if (!url.startsWith("http://", ignoreCase = true) &&
        !url.startsWith("https://", ignoreCase = true)
    ) {
        return File(url.removePrefix("file://")).readText()
    }
    val digest = MessageDigest.getInstance("SHA-256")
        .digest(url.toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it) }
    val cacheFile = File(
        File(context.filesDir, "subtitle_cache").apply { mkdirs() },
        "$digest.ass",
    )
    if (cacheFile.isFile && cacheFile.length() > 0L) {
        return cacheFile.readText()
    }
    val request = Request.Builder().url(url).build()
    val text = subtitleHttpClient.newCall(request).execute().use { response ->
        if (!response.isSuccessful) {
            error("Subtitle download failed: HTTP ${response.code}")
        }
        response.body?.string() ?: error("Empty subtitle response")
    }
    runCatching { cacheFile.writeText(text) }
    return text
}

/** Renders the selected ASS document over the video, if any. */
@Composable
private fun ExternalSubtitleLayer(
    controller: ExternalSubtitleController,
    positionMs: Long,
    size: SubtitleSize,
    color: SubtitleColor,
    background: SubtitleBackground,
) {
    val document = controller.document ?: return
    if (controller.off) return
    AssSubtitleOverlay(
        document = document,
        positionMs = positionMs,
        sizeMultiplier = size.fraction / SubtitleSize.MEDIUM.fraction,
        colorOverride = Color(color.argb),
        backgroundEnabled = background != SubtitleBackground.NONE,
        modifier = Modifier.fillMaxSize(),
    )
}

private fun externalSubtitleChipLabel(
    controller: ExternalSubtitleController,
    subtitlesOff: Boolean,
    selectedText: Format?,
): String = when {
    subtitlesOff || controller.off -> "CC Off"
    controller.selectedLang != null ->
        "CC " + subtitleLangAbbrev(controller.selectedLang!!)
    else -> subtitleChipLabel(subtitlesOff = false, selected = selectedText)
}

/** "English"/"eng"/"en" -> "en"; null when the language is unrecognized. */
private fun subtitleLangCode(lang: String?): String? {
    val cleaned = lang?.trim()?.lowercase(Locale.US) ?: return null
    if (cleaned.isEmpty()) return null
    return when (cleaned) {
        "english" -> "en"
        "bangla", "bengali" -> "bn"
        "hindi" -> "hi"
        "urdu" -> "ur"
        "arabic" -> "ar"
        "tamil" -> "ta"
        "telugu" -> "te"
        "malayalam" -> "ml"
        "kannada" -> "kn"
        "marathi" -> "mr"
        "spanish" -> "es"
        "french" -> "fr"
        "german" -> "de"
        "japanese" -> "ja"
        "korean" -> "ko"
        "chinese" -> "zh"
        "indonesian" -> "id"
        "malay" -> "ms"
        "thai" -> "th"
        "vietnamese" -> "vi"
        "portuguese" -> "pt"
        "russian" -> "ru"
        // Codes only ("en", "eng", "bn-BD"); unknown words are not codes.
        else -> if (cleaned.length <= 3 || '-' in cleaned || '_' in cleaned) {
            normalizedLanguage(cleaned)
        } else {
            null
        }
    }
}

/** "en" -> "EN", "Bangla" -> "BN", unknown -> first two letters uppercased. */
private fun subtitleLangAbbrev(lang: String): String =
    subtitleLangCode(lang)?.uppercase(Locale.US)
        ?: lang.trim().take(2).uppercase(Locale.US)

/** "en" -> "English"; a full name passes through capitalized. */
private fun subtitleLangDisplayName(lang: String): String {
    val code = subtitleLangCode(lang)
    if (code != null) {
        languageName(code)?.let { return it }
    }
    return lang.trim().replaceFirstChar { it.titlecase(Locale.ENGLISH) }
}

private val EPISODE_SUFFIX_REGEX = Regex("""\s+S(\d{1,2})\s+E(\d{1,3})\s*$""")

private fun stripEpisodeSuffix(title: String): String =
    title.replace(EPISODE_SUFFIX_REGEX, "").trim()

private fun parseEpisodeSuffix(title: String): Pair<Int, Int>? =
    EPISODE_SUFFIX_REGEX.find(title)?.let { match ->
        val season = match.groupValues[1].toIntOrNull() ?: return null
        val episode = match.groupValues[2].toIntOrNull() ?: return null
        season to episode
    }

// ---- player construction ----

/** Inline player with the same subtitle/track defaults as fullscreen. */
fun createInlineWatchPlayer(context: Context): ExoPlayer {
    // Application context: the shared instance outlives individual
    // screens and must never retain an Activity.
    val appContext = context.applicationContext
    val prefs = playerPrefs(appContext)
    val trackSelector = DefaultTrackSelector(appContext).apply {
        setParameters(buildUponParameters().configureClypzoTrackSelection(prefs))
    }
    val savedSpeed = prefs.getFloat("playback_speed", 1f)
    return ExoPlayer.Builder(appContext)
        .setTrackSelector(trackSelector)
        .build()
        .apply {
            setPlaybackSpeed(if (savedSpeed in SPEED_OPTIONS) savedSpeed else 1f)
        }
}

private fun buildPlayer(
    context: Context,
    trackSelector: DefaultTrackSelector,
    m3u8Url: String,
    downloadId: String?,
    startPositionMs: Long,
    startPlaying: Boolean,
    speed: Float,
): ExoPlayer {
    return ExoPlayer.Builder(context.applicationContext)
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


private fun playerPrefs(context: Context): SharedPreferences =
    context.getSharedPreferences("clypzo_player", Context.MODE_PRIVATE)

private fun <T : Enum<T>> loadEnumPref(
    prefs: SharedPreferences,
    key: String,
    entries: List<T>,
    fallback: T,
): T = entries.firstOrNull { it.name == prefs.getString(key, fallback.name) } ?: fallback

/** Saved subtitle language first, then Bangla, then English. */
private fun preferredTextLanguages(savedLanguage: String?): Array<String> =
    listOfNotNull(savedLanguage, "bn", "en").distinct().toTypedArray()

/**
 * Initial track-selection parameters shared by the inline and fullscreen
 * players (online and downloaded playback alike).
 *
 * This is the core subtitle fix: a bare [DefaultTrackSelector] has no
 * preferred text language, so for HLS subtitle renditions that are not
 * marked DEFAULT it selects no text track at all and nothing renders.
 * Here text is enabled (unless the user persisted Off), undetermined
 * languages are allowed, and saved/Bangla/English are preferred by
 * language. (Media3 1.4.1 has no `setSelectTextByDefault` /
 * `setPreferredTextLabels`; label-based Bangla/English ranking happens in
 * [ensureSubtitleTrackSelected], which force-selects a track if the
 * selector still picks none.)
 */
private fun <T : TrackSelectionParameters.Builder> T.configureClypzoTrackSelection(
    prefs: SharedPreferences,
): T {
    val subtitlesOff = prefs.getBoolean(PREF_SUBTITLES_OFF, false)
    val savedTextLanguage = prefs.getString(PREF_SUBTITLE_LANGUAGE, null)
        ?.let { normalizedLanguage(it) }
    setTrackTypeDisabled(C.TRACK_TYPE_TEXT, subtitlesOff)
    setSelectUndeterminedTextLanguage(true)
    setPreferredTextLanguages(*preferredTextLanguages(savedTextLanguage))
    prefs.getString(PREF_AUDIO_LANGUAGE, null)
        ?.let { normalizedLanguage(it) }
        ?.let { setPreferredAudioLanguage(it) }
    return this
}

/** Applies an explicit track choice as an override on [player]. */
private fun selectTrack(player: ExoPlayer, option: TrackOption) {
    try {
        val builder = player.trackSelectionParameters.buildUpon()
        builder.setTrackTypeDisabled(option.type, false)
        builder.setOverrideForType(
            TrackSelectionOverride(option.group.mediaTrackGroup, option.indexInGroup)
        )
        when (option.type) {
            C.TRACK_TYPE_VIDEO -> {
                if (option.format.width > 0 && option.format.height > 0) {
                    builder.setMaxVideoSize(option.format.width, option.format.height)
                }
            }
            C.TRACK_TYPE_AUDIO ->
                normalizedLanguage(option.format.language)?.let {
                    builder.setPreferredAudioLanguage(it)
                }
            C.TRACK_TYPE_TEXT -> {
                builder.setSelectUndeterminedTextLanguage(true)
                builder.setPreferredTextLanguages(
                    *preferredTextLanguages(normalizedLanguage(option.format.language))
                )
            }
        }
        player.setTrackSelectionParameters(builder.build())
    } catch (_: Exception) {
        // Track vanished between listing and tapping; ignore.
    }
}

/** Back to automatic selection for [type] (quality/audio). */
private fun applyAutoTrack(player: ExoPlayer, type: Int) {
    try {
        val builder = player.trackSelectionParameters.buildUpon()
        builder.clearOverridesOfType(type)
        builder.setTrackTypeDisabled(type, false)
        when (type) {
            C.TRACK_TYPE_VIDEO -> builder.clearVideoSizeConstraints()
            C.TRACK_TYPE_AUDIO -> builder.setPreferredAudioLanguage(null)
            C.TRACK_TYPE_TEXT ->
                builder.setSelectUndeterminedTextLanguage(true)
        }
        player.setTrackSelectionParameters(builder.build())
    } catch (_: Exception) {
    }
}

/** User picked subtitles Off: disable the whole text track type. */
private fun applySubtitlesOffTrack(player: ExoPlayer) {
    try {
        val builder = player.trackSelectionParameters.buildUpon()
        builder.clearOverridesOfType(C.TRACK_TYPE_TEXT)
        builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
        player.setTrackSelectionParameters(builder.build())
    } catch (_: Exception) {
    }
}

/**
 * Drops per-episode overrides (they reference the old episode's track
 * groups) while keeping preferred languages, the subtitle Off choice and
 * the quality size cap.
 */
private fun clearTrackOverrides(player: ExoPlayer) {
    try {
        val builder = player.trackSelectionParameters.buildUpon()
        builder.clearOverridesOfType(C.TRACK_TYPE_VIDEO)
        builder.clearOverridesOfType(C.TRACK_TYPE_AUDIO)
        builder.clearOverridesOfType(C.TRACK_TYPE_TEXT)
        player.setTrackSelectionParameters(builder.build())
    } catch (_: Exception) {
    }
}

/**
 * Force-enables a subtitle track when one exists but none is selected
 * (saved language, then Bangla, then English, then DEFAULT/FORCED, then
 * first). No-op when a track is already selected or the user persisted
 * Off (in which case Off is enforced). Returns the key of the last forced
 * track so a track that still does not select is not re-applied in a loop;
 * the key resets once a track is selected or tracks disappear (episode
 * switch), so the next episode force-enables again. Works the same for
 * online HLS and downloaded playback (downloadId cache), since it only
 * reads [ExoPlayer.getCurrentTracks] and sets selection parameters.
 */
private fun ensureSubtitleTrackSelected(
    player: ExoPlayer,
    subtitlesOff: Boolean,
    preferredLanguage: String?,
    lastForcedKey: String?,
): String? {
    return try {
        if (subtitlesOff) {
            if (!player.trackSelectionParameters.disabledTrackTypes
                    .contains(C.TRACK_TYPE_TEXT)
            ) {
                applySubtitlesOffTrack(player)
            }
            return null
        }
        val options = collectTrackOptions(player).filter {
            it.type == C.TRACK_TYPE_TEXT
        }
        if (options.isEmpty()) return null
        if (options.any { it.selected }) {
            if (player.trackSelectionParameters.disabledTrackTypes
                    .contains(C.TRACK_TYPE_TEXT)
            ) {
                val builder = player.trackSelectionParameters.buildUpon()
                builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                player.setTrackSelectionParameters(builder.build())
            }
            return null
        }
        val chosen = options.minWithOrNull(
            compareBy<TrackOption> { subtitleRank(it, preferredLanguage) }
                .thenBy { it.indexInGroup }
        ) ?: return null
        val key = chosen.group.mediaTrackGroup.id + ":" + chosen.indexInGroup +
            ":" + (chosen.format.id ?: "")
        if (key == lastForcedKey) return key
        selectTrack(player, chosen)
        key
    } catch (_: Exception) {
        lastForcedKey
    }
}

private fun subtitleRank(option: TrackOption, preferredLanguage: String?): Int {
    val language = normalizedLanguage(option.format.language)
    val label = option.format.label?.lowercase(Locale.US).orEmpty()
    return when {
        preferredLanguage != null && language == preferredLanguage -> 0
        language == "bn" || "bangla" in label || "bengali" in label -> 1
        language == "en" || "english" in label -> 2
        option.format.selectionFlags and C.SELECTION_FLAG_DEFAULT != 0 -> 3
        option.format.selectionFlags and C.SELECTION_FLAG_FORCED != 0 -> 4
        else -> 5
    }
}

/**
 * Applies the persisted subtitle style to the PlayerView's SubtitleView and
 * forces it visible (embedded cue styles/sizes are ignored so the user's
 * size/color/background always win).
 */
private fun applySubtitleStyle(
    playerView: PlayerView?,
    size: SubtitleSize,
    color: SubtitleColor,
    background: SubtitleBackground,
    liftAboveControls: Boolean,
    externalActive: Boolean = false,
) {
    val subtitleView = playerView?.subtitleView ?: return
    try {
        // The ASS overlay replaces the native view while it is active.
        subtitleView.visibility = if (externalActive) View.GONE else View.VISIBLE
        subtitleView.setApplyEmbeddedStyles(false)
        subtitleView.setApplyEmbeddedFontSizes(false)
        val (backgroundColor, edgeType, edgeColor) = when (background) {
            SubtitleBackground.NONE -> Triple(
                android.graphics.Color.TRANSPARENT,
                CaptionStyleCompat.EDGE_TYPE_OUTLINE,
                android.graphics.Color.BLACK,
            )
            SubtitleBackground.SHADOW -> Triple(
                android.graphics.Color.TRANSPARENT,
                CaptionStyleCompat.EDGE_TYPE_DROP_SHADOW,
                android.graphics.Color.BLACK,
            )
            SubtitleBackground.BOX -> Triple(
                android.graphics.Color.argb(165, 0, 0, 0),
                CaptionStyleCompat.EDGE_TYPE_NONE,
                android.graphics.Color.TRANSPARENT,
            )
        }
        subtitleView.setStyle(
            CaptionStyleCompat(
                color.argb,
                backgroundColor,
                android.graphics.Color.TRANSPARENT,
                edgeType,
                edgeColor,
                Typeface.DEFAULT,
            )
        )
        subtitleView.setFractionalTextSize(size.fraction)
        subtitleView.setBottomPaddingFraction(if (liftAboveControls) 0.16f else 0.08f)
    } catch (_: Exception) {
    }
}

private fun ResizeModeOption.playerViewResizeMode(): Int = when (this) {
    // 16:9 / 4:3 constrain the container box instead; video fits inside it.
    ResizeModeOption.FIT,
    ResizeModeOption.RATIO_16_9,
    ResizeModeOption.RATIO_4_3 -> AspectRatioFrameLayout.RESIZE_MODE_FIT
    ResizeModeOption.CROP -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
    ResizeModeOption.FILL -> AspectRatioFrameLayout.RESIZE_MODE_FILL
}

private fun qualityChipLabel(selected: Format?): String =
    selected?.takeIf { it.height > 0 }?.let { "${it.height}p" } ?: "Quality"

private fun audioChipLabel(selected: Format?): String =
    selected?.let { format ->
        languageCode(format.language)
            ?: format.label?.takeIf { it.isNotBlank() }?.take(12)
    } ?: "Audio"

private fun subtitleChipLabel(subtitlesOff: Boolean, selected: Format?): String = when {
    subtitlesOff -> "CC Off"
    selected != null -> "CC " + (
        languageCode(selected.language)
            ?: selected.label?.takeIf { it.isNotBlank() }?.take(8)
            ?: "On"
        )
    else -> "CC"
}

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

private fun hasOverride(player: ExoPlayer, type: Int): Boolean =
    try {
        player.trackSelectionParameters.overrides.values.any {
            it.mediaTrackGroup.type == type
        }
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
                ?: "Embedded subtitle"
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

/** "ben"/"bn"/"bn-BD" -> "bn"; null for missing or undetermined codes. */
private fun normalizedLanguage(code: String?): String? {
    val cleaned = code?.trim()?.lowercase(Locale.US)?.substringBefore('-')
        ?.substringBefore('_')
    if (cleaned.isNullOrBlank() || cleaned == "und" || cleaned == "unknown") {
        return null
    }
    return when (cleaned) {
        "ben" -> "bn"
        "eng" -> "en"
        "hin" -> "hi"
        "tam" -> "ta"
        "tel" -> "te"
        "mal" -> "ml"
        "kan" -> "kn"
        "mar" -> "mr"
        "urd" -> "ur"
        "ara" -> "ar"
        "spa" -> "es"
        "fra", "fre" -> "fr"
        "deu", "ger" -> "de"
        "jpn" -> "ja"
        "kor" -> "ko"
        "zho", "chi" -> "zh"
        "ind" -> "id"
        "msa", "may" -> "ms"
        "tha" -> "th"
        "vie" -> "vi"
        "por" -> "pt"
        "rus" -> "ru"
        else -> cleaned
    }
}

/** "en" / "eng" -> "English"; null for missing or undetermined codes. */
private fun languageName(code: String?): String? {
    val normalized = normalizedLanguage(code) ?: return null
    return try {
        val name = Locale.forLanguageTag(normalized)
            .getDisplayLanguage(Locale.ENGLISH)
        name.takeIf {
            it.isNotBlank() && !it.equals(normalized, ignoreCase = true)
        }?.replaceFirstChar { it.titlecase(Locale.ENGLISH) }
    } catch (_: Exception) {
        null
    }
}

/** "en" / "eng" -> "EN" for the value chips. */
private fun languageCode(code: String?): String? =
    normalizedLanguage(code)?.uppercase(Locale.US)

// ---- small helpers ----

private val SPEED_OPTIONS = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f)
private const val PREF_SUBTITLES_OFF = "subtitles_off"
private const val PREF_SUBTITLE_OFF = "subtitle_off"
private const val PREF_SUBTITLE_LANG = "subtitle_lang"
private const val PREF_SUBTITLE_LANGUAGE = "subtitle_language"
private const val PREF_AUDIO_LANGUAGE = "audio_language"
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
