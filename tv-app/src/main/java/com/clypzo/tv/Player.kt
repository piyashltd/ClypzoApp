@file:OptIn(ExperimentalComposeUiApi::class)

package com.clypzo.tv

import android.content.Context
import android.media.AudioManager
import android.media.audiofx.LoudnessEnhancer
import android.view.KeyEvent as AndroidKeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import java.io.File
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

data class PlayRequest(
    val detail: ContentDetail,
    val episode: Episode?, // null = movie
    val url: String,
    val startPositionMs: Long = 0,
)

/** MX-style player green (seek bar / selected state), theme-independent. */
private val MxGreen = Color(0xFF24D936)

private enum class SettingsCategory(val title: String) {
    Episodes("Episodes"),
    Quality("Quality"),
    Audio("Audio"),
    SoundBooster("Sound booster"),
    Subtitles("Subtitles"),
    Speed("Playback speed"),
    Aspect("Aspect ratio"),
    SubtitleSize("Subtitle size"),
    SubtitlePosition("Subtitle position"),
}

private data class PanelRowData(
    /** Stable identity for LazyColumn row state/focus; never label-derived. */
    val key: String,
    val label: String,
    val value: String? = null,
    val sublabel: String? = null,
    val selected: Boolean = false,
    val chevron: Boolean = false,
    val enabled: Boolean = true,
    val attachFocus: Boolean = false,
    val action: () -> Unit = {},
)

/**
 * Native MX-style Media3 player (Md.'s uploaded HTML design rebuilt
 * natively, no WebView): top title + Quality/Audio/CC/Episodes/More
 * actions, quick pills (mute, speed, booster), green seek bar with
 * times on both sides, centre halo Play with -10/Prev/Next/+10, and
 * Speed + Resizer on the right. Focus is Solid White (Md.'s final
 * pick): the focused element fills white with a black icon/text and
 * no ring or box; selected state is the MX green underline/badge.
 * Mute and Resizer change their SVG icon directly on press -- no
 * dialog, no toast (Resizer cycles Fit -> Crop/Fill -> Zoom with a
 * FIT/CROP/ZOOM badge beside the icon).
 *
 * Metadata under the title is exact and cleaned: an episode shows
 * "S01 Episode X", then "Audio: <language>", "Sub: Off/<language>/
 * Loading" and "Res. <standard bucket>/Loading/Unknown/None"; a movie
 * shows only the last three. The episode title is never repeated there.
 * Generic track labels ("Audio 1", "Track 2") resolve to the track's
 * actual language (bn/ben/Bengali all read "Bangla") or "Unknown".
 *
 * D-pad model: with controls hidden, Left/Right starts scrubbing (accent
 * seek bar + preview bubble), a short OK tap pauses/plays and shows
 * controls, and holding OK (450 ms) temporarily plays at 2x with a
 * top-centre "2X Hold OK" indicator; releasing OK restores the exact
 * previous speed and paused/playing state. With controls shown a short
 * OK tap still activates the focused control (dispatched on key-up so
 * a hold never triggers it first). A tap
 * Up shows controls, and a tap Down is the Episodes shortcut: Design 7
 * Cinema + Min opens full-screen (S01 season filter, focused-episode
 * hero, then a six-card thumbnail strip labelled EP + minute). Only an
 * episode's own thumbnailUrl is shown; without one the card/hero is a
 * clean number tile, never a screenshot/poster fallback. The Episodes
 * buttons and Settings row open the same list; Back returns to the exact
 * entry point (top/bottom button, Settings panel, or hidden controls).
 * Holding D-pad Up/Down is the sound booster instead: the tap action is
 * deferred to key-up, so a hold never moves focus, never opens Design 7
 * and never strands a scrub preview (it commits first). Up raises the
 * system volume first, then adds LoudnessEnhancer gain up to +15 dB;
 * Down removes boost first, then lowers the volume. With controls shown,
 * top / quick / seek / bottom form an explicit focus graph; on the seek
 * bar Left/Right scrubs, OK commits the seek (or toggles play when not
 * scrubbing). Settings panels (Quality/Audio/CC/Speed/Boost/More) and
 * Episodes restore focus to their entry control on close. Back steps
 * out one layer at a time: settings options -> settings -> close panel
 * -> cancel scrub -> hide controls -> exit. Media keys are gated while
 * a panel, Episodes, the end screen or an error is up; volume keys then
 * fall through to plain system volume (no booster). Controls carry no
 * focus tooltips/labels.
 *
 * Subtitles: external ASS subtitles (manifest lookup by the detail's
 * admin-bound subtitleKey, else title; auto Bangla > English > first)
 * render in [AssSubtitleOverlay] above the player and hide the native
 * subtitle view; embedded tracks are the fallback (preferred bn/en +
 * undetermined, force-selected on tracksChanged). Both use the BTSPro-Sub
 * font, downloaded at runtime and cached (no font binary is bundled).
 *
 * [onPlayEpisode] is optional: when the caller wires it, any episode in
 * the Design 7 list can be played directly; without it only the
 * immediate next episode is playable (via [onNextEpisode]) and later
 * episodes explain the order.
 */
