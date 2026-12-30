package com.clypzo.tv

import android.content.Context
import android.media.AudioManager
import android.media.audiofx.LoudnessEnhancer
import android.view.KeyEvent as AndroidKeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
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

private enum class SettingsCategory(val title: String) {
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
 * YouTube Android TV style player.
 *
 * D-pad model: with controls hidden, Left/Right starts scrubbing (accent
 * seek bar + preview bubble), OK pauses/plays and shows controls, Up shows
 * controls, and Down shows controls plus the Up Next text-card shelf (the
 * only way the shelf appears; it never rides along with the controls and
 * takes no space while closed). Holding D-pad Up/Down is the sound
 * booster: Up raises the system volume first, then adds LoudnessEnhancer
 * gain up to +15 dB; Down removes boost first, then lowers the volume.
 * A short press keeps its normal controls / Up Next behaviour. With
 * controls shown, focus moves normally
 * between the shelf (when open), seek bar and round controls; on the seek
 * bar Left/Right scrubs, OK commits the seek (or toggles play when not
 * scrubbing). Back steps out one layer at a time: settings options ->
 * settings -> close panel -> cancel scrub -> close Up Next shelf -> hide
 * controls -> exit. Controls carry no focus tooltips/labels.
 *
 * Subtitles: external ASS subtitles (manifest lookup by the detail's
 * admin-bound subtitleKey, else title; auto Bangla > English > first)
 * render in [AssSubtitleOverlay] above the player and hide the native
 * subtitle view; embedded tracks are the fallback (preferred bn/en +
 * undetermined, force-selected on tracksChanged). Both use the BTSPro-Sub
 * font, downloaded at runtime and cached (no font binary is bundled).
 *
 * [onPlayEpisode] is optional: when the caller wires it, any Up Next card
 * can be played directly; without it only the immediate next episode is
 * playable (via [onNextEpisode]) and later cards explain the order.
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
    // Up Next shelf: opened only by D-pad Down while controls are hidden.
    var upNextVisible by remember { mutableStateOf(false) }
    var upNextFocusedIndex by remember { mutableIntStateOf(-1) }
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

    val rootFocus = remember { FocusRequester() }
    val playFocus = remember { FocusRequester() }
    val seekFocus = remember { FocusRequester() }
    val settingsFocus = remember { FocusRequester() }
    val upNextFocus = remember { FocusRequester() }
    val panelFocus = remember { FocusRequester() }
    val endedFocus = remember { FocusRequester() }
    val errorFocus = remember { FocusRequester() }
    var pendingFocus by remember { mutableStateOf<FocusRequester?>(null) }
    LaunchedEffect(pendingFocus) {
        val target = pendingFocus ?: return@LaunchedEffect
        // Retry until the target is composed/attached (settings
        // panel rows below the fold attach late); one silent failure
        // used to leave focus nowhere with no way back.
        repeat(12) {
            delay(60)
            if (runCatching { target.requestFocus() }.isSuccess) {
                if (pendingFocus == target) pendingFocus = null
                return@LaunchedEffect
            }
        }
        if (pendingFocus == target) pendingFocus = null
    }

