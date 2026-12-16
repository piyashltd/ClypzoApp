@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.clypzo.app.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AssistChip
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import coil.compose.AsyncImage
import com.clypzo.app.data.ApiClient
import com.clypzo.app.data.ContentDetail
import com.clypzo.app.data.ContentSummary
import com.clypzo.app.data.Episode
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
import com.clypzo.app.player.createInlineWatchPlayer
import com.clypzo.app.player.PlayerEpisodeRef
import com.clypzo.app.player.PlayerHandoff
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URI
import java.util.Locale
import java.util.concurrent.TimeUnit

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
    val season: Int? = null,
    val episode: Int? = null,
    val isMovie: Boolean = false,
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

private data class PendingDownload(
    val templatesBySeason: Map<Int, List<DownloadRequestData>>,
    val initialSeason: Int,
    val isMovie: Boolean,
    val poster: String,
)

@Composable
fun DetailScreen(
    summary: ContentSummary,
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
            loading && detail == null -> DetailLoadingShimmer()
            error != null && detail == null -> ErrorState(error!!) { reloadKey++ }
            detail != null -> DetailContent(
                detail = detail!!,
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
            templatesBySeason = current.templatesBySeason,
            initialSeason = current.initialSeason,
            isMovie = current.isMovie,
            onDismiss = { pending = null },
            onDownload = { qualityLabel, probeVariantUrl, probeUrl, selected, wifiOnly ->
                pending = null
                val repository = DownloadRepository.get(context)
                repository.setWifiOnly(wifiOnly)
                scope.launch {
                    if (selected.size > 1) {
                        snackbar.showSnackbar("Preparing download…")
                    }
                    // Probe variant belongs to the probed episode only; resolve
                    // the same quality for every other selected episode.
                    val resolved = withContext(Dispatchers.IO) {
                        selected.map { template ->
                            template.copy(
                                qualityLabel = qualityLabel,
                                variantUrl = if (template.m3u8Url == probeUrl) {
                                    probeVariantUrl
                                } else {
                                    resolveVariant(template.m3u8Url, qualityLabel)
                                },
                            )
                        }
                    }
                    repository.enqueueSeason(resolved)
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
    season: Int,
    onSeason: (Int) -> Unit,
    onBack: () -> Unit,
    onPlay: (PlayRequest) -> Unit,
    onItem: (ContentSummary) -> Unit,
    onDownloadSheet: (Map<Int, List<DownloadRequestData>>, Int, Boolean) -> Unit,
) {
    val isTv = LocalIsTv.current
    val item = detail.summary
    val episodes = detail.episodesOf(season)
    var screenshotIndex by remember(item.id) { mutableStateOf<Int?>(null) }
    var seasonMenuOpen by remember { mutableStateOf(false) }
    var visibleEpisodes by remember(item.id) { mutableIntStateOf(20) }
    // Returning from fullscreen: MainActivity disposed this screen while the
    // player was open, so the player handed the final position/episode back
    // through PlayerHandoff. Seed the inline player from it, then consume it.
    val restore = remember(item.id) { PlayerHandoff.peekReturn(item.id) }
    var selectedEpisode by remember(item.id) { mutableStateOf<Episode?>(null) }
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

    // Embedded player, created once per title; released when leaving page.
    val inlinePlayer = remember(item.id) { createInlineWatchPlayer(context) }
    DisposableEffect(inlinePlayer) {
        onDispose { inlinePlayer.release() }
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
        inlinePlayer.setMediaItem(
            MediaItem.Builder()
                .setUri(url)
                .setMimeType(MimeTypes.APPLICATION_M3U8)
                .build()
        )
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
    )

    fun playEpisode(episode: Episode) {
        selectedEpisode = episode
        inlineTitle = "${item.title} S%02d E%02d".format(
            Locale.US, episode.season, episode.number
        )
        if (inlineUrl == episode.m3u8Url) {
            inlinePlayer.play()
        } else {
            inlineUrl = episode.m3u8Url
        }
        scope.launch { listState.animateScrollToItem(0) }
    }

    fun openFullscreen() {
        val url = inlineUrl ?: return
        val positionMs = inlinePlayer.currentPosition.coerceAtLeast(0L)
        val wasPlaying = inlinePlayer.isPlaying ||
            (inlinePlayer.playWhenReady &&
                inlinePlayer.playbackState !=
                Player.STATE_ENDED)
        inlinePlayer.pause()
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
            title = inlineTitle,
            url = url,
            positionMs = positionMs,
            wasPlaying = wasPlaying,
            season = selectedEpisode?.season,
            number = selectedEpisode?.number,
            episodes = playlist,
        )
        val currentIndex = playlist.indexOfFirst {
            it.season == selectedEpisode?.season &&
                it.number == selectedEpisode?.number
        }
        val nextEpisode = if (currentIndex >= 0) {
            playlist.getOrNull(currentIndex + 1)
        } else {
            null
        }
        onPlay(
            PlayRequest(
                title = inlineTitle,
                m3u8Url = url,
                startPositionMs = positionMs,
                startPlaying = wasPlaying,
                nextEpisodeTitle = nextEpisode?.title,
                contentTitle = item.title,
                season = selectedEpisode?.season,
                episode = selectedEpisode?.number,
                isMovie = detail.isMovie,
            )
        )
    }

    fun playMovie() {
        inlineTitle = item.title
        if (inlineUrl == detail.movieM3u8Url) {
            inlinePlayer.play()
        } else {
            inlineUrl = detail.movieM3u8Url
        }
        scope.launch { listState.animateScrollToItem(0) }
    }

    val firstPlayable = episodes.firstOrNull { it.m3u8Url.isNotBlank() }
    val backdropUrl = item.backdrop.ifBlank {
        detail.screenshots.firstOrNull() ?: item.poster
    }

    LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
        // ---- 16:9 embedded player (backdrop until play) ----
        item {
            Box(
                Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f)
                    .background(Color.Black)
            ) {
                if (inlineUrl == null) {
                    AsyncImage(
                        model = posterUrl(backdropUrl, "w780"),
                        contentDescription = item.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                    Box(
                        Modifier
                            .fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    listOf(
                                        Color.Black.copy(alpha = 0.35f),
                                        Color.Transparent,
                                        MaterialTheme.colorScheme.background.copy(alpha = 0.55f),
                                    )
                                )
                            )
                    )
                    val canPlay = if (detail.isMovie) {
                        detail.movieM3u8Url.isNotBlank()
                    } else {
                        firstPlayable != null
                    }
                    if (canPlay) {
                        IconButton(
                            onClick = {
                                if (detail.isMovie) {
                                    playMovie()
                                } else if (firstPlayable != null) {
                                    playEpisode(firstPlayable)
                                }
                            },
                            modifier = Modifier
                                .align(Alignment.Center)
                                .size(if (isTv) 80.dp else 64.dp)
                                .tvFocusRing(
                                    cornerRadius = 48.dp,
                                    focusedScale = 1.1f,
                                )
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.9f)),
                        ) {
                            Icon(
                                AppIcons.PlayArrow,
                                contentDescription = "Play",
                                tint = Color.White,
                                modifier = Modifier.size(36.dp),
                            )
                        }
                    }
                } else {
                    InlineWatchPlayer(
                        player = inlinePlayer,
                        onFullscreen = { openFullscreen() },
                        modifier = Modifier.fillMaxSize(),
                        subtitleTitle = item.title,
                        season = selectedEpisode?.season,
                        episode = selectedEpisode?.number,
                        isMovie = detail.isMovie,
                    )
                }
                IconButton(
                    onClick = onBack,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .statusBarsPadding()
                        .padding(8.dp)
                        .tvFocusRing(cornerRadius = 28.dp, focusedScale = 1.1f)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.45f)),
                ) {
                    Icon(
                        AppIcons.ArrowBack,
                        contentDescription = "Back",
                        tint = Color.White,
                    )
                }
            }
        }
        // ---- Poster + title + meta ----
        item {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                Row {
                    AsyncImage(
                        model = posterUrl(item.poster),
                        contentDescription = item.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .width(if (isTv) 140.dp else 96.dp)
                            .aspectRatio(2f / 3f)
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant),
                    )
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            item.title,
                            style = if (isTv) {
                                MaterialTheme.typography.headlineMedium
                            } else {
                                MaterialTheme.typography.headlineSmall
                            },
                            fontWeight = FontWeight.Bold,
                        )
                        Spacer(Modifier.height(6.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (item.rating > 0) {
                                Icon(
                                    AppIcons.Star,
                                    contentDescription = null,
                                    tint = Color(0xFFFFC107),
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(Modifier.width(3.dp))
                                Text(
                                    String.format(Locale.US, "%.1f", item.rating),
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Spacer(Modifier.width(10.dp))
                            }
                            Text(
                                listOf(item.year, item.quality, detail.country)
                                    .filter { it.isNotBlank() }.joinToString(" · "),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                        // No status ("Completed"/"Ongoing") in the meta
                        // line for any type; it stays a catalog filter only.
                        val statusLine = listOf(
                            if (detail.subtitles.isNotEmpty()) {
                                "Subtitles: " + detail.subtitles.joinToString(", ")
                            } else "",
                            if (item.languages.isNotEmpty()) {
                                "Audio: " + item.languages.joinToString(", ")
                            } else "",
                        ).filter { it.isNotBlank() }
                        statusLine.forEach { line ->
                            Spacer(Modifier.height(4.dp))
                            Text(
                                line,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }
                if (item.genres.isNotEmpty()) {
                    Spacer(Modifier.height(12.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(item.genres) { genre ->
                            AssistChip(
                                onClick = {},
                                label = { Text(genre) },
                                modifier = Modifier.tvSkipFocus(),
                            )
                        }
                    }
                }
                // ---- Watch / Download actions ----
                Spacer(Modifier.height(16.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Button(
                        onClick = {
                            if (detail.isMovie) {
                                playMovie()
                            } else {
                                val target = selectedEpisode?.takeIf {
                                    it.season == season && it.m3u8Url.isNotBlank()
                                } ?: firstPlayable
                                if (target != null) playEpisode(target)
                            }
                        },
                        enabled = if (detail.isMovie) {
                            detail.movieM3u8Url.isNotBlank()
                        } else {
                            firstPlayable != null
                        },
                        modifier = Modifier
                            .weight(1f)
                            .then(
                                if (isTv) Modifier.height(56.dp) else Modifier
                            )
                            .tvFocusRing(
                                cornerRadius = 28.dp,
                                focusedScale = 1.03f,
                            ),
                    ) {
                        Icon(AppIcons.PlayArrow, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        val watchTarget = selectedEpisode?.takeIf { it.season == season }
                            ?: firstPlayable
                        Text(
                            if (detail.isMovie || watchTarget == null) {
                                "Watch Now"
                            } else {
                                "Watch S${watchTarget.season} E${watchTarget.number}"
                            }
                        )
                    }
                    if (detail.isMovie) {
                        FilledTonalIconButton(
                            onClick = {
                                onDownloadSheet(mapOf(0 to listOf(template(null))), 0, true)
                            },
                            enabled = detail.movieM3u8Url.isNotBlank(),
                            modifier = Modifier
                                .size(if (isTv) 56.dp else 48.dp)
                                .tvFocusRing(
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
                if (detail.isMovie && detail.movieM3u8Url.isBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "Stream not available yet.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                if (detail.storyline.isNotBlank()) {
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
                if (detail.cast.isNotEmpty()) {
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
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        items(detail.cast) { member ->
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier.width(72.dp),
                            ) {
                                AsyncImage(
                                    model = posterUrl(member.avatar, "w185"),
                                    contentDescription = member.name,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .size(56.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.surfaceVariant),
                                )
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    member.name,
                                    style = MaterialTheme.typography.bodySmall,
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
                Column(Modifier.padding(horizontal = 16.dp)) {
                    Spacer(Modifier.height(8.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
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
                        FilledTonalIconButton(
                            onClick = {
                                onDownloadSheet(
                                    detail.seasons.associateWith { s ->
                                        detail.episodesOf(s)
                                            .filter { it.m3u8Url.isNotBlank() }
                                            .map { template(it) }
                                    }.filterValues { it.isNotEmpty() },
                                    season,
                                    false,
                                )
                            },
                            enabled = episodes.any { it.m3u8Url.isNotBlank() },
                            modifier = Modifier.tvFocusRing(
                                cornerRadius = 28.dp,
                                focusedScale = 1.08f,
                            ),
                        ) {
                            Icon(
                                AppIcons.Download,
                                contentDescription = "Download episodes",
                            )
                        }
                    }
                    if (detail.seasons.size > 1) {
                        Spacer(Modifier.height(8.dp))
                        Box {
                            OutlinedButton(
                                onClick = { seasonMenuOpen = true },
                                modifier = Modifier.tvFocusRing(
                                    cornerRadius = 28.dp,
                                    focusedScale = 1.05f,
                                ),
                            ) {
                                Text("Season $season")
                                Icon(
                                    AppIcons.ArrowDropDown,
                                    contentDescription = "Select season",
                                )
                            }
                            DropdownMenu(
                                expanded = seasonMenuOpen,
                                onDismissRequest = { seasonMenuOpen = false },
                            ) {
                                detail.seasons.forEach { s ->
                                    DropdownMenuItem(
                                        text = { Text("Season $s") },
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
                                        modifier = Modifier.tvFocusRing(
                                            cornerRadius = 8.dp,
                                            focusedScale = 1.02f,
                                        ),
                                    )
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
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                    )
                }
            } else {
                item {
                    val episodeColumns = if (isTv) 8 else 5
                    val episodeCellHeight = if (isTv) 60.dp else 52.dp
                    val episodeSpacing = if (isTv) 10.dp else 8.dp
                    val episodeRows = (minOf(visibleEpisodes, episodes.size) +
                        episodeColumns - 1) / episodeColumns
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(episodeColumns),
                        contentPadding = PaddingValues(
                            horizontal = 16.dp,
                            vertical = if (isTv) 6.dp else 0.dp,
                        ),
                        horizontalArrangement = Arrangement.spacedBy(episodeSpacing),
                        verticalArrangement = Arrangement.spacedBy(episodeSpacing),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(
                                episodeCellHeight * episodeRows +
                                    episodeSpacing * (episodeRows - 1).coerceAtLeast(0) +
                                    if (isTv) 12.dp else 0.dp
                            ),
                    ) {
                        items(
                            episodes.take(visibleEpisodes),
                            key = { "${it.season}-${it.number}" },
                        ) { episode ->
                            val available = episode.m3u8Url.isNotBlank()
                            val isSelected = selectedEpisode?.season == episode.season &&
                                selectedEpisode?.number == episode.number
                            Box(
                                modifier = Modifier
                                    .height(episodeCellHeight)
                                    .tvFocusRing(
                                        cornerRadius = 10.dp,
                                        focusedScale = 1.08f,
                                    )
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(
                                        when {
                                            isSelected -> MaterialTheme.colorScheme.primary
                                            available ->
                                                MaterialTheme.colorScheme.surfaceVariant
                                            else -> MaterialTheme.colorScheme.surfaceVariant
                                                .copy(alpha = 0.45f)
                                        }
                                    )
                                    .clickable(enabled = available) {
                                        playEpisode(episode)
                                    },
                            ) {
                                Text(
                                    episode.number.toString(),
                                    style = if (isTv) {
                                        MaterialTheme.typography.titleMedium
                                    } else {
                                        MaterialTheme.typography.bodyLarge
                                    },
                                    fontWeight = FontWeight.SemiBold,
                                    color = when {
                                        isSelected -> MaterialTheme.colorScheme.onPrimary
                                        available -> MaterialTheme.colorScheme.onSurface
                                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    modifier = Modifier.align(Alignment.Center),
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
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                    ) {
                        Text(
                            if (isTv) {
                                "Select an episode to play"
                            } else {
                                "Tap an episode to play"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                        val selectedIndex = episodes.indexOfFirst {
                            selectedEpisode?.season == it.season &&
                                selectedEpisode?.number == it.number
                        }
                        val lessTarget = if (selectedIndex >= 20) {
                            ((selectedIndex / 20) + 1) * 20
                        } else {
                            20
                        }
                        if (visibleEpisodes > lessTarget) {
                            TextButton(
                                onClick = { visibleEpisodes = lessTarget },
                                modifier = Modifier.tvFocusRing(
                                    cornerRadius = 28.dp,
                                    focusedScale = 1.06f,
                                ),
                            ) {
                                Text("Less")
                            }
                        }
                        if (visibleEpisodes < episodes.size) {
                            TextButton(
                                onClick = { visibleEpisodes += 20 },
                                modifier = Modifier.tvFocusRing(
                                    cornerRadius = 28.dp,
                                    focusedScale = 1.06f,
                                ),
                            ) {
                                Text("More (${episodes.size - visibleEpisodes})")
                            }
                        }
                    }
                }
            }
        }
        // ---- Screenshots (below episodes) ----
        if (detail.screenshots.isNotEmpty()) {
            item {
                Column(Modifier.padding(horizontal = 16.dp)) {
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
                        contentPadding = PaddingValues(
                            vertical = if (isTv) 8.dp else 0.dp,
                        ),
                        horizontalArrangement = Arrangement.spacedBy(
                            if (isTv) 14.dp else 10.dp,
                        ),
                    ) {
                        items(detail.screenshots.size) { index ->
                            AsyncImage(
                                model = posterUrl(detail.screenshots[index], "w500"),
                                contentDescription = "Screenshot ${index + 1}",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .width(if (isTv) 320.dp else 220.dp)
                                    .aspectRatio(16f / 9f)
                                    .tvFocusRing(
                                        cornerRadius = 12.dp,
                                        focusedScale = 1.04f,
                                    )
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant)
                                    .clickable { screenshotIndex = index },
                            )
                        }
                    }
                }
                }
            }
        }
        if (detail.related.isNotEmpty()) {
            item {
                Spacer(Modifier.height(12.dp))
                ContentRow("More Like This", detail.related, onItem)
            }
        }
        item { Spacer(Modifier.height(32.dp)) }
    }

    screenshotIndex?.let { start ->
        ScreenshotViewer(
            screenshots = detail.screenshots,
            startIndex = start,
            onDismiss = { screenshotIndex = null },
        )
    }
}

@Composable
private fun ScreenshotViewer(
    screenshots: List<String>,
    startIndex: Int,
    onDismiss: () -> Unit,
) {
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
                    .tvFocusRing(cornerRadius = 28.dp, focusedScale = 1.1f)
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

private val variantHttpClient: OkHttpClient = OkHttpClient.Builder()
    .connectTimeout(15, TimeUnit.SECONDS)
    .readTimeout(20, TimeUnit.SECONDS)
    .build()

/**
 * Finds the variant playlist in [masterUrl] whose height matches a label
 * like "720p". Returns null for "Original"/unknown or on any failure, in
 * which case the master playlist itself is downloaded.
 */
private fun resolveVariant(masterUrl: String, qualityLabel: String): String? {
    val wantedHeight = Regex("^(\\d+)p").find(qualityLabel)
        ?.groupValues?.get(1)?.toIntOrNull() ?: return null
    return try {
        val request = Request.Builder().url(masterUrl).build()
        val body = variantHttpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return null
            response.body?.string() ?: return null
        }
        var best: Pair<Int, String>? = null // height -> resolved url
        var pendingHeight: Int? = null
        for (rawLine in body.lineSequence()) {
            val line = rawLine.trim()
            if (line.startsWith("#EXT-X-STREAM-INF")) {
                pendingHeight = Regex("RESOLUTION=\\d+x(\\d+)")
                    .find(line)?.groupValues?.get(1)?.toIntOrNull()
            } else if (line.isNotEmpty() && !line.startsWith("#")) {
                val height = pendingHeight
                pendingHeight = null
                if (height != null) {
                    val resolved = URI(masterUrl).resolve(line).toString()
                    val current = best
                    if (current == null ||
                        kotlin.math.abs(height - wantedHeight) <
                        kotlin.math.abs(current.first - wantedHeight)
                    ) {
                        best = height to resolved
                    }
                }
            }
        }
        best?.second
    } catch (_: Exception) {
        null
    }
}

/**
 * Shimmer placeholder mirroring the detail layout (16:9 player, poster +
 * title lines, watch button, storyline, episode grid, screenshots) while
 * the detail payload loads. Local implementation; no spinner.
 */
@Composable
private fun DetailLoadingShimmer() {
    val transition = rememberInfiniteTransition(label = "detailShimmer")
    val progress by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "detailShimmerProgress",
    )
    val base = MaterialTheme.colorScheme.surfaceVariant
    val brush = Brush.linearGradient(
        colors = listOf(
            base.copy(alpha = 0.45f),
            base.copy(alpha = 0.95f),
            base.copy(alpha = 0.45f),
        ),
        start = Offset(x = -600f + 1400f * progress, y = 0f),
        end = Offset(x = 0f + 1400f * progress, y = 0f),
    )
    Column(modifier = Modifier.fillMaxSize()) {
        // 16:9 player area.
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .background(brush)
        )
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            Row {
                ShimmerBox(
                    brush,
                    Modifier
                        .width(96.dp)
                        .aspectRatio(2f / 3f),
                )
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    ShimmerBox(brush, Modifier.fillMaxWidth(0.85f).height(26.dp))
                    Spacer(Modifier.height(10.dp))
                    ShimmerBox(brush, Modifier.fillMaxWidth(0.55f).height(16.dp))
                    Spacer(Modifier.height(8.dp))
                    ShimmerBox(brush, Modifier.fillMaxWidth(0.7f).height(14.dp))
                    Spacer(Modifier.height(8.dp))
                    ShimmerBox(brush, Modifier.fillMaxWidth(0.45f).height(14.dp))
                }
            }
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                ShimmerBox(brush, Modifier.weight(1f).height(48.dp))
                ShimmerBox(brush, Modifier.size(48.dp))
            }
            Spacer(Modifier.height(18.dp))
            ShimmerBox(brush, Modifier.width(110.dp).height(20.dp))
            Spacer(Modifier.height(8.dp))
            ShimmerBox(brush, Modifier.fillMaxWidth().height(14.dp))
            Spacer(Modifier.height(6.dp))
            ShimmerBox(brush, Modifier.fillMaxWidth(0.92f).height(14.dp))
            Spacer(Modifier.height(6.dp))
            ShimmerBox(brush, Modifier.fillMaxWidth(0.6f).height(14.dp))
            Spacer(Modifier.height(20.dp))
            ShimmerBox(brush, Modifier.width(90.dp).height(20.dp))
            Spacer(Modifier.height(10.dp))
            repeat(2) { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    repeat(5) {
                        ShimmerBox(brush, Modifier.weight(1f).height(52.dp))
                    }
                }
                if (row == 0) Spacer(Modifier.height(8.dp))
            }
            Spacer(Modifier.height(20.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                repeat(2) {
                    ShimmerBox(
                        brush,
                        Modifier
                            .width(220.dp)
                            .aspectRatio(16f / 9f),
                    )
                }
            }
        }
    }
}

@Composable
private fun ShimmerBox(brush: Brush, modifier: Modifier) {
    Box(
        modifier
            .clip(RoundedCornerShape(12.dp))
            .background(brush)
    )
}