@Composable
fun TvPlayer(
    request: PlayRequest,
    accent: Color,
    autoNext: Boolean,
    defaults: PlayerDefaults,
    onProgress: (Long, Long) -> Unit,
    onNextEpisode: () -> Unit,
    onBack: () -> Unit,
    onPlayEpisode: ((Episode) -> Unit)? = null,
    onSubtitleStyleChange: (size: String, position: String) -> Unit = { _, _ -> },
) {
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val player = remember {
        val builder = ExoPlayer.Builder(context)
            // DefaultMediaSourceFactory picks up HLS/DASH/SmoothStreaming/
            // RTSP modules present in the APK; OkHttp datasource gives
            // connection pooling for segment downloads.
            .setMediaSourceFactory(
                DefaultMediaSourceFactory(context)
                    .setDataSourceFactory(OkHttpDataSource.Factory(TvTrust.builder().build()))
            )
        if (defaults.lowRam) {
            builder.setLoadControl(
                DefaultLoadControl.Builder()
                    .setBufferDurationsMs(15_000, 30_000, 1_500, 3_000)
                    .build()
            )
        }
        builder.build().apply { PlayerOptions.apply(this, defaults) }
    }

    // Latest callbacks for the long-lived listener / effects below, so an
    // episode switch never saves progress against the previous episode.
    val onProgressState = rememberUpdatedState(onProgress)
    val onNextEpisodeState = rememberUpdatedState(onNextEpisode)
    val onBackState = rememberUpdatedState(onBack)
    val onPlayEpisodeState = rememberUpdatedState(onPlayEpisode)

    var aspectMode by remember { mutableStateOf(defaults.aspectMode) }
    var speed by remember { mutableStateOf(defaults.speed) }
    // Subtitle appearance, adjustable in the player and persisted by
    // the caller so Settings and the next title keep the choice.
    var subtitleSize by remember { mutableStateOf(defaults.subtitleSize) }
    var subtitlePosition by remember { mutableStateOf(defaults.subtitlePosition) }
    val effectiveDefaults = defaults.copy(
        aspectMode = aspectMode,
        speed = speed,
        subtitleSize = subtitleSize,
        subtitlePosition = subtitlePosition,
    )
    var controlsVisible by remember { mutableStateOf(true) }
    var settingsOpen by remember { mutableStateOf(false) }
    var settingsCategory by remember { mutableStateOf<SettingsCategory?>(null) }
    var lastCategory by remember { mutableStateOf<SettingsCategory?>(null) }
    var isPlaying by remember { mutableStateOf(false) }
    var playbackState by remember { mutableIntStateOf(Player.STATE_IDLE) }
    var position by remember { mutableLongStateOf(request.startPositionMs) }
    var duration by remember { mutableLongStateOf(0L) }
    var buffered by remember { mutableLongStateOf(0L) }
    var isLive by remember { mutableStateOf(false) }
    var tracks by remember { mutableStateOf<Tracks?>(null) }
    var ended by remember { mutableStateOf(false) }
    var countdown by remember { mutableStateOf<Int?>(null) }
    var countdownCancelled by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var hint by remember { mutableStateOf<String?>(null) }
    var scrubMs by remember { mutableStateOf<Long?>(null) }
    var seekFocused by remember { mutableStateOf(false) }
    var interaction by remember { mutableIntStateOf(0) }
    var lastSubtitleLanguage by remember { mutableStateOf<String?>(null) }
    // Settings panel session: bumped on every open so the panel's list
    // state / initial row reset per open, never on recomposition.
    var settingsPanelSession by remember { mutableIntStateOf(0) }
    // Design 7 Cinema + Min episode list: full-screen hero + strip,
    // opened by the Episodes buttons, Settings row, or D-pad Down.
    var episodesOpen by remember { mutableStateOf(false) }
    var episodesSeason by remember { mutableIntStateOf(request.episode?.season ?: 1) }
    // External ASS subtitles + the user's Off choice (defaults seed it).
    var externalOptions by remember { mutableStateOf<List<ExternalSubtitle>>(emptyList()) }
    var externalLoading by remember { mutableStateOf(false) }
    var externalSelectedLang by remember { mutableStateOf<String?>(null) }
    var externalDocument by remember { mutableStateOf<AssDocument?>(null) }
    var subtitlesOffChoice by remember { mutableStateOf(defaults.subtitle == "Off") }
    var lastForcedSubtitleKey by remember { mutableStateOf<String?>(null) }
    // BTSPro-Sub, downloaded + cached at runtime; null until ready.
    val subtitleTypeface = rememberBtsSubtitleTypeface()
    var lastScrubAt by remember { mutableLongStateOf(0L) }
    var scrubRepeat by remember { mutableIntStateOf(0) }
    var scrubDirection by remember { mutableIntStateOf(0) }
    // Sound booster (hold D-pad Up/Down): gain beyond the system volume,
    // in millibels (100 mB = 1 dB), capped at +15 dB for speaker safety.
    var boostGainMb by remember { mutableIntStateOf(0) }
    var loudnessEnhancer by remember { mutableStateOf<LoudnessEnhancer?>(null) }
    var loudnessSessionId by remember { mutableIntStateOf(0) }
    var volumeOverlay by remember { mutableStateOf<String?>(null) }
    var volumeOverlayTick by remember { mutableIntStateOf(0) }
    var lastVolumeAdjustAt by remember { mutableLongStateOf(0L) }
    // Mute pill: direct SVG swap, no dialog/toast.
    var muted by remember { mutableStateOf(false) }
    var volumeBeforeMute by remember { mutableStateOf(1f) }

    // One requester per control: the explicit top/quick/seek/bottom
    // graph and entry-point restore both address controls by identity,
    // never by spatial guesswork.
    val rootFocus = remember { FocusRequester() }
    val backFocus = remember { FocusRequester() }
    val qualityFocus = remember { FocusRequester() }
    val audioFocus = remember { FocusRequester() }
    val ccFocus = remember { FocusRequester() }
    val episodesTopFocus = remember { FocusRequester() }
    val settingsFocus = remember { FocusRequester() } // More (top right)
    val muteFocus = remember { FocusRequester() }
    val quickSpeedFocus = remember { FocusRequester() }
    val boostFocus = remember { FocusRequester() }
    val seekFocus = remember { FocusRequester() }
    val episodesBottomFocus = remember { FocusRequester() }
    val rewindFocus = remember { FocusRequester() }
    val previousFocus = remember { FocusRequester() }
    val playFocus = remember { FocusRequester() }
    val nextFocus = remember { FocusRequester() }
    val forwardFocus = remember { FocusRequester() }
    val bottomSpeedFocus = remember { FocusRequester() }
    val resizerFocus = remember { FocusRequester() }
    val panelFocus = remember { FocusRequester() }
    val episodesFocus = remember { FocusRequester() }
    val endedFocus = remember { FocusRequester() }
    val errorFocus = remember { FocusRequester() }
    val errorBackFocus = remember { FocusRequester() }
    // Entry points: closing a panel / the episode list returns focus to
    // the exact control that opened it (Quality/Audio/CC/Speed/Boost/
    // More, Episodes top/bottom, the Settings panel, or hidden controls
    // for the D-pad Down shortcut).
    var settingsReturnFocus by remember { mutableStateOf(settingsFocus) }
    var episodesReturnFocus by remember { mutableStateOf(playFocus) }
    var episodesReturnHidden by remember { mutableStateOf(false) }
    var episodesReturnToSettings by remember { mutableStateOf(false) }
    // Tap-vs-hold for D-pad Up/Down: the tap action runs on key-up; key
    // repeats turn the press into the sound booster instead.
    var pendingVerticalKey by remember { mutableStateOf<Int?>(null) }
    var verticalHoldBoosted by remember { mutableStateOf(false) }
    // Tap-vs-hold for D-pad OK: a short press performs the focused
    // control's normal action on release; holding OK for 450 ms
    // temporarily plays at 2x and release restores the exact previous
    // speed (and paused state, if it was paused before the hold).
    var pendingOkKey by remember { mutableStateOf<Int?>(null) }
    var pendingOkGeneration by remember { mutableIntStateOf(0) }
    var okHoldActive by remember { mutableStateOf(false) }
    var speedBeforeOkHold by remember { mutableFloatStateOf(defaults.speed) }
    var wasPlayingBeforeOkHold by remember { mutableStateOf(false) }
    var focusedPlayerControl by remember { mutableStateOf("play") }
    // Pending focus carries a generation: a newer request supersedes an
    // older retry loop even when both target the same requester, and a
    // stale loop can never clear (or steal) the newer request.
    var pendingFocus by remember { mutableStateOf<Pair<FocusRequester, Int>?>(null) }
    var focusGeneration by remember { mutableIntStateOf(0) }
    fun queueFocus(target: FocusRequester) {
        focusGeneration++
        pendingFocus = target to focusGeneration
    }
    LaunchedEffect(pendingFocus) {
        val (target, generation) = pendingFocus ?: return@LaunchedEffect
        // Retry until the target is composed/attached (settings panel
        // rows below the fold and the Design 7 strip attach late); one
        // silent failure used to leave focus nowhere with no way back.
        // Pinned Compose requestFocus() returns Unit and throws when
        // the target is not attached yet; retry on failure. A request
        // that does not throw is accepted by the focus system.
        repeat(24) {
            delay(50)
            if (pendingFocus?.second != generation) return@LaunchedEffect
            if (runCatching { target.requestFocus() }.isSuccess) {
                if (pendingFocus?.second == generation) pendingFocus = null
                return@LaunchedEffect
            }
        }
        if (pendingFocus?.second == generation) pendingFocus = null
    }

    // All playable episodes in play order; upcoming/previous split
    // around the current one for Prev/Next, auto-next and Design 7.
    val allEpisodes = remember(request.detail) {
        request.detail.episodes
            .filter { it.m3u8Url.isNotBlank() }
            .sortedWith(compareBy({ it.season }, { it.number }))
    }
    val upcoming = remember(allEpisodes, request.episode) {
        val current = request.episode ?: return@remember emptyList()
        allEpisodes.filter {
            it.season > current.season ||
                (it.season == current.season && it.number > current.number)
        }
    }
    val previousEpisode = remember(allEpisodes, request.episode) {
        val current = request.episode ?: return@remember null
        allEpisodes.lastOrNull {
            it.season < current.season ||
                (it.season == current.season && it.number < current.number)
        }
    }
    val nextEpisode = upcoming.firstOrNull()
    val hasNext = nextEpisode != null

    // Sprite seek preview for the playing episode (movie fields when
    // there is no episode). No sprite.vtt = time pill only; screenshots
    // and posters are never used as a preview fallback.
    val spriteVttUrl = request.episode?.spriteVttUrl?.takeIf { it.isNotBlank() }
        ?: request.detail.movieSpriteVttUrl
    val spriteImageUrl = request.episode?.spriteImageUrl?.takeIf { it.isNotBlank() }
        ?: request.detail.movieSpriteImageUrl
    var spriteCues by remember(spriteVttUrl) { mutableStateOf<List<SpriteCue>>(emptyList()) }
    LaunchedEffect(spriteVttUrl) {
        spriteCues = loadSpriteCues(spriteVttUrl)
    }

    fun saveProgressNow() {
        onProgressState.value(player.currentPosition.coerceAtLeast(0), player.duration.coerceAtLeast(0))
    }
    fun goNext() {
        saveProgressNow()
        onNextEpisodeState.value()
    }
    fun showControls(focus: FocusRequester?) {
        // Focus recovery: revealing controls from hidden (media keys,
        // seek) must land focus somewhere, never leave it on the
        // now-disabled root.
        if (focus == null && !controlsVisible) queueFocus(playFocus)
        controlsVisible = true
        interaction++
        if (focus != null) queueFocus(focus)
    }
    fun hideControls() {
        seekFocused = false
        episodesOpen = false
        controlsVisible = false
        queueFocus(rootFocus)
    }
    fun togglePlay() {
        if (player.isPlaying) player.pause() else player.play()
        interaction++
    }
    /** Starts temporary 2x playback for a held OK press. */
    fun beginOkHold() {
        if (pendingOkKey == null || okHoldActive || settingsOpen ||
            episodesOpen || ended || errorMessage != null
        ) return
        // A scrub preview is committed first, never stranded at 2x.
        scrubMs?.let {
            player.seekTo(it)
            position = it
        }
        scrubMs = null
        scrubRepeat = 0
        speedBeforeOkHold = speed
        wasPlayingBeforeOkHold = player.isPlaying
        okHoldActive = true
        PlayerOptions.setSpeed(player, 2f)
        if (!player.isPlaying) player.play()
        interaction++
    }
    /** Ends a held-OK press, restoring the previous speed/state. */
    fun endOkHold() {
        pendingOkKey = null
        if (!okHoldActive) return
        okHoldActive = false
        PlayerOptions.setSpeed(player, speedBeforeOkHold)
        if (!wasPlayingBeforeOkHold) player.pause()
        interaction++
    }
    /** Mute pill: icon swaps directly, no dialog/toast. */
    fun toggleMute() {
        if (muted) {
            player.volume = volumeBeforeMute.coerceIn(0.05f, 1f)
            muted = false
        } else {
            if (player.volume > 0f) volumeBeforeMute = player.volume
            player.volume = 0f
            muted = true
        }
        interaction++
    }
    /** Resizer: cycles Fit -> Fill(Crop) -> Zoom, icon+badge swap directly. */
    fun cycleAspect() {
        aspectMode = when (aspectMode) {
            "Fit" -> "Fill"
            "Fill" -> "Zoom"
            else -> "Fit"
        }
        interaction++
    }
    fun playEpisode(episode: Episode) {
        val current = request.episode
        if (current != null && episode.season == current.season &&
            episode.number == current.number
        ) {
            // Selecting the playing episode just closes the surface and
            // restores focus to its entry point.
            when {
                episodesOpen && episodesReturnHidden -> hideControls()
                episodesOpen && episodesReturnToSettings -> {
                    episodesOpen = false
                    settingsOpen = true
                    settingsCategory = null
                    lastCategory = SettingsCategory.Episodes
                    controlsVisible = true
                    queueFocus(panelFocus)
                }
                episodesOpen -> {
                    episodesOpen = false
                    controlsVisible = true
                    queueFocus(episodesReturnFocus)
                }
                settingsOpen -> {
                    settingsOpen = false
                    settingsCategory = null
                    controlsVisible = true
                    queueFocus(settingsReturnFocus)
                }
                else -> {
                    controlsVisible = true
                    queueFocus(playFocus)
                }
            }
            interaction++
            return
        }
        saveProgressNow()
        settingsOpen = false
        settingsCategory = null
        episodesOpen = false
        when {
            nextEpisode != null && episode.season == nextEpisode.season &&
                episode.number == nextEpisode.number -> onNextEpisodeState.value()
            onPlayEpisodeState.value != null -> onPlayEpisodeState.value?.invoke(episode)
            else -> {
                hint = "Episodes play in order. Select the next episode to continue."
                controlsVisible = true
                queueFocus(playFocus)
            }
        }
        interaction++
    }
    fun boostLabel(gainMb: Int = boostGainMb): String =
        if (gainMb <= 0) "Off" else "+${gainMb / 100} dB"
    fun showVolumeOverlay() {
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        val maxVolume = audioManager?.getStreamMaxVolume(AudioManager.STREAM_MUSIC) ?: 0
        val volume = audioManager?.getStreamVolume(AudioManager.STREAM_MUSIC) ?: 0
        val percent = if (maxVolume > 0) volume * 100 / maxVolume else 100
        volumeOverlay = if (boostGainMb > 0) {
            "Volume $percent%  ·  Boost ${boostLabel()}"
        } else {
            "Volume $percent%"
        }
        volumeOverlayTick++
    }
    /**
     * One booster step. Up: system volume to max first, then +1 dB of
     * LoudnessEnhancer gain (max +15 dB). Down: boost off first, then
     * system volume down. Throttled so a held key ramps smoothly instead
     * of jumping at the remote's repeat rate.
     */
    fun adjustVolume(direction: Int) {
        val now = System.currentTimeMillis()
        if (now - lastVolumeAdjustAt < 110) return
        lastVolumeAdjustAt = now
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        val maxVolume = audioManager?.getStreamMaxVolume(AudioManager.STREAM_MUSIC) ?: 0
        val volume = audioManager?.getStreamVolume(AudioManager.STREAM_MUSIC) ?: 0
        if (direction > 0) {
            when {
                audioManager != null && volume < maxVolume ->
                    audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, volume + 1, 0)
                boostGainMb < 1_500 -> boostGainMb += 100
            }
        } else {
            when {
                boostGainMb > 0 -> boostGainMb -= 100
                audioManager != null && volume > 0 ->
                    audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, volume - 1, 0)
            }
        }
        interaction++
        showVolumeOverlay()
    }
    fun setBoostGain(gainMb: Int) {
        boostGainMb = gainMb.coerceIn(0, 1_500)
        interaction++
        showVolumeOverlay()
    }
    fun scrubBy(direction: Int) {
        if (duration <= 0) { // live / unknown duration: seek directly
            player.seekTo((player.currentPosition + direction * 10_000L).coerceAtLeast(0))
            showControls(seekFocus)
            return
        }
        val now = System.currentTimeMillis()
        if (direction == scrubDirection && now - lastScrubAt < 400) {
            scrubRepeat++
        } else {
            scrubRepeat = 0
            scrubDirection = direction
        }
        lastScrubAt = now
        // Holding / repeatedly pressing accelerates: 10s -> 30s -> 60s steps.
        val step = when {
            scrubRepeat < 4 -> 10_000L
            scrubRepeat < 10 -> 30_000L
            else -> 60_000L
        }.coerceAtMost(maxOf(10_000L, duration / 10))
        val base = scrubMs ?: player.currentPosition
        scrubMs = (base + direction * step).coerceIn(0L, duration)
        controlsVisible = true
        interaction++
    }
    fun commitScrub() {
        scrubMs?.let {
            player.seekTo(it)
            position = it
        }
        scrubMs = null
        scrubRepeat = 0
    }
    fun seekRelative(deltaMs: Long) {
        if (scrubMs != null) {
            scrubBy(if (deltaMs >= 0) 1 else -1)
            return
        }
        player.seekTo((player.currentPosition + deltaMs).coerceAtLeast(0))
        showControls(null)
    }
    /**
     * Opens the settings panel from [returnFocus] (Quality/Audio/CC/
     * quick Speed/Boost/More/bottom Speed); closing restores that exact
     * control. A scrub preview is committed first, never stranded
     * behind the panel.
     */
    fun openSettings(category: SettingsCategory?, returnFocus: FocusRequester) {
        commitScrub()
        settingsReturnFocus = returnFocus
        settingsPanelSession++
        settingsOpen = true
        settingsCategory = category
        if (category != null) lastCategory = category
        controlsVisible = true
        interaction++
        queueFocus(panelFocus)
    }
    fun closeSettings() {
        settingsOpen = false
        settingsCategory = null
        controlsVisible = true
        interaction++
        queueFocus(settingsReturnFocus)
    }
    /**
     * Design 7 episode list: current season first, current card focused.
     * [returnFocus] is the top/bottom Episodes button; [fromHidden] is
     * the D-pad Down shortcut (Back re-hides the controls);
     * [fromSettings] is the Settings Episodes row (Back reopens the
     * panel on that row). A scrub preview is committed first.
     */
    fun openEpisodes(
        returnFocus: FocusRequester? = null,
        fromHidden: Boolean = false,
        fromSettings: Boolean = false,
    ) {
        if (request.episode == null || allEpisodes.isEmpty()) return
        commitScrub()
        episodesReturnFocus = returnFocus ?: playFocus
        episodesReturnHidden = fromHidden
        episodesReturnToSettings = fromSettings
        episodesSeason = request.episode.season
        settingsOpen = false
        settingsCategory = null
        controlsVisible = true
        episodesOpen = true
        interaction++
        queueFocus(episodesFocus)
    }
    fun closeEpisodes() {
        interaction++
        when {
            episodesReturnHidden -> hideControls()
            episodesReturnToSettings -> {
                episodesOpen = false
                settingsPanelSession++
                settingsOpen = true
                settingsCategory = null
                lastCategory = SettingsCategory.Episodes
                controlsVisible = true
                queueFocus(panelFocus)
            }
            else -> {
                episodesOpen = false
                controlsVisible = true
                queueFocus(episodesReturnFocus)
            }
        }
    }
    /**
     * A D-pad Up/Down tap (key-up without repeats): hidden controls ->
     * Up shows them, Down opens Design 7 (movies just show controls);
     * shown controls -> move focus along the explicit graph, committing
     * any scrub preview first. A hold never reaches here (booster).
     */
    fun performVerticalTap(code: Int) {
        if (settingsOpen || episodesOpen || ended || errorMessage != null) return
        interaction++
        if (!controlsVisible) {
            if (code == AndroidKeyEvent.KEYCODE_DPAD_DOWN &&
                request.episode != null && allEpisodes.isNotEmpty()
            ) {
                openEpisodes(fromHidden = true)
            } else {
                showControls(playFocus)
            }
            return
        }
        commitScrub()
        focusManager.moveFocus(
            if (code == AndroidKeyEvent.KEYCODE_DPAD_UP) {
                FocusDirection.Up
            } else {
                FocusDirection.Down
            }
        )
    }
    fun handleBack() {
        endOkHold()
        pendingVerticalKey = null
        verticalHoldBoosted = false
        when {
            episodesOpen -> closeEpisodes()
            settingsCategory != null -> {
                lastCategory = settingsCategory
                settingsCategory = null
                interaction++
                queueFocus(panelFocus)
            }
            settingsOpen -> closeSettings()
            scrubMs != null -> {
                scrubMs = null
                scrubRepeat = 0
                interaction++
                queueFocus(seekFocus)
            }
            errorMessage != null -> onBackState.value()
            ended -> onBackState.value()
            controlsVisible -> hideControls()
            else -> onBackState.value()
        }
    }

    /**
     * A short OK tap, dispatched on release so a hold can become 2x
     * instead of first activating the focused control. The action is
     * exactly the focused control's normal OK action.
     */
    fun performOkTap() {
        if (settingsOpen || episodesOpen || ended || errorMessage != null) return
        interaction++
        if (scrubMs != null) {
            commitScrub()
            return
        }
        if (!controlsVisible) {
            togglePlay()
            showControls(playFocus)
            return
        }
        when (focusedPlayerControl) {
            "back" -> onBackState.value()
            "quality" -> openSettings(SettingsCategory.Quality, qualityFocus)
            "audio" -> openSettings(SettingsCategory.Audio, audioFocus)
            "cc" -> openSettings(SettingsCategory.Subtitles, ccFocus)
            "episodesTop" -> openEpisodes(returnFocus = episodesTopFocus)
            "settings" -> openSettings(null, settingsFocus)
            "mute" -> toggleMute()
            "quickSpeed" -> openSettings(SettingsCategory.Speed, quickSpeedFocus)
            "boost" -> openSettings(SettingsCategory.SoundBooster, boostFocus)
            "episodesBottom" -> openEpisodes(returnFocus = episodesBottomFocus)
            "rewind" -> seekRelative(-10_000)
            "previous" -> previousEpisode?.let { playEpisode(it) }
            "next" -> nextEpisode?.let { playEpisode(it) }
            "forward" -> seekRelative(10_000)
            "bottomSpeed" -> openSettings(SettingsCategory.Speed, bottomSpeedFocus)
            "resizer" -> cycleAspect()
            else -> togglePlay() // play + seek
        }
    }

    // Hold threshold for OK -> 2x. A timer (not only key repeats)
    // makes this work on remotes that repeat slowly or not at all.
    LaunchedEffect(pendingOkGeneration) {
        if (pendingOkKey != null) {
            delay(450)
            if (pendingOkKey != null && !okHoldActive) beginOkHold()
        }
    }

    // Load / reload when the episode (or movie) changes. The player itself is
    // kept, so quality/audio/subtitle/speed choices carry to the next episode.
    LaunchedEffect(
        request.detail.summary.title,
        request.episode?.season,
        request.episode?.number,
        request.url,
    ) {
        endOkHold()
        ended = false
        countdown = null
        countdownCancelled = false
        scrubMs = null
        pendingVerticalKey = null
        verticalHoldBoosted = false
        settingsReturnFocus = settingsFocus
        episodesReturnFocus = playFocus
        episodesReturnHidden = false
        episodesReturnToSettings = false
        lastForcedSubtitleKey = null
        settingsOpen = false
        settingsCategory = null
        episodesOpen = false
        episodesSeason = request.episode?.season ?: 1
        errorMessage = null
        tracks = null
        isPlaying = false
        isLive = false
        seekFocused = false
        playbackState = Player.STATE_BUFFERING
        position = request.startPositionMs
        duration = 0
        buffered = 0
        player.setMediaItem(MediaItem.fromUri(request.url), request.startPositionMs)
        player.prepare()
        player.playWhenReady = true
        showControls(playFocus)
    }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
                if (playing) ended = false
            }
            override fun onTracksChanged(t: Tracks) {
                tracks = t
                // Embedded fallback: force-select a text track if the
                // selector picked none; keep text disabled while the user
                // chose Off or an external ASS subtitle is selected.
                lastForcedSubtitleKey = PlayerOptions.ensureSubtitleSelected(
                    player,
                    subtitlesOff = subtitlesOffChoice || externalSelectedLang != null,
                    preferredLanguage = lastSubtitleLanguage
                        ?: PlayerOptions.languageCode(defaults.subtitle),
                    lastForcedKey = lastForcedSubtitleKey,
                )
            }
            override fun onPlaybackStateChanged(state: Int) {
                playbackState = state
                if (state == Player.STATE_READY) {
                    // Saved position past the (re-encoded) duration
                    // would jump straight to ended and auto-next
                    // would skip the episode; restart instead.
                    val dur = player.duration
                    if (dur > 0 && player.currentPosition >= dur - 5_000 &&
                        request.startPositionMs >= dur - 5_000
                    ) {
                        player.seekTo(0)
                    }
                }
                if (state == Player.STATE_ENDED) {
                    ended = true
                    settingsOpen = false
                    settingsCategory = null
                    episodesOpen = false
                    scrubMs = null
                    seekFocused = false
                    endOkHold()
                    pendingVerticalKey = null
                    verticalHoldBoosted = false
                    controlsVisible = true
                    queueFocus(endedFocus)
                }
            }
            override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                errorMessage = error.localizedMessage ?: error.errorCodeName
                settingsOpen = false
                settingsCategory = null
                episodesOpen = false
                scrubMs = null
                seekFocused = false
                pendingVerticalKey = null
                verticalHoldBoosted = false
                controlsVisible = true
                queueFocus(errorFocus)
            }
        }
        player.addListener(listener)
        onDispose {
            onProgressState.value(
                player.currentPosition.coerceAtLeast(0),
                player.duration.coerceAtLeast(0),
            )
            player.removeListener(listener)
            runCatching { loudnessEnhancer?.release() }
            loudnessEnhancer = null
            loudnessSessionId = 0
            player.release()
        }
    }

    // Attach the booster to the player's audio session (it only exists
    // once playback is prepared, and can change with the stream). Some
    // TVs reject the effect; then boost simply does nothing audible and
    // the system-volume part of the hold still works.
    LaunchedEffect(player, playbackState, tracks, boostGainMb) {
        val sessionId = player.audioSessionId
        if (sessionId != 0 && sessionId != loudnessSessionId) {
            runCatching { loudnessEnhancer?.release() }
            loudnessEnhancer = runCatching { LoudnessEnhancer(sessionId) }.getOrNull()
            loudnessSessionId = if (loudnessEnhancer != null) sessionId else 0
        }
        runCatching {
            loudnessEnhancer?.setTargetGain(boostGainMb)
            loudnessEnhancer?.enabled = boostGainMb > 0
        }
    }

    // Volume / boost overlay fades shortly after the last adjustment.
    LaunchedEffect(volumeOverlayTick) {
        if (volumeOverlay != null) {
            delay(1_400)
            volumeOverlay = null
        }
    }

    LaunchedEffect(player) {
        var lastProgressSaveAt = 0L
        while (true) {
            position = player.currentPosition.coerceAtLeast(0)
            duration = player.duration.coerceAtLeast(0)
            buffered = player.bufferedPosition.coerceAtLeast(0)
            isLive = player.isCurrentMediaItemLive
            val now = System.currentTimeMillis()
            if (position > 0 && now - lastProgressSaveAt >= 1_000) {
                lastProgressSaveAt = now
                onProgressState.value(position, duration)
            }
            // External ASS cues need a tight position tick to appear on
            // time; the seek bar alone is happy with a slower one.
            delay(if (externalDocument != null) 100 else 500)
        }
    }

    // Auto-hide controls; never while paused, scrubbing, in a panel,
    // in Episodes, ended or on error.
    LaunchedEffect(controlsVisible, settingsOpen, episodesOpen, isPlaying, scrubMs, ended, errorMessage, interaction) {
        if (controlsVisible && !settingsOpen && !episodesOpen && isPlaying && scrubMs == null && !ended && errorMessage == null) {
            delay(5_000)
            hideControls()
        }
    }

    // Auto-next countdown on the end screen (cancellable).
    LaunchedEffect(ended, autoNext, hasNext, countdownCancelled, settingsOpen, episodesOpen, errorMessage) {
        if (ended && autoNext && hasNext && !countdownCancelled &&
            !settingsOpen && !episodesOpen && errorMessage == null
        ) {
            for (seconds in 5 downTo 1) {
                countdown = seconds
                delay(1_000)
            }
            countdown = null
            goNext()
        } else {
            countdown = null
        }
    }

    LaunchedEffect(hint) {
        if (hint != null) {
            delay(3_000)
            hint = null
        }
    }

    // Remember the subtitle language so re-enabling subtitles restores it.
    LaunchedEffect(tracks) {
        tracks?.groups
            ?.firstOrNull { it.type == C.TRACK_TYPE_TEXT && it.isSelected }
            ?.let { group ->
                (0 until group.length).firstOrNull { group.isTrackSelected(it) }
                    ?.let { lastSubtitleLanguage = group.getTrackFormat(it).language }
            }
    }

    // External ASS subtitles: manifest lookup by the detail's admin-bound
    // subtitleKey (summary key as fallback), else by title, for this
    // movie/episode. Auto-selects Bangla > English > first (a specific
    // default subtitle language wins first) unless the user chose Off.
    val subtitleKey = request.detail.subtitleKey
        .ifBlank { request.detail.summary.subtitleKey }
    LaunchedEffect(
        request.detail.summary.title, subtitleKey,
        request.detail.isMovie, request.episode?.season, request.episode?.number,
    ) {
        externalDocument = null
        externalSelectedLang = null
        externalOptions = emptyList()
        val isMovie = request.detail.isMovie
        if (!isMovie && request.episode == null) {
            externalLoading = false
            return@LaunchedEffect
        }
        externalLoading = true
        val found = try {
            withContext(Dispatchers.IO) {
                SubtitleManifest.lookup(
                    title = request.detail.summary.title,
                    isMovie = isMovie,
                    season = request.episode?.season ?: 1,
                    episode = request.episode?.number ?: 1,
                    subtitleKey = subtitleKey,
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            emptyList()
        }
        externalOptions = found
        externalLoading = false
        if (!subtitlesOffChoice && found.isNotEmpty()) {
            externalSelectedLang = pickExternalSubtitle(
                found, PlayerOptions.languageCode(defaults.subtitle),
            )?.lang
        }
    }

    // Fetch + parse the selected external .ass (disk-cached). A failed
    // fetch/parse clears the selection so embedded tracks take over.
    LaunchedEffect(externalSelectedLang, externalOptions) {
        val option = externalOptions.firstOrNull { it.lang == externalSelectedLang }
        if (option == null) {
            externalDocument = null
            return@LaunchedEffect
        }
        val parsed = try {
            val text = withContext(Dispatchers.IO) { loadAssText(context, option.url) }
            withContext(Dispatchers.Default) { AssParser.parse(text) }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
        if (externalSelectedLang == option.lang) {
            // An empty/garbage document (HTML error page, UTF-16,
            // truncated cache) must fall back to embedded tracks,
            // not silently disable every subtitle.
            if (parsed == null || parsed.events.isEmpty()) {
                externalDocument = null
                externalSelectedLang = null
            } else {
                externalDocument = parsed
            }
        }
    }

    // Keep embedded selection in sync when the external/Off choice changes
    // between tracksChanged events (picking a subtitle row,
    // external fetch failure falling back to embedded).
    LaunchedEffect(subtitlesOffChoice, externalSelectedLang, tracks) {
        lastForcedSubtitleKey = PlayerOptions.ensureSubtitleSelected(
            player,
            subtitlesOff = subtitlesOffChoice || externalSelectedLang != null,
            preferredLanguage = lastSubtitleLanguage
                ?: PlayerOptions.languageCode(defaults.subtitle),
            lastForcedKey = lastForcedSubtitleKey,
        )
    }

    fun handleKey(event: KeyEvent): Boolean {
        val code = event.nativeKeyEvent.keyCode
        // A modal surface owns the remote: settings panel, Design 7
        // episodes, end screen or error. Media keys never act behind
        // one; volume keys fall through to plain system volume there
        // (the booster half is gated).
        val modal = settingsOpen || episodesOpen || ended || errorMessage != null
        if (event.type == KeyEventType.KeyUp) {
            // OK release: a hold restores the previous speed; a short
            // tap performs the focused control's action now.
            if (code == AndroidKeyEvent.KEYCODE_DPAD_CENTER ||
                code == AndroidKeyEvent.KEYCODE_ENTER ||
                code == AndroidKeyEvent.KEYCODE_NUMPAD_ENTER
            ) {
                if (pendingOkKey == code) {
                    val held = okHoldActive
                    pendingOkKey = null
                    if (held) endOkHold() else performOkTap()
                } else if (okHoldActive) {
                    endOkHold()
                }
                return true
            }
            // D-pad Up/Down tap: act on release, but only if the press
            // never became a booster hold. This is what stops a Down
            // hold leaking repeats into Design 7: the list only opens
            // on a clean tap, after the key is already up.
            if (code == AndroidKeyEvent.KEYCODE_DPAD_UP ||
                code == AndroidKeyEvent.KEYCODE_DPAD_DOWN
            ) {
                if (pendingVerticalKey != code) return false
                val boosted = verticalHoldBoosted
                pendingVerticalKey = null
                verticalHoldBoosted = false
                if (!boosted) performVerticalTap(code)
                return true
            }
            // Swallow releases for keys we act on at KeyDown, so the
            // focused button / activity does not also react. Volume
            // releases pass through while modal (system volume owns
            // the whole press there).
            return when (code) {
                AndroidKeyEvent.KEYCODE_BACK,
                AndroidKeyEvent.KEYCODE_ESCAPE,
                AndroidKeyEvent.KEYCODE_DPAD_CENTER,
                AndroidKeyEvent.KEYCODE_ENTER,
                AndroidKeyEvent.KEYCODE_NUMPAD_ENTER,
                AndroidKeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
                AndroidKeyEvent.KEYCODE_MEDIA_PLAY,
                AndroidKeyEvent.KEYCODE_MEDIA_PAUSE,
                AndroidKeyEvent.KEYCODE_MEDIA_FAST_FORWARD,
                AndroidKeyEvent.KEYCODE_MEDIA_REWIND,
                AndroidKeyEvent.KEYCODE_MEDIA_NEXT,
                AndroidKeyEvent.KEYCODE_MEDIA_PREVIOUS -> true
                AndroidKeyEvent.KEYCODE_VOLUME_UP,
                AndroidKeyEvent.KEYCODE_VOLUME_DOWN -> !modal
                else -> false
            }
        }
        if (event.type != KeyEventType.KeyDown) return false
        interaction++
        val repeatCount = event.nativeKeyEvent.repeatCount
        val repeat = repeatCount > 0
        // Another key (except volume, which can adjust during 2x)
        // ends the hold first so speed never sticks behind a panel,
        // scrub or episode change.
        if (okHoldActive &&
            code != AndroidKeyEvent.KEYCODE_DPAD_CENTER &&
            code != AndroidKeyEvent.KEYCODE_ENTER &&
            code != AndroidKeyEvent.KEYCODE_NUMPAD_ENTER &&
            code != AndroidKeyEvent.KEYCODE_VOLUME_UP &&
            code != AndroidKeyEvent.KEYCODE_VOLUME_DOWN
        ) {
            endOkHold()
        }
        return when (code) {
            AndroidKeyEvent.KEYCODE_BACK, AndroidKeyEvent.KEYCODE_ESCAPE -> {
                if (!repeat) handleBack()
                true
            }
            AndroidKeyEvent.KEYCODE_DPAD_CENTER,
            AndroidKeyEvent.KEYCODE_ENTER,
            AndroidKeyEvent.KEYCODE_NUMPAD_ENTER -> when {
                // Modal surfaces keep plain OK navigation; no 2x hold
                // behind a panel, episode list, end screen or error.
                modal -> false
                repeat -> {
                    // Fallback if repeats arrive before the 450 ms
                    // timer; the timer is the primary threshold.
                    if (pendingOkKey == code && repeatCount >= 2) beginOkHold()
                    true
                }
                else -> {
                    // Defer the tap action to key-up (performOkTap);
                    // holding past 450 ms becomes temporary 2x.
                    pendingOkKey = code
                    pendingOkGeneration++
                    true
                }
            }
            AndroidKeyEvent.KEYCODE_DPAD_LEFT, AndroidKeyEvent.KEYCODE_DPAD_RIGHT -> {
                val direction = if (code == AndroidKeyEvent.KEYCODE_DPAD_LEFT) -1 else 1
                when {
                    modal -> false // move focus inside the modal surface
                    !controlsVisible -> {
                        showControls(seekFocus)
                        scrubBy(direction)
                        true
                    }
                    seekFocused -> {
                        scrubBy(direction)
                        true
                    }
                    else -> false // move focus along the explicit graph
                }
            }
            AndroidKeyEvent.KEYCODE_DPAD_UP, AndroidKeyEvent.KEYCODE_DPAD_DOWN -> when {
                // Inside a modal, Up/Down is plain focus navigation
                // (panel rows, season chips <-> strip); the booster
                // and the tap shortcuts are gated off.
                modal -> {
                    pendingVerticalKey = null
                    verticalHoldBoosted = false
                    false
                }
                // First press: record it and wait. Acting now would
                // move focus / open Design 7 before a hold can be
                // told apart from a tap.
                repeatCount == 0 -> {
                    pendingVerticalKey = code
                    verticalHoldBoosted = false
                    true
                }
                // First repeat tick: still deciding, swallow it so a
                // booster hold never leaks one focus move first.
                repeatCount == 1 -> {
                    if (pendingVerticalKey == null) pendingVerticalKey = code
                    true
                }
                // Held: sound booster. Focus does not move, Design 7
                // does not open, and a scrub preview is committed
                // once instead of being stranded behind the hold.
                else -> {
                    if (pendingVerticalKey == null) pendingVerticalKey = code
                    if (!verticalHoldBoosted) {
                        verticalHoldBoosted = true
                        commitScrub()
                    }
                    adjustVolume(
                        if (code == AndroidKeyEvent.KEYCODE_DPAD_UP) 1 else -1
                    )
                    true
                }
            }
            // Remote volume keys share the booster outside modals: at
            // max volume, more Volume Up adds boost; Volume Down
            // removes boost first. While modal they pass through to
            // plain system volume (no booster, no overlay).
            AndroidKeyEvent.KEYCODE_VOLUME_UP -> {
                if (modal) {
                    false
                } else {
                    adjustVolume(1)
                    true
                }
            }
            AndroidKeyEvent.KEYCODE_VOLUME_DOWN -> {
                if (modal) {
                    false
                } else {
                    adjustVolume(-1)
                    true
                }
            }
            // Media keys are gated while modal: swallowed, never
            // acting on the player behind the panel/list/end/error.
            AndroidKeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> {
                if (!modal && !repeat) {
                    togglePlay()
                    showControls(null)
                }
                true
            }
            AndroidKeyEvent.KEYCODE_MEDIA_PLAY -> {
                if (!modal) {
                    player.play()
                    showControls(null)
                }
                true
            }
            AndroidKeyEvent.KEYCODE_MEDIA_PAUSE -> {
                if (!modal) {
                    player.pause()
                    showControls(null)
                }
                true
            }
            AndroidKeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> {
                if (!modal) seekRelative(10_000)
                true
            }
            AndroidKeyEvent.KEYCODE_MEDIA_REWIND -> {
                if (!modal) seekRelative(-10_000)
                true
            }
            AndroidKeyEvent.KEYCODE_MEDIA_NEXT -> {
                if (!modal && hasNext && !repeat) goNext()
                true
            }
            AndroidKeyEvent.KEYCODE_MEDIA_PREVIOUS -> {
                if (!modal) {
                    player.seekTo(0)
                    showControls(null)
                }
                true
            }
            else -> false
        }
    }

    // ---- Current track selections (for settings values / CC state) ----
    fun trackFormats(type: Int): List<Triple<Tracks.Group, Int, Format>> =
        tracks?.groups?.filter { it.type == type }?.flatMap { group ->
            (0 until group.length)
                .filter { group.isTrackSupported(it) }
                .map { Triple(group, it, group.getTrackFormat(it)) }
        }.orEmpty()

    val params = player.trackSelectionParameters
    val videoOverrideActive = tracks?.groups?.any {
        it.type == C.TRACK_TYPE_VIDEO && params.overrides.containsKey(it.mediaTrackGroup)
    } == true
    val videoFormats = trackFormats(C.TRACK_TYPE_VIDEO)
    val audioFormats = trackFormats(C.TRACK_TYPE_AUDIO)
    val textFormats = trackFormats(C.TRACK_TYPE_TEXT)
    fun selectedOf(
        formats: List<Triple<Tracks.Group, Int, Format>>,
    ): Format? = formats.firstOrNull { (group, index, _) ->
        group.isTrackSelected(index)
    }?.third
    val selectedVideo = selectedOf(videoFormats)
    val selectedAudio = selectedOf(audioFormats)
    val selectedText = selectedOf(textFormats)
    val externalActive = externalDocument != null && !subtitlesOffChoice
    // CC state follows the track actually showing: external document /
    // selection, or the selected embedded text track.
    val subtitlesOn = !subtitlesOffChoice &&
        (externalActive || externalSelectedLang != null || selectedText != null)
    // Standard bucket only from real dimensions; qualityLabel's "Video"
    // placeholder for unknown sizes must never reach the metadata.
    val selectedVideoBucket = selectedVideo
        ?.takeIf { it.width > 0 && it.height > 0 }
        ?.let { PlayerOptions.qualityLabel(it.width, it.height) }
    // Exact metadata values, shared verbatim with the settings panel
    // category values below so the two surfaces can never disagree.
    val metadataResolution = when {
        selectedVideoBucket != null -> selectedVideoBucket
        tracks == null -> "Loading…"
        videoFormats.isEmpty() -> "None"
        else -> "Unknown"
    }
    val metadataAudio = when {
        selectedAudio != null ->
            cleanedLanguageName(selectedAudio.label, selectedAudio.language)
        tracks == null -> "Loading…"
        else -> "Unknown"
    }
    // Never "Auto": Off (including no subtitles at all), the actual
    // language, or Loading while a selection is still pending.
    val metadataSubtitle = when {
        subtitlesOffChoice -> "Off"
        externalSelectedLang != null -> subtitleLangDisplayName(externalSelectedLang!!)
        selectedText != null ->
            cleanedLanguageName(selectedText.label, selectedText.language)
        externalLoading || tracks == null -> "Loading…"
        textFormats.isNotEmpty() -> "Loading…"
        else -> "Off"
    }
    val qualityValue = when {
        videoOverrideActive -> metadataResolution
        selectedVideoBucket != null -> "Auto ($selectedVideoBucket)"
        tracks == null -> "Loading"
        videoFormats.isEmpty() -> "None"
        else -> "Auto (Unknown)"
    }
    val audioValue = metadataAudio
    val subtitleValue = metadataSubtitle

    // ---- Settings panel rows ----
    fun backToCategories(category: SettingsCategory) {
        lastCategory = category
        settingsCategory = null
        interaction++
        queueFocus(panelFocus)
    }

    fun qualityRows(): List<PanelRowData> {
        val rows = mutableListOf(
            PanelRowData(
                key = "quality:auto",
                label = "Auto",
                sublabel = selectedVideoBucket?.let { "Currently $it" },
                selected = !videoOverrideActive,
                attachFocus = !videoOverrideActive,
            ) {
                PlayerOptions.selectQuality(player, defaults, null, -1)
                backToCategories(SettingsCategory.Quality)
            }
        )
        videoFormats
            .sortedWith(compareByDescending<Triple<Tracks.Group, Int, Format>> { it.third.height }
                .thenByDescending { it.third.bitrate })
            .distinctBy {
                if (it.third.width > 0 && it.third.height > 0) {
                    PlayerOptions.qualityLabel(it.third.width, it.third.height)
                } else {
                    "Unknown"
                }
            }
            .forEach { (group, index, format) ->
                val selected = videoOverrideActive && group.isTrackSelected(index)
                rows += PanelRowData(
                    // Identity + index: duplicate buckets/labels can
                    // never collide in the LazyColumn.
                    key = "quality:${group.mediaTrackGroup.id}:$index:${format.id}",
                    label = if (format.width > 0 && format.height > 0) {
                        PlayerOptions.qualityLabel(format.width, format.height)
                    } else {
                        "Unknown"
                    },
                    sublabel = listOfNotNull(
                        if (format.width > 0 && format.height > 0) "${format.width} x ${format.height}" else null,
                        if (format.bitrate > 0) "%.1f Mbps".format(format.bitrate / 1_000_000f) else null,
                    ).joinToString("  ·  ").ifBlank { null },
                    selected = selected,
                    attachFocus = selected,
                ) {
                    PlayerOptions.selectQuality(player, defaults, group, index)
                    backToCategories(SettingsCategory.Quality)
                }
            }
        if (rows.size == 1) {
            rows += PanelRowData(
                key = "quality:none",
                label = if (tracks == null) {
                    "Loading quality options…"
                } else {
                    "No quality options in this stream"
                },
                enabled = false,
            )
        }
        return rows
    }

    fun audioRows(): List<PanelRowData> {
        val formats = audioFormats
        if (formats.isEmpty()) {
            return listOf(
                PanelRowData(
                    key = "audio:none",
                    label = if (tracks == null) {
                        "Loading audio tracks…"
                    } else {
                        "No audio tracks in this stream"
                    },
                    enabled = false,
                    attachFocus = true,
                )
            )
        }
        return formats.mapIndexed { positionInList, (group, index, format) ->
            val selected = group.isTrackSelected(index)
            PanelRowData(
                key = "audio:${group.mediaTrackGroup.id}:$index:${format.id}",
                label = cleanedLanguageName(format.label, format.language),
                sublabel = PlayerOptions.channelLabel(format.channelCount),
                selected = selected,
                attachFocus = selected || (positionInList == 0 && formats.none { it.first.isTrackSelected(it.second) }),
            ) {
                PlayerOptions.selectAudio(player, group, index)
                backToCategories(SettingsCategory.Audio)
            }
        }
    }

    fun soundBoosterRows(): List<PanelRowData> =
        // Include the exact current gain (hold steps by 100 mB) so
        // a row is always checked/focusable.
        (listOf(0, 300, 600, 900, 1_200, 1_500) + boostGainMb)
            .distinct().sorted().map { gainMb ->
            PanelRowData(
                key = "boost:$gainMb",
                label = if (gainMb == 0) "Off" else "Boost +${gainMb / 100} dB",
                sublabel = if (gainMb == 0) {
                    "Hold D-pad Up in the player to boost"
                } else {
                    "Extra gain above the system volume"
                },
                selected = boostGainMb == gainMb,
                attachFocus = boostGainMb == gainMb,
            ) {
                setBoostGain(gainMb)
                backToCategories(SettingsCategory.SoundBooster)
            }
        }

    fun subtitleRows(): List<PanelRowData> {
        // With no subtitle selected (still loading, none available, or
        // selection pending) focus lands on Off -- the one row that is
        // always true -- instead of guessing a language row.
        val hasSelectedSubtitle = subtitlesOffChoice ||
            (!subtitlesOffChoice && externalSelectedLang != null) ||
            (!subtitlesOffChoice && externalSelectedLang == null &&
                textFormats.any { (group, index, _) -> group.isTrackSelected(index) })
        val rows = mutableListOf(
            PanelRowData(
                key = "subtitle:off",
                label = "Off",
                selected = subtitlesOffChoice,
                attachFocus = subtitlesOffChoice || !hasSelectedSubtitle,
            ) {
                subtitlesOffChoice = true
                externalSelectedLang = null
                externalDocument = null
                PlayerOptions.selectSubtitle(player, null, -1)
                backToCategories(SettingsCategory.Subtitles)
            }
        )
        // External ASS subtitles first (primary), then embedded tracks.
        externalOptions.forEachIndexed { optionIndex, option ->
            val selected = !subtitlesOffChoice && option.lang == externalSelectedLang
            rows += PanelRowData(
                key = "subtitle:external:$optionIndex:${option.lang}:${option.url}",
                label = subtitleLangDisplayName(option.lang),
                sublabel = "External",
                selected = selected,
                attachFocus = selected,
            ) {
                subtitlesOffChoice = false
                externalSelectedLang = option.lang
                PlayerOptions.setSubtitlesEnabled(player, false)
                backToCategories(SettingsCategory.Subtitles)
            }
        }
        val formats = textFormats
        formats.forEach { (group, index, format) ->
            val selected = !subtitlesOffChoice && externalSelectedLang == null &&
                group.isTrackSelected(index)
            rows += PanelRowData(
                key = "subtitle:embedded:${group.mediaTrackGroup.id}:$index:${format.id}",
                label = cleanedLanguageName(format.label, format.language),
                sublabel = "Embedded",
                selected = selected,
                attachFocus = selected,
            ) {
                subtitlesOffChoice = false
                externalSelectedLang = null
                externalDocument = null
                PlayerOptions.selectSubtitle(player, group, index)
                backToCategories(SettingsCategory.Subtitles)
            }
        }
        if (externalOptions.isEmpty() && formats.isEmpty()) {
            rows += PanelRowData(
                key = if (externalLoading || tracks == null) {
                    "subtitle:loading"
                } else {
                    "subtitle:none"
                },
                label = if (externalLoading || tracks == null) {
                    "Loading subtitles…"
                } else {
                    "No subtitles for this title"
                },
                enabled = false,
            )
        }
        return rows
    }

    fun speedRows(): List<PanelRowData> = PlayerOptions.speedOptions.map { option ->
        PanelRowData(
            key = "speed:$option",
            label = PlayerOptions.speedLabel(option),
            selected = speed == option,
            attachFocus = speed == option,
        ) {
            speed = option
            PlayerOptions.setSpeed(player, option)
            backToCategories(SettingsCategory.Speed)
        }
    }

    fun aspectRows(): List<PanelRowData> = PlayerOptions.aspectModes.map { mode ->
        PanelRowData(
            key = "aspect:$mode",
            label = mode,
            selected = aspectMode == mode,
            attachFocus = aspectMode == mode,
        ) {
            aspectMode = mode
            backToCategories(SettingsCategory.Aspect)
        }
    }

    fun subtitleSizeRows(): List<PanelRowData> =
        PlayerOptions.subtitleSizes.map { size ->
            PanelRowData(
                key = "subtitle-size:$size",
                label = size,
                selected = subtitleSize == size,
                attachFocus = subtitleSize == size,
            ) {
                subtitleSize = size
                onSubtitleStyleChange(size, subtitlePosition)
                hint = "Subtitle size: $size"
                backToCategories(SettingsCategory.SubtitleSize)
            }
        }

    fun subtitlePositionRows(): List<PanelRowData> =
        PlayerOptions.subtitlePositions.map { position ->
            PanelRowData(
                key = "subtitle-position:$position",
                label = position,
                sublabel = when (position) {
                    "Bottom" -> "Lowest on screen"
                    "Raised" -> "Above the controls"
                    "Center" -> "Middle of the screen"
                    else -> "Near the top"
                },
                selected = subtitlePosition == position,
                attachFocus = subtitlePosition == position,
            ) {
                subtitlePosition = position
                onSubtitleStyleChange(subtitleSize, position)
                hint = "Subtitle position: $position"
                backToCategories(SettingsCategory.SubtitlePosition)
            }
        }

    fun categoryRows(): List<PanelRowData> {
        val focusCategory = lastCategory ?: SettingsCategory.Quality
        fun row(category: SettingsCategory, value: String) = PanelRowData(
            key = "category:${category.name}",
            label = category.title,
            value = value,
            chevron = true,
            attachFocus = category == focusCategory,
        ) {
            lastCategory = category
            settingsCategory = category
            interaction++
            queueFocus(panelFocus)
        }
        return listOfNotNull(
            if (request.episode != null) {
                PanelRowData(
                    key = "category:${SettingsCategory.Episodes.name}",
                    label = SettingsCategory.Episodes.title,
                    value = "S${request.episode.season.toString().padStart(2, '0')} " +
                        "E${request.episode.number}",
                    chevron = true,
                    attachFocus = SettingsCategory.Episodes == focusCategory,
                ) { openEpisodes(fromSettings = true) }
            } else {
                null
            },
            row(SettingsCategory.Quality, qualityValue),
            row(SettingsCategory.Audio, audioValue),
            row(SettingsCategory.SoundBooster, boostLabel()),
            row(SettingsCategory.Subtitles, subtitleValue),
            row(SettingsCategory.Speed, PlayerOptions.speedLabel(speed)),
            row(SettingsCategory.Aspect, aspectMode),
            row(SettingsCategory.SubtitleSize, subtitleSize),
            row(SettingsCategory.SubtitlePosition, subtitlePosition),
        )
    }

    fun panelRows(): List<PanelRowData> {
        val rows = when (settingsCategory) {
            null -> categoryRows()
            // Episodes never render in the side panel; the full-screen
            // Design 7 list owns them (see openEpisodes).
            SettingsCategory.Episodes -> emptyList()
            SettingsCategory.Quality -> qualityRows()
            SettingsCategory.Audio -> audioRows()
            SettingsCategory.SoundBooster -> soundBoosterRows()
            SettingsCategory.Subtitles -> subtitleRows()
            SettingsCategory.Speed -> speedRows()
            SettingsCategory.Aspect -> aspectRows()
            SettingsCategory.SubtitleSize -> subtitleSizeRows()
            SettingsCategory.SubtitlePosition -> subtitlePositionRows()
        }
        // Focus must always have somewhere to land in the panel: if no
        // row claimed it, attach it to the first enabled row (for
        // subtitles that is Off, by design above), else the first row
        // even when disabled -- disabled rows are focusable and show
        // Solid White focus, so focus is never invisible or lost.
        if (rows.none { it.attachFocus }) {
            val index = rows.indexOfFirst { it.enabled }
                .takeIf { it >= 0 } ?: rows.indices.firstOrNull() ?: -1
            if (index >= 0) {
                return rows.mapIndexed { i, row ->
                    if (i == index) row.copy(attachFocus = true) else row
                }
            }
        }
        return rows
    }

    // Safety net: if focus is ever nowhere (panel row below the fold,
    // overlay swap), system Back still steps out one layer instead of
    // exiting the app. Focused keys are consumed by handleKey first,
    // so this never double-fires.
    BackHandler { handleBack() }

    val displayMs = scrubMs ?: position
    val showControlsUi = controlsVisible && !settingsOpen && !episodesOpen && !ended && errorMessage == null

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .focusRequester(rootFocus)
            .onPreviewKeyEvent(::handleKey)
            // Root only takes focus while controls are hidden, so D-pad focus
            // search between controls never lands on the full-screen root.
            .focusable(
                enabled = !controlsVisible && !settingsOpen && !episodesOpen && !ended && errorMessage == null
            ),
    ) {
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    this.player = player
                    useController = false
                    isFocusable = false
                    descendantFocusability = android.view.ViewGroup.FOCUS_BLOCK_DESCENDANTS
                    PlayerOptions.configureView(
                        this, effectiveDefaults,
                        typeface = subtitleTypeface,
                        controlsVisible = showControlsUi,
                        externalActive = externalActive,
                    )
                }
            },
            update = { view ->
                view.resizeMode = PlayerOptions.resizeMode(aspectMode)
                // Embedded caption style reacts to controls visibility,
                // external-subtitle activity and the downloaded BTS font.
                PlayerOptions.configureView(
                    view, effectiveDefaults,
                    typeface = subtitleTypeface,
                    controlsVisible = showControlsUi,
                    externalActive = externalActive,
                )
            },
            modifier = Modifier.fillMaxSize(),
        )

        if (playbackState == Player.STATE_BUFFERING && !ended && errorMessage == null) {
            CircularProgressIndicator(
                color = MxGreen,
                modifier = Modifier.align(Alignment.Center).size(64.dp),
            )
        }

        if (showControlsUi || settingsOpen || episodesOpen) {
            // MX gradients: strong top/bottom, clear middle.
            Box(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(
                        listOf(
                            Color.Black.copy(alpha = 0.72f),
                            Color.Transparent,
                            Color.Transparent,
                            Color.Black.copy(alpha = 0.88f),
                        )
                    )
                )
            )
            Column(
                Modifier.fillMaxSize().padding(horizontal = 44.dp, vertical = 26.dp)
            ) {
                // Top bar: back + title/meta + Quality/Audio/CC/Episodes/More.
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (showControlsUi) {
                        RoundControl(
                            icon = TvIcons.ArrowBack,
                            contentDescription = "Back",
                            size = 48.dp,
                            accent = MxGreen,
                            focusRequester = backFocus,
                            onFocusChanged = { if (it) focusedPlayerControl = "back" },
                            modifier = Modifier.focusGraph(
                                right = qualityFocus,
                                down = muteFocus,
                            ),
                        ) { onBackState.value() }
                        Spacer(Modifier.width(14.dp))
                    }
                    Column(Modifier.weight(1f)) {
                        Text(
                            request.detail.summary.title,
                            color = Color.White,
                            fontSize = 27.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            listOfNotNull(
                                request.episode?.let { episode ->
                                    "S${episode.season.toString().padStart(2, '0')} " +
                                        "Episode ${episode.number}"
                                },
                                "Audio: $metadataAudio",
                                "Sub: $metadataSubtitle",
                                "Res. $metadataResolution",
                            ).joinToString("  ·  "),
                            color = Color.White.copy(alpha = 0.72f),
                            fontSize = 15.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (isLive) {
                        Box(
                            Modifier.background(MxGreen, RoundedCornerShape(4.dp))
                                .padding(horizontal = 10.dp, vertical = 3.dp)
                        ) {
                            Text(
                                "LIVE",
                                color = Color.Black,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                        Spacer(Modifier.width(14.dp))
                    }
                    if (showControlsUi) {
                        PillControl(
                            label = metadataResolution,
                            accent = MxGreen,
                            icon = TvIcons.HighQuality,
                            selected = videoOverrideActive,
                            focusRequester = qualityFocus,
                            onFocusChanged = { if (it) focusedPlayerControl = "quality" },
                            modifier = Modifier.focusGraph(
                                left = backFocus,
                                right = audioFocus,
                                down = boostFocus,
                            ),
                        ) { openSettings(SettingsCategory.Quality, qualityFocus) }
                        Spacer(Modifier.width(10.dp))
                        RoundControl(
                            icon = TvIcons.Headphones,
                            contentDescription = "Audio",
                            size = 48.dp,
                            accent = MxGreen,
                            focusRequester = audioFocus,
                            onFocusChanged = { if (it) focusedPlayerControl = "audio" },
                            modifier = Modifier.focusGraph(
                                left = qualityFocus,
                                right = ccFocus,
                                down = boostFocus,
                            ),
                        ) { openSettings(SettingsCategory.Audio, audioFocus) }
                        Spacer(Modifier.width(10.dp))
                        RoundControl(
                            icon = TvIcons.ClosedCaption,
                            contentDescription = "Subtitles",
                            size = 48.dp,
                            accent = MxGreen,
                            selected = subtitlesOn,
                            focusRequester = ccFocus,
                            onFocusChanged = { if (it) focusedPlayerControl = "cc" },
                            modifier = Modifier.focusGraph(
                                left = audioFocus,
                                right = if (request.episode != null) {
                                    episodesTopFocus
                                } else {
                                    settingsFocus
                                },
                                down = boostFocus,
                            ),
                        ) { openSettings(SettingsCategory.Subtitles, ccFocus) }
                        if (request.episode != null) {
                            Spacer(Modifier.width(10.dp))
                            RoundControl(
                                icon = TvIcons.PlaylistPlay,
                                contentDescription = "Episodes",
                                size = 48.dp,
                                accent = MxGreen,
                                focusRequester = episodesTopFocus,
                                onFocusChanged = { if (it) focusedPlayerControl = "episodesTop" },
                                modifier = Modifier.focusGraph(
                                    left = ccFocus,
                                    right = settingsFocus,
                                    down = boostFocus,
                                ),
                            ) { openEpisodes(returnFocus = episodesTopFocus) }
                        }
                        Spacer(Modifier.width(10.dp))
                        RoundControl(
                            icon = TvIcons.MoreVert,
                            contentDescription = "More options",
                            size = 48.dp,
                            accent = MxGreen,
                            focusRequester = settingsFocus,
                            onFocusChanged = { if (it) focusedPlayerControl = "settings" },
                            modifier = Modifier.focusGraph(
                                left = if (request.episode != null) {
                                    episodesTopFocus
                                } else {
                                    ccFocus
                                },
                                down = boostFocus,
                            ),
                        ) { openSettings(null, settingsFocus) }
                    }
                }

                if (showControlsUi) {
                    Spacer(Modifier.height(12.dp))
                    // Quick pills: mute (direct SVG swap), speed, booster.
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        RoundControl(
                            icon = if (muted) TvIcons.VolumeOff else TvIcons.VolumeUp,
                            contentDescription = if (muted) "Unmute" else "Mute",
                            size = 48.dp,
                            accent = MxGreen,
                            selected = muted,
                            focusRequester = muteFocus,
                            onFocusChanged = { if (it) focusedPlayerControl = "mute" },
                            modifier = Modifier.focusGraph(
                                right = quickSpeedFocus,
                                up = backFocus,
                                down = seekFocus,
                            ),
                        ) { toggleMute() }
                        Spacer(Modifier.width(10.dp))
                        PillControl(
                            label = if (okHoldActive) {
                                "2X"
                            } else if (speed == 1f) {
                                "1X"
                            } else {
                                "${speed.toString().trimEnd('0').trimEnd('.')}X"
                            },
                            accent = MxGreen,
                            icon = null,
                            selected = speed != 1f || okHoldActive,
                            focusRequester = quickSpeedFocus,
                            onFocusChanged = { if (it) focusedPlayerControl = "quickSpeed" },
                            modifier = Modifier.focusGraph(
                                left = muteFocus,
                                right = boostFocus,
                                up = backFocus,
                                down = seekFocus,
                            ),
                        ) { openSettings(SettingsCategory.Speed, quickSpeedFocus) }
                        Spacer(Modifier.width(10.dp))
                        PillControl(
                            label = if (boostGainMb > 0) boostLabel() else "Boost",
                            accent = MxGreen,
                            icon = TvIcons.GraphicEq,
                            selected = boostGainMb > 0,
                            focusRequester = boostFocus,
                            onFocusChanged = { if (it) focusedPlayerControl = "boost" },
                            modifier = Modifier.focusGraph(
                                left = quickSpeedFocus,
                                up = qualityFocus,
                                down = seekFocus,
                            ),
                        ) { openSettings(SettingsCategory.SoundBooster, boostFocus) }
                    }

                    Spacer(Modifier.weight(1f))

                    // Seek preview while scrubbing (sprite frame + time).
                    val scrub = scrubMs
                    if (scrub != null && duration > 0) {
                        SeekPreview(
                            fraction = scrub.toFloat() / duration,
                            cue = findSpriteCue(spriteCues, scrub / 1000.0),
                            spriteImageUrl = spriteImageUrl,
                            sheetWidth = spriteCues.maxOfOrNull { (it.x ?: 0) + (it.width ?: 0) } ?: 0,
                            sheetHeight = spriteCues.maxOfOrNull { (it.y ?: 0) + (it.height ?: 0) } ?: 0,
                            timeLabel = fmtTime(scrub),
                        )
                        Spacer(Modifier.height(10.dp))
                    }

                    // Seek row: current time | green bar | duration.
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            fmtTime(displayMs),
                            color = if (seekFocused || scrubMs != null) {
                                MxGreen
                            } else {
                                Color.White
                            },
                            fontSize = 16.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Spacer(Modifier.width(14.dp))
                        SeekBar(
                            displayMs = displayMs,
                            durationMs = duration,
                            bufferedMs = buffered,
                            scrubbing = scrubMs != null,
                            focused = seekFocused,
                            accent = MxGreen,
                            focusRequester = seekFocus,
                            onFocusChanged = { seekFocused = it; if (it) focusedPlayerControl = "seek" },
                            onOk = { togglePlay() },
                            modifier = Modifier.weight(1f).focusGraph(
                                up = boostFocus,
                                down = playFocus,
                            ),
                        )
                        Spacer(Modifier.width(14.dp))
                        Text(
                            if (duration > 0) fmtTime(duration) else "LIVE",
                            color = Color.White.copy(alpha = 0.75f),
                            fontSize = 16.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }

                    Spacer(Modifier.height(8.dp))
                    // Bottom bar: episodes | centre transport | speed+resizer.
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Row(
                            Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (request.episode != null) {
                                RoundControl(
                                    icon = TvIcons.PlaylistPlay,
                                    contentDescription = "Episodes",
                                    size = 52.dp,
                                    accent = MxGreen,
                                    focusRequester = episodesBottomFocus,
                                    onFocusChanged = { if (it) focusedPlayerControl = "episodesBottom" },
                                    modifier = Modifier.focusGraph(
                                        right = rewindFocus,
                                        up = seekFocus,
                                    ),
                                ) { openEpisodes(returnFocus = episodesBottomFocus) }
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            RoundControl(
                                TvIcons.Replay10,
                                "Back 10 seconds",
                                52.dp,
                                MxGreen,
                                focusRequester = rewindFocus,
                                onFocusChanged = { if (it) focusedPlayerControl = "rewind" },
                                modifier = Modifier.focusGraph(
                                    left = if (request.episode != null) {
                                        episodesBottomFocus
                                    } else {
                                        null
                                    },
                                    right = if (previousEpisode != null) {
                                        previousFocus
                                    } else {
                                        playFocus
                                    },
                                    up = seekFocus,
                                ),
                            ) { seekRelative(-10_000) }
                            previousEpisode?.let { previous ->
                                Spacer(Modifier.width(12.dp))
                                RoundControl(
                                    TvIcons.SkipPrevious,
                                    "Previous episode",
                                    52.dp,
                                    MxGreen,
                                    focusRequester = previousFocus,
                                    onFocusChanged = { if (it) focusedPlayerControl = "previous" },
                                    modifier = Modifier.focusGraph(
                                        left = rewindFocus,
                                        right = playFocus,
                                        up = seekFocus,
                                    ),
                                ) { playEpisode(previous) }
                            }
                            Spacer(Modifier.width(16.dp))
                            RoundControl(
                                icon = if (isPlaying) TvIcons.Pause else TvIcons.PlayArrow,
                                contentDescription = if (isPlaying) "Pause" else "Play",
                                size = 72.dp,
                                accent = MxGreen,
                                focusRequester = playFocus,
                                onFocusChanged = { if (it) focusedPlayerControl = "play" },
                                halo = true,
                                modifier = Modifier.focusGraph(
                                    left = if (previousEpisode != null) {
                                        previousFocus
                                    } else {
                                        rewindFocus
                                    },
                                    right = if (nextEpisode != null) {
                                        nextFocus
                                    } else {
                                        forwardFocus
                                    },
                                    up = seekFocus,
                                ),
                            ) { togglePlay() }
                            nextEpisode?.let { next ->
                                Spacer(Modifier.width(16.dp))
                                RoundControl(
                                    TvIcons.SkipNext,
                                    "Next episode",
                                    52.dp,
                                    MxGreen,
                                    focusRequester = nextFocus,
                                    onFocusChanged = { if (it) focusedPlayerControl = "next" },
                                    modifier = Modifier.focusGraph(
                                        left = playFocus,
                                        right = forwardFocus,
                                        up = seekFocus,
                                    ),
                                ) { playEpisode(next) }
                            }
                            Spacer(Modifier.width(12.dp))
                            RoundControl(
                                TvIcons.Forward10,
                                "Forward 10 seconds",
                                52.dp,
                                MxGreen,
                                focusRequester = forwardFocus,
                                onFocusChanged = { if (it) focusedPlayerControl = "forward" },
                                modifier = Modifier.focusGraph(
                                    left = if (nextEpisode != null) {
                                        nextFocus
                                    } else {
                                        playFocus
                                    },
                                    right = bottomSpeedFocus,
                                    up = seekFocus,
                                ),
                            ) { seekRelative(10_000) }
                        }
                        Row(
                            Modifier.weight(1f),
                            horizontalArrangement = Arrangement.End,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            PillControl(
                                label = "Speed",
                                accent = MxGreen,
                                icon = null,
                                selected = speed != 1f || okHoldActive,
                                focusRequester = bottomSpeedFocus,
                                onFocusChanged = { if (it) focusedPlayerControl = "bottomSpeed" },
                                modifier = Modifier.focusGraph(
                                    left = forwardFocus,
                                    right = resizerFocus,
                                    up = seekFocus,
                                ),
                            ) { openSettings(SettingsCategory.Speed, bottomSpeedFocus) }
                            Spacer(Modifier.width(12.dp))
                            // Resizer: direct SVG + badge swap, no dialog.
                            PillControl(
                                label = when (aspectMode) {
                                    "Fill" -> "CROP"
                                    "Zoom" -> "ZOOM"
                                    else -> "FIT"
                                },
                                accent = MxGreen,
                                icon = when (aspectMode) {
                                    "Fill" -> TvIcons.AspectCrop
                                    "Zoom" -> TvIcons.AspectZoom
                                    else -> TvIcons.AspectFit
                                },
                                selected = aspectMode != "Fit",
                                focusRequester = resizerFocus,
                                onFocusChanged = { if (it) focusedPlayerControl = "resizer" },
                                modifier = Modifier.focusGraph(
                                    left = bottomSpeedFocus,
                                    up = seekFocus,
                                ),
                            ) { cycleAspect() }
                        }
                    }
                }
            }
        }

        // External ASS subtitles above the video and controls gradient
        // (below hint/settings/end overlays); bottom dialogue lifts
        // above the controls while they are shown.
        if (externalActive) {
            AssSubtitleOverlay(
                document = externalDocument,
                positionMs = position,
                sizeMultiplier = PlayerOptions.subtitleSizeMultiplier(subtitleSize),
                bottomLiftFraction = PlayerOptions.subtitlePositionLift(subtitlePosition) +
                    if (showControlsUi) 0.14f else 0f,
                modifier = Modifier.fillMaxSize(),
            )
        }

        hint?.let { message ->
            Box(
                Modifier.align(Alignment.BottomCenter).padding(bottom = 150.dp)
                    .background(Color.Black.copy(alpha = 0.85f), RoundedCornerShape(presetCorner(20.dp)))
                    .padding(horizontal = 20.dp, vertical = 10.dp)
            ) {
                Text(message, color = Color.White, fontSize = 16.sp)
            }
        }

        // Temporary 2x indicator while OK is held.
        if (okHoldActive) {
            Box(
                Modifier.align(Alignment.TopCenter).padding(top = 36.dp)
                    .background(Color.Black.copy(alpha = 0.85f), RoundedCornerShape(presetCorner(20.dp)))
                    .padding(horizontal = 22.dp, vertical = 10.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = TvIcons.Forward10,
                        contentDescription = null,
                        tint = MxGreen,
                        modifier = Modifier.size(22.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "2X",
                        color = MxGreen, fontSize = 19.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "Hold OK",
                        color = Color.White, fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }

        // Sound-booster feedback while holding D-pad Up/Down.
        volumeOverlay?.let { message ->
            Box(
                Modifier.align(Alignment.TopCenter)
                    .padding(top = if (okHoldActive) 92.dp else 36.dp)
                    .background(Color.Black.copy(alpha = 0.85f), RoundedCornerShape(presetCorner(20.dp)))
                    .padding(horizontal = 22.dp, vertical = 10.dp)
            ) {
                Text(
                    message, color = Color.White, fontSize = 17.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }

        if (settingsOpen) {
            key(settingsPanelSession, settingsCategory) {
                SettingsPanel(
                    title = settingsCategory?.title ?: "Settings",
                    rows = panelRows(),
                    accent = MxGreen,
                    panelFocus = panelFocus,
                    modifier = Modifier.align(Alignment.CenterEnd)
                        .fillMaxHeight()
                        .width(400.dp),
                )
            }
        }

        // Design 7 Cinema + Min: full-screen hero + thumbnail strip.
        AnimatedVisibility(
            visible = episodesOpen,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.fillMaxSize(),
        ) {
            EpisodesCinemaList(
                episodes = allEpisodes,
                current = request.episode,
                season = episodesSeason,
                sheetFocus = episodesFocus,
                onSeasonChange = { season ->
                    // Focus stays on the season chip; Down enters the strip.
                    episodesSeason = season
                    interaction++
                },
                onClose = { closeEpisodes() },
                onSelect = { episode -> playEpisode(episode) },
            )
        }

        if (ended && errorMessage == null) {
            EndedOverlay(
                showTitle = request.detail.summary.title,
                nextEpisode = nextEpisode,
                countdown = if (autoNext && !countdownCancelled && hasNext) countdown ?: 5 else null,
                accent = MxGreen,
                focusRequester = endedFocus,
                onPlayNext = { goNext() },
                onCancelCountdown = {
                    countdownCancelled = true
                    queueFocus(endedFocus)
                },
                onReplay = {
                    ended = false
                    countdownCancelled = false
                    player.seekTo(0)
                    player.play()
                    showControls(playFocus)
                },
                onBack = { onBackState.value() },
            )
        }

        errorMessage?.let { message ->
            Box(
                Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.8f))
                    .tvModalFocusTrap(),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("Playback error", color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(10.dp))
                    Text(
                        message,
                        color = Color.White.copy(alpha = 0.75f),
                        fontSize = 16.sp,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 80.dp),
                    )
                    Spacer(Modifier.height(24.dp))
                    Row {
                        PlayerButton(
                            "Retry",
                            accent,
                            focusRequester = errorFocus,
                            modifier = Modifier.focusGraph(right = errorBackFocus),
                        ) {
                            errorMessage = null
                            player.setMediaItem(MediaItem.fromUri(request.url), position)
                            player.prepare()
                            player.playWhenReady = true
                            showControls(playFocus)
                        }
                        Spacer(Modifier.width(12.dp))
                        PlayerButton(
                            "Back",
                            accent,
                            focusRequester = errorBackFocus,
                            modifier = Modifier.focusGraph(left = errorFocus),
                        ) { onBackState.value() }
                    }
                }
            }
        }
    }
}

