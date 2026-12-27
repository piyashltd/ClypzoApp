@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.clypzo.app.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import coil.compose.AsyncImage
import com.clypzo.app.data.ApiClient
import com.clypzo.app.data.ContentDetail
import com.clypzo.app.data.ContentSummary
import com.clypzo.app.data.ContinueEntry
import com.clypzo.app.data.ContinueWatchingStore
import com.clypzo.app.data.Episode
import com.clypzo.app.di.AppContainer
import com.clypzo.app.download.DownloadRepository
import com.clypzo.app.download.DownloadRequestData
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.Player
import com.clypzo.app.download.DownloadSheet
import com.clypzo.app.player.InlineWatchPlayer
import com.clypzo.app.player.SharedPlayerHolder
import com.clypzo.app.player.PlayerEpisodeRef
import com.clypzo.app.player.PlayerHandoff
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale

/** What the caller should open in PlayerScreen. */
data class PlayRequest(
    val title: String,
    val m3u8Url: String,
    val downloadId: String? = null,
    /** Inline position to resume from in fullscreen (0 = start). */
    val startPositionMs: Long = 0L,
    /** Whether fullscreen should start playing (vs. paused like inline). */
    val startPlaying: Boolean = true,
    /** Title of the next episode, for the player's Next Episode button. */
    val nextEpisodeTitle: String? = null,
    /** Clean content title (no SxxExx suffix) for subtitle manifest lookup. */
    val contentTitle: String? = null,
    /** Admin-bound subtitles.json key; wins over the title-derived key. */
    val subtitleKey: String? = null,
    val season: Int? = null,
    val episode: Int? = null,
    val isMovie: Boolean = false,
    /** Catalog summary, for Continue Watching progress saving. */
    val summary: ContentSummary? = null,
)

/**
 * Process-wide detail cache keyed by type+id. MainActivity swaps the whole
 * composition to the fullscreen player, disposing this screen; without the
 * cache, returning re-fetched the detail and flashed the loading shimmer.
 * With it, the watch page renders immediately (and refreshes silently in
 * the background), and the saved scroll position below is restored too.
 */
private object DetailCache {
    private const val MAX_ENTRIES = 12
    private val details = LinkedHashMap<String, ContentDetail>()
    private val scrollPositions = HashMap<String, Pair<Int, Int>>()

    private fun key(type: String, id: String) = "$type/$id"

    fun get(type: String, id: String): ContentDetail? = details[key(type, id)]

    fun put(detail: ContentDetail) {
        details[key(detail.summary.type, detail.summary.id)] = detail
        while (details.size > MAX_ENTRIES) {
            details.remove(details.keys.first())
        }
    }

    fun scroll(type: String, id: String): Pair<Int, Int>? =
        scrollPositions[key(type, id)]

    fun saveScroll(type: String, id: String, index: Int, offset: Int) {
        scrollPositions[key(type, id)] = index to offset
    }
}

/**
 * Last focused detail control per title (TV only), process-wide so it
 * survives the screen being disposed while the fullscreen player is open.
 * Values are action keys: "watch", "play", "back", "season", "download",
 * "episode:<season>:<number>", "screenshot:<index>". On entry the detail
 * page requests focus for the remembered control again (falling back to
 * Watch), so Back from fullscreen lands where the user left off instead
 * of at the top of the page.
 */
private object DetailFocusMemory {
    private val lastAction = HashMap<String, String>()

    fun get(contentId: String): String? = lastAction[contentId]

    fun put(contentId: String, action: String) {
        lastAction[contentId] = action
    }
}

/**
 * TV focus indication for detail controls: white border + scale. The
 * shared teal ring (tvFocusRing) is invisible on teal surfaces such as
 * the Watch button and the selected episode cell, so detail controls use
 * white, matching the side rail. No-op on phones.
 */
@Composable
private fun Modifier.tvWhiteFocusBorder(
    cornerRadius: Dp = 12.dp,
    focusedScale: Float = 1.05f,
): Modifier {
    val isTv = LocalIsTv.current
    var focused by remember { mutableStateOf(false) }
    // Tween, not spring: underdamped overshoot read as shaking on TV.
    val scale by animateFloatAsState(
        targetValue = if (focused) focusedScale else 1f,
        animationSpec = tween(durationMillis = 180, easing = FastOutSlowInEasing),
        label = "detailTvFocusScale",
    )
    val borderAlpha by animateFloatAsState(
        targetValue = if (focused) 1f else 0f,
        animationSpec = tween(durationMillis = 150, easing = FastOutSlowInEasing),
        label = "detailTvFocusBorderAlpha",
    )
    if (!isTv) return this
    return this
        .onFocusChanged { state -> focused = state.isFocused || state.hasFocus }
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
            shadowElevation = 0f
        }
        .drawWithContent {
            drawContent()
            if (borderAlpha > 0.01f) {
                val strokePx = 3.5.dp.toPx()
                val inset = strokePx / 2f
                drawRoundRect(
                    color = Color.White.copy(alpha = borderAlpha),
                    topLeft = Offset(inset, inset),
                    size = Size(
                        width = (size.width - strokePx).coerceAtLeast(0f),
                        height = (size.height - strokePx).coerceAtLeast(0f),
                    ),
                    cornerRadius = CornerRadius(
                        cornerRadius.toPx(),
                        cornerRadius.toPx(),
                    ),
                    style = Stroke(width = strokePx),
                )
            }
        }
}

private data class PendingDownload(
    val templatesBySeason: Map<Int, List<DownloadRequestData>>,
    val initialSeason: Int,
    val isMovie: Boolean,
    val poster: String,
    val backdrop: String,
    val year: String,
)

