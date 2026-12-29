package com.clypzo.tv

import android.view.KeyEvent as AndroidKeyEvent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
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
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import kotlinx.coroutines.delay

data class PlayRequest(
    val detail: ContentDetail,
    val episode: Episode?, // null = movie
    val url: String,
    val startPositionMs: Long = 0,
)

/** YouTube-style red used for the seek bar, thumb, badges and spinner. */
private val YtRed = Color(0xFFFF0000)

private enum class SettingsCategory(val title: String) {
    Quality("Quality"),
    Audio("Audio"),
    Subtitles("Subtitles"),
    Speed("Playback speed"),
    Aspect("Aspect ratio"),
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
 * D-pad model: with controls hidden, Left/Right starts scrubbing (red seek
 * bar + preview bubble), OK pauses/plays and shows controls, Up/Down shows
 * controls. With controls shown, focus moves normally between the seek bar,
 * round controls and the Up Next row; on the seek bar Left/Right scrubs,
 * OK commits the seek (or toggles play when not scrubbing). Back steps out
 * one layer at a time: settings options -> settings -> close panel ->
 * cancel scrub -> hide controls -> exit.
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
) {
    val context = LocalContext.current
    val player = remember {
        val builder = ExoPlayer.Builder(context)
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
    var lastScrubAt by remember { mutableLongStateOf(0L) }
    var scrubRepeat by remember { mutableIntStateOf(0) }
    var scrubDirection by remember { mutableIntStateOf(0) }

    val rootFocus = remember { FocusRequester() }
    val playFocus = remember { FocusRequester() }
    val seekFocus = remember { FocusRequester() }
    val settingsFocus = remember { FocusRequester() }
    val panelFocus = remember { FocusRequester() }
    val endedFocus = remember { FocusRequester() }
    val errorFocus = remember { FocusRequester() }
    var pendingFocus by remember { mutableStateOf<FocusRequester?>(null) }
    LaunchedEffect(pendingFocus) {
        val target = pendingFocus ?: return@LaunchedEffect
        delay(60) // let the target compose before requesting focus
        runCatching { target.requestFocus() }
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
        controlsVisible = true
        interaction++
        if (focus != null) pendingFocus = focus
    }
    fun hideControls() {
        controlsVisible = false
        pendingFocus = rootFocus
    }
    fun togglePlay() {
        if (player.isPlaying) player.pause() else player.play()
        interaction++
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
        settingsOpen = false
        settingsCategory = null
        errorMessage = null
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
            override fun onTracksChanged(t: Tracks) { tracks = t }
            override fun onPlaybackStateChanged(state: Int) {
                playbackState = state
                if (state == Player.STATE_ENDED) {
                    ended = true
                    controlsVisible = true
                    pendingFocus = endedFocus
                }
            }
            override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                errorMessage = error.localizedMessage ?: error.errorCodeName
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
            player.release()
        }
    }

    LaunchedEffect(player) {
        var tick = 0
        while (true) {
            position = player.currentPosition.coerceAtLeast(0)
            duration = player.duration.coerceAtLeast(0)
            buffered = player.bufferedPosition.coerceAtLeast(0)
            isLive = player.isCurrentMediaItemLive
            tick++
            if (tick % 2 == 0 && position > 0) onProgressState.value(position, duration)
            delay(500)
        }
    }

    // Auto-hide controls; never while paused, scrubbing, in settings or ended.
    LaunchedEffect(controlsVisible, settingsOpen, isPlaying, scrubMs, ended, errorMessage, interaction) {
        if (controlsVisible && !settingsOpen && isPlaying && scrubMs == null && !ended && errorMessage == null) {
            delay(5_000)
            hideControls()
        }
    }

    // Auto-next countdown on the end screen (cancellable).
    LaunchedEffect(ended, autoNext, hasNext, countdownCancelled) {
        if (ended && autoNext && hasNext && !countdownCancelled) {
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
                scrubMs != null -> {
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
                !controlsVisible && !settingsOpen && !ended && errorMessage == null -> {
                    showControls(playFocus)
                    true
                }
                else -> {
                    if (scrubMs != null) commitScrub()
                    false // move focus
                }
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
    val subtitlesOff = params.disabledTrackTypes.contains(C.TRACK_TYPE_TEXT)
    val hasTextTracks = trackFormats(C.TRACK_TYPE_TEXT).isNotEmpty()
    val selectedVideoBucket = selectedFormat(C.TRACK_TYPE_VIDEO)
        ?.let { PlayerOptions.qualityLabel(it.width, it.height) }
    val qualityValue = when {
        videoOverrideActive -> selectedVideoBucket ?: "Manual"
        selectedVideoBucket != null -> "Auto ($selectedVideoBucket)"
        else -> "Auto"
    }
    val audioValue = selectedFormat(C.TRACK_TYPE_AUDIO)
        ?.let { PlayerOptions.languageLabel(it.label, it.language, "Audio") } ?: "Auto"
    val subtitleValue = if (subtitlesOff) {
        "Off"
    } else {
        selectedFormat(C.TRACK_TYPE_TEXT)
            ?.let { PlayerOptions.languageLabel(it.label, it.language, "Subtitles") } ?: "Auto"
    }

    fun toggleSubtitles() {
        val textTracks = trackFormats(C.TRACK_TYPE_TEXT)
        if (textTracks.isEmpty()) {
            hint = "No subtitles in this stream"
            return
        }
        if (!subtitlesOff) {
            PlayerOptions.setSubtitlesEnabled(player, false)
            hint = "Subtitles off"
        } else {
            val remembered = lastSubtitleLanguage?.let { language ->
                textTracks.firstOrNull { it.third.language == language }
            }
            if (remembered != null) {
                PlayerOptions.selectSubtitle(player, remembered.first, remembered.second)
            } else {
                PlayerOptions.setSubtitlesEnabled(player, true)
            }
            hint = "Subtitles on"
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

    fun subtitleRows(): List<PanelRowData> {
        val rows = mutableListOf(
            PanelRowData(
                label = "Off",
                selected = subtitlesOff,
                attachFocus = subtitlesOff,
            ) {
                PlayerOptions.selectSubtitle(player, null, -1)
                backToCategories(SettingsCategory.Subtitles)
            }
        )
        val formats = trackFormats(C.TRACK_TYPE_TEXT)
        formats.forEachIndexed { positionInList, (group, index, format) ->
            val selected = !subtitlesOff && group.isTrackSelected(index)
            rows += PanelRowData(
                label = PlayerOptions.languageLabel(format.label, format.language, "Subtitle ${positionInList + 1}"),
                selected = selected,
                attachFocus = selected,
            ) {
                PlayerOptions.selectSubtitle(player, group, index)
                backToCategories(SettingsCategory.Subtitles)
            }
        }
        if (formats.isEmpty()) {
            rows += PanelRowData(label = "No subtitles in this stream", enabled = false)
            if (!subtitlesOff) rows[0] = rows[0].copy(attachFocus = true)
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
            row(SettingsCategory.Subtitles, subtitleValue),
            row(SettingsCategory.Speed, PlayerOptions.speedLabel(speed)),
            row(SettingsCategory.Aspect, aspectMode),
        )
    }

    fun panelRows(): List<PanelRowData> = when (settingsCategory) {
        null -> categoryRows()
        SettingsCategory.Quality -> qualityRows()
        SettingsCategory.Audio -> audioRows()
        SettingsCategory.Subtitles -> subtitleRows()
        SettingsCategory.Speed -> speedRows()
        SettingsCategory.Aspect -> aspectRows()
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

    fun episodeImage(episode: Episode, indexInRow: Int): String? {
        val screenshots = request.detail.screenshots.filter { it.isNotBlank() }
        if (screenshots.isNotEmpty()) return screenshots[indexInRow % screenshots.size]
        return request.detail.summary.backdrop.ifBlank { request.detail.summary.poster }
            .takeIf { it.isNotBlank() }
    }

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
                    PlayerOptions.configureView(this, defaults)
                }
            },
            update = { view -> view.resizeMode = PlayerOptions.resizeMode(aspectMode) },
            modifier = Modifier.fillMaxSize(),
        )

        if (playbackState == Player.STATE_BUFFERING && !ended && errorMessage == null) {
            CircularProgressIndicator(
                color = YtRed,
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
                            Modifier.background(YtRed, RoundedCornerShape(4.dp))
                                .padding(horizontal = 10.dp, vertical = 3.dp)
                        ) {
                            Text("LIVE", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }

                if (showControlsUi) {
                    Spacer(Modifier.weight(1f))

                    // Up Next row, replaced by the seek preview while scrubbing.
                    Box(Modifier.fillMaxWidth().height(164.dp)) {
                        val scrub = scrubMs
                        if (scrub != null && duration > 0) {
                            SeekPreview(
                                fraction = scrub.toFloat() / duration,
                                imageUrl = previewImage(scrub.toFloat() / duration),
                                timeLabel = fmtTime(scrub),
                                modifier = Modifier.align(Alignment.BottomStart),
                            )
                        } else if (upcoming.isNotEmpty()) {
                            UpNextRow(
                                episodes = upcoming.take(10),
                                imageFor = ::episodeImage,
                                onSelect = { episode, isNext ->
                                    when {
                                        isNext -> goNext()
                                        onPlayEpisodeState.value != null -> {
                                            saveProgressNow()
                                            onPlayEpisodeState.value?.invoke(episode)
                                        }
                                        else -> hint =
                                            "Episodes play in order. Select the next episode to continue."
                                    }
                                    interaction++
                                },
                            )
                        }
                    }

                    SeekBar(
                        displayMs = displayMs,
                        durationMs = duration,
                        bufferedMs = buffered,
                        scrubbing = scrubMs != null,
                        focused = seekFocused,
                        focusRequester = seekFocus,
                        onFocusChanged = { seekFocused = it },
                        onOk = { togglePlay() },
                    )

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        RoundControl(
                            label = if (isPlaying) "Pause" else "Play",
                            kind = if (isPlaying) IconKind.Pause else IconKind.Play,
                            size = 60.dp,
                            focusRequester = playFocus,
                        ) { togglePlay() }
                        Spacer(Modifier.width(14.dp))
                        RoundControl("Back 10 seconds", IconKind.Replay10, 50.dp) { seekRelative(-10_000) }
                        Spacer(Modifier.width(14.dp))
                        RoundControl("Forward 10 seconds", IconKind.Forward10, 50.dp) { seekRelative(10_000) }
                        if (hasNext) {
                            Spacer(Modifier.width(14.dp))
                            RoundControl("Next episode", IconKind.Next, 50.dp) { goNext() }
                        }
                        Spacer(Modifier.weight(1f))
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Spacer(Modifier.height(26.dp))
                            Box(Modifier.height(60.dp), contentAlignment = Alignment.Center) {
                                Text(
                                    if (duration > 0) "${fmtTime(displayMs)} / ${fmtTime(duration)}"
                                    else fmtTime(displayMs),
                                    color = Color.White,
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                        }
                        Spacer(Modifier.width(18.dp))
                        PillControl(selectedVideoBucket ?: "Auto") {
                            openSettings(SettingsCategory.Quality)
                        }
                        Spacer(Modifier.width(14.dp))
                        RoundControl(
                            label = "Subtitles",
                            kind = IconKind.Cc,
                            size = 50.dp,
                            selected = hasTextTracks && !subtitlesOff,
                        ) { toggleSubtitles() }
                        Spacer(Modifier.width(14.dp))
                        RoundControl(
                            label = "Settings",
                            kind = IconKind.Settings,
                            size = 50.dp,
                            focusRequester = settingsFocus,
                        ) { openSettings(null) }
                    }
                }
            }
        }

        hint?.let { message ->
            Box(
                Modifier.align(Alignment.BottomCenter).padding(bottom = 170.dp)
                    .background(Color.Black.copy(alpha = 0.85f), RoundedCornerShape(20.dp))
                    .padding(horizontal = 20.dp, vertical = 10.dp)
            ) {
                Text(message, color = Color.White, fontSize = 16.sp)
            }
        }

        if (settingsOpen) {
            SettingsPanel(
                title = settingsCategory?.title ?: "Settings",
                rows = panelRows(),
                panelFocus = panelFocus,
                modifier = Modifier.align(Alignment.CenterEnd)
                    .fillMaxHeight()
                    .width(400.dp),
            )
        }

        if (ended && errorMessage == null) {
            EndedOverlay(
                nextEpisode = nextEpisode,
                nextImage = nextEpisode?.let { episodeImage(it, 0) },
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
private fun Modifier.tvClickable(onClick: () -> Unit): Modifier {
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
                RoundedCornerShape(10.dp),
            )
            .border(2.dp, if (focused) Color.White else Color.Transparent, RoundedCornerShape(10.dp))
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

private enum class IconKind { Play, Pause, Replay10, Forward10, Next, Cc, Settings }

/** Round YouTube-style control with a label shown above it while focused. */
@Composable
private fun RoundControl(
    label: String,
    kind: IconKind,
    size: Dp,
    selected: Boolean = false,
    focusRequester: FocusRequester? = null,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (focused) 1.1f else 1f, label = "roundControlScale")
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.width(size),
    ) {
        Box(Modifier.height(26.dp).fillMaxWidth(), contentAlignment = Alignment.Center) {
            if (focused) {
                Box(
                    Modifier.background(Color.Black.copy(alpha = 0.85f), RoundedCornerShape(12.dp))
                        .padding(horizontal = 10.dp, vertical = 3.dp)
                ) {
                    Text(
                        label,
                        color = Color.White,
                        fontSize = 14.sp,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.wrapContentWidth(unbounded = true),
                    )
                }
            }
        }
        Box(
            Modifier
                .size(size)
                .graphicsLayer(scaleX = scale, scaleY = scale)
                .background(
                    if (focused) Color.White else Color.Black.copy(alpha = 0.45f),
                    CircleShape,
                )
                .border(
                    2.dp,
                    if (focused) Color.White else Color.White.copy(alpha = 0.25f),
                    CircleShape,
                )
                .then(focusRequester?.let { Modifier.focusRequester(it) } ?: Modifier)
                .onFocusChanged { focused = it.isFocused }
                .tvClickable(onClick),
            contentAlignment = Alignment.Center,
        ) {
            val iconColor = if (focused) Color.Black else Color.White
            PlayerIcon(kind, iconColor, Modifier.size(size * 0.54f))
            when (kind) {
                IconKind.Replay10, IconKind.Forward10 -> Text(
                    "10",
                    color = iconColor,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                )
                IconKind.Cc -> Text(
                    "CC",
                    color = iconColor,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                )
                else -> Unit
            }
            if (selected) {
                Box(
                    Modifier.align(Alignment.BottomCenter)
                        .padding(bottom = size * 0.13f)
                        .width(size * 0.36f)
                        .height(3.dp)
                        .background(YtRed, RoundedCornerShape(2.dp))
                )
            }
        }
    }
}

/** Small pill showing the current quality; opens Quality settings. */
@Composable
private fun PillControl(label: String, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (focused) 1.08f else 1f, label = "pillScale")
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Spacer(Modifier.height(26.dp))
        Box(
            Modifier
                .height(50.dp)
                .graphicsLayer(scaleX = scale, scaleY = scale)
                .background(
                    if (focused) Color.White else Color.Black.copy(alpha = 0.45f),
                    RoundedCornerShape(25.dp),
                )
                .border(
                    2.dp,
                    if (focused) Color.White else Color.White.copy(alpha = 0.25f),
                    RoundedCornerShape(25.dp),
                )
                .onFocusChanged { focused = it.isFocused }
                .tvClickable(onClick)
                .padding(horizontal = 18.dp),
            contentAlignment = Alignment.Center,
        ) {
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

/** Canvas-drawn icons (no icon font dependency in the TV app). */
@Composable
private fun PlayerIcon(kind: IconKind, color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        fun triangle(points: List<Offset>) {
            val path = Path().apply {
                moveTo(points[0].x, points[0].y)
                points.drop(1).forEach { lineTo(it.x, it.y) }
                close()
            }
            drawPath(path, color)
        }
        when (kind) {
            IconKind.Play -> triangle(
                listOf(Offset(w * 0.34f, h * 0.20f), Offset(w * 0.34f, h * 0.80f), Offset(w * 0.80f, h * 0.50f))
            )
            IconKind.Pause -> {
                drawRect(color, Offset(w * 0.28f, h * 0.22f), Size(w * 0.15f, h * 0.56f))
                drawRect(color, Offset(w * 0.57f, h * 0.22f), Size(w * 0.15f, h * 0.56f))
            }
            IconKind.Next -> {
                triangle(
                    listOf(Offset(w * 0.20f, h * 0.22f), Offset(w * 0.20f, h * 0.78f), Offset(w * 0.62f, h * 0.50f))
                )
                drawRect(color, Offset(w * 0.68f, h * 0.22f), Size(w * 0.11f, h * 0.56f))
            }
            IconKind.Replay10, IconKind.Forward10 -> {
                val replay = kind == IconKind.Replay10
                drawArc(
                    color = color,
                    startAngle = if (replay) -50f else 230f,
                    sweepAngle = if (replay) -280f else 280f,
                    useCenter = false,
                    topLeft = Offset(w * 0.16f, h * 0.16f),
                    size = Size(w * 0.68f, h * 0.68f),
                    style = Stroke(width = w * 0.09f, cap = StrokeCap.Round),
                )
                // Arrowhead at the top of the arc, pointing against playback
                // direction for replay and with it for forward.
                if (replay) {
                    triangle(
                        listOf(
                            Offset(w * 0.58f, h * 0.08f),
                            Offset(w * 0.82f, h * 0.20f),
                            Offset(w * 0.64f, h * 0.34f),
                        )
                    )
                } else {
                    triangle(
                        listOf(
                            Offset(w * 0.42f, h * 0.08f),
                            Offset(w * 0.18f, h * 0.20f),
                            Offset(w * 0.36f, h * 0.34f),
                        )
                    )
                }
            }
            IconKind.Cc -> drawRoundRect(
                color = color,
                topLeft = Offset(w * 0.08f, h * 0.26f),
                size = Size(w * 0.84f, h * 0.48f),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(w * 0.10f, h * 0.10f),
                style = Stroke(width = w * 0.07f),
            )
            IconKind.Settings -> {
                val rows = listOf(0.30f to 0.64f, 0.50f to 0.36f, 0.70f to 0.58f)
                rows.forEach { (y, knobX) ->
                    drawLine(
                        color,
                        Offset(w * 0.20f, h * y),
                        Offset(w * 0.80f, h * y),
                        strokeWidth = w * 0.07f,
                        cap = StrokeCap.Round,
                    )
                    drawCircle(color, radius = w * 0.10f, center = Offset(w * knobX, h * y))
                }
            }
        }
    }
}

/** Red seek bar with buffered portion and an enlarging thumb on focus. */
@Composable
private fun SeekBar(
    displayMs: Long,
    durationMs: Long,
    bufferedMs: Long,
    scrubbing: Boolean,
    focused: Boolean,
    focusRequester: FocusRequester,
    onFocusChanged: (Boolean) -> Unit,
    onOk: () -> Unit,
) {
    val fraction = if (durationMs > 0) (displayMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
    val bufferedFraction =
        if (durationMs > 0) (bufferedMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
    val barHeight = if (focused || scrubbing) 6.dp else 4.dp
    val thumbSize = if (focused || scrubbing) 18.dp else 13.dp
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
                .background(Color.White.copy(alpha = 0.32f), RoundedCornerShape(3.dp))
        )
        Box(
            Modifier.fillMaxWidth(bufferedFraction).height(barHeight)
                .background(Color.White.copy(alpha = 0.55f), RoundedCornerShape(3.dp))
        )
        Box(
            Modifier.fillMaxWidth(fraction).height(barHeight)
                .background(YtRed, RoundedCornerShape(3.dp))
        )
        Box(
            Modifier
                .offset(x = (maxWidth - thumbSize) * fraction)
                .size(thumbSize)
                .background(YtRed, CircleShape)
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
                .background(Color.Black.copy(alpha = 0.88f), RoundedCornerShape(10.dp))
                .border(1.dp, Color.White.copy(alpha = 0.25f), RoundedCornerShape(10.dp))
                .padding(6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (imageUrl != null) {
                AsyncImage(
                    model = imageUrl,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxWidth().height(92.dp)
                        .clip(RoundedCornerShape(6.dp))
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

/** "Up Next" episode row shown with the controls. */
@Composable
private fun UpNextRow(
    episodes: List<Episode>,
    imageFor: (Episode, Int) -> String?,
    onSelect: (Episode, Boolean) -> Unit,
) {
    Column {
        Text("Up Next", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(10.dp))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            itemsIndexed(episodes) { index, episode ->
                UpNextCard(
                    episode = episode,
                    isNext = index == 0,
                    imageUrl = imageFor(episode, index),
                ) { onSelect(episode, index == 0) }
            }
        }
    }
}

@Composable
private fun UpNextCard(
    episode: Episode,
    isNext: Boolean,
    imageUrl: String?,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (focused) 1.04f else 1f, label = "upNextScale")
    Column(Modifier.width(196.dp)) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(104.dp)
                .graphicsLayer(scaleX = scale, scaleY = scale)
                .background(Color.White.copy(alpha = 0.08f), RoundedCornerShape(10.dp))
                .border(
                    if (focused) 3.dp else 1.dp,
                    if (focused) Color.White else Color.White.copy(alpha = 0.18f),
                    RoundedCornerShape(10.dp),
                )
                .onFocusChanged { focused = it.isFocused }
                .tvClickable(onClick),
        ) {
            if (imageUrl != null) {
                AsyncImage(
                    model = imageUrl,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(10.dp)),
                )
            }
            if (isNext) {
                Box(
                    Modifier.align(Alignment.TopStart).padding(8.dp)
                        .background(YtRed, RoundedCornerShape(4.dp))
                        .padding(horizontal = 8.dp, vertical = 2.dp)
                ) {
                    Text("NEXT", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
            }
            if (episode.duration.isNotBlank()) {
                Box(
                    Modifier.align(Alignment.BottomEnd).padding(8.dp)
                        .background(Color.Black.copy(alpha = 0.75f), RoundedCornerShape(4.dp))
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                ) {
                    Text(episode.duration, color = Color.White, fontSize = 12.sp)
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            buildString {
                append("S${episode.season} E${episode.number}")
                if (episode.title.isNotBlank()) append("  ·  ${episode.title}")
            },
            color = if (focused) Color.White else Color.White.copy(alpha = 0.85f),
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Right-side settings panel (Quality / Audio / Subtitles / Speed / Aspect). */
@Composable
private fun SettingsPanel(
    title: String,
    rows: List<PanelRowData>,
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
        LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items(rows) { row -> PanelRow(row, panelFocus) }
        }
    }
}

@Composable
private fun PanelRow(row: PanelRowData, panelFocus: FocusRequester) {
    var focused by remember { mutableStateOf(false) }
    Row(
        Modifier
            .fillMaxWidth()
            .background(
                if (focused && row.enabled) Color.White else Color.Transparent,
                RoundedCornerShape(10.dp),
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
                Text("✓", color = YtRed, fontSize = 18.sp, fontWeight = FontWeight.Bold)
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
            Text(
                "›",
                color = if (focused) Color.Black else Color.White.copy(alpha = 0.65f),
                fontSize = 22.sp,
                modifier = Modifier.padding(start = 8.dp),
            )
        }
    }
}

/** End screen: Up Next card with auto-next countdown, or Finished. */
@Composable
private fun EndedOverlay(
    nextEpisode: Episode?,
    nextImage: String?,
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
                Box(
                    Modifier.width(340.dp).height(191.dp)
                        .background(Color.White.copy(alpha = 0.08f), RoundedCornerShape(12.dp))
                        .border(1.dp, Color.White.copy(alpha = 0.2f), RoundedCornerShape(12.dp))
                ) {
                    if (nextImage != null) {
                        AsyncImage(
                            model = nextImage,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(12.dp)),
                        )
                    }
                    Box(
                        Modifier.align(Alignment.TopStart).padding(10.dp)
                            .background(YtRed, RoundedCornerShape(4.dp))
                            .padding(horizontal = 8.dp, vertical = 2.dp)
                    ) {
                        Text("NEXT", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                }
                Spacer(Modifier.height(14.dp))
                Text(
                    "Season ${nextEpisode.season}  Episode ${nextEpisode.number}",
                    color = Color.White,
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold,
                )
                if (nextEpisode.title.isNotBlank()) {
                    Text(
                        nextEpisode.title,
                        color = Color.White.copy(alpha = 0.75f),
                        fontSize = 17.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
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