/**
 * Explicit D-pad graph edge for one player control: each direction
 * either names its exact neighbour or cancels (edge of the graph).
 * Spatial search alone jumped between top/quick/seek/bottom rows
 * unpredictably; the graph makes every move deterministic. Lazy
 * surfaces (panel rows, episode strip) keep spatial movement inside
 * the list and only pin their edges, so off-screen items still scroll
 * into composition on focus.
 */
private fun Modifier.focusGraph(
    left: FocusRequester? = null,
    right: FocusRequester? = null,
    up: FocusRequester? = null,
    down: FocusRequester? = null,
): Modifier = focusProperties {
    this.left = left ?: FocusRequester.Cancel
    this.right = right ?: FocusRequester.Cancel
    this.up = up ?: FocusRequester.Cancel
    this.down = down ?: FocusRequester.Cancel
}

/**
 * Click handling that also activates on DPAD_CENTER / ENTER, which Compose's
 * [clickable] alone does not guarantee on TV remotes.
 */
@Composable
internal fun Modifier.tvClickable(onClick: () -> Unit): Modifier {
    val interactionSource = remember { MutableInteractionSource() }
    return this
        .onPreviewKeyEvent { event ->
            val code = event.nativeKeyEvent.keyCode
            val activate = code == AndroidKeyEvent.KEYCODE_DPAD_CENTER ||
                code == AndroidKeyEvent.KEYCODE_ENTER ||
                code == AndroidKeyEvent.KEYCODE_NUMPAD_ENTER
            when {
                !activate -> false
                event.type == KeyEventType.KeyDown -> {
                    if (event.nativeKeyEvent.repeatCount == 0) onClick()
                    true
                }
                event.type == KeyEventType.KeyUp -> true
                else -> false
            }
        }
        .clickable(interactionSource = interactionSource, indication = null, onClick = onClick)
}