@Composable
fun DetailScreen(
    summary: ContentSummary,
    initialResume: ContinueEntry? = null,
    onBack: () -> Unit,
    onPlay: (PlayRequest) -> Unit,
    onItem: (ContentSummary) -> Unit,
    onOpenDownloads: () -> Unit = {},
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    var reloadKey by remember(summary.type, summary.id) { mutableIntStateOf(0) }
    // Seed from the cache so returning from fullscreen shows the watch page
    // directly, with no shimmer, while a fresh copy loads in background.
    val cachedDetail = remember(summary.type, summary.id) {
        DetailCache.get(summary.type, summary.id)
    }
    var loading by remember(summary.type, summary.id) {
        mutableStateOf(cachedDetail == null)
    }
    var error by remember(summary.type, summary.id) { mutableStateOf<String?>(null) }
    var detail by remember(summary.type, summary.id) {
        mutableStateOf(cachedDetail)
    }
    var season by remember(summary.type, summary.id) {
        mutableIntStateOf(cachedDetail?.seasons?.firstOrNull() ?: 1)
    }
    var pending by remember { mutableStateOf<PendingDownload?>(null) }

    val notificationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { /* download runs either way; notification is best-effort */ }

    fun requestNotifications() {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(
                context, Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    LaunchedEffect(summary.type, summary.id, reloadKey) {
        // Only a cache miss shows the shimmer; a cached page stays on
        // screen during the background refresh.
        if (detail == null) loading = true
        error = null
        try {
            val loaded = ApiClient.detail(summary.type, summary.id)
            DetailCache.put(loaded)
            detail = loaded
            // Do not clobber the season restored from fullscreen playback.
            if (season !in loaded.seasons) {
                season = loaded.seasons.firstOrNull() ?: 1
            }
        } catch (e: Exception) {
            if (detail == null) {
                error = e.message ?: "Could not load. Check your internet."
            }
        }
        loading = false
    }

    Box(Modifier.fillMaxSize()) {
        when {
            loading && detail == null ->
                DetailLoadingShimmer(isMovie = summary.type == "movies")
            error != null && detail == null -> ErrorState(error!!) { reloadKey++ }
            detail != null -> DetailContent(
                detail = detail!!,
                initialResume = initialResume,
                season = season,
                onSeason = { season = it },
                onBack = onBack,
                onPlay = onPlay,
                onItem = onItem,
                onDownloadSheet = { templatesBySeason, initialSeason, isMovie ->
                    requestNotifications()
                    pending = PendingDownload(
                        templatesBySeason = templatesBySeason,
                        initialSeason = initialSeason,
                        isMovie = isMovie,
                        poster = detail?.summary?.poster ?: summary.poster,
                        backdrop = detail?.summary?.backdrop?.ifBlank { detail?.screenshots?.firstOrNull() ?: "" } ?: summary.backdrop,
                        year = detail?.summary?.year ?: summary.year,
                    )
                },
            )
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
    }

    pending?.let { current ->
        DownloadSheet(
            title = detail?.summary?.title ?: summary.title,
            poster = current.poster,
            backdrop = current.backdrop,
            year = current.year,
            templatesBySeason = current.templatesBySeason,
            initialSeason = current.initialSeason,
            isMovie = current.isMovie,
            onDismiss = { pending = null },
            onDownload = { qualityLabel, probeVariantUrl, probeUrl, selected, wifiOnly, audioChoice, subtitleChoice ->
                pending = null
                val repository = DownloadRepository.get(context)
                repository.setWifiOnly(wifiOnly)
                // Enqueue IMMEDIATELY, synchronously. The old flow awaited a
                // "Preparing download…" snackbar and resolved every variant
                // URL inside this composition scope before enqueueing, so
                // tapping Downloads (or Back) right after a multi-select
                // cancelled the coroutine and nothing downloaded. Probe
                // variant belongs to the probed episode only; the rest are
                // resolved in the background by the repository (fallback
                // only — the master prepare does not need them).
                val resolved = selected.map { template ->
                    template.copy(
                        audioChoice = audioChoice,
                        subtitleChoice = subtitleChoice,
                        qualityLabel = qualityLabel,
                        variantUrl = if (template.m3u8Url == probeUrl) {
                            probeVariantUrl
                        } else {
                            null
                        },
                    )
                }
                repository.enqueueSeason(resolved)
                repository.resolveVariantUrlsAsync(resolved)
                scope.launch {
                    val result = snackbar.showSnackbar(
                        message = when {
                            current.isMovie -> "Downloading movie"
                            resolved.size == 1 -> "Downloading 1 episode"
                            else -> "Downloading ${resolved.size} episodes"
                        },
                        actionLabel = "View",
                    )
                    if (result == SnackbarResult.ActionPerformed) {
                        onOpenDownloads()
                    }
                }
            },
        )
    }
}
@Composable
private fun DetailContent(
    detail: ContentDetail,
    initialResume: ContinueEntry? = null,
    season: Int,
    onSeason: (Int) -> Unit,
    onBack: () -> Unit,
    onPlay: (PlayRequest) -> Unit,
    onItem: (ContentSummary) -> Unit,
    onDownloadSheet: (Map<Int, List<DownloadRequestData>>, Int, Boolean) -> Unit,
) {
    val isTv = LocalIsTv.current
    val item = detail.summary
    // Admin-bound manifest key: detail payload first, summary as backup.
    val boundSubtitleKey = detail.subtitleKey.ifBlank { item.subtitleKey }
    val episodes = detail.episodesOf(season)
    // Screenshots shown in reverse order (last first) in both the row and
    // the fullscreen viewer, so indexes/counter match the reversed order.
    val screenshotsReversed = remember(detail.screenshots) {
        detail.screenshots.asReversed()
    }
    var screenshotIndex by remember(item.id) { mutableStateOf<Int?>(null) }
    var seasonMenuOpen by remember { mutableStateOf(false) }
    var visibleEpisodes by remember(item.id) { mutableIntStateOf(20) }
    var pendingEpisodeFocusKey by remember(item.id) {
        mutableStateOf<String?>(null)
    }
    val moreFocus = remember(item.id) { FocusRequester() }
    val lessFocus = remember(item.id) { FocusRequester() }
    // Returning from fullscreen: MainActivity disposed this screen while the
    // player was open, so the player handed the final position/episode back
    // through PlayerHandoff. Seed the inline player from it, then consume it.
    val restore = remember(item.id) { PlayerHandoff.peekReturn(item.id) }
    var selectedEpisode by remember(item.id) { mutableStateOf<Episode?>(null) }
    var server2 by remember(item.id) { mutableStateOf(false) }
    var embedUrl by remember(item.id) { mutableStateOf("") }
    var infoSection by remember(item.id) { mutableStateOf<String?>(null) }
    var watchlisted by remember(item.id) { mutableStateOf(false) }

    var inlineUrl by remember(item.id) {
        mutableStateOf(restore?.url?.takeIf { it.isNotBlank() })
    }
    var inlineTitle by remember(item.id) {
        mutableStateOf(restore?.title ?: item.title)
    }
    var pendingRestorePositionMs by remember(item.id) {
        mutableLongStateOf(restore?.positionMs ?: 0L)
    }
    var pendingRestorePlaying by remember(item.id) {
        mutableStateOf(restore?.wasPlaying ?: true)
    }
    var restoreApplied by remember(item.id) { mutableStateOf(false) }
    // Restore the scroll position only when returning from fullscreen
    // (a handoff return is pending); a fresh visit starts at the top.
    val savedScroll = remember(item.id) {
        if (restore != null) DetailCache.scroll(item.type, item.id) else null
    }
    val listState = rememberLazyListState(
        initialFirstVisibleItemIndex = savedScroll?.first ?: 0,
        initialFirstVisibleItemScrollOffset = savedScroll?.second ?: 0,
    )
    LaunchedEffect(listState, item.type, item.id) {
        snapshotFlow {
            listState.firstVisibleItemIndex to
                listState.firstVisibleItemScrollOffset
        }.collect { (index, offset) ->
            DetailCache.saveScroll(item.type, item.id, index, offset)
        }
    }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val mediaRepository = remember(context) { AppContainer(context).mediaRepository }
    LaunchedEffect(item.id) {
        watchlisted = runCatching { mediaRepository.isWatchlisted(item) }.getOrDefault(false)
    }

    // TV focus memory: requesters for this page's own controls, so entry
    // (fresh, or Back from fullscreen) can restore the exact control that
    // was focused last instead of always starting at the top.
    val hPad = if (isTv) 32.dp else 16.dp
    // One shared shimmer brush for the poster/cast/screenshot placeholders
    // shown while their images load (single animation for the whole page).
    val shimmerBrush = rememberDetailShimmerBrush()
    val watchFocus = remember(item.id) { FocusRequester() }
    val seasonFocus = remember(item.id) { FocusRequester() }
    val downloadFocus = remember(item.id) { FocusRequester() }
    val episodeFocus = remember(item.id) { mutableMapOf<String, FocusRequester>() }
    LaunchedEffect(pendingEpisodeFocusKey, visibleEpisodes) {
        val key = pendingEpisodeFocusKey ?: return@LaunchedEffect
        delay(90L)
        runCatching { episodeFocus[key]?.requestFocus() }
        pendingEpisodeFocusKey = null
    }
    val seasonItemFocus = remember(item.id) { mutableMapOf<Int, FocusRequester>() }
    val screenshotFocus = remember(item.id) { mutableMapOf<Int, FocusRequester>() }

    fun trackFocus(action: String): Modifier =
        Modifier.onFocusChanged { state ->
            if (isTv && state.isFocused) DetailFocusMemory.put(item.id, action)
        }

    // Initial TV focus: when returning from fullscreen, the remembered
    // control for this title (e.g. the episode that was playing);
    // otherwise the Watch button, so a fresh visit starts at the top
    // instead of jumping down to a previously focused episode. Retried a
    // few times because the target may only be composed/laid out after
    // the season tab or episode grid expands.
    LaunchedEffect(item.id) {
        if (!isTv) return@LaunchedEffect
        val stored = if (restore != null) DetailFocusMemory.get(item.id) else null
        if (stored != null && stored.startsWith("episode:")) {
            val parts = stored.split(":")
            val storedSeason = parts.getOrNull(1)?.toIntOrNull()
            val storedNumber = parts.getOrNull(2)?.toIntOrNull()
            if (storedSeason != null && storedNumber != null) {
                if (season != storedSeason) onSeason(storedSeason)
                val index = detail.episodesOf(storedSeason)
                    .indexOfFirst { it.number == storedNumber }
                if (index >= visibleEpisodes) {
                    visibleEpisodes = ((index / 20) + 1) * 20
                }
            }
        }
        delay(90)
        repeat(3) {
            val target = when {
                stored == "season" && detail.seasons.size > 1 -> seasonFocus
                stored == "download" -> downloadFocus
                stored == "play" -> watchFocus
                stored != null && stored.startsWith("episode:") -> {
                    val parts = stored.split(":")
                    episodeFocus["${parts.getOrNull(1)}-${parts.getOrNull(2)}"]
                }
                stored != null && stored.startsWith("screenshot:") ->
                    screenshotFocus[stored.removePrefix("screenshot:").toIntOrNull()]
                else -> watchFocus
            }
            val focused = target != null && runCatching {
                target.requestFocus()
                true
            }.getOrDefault(false)
            if (focused) return@LaunchedEffect
            delay(90)
        }
        runCatching { watchFocus.requestFocus() }
    }

    // Season dropdown on TV: focus the current season when the menu opens
    // (so ▲▼ + OK works immediately), and return focus to the season
    // button when it closes instead of dropping focus entirely.
    var seasonMenuWasOpen by remember(item.id) { mutableStateOf(false) }
    LaunchedEffect(seasonMenuOpen) {
        if (!isTv) return@LaunchedEffect
        if (seasonMenuOpen) {
            seasonMenuWasOpen = true
            delay(80)
            runCatching { seasonItemFocus[season]?.requestFocus() }
        } else if (seasonMenuWasOpen) {
            seasonMenuWasOpen = false
            delay(60)
            runCatching { seasonFocus.requestFocus() }
        }
    }

    // Embedded player: the ONE instance shared with fullscreen via
    // SharedPlayerHolder, so fullscreen/back only swaps the PlayerView
    // surface (no reload/rebuffer). Released when this page is really
    // left; opening fullscreen retains it across this screen's dispose.
    val inlinePlayer = remember(item.id) {
        SharedPlayerHolder.acquire(context, item.id)
    }
    DisposableEffect(item.id) {
        onDispose { SharedPlayerHolder.releaseOnDetailDispose(item.id) }
    }
    // Pause when app goes to background; resume if it was playing.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, inlinePlayer) {
        var wasPlaying = false
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> {
                    wasPlaying = inlinePlayer.isPlaying
                    inlinePlayer.pause()
                }
                Lifecycle.Event.ON_RESUME -> if (wasPlaying) inlinePlayer.play()
                Lifecycle.Event.ON_DESTROY -> SharedPlayerHolder.releaseAll()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(item.id) {
        if (restore != null) PlayerHandoff.consumeReturn(item.id)
    }
    // Resolve the restored episode (and its season tab) once detail is known.
    LaunchedEffect(detail, restore) {
        if (restore != null && !restoreApplied) {
            restoreApplied = true
            val episode = detail.episodes.firstOrNull {
                it.season == restore.season && it.number == restore.number
            }
            if (episode != null) {
                selectedEpisode = episode
                if (season != episode.season) onSeason(episode.season)
            }
        }
    }
    LaunchedEffect(inlineUrl) {
        val url = inlineUrl ?: return@LaunchedEffect
        if (SharedPlayerHolder.isCurrentMedia(item.id, url)) {
            // Returning from fullscreen (or re-tapping the same episode):
            // the shared player already holds this media with its buffer,
            // position and play/pause state. Touch nothing, so playback
            // continues exactly where it was, with no reload or shimmer.
            pendingRestorePositionMs = 0L
            pendingRestorePlaying = true
            return@LaunchedEffect
        }
        inlinePlayer.setMediaItem(
            MediaItem.Builder()
                .setUri(url)
                .setMimeType(MimeTypes.APPLICATION_M3U8)
                .build()
        )
        SharedPlayerHolder.setCurrentUrl(item.id, url)
        inlinePlayer.prepare()
        if (pendingRestorePositionMs > 0L) {
            inlinePlayer.seekTo(pendingRestorePositionMs)
            pendingRestorePositionMs = 0L
        }
        inlinePlayer.playWhenReady = pendingRestorePlaying
        // Only the restored playback honors the old play/pause state; episode
        // taps after this autoplay as before.
        pendingRestorePlaying = true
    }
    // Keep selected episode visible when season changes.
    LaunchedEffect(season) {
        val selected = selectedEpisode
        visibleEpisodes = if (selected != null && selected.season == season) {
            val index = episodes.indexOfFirst { it.number == selected.number }
            if (index >= 20) ((index / 20) + 1) * 20 else 20
        } else {
            20
        }
    }

    fun template(episode: Episode?): DownloadRequestData = DownloadRequestData(
        contentSlug = item.id,
        title = item.title,
        poster = item.poster,
        type = item.type,
        season = episode?.season,
        episode = episode?.number,
        m3u8Url = episode?.m3u8Url ?: detail.movieM3u8Url,
        qualityLabel = "",
        variantUrl = null,
        episodeTitle = episode?.title ?: "",
        duration = episode?.duration ?: "",
        subtitleKey = boundSubtitleKey,
    )

    /**
     * Opens the fullscreen player for [url], handing the episode playlist
     * and resume position over through PlayerHandoff so Back returns to
     * this detail page (scroll/focus restored, no shimmer — see
     * DetailCache). Used by the inline player's fullscreen button on
     * phone, and directly by Watch/episode taps on TV.
     */
    fun launchFullscreen(
        url: String,
        title: String,
        episode: Episode?,
        positionMs: Long,
        wasPlaying: Boolean,
    ) {
        // Do NOT pause: the same ExoPlayer continues in fullscreen, only
        // the PlayerView surface swaps. Retain it so this screen's
        // dispose (MainActivity swaps the composition) cannot release it.
        SharedPlayerHolder.markFullscreen(item.id)
        val playlist = if (detail.isMovie) {
            emptyList()
        } else {
            detail.episodes
                .filter { it.m3u8Url.isNotBlank() }
                .sortedWith(compareBy({ it.season }, { it.number }))
                .map { episode ->
                    PlayerEpisodeRef(
                        season = episode.season,
                        number = episode.number,
                        title = "${item.title} S%02d E%02d".format(
                            Locale.US, episode.season, episode.number
                        ),
                        m3u8Url = episode.m3u8Url,
                    )
                }
        }
        PlayerHandoff.prepareFromInline(
            contentKey = item.id,
            title = title,
            url = url,
            positionMs = positionMs,
            wasPlaying = wasPlaying,
            season = episode?.season,
            number = episode?.number,
            episodes = playlist,
        )
        val currentIndex = playlist.indexOfFirst {
            it.season == episode?.season &&
                it.number == episode?.number
        }
        val nextEpisode = if (currentIndex >= 0) {
            playlist.getOrNull(currentIndex + 1)
        } else {
            null
        }
        onPlay(
            PlayRequest(
                title = title,
                m3u8Url = url,
                startPositionMs = positionMs,
                startPlaying = wasPlaying,
                nextEpisodeTitle = nextEpisode?.title,
                contentTitle = item.title,
                subtitleKey = boundSubtitleKey,
                season = episode?.season,
                episode = episode?.number,
                isMovie = detail.isMovie,
                summary = item,
            )
        )
    }

    fun openFullscreen() {
        val url = inlineUrl ?: return
        val positionMs = inlinePlayer.currentPosition.coerceAtLeast(0L)
        val wasPlaying = inlinePlayer.isPlaying ||
            (inlinePlayer.playWhenReady &&
                inlinePlayer.playbackState !=
                Player.STATE_ENDED)
        launchFullscreen(url, inlineTitle, selectedEpisode, positionMs, wasPlaying)
    }

    fun playEpisode(episode: Episode, startPositionMs: Long = 0L) {
        selectedEpisode = episode
        inlineTitle = "${item.title} S%02d E%02d".format(
            Locale.US, episode.season, episode.number
        )
        if (isTv) {
            // TV: no inline stage — Watch/episode opens the fullscreen
            // player directly (whole screen, no side rail). Resumes the
            // inline position only when re-entering the same episode
            // after returning from fullscreen.
            val resumeMs = when {
                startPositionMs > 0L -> startPositionMs
                inlineUrl == episode.m3u8Url &&
                    inlinePlayer.playbackState != Player.STATE_ENDED ->
                    inlinePlayer.currentPosition.coerceAtLeast(0L)
                else -> 0L
            }
            launchFullscreen(
                url = episode.m3u8Url,
                title = inlineTitle,
                episode = episode,
                positionMs = resumeMs,
                wasPlaying = true,
            )
            return
        }
        if (inlineUrl == episode.m3u8Url) {
            if (startPositionMs > 0L) inlinePlayer.seekTo(startPositionMs)
            inlinePlayer.play()
        } else {
            pendingRestorePositionMs = startPositionMs
            pendingRestorePlaying = true
            inlineUrl = episode.m3u8Url
        }
        scope.launch { listState.animateScrollToItem(0) }
    }

    fun playMovie(startPositionMs: Long = 0L) {
        inlineTitle = item.title
        if (isTv) {
            // TV: straight to fullscreen, like playEpisode.
            if (detail.movieM3u8Url.isBlank()) return
            val resumeMs = when {
                startPositionMs > 0L -> startPositionMs
                inlineUrl == detail.movieM3u8Url &&
                    inlinePlayer.playbackState != Player.STATE_ENDED ->
                    inlinePlayer.currentPosition.coerceAtLeast(0L)
                else -> 0L
            }
            launchFullscreen(
                url = detail.movieM3u8Url,
                title = item.title,
                episode = null,
                positionMs = resumeMs,
                wasPlaying = true,
            )
            return
        }
        if (inlineUrl == detail.movieM3u8Url) {
            if (startPositionMs > 0L) inlinePlayer.seekTo(startPositionMs)
            inlinePlayer.play()
        } else {
            pendingRestorePositionMs = startPositionMs
            pendingRestorePlaying = true
            inlineUrl = detail.movieM3u8Url
        }
        scope.launch { listState.animateScrollToItem(0) }
    }

    fun playEmbed(episode: Episode?) {
        val url = episode?.embedUrl?.takeIf { it.isNotBlank() }
            ?: if (detail.isMovie) detail.movieEmbedUrl else ""
        if (url.isBlank()) return
        selectedEpisode = episode
        inlineTitle = if (episode == null) item.title else
            "${item.title} S%02d E%02d".format(Locale.US, episode.season, episode.number)
        inlinePlayer.pause()
        embedUrl = url
        server2 = true
        scope.launch { listState.animateScrollToItem(0) }
    }

    fun selectServer(useEmbed: Boolean) {
        server2 = useEmbed
        if (useEmbed) {
            val target = selectedEpisode?.takeIf { it.embedUrl.isNotBlank() }
                ?: detail.episodes.firstOrNull { it.season == season && it.embedUrl.isNotBlank() }
            playEmbed(if (detail.isMovie) null else target)
        } else {
            embedUrl = ""
        }
    }

    // Continue Watching: opening from the Home row resumes playback
    // straight away (fullscreen on TV, inline on phone) at the saved
    // position. Runs once per title; a normal visit never auto-plays.
    var initialResumeApplied by remember(item.id) { mutableStateOf(false) }
    LaunchedEffect(detail, initialResume) {
        val resume = initialResume ?: return@LaunchedEffect
        if (initialResumeApplied) return@LaunchedEffect
        initialResumeApplied = true
        if (detail.isMovie) {
            if (detail.movieM3u8Url.isNotBlank()) {
                playMovie(startPositionMs = resume.positionMs)
            }
        } else {
            val episode = detail.episodes.firstOrNull {
                it.season == resume.season && it.number == resume.episode &&
                    it.m3u8Url.isNotBlank()
            } ?: detail.episodes.firstOrNull { it.m3u8Url.isNotBlank() }
            if (episode != null) {
                if (season != episode.season) onSeason(episode.season)
                playEpisode(episode, startPositionMs = resume.positionMs)
            }
        }
    }

    // Inline playback progress -> Continue Watching (fullscreen saves
    // from PlayerScreen). Every 5s is plenty for a resume point.
    LaunchedEffect(inlineUrl, selectedEpisode) {
        val url = inlineUrl ?: return@LaunchedEffect
        while (true) {
            delay(5_000L)
            val position = runCatching {
                inlinePlayer.currentPosition.coerceAtLeast(0L)
            }.getOrDefault(0L)
            val duration = runCatching { inlinePlayer.duration }.getOrDefault(0L)
            if (position > 0L && duration > 0L) {
                ContinueWatchingStore.save(
                    context = context,
                    summary = item,
                    season = selectedEpisode?.season,
                    episode = selectedEpisode?.number,
                    positionMs = position,
                    durationMs = duration,
                )
            }
            if (inlineUrl != url) break
        }
    }

    val firstPlayable = episodes.firstOrNull { it.m3u8Url.isNotBlank() }
    // Backdrop fallback chain: the API backdrop, then the first
    // screenshot (admin keeps the backdrop screenshot first), then the
    // last screenshot, then the poster. A broken/expired backdrop URL
    // used to leave a black panel because the single AsyncImage had no
    // error fallback.
    val backdropCandidates = remember(item.id, detail.screenshots) {
        listOf(
            item.backdrop,
            detail.screenshots.firstOrNull().orEmpty(),
            detail.screenshots.lastOrNull().orEmpty(),
            item.poster,
        ).filter { it.isNotBlank() }.distinct()
    }
    var backdropIndex by remember(item.id) { mutableIntStateOf(0) }

    val detailScreenHeightDp = LocalConfiguration.current.screenHeightDp
    // TV stage capped so backdrop + poster/meta + Play fit the first
    // viewport: initial focus lands on Play, and a taller stage made
    // focus relocation scroll the backdrop off the top (the reported
    // "top picture does not show" bug).
    val tvStageHeight = (detailScreenHeightDp * 0.38f).dp.coerceIn(200.dp, 340.dp)
    LazyColumn(state = listState, modifier = Modifier.fillMaxSize().tvFocusRestorer()) {
        // ---- Embedded player stage (backdrop until play) ----
        // TV: a rounded panel capped at ~48% of viewport height (the
        // content area is wide now the rail is collapsed; a 16:9 box
        // would fill the whole screen and push every action below the
        // fold). Phone: full-width 16:9 as before.
        item {
            Box(
                Modifier
                    .fillMaxWidth()
                    .then(
                        if (isTv) {
                            Modifier
                                .padding(
                                    start = TvContentPaddingH,
                                    end = TvContentPaddingH,
                                    top = 24.dp,
                                )
                                .height(tvStageHeight)
                                .clip(RoundedCornerShape(20.dp))
                        } else {
                            Modifier.aspectRatio(16f / 9f)
                        }
                    )
                    .background(Color.Black)
            ) {
                if (server2 && embedUrl.isNotBlank()) {
                    EmbedWebPlayer(url = embedUrl, modifier = Modifier.fillMaxSize())
                } else if (inlineUrl == null) {
                    ShimmerBox(shimmerBrush, Modifier.fillMaxSize())
                    val backdropUrl = backdropCandidates
                        .getOrNull(backdropIndex)
                        ?: backdropCandidates.lastOrNull().orEmpty()
                    if (backdropUrl.isNotBlank()) {
                        AsyncImage(
                            model = posterUrl(backdropUrl, "w780"),
                            contentDescription = item.title,
                            contentScale = ContentScale.Crop,
                            onError = {
                                if (backdropIndex < backdropCandidates.lastIndex) {
                                    backdropIndex++
                                }
                            },
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                    Box(
                        Modifier
                            .fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    listOf(
                                        Color.Black.copy(alpha = 0.18f),
                                        Color.Transparent,
                                        MaterialTheme.colorScheme.background.copy(alpha = 0.38f),
                                    )
                                )
                            )
                    )
                } else {
                    InlineWatchPlayer(
                        player = inlinePlayer,
                        onFullscreen = { openFullscreen() },
                        modifier = Modifier.fillMaxSize(),
                        subtitleTitle = item.title,
                        subtitleKey = boundSubtitleKey,
                        season = selectedEpisode?.season,
                        episode = selectedEpisode?.number,
                        isMovie = detail.isMovie,
                    )
                }
            }
        }
        // ---- Poster + title + meta ----
        item {
            Column(Modifier.padding(horizontal = hPad, vertical = 12.dp)) {
                Row {
                    Box(
                        Modifier
                            .width(if (isTv) 110.dp else 96.dp)
                            .aspectRatio(2f / 3f)
                            .clip(RoundedCornerShape(12.dp))
                    ) {
                        ShimmerBox(shimmerBrush, Modifier.fillMaxSize())
                        AsyncImage(
                            model = posterUrl(item.poster),
                            contentDescription = item.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            item.title,
                            style = if (isTv) {
                                MaterialTheme.typography.headlineLarge
                            } else {
                                MaterialTheme.typography.headlineSmall
                            },
                            fontWeight = FontWeight.Bold,
                        )
                        Spacer(Modifier.height(6.dp))
                        // One meta line: ★ rating · year · quality · country.
                        val metaRest = listOf(item.year, item.quality, detail.country)
                            .filter { it.isNotBlank() }.joinToString(" · ")
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (item.rating > 0) {
                                Icon(
                                    AppIcons.Star,
                                    contentDescription = null,
                                    tint = Color(0xFFFFC107),
                                    modifier = Modifier.size(if (isTv) 20.dp else 16.dp),
                                )
                                Spacer(Modifier.width(3.dp))
                                Text(
                                    String.format(Locale.US, "%.1f", item.rating),
                                    fontWeight = FontWeight.SemiBold,
                                    style = if (isTv) {
                                        MaterialTheme.typography.bodyLarge
                                    } else {
                                        MaterialTheme.typography.bodyMedium
                                    },
                                )
                                if (metaRest.isNotBlank()) {
                                    Text(
                                        "  ·  ",
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        style = if (isTv) {
                                            MaterialTheme.typography.bodyLarge
                                        } else {
                                            MaterialTheme.typography.bodyMedium
                                        },
                                    )
                                }
                            }
                            if (metaRest.isNotBlank()) {
                                Text(
                                    metaRest,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    style = if (isTv) {
                                        MaterialTheme.typography.bodyLarge
                                    } else {
                                        MaterialTheme.typography.bodyMedium
                                    },
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false),
                                )
                            }
                        }
                        // No status ("Completed"/"Ongoing") in the meta
                        // line for any type; it stays a catalog filter only.
                        // Subtitles/Audio each get a small icon line.
                        if (detail.subtitles.isNotEmpty()) {
                            Spacer(Modifier.height(5.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    AppIcons.ClosedCaption,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(if (isTv) 20.dp else 16.dp),
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    "Subtitles: " +
                                        detail.subtitles.joinToString(", "),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    style = if (isTv) {
                                        MaterialTheme.typography.bodyMedium
                                    } else {
                                        MaterialTheme.typography.bodySmall
                                    },
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        if (item.languages.isNotEmpty()) {
                            Spacer(Modifier.height(4.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    AppIcons.Audiotrack,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(if (isTv) 20.dp else 16.dp),
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    "Audio: " + item.languages.joinToString(", "),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    style = if (isTv) {
                                        MaterialTheme.typography.bodyMedium
                                    } else {
                                        MaterialTheme.typography.bodySmall
                                    },
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
                if (item.genres.isNotEmpty()) {
                    Spacer(Modifier.height(12.dp))
                    // Genre chips: light teal-filled pills with a small
                    // dot, one horizontally scrolling line (display only,
                    // never a TV focus stop).
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(item.genres) { genre ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .tvSkipFocus()
                                    .clip(CircleShape)
                                    .background(
                                        MaterialTheme.colorScheme.primary
                                            .copy(alpha = 0.14f)
                                    )
                                    .border(
                                        width = 1.dp,
                                        color = MaterialTheme.colorScheme.primary
                                            .copy(alpha = 0.28f),
                                        shape = CircleShape,
                                    )
                                    .padding(
                                        horizontal = if (isTv) 16.dp else 12.dp,
                                        vertical = if (isTv) 9.dp else 7.dp,
                                    ),
                            ) {
                                Box(
                                    Modifier
                                        .size(6.dp)
                                        .clip(CircleShape)
                                        .background(
                                            MaterialTheme.colorScheme.primary
                                        )
                                )
                                Spacer(Modifier.width(7.dp))
                                Text(
                                    genre,
                                    style = if (isTv) {
                                        MaterialTheme.typography.titleSmall
                                    } else {
                                        MaterialTheme.typography.labelLarge
                                    },
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }
                // ---- Play / Download actions ----
                Spacer(Modifier.height(16.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Button(
                        onClick = {
                            if (server2) {
                                val target = selectedEpisode?.takeIf {
                                    it.season == season && it.embedUrl.isNotBlank()
                                } ?: episodes.firstOrNull { it.embedUrl.isNotBlank() }
                                playEmbed(if (detail.isMovie) null else target)
                            } else if (detail.isMovie) {
                                playMovie()
                            } else {
                                val target = selectedEpisode?.takeIf {
                                    it.season == season && it.m3u8Url.isNotBlank()
                                } ?: firstPlayable
                                if (target != null) playEpisode(target)
                            }
                        },
                        enabled = if (server2) {
                            if (detail.isMovie) detail.movieEmbedUrl.isNotBlank()
                            else episodes.any { it.embedUrl.isNotBlank() }
                        } else if (detail.isMovie) {
                            detail.movieM3u8Url.isNotBlank()
                        } else {
                            firstPlayable != null
                        },
                        shape = RoundedCornerShape(28.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(if (isTv) 60.dp else 52.dp)
                            .focusRequester(watchFocus)
                            .then(trackFocus("watch"))
                            .tvBringIntoViewOnFocus(
                                topInset = tvStageHeight + 260.dp
                            )
                            .tvWhiteFocusBorder(
                                cornerRadius = 28.dp,
                                focusedScale = 1.03f,
                            ),
                    ) {
                        Icon(
                            AppIcons.PlayArrow,
                            contentDescription = null,
                            modifier = Modifier.size(if (isTv) 28.dp else 24.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        val watchTarget = selectedEpisode?.takeIf { it.season == season }
                            ?: firstPlayable
                        Text(
                            if (detail.isMovie || watchTarget == null) {
                                "Play"
                            } else {
                                "Play S${watchTarget.season} E${watchTarget.number}"
                            },
                            style = MaterialTheme.typography.titleMedium,
                        )
                    }
                    run {
                        FilledTonalIconButton(
                            onClick = {
                                if (detail.isMovie) {
                                    onDownloadSheet(
                                        mapOf(0 to listOf(template(null))), 0, true
                                    )
                                } else {
                                    onDownloadSheet(
                                        detail.seasons.associateWith { s ->
                                            detail.episodesOf(s)
                                                .filter { it.m3u8Url.isNotBlank() }
                                                .map { template(it) }
                                        }.filterValues { it.isNotEmpty() },
                                        season,
                                        false,
                                    )
                                }
                            },
                            enabled = if (detail.isMovie) {
                                detail.movieM3u8Url.isNotBlank()
                            } else {
                                episodes.any { it.m3u8Url.isNotBlank() }
                            },
                            modifier = Modifier
                                .size(if (isTv) 60.dp else 52.dp)
                                .focusRequester(downloadFocus)
                                .then(trackFocus("download"))
                                .tvWhiteFocusBorder(
                                    cornerRadius = 28.dp,
                                    focusedScale = 1.08f,
                                ),
                        ) {
                            Icon(
                                AppIcons.Download,
                                contentDescription = "Download",
                            )
                        }
                    }
                }
                Spacer(Modifier.height(14.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    listOf(false to "Server 1", true to "Server 2 Embed").forEach { (embed, label) ->
                        val selected = server2 == embed
                        val hasSource = if (!embed) {
                            if (detail.isMovie) detail.movieM3u8Url.isNotBlank()
                            else episodes.any { it.m3u8Url.isNotBlank() }
                        } else {
                            if (detail.isMovie) detail.movieEmbedUrl.isNotBlank()
                            else episodes.any { it.embedUrl.isNotBlank() }
                        }
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .weight(1f)
                                .height(if (isTv) 52.dp else 44.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .background(
                                    if (selected) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.surfaceContainerHigh
                                )
                                .clickable(enabled = hasSource) { selectServer(embed) }
                                .tvWhiteFocusBorder(cornerRadius = 999.dp, focusedScale = 1.03f),
                        ) {
                            Text(
                                label,
                                color = when {
                                    selected -> MaterialTheme.colorScheme.onPrimary
                                    hasSource -> MaterialTheme.colorScheme.onSurface
                                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                fontWeight = FontWeight.Bold,
                                style = MaterialTheme.typography.labelLarge,
                            )
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    listOf("Cast", "Storyline", "More Like This").forEach { label ->
                        val selected = infoSection == label
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .weight(1f)
                                .height(if (isTv) 52.dp else 42.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(
                                    if (selected) MaterialTheme.colorScheme.primaryContainer
                                    else MaterialTheme.colorScheme.surfaceContainer
                                )
                                .clickable {
                                    infoSection = if (selected) null else label
                                    if (label == "More Like This" && !selected) {
                                        scope.launch {
                                            listState.animateScrollToItem(
                                                listState.layoutInfo.totalItemsCount - 2
                                            )
                                        }
                                    }
                                }
                                .tvWhiteFocusBorder(cornerRadius = 12.dp, focusedScale = 1.03f),
                        ) {
                            Text(
                                label,
                                fontWeight = FontWeight.SemiBold,
                                style = MaterialTheme.typography.labelLarge,
                                maxLines = 1,
                            )
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    OutlinedButton(
                        onClick = {
                            scope.launch {
                                watchlisted = runCatching {
                                    mediaRepository.toggleWatchlist(item)
                                }.getOrDefault(watchlisted)
                            }
                        },
                        modifier = Modifier.weight(1f).tvWhiteFocusBorder(cornerRadius = 12.dp),
                    ) { Text(if (watchlisted) "✓ My List" else "+ My List") }
                    if (detail.trailerUrl.isNotBlank()) {
                        OutlinedButton(
                            onClick = {
                                server2 = false
                                embedUrl = ""
                                inlineTitle = "${item.title} Trailer"
                                inlineUrl = detail.trailerUrl
                                scope.launch { listState.animateScrollToItem(0) }
                            },
                            modifier = Modifier.weight(1f).tvWhiteFocusBorder(cornerRadius = 12.dp),
                        ) { Text("Trailer") }
                    }
                    OutlinedButton(
                        onClick = {
                            val share = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_SUBJECT, item.title)
                                putExtra(
                                    Intent.EXTRA_TEXT,
                                    "${item.title}\nhttps://btspro.bond/${item.type}/${item.id}",
                                )
                            }
                            runCatching {
                                context.startActivity(Intent.createChooser(share, "Share"))
                            }
                        },
                        modifier = Modifier.weight(1f).tvWhiteFocusBorder(cornerRadius = 12.dp),
                    ) { Text("Share") }
                }
                if (detail.isMovie && detail.movieM3u8Url.isBlank() && detail.movieEmbedUrl.isBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "Stream not available yet.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                if (infoSection == "Storyline" && detail.storyline.isNotBlank()) {
                    Spacer(Modifier.height(18.dp))
                    Text(
                        "Storyline",
                        style = if (isTv) {
                            MaterialTheme.typography.titleLarge
                        } else {
                            MaterialTheme.typography.titleMedium
                        },
                        fontWeight = FontWeight.Bold,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        detail.storyline,
                        style = if (isTv) {
                            MaterialTheme.typography.bodyLarge
                        } else {
                            MaterialTheme.typography.bodyMedium
                        },
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (infoSection == "Cast" && detail.cast.isNotEmpty()) {
                    Spacer(Modifier.height(18.dp))
                    Text(
                        "Cast",
                        style = if (isTv) {
                            MaterialTheme.typography.titleLarge
                        } else {
                            MaterialTheme.typography.titleMedium
                        },
                        fontWeight = FontWeight.Bold,
                    )
                    Spacer(Modifier.height(8.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp), modifier = Modifier.tvSkipFocus()) {
                        items(detail.cast) { member ->
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier.width(if (isTv) 92.dp else 72.dp),
                            ) {
                                Box(
                                    Modifier
                                        .size(if (isTv) 72.dp else 56.dp)
                                        .clip(CircleShape)
                                ) {
                                    ShimmerBox(
                                        shimmerBrush,
                                        Modifier.fillMaxSize(),
                                        shape = CircleShape,
                                    )
                                    AsyncImage(
                                        model = posterUrl(member.avatar, "w185"),
                                        contentDescription = member.name,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                }
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    member.name,
                                    style = if (isTv) {
                                        MaterialTheme.typography.bodyMedium
                                    } else {
                                        MaterialTheme.typography.bodySmall
                                    },
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (member.character.isNotBlank()) {
                                    Text(
                                        member.character,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
        // ---- Episodes: grid only, no duplicate list ----
        if (!detail.isMovie) {
            item {
                Column(Modifier.padding(horizontal = hPad)) {
                    Spacer(Modifier.height(8.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            "Episodes",
                            style = if (isTv) {
                                MaterialTheme.typography.titleLarge
                            } else {
                                MaterialTheme.typography.titleMedium
                            },
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.weight(1f),
                        )
                        if (detail.seasons.isNotEmpty()) {
                            Box {
                                OutlinedButton(
                                    onClick = { seasonMenuOpen = true },
                                    modifier = Modifier
                                        .then(
                                            if (isTv) Modifier.height(56.dp)
                                            else Modifier
                                        )
                                        .focusRequester(seasonFocus)
                                        .then(trackFocus("season"))
                                        .tvWhiteFocusBorder(
                                            cornerRadius = 28.dp,
                                            focusedScale = 1.05f,
                                        ),
                                ) {
                                    Text(
                                        "Season $season",
                                        style = if (isTv) {
                                            MaterialTheme.typography.titleMedium
                                        } else {
                                            MaterialTheme.typography.labelLarge
                                        },
                                    )
                                    Icon(
                                        AppIcons.ArrowDropDown,
                                        contentDescription = "Select season",
                                    )
                                }
                                DropdownMenu(
                                    expanded = seasonMenuOpen,
                                    onDismissRequest = { seasonMenuOpen = false },
                                    modifier = if (isTv) {
                                        Modifier
                                            .width(280.dp)
                                            .background(Color(0xFF142326))
                                    } else {
                                        Modifier
                                    },
                                ) {
                                    detail.seasons.forEach { s ->
                                        DropdownMenuItem(
                                            text = {
                                                Text(
                                                    "Season $s",
                                                    style = if (isTv) {
                                                        MaterialTheme.typography.titleMedium
                                                    } else {
                                                        MaterialTheme.typography.bodyLarge
                                                    },
                                                    color = if (isTv) {
                                                        Color.White
                                                    } else {
                                                        Color.Unspecified
                                                    },
                                                )
                                            },
                                            leadingIcon = if (s == season) {
                                                {
                                                    Icon(
                                                        AppIcons.Check,
                                                        contentDescription = null,
                                                    )
                                                }
                                            } else {
                                                null
                                            },
                                            onClick = {
                                                onSeason(s)
                                                seasonMenuOpen = false
                                            },
                                            modifier = Modifier
                                                .then(
                                                    if (isTv) Modifier.height(56.dp)
                                                    else Modifier
                                                )
                                                .focusRequester(
                                                    seasonItemFocus.getOrPut(s) {
                                                        FocusRequester()
                                                    }
                                                )
                                                .tvWhiteFocusBorder(
                                                    cornerRadius = 8.dp,
                                                    focusedScale = 1.02f,
                                                ),
                                        )
                                    }
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                }
            }
            if (episodes.isEmpty()) {
                item {
                    Text(
                        "No episodes yet.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = hPad, vertical = 12.dp),
                    )
                }
            } else {
                item {
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(if (isTv) 12.dp else 8.dp),
                        contentPadding = PaddingValues(horizontal = hPad, vertical = if (isTv) 10.dp else 4.dp),
                        modifier = Modifier.fillMaxWidth().tvFocusRestorer(),
                    ) {
                        items(episodes, key = { "${it.season}-${it.number}" }) { episode ->
                            val available = episode.m3u8Url.isNotBlank() || episode.embedUrl.isNotBlank()
                            val isSelected = selectedEpisode?.season == episode.season &&
                                selectedEpisode?.number == episode.number
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .width(if (isTv) 92.dp else 64.dp)
                                    .height(if (isTv) 64.dp else 52.dp)
                                    .focusRequester(
                                        episodeFocus.getOrPut("${episode.season}-${episode.number}") {
                                            FocusRequester()
                                        }
                                    )
                                    .then(trackFocus("episode:${episode.season}:${episode.number}"))
                                    .tvWhiteFocusBorder(cornerRadius = 14.dp, focusedScale = 1.06f)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(
                                        when {
                                            isSelected -> MaterialTheme.colorScheme.primary
                                            available -> MaterialTheme.colorScheme.surfaceContainerHigh
                                            else -> MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.45f)
                                        }
                                    )
                                    .clickable(enabled = available) {
                                        if (server2 && episode.embedUrl.isNotBlank()) {
                                            playEmbed(episode)
                                        } else {
                                            server2 = false
                                            embedUrl = ""
                                            playEpisode(episode)
                                        }
                                    },
                            ) {
                                Text(
                                    "E${episode.number}",
                                    style = if (isTv) MaterialTheme.typography.titleLarge
                                    else MaterialTheme.typography.bodyLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = when {
                                        isSelected -> MaterialTheme.colorScheme.onPrimary
                                        available -> MaterialTheme.colorScheme.onSurface
                                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                )
                                if (episode.isNew) {
                                    Box(
                                        Modifier
                                            .align(Alignment.TopStart)
                                            .padding(5.dp)
                                            .size(7.dp)
                                            .clip(CircleShape)
                                            .background(MaterialTheme.colorScheme.primary)
                                    )
                                }
                            }
                        }
                    }
                }
                item {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = hPad, vertical = 4.dp),
                    ) {
                        Text(
                            if (isTv) {
                                "Select an episode to play"
                            } else {
                                "Tap an episode to play"
                            },
                            style = if (isTv) {
                                MaterialTheme.typography.bodyMedium
                            } else {
                                MaterialTheme.typography.bodySmall
                            },
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
        // ---- Screenshots (below episodes) ----
        if (detail.screenshots.isNotEmpty()) {
            item {
                Column(Modifier.padding(horizontal = hPad)) {
                if (detail.screenshots.isNotEmpty()) {
                    Spacer(Modifier.height(16.dp))
                    Text(
                        "Screenshots",
                        style = if (isTv) {
                            MaterialTheme.typography.titleLarge
                        } else {
                            MaterialTheme.typography.titleMedium
                        },
                        fontWeight = FontWeight.Bold,
                    )
                    Spacer(Modifier.height(8.dp))
                    LazyRow(
                        modifier = Modifier.tvFocusRestorer(),
                        contentPadding = PaddingValues(
                            vertical = if (isTv) 8.dp else 0.dp,
                        ),
                        horizontalArrangement = Arrangement.spacedBy(
                            if (isTv) 14.dp else 10.dp,
                        ),
                    ) {
                        items(screenshotsReversed.size) { index ->
                            Box(
                                Modifier
                                    .width(if (isTv) 360.dp else 220.dp)
                                    .aspectRatio(16f / 9f)
                                    .focusRequester(
                                        screenshotFocus.getOrPut(index) {
                                            FocusRequester()
                                        }
                                    )
                                    .then(trackFocus("screenshot:$index"))
                                    .tvWhiteFocusBorder(
                                        cornerRadius = 12.dp,
                                        focusedScale = 1.04f,
                                    )
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable { screenshotIndex = index }
                            ) {
                                ShimmerBox(shimmerBrush, Modifier.fillMaxSize())
                                AsyncImage(
                                    model = posterUrl(screenshotsReversed[index], "w500"),
                                    contentDescription = "Screenshot ${index + 1}",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                        }
                    }
                }
                }
            }
        }
        if (detail.related.isNotEmpty()) {
            item {
                Spacer(Modifier.height(12.dp))
                Box(
                    Modifier.padding(
                        start = if (isTv) hPad - 16.dp else 0.dp
                    )
                ) {
                    ContentRow("More Like This", detail.related, onItem)
                }
            }
        }
        item { Spacer(Modifier.height(32.dp)) }
    }

    screenshotIndex?.let { start ->
        ScreenshotViewer(
            screenshots = screenshotsReversed,
            startIndex = start,
            onDismiss = {
                screenshotIndex = null
                if (isTv) {
                    // Return focus to the screenshot that was opened.
                    scope.launch {
                        delay(60)
                        runCatching { screenshotFocus[start]?.requestFocus() }
                    }
                }
            },
        )
    }
}

@Composable
private fun EmbedWebPlayer(url: String, modifier: Modifier = Modifier) {
    AndroidView(
        modifier = modifier.background(Color.Black),
        factory = { context ->
            WebView(context).apply {
                setBackgroundColor(android.graphics.Color.BLACK)
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.mediaPlaybackRequiresUserGesture = false
                settings.loadWithOverviewMode = true
                settings.useWideViewPort = true
                webViewClient = WebViewClient()
                webChromeClient = WebChromeClient()
                loadUrl(url)
            }
        },
        update = { webView ->
            if (webView.url != url) webView.loadUrl(url)
        },
        onRelease = { webView ->
            webView.stopLoading()
            webView.destroy()
        },
    )
}

@Composable
private fun ScreenshotViewer(
    screenshots: List<String>,
    startIndex: Int,
    onDismiss: () -> Unit,
) {
    val isTv = LocalIsTv.current
    val scope = rememberCoroutineScope()
    val pagerState = rememberPagerState(
        initialPage = startIndex.coerceIn(0, (screenshots.size - 1).coerceAtLeast(0)),
        pageCount = { screenshots.size },
    )
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black)
                .then(
                    if (isTv) {
                        Modifier.onPreviewKeyEvent { event ->
                            if (event.type != KeyEventType.KeyDown) {
                                false
                            } else {
                                when (event.key) {
                                    Key.DirectionLeft -> {
                                        scope.launch {
                                            pagerState.animateScrollToPage(
                                                (pagerState.currentPage - 1)
                                                    .coerceAtLeast(0)
                                            )
                                        }
                                        true
                                    }
                                    Key.DirectionRight -> {
                                        scope.launch {
                                            pagerState.animateScrollToPage(
                                                (pagerState.currentPage + 1)
                                                    .coerceAtMost(
                                                        screenshots.size - 1
                                                    )
                                            )
                                        }
                                        true
                                    }
                                    else -> false
                                }
                            }
                        }
                    } else {
                        Modifier
                    }
                )
        ) {
            HorizontalPager(
                state = pagerState,
                modifier = Modifier.fillMaxSize(),
            ) { page ->
                AsyncImage(
                    model = posterUrl(screenshots[page], "w1280"),
                    contentDescription = "Screenshot ${page + 1}",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            Text(
                "${pagerState.currentPage + 1} / ${screenshots.size}",
                color = Color.White,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .statusBarsPadding()
                    .padding(16.dp),
            )
            IconButton(
                onClick = onDismiss,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .statusBarsPadding()
                    .padding(8.dp)
                    .tvWhiteFocusBorder(cornerRadius = 28.dp, focusedScale = 1.1f)
                    .tvInitialFocus()
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.15f)),
            ) {
                Icon(
                    AppIcons.Close,
                    contentDescription = "Close",
                    tint = Color.White,
                )
            }
        }
    }
}

/**
 * Shared dark shimmer brush for the watch page: the full-page loading
 * placeholder and the poster/cast/screenshot image placeholders all sweep
 * together from this one animation. Dark themes (and TV always) get a
 * deep teal-grey base with a restrained lighter band, so loading never
 * flashes bright; the light theme keeps soft tones near its background.
 */
@Composable
private fun rememberDetailShimmerBrush(): Brush {
    val isTv = LocalIsTv.current
    val scheme = MaterialTheme.colorScheme
    val darkTheme = scheme.background.luminance() < 0.5f
    val transition = rememberInfiniteTransition(label = "detailShimmer")
    val progress by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1300, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "detailShimmerProgress",
    )
    val base = when {
        isTv -> Color(0xFF1B2E33)
        darkTheme -> scheme.surfaceContainerHigh
        else -> scheme.surfaceVariant
    }
    val highlight = when {
        isTv -> Color(0xFF2E474F)
        darkTheme -> scheme.surfaceContainerHighest
        else -> scheme.surfaceContainerLow
    }
    return Brush.linearGradient(
        colors = listOf(base, highlight, base),
        start = Offset(x = -700f + 1500f * progress, y = 0f),
        end = Offset(x = 0f + 1500f * progress, y = 220f),
    )
}

/**
 * Shimmer placeholder mirroring the real watch-page layout in the same
 * order and sizes (player 16:9 / TV panel, poster + title/meta lines,
 * genre chips, Play pill, storyline, cast circles, episode grid,
 * screenshots) so content arriving does not make the page jump. Movies
 * get the download circle beside Play and no episode grid; series get a
 * full-width Play pill and the grid. Local implementation; no spinner.
 */
@Composable
private fun DetailLoadingShimmer(isMovie: Boolean) {
    val isTv = LocalIsTv.current
    val brush = rememberDetailShimmerBrush()
    val hPad = if (isTv) 32.dp else 16.dp
    val lineShape = RoundedCornerShape(6.dp)
    Column(
        modifier = Modifier
            .fillMaxSize()
            .then(
                if (isTv) Modifier.background(Color(0xFF0A1416))
                else Modifier
            )
    ) {
        // Player stage: TV rounded panel capped like the real one,
        // phone full-width 16:9.
        val screenHeightDp = LocalConfiguration.current.screenHeightDp
        Box(
            Modifier
                .fillMaxWidth()
                .then(
                    if (isTv) {
                        Modifier
                            .padding(
                                start = TvContentPaddingH,
                                end = TvContentPaddingH,
                                top = 24.dp,
                            )
                            .height(
                                (screenHeightDp * 0.38f).dp
                                    .coerceIn(200.dp, 340.dp)
                            )
                            .clip(RoundedCornerShape(20.dp))
                    } else {
                        Modifier.aspectRatio(16f / 9f)
                    }
                )
                .background(brush)
        )
        Column(Modifier.padding(horizontal = hPad, vertical = 12.dp)) {
            // Poster + title/meta.
            Row {
                ShimmerBox(
                    brush,
                    Modifier
                        .width(if (isTv) 110.dp else 96.dp)
                        .aspectRatio(2f / 3f),
                )
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    ShimmerBox(
                        brush,
                        Modifier.fillMaxWidth(0.85f)
                            .height(if (isTv) 34.dp else 26.dp),
                        shape = lineShape,
                    )
                    Spacer(Modifier.height(10.dp))
                    ShimmerBox(
                        brush,
                        Modifier.fillMaxWidth(0.65f).height(16.dp),
                        shape = lineShape,
                    )
                    Spacer(Modifier.height(9.dp))
                    ShimmerBox(
                        brush,
                        Modifier.fillMaxWidth(0.5f).height(14.dp),
                        shape = lineShape,
                    )
                    Spacer(Modifier.height(8.dp))
                    ShimmerBox(
                        brush,
                        Modifier.fillMaxWidth(0.58f).height(14.dp),
                        shape = lineShape,
                    )
                }
            }
            // Genre chips.
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(84.dp, 104.dp, 72.dp).forEach { chipWidth ->
                    ShimmerBox(
                        brush,
                        Modifier.width(chipWidth)
                            .height(if (isTv) 38.dp else 32.dp),
                        shape = CircleShape,
                    )
                }
            }
            // Play pill (full width; movies also get the download circle).
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                ShimmerBox(
                    brush,
                    Modifier.weight(1f).height(if (isTv) 60.dp else 52.dp),
                    shape = RoundedCornerShape(28.dp),
                )
                if (isMovie) {
                    ShimmerBox(
                        brush,
                        Modifier.size(if (isTv) 60.dp else 52.dp),
                        shape = CircleShape,
                    )
                }
            }
            // Storyline.
            Spacer(Modifier.height(18.dp))
            ShimmerBox(brush, Modifier.width(110.dp).height(20.dp), shape = lineShape)
            Spacer(Modifier.height(8.dp))
            ShimmerBox(brush, Modifier.fillMaxWidth().height(14.dp), shape = lineShape)
            Spacer(Modifier.height(6.dp))
            ShimmerBox(
                brush,
                Modifier.fillMaxWidth(0.92f).height(14.dp),
                shape = lineShape,
            )
            Spacer(Modifier.height(6.dp))
            ShimmerBox(
                brush,
                Modifier.fillMaxWidth(0.6f).height(14.dp),
                shape = lineShape,
            )
            // Cast circles + name lines.
            Spacer(Modifier.height(18.dp))
            ShimmerBox(brush, Modifier.width(64.dp).height(20.dp), shape = lineShape)
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                repeat(if (isTv) 7 else 5) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.width(if (isTv) 92.dp else 72.dp),
                    ) {
                        ShimmerBox(
                            brush,
                            Modifier.size(if (isTv) 72.dp else 56.dp),
                            shape = CircleShape,
                        )
                        Spacer(Modifier.height(6.dp))
                        ShimmerBox(
                            brush,
                            Modifier.fillMaxWidth(0.8f).height(12.dp),
                            shape = lineShape,
                        )
                        Spacer(Modifier.height(4.dp))
                        ShimmerBox(
                            brush,
                            Modifier.fillMaxWidth(0.6f).height(10.dp),
                            shape = lineShape,
                        )
                    }
                }
            }
            if (!isMovie) {
                // Episodes header (title + download circle) + grid.
                Spacer(Modifier.height(20.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    ShimmerBox(
                        brush,
                        Modifier.width(110.dp).height(20.dp),
                        shape = lineShape,
                    )
                    Spacer(Modifier.weight(1f))
                    ShimmerBox(
                        brush,
                        Modifier.size(if (isTv) 56.dp else 40.dp),
                        shape = CircleShape,
                    )
                }
                Spacer(Modifier.height(10.dp))
                repeat(2) { row ->
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(
                            if (isTv) 12.dp else 8.dp
                        )
                    ) {
                        repeat(if (isTv) 8 else 5) {
                            ShimmerBox(
                                brush,
                                Modifier.weight(1f)
                                    .height(if (isTv) 64.dp else 52.dp),
                                shape = RoundedCornerShape(10.dp),
                            )
                        }
                    }
                    if (row == 0) {
                        Spacer(Modifier.height(if (isTv) 12.dp else 8.dp))
                    }
                }
            }
            // Screenshots.
            Spacer(Modifier.height(20.dp))
            ShimmerBox(brush, Modifier.width(130.dp).height(20.dp), shape = lineShape)
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                repeat(2) {
                    ShimmerBox(
                        brush,
                        Modifier
                            .width(if (isTv) 360.dp else 220.dp)
                            .aspectRatio(16f / 9f),
                    )
                }
            }
        }
    }
}

@Composable
private fun ShimmerBox(
    brush: Brush,
    modifier: Modifier,
    shape: androidx.compose.ui.graphics.Shape = RoundedCornerShape(12.dp),
) {
    Box(
        modifier
            .clip(shape)
            .background(brush)
    )
}