    // Episodes after the current one, in play order (playable only).
    val upcoming = remember(request.detail, request.episode) {
        val current = request.episode ?: return@remember emptyList()
        request.detail.episodes
            .filter { it.m3u8Url.isNotBlank() }
            .sortedWith(compareBy({ it.season }, { it.number }))
            .filter { it.season > current.season || (it.season == current.season && it.number > current.number) }
    }
    val nextEpisode = upcoming.firstOrNull()
    val hasNext = nextEpisode != null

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
        if (focus == null && !controlsVisible) pendingFocus = playFocus
        controlsVisible = true
        interaction++
        if (focus != null) pendingFocus = focus
    }
    fun hideControls() {
        seekFocused = false
        controlsVisible = false
        upNextVisible = false
        upNextFocusedIndex = -1
        pendingFocus = rootFocus
    }
    fun togglePlay() {
        if (player.isPlaying) player.pause() else player.play()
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
        upNextVisible = false // scrub preview replaces the shelf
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
    fun openSettings(category: SettingsCategory?) {
        settingsOpen = true
        settingsCategory = category
        if (category != null) lastCategory = category
        controlsVisible = true
        interaction++
        pendingFocus = panelFocus
    }
    fun closeSettings() {
        settingsOpen = false
        settingsCategory = null
        interaction++
        pendingFocus = settingsFocus
    }
    fun handleBack() {
        when {
            settingsCategory != null -> {
                lastCategory = settingsCategory
                settingsCategory = null
                pendingFocus = panelFocus
            }
            settingsOpen -> closeSettings()
            scrubMs != null -> {
                scrubMs = null
                scrubRepeat = 0
            }
            upNextVisible -> {
                // Close only the shelf; controls stay, focus recovers to Play.
                upNextVisible = false
                upNextFocusedIndex = -1
                interaction++
                pendingFocus = playFocus
            }
            errorMessage != null -> onBackState.value()
            ended -> onBackState.value()
            controlsVisible -> hideControls()
            else -> onBackState.value()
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
        ended = false
        countdown = null
        countdownCancelled = false
        scrubMs = null
        upNextVisible = false
        lastForcedSubtitleKey = null
        settingsOpen = false
        settingsCategory = null
        errorMessage = null
        tracks = null
        isPlaying = false
        isLive = false
        seekFocused = false
        upNextFocusedIndex = -1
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
                    scrubMs = null
                    seekFocused = false
                    upNextVisible = false
                    upNextFocusedIndex = -1
                    controlsVisible = true
                    pendingFocus = endedFocus
                }
            }
            override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                errorMessage = error.localizedMessage ?: error.errorCodeName
                settingsOpen = false
                settingsCategory = null
                scrubMs = null
                seekFocused = false
                upNextVisible = false
                upNextFocusedIndex = -1
                controlsVisible = true
                pendingFocus = errorFocus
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

    // Auto-hide controls; never while paused, scrubbing, in settings or ended.
    LaunchedEffect(controlsVisible, settingsOpen, isPlaying, scrubMs, ended, errorMessage, upNextVisible, upNextFocusedIndex, interaction) {
        // Never auto-hide while browsing the shelf; once focus leaves it
        // for the controls, the normal timer (and shelf close) applies.
        if (controlsVisible && !settingsOpen && isPlaying && scrubMs == null && !ended && errorMessage == null && !(upNextVisible && upNextFocusedIndex >= 0)) {
            delay(5_000)
            hideControls()
        }
    }

    // Auto-next countdown on the end screen (cancellable).
    LaunchedEffect(ended, autoNext, hasNext, countdownCancelled, settingsOpen, errorMessage) {
        if (ended && autoNext && hasNext && !countdownCancelled &&
            !settingsOpen && errorMessage == null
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

    // Remember the subtitle language so the CC toggle can restore it.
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
    // between tracksChanged events (CC toggle, picking a subtitle row,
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
        if (event.type == KeyEventType.KeyUp) {
            // Swallow releases for keys we act on at KeyDown, so the focused
            // button / activity does not also react.
            return code == AndroidKeyEvent.KEYCODE_BACK ||
                code == AndroidKeyEvent.KEYCODE_DPAD_CENTER ||
                code == AndroidKeyEvent.KEYCODE_ENTER ||
                code == AndroidKeyEvent.KEYCODE_NUMPAD_ENTER
        }
        if (event.type != KeyEventType.KeyDown) return false
        interaction++
        val repeat = event.nativeKeyEvent.repeatCount > 0
        return when (code) {
            AndroidKeyEvent.KEYCODE_BACK, AndroidKeyEvent.KEYCODE_ESCAPE -> {
                if (!repeat) handleBack()
                true
            }
            AndroidKeyEvent.KEYCODE_DPAD_CENTER,
            AndroidKeyEvent.KEYCODE_ENTER,
            AndroidKeyEvent.KEYCODE_NUMPAD_ENTER -> when {
                repeat -> true
                scrubMs != null && !ended && errorMessage == null && !settingsOpen -> {
                    commitScrub()
                    true
                }
                !controlsVisible && !settingsOpen && !ended && errorMessage == null -> {
                    togglePlay()
                    showControls(playFocus)
                    true
                }
                else -> false // focused control handles it
            }
            AndroidKeyEvent.KEYCODE_DPAD_LEFT, AndroidKeyEvent.KEYCODE_DPAD_RIGHT -> {
                val direction = if (code == AndroidKeyEvent.KEYCODE_DPAD_LEFT) -1 else 1
                when {
                    settingsOpen || ended || errorMessage != null -> false
                    !controlsVisible -> {
                        showControls(seekFocus)
                        scrubBy(direction)
                        true
                    }
                    seekFocused -> {
                        scrubBy(direction)
                        true
                    }
                    else -> false // move focus between controls / cards
                }
            }
            AndroidKeyEvent.KEYCODE_DPAD_UP, AndroidKeyEvent.KEYCODE_DPAD_DOWN -> when {
                // Sound booster: holding Up/Down (key repeats) ramps the
                // volume / boost. The first press keeps its normal job
                // (show controls / open Up Next / move focus), so a tap
                // never changes the volume by accident.
                event.nativeKeyEvent.repeatCount >= 2 &&
                    !settingsOpen && !ended && errorMessage == null -> {
                    adjustVolume(if (code == AndroidKeyEvent.KEYCODE_DPAD_UP) 1 else -1)
                    true
                }
                // Second tick of a hold: swallow it so holding for
                // the booster never leaks a focus move first.
                event.nativeKeyEvent.repeatCount == 1 &&
                    !settingsOpen && !ended && errorMessage == null -> true
                !controlsVisible && !settingsOpen && !ended && errorMessage == null -> {
                    if (repeat) return true // holding the key must not re-open/move
                    // Down is the only way the Up Next shelf appears, and
                    // only from hidden controls; Up/OK/Left/Right show the
                    // controls alone, with the shelf collapsed.
                    if (code == AndroidKeyEvent.KEYCODE_DPAD_DOWN && upcoming.isNotEmpty()) {
                        upNextVisible = true
                        showControls(upNextFocus)
                    } else {
                        showControls(playFocus)
                    }
                    true
                }
                else -> {
                    if (scrubMs != null) commitScrub()
                    false // move focus
                }
            }
            // Remote volume keys share the booster: at max volume, more
            // Volume Up adds boost; Volume Down removes boost first.
            AndroidKeyEvent.KEYCODE_VOLUME_UP -> {
                adjustVolume(1)
                true
            }
            AndroidKeyEvent.KEYCODE_VOLUME_DOWN -> {
                adjustVolume(-1)
                true
            }
            AndroidKeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> {
                if (!repeat) {
                    togglePlay()
                    showControls(null)
                }
                true
            }
            AndroidKeyEvent.KEYCODE_MEDIA_PLAY -> {
                player.play()
                showControls(null)
                true
            }
            AndroidKeyEvent.KEYCODE_MEDIA_PAUSE -> {
                player.pause()
                showControls(null)
                true
            }
            AndroidKeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> {
                seekRelative(10_000)
                true
            }
            AndroidKeyEvent.KEYCODE_MEDIA_REWIND -> {
                seekRelative(-10_000)
                true
            }
            AndroidKeyEvent.KEYCODE_MEDIA_NEXT -> {
                if (hasNext && !repeat) goNext()
                true
            }
            AndroidKeyEvent.KEYCODE_MEDIA_PREVIOUS -> {
                player.seekTo(0)
                showControls(null)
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

    fun selectedFormat(type: Int): Format? =
        trackFormats(type).firstOrNull { (group, index, _) -> group.isTrackSelected(index) }?.third

    val params = player.trackSelectionParameters
    val videoOverrideActive = tracks?.groups?.any {
        it.type == C.TRACK_TYPE_VIDEO && params.overrides.containsKey(it.mediaTrackGroup)
    } == true
    val hasTextTracks = trackFormats(C.TRACK_TYPE_TEXT).isNotEmpty()
    val externalActive = externalDocument != null && !subtitlesOffChoice
    // CC state follows the track actually showing: external document /
    // selection, or the selected embedded text track.
    val subtitlesOn = !subtitlesOffChoice &&
        (externalActive || externalSelectedLang != null ||
            selectedFormat(C.TRACK_TYPE_TEXT) != null)
    val selectedVideoBucket = selectedFormat(C.TRACK_TYPE_VIDEO)
        ?.let { PlayerOptions.qualityLabel(it.width, it.height) }
    val qualityValue = when {
        videoOverrideActive -> selectedVideoBucket ?: "Manual"
        selectedVideoBucket != null -> "Auto ($selectedVideoBucket)"
        else -> "Auto"
    }
    val audioValue = selectedFormat(C.TRACK_TYPE_AUDIO)
        ?.let { PlayerOptions.languageLabel(it.label, it.language, "Audio") } ?: "Auto"
    val subtitleValue = when {
        subtitlesOffChoice -> "Off"
        externalSelectedLang != null -> subtitleLangDisplayName(externalSelectedLang!!)
        else -> selectedFormat(C.TRACK_TYPE_TEXT)
            ?.let { PlayerOptions.languageLabel(it.label, it.language, "Subtitles") }
            ?: if (externalLoading) "Loading" else "Auto"
    }

    fun toggleSubtitles() {
        if (externalOptions.isEmpty() && !hasTextTracks && !externalLoading) {
            hint = "No subtitles for this title"
            return
        }
        if (subtitlesOn) {
            subtitlesOffChoice = true
            externalSelectedLang = null
            externalDocument = null
            PlayerOptions.setSubtitlesEnabled(player, false)
            hint = "Subtitles off"
        } else {
            subtitlesOffChoice = false
            // External first (Bangla > English > first); embedded is the
            // fallback, force-selected by the ensure effect / tracksChanged.
            val external = pickExternalSubtitle(externalOptions, null)
            if (external != null) {
                externalSelectedLang = external.lang
                hint = "Subtitles: ${subtitleLangDisplayName(external.lang)}"
            } else {
                lastForcedSubtitleKey = null
                PlayerOptions.setSubtitlesEnabled(player, true)
                hint = "Subtitles on"
            }
        }
        interaction++
    }

    // ---- Settings panel rows ----
    fun backToCategories(category: SettingsCategory) {
        lastCategory = category
        settingsCategory = null
        interaction++
        pendingFocus = panelFocus
    }

    fun qualityRows(): List<PanelRowData> {
        val rows = mutableListOf(
            PanelRowData(
                label = "Auto",
                sublabel = selectedVideoBucket?.let { "Currently $it" },
                selected = !videoOverrideActive,
                attachFocus = !videoOverrideActive,
            ) {
                PlayerOptions.selectQuality(player, defaults, null, -1)
                backToCategories(SettingsCategory.Quality)
            }
        )
        trackFormats(C.TRACK_TYPE_VIDEO)
            .sortedWith(compareByDescending<Triple<Tracks.Group, Int, Format>> { it.third.height }
                .thenByDescending { it.third.bitrate })
            .distinctBy { PlayerOptions.qualityLabel(it.third.width, it.third.height) }
            .forEach { (group, index, format) ->
                val selected = videoOverrideActive && group.isTrackSelected(index)
                rows += PanelRowData(
                    label = PlayerOptions.qualityLabel(format.width, format.height),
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
            rows += PanelRowData(label = "No quality options in this stream", enabled = false)
        }
        return rows
    }

    fun audioRows(): List<PanelRowData> {
        val formats = trackFormats(C.TRACK_TYPE_AUDIO)
        if (formats.isEmpty()) {
            return listOf(PanelRowData(label = "No audio tracks in this stream", enabled = false, attachFocus = true))
        }
        return formats.mapIndexed { positionInList, (group, index, format) ->
            val selected = group.isTrackSelected(index)
            PanelRowData(
                label = PlayerOptions.languageLabel(format.label, format.language, "Audio ${positionInList + 1}"),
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
        val rows = mutableListOf(
            PanelRowData(
                label = "Off",
                selected = subtitlesOffChoice,
                attachFocus = subtitlesOffChoice,
            ) {
                subtitlesOffChoice = true
                externalSelectedLang = null
                externalDocument = null
                PlayerOptions.selectSubtitle(player, null, -1)
                backToCategories(SettingsCategory.Subtitles)
            }
        )
        // External ASS subtitles first (primary), then embedded tracks.
        externalOptions.forEach { option ->
            val selected = !subtitlesOffChoice && option.lang == externalSelectedLang
            rows += PanelRowData(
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
        val formats = trackFormats(C.TRACK_TYPE_TEXT)
        formats.forEachIndexed { positionInList, (group, index, format) ->
            val selected = !subtitlesOffChoice && externalSelectedLang == null &&
                group.isTrackSelected(index)
            rows += PanelRowData(
                label = PlayerOptions.languageLabel(format.label, format.language, "Subtitle ${positionInList + 1}"),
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
                label = if (externalLoading) "Loading subtitles…" else "No subtitles for this title",
                enabled = false,
            )
        }
        return rows
    }

    fun speedRows(): List<PanelRowData> = PlayerOptions.speedOptions.map { option ->
        PanelRowData(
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
            label = category.title,
            value = value,
            chevron = true,
            attachFocus = category == focusCategory,
        ) {
            lastCategory = category
            settingsCategory = category
            interaction++
            pendingFocus = panelFocus
        }
        return listOf(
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
            SettingsCategory.Quality -> qualityRows()
            SettingsCategory.Audio -> audioRows()
            SettingsCategory.SoundBooster -> soundBoosterRows()
            SettingsCategory.Subtitles -> subtitleRows()
            SettingsCategory.Speed -> speedRows()
            SettingsCategory.Aspect -> aspectRows()
            SettingsCategory.SubtitleSize -> subtitleSizeRows()
            SettingsCategory.SubtitlePosition -> subtitlePositionRows()
        }
        // Focus must always have somewhere to land in the panel: if no row
        // claimed it (e.g. subtitles on but no track selected yet), attach
        // it to the first enabled row that is not "Off", else the first row.
        if (rows.none { it.attachFocus }) {
            val index = rows.indexOfFirst { it.enabled && it.label != "Off" }
                .takeIf { it >= 0 } ?: rows.indexOfFirst { it.enabled }
            if (index >= 0) {
                return rows.mapIndexed { i, row ->
                    if (i == index) row.copy(attachFocus = true) else row
                }
            }
        }
        return rows
    }

    // Preview thumbnail for a scrub position. Screenshots carry no
    // timestamps, so the frame is picked proportionally through the list
    // (storyboard approximation); backdrop/poster is the fallback.
    fun previewImage(fraction: Float): String? {
        val screenshots = request.detail.screenshots.filter { it.isNotBlank() }
        if (screenshots.isNotEmpty()) {
            val index = (fraction.coerceIn(0f, 1f) * screenshots.size).toInt()
                .coerceIn(0, screenshots.lastIndex)
            return screenshots[index]
        }
        return request.detail.summary.backdrop.ifBlank { request.detail.summary.poster }
            .takeIf { it.isNotBlank() }
    }

    // Safety net: if focus is ever nowhere (panel row below the
    // fold, overlay swap), system Back still closes panel/shelf
    // instead of exiting the app. Focused keys are consumed by
    // handleKey first, so this never double-fires.
    BackHandler { handleBack() }

    val displayMs = scrubMs ?: position
    val showControlsUi = controlsVisible && !settingsOpen && !ended && errorMessage == null

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .focusRequester(rootFocus)
            .onPreviewKeyEvent(::handleKey)
            // Root only takes focus while controls are hidden, so D-pad focus
            // search between controls never lands on the full-screen root.
            .focusable(
                enabled = !controlsVisible && !settingsOpen && !ended && errorMessage == null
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
                color = accent,
                modifier = Modifier.align(Alignment.Center).size(64.dp),
            )
        }

        if (showControlsUi || settingsOpen) {
            Box(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(
                        listOf(
                            Color.Black.copy(alpha = 0.55f),
                            Color.Transparent,
                            Color.Black.copy(alpha = 0.85f),
                        )
                    )
                )
            )
            Column(
                Modifier.fillMaxSize().padding(horizontal = 48.dp, vertical = 28.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            request.detail.summary.title,
                            color = Color.White,
                            fontSize = 28.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        request.episode?.let { episode ->
                            Text(
                                buildString {
                                    append("Season ${episode.season}  Episode ${episode.number}")
                                    if (episode.title.isNotBlank()) append("  ·  ${episode.title}")
                                },
                                color = Color.White.copy(alpha = 0.75f),
                                fontSize = 16.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    if (isLive) {
                        Box(
                            Modifier.background(accent, RoundedCornerShape(presetCorner(4.dp)))
                                .padding(horizontal = 10.dp, vertical = 3.dp)
                        ) {
                            Text("LIVE", color = Color.Black, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }

                if (showControlsUi) {
                    Spacer(Modifier.weight(1f))

                    // Seek preview while scrubbing; otherwise the Up Next
                    // shelf, but only when opened with D-pad Down from
                    // hidden controls. Closed, it takes no space at all.
                    val scrub = scrubMs
                    if (scrub != null && duration > 0) {
                        SeekPreview(
                            fraction = scrub.toFloat() / duration,
                            imageUrl = previewImage(scrub.toFloat() / duration),
                            timeLabel = fmtTime(scrub),
                        )
                        Spacer(Modifier.height(10.dp))
                    } else if (upNextVisible && upcoming.isNotEmpty()) {
                        UpNextRow(
                            showTitle = request.detail.summary.title,
                            episodes = upcoming.take(10),
                            accent = accent,
                            firstCardFocus = upNextFocus,
                            onCardFocusChanged = { index, focused ->
                                if (focused) {
                                    upNextFocusedIndex = index
                                } else if (upNextFocusedIndex == index) {
                                    upNextFocusedIndex = -1
                                }
                            },
                            onSelect = { episode, isNext ->
                                upNextVisible = false
                                upNextFocusedIndex = -1
                                when {
                                    isNext -> goNext()
                                    onPlayEpisodeState.value != null -> {
                                        saveProgressNow()
                                        onPlayEpisodeState.value?.invoke(episode)
                                    }
                                    else -> {
                                        hint =
                                            "Episodes play in order. Select the next episode to continue."
                                        pendingFocus = playFocus // card is gone; recover focus
                                    }
                                }
                                interaction++
                            },
                        )
                        Spacer(Modifier.height(16.dp))
                    }

                    SeekBar(
                        displayMs = displayMs,
                        durationMs = duration,
                        bufferedMs = buffered,
                        scrubbing = scrubMs != null,
                        focused = seekFocused,
                        accent = accent,
                        focusRequester = seekFocus,
                        onFocusChanged = { seekFocused = it },
                        onOk = { togglePlay() },
                    )

                    Spacer(Modifier.height(6.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        RoundControl(
                            icon = if (isPlaying) TvIcons.Pause else TvIcons.PlayArrow,
                            contentDescription = if (isPlaying) "Pause" else "Play",
                            size = 64.dp,
                            accent = accent,
                            focusRequester = playFocus,
                        ) { togglePlay() }
                        Spacer(Modifier.width(14.dp))
                        RoundControl(TvIcons.Replay10, "Back 10 seconds", 52.dp, accent) {
                            seekRelative(-10_000)
                        }
                        Spacer(Modifier.width(14.dp))
                        RoundControl(TvIcons.Forward10, "Forward 10 seconds", 52.dp, accent) {
                            seekRelative(10_000)
                        }
                        if (hasNext) {
                            Spacer(Modifier.width(14.dp))
                            RoundControl(TvIcons.SkipNext, "Next episode", 52.dp, accent) {
                                goNext()
                            }
                        }
                        Spacer(Modifier.width(22.dp))
                        Text(
                            fmtTime(displayMs),
                            color = Color.White,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        if (duration > 0) {
                            Text(
                                "  /  ${fmtTime(duration)}",
                                color = Color.White.copy(alpha = 0.65f),
                                fontSize = 17.sp,
                            )
                        }
                        Spacer(Modifier.weight(1f))
                        PillControl(selectedVideoBucket ?: "Auto", accent) {
                            openSettings(SettingsCategory.Quality)
                        }
                        Spacer(Modifier.width(14.dp))
                        RoundControl(
                            icon = TvIcons.ClosedCaption,
                            contentDescription = "Subtitles",
                            size = 52.dp,
                            accent = accent,
                            selected = subtitlesOn,
                        ) { toggleSubtitles() }
                        Spacer(Modifier.width(14.dp))
                        RoundControl(
                            icon = TvIcons.Settings,
                            contentDescription = "Settings",
                            size = 52.dp,
                            accent = accent,
                            focusRequester = settingsFocus,
                        ) { openSettings(null) }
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

        // Sound-booster feedback while holding D-pad Up/Down.
        volumeOverlay?.let { message ->
            Box(
                Modifier.align(Alignment.TopCenter).padding(top = 36.dp)
                    .background(Color.Black.copy(alpha = 0.85f), RoundedCornerShape(presetCorner(20.dp)))
                    .border(1.dp, accent.copy(alpha = 0.7f), RoundedCornerShape(presetCorner(20.dp)))
                    .padding(horizontal = 22.dp, vertical = 10.dp)
            ) {
                Text(
                    message, color = Color.White, fontSize = 17.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }

        if (settingsOpen) {
            SettingsPanel(
                title = settingsCategory?.title ?: "Settings",
                rows = panelRows(),
                accent = accent,
                panelFocus = panelFocus,
                modifier = Modifier.align(Alignment.CenterEnd)
                    .fillMaxHeight()
                    .width(400.dp),
            )
        }

        if (ended && errorMessage == null) {
            EndedOverlay(
                showTitle = request.detail.summary.title,
                nextEpisode = nextEpisode,
                countdown = if (autoNext && !countdownCancelled && hasNext) countdown ?: 5 else null,
                accent = accent,
                focusRequester = endedFocus,
                onPlayNext = { goNext() },
                onCancelCountdown = {
                    countdownCancelled = true
                    pendingFocus = endedFocus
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
                Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.8f)),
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
                        PlayerButton("Retry", accent, focusRequester = errorFocus) {
                            errorMessage = null
                            player.setMediaItem(MediaItem.fromUri(request.url), position)
                            player.prepare()
                            player.playWhenReady = true
                            showControls(playFocus)
                        }
                        Spacer(Modifier.width(12.dp))
                        PlayerButton("Back", accent) { onBackState.value() }
                    }
                }
            }
        }
    }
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
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (focused) 1.05f else 1f, label = "playerButtonScale")
    Box(
        Modifier
            .graphicsLayer(scaleX = scale, scaleY = scale)
            .background(
                when {
                    focused -> accent
                    selected -> accent.copy(alpha = 0.35f)
                    else -> Color.White.copy(alpha = 0.14f)
                },
                RoundedCornerShape(presetCorner(10.dp)),
            )
            .border(2.dp, if (focused) Color.White else Color.Transparent, RoundedCornerShape(presetCorner(10.dp)))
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
 * Round YouTube-TV style control with a real vector icon ([TvIcons]).
 * No focus tooltip or manual label: focus is shown by the white disc,
 * accent ring and scale alone ([contentDescription] is accessibility-only).
 * [selected] draws the accent underline (e.g. subtitles on).
 */
@Composable
private fun RoundControl(
    icon: ImageVector,
    contentDescription: String,
    size: Dp,
    accent: Color,
    selected: Boolean = false,
    focusRequester: FocusRequester? = null,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (focused) 1.12f else 1f, label = "roundControlScale")
    Box(
        Modifier
            .size(size)
            .graphicsLayer(scaleX = scale, scaleY = scale)
            .background(
                if (focused) Color.White else Color.Black.copy(alpha = 0.45f),
                CircleShape,
            )
            .border(
                if (focused) 3.dp else 1.5.dp,
                if (focused) accent else Color.White.copy(alpha = 0.25f),
                CircleShape,
            )
            .then(focusRequester?.let { Modifier.focusRequester(it) } ?: Modifier)
            .onFocusChanged { focused = it.isFocused }
            .tvClickable(onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = if (focused) Color.Black else Color.White,
            modifier = Modifier.size(size * 0.56f),
        )
        if (selected) {
            Box(
                Modifier.align(Alignment.BottomCenter)
                    .padding(bottom = size * 0.12f)
                    .width(size * 0.34f)
                    .height(3.dp)
                    .background(accent, RoundedCornerShape(presetCorner(2.dp)))
            )
        }
    }
}

/** Small pill showing the current quality; opens Quality settings. */
@Composable
private fun PillControl(label: String, accent: Color, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (focused) 1.08f else 1f, label = "pillScale")
    Box(
        Modifier
            .height(52.dp)
            .graphicsLayer(scaleX = scale, scaleY = scale)
            .background(
                if (focused) Color.White else Color.Black.copy(alpha = 0.45f),
                RoundedCornerShape(presetCorner(26.dp)),
            )
            .border(
                if (focused) 3.dp else 1.5.dp,
                if (focused) accent else Color.White.copy(alpha = 0.25f),
                RoundedCornerShape(presetCorner(26.dp)),
            )
            .onFocusChanged { focused = it.isFocused }
            .tvClickable(onClick)
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = TvIcons.HighQuality,
                contentDescription = "Quality",
                tint = if (focused) Color.Black else Color.White,
                modifier = Modifier.size(22.dp),
            )
            Spacer(Modifier.width(6.dp))
            Text(
                label,
                color = if (focused) Color.Black else Color.White,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
            )
        }
    }
}

/** Accent seek bar with buffered portion and an enlarging thumb on focus. */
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
) {
    val fraction = if (durationMs > 0) (displayMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
    val bufferedFraction =
        if (durationMs > 0) (bufferedMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
    val barHeight = if (focused || scrubbing) 7.dp else 4.dp
    val thumbSize = if (focused || scrubbing) 20.dp else 13.dp
    BoxWithConstraints(
        Modifier
            .fillMaxWidth()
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
                .background(accent, CircleShape)
                .border(
                    if (focused || scrubbing) 2.dp else 0.dp,
                    Color.White,
                    CircleShape,
                )
        )
    }
}

/** Scrub preview bubble: thumbnail (when available) above the target time. */
@Composable
private fun SeekPreview(
    fraction: Float,
    imageUrl: String?,
    timeLabel: String,
    modifier: Modifier = Modifier,
) {
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val bubbleWidth = 176.dp
        Column(
            Modifier
                .offset(x = (maxWidth - bubbleWidth) * fraction.coerceIn(0f, 1f))
                .width(bubbleWidth)
                .background(Color.Black.copy(alpha = 0.88f), RoundedCornerShape(presetCorner(10.dp)))
                .border(1.dp, Color.White.copy(alpha = 0.25f), RoundedCornerShape(presetCorner(10.dp)))
                .padding(6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (imageUrl != null) {
                AsyncImage(
                    model = imageUrl,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxWidth().height(92.dp)
                        .clip(RoundedCornerShape(presetCorner(6.dp)))
                        .background(Color.White.copy(alpha = 0.08f)),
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
 * "Up Next" shelf of text-only episode cards (no thumbnails). Only
 * composed while [upNextVisible] in the player, i.e. after D-pad Down
 * from hidden controls; otherwise it takes no space.
 */
@Composable
private fun UpNextRow(
    showTitle: String,
    episodes: List<Episode>,
    accent: Color,
    firstCardFocus: FocusRequester,
    onCardFocusChanged: (Int, Boolean) -> Unit,
    onSelect: (Episode, Boolean) -> Unit,
) {
    Column {
        Text("Up Next", color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(10.dp))
        LazyRow(userScrollEnabled = false, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            itemsIndexed(episodes) { index, episode ->
                UpNextCard(
                    showTitle = showTitle,
                    episode = episode,
                    isNext = index == 0,
                    accent = accent,
                    focusRequester = if (index == 0) firstCardFocus else null,
                    onFocusChanged = { focused -> onCardFocusChanged(index, focused) },
                ) { onSelect(episode, index == 0) }
            }
        }
    }
}

@Composable
private fun UpNextCard(
    showTitle: String,
    episode: Episode,
    isNext: Boolean,
    accent: Color,
    focusRequester: FocusRequester? = null,
    onFocusChanged: (Boolean) -> Unit = {},
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (focused) 1.05f else 1f, label = "upNextScale")
    val content = if (focused) Color.Black else Color.White
    Column(
        Modifier
            .width(224.dp)
            .height(104.dp)
            .graphicsLayer(scaleX = scale, scaleY = scale)
            .background(
                if (focused) accent else Color.Black.copy(alpha = 0.55f),
                RoundedCornerShape(presetCorner(12.dp)),
            )
            .border(
                if (focused) 3.dp else 1.dp,
                if (focused) Color.White else Color.White.copy(alpha = 0.22f),
                RoundedCornerShape(presetCorner(12.dp)),
            )
            .then(focusRequester?.let { Modifier.focusRequester(it) } ?: Modifier)
            .onFocusChanged {
                focused = it.isFocused
                onFocusChanged(it.isFocused)
            }
            .tvClickable(onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "Episode ${episode.number}",
                color = content,
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            if (isNext) {
                Spacer(Modifier.width(8.dp))
                Box(
                    Modifier.background(
                        if (focused) Color.Black else accent,
                        RoundedCornerShape(presetCorner(4.dp)),
                    ).padding(horizontal = 7.dp, vertical = 2.dp)
                ) {
                    Text(
                        "NEXT",
                        color = if (focused) accent else Color.Black,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }
        Spacer(Modifier.height(3.dp))
        Text(
            "$showTitle S${episode.season.toString().padStart(2, '0')}",
            color = content.copy(alpha = 0.8f),
            fontSize = 15.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (episode.duration.isNotBlank()) {
            Spacer(Modifier.height(3.dp))
            Text(
                episode.duration,
                color = content.copy(alpha = 0.65f),
                fontSize = 14.sp,
                maxLines = 1,
            )
        }
    }
}

/** Right-side settings panel (Quality / Audio / Subtitles / Speed / Aspect). */
@Composable
private fun SettingsPanel(
    title: String,
    rows: List<PanelRowData>,
    accent: Color,
    panelFocus: FocusRequester,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier
            .background(Color(0xF2161616))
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
        // The attach-focus row may start below the fold (8 category
        // rows at TV density); scroll it into composition first or
        // focus lands nowhere.
        LaunchedEffect(rows) {
            val index = rows.indexOfFirst { it.attachFocus }
            if (index > 0) runCatching { listState.scrollToItem(index) }
        }
        LazyColumn(
            state = listState,
            userScrollEnabled = false,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            items(rows, key = { it.label + "|" + (it.sublabel ?: "") + "|" + (it.value ?: "") }) { row ->
                PanelRow(row, accent, panelFocus)
            }
        }
    }
}

@Composable
private fun PanelRow(row: PanelRowData, accent: Color, panelFocus: FocusRequester) {
    var focused by remember { mutableStateOf(false) }
    Row(
        Modifier
            .fillMaxWidth()
            .background(
                if (focused && row.enabled) Color.White else Color.Transparent,
                RoundedCornerShape(presetCorner(10.dp)),
            )
            .border(
                if (focused && row.enabled) 2.dp else 0.dp,
                if (focused && row.enabled) accent else Color.Transparent,
                RoundedCornerShape(presetCorner(10.dp)),
            )
            .then(if (row.attachFocus) Modifier.focusRequester(panelFocus) else Modifier)
            .onFocusChanged { focused = it.isFocused }
            .then(
                when {
                    row.enabled -> Modifier.tvClickable(row.action)
                    row.attachFocus -> Modifier.focusable()
                    else -> Modifier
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
                    tint = accent,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
        Column(Modifier.weight(1f)) {
            Text(
                row.label,
                color = when {
                    focused && row.enabled -> Color.Black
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
                    color = if (focused && row.enabled) {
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
    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.78f)),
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
                // Text-only card, same design as the Up Next shelf.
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
                            Modifier.background(accent, RoundedCornerShape(presetCorner(4.dp)))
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
                    ) { onPlayNext() }
                    Spacer(Modifier.width(12.dp))
                    if (countdown != null) {
                        PlayerButton("Cancel autoplay", accent) { onCancelCountdown() }
                        Spacer(Modifier.width(12.dp))
                    }
                    PlayerButton("Replay", accent) { onReplay() }
                    Spacer(Modifier.width(12.dp))
                    PlayerButton("Back", accent) { onBack() }
                }
            } else {
                Text("Finished", color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(24.dp))
                Row {
                    PlayerButton("Replay", accent, focusRequester = focusRequester) { onReplay() }
                    Spacer(Modifier.width(12.dp))
                    PlayerButton("Back", accent) { onBack() }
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

/** "en" -> "English"; a full name passes through capitalized. */
private fun subtitleLangDisplayName(lang: String): String {
    val code = subtitleLangCode(lang)
    if (code != null) {
        val name = runCatching {
            Locale.forLanguageTag(code).getDisplayLanguage(Locale.ENGLISH)
        }.getOrNull()
        if (!name.isNullOrBlank() && !name.equals(code, ignoreCase = true)) {
            return name.replaceFirstChar { it.titlecase(Locale.ENGLISH) }
        }
    }
    return lang.trim().replaceFirstChar { it.titlecase(Locale.ENGLISH) }
}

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
        File(context.filesDir, "subtitle_cache").apply { mkdirs() },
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