/** Shared TV button (also used by the other screens). */
@Composable
fun PlayerButton(
    label: String,
    accent: Color,
    selected: Boolean = false,
    focusRequester: FocusRequester? = null,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (focused) 1.05f else 1f, label = "playerButtonScale")
    Box(
        modifier
            .graphicsLayer(scaleX = scale, scaleY = scale)
            .background(
                when {
                    // Solid White focus: white fill, black text, no ring/box.
                    focused -> Color.White
                    selected -> MxGreen.copy(alpha = 0.35f)
                    else -> Color.White.copy(alpha = 0.14f)
                },
                RoundedCornerShape(presetCorner(10.dp)),
            )
            .then(focusRequester?.let { Modifier.focusRequester(it) } ?: Modifier)
            .onFocusChanged { focused = it.isFocused }
            .tvClickable(onClick)
            .padding(horizontal = 18.dp, vertical = 10.dp),
    ) {
        Text(
            label,
            color = if (focused) Color.Black else Color.White,
            fontSize = 16.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

/**
 * Round MX-style control with a real vector icon ([TvIcons]).
 * Solid White focus: focused fills white with a black icon, no ring
 * or box; unfocused is a translucent dark disc. [halo] is the centre
 * Play button (translucent white halo ring while unfocused).
 * [selected] draws the MX green underline (e.g. subtitles on).
 */
@Composable
private fun RoundControl(
    icon: ImageVector,
    contentDescription: String,
    size: Dp,
    accent: Color,
    selected: Boolean = false,
    focusRequester: FocusRequester? = null,
    halo: Boolean = false,
    modifier: Modifier = Modifier,
    onFocusChanged: (Boolean) -> Unit = {},
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (focused) 1.1f else 1f, label = "roundControlScale")
    Box(
        modifier
            .size(size)
            .graphicsLayer(scaleX = scale, scaleY = scale)
            .background(
                when {
                    focused -> Color.White
                    halo -> Color.White.copy(alpha = 0.28f)
                    else -> Color.Black.copy(alpha = 0.5f)
                },
                CircleShape,
            )
            .then(focusRequester?.let { Modifier.focusRequester(it) } ?: Modifier)
            .onFocusChanged { focused = it.isFocused; onFocusChanged(it.isFocused) }
            .tvClickable(onClick),
        contentAlignment = Alignment.Center,
    ) {
        if (halo && !focused) {
            Box(
                Modifier.size(size * 0.72f)
                    .border(2.dp, Color.White, CircleShape)
            )
        }
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = if (focused) Color.Black else Color.White,
            modifier = Modifier.size(size * 0.54f),
        )
        if (selected) {
            Box(
                Modifier.align(Alignment.BottomCenter)
                    .padding(bottom = size * 0.1f)
                    .width(size * 0.34f)
                    .height(3.dp)
                    .background(MxGreen, RoundedCornerShape(2.dp))
            )
        }
    }
}

