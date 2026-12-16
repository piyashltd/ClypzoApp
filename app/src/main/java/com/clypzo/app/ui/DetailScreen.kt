package com.clypzo.app.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
import com.clypzo.app.download.QualityPickerSheet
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
)

private sealed interface PendingDownload {
    val probeUrl: String
    data class Single(val template: DownloadRequestData) : PendingDownload {
        override val probeUrl: String get() = template.m3u8Url
    }
    data class Season(val templates: List<DownloadRequestData>) : PendingDownload {
        override val probeUrl: String get() = templates.first().m3u8Url
    }
}

@Composable
fun DetailScreen(
    summary: ContentSummary,
    onBack: () -> Unit,
    onPlay: (PlayRequest) -> Unit,
    onItem: (ContentSummary) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    var reloadKey by remember(summary.type, summary.id) { mutableIntStateOf(0) }
    var loading by remember(summary.type, summary.id) { mutableStateOf(true) }
    var error by remember(summary.type, summary.id) { mutableStateOf<String?>(null) }
    var detail by remember(summary.type, summary.id) { mutableStateOf<ContentDetail?>(null) }
    var season by remember(summary.type, summary.id) { mutableIntStateOf(1) }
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
        loading = true
        error = null
        try {
            val loaded = ApiClient.detail(summary.type, summary.id)
            detail = loaded
            season = loaded.seasons.firstOrNull() ?: 1
        } catch (e: Exception) {
            error = e.message ?: "Could not load. Check your internet."
        }
        loading = false
    }

    Box(Modifier.fillMaxSize()) {
        when {
            loading && detail == null -> LoadingState()
            error != null && detail == null -> ErrorState(error!!) { reloadKey++ }
            detail != null -> DetailContent(
                detail = detail!!,
                season = season,
                onSeason = { season = it },
                onBack = onBack,
                onPlay = onPlay,
                onItem = onItem,
                onDownloadSingle = { template ->
                    requestNotifications()
                    pending = PendingDownload.Single(template)
                },
                onDownloadSeason = { templates ->
                    requestNotifications()
                    pending = PendingDownload.Season(templates)
                },
            )
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
    }

    pending?.let { current ->
        QualityPickerSheet(
            m3u8Url = current.probeUrl,
            onDismiss = { pending = null },
            onPick = { qualityLabel, variantUrl ->
                pending = null
                val repository = DownloadRepository.get(context)
                when (current) {
                    is PendingDownload.Single -> {
                        repository.enqueue(
                            current.template.copy(
                                qualityLabel = qualityLabel,
                                variantUrl = variantUrl,
                            )
                        )
                        scope.launch { snackbar.showSnackbar("Download started") }
                    }
                    is PendingDownload.Season -> {
                        // The picked variant URL belongs to the first episode
                        // only; resolve the same quality per episode.
                        scope.launch {
                            snackbar.showSnackbar("Preparing season download…")
                            val resolved = withContext(Dispatchers.IO) {
                                current.templates.map { template ->
                                    template.copy(
                                        qualityLabel = qualityLabel,
                                        variantUrl = resolveVariant(template.m3u8Url, qualityLabel),
                                    )
                                }
                            }
                            repository.enqueueSeason(resolved)
                            snackbar.showSnackbar(
                                "Season download started (${resolved.size} episodes)"
                            )
                        }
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
    onDownloadSingle: (DownloadRequestData) -> Unit,
    onDownloadSeason: (List<DownloadRequestData>) -> Unit,
) {
    val item = detail.summary
    val episodes = detail.episodesOf(season)
    var screenshotIndex by remember(item.id) { mutableStateOf<Int?>(null) }
    var seasonMenuOpen by remember { mutableStateOf(false) }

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
    )

    fun playEpisode(episode: Episode) {
        onPlay(
            PlayRequest(
                title = "${item.title} S%02d E%02d".format(
                    Locale.US, episode.season, episode.number
                ),
                m3u8Url = episode.m3u8Url,
            )
        )
    }

    val firstPlayable = episodes.firstOrNull { it.m3u8Url.isNotBlank() }
    val backdropUrl = item.backdrop.ifBlank {
        detail.screenshots.firstOrNull() ?: item.poster
    }

    LazyColumn(Modifier.fillMaxSize()) {
        // ---- 16:9 backdrop header ----
        item {
            Box(
                Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f)
                    .background(MaterialTheme.colorScheme.surfaceVariant)
            ) {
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
                IconButton(
                    onClick = onBack,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .statusBarsPadding()
                        .padding(8.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.45f)),
                ) {
                    Icon(
                        Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Back",
                        tint = Color.White,
                    )
                }
                val canPlay = if (detail.isMovie) {
                    detail.movieM3u8Url.isNotBlank()
                } else {
                    firstPlayable != null
                }
                if (canPlay) {
                    IconButton(
                        onClick = {
                            if (detail.isMovie) {
                                onPlay(PlayRequest(item.title, detail.movieM3u8Url))
                            } else if (firstPlayable != null) {
                                playEpisode(firstPlayable)
                            }
                        },
                        modifier = Modifier
                            .align(Alignment.Center)
                            .size(64.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.9f)),
                    ) {
                        Icon(
                            Icons.Filled.PlayArrow,
                            contentDescription = "Play",
                            tint = Color.White,
                            modifier = Modifier.size(36.dp),
                        )
                    }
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
                            .width(96.dp)
                            .aspectRatio(2f / 3f)
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant),
                    )
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            item.title,
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                        )
                        Spacer(Modifier.height(6.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (item.rating > 0) {
                                Icon(
                                    Icons.Filled.Star,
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
                        val statusLine = listOf(
                            if (!detail.isMovie) item.status else "",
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
                            AssistChip(onClick = {}, label = { Text(genre) })
                        }
                    }
                }
                // ---- Watch / Download actions ----
                Spacer(Modifier.height(16.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Button(
                        onClick = {
                            if (detail.isMovie) {
                                onPlay(PlayRequest(item.title, detail.movieM3u8Url))
                            } else if (firstPlayable != null) {
                                playEpisode(firstPlayable)
                            }
                        },
                        enabled = if (detail.isMovie) {
                            detail.movieM3u8Url.isNotBlank()
                        } else {
                            firstPlayable != null
                        },
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(Icons.Filled.PlayArrow, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            if (detail.isMovie || firstPlayable == null) {
                                "Watch Now"
                            } else {
                                "Watch S${firstPlayable.season} E${firstPlayable.number}"
                            }
                        )
                    }
                    if (detail.isMovie) {
                        OutlinedButton(
                            onClick = { onDownloadSingle(template(null)) },
                            enabled = detail.movieM3u8Url.isNotBlank(),
                        ) {
                            Icon(Icons.Filled.Download, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text("Download")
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
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        detail.storyline,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (detail.cast.isNotEmpty()) {
                    Spacer(Modifier.height(18.dp))
                    Text(
                        "Cast",
                        style = MaterialTheme.typography.titleMedium,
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
                if (detail.screenshots.isNotEmpty()) {
                    Spacer(Modifier.height(18.dp))
                    Text(
                        "Screenshots",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Spacer(Modifier.height(8.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(detail.screenshots.size) { index ->
                            AsyncImage(
                                model = posterUrl(detail.screenshots[index], "w500"),
                                contentDescription = "Screenshot ${index + 1}",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .width(220.dp)
                                    .aspectRatio(16f / 9f)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant)
                                    .clickable { screenshotIndex = index },
                            )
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
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.weight(1f),
                        )
                        OutlinedButton(
                            onClick = {
                                onDownloadSeason(
                                    episodes.filter { it.m3u8Url.isNotBlank() }
                                        .map { template(it) }
                                )
                            },
                            enabled = episodes.any { it.m3u8Url.isNotBlank() },
                        ) {
                            Icon(
                                Icons.Filled.Download,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text("Download Season")
                        }
                    }
                    if (detail.seasons.size > 1) {
                        Spacer(Modifier.height(8.dp))
                        Box {
                            OutlinedButton(onClick = { seasonMenuOpen = true }) {
                                Text("Season $season")
                                Icon(
                                    Icons.Filled.ArrowDropDown,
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
                                                    Icons.Filled.Check,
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
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(5),
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height((((episodes.size + 4) / 5) * 60).dp),
                    ) {
                        items(episodes, key = { "${it.season}-${it.number}" }) { episode ->
                            val available = episode.m3u8Url.isNotBlank()
                            Box(
                                modifier = Modifier
                                    .height(52.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(
                                        if (available) {
                                            MaterialTheme.colorScheme.surfaceVariant
                                        } else {
                                            MaterialTheme.colorScheme.surfaceVariant
                                                .copy(alpha = 0.45f)
                                        }
                                    )
                                    .clickable(enabled = available) {
                                        playEpisode(episode)
                                    },
                            ) {
                                Text(
                                    episode.number.toString(),
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (available) {
                                        MaterialTheme.colorScheme.onSurface
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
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
                                if (available) {
                                    IconButton(
                                        onClick = { onDownloadSingle(template(episode)) },
                                        modifier = Modifier
                                            .align(Alignment.BottomEnd)
                                            .size(24.dp),
                                    ) {
                                        Icon(
                                            Icons.Filled.Download,
                                            contentDescription =
                                                "Download episode ${episode.number}",
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(14.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                    Text(
                        "Tap an episode to play · tap ⬇ on it to download",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    )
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
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.15f)),
            ) {
                Icon(
                    Icons.Filled.Close,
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
    val wantedHeight = qualityLabel.removeSuffix("p").toIntOrNull() ?: return null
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