/**
 * MX pill (quality / speed / booster / resizer). Solid White focus:
 * white fill, black icon/text, no ring/box. [selected] shows the MX
 * green dot. Icon may be null for text-only pills (Speed / 1X).
 */
@Composable
private fun PillControl(
    label: String,
    accent: Color,
    icon: ImageVector? = TvIcons.HighQuality,
    selected: Boolean = false,
    focusRequester: FocusRequester? = null,
    modifier: Modifier = Modifier,
    onFocusChanged: (Boolean) -> Unit = {},
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (focused) 1.07f else 1f, label = "pillScale")
    Box(
        modifier
            .height(48.dp)
            .graphicsLayer(scaleX = scale, scaleY = scale)
            .background(
                if (focused) Color.White else Color.Black.copy(alpha = 0.5f),
                RoundedCornerShape(24.dp),
            )
            .then(focusRequester?.let { Modifier.focusRequester(it) } ?: Modifier)
            .onFocusChanged { focused = it.isFocused; onFocusChanged(it.isFocused) }
            .tvClickable(onClick)
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = label,
                    tint = if (focused) Color.Black else Color.White,
                    modifier = Modifier.size(22.dp),
                )
                Spacer(Modifier.width(7.dp))
            }
            Text(
                label,
                color = if (focused) Color.Black else Color.White,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
            )
            if (selected) {
                Spacer(Modifier.width(7.dp))
                Box(Modifier.size(8.dp).background(MxGreen, CircleShape))
            }
        }
    }
}

/**
 * MX green seek bar. Focus never draws a box around the row: the
 * track thickens, the white thumb grows with a green centre, and
 * the caller turns the current time green.
 */
@Composable
private fun SeekBar(
    displayMs: Long,
    durationMs: Long,
    bufferedMs: Long,
    scrubbing: Boolean,
    focused: Boolean,
    accent: Color,
    focusRequester: FocusRequester,
    onFocusChanged: (Boolean) -> Unit,
    onOk: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val fraction = if (durationMs > 0) (displayMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
    val bufferedFraction =
        if (durationMs > 0) (bufferedMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
    val barHeight = if (focused || scrubbing) 7.dp else 4.dp
    val thumbSize = if (focused || scrubbing) 20.dp else 13.dp
    BoxWithConstraints(
        modifier
            .height(32.dp)
            .focusRequester(focusRequester)
            .onFocusChanged { onFocusChanged(it.isFocused) }
            .onPreviewKeyEvent { event ->
                val code = event.nativeKeyEvent.keyCode
                val activate = code == AndroidKeyEvent.KEYCODE_DPAD_CENTER ||
                    code == AndroidKeyEvent.KEYCODE_ENTER ||
                    code == AndroidKeyEvent.KEYCODE_NUMPAD_ENTER
                if (activate && event.type == KeyEventType.KeyDown &&
                    event.nativeKeyEvent.repeatCount == 0
                ) {
                    onOk()
                    true
                } else {
                    false
                }
            }
            .focusable(),
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(
            Modifier.fillMaxWidth().height(barHeight)
                .background(Color.White.copy(alpha = 0.32f), RoundedCornerShape(presetCorner(3.dp)))
        )
        Box(
            Modifier.fillMaxWidth(bufferedFraction).height(barHeight)
                .background(Color.White.copy(alpha = 0.55f), RoundedCornerShape(presetCorner(3.dp)))
        )
        Box(
            Modifier.fillMaxWidth(fraction).height(barHeight)
                .background(accent, RoundedCornerShape(presetCorner(3.dp)))
        )
        Box(
            Modifier
                .offset(x = (maxWidth - thumbSize) * fraction)
                .size(thumbSize)
                .background(Color.White, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            if (focused || scrubbing) {
                Box(Modifier.size(thumbSize * 0.45f).background(MxGreen, CircleShape))
            }
        }
    }
}

/** Scrub preview: sprite.vtt frame when available, otherwise time only. */
@Composable
private fun SeekPreview(
    fraction: Float,
    cue: SpriteCue?,
    spriteImageUrl: String,
    sheetWidth: Int = 0,
    sheetHeight: Int = 0,
    timeLabel: String,
    modifier: Modifier = Modifier,
) {
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val bubbleWidth = if (cue != null) 192.dp else 112.dp
        Column(
            Modifier
                .offset(x = (maxWidth - bubbleWidth) * fraction.coerceIn(0f, 1f))
                .width(bubbleWidth)
                .background(Color.Black.copy(alpha = 0.88f), RoundedCornerShape(presetCorner(10.dp)))
                .border(1.dp, Color.White.copy(alpha = 0.25f), RoundedCornerShape(presetCorner(10.dp)))
                .padding(6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (cue != null) {
                SpriteCueImage(
                    cue = cue,
                    fallbackImageUrl = spriteImageUrl,
                    sheetWidth = sheetWidth,
                    sheetHeight = sheetHeight,
                    modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f)
                        .clip(RoundedCornerShape(presetCorner(6.dp))),
                )
            }
            Text(
                timeLabel,
                color = Color.White,
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(top = 5.dp, bottom = 2.dp),
            )
        }
    }
}

/**
 * Design 7 Cinema + Min (Md.'s pick), full-screen over the player:
 * S01/S02 season filter + NOW readout on top, a hero for the focused
 * episode (S01 · 48 min over "Episode X"), then a six-card thumbnail
 * strip labelled "EP X · 48 min". Only the episode's own
 * thumbnailUrl is ever shown -- without one, hero and card are clean
 * number tiles (no screenshot/poster fallback, no check mark).
 * D-pad Left/Right moves through the strip and the hero follows;
 * Up reaches the season chips, OK plays, Back/close returns.
 */
@Composable
private fun EpisodesCinemaList(
    episodes: List<Episode>,
    current: Episode?,
    season: Int,
    sheetFocus: FocusRequester,
    onSeasonChange: (Int) -> Unit,
    onClose: () -> Unit,
    onSelect: (Episode) -> Unit,
) {
    val seasons = remember(episodes) { episodes.map { it.season }.distinct().sorted() }
    val seasonEpisodes = remember(episodes, season) {
        episodes.filter { it.season == season }
            .distinctBy { it.number }.sortedBy { it.number }
    }
    val initialEpisode = seasonEpisodes.firstOrNull { episode ->
        current != null && episode.season == current.season &&
            episode.number == current.number
    } ?: seasonEpisodes.firstOrNull()
    var focusedEpisode by remember(season, current?.season, current?.number) {
        mutableStateOf(initialEpisode)
    }
    val heroEpisode = focusedEpisode?.takeIf { it.season == season } ?: initialEpisode
    // The entry focus requester stays frozen on the card that was
    // current when the list opened; it must not chase the focused card
    // (that re-attached the requester on every Left/Right move). Every
    // other card owns a stable requester by episode identity.
    val initialEpisodeKey = remember(current?.season, current?.number) {
        initialEpisode?.let { "${it.season}-${it.number}" }
    }
    val cardFocusRequesters = remember { mutableMapOf<String, FocusRequester>() }
    val chipFocusRequesters = remember { mutableMapOf<Int, FocusRequester>() }
    val closeFocus = remember { FocusRequester() }
    val seasonInitialIndex = seasonEpisodes.indexOfFirst { episode ->
        current != null && episode.season == current.season &&
            episode.number == current.number
    }.coerceAtLeast(0)
    val stripState = rememberLazyListState()
    // Scroll only on open / season change, to the season's initial card
    // (the playing episode even in a 99-episode season). Focus moves
    // inside the strip let the LazyRow bring cards into view itself;
    // re-scrolling on every focus change fought the user's position.
    LaunchedEffect(season) {
        if (seasonEpisodes.isNotEmpty()) {
            runCatching {
                stripState.scrollToItem((seasonInitialIndex - 2).coerceAtLeast(0))
            }
        }
    }
    Column(
        Modifier
            .fillMaxSize()
            .background(Color(0xE6040608))
            .tvModalFocusTrap()
            .padding(horizontal = 48.dp, vertical = 30.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            LazyRow(
                userScrollEnabled = false,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.weight(1f),
            ) {
                itemsIndexed(seasons, key = { _, item -> item }) { index, item ->
                    SeasonChip(
                        label = "S${item.toString().padStart(2, '0')}",
                        selected = item == season,
                        focusRequester = chipFocusRequesters.getOrPut(item) {
                            FocusRequester()
                        },
                        modifier = Modifier.focusProperties {
                            up = FocusRequester.Cancel
                            if (index == 0) left = FocusRequester.Cancel
                            if (index == seasons.lastIndex) right = closeFocus
                            // Down stays spatial: it enters the strip
                            // at the visible card, hero follows.
                        },
                    ) { onSeasonChange(item) }
                }
            }
            current?.let { playing ->
                Row(
                    Modifier
                        .background(Color.Black.copy(alpha = 0.38f), RoundedCornerShape(999.dp))
                        .border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(999.dp))
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(9.dp).background(MxGreen, CircleShape))
                    Spacer(Modifier.width(9.dp))
                    Text(
                        "NOW  S${playing.season.toString().padStart(2, '0')} · EP ${playing.number}",
                        color = Color(0xFFDFE7EC),
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                    )
                }
                Spacer(Modifier.width(14.dp))
            }
            var closeFocused by remember { mutableStateOf(false) }
            Box(
                Modifier
                    .focusProperties {
                        up = FocusRequester.Cancel
                        right = FocusRequester.Cancel
                    }
                    .focusRequester(closeFocus)
                    .size(48.dp)
                    .background(
                        if (closeFocused) Color.White else Color.Black.copy(alpha = 0.42f),
                        CircleShape,
                    )
                    .border(
                        1.dp,
                        if (closeFocused) Color.White else Color.White.copy(alpha = 0.24f),
                        CircleShape,
                    )
                    .onFocusChanged { closeFocused = it.isFocused }
                    .tvClickable(onClose),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    "×",
                    color = if (closeFocused) Color.Black else Color.White,
                    fontSize = 26.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
        Spacer(Modifier.height(20.dp))
        if (seasonEpisodes.isEmpty() || heroEpisode == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    "No episodes in this season",
                    color = Color.White.copy(alpha = 0.65f),
                    fontSize = 19.sp,
                )
            }
        } else {
            // Hero: focused episode thumbnail (or number tile) only.
            Box(
                Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .clip(RoundedCornerShape(presetCorner(18.dp)))
                    .background(Color(0xFF15181D))
                    .border(
                        1.dp,
                        Color.White.copy(alpha = 0.12f),
                        RoundedCornerShape(presetCorner(18.dp)),
                    )
            ) {
                EpisodeThumbnail(heroEpisode, numberFontSize = 84)
                Box(
                    Modifier.fillMaxSize().background(
                        Brush.verticalGradient(
                            listOf(Color.Transparent, Color.Black.copy(alpha = 0.78f)),
                            startY = 120f,
                        )
                    )
                )
                Column(
                    Modifier.align(Alignment.BottomStart)
                        .padding(horizontal = 34.dp, vertical = 26.dp)
                ) {
                    Text(
                        buildString {
                            append("S${heroEpisode.season.toString().padStart(2, '0')}")
                            episodeMinuteLabel(heroEpisode).takeIf { it.isNotBlank() }
                                ?.let { append("  ·  $it") }
                        },
                        color = Color(0xFFC8D3DB),
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    Spacer(Modifier.height(4.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "Episode ${heroEpisode.number}",
                            color = Color.White,
                            fontSize = 42.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                        )
                        if (current != null &&
                            heroEpisode.season == current.season &&
                            heroEpisode.number == current.number
                        ) {
                            Spacer(Modifier.width(14.dp))
                            NowPill()
                        }
                    }
                }
            }
            Spacer(Modifier.height(20.dp))
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val cardWidth = (maxWidth - 70.dp) / 6
                LazyRow(
                    state = stripState,
                    userScrollEnabled = false,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    itemsIndexed(
                        seasonEpisodes,
                        key = { _, episode -> "${episode.season}-${episode.number}" },
                    ) { _, episode ->
                        val episodeKey = "${episode.season}-${episode.number}"
                        EpisodeCinemaCard(
                            episode = episode,
                            isCurrent = current != null &&
                                episode.season == current.season &&
                                episode.number == current.number,
                            focusRequester = if (episodeKey == initialEpisodeKey) {
                                sheetFocus
                            } else {
                                cardFocusRequesters.getOrPut(episodeKey) {
                                    FocusRequester()
                                }
                            },
                            onFocusChanged = { focused ->
                                if (focused) focusedEpisode = episode
                            },
                            modifier = Modifier.width(cardWidth)
                                .focusProperties {
                                    down = FocusRequester.Cancel
                                    // Left/Right/Up stay spatial so the
                                    // lazy strip scrolls cards into
                                    // composition and Up reaches the
                                    // visible season chip / close.
                                },
                        ) { onSelect(episode) }
                    }
                }
            }
        }
    }
}

/** "48m" / "1h 5m" / "48 min" -> "48 min" / "65 min"; "" when unknown. */
private fun episodeMinuteLabel(episode: Episode): String {
    val raw = episode.duration.trim().lowercase(Locale.US)
    if (raw.isBlank()) return ""
    Regex("""^(\d+)\s*(?:min|mins|minute|minutes|m)$""").matchEntire(raw)?.let {
        return "${it.groupValues[1]} min"
    }
    val hours = Regex("""(\d+)\s*h""").find(raw)?.groupValues?.get(1)?.toIntOrNull() ?: 0
    val minutes = Regex("""(\d+)\s*m""").find(raw)?.groupValues?.get(1)?.toIntOrNull() ?: 0
    val total = hours * 60 + minutes
    return if (total > 0) "$total min" else episode.duration.trim()
}

@Composable
private fun NowPill() {
    Row(
        Modifier.background(MxGreen, RoundedCornerShape(999.dp))
            .padding(horizontal = 11.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(7.dp).background(Color(0xFF06130A), CircleShape))
        Spacer(Modifier.width(6.dp))
        Text(
            "NOW",
            color = Color(0xFF06130A),
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
        )
    }
}

/** thumbnailUrl only; blank means a clean number tile, never a fallback. */
@Composable
private fun EpisodeThumbnail(episode: Episode, numberFontSize: Int) {
    if (episode.thumbnailUrl.isNotBlank()) {
        AsyncImage(
            model = episode.thumbnailUrl,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize().background(Color(0xFF15181D)),
        )
    } else {
        Box(
            Modifier.fillMaxSize().background(
                Brush.linearGradient(
                    listOf(Color(0xFF1B1F26), Color(0xFF101318))
                )
            ),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                episode.number.toString().padStart(2, '0'),
                color = Color(0xFFAEB9C2),
                fontSize = numberFontSize.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun SeasonChip(
    label: String,
    selected: Boolean,
    focusRequester: FocusRequester? = null,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (focused) 1.05f else 1f, label = "seasonChipScale")
    Box(
        modifier
            .height(46.dp)
            .graphicsLayer(scaleX = scale, scaleY = scale)
            .background(
                when {
                    focused -> Color.White
                    selected -> MxGreen
                    else -> Color.White.copy(alpha = 0.08f)
                },
                RoundedCornerShape(999.dp),
            )
            .border(
                1.dp,
                if (focused || selected) Color.Transparent else Color.White.copy(alpha = 0.18f),
                RoundedCornerShape(999.dp),
            )
            .then(focusRequester?.let { Modifier.focusRequester(it) } ?: Modifier)
            .onFocusChanged { focused = it.isFocused }
            .tvClickable(onClick)
            .padding(horizontal = 22.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            color = if (focused || selected) Color(0xFF06130A) else Color.White,
            fontSize = 16.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
        )
    }
}

@Composable
private fun EpisodeCinemaCard(
    episode: Episode,
    isCurrent: Boolean,
    focusRequester: FocusRequester? = null,
    onFocusChanged: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (focused) 1.035f else 1f, label = "episodeCardScale")
    Column(
        modifier
            .graphicsLayer(scaleX = scale, scaleY = scale)
            .then(focusRequester?.let { Modifier.focusRequester(it) } ?: Modifier)
            .onFocusChanged {
                focused = it.isFocused
                onFocusChanged(it.isFocused)
            }
            .tvClickable(onClick)
    ) {
        Box(
            Modifier.fillMaxWidth().height(104.dp)
                .clip(RoundedCornerShape(presetCorner(14.dp)))
                .background(Color(0xFF15181D))
                .border(
                    if (focused) 3.dp else 1.dp,
                    if (focused) Color.White else Color.White.copy(alpha = 0.10f),
                    RoundedCornerShape(presetCorner(14.dp)),
                )
        ) {
            EpisodeThumbnail(episode, numberFontSize = 38)
        }
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "EP ${episode.number}",
                color = Color(0xFF93A1AC),
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
            )
            episodeMinuteLabel(episode).takeIf { it.isNotBlank() }?.let { minute ->
                Text(
                    "  ·  $minute",
                    color = Color(0xFF93A1AC),
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                )
            }
            if (isCurrent) {
                Spacer(Modifier.width(7.dp))
                NowPill()
            }
        }
    }
}

/**
 * Right-side settings panel (Quality/Audio/CC/Speed/Boost/More).
 *
 * The caller keys this panel by open-session + category, so [listState]
 * and the initial row reset exactly when the panel opens or the
 * category changes -- never on recomposition. Rows are rebuilt on
 * every position tick; keying the scroll effect on the row list (the
 * old behaviour) scrolled the panel back to the selected row while
 * the user was navigating. Row identity is [PanelRowData.key]
 * (track group + index + format id for duplicate labels), so focused
 * state survives rebuilds.
 */
@Composable
private fun SettingsPanel(
    title: String,
    rows: List<PanelRowData>,
    accent: Color,
    panelFocus: FocusRequester,
    modifier: Modifier = Modifier,
) {
    // Frozen at first composition for this session/category: later
    // track arrivals must not move the entry requester under the user.
    val initialRowKey = remember {
        rows.firstOrNull { it.attachFocus }?.key
            ?: rows.firstOrNull { it.enabled }?.key
            ?: rows.firstOrNull()?.key
    }
    val rowFocusRequesters = remember { mutableMapOf<String, FocusRequester>() }
    // If the initial row disappears (tracks changed), fall back to the
    // row that now claims focus so panelFocus is never unattached.
    val entryRowKey = if (rows.any { it.key == initialRowKey }) {
        initialRowKey
    } else {
        rows.firstOrNull { it.attachFocus }?.key
            ?: rows.firstOrNull { it.enabled }?.key
            ?: rows.firstOrNull()?.key
    }
    Column(
        modifier
            .background(Color(0xF2161616))
            .tvModalFocusTrap()
            .padding(horizontal = 28.dp, vertical = 36.dp)
    ) {
        Text(title, color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(4.dp))
        Text(
            "Press Back to return",
            color = Color.White.copy(alpha = 0.55f),
            fontSize = 14.sp,
        )
        Spacer(Modifier.height(20.dp))
        val listState = rememberLazyListState()
        // The entry row may start below the fold (9 category rows at TV
        // density); scroll it into composition once, on open only.
        LaunchedEffect(Unit) {
            val index = rows.indexOfFirst { it.key == entryRowKey }
            if (index > 0) runCatching { listState.scrollToItem(index) }
        }
        LazyColumn(
            state = listState,
            userScrollEnabled = false,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            itemsIndexed(rows, key = { _, row -> row.key }) { index, row ->
                PanelRow(
                    row = row,
                    accent = accent,
                    focusRequester = if (row.key == entryRowKey) {
                        panelFocus
                    } else {
                        rowFocusRequesters.getOrPut(row.key) { FocusRequester() }
                    },
                    isFirst = index == 0,
                    isLast = index == rows.lastIndex,
                )
            }
        }
    }
}

@Composable
private fun PanelRow(
    row: PanelRowData,
    accent: Color,
    focusRequester: FocusRequester,
    isFirst: Boolean,
    isLast: Boolean,
) {
    var focused by remember { mutableStateOf(false) }
    Row(
        Modifier
            .fillMaxWidth()
            // Solid White focus for every row, disabled included: a
            // disabled row that can hold focus must show it.
            .background(
                if (focused) Color.White else Color.Transparent,
                RoundedCornerShape(presetCorner(10.dp)),
            )
            .focusProperties {
                left = FocusRequester.Cancel
                right = FocusRequester.Cancel
                if (isFirst) up = FocusRequester.Cancel
                if (isLast) down = FocusRequester.Cancel
                // Middle Up/Down stay spatial so the LazyColumn
                // scrolls off-screen rows into composition.
            }
            .focusRequester(focusRequester)
            .onFocusChanged { focused = it.isFocused }
            .then(
                if (row.enabled) {
                    Modifier.tvClickable(row.action)
                } else {
                    // Focusable but inert: D-pad can land here (and
                    // see Solid White) instead of escaping the panel.
                    Modifier.focusable()
                }
            )
            .padding(horizontal = 16.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(30.dp), contentAlignment = Alignment.Center) {
            if (row.selected) {
                Icon(
                    imageVector = TvIcons.Check,
                    contentDescription = "Selected",
                    tint = MxGreen,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
        Column(Modifier.weight(1f)) {
            Text(
                row.label,
                color = when {
                    focused && row.enabled -> Color.Black
                    focused -> Color.Black.copy(alpha = 0.55f)
                    row.enabled -> Color.White
                    else -> Color.White.copy(alpha = 0.45f)
                },
                fontSize = 18.sp,
                fontWeight = if (row.selected) FontWeight.Bold else FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            row.sublabel?.let { sublabel ->
                Text(
                    sublabel,
                    color = if (focused) {
                        Color.Black.copy(alpha = 0.6f)
                    } else {
                        Color.White.copy(alpha = 0.55f)
                    },
                    fontSize = 14.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        row.value?.let { value ->
            Text(
                value,
                color = if (focused) Color.Black.copy(alpha = 0.7f) else Color.White.copy(alpha = 0.65f),
                fontSize = 16.sp,
                maxLines = 1,
            )
        }
        if (row.chevron) {
            Icon(
                imageVector = TvIcons.ArrowDropDown,
                contentDescription = null,
                tint = if (focused) Color.Black else Color.White.copy(alpha = 0.65f),
                modifier = Modifier.padding(start = 8.dp).size(24.dp)
                    .graphicsLayer(rotationZ = -90f),
            )
        }
    }
}

/** End screen: Up Next text card with auto-next countdown, or Finished. */
@Composable
private fun EndedOverlay(
    showTitle: String,
    nextEpisode: Episode?,
    countdown: Int?,
    accent: Color,
    focusRequester: FocusRequester,
    onPlayNext: () -> Unit,
    onCancelCountdown: () -> Unit,
    onReplay: () -> Unit,
    onBack: () -> Unit,
) {
    val cancelFocus = remember { FocusRequester() }
    val replayFocus = remember { FocusRequester() }
    val backFocus = remember { FocusRequester() }
    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.78f))
            .tvModalFocusTrap(),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            if (nextEpisode != null) {
                Text(
                    if (countdown != null) "Up next in $countdown" else "Up next",
                    color = Color.White.copy(alpha = 0.85f),
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                )
                Spacer(Modifier.height(14.dp))
                // Text-only next-episode card (no thumbnail fallback).
                Column(
                    Modifier.width(340.dp)
                        .background(Color.Black.copy(alpha = 0.55f), RoundedCornerShape(presetCorner(12.dp)))
                        .border(1.dp, Color.White.copy(alpha = 0.22f), RoundedCornerShape(presetCorner(12.dp)))
                        .padding(horizontal = 22.dp, vertical = 18.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "Episode ${nextEpisode.number}",
                            color = Color.White,
                            fontSize = 26.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        Spacer(Modifier.width(10.dp))
                        Box(
                            Modifier.background(MxGreen, RoundedCornerShape(presetCorner(4.dp)))
                                .padding(horizontal = 8.dp, vertical = 2.dp)
                        ) {
                            Text(
                                "NEXT",
                                color = Color.Black,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "$showTitle S${nextEpisode.season.toString().padStart(2, '0')}",
                        color = Color.White.copy(alpha = 0.8f),
                        fontSize = 17.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (nextEpisode.duration.isNotBlank()) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            nextEpisode.duration,
                            color = Color.White.copy(alpha = 0.65f),
                            fontSize = 15.sp,
                            maxLines = 1,
                        )
                    }
                }
                Spacer(Modifier.height(24.dp))
                Row {
                    PlayerButton(
                        if (countdown != null) "Play now" else "Play next episode",
                        accent,
                        focusRequester = focusRequester,
                        modifier = Modifier.focusGraph(
                            right = if (countdown != null) cancelFocus else replayFocus,
                        ),
                    ) { onPlayNext() }
                    Spacer(Modifier.width(12.dp))
                    if (countdown != null) {
                        PlayerButton(
                            "Cancel autoplay",
                            accent,
                            focusRequester = cancelFocus,
                            modifier = Modifier.focusGraph(
                                left = focusRequester,
                                right = replayFocus,
                            ),
                        ) { onCancelCountdown() }
                        Spacer(Modifier.width(12.dp))
                    }
                    PlayerButton(
                        "Replay",
                        accent,
                        focusRequester = replayFocus,
                        modifier = Modifier.focusGraph(
                            left = if (countdown != null) cancelFocus else focusRequester,
                            right = backFocus,
                        ),
                    ) { onReplay() }
                    Spacer(Modifier.width(12.dp))
                    PlayerButton(
                        "Back",
                        accent,
                        focusRequester = backFocus,
                        modifier = Modifier.focusGraph(left = replayFocus),
                    ) { onBack() }
                }
            } else {
                Text("Finished", color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(24.dp))
                Row {
                    PlayerButton(
                        "Replay",
                        accent,
                        focusRequester = focusRequester,
                        modifier = Modifier.focusGraph(right = backFocus),
                    ) { onReplay() }
                    Spacer(Modifier.width(12.dp))
                    PlayerButton(
                        "Back",
                        accent,
                        focusRequester = backFocus,
                        modifier = Modifier.focusGraph(left = focusRequester),
                    ) { onBack() }
                }
            }
        }
    }
}

private fun fmtTime(ms: Long): String {
    if (ms <= 0) return "0:00"
    val totalSec = ms / 1000
    val h = totalSec / 3600
    val m = (totalSec % 3600) / 60
    val s = totalSec % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

// ---- cleaned track language names (metadata + settings values) ----

/**
 * Language names/codes as they should read on screen. Bangla is always
 * "Bangla" (bn / ben / Bengali), never Locale's "Bengali". Ambiguous
 * two-letter codes that are also English words ("or", "as", "it") are
 * deliberately absent: they still resolve through [languageNameFromCode]
 * when they arrive as a real language field, but a label token must not
 * turn "Signs or Songs" into Odia.
 */
private val languageDisplayNames = mapOf(
    "bangla" to "Bangla", "bengali" to "Bangla",
    "bn" to "Bangla", "ben" to "Bangla",
    "english" to "English", "en" to "English", "eng" to "English",
    "hindi" to "Hindi", "hi" to "Hindi", "hin" to "Hindi",
    "urdu" to "Urdu", "ur" to "Urdu", "urd" to "Urdu",
    "arabic" to "Arabic", "ara" to "Arabic",
    "tamil" to "Tamil", "ta" to "Tamil", "tam" to "Tamil",
    "telugu" to "Telugu", "te" to "Telugu", "tel" to "Telugu",
    "malayalam" to "Malayalam", "ml" to "Malayalam", "mal" to "Malayalam",
    "kannada" to "Kannada", "kn" to "Kannada", "kan" to "Kannada",
    "marathi" to "Marathi", "mr" to "Marathi", "mar" to "Marathi",
    "punjabi" to "Punjabi", "pa" to "Punjabi", "pan" to "Punjabi",
    "gujarati" to "Gujarati", "gu" to "Gujarati", "guj" to "Gujarati",
    "odia" to "Odia", "oriya" to "Odia", "ori" to "Odia",
    "assamese" to "Assamese", "asm" to "Assamese",
    "nepali" to "Nepali", "ne" to "Nepali", "nep" to "Nepali",
    "sinhala" to "Sinhala", "si" to "Sinhala", "sin" to "Sinhala",
    "persian" to "Persian", "farsi" to "Persian", "per" to "Persian",
    "turkish" to "Turkish", "tr" to "Turkish", "tur" to "Turkish",
    "korean" to "Korean", "ko" to "Korean", "kor" to "Korean",
    "japanese" to "Japanese", "ja" to "Japanese", "jpn" to "Japanese",
    "chinese" to "Chinese", "zh" to "Chinese", "zho" to "Chinese",
    "indonesian" to "Indonesian", "ind" to "Indonesian",
    "malay" to "Malay", "ms" to "Malay", "msa" to "Malay",
    "thai" to "Thai", "th" to "Thai", "tha" to "Thai",
    "vietnamese" to "Vietnamese", "vi" to "Vietnamese", "vie" to "Vietnamese",
    "spanish" to "Spanish", "es" to "Spanish", "spa" to "Spanish",
    "french" to "French", "fr" to "French", "fra" to "French",
    "german" to "German", "de" to "German", "deu" to "German",
    "portuguese" to "Portuguese", "pt" to "Portuguese", "por" to "Portuguese",
    "russian" to "Russian", "ru" to "Russian", "rus" to "Russian",
    "italian" to "Italian", "ita" to "Italian",
    "dutch" to "Dutch", "nl" to "Dutch", "nld" to "Dutch",
    "polish" to "Polish", "pl" to "Polish", "pol" to "Polish",
    "ukrainian" to "Ukrainian", "uk" to "Ukrainian", "ukr" to "Ukrainian",
    "filipino" to "Filipino", "fil" to "Filipino",
    "tagalog" to "Tagalog", "tl" to "Tagalog", "tgl" to "Tagalog",
    "burmese" to "Burmese", "mya" to "Burmese",
    "khmer" to "Khmer", "km" to "Khmer", "khm" to "Khmer",
    "lao" to "Lao", "lo" to "Lao",
    "amharic" to "Amharic", "amh" to "Amharic",
    "swahili" to "Swahili", "sw" to "Swahili", "swa" to "Swahili",
    "hebrew" to "Hebrew", "heb" to "Hebrew",
    "greek" to "Greek", "el" to "Greek", "ell" to "Greek",
    "czech" to "Czech", "cs" to "Czech", "ces" to "Czech",
    "hungarian" to "Hungarian", "hu" to "Hungarian", "hun" to "Hungarian",
    "romanian" to "Romanian", "ro" to "Romanian", "ron" to "Romanian",
    "swedish" to "Swedish", "sv" to "Swedish", "swe" to "Swedish",
    "norwegian" to "Norwegian", "nor" to "Norwegian",
    "danish" to "Danish", "da" to "Danish", "dan" to "Danish",
    "finnish" to "Finnish", "fi" to "Finnish", "fin" to "Finnish",
    "bulgarian" to "Bulgarian", "bg" to "Bulgarian", "bul" to "Bulgarian",
    "croatian" to "Croatian", "hr" to "Croatian", "hrv" to "Croatian",
    "serbian" to "Serbian", "sr" to "Serbian", "srp" to "Serbian",
    "slovak" to "Slovak", "sk" to "Slovak", "slk" to "Slovak",
    "slovenian" to "Slovenian", "sl" to "Slovenian", "slv" to "Slovenian",
    "estonian" to "Estonian", "et" to "Estonian", "est" to "Estonian",
    "latvian" to "Latvian", "lv" to "Latvian", "lav" to "Latvian",
    "lithuanian" to "Lithuanian", "lt" to "Lithuanian", "lit" to "Lithuanian",
    "kazakh" to "Kazakh", "kk" to "Kazakh", "kaz" to "Kazakh",
    "uzbek" to "Uzbek", "uz" to "Uzbek", "uzb" to "Uzbek",
    "azerbaijani" to "Azerbaijani", "az" to "Azerbaijani", "aze" to "Azerbaijani",
    "georgian" to "Georgian", "ka" to "Georgian", "kat" to "Georgian",
    "armenian" to "Armenian", "hy" to "Armenian", "hye" to "Armenian",
    "pashto" to "Pashto", "ps" to "Pashto", "pus" to "Pashto",
    "kurdish" to "Kurdish", "ku" to "Kurdish", "kur" to "Kurdish",
    "mongolian" to "Mongolian", "mn" to "Mongolian", "mon" to "Mongolian",
)

/** Words that describe a track, not a language ("Audio 1", "Track 2"). */
private val genericTrackWords = setOf(
    "audio", "track", "subtitle", "subtitles", "text", "unknown", "und",
    "default", "main", "stereo", "mono", "commentary", "original",
    "dubbed", "dub", "aac", "ac3", "eac3", "dts", "opus", "mp3", "flac",
    "forced", "sdh", "cc", "full", "signs", "songs", "language",
)

/** Display name for a real language field ("bn"/"ben"/"bn-BD" -> "Bangla"). */
private fun languageNameFromCode(language: String?): String? {
    val raw = language?.trim()?.lowercase(Locale.US).orEmpty()
    if (raw.isBlank() || raw == "und" || raw == "unknown") return null
    languageDisplayNames[raw]?.let { return it }
    languageDisplayNames[raw.substringBefore('-').substringBefore('_')]
        ?.let { return it }
    val normalized = PlayerOptions.normalizedLanguage(raw) ?: return null
    // A long word is a name, not a code; the label path handles names.
    if (normalized.length > 3) return null
    val name = runCatching {
        Locale.forLanguageTag(normalized).getDisplayLanguage(Locale.ENGLISH)
    }.getOrNull()
    // An unrecognized code displays as itself; that is not a language.
    if (name.isNullOrBlank() || name.equals(normalized, ignoreCase = true)) {
        return null
    }
    return name.replaceFirstChar { it.titlecase(Locale.ENGLISH) }
}

/**
 * Display name from a stream label: a known language anywhere in the
 * label wins ("Bangla AAC 5.1" -> "Bangla", "Track 2 - Hindi" ->
 * "Hindi"); a generic label ("Audio 1") yields null so the caller can
 * fall back to the language field, then "Unknown". A single remaining
 * meaningful word is taken as the authored language name ("Yoruba").
 */
private fun languageNameFromLabel(label: String?): String? {
    val tokens = label?.lowercase(Locale.US)
        ?.split(Regex("[^a-z]+"))
        ?.filter { it.isNotEmpty() }
        .orEmpty()
    if (tokens.isEmpty()) return null
    for (token in tokens) {
        languageDisplayNames[token]?.let { return it }
    }
    val meaningful = tokens.filterNot { it in genericTrackWords }
    return if (meaningful.size == 1) {
        meaningful[0].replaceFirstChar { it.titlecase(Locale.ENGLISH) }
    } else {
        null
    }
}

/**
 * The one cleaned language label used by the metadata line, the
 * settings category values and the audio/subtitle rows: the track's
 * actual language field first, then a language named in its label,
 * then "Unknown". Generic labels never surface.
 */
private fun cleanedLanguageName(label: String?, language: String?): String =
    languageNameFromCode(language)
        ?: languageNameFromLabel(label)
        ?: "Unknown"

// ---- external subtitle helpers (ported from the phone player) ----

/**
 * Auto-pick an external subtitle: [preferredCode] first when given, then
 * Bangla, then English, then the first option.
 */
private fun pickExternalSubtitle(
    options: List<ExternalSubtitle>,
    preferredCode: String?,
): ExternalSubtitle? {
    if (options.isEmpty()) return null
    val preferred = PlayerOptions.normalizedLanguage(preferredCode)
    return options.firstOrNull { preferred != null && subtitleLangCode(it.lang) == preferred }
        ?: options.firstOrNull { subtitleLangCode(it.lang) == "bn" }
        ?: options.firstOrNull { subtitleLangCode(it.lang) == "en" }
        ?: options.first()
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
            PlayerOptions.normalizedLanguage(cleaned)
        } else {
            null
        }
    }
}

/**
 * External subtitle language as displayed: "bn"/"ben"/"Bengali" all
 * read "Bangla", a generic value reads "Unknown" -- the same cleaned
 * label as embedded tracks, metadata and settings values.
 */
private fun subtitleLangDisplayName(lang: String): String =
    cleanedLanguageName(label = lang, language = lang)

private val subtitleHttpClient: OkHttpClient = TvTrust.builder()
    .connectTimeout(15, TimeUnit.SECONDS)
    .readTimeout(20, TimeUnit.SECONDS)
    .build()

/**
 * Reads .ass text from a local path / file:// URL, or downloads it over
 * HTTP with a disk cache (filesDir/subtitle_cache) so replays and the
 * next episode do not refetch.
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
        File(context.filesDir, "subtitle_cache_v2").apply { mkdirs() },
        "$digest.ass",
    )
    val cacheFresh = cacheFile.isFile && cacheFile.length() > 0L &&
        System.currentTimeMillis() - cacheFile.lastModified() < 7L * 24 * 3600 * 1000
    if (cacheFresh) {
        val cached = cacheFile.readText()
        if (cached.contains("[Events]") || cached.contains("Dialogue:")) return cached
        cacheFile.delete() // poisoned cache: refetch below
    }
    val request = Request.Builder().url(url).build()
    val text = subtitleHttpClient.newCall(request).execute().use { response ->
        if (!response.isSuccessful) {
            error("Subtitle download failed: HTTP ${response.code}")
        }
        response.body?.string() ?: error("Empty subtitle response")
    }
    if (text.contains("[Events]") || text.contains("Dialogue:")) {
        runCatching {
            val tmp = File(cacheFile.parentFile, cacheFile.name + ".tmp")
            tmp.writeText(text)
            if (!tmp.renameTo(cacheFile)) {
                cacheFile.writeText(text)
                tmp.delete()
            }
        }
    }
    return text
}
