package com.clypzo.app.download

import com.clypzo.app.ui.AppIcons
import com.clypzo.app.ui.LocalIsTv
import com.clypzo.app.ui.tvFocusRing
import com.clypzo.app.ui.tvInitialFocus
import com.clypzo.app.ui.tvSkipFocus

import android.content.Context
import android.os.StatFs
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.clypzo.app.subtitle.SubtitleManifest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.net.URI
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

private data class QualityOption(
    val label: String,
    /** Bitrate label, e.g. "2.5 Mbps" ("" when unknown). */
    val detail: String,
    val variantUrl: String?,
    /**
     * Declared `BANDWIDTH` of this video variant (null when unknown, in
     * which case no size is shown rather than inventing one). There is
     * deliberately no single size on the option: episodes have different
     * lengths, so each episode's size is estimated from THIS bitrate plus
     * ALL audio/subtitle rendition bitrates, multiplied by that episode's
     * own duration (see [estimateDownloadSize] and [ResolvedDuration]).
     * Episode rows, the quality-card range, the sheet total, the Download
     * button and the storage check all use
     * [DownloadSizeEstimate.totalBytes], never the video part alone.
     */
    val videoBitrateBps: Long?,
    val height: Int? = null,
)

/** Where one episode's (or the movie's) duration came from. */
private enum class DurationSource {
    /** The API duration string for that episode (e.g. "1h 5m"). */
    API,

    /** Summed `#EXTINF` of that episode's own m3u8 playlist. */
    PLAYLIST,

    /**
     * Neither was available: the median length of the season's episodes
     * whose duration is known. Sizes from a fallback duration are marked
     * "(estimated)" in the episode row so they are not mistaken for a
     * measured length.
     */
    FALLBACK,
}

private data class ResolvedDuration(
    val seconds: Double,
    val source: DurationSource,
) {
    val isFallback: Boolean get() = source == DurationSource.FALLBACK
}

/**
 * Process-wide cache of playlist durations by m3u8 URL, so reopening the
 * sheet or switching seasons back and forth does not refetch the same
 * episode playlist. Successes are kept for the process lifetime (a VOD
 * episode's length does not change); failures are remembered only
 * briefly, so a transient network error is retried on a later open
 * instead of pinning the episode to the fallback estimate forever.
 */
private object EpisodeDurationCache {
    val successes = ConcurrentHashMap<String, Double>()
    val failures = ConcurrentHashMap<String, Long>() // url -> failed-at epoch ms
    const val FAILURE_TTL_MS = 5 * 60 * 1000L
}

private data class QualityProbe(
    val options: List<QualityOption>,
    val renditions: RenditionInfo,
)

private val qualityHttpClient: OkHttpClient = OkHttpClient.Builder()
    .connectTimeout(15, TimeUnit.SECONDS)
    .readTimeout(20, TimeUnit.SECONDS)
    .build()

// Media3 Download.STATE_* values (see DownloadEntry doc).
private const val STATE_COMPLETED = 3
private const val STATE_FAILED = 4

/**
 * Download window (Phase 3): poster/title header, season dropdown when the
 * show has multiple seasons, quality cards (resolution, Mbps, estimated
 * size; last choice remembered), episode checklist with per-episode state
 * (downloaded / downloading % / failed re-selectable), Select All over
 * downloadable episodes only, free-storage check, Wi-Fi-only toggle
 * (persisted, enforced by the download engine), total size Download button.
 * For a movie [templatesBySeason] has one entry and no checklist is shown.
 * Qualities are probed from the current season's first episode master
 * playlist; the caller resolves the same quality for every selected episode.
 * Sizes are per episode: each episode uses its OWN duration — the API
 * duration string when present, otherwise the summed `#EXTINF` of its own
 * m3u8 playlist (cached per URL), otherwise a clearly marked fallback
 * estimate from the season's other episodes — so episodes of different
 * lengths show different sizes, quality cards show the per-episode
 * min–max range, and the total is the real sum over the selected
 * episodes. A movie is the single-template case of the same rule.
 * The master playlist's `EXT-X-MEDIA` audio/subtitle renditions are shown
 * as "Included in download" chips, audio and subtitles in separate rows —
 * all of them are downloaded with the chosen quality (the repository
 * re-discovers them per episode when it prepares each master playlist, so
 * no signature change is needed here). External `.ass` subtitles from the
 * subtitle manifest for the selected season/episode(s) are merged into
 * the Subtitles row (e.g. "Subtitles: English"); the repository downloads
 * those files alongside the video on enqueue. Sizes are totals: video variant +
 * every audio rendition + every subtitle rendition, with a per-card
 * Video/Audio/Total breakdown. While qualities load, shimmer placeholder
 * cards are shown instead of a spinner.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DownloadSheet(
    title: String,
    poster: String,
    templatesBySeason: Map<Int, List<DownloadRequestData>>,
    initialSeason: Int,
    isMovie: Boolean,
    onDismiss: () -> Unit,
    onDownload: (
        qualityLabel: String,
        probeVariantUrl: String?,
        probeUrl: String,
        selected: List<DownloadRequestData>,
        wifiOnly: Boolean,
    ) -> Unit,
) {
    val isTv = LocalIsTv.current
    val context = LocalContext.current
    val repository = remember { DownloadRepository.get(context) }
    val entries by repository.entries.collectAsState()
    val sheetPrefs = remember {
        context.getSharedPreferences("clypzo_download_sheet", Context.MODE_PRIVATE)
    }

    val seasons = remember(templatesBySeason) { templatesBySeason.keys.sorted() }
    var season by remember(templatesBySeason) {
        mutableIntStateOf(
            if (initialSeason in templatesBySeason) initialSeason
            else seasons.firstOrNull() ?: initialSeason
        )
    }
    val templates = templatesBySeason[season].orEmpty()
    val probeUrl = templates.firstOrNull()?.m3u8Url.orEmpty()

    var loading by remember(probeUrl) { mutableStateOf(true) }
    var error by remember(probeUrl) { mutableStateOf<String?>(null) }
    var options by remember(probeUrl) { mutableStateOf<List<QualityOption>>(emptyList()) }
    var renditions by remember(probeUrl) { mutableStateOf(RenditionInfo()) }
    // Kept across season switches so the quality choice survives.
    var selectedQualityLabel by remember { mutableStateOf<String?>(null) }
    var reloadKey by remember(probeUrl) { mutableIntStateOf(0) }
    var wifiOnly by remember { mutableStateOf(repository.wifiOnly) }
    var seasonMenuOpen by remember { mutableStateOf(false) }

    fun entryFor(template: DownloadRequestData): DownloadEntry? {
        val matches = entries.filter {
            it.contentSlug == template.contentSlug &&
                it.season == template.season &&
                it.episode == template.episode
        }
        return matches.firstOrNull { it.state == STATE_COMPLETED }
            ?: matches.firstOrNull { it.state != STATE_FAILED }
            ?: matches.firstOrNull()
    }

    fun isDownloadable(template: DownloadRequestData): Boolean {
        val entry = entryFor(template) ?: return true
        // Completed and in-progress (queued/paused/downloading/restarting)
        // are locked; failed can be selected again.
        return entry.state == STATE_FAILED
    }

    val downloadable = templates.filter { isDownloadable(it) }
    var selectedKeys by remember { mutableStateOf<Set<String>>(emptySet()) }
    // New season (or first open): pre-select every downloadable episode.
    LaunchedEffect(season) {
        selectedKeys = downloadable.map { it.episodeKey() }.toSet()
    }
    val selected = downloadable.filter { it.episodeKey() in selectedKeys }
    val allSelected = downloadable.isNotEmpty() && selected.size == downloadable.size
    val downloadedCount = templates.count { entryFor(it)?.state == STATE_COMPLETED }

    // Per-episode durations, keyed by episodeKey(). Kept across season
    // switches (the key carries season + URL) so returning to a season
    // shows sizes instantly; playlist durations are additionally cached
    // process-wide in EpisodeDurationCache.
    var durations by remember { mutableStateOf<Map<String, ResolvedDuration>>(emptyMap()) }
    var durationsLoading by remember { mutableStateOf(true) }
    val templatesKey = templates.joinToString("|") { it.episodeKey() + "#" + it.duration }
    LaunchedEffect(templatesKey) {
        if (templates.isEmpty()) {
            durationsLoading = false
            return@LaunchedEffect
        }
        // 1) API duration string per episode, when present and usable.
        val apiResolved = templates.mapNotNull { template ->
            parseDurationHintSeconds(template.duration)?.let { seconds ->
                template.episodeKey() to ResolvedDuration(seconds, DurationSource.API)
            }
        }.toMap()
        if (apiResolved.isNotEmpty()) durations = durations + apiResolved
        // Episodes still needing a duration: not resolved from the API and
        // not already measured earlier (a previous FALLBACK is retried,
        // subject to the failure-cache TTL in the fetch).
        val knownKeys = durations.filterValues { !it.isFallback }.keys + apiResolved.keys
        val pending = templates.filter { it.episodeKey() !in knownKeys }
        if (pending.isEmpty()) {
            durationsLoading = false
            return@LaunchedEffect
        }
        // Only block the size display when some pending episode has no
        // duration at all yet; retrying a previous FALLBACK in the
        // background keeps the existing (marked) sizes on screen.
        durationsLoading = pending.any { durations[it.episodeKey()] == null }
        // 2) Each pending episode's own m3u8 playlist, in parallel
        // (capped, so a long season does not fire dozens of requests at
        // once). Rows update as each duration lands.
        coroutineScope {
            val semaphore = Semaphore(MAX_PARALLEL_DURATION_FETCHES)
            pending.distinctBy { it.m3u8Url }.map { template ->
                async {
                    val seconds = if (template.m3u8Url.isBlank()) {
                        null
                    } else {
                        semaphore.withPermit {
                            fetchEpisodeDurationSeconds(template.m3u8Url)
                        }
                    }
                    template.m3u8Url to seconds
                }
            }.forEach { deferred ->
                val (url, seconds) = deferred.await()
                if (seconds != null) {
                    durations = durations + pending
                        .filter { it.m3u8Url == url }
                        .associate {
                            it.episodeKey() to
                                ResolvedDuration(seconds, DurationSource.PLAYLIST)
                        }
                }
            }
        }
        // 3) Fallback for episodes whose duration could not be loaded:
        // the median length of this season's measured episodes, marked
        // FALLBACK so the row can label its size "(estimated)". With no
        // measured episode at all there is nothing honest to estimate
        // from, so those rows show "Size unknown" instead.
        val unresolved = pending.filter { durations[it.episodeKey()]?.isFallback != false }
        if (unresolved.isNotEmpty()) {
            val knownSeconds = templates.mapNotNull {
                durations[it.episodeKey()]?.takeIf { d -> !d.isFallback }?.seconds
            }
            val fallbackSeconds = medianOrNull(knownSeconds)
            durations = if (fallbackSeconds != null) {
                durations + unresolved.associate {
                    it.episodeKey() to
                        ResolvedDuration(fallbackSeconds, DurationSource.FALLBACK)
                }
            } else {
                durations - unresolved.map { it.episodeKey() }.toSet()
            }
        }
        durationsLoading = false
    }

    // External .ass subtitle languages (subtitle manifest) for the
    // selected episode(s) — or the season's templates when nothing is
    // selected (e.g. an already-downloaded movie, whose row is locked) —
    // shown as chips in the "Included in download" Subtitles row next to
    // any HLS subtitle renditions. Looked up off the composition path so
    // it works whether the manifest lookup is suspending or not; a lookup
    // failure just means no external-subtitle chips.
    val subtitleLookupTargets = selected.ifEmpty { templates }
    val subtitleLookupKey = subtitleLookupTargets
        .joinToString(",") { "${it.season ?: 0}-${it.episode ?: 0}" }
    var externalSubtitleLanguages by remember(title, isMovie, season) {
        mutableStateOf<List<String>>(emptyList())
    }
    LaunchedEffect(title, isMovie, season, subtitleLookupKey) {
        val languages = mutableListOf<String>()
        for (template in subtitleLookupTargets) {
            val found = try {
                SubtitleManifest.lookup(
                    title,
                    isMovie,
                    if (isMovie) 0 else template.season ?: season,
                    template.episode ?: 0,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                emptyList()
            }
            for (subtitle in found) {
                val lang = subtitle.lang.trim()
                if (lang.isNotEmpty()) languages.add(lang)
            }
        }
        externalSubtitleLanguages = distinctRenditionNames(languages)
    }

    LaunchedEffect(probeUrl, reloadKey) {
        if (probeUrl.isBlank()) {
            loading = false
            return@LaunchedEffect
        }
        loading = true
        error = null
        try {
            val probe = loadQualityOptions(probeUrl)
            val loaded = probe.options
            options = loaded
            renditions = probe.renditions
            // Keep the current choice across seasons; otherwise preselect the
            // closest height to the last chosen quality, else the highest.
            val keep = loaded.firstOrNull { it.label == selectedQualityLabel }
            val rememberedHeight = sheetPrefs.getInt(KEY_LAST_QUALITY_HEIGHT, 0)
            val closest = if (rememberedHeight > 0) {
                loaded.filter { it.height != null }
                    .minByOrNull { kotlin.math.abs((it.height ?: 0) - rememberedHeight) }
            } else {
                null
            }
            selectedQualityLabel = (keep ?: closest ?: loaded.firstOrNull())?.label
        } catch (e: Exception) {
            error = e.message ?: "Could not load qualities"
            options = emptyList()
            renditions = RenditionInfo()
        }
        loading = false
    }

    val selectedQuality = options.firstOrNull { it.label == selectedQualityLabel }

    /** This episode's estimated size at [option], from its own duration. */
    fun estimateFor(template: DownloadRequestData, option: QualityOption?): DownloadSizeEstimate? {
        if (option == null) return null
        val duration = durations[template.episodeKey()] ?: return null
        return estimateDownloadSize(option.videoBitrateBps, renditions, duration.seconds)
    }

    // Total is the real sum over the selected episodes (each with its own
    // duration), never one episode's size multiplied by the count. It
    // stays null while any selected episode's duration is still loading
    // (the UI says "Calculating…" instead of showing a wrong number) and
    // when the quality has no declared bitrate.
    val selectedEstimates = selected.map { estimateFor(it, selectedQuality) }
    val totalBytes: Long? = when {
        selectedQuality?.videoBitrateBps == null -> null
        selected.isEmpty() -> 0L
        selectedEstimates.any { it == null } -> null
        else -> selectedEstimates.sumOf { it?.totalBytes ?: 0L }
    }
    val totalCalculating = selectedQuality?.videoBitrateBps != null &&
        selected.isNotEmpty() && totalBytes == null && durationsLoading
    val hasFallbackDuration = templates.any { durations[it.episodeKey()]?.isFallback == true }
    val availableBytes = remember {
        runCatching { StatFs(context.filesDir.path).availableBytes }.getOrDefault(Long.MAX_VALUE)
    }
    val notEnoughStorage = totalBytes != null && totalBytes > availableBytes
    val movieEntry = if (isMovie) templates.firstOrNull()?.let { entryFor(it) } else null
    val movieLocked = movieEntry != null && movieEntry.state != STATE_FAILED

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                // Bounded height so the episode list (weight below) shrinks
                // on small screens and the footer Download button always
                // stays fully visible above the navigation bar.
                .then(
                    if (isMovie) Modifier else Modifier.fillMaxHeight(0.94f)
                )
                .navigationBarsPadding()
                .padding(horizontal = if (isTv) 48.dp else 20.dp)
                .padding(bottom = 20.dp),
        ) {
            // ---- Header: poster + title (+ season dropdown) ----
            Row(verticalAlignment = Alignment.CenterVertically) {
                AsyncImage(
                    model = poster.ifBlank { null },
                    contentDescription = title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(width = 52.dp, height = 74.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                )
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        "Download",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        title,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        when {
                            isMovie -> "Movie"
                            downloadedCount > 0 ->
                                "Season $season · $downloadedCount downloaded"
                            else -> "Season $season"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (!isMovie && seasons.size > 1) {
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
                            seasons.forEach { s ->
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
                                        season = s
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
            }
            Spacer(Modifier.height(18.dp))

            // ---- Quality cards ----
            Text(
                "Quality",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
            )
            Text(
                if (isMovie) {
                    "Sizes include video + all audio + subtitles"
                } else {
                    "Per-episode sizes by episode length: video + all audio + subtitles"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
            when {
                loading -> Column {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        repeat(3) {
                            DownloadShimmerBox(
                                modifier = Modifier.size(width = 150.dp, height = 118.dp),
                                cornerRadius = 14.dp,
                            )
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "Loading qualities…",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                error != null -> {
                    Text(
                        "Could not load qualities. $error",
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                        TextButton(
                            onClick = {
                                options = listOf(
                                    QualityOption("Original", "", null, null)
                                )
                                renditions = RenditionInfo()
                                selectedQualityLabel = "Original"
                                error = null
                            },
                            modifier = Modifier.tvFocusRing(
                                cornerRadius = 28.dp,
                                focusedScale = 1.06f,
                            ),
                        ) { Text("Use original") }
                        TextButton(
                            onClick = { reloadKey++ },
                            modifier = Modifier.tvFocusRing(
                                cornerRadius = 28.dp,
                                focusedScale = 1.06f,
                            ),
                        ) { Text("Retry") }
                    }
                }
                else -> LazyRow(
                    // Vertical padding on TV so the focused card's
                    // ring/scale is not clipped by the row bounds.
                    contentPadding = PaddingValues(
                        vertical = if (isTv) 8.dp else 0.dp,
                    ),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(options, key = { it.label }) { option ->
                        val isSelected = option.label == selectedQualityLabel
                        Column(
                            modifier = Modifier
                                .width(if (isTv) 180.dp else 150.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(
                                    if (isSelected) {
                                        MaterialTheme.colorScheme.primaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.surfaceVariant
                                    }
                                )
                                .border(
                                    width = if (isSelected) 2.dp else 1.dp,
                                    color = if (isSelected) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.outlineVariant
                                    },
                                    shape = RoundedCornerShape(14.dp),
                                )
                                .tvFocusRing(
                                    cornerRadius = 14.dp,
                                    focusedScale = 1.05f,
                                )
                                .tvInitialFocus(enabled = isSelected)
                                .clickable {
                                    selectedQualityLabel = option.label
                                    option.height?.let { height ->
                                        sheetPrefs.edit()
                                            .putInt(KEY_LAST_QUALITY_HEIGHT, height)
                                            .apply()
                                    }
                                }
                                .padding(12.dp),
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    option.label,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.weight(1f),
                                    maxLines = 1,
                                )
                                if (isSelected) {
                                    Icon(
                                        AppIcons.CheckCircle,
                                        contentDescription = "Selected",
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(
                                option.detail.ifBlank { "Original stream" },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                            )
                            // Per-episode range at this quality: every
                            // episode in the season estimated from its own
                            // duration (video variant + every audio/subtitle
                            // rendition). Shown only once all durations are
                            // in, so the range never silently widens; a
                            // movie (or equal-length episodes) collapses to
                            // a single size.
                            val estimates = if (durationsLoading) {
                                emptyList()
                            } else {
                                templates.mapNotNull { estimateFor(it, option) }
                            }
                            if (durationsLoading && option.videoBitrateBps != null) {
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    "Calculating size…",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                )
                            } else if (estimates.isNotEmpty()) {
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    "Video ~" + formatBytesRange(
                                        estimates.minOf { it.videoBytes },
                                        estimates.maxOf { it.videoBytes },
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                )
                                if (estimates.any { it.audioBytes > 0 }) {
                                    Text(
                                        "Audio ~" + formatBytesRange(
                                            estimates.minOf { it.audioBytes },
                                            estimates.maxOf { it.audioBytes },
                                        ),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                    )
                                }
                                if (estimates.any { it.subtitleBytes > 0 }) {
                                    Text(
                                        "Subtitles ~" + formatBytesRange(
                                            estimates.minOf { it.subtitleBytes },
                                            estimates.maxOf { it.subtitleBytes },
                                        ),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                    )
                                }
                                Text(
                                    "Total ~" + formatBytesRange(
                                        estimates.minOf { it.totalBytes },
                                        estimates.maxOf { it.totalBytes },
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }
            }

            // Sizes are bitrate x duration estimates, so say so once,
            // plainly, next to the numbers (every size carries a "~").
            if (!loading && error == null && options.any { it.videoBitrateBps != null }) {
                Spacer(Modifier.height(8.dp))
                Text(
                    "~ Estimated from bitrate × duration; the actual " +
                        "download may be slightly smaller or larger." +
                        if (hasFallbackDuration) {
                            " Episodes marked (estimated) use the typical " +
                                "length of the other episodes."
                        } else {
                            ""
                        },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            // ---- Included audio/subtitle renditions ----
            // All EXT-X-MEDIA renditions are downloaded with whichever
            // quality is picked, so this is information, not a choice.
            // External .ass subtitles from the manifest (downloaded
            // alongside the video) join the Subtitles row; they are known
            // without the playlist probe, so that row can show even while
            // qualities load or if the probe failed (the Audio row, which
            // needs the probe, only shows once it succeeded).
            val probeSucceeded = !loading && error == null
            val includedSubtitleLanguages = distinctRenditionNames(
                renditions.subtitleLanguages + externalSubtitleLanguages
            )
            if ((probeSucceeded && renditions.hasAnyRendition) ||
                externalSubtitleLanguages.isNotEmpty()
            ) {
                Spacer(Modifier.height(14.dp))
                Text(
                    "Included in download",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                )
                Spacer(Modifier.height(8.dp))
                if (probeSucceeded) {
                    IncludedRenditionRow(
                        label = "Audio",
                        languages = renditions.audioLanguages,
                        emptyText = "No separate audio tracks",
                    )
                    Spacer(Modifier.height(6.dp))
                }
                IncludedRenditionRow(
                    label = "Subtitles",
                    languages = includedSubtitleLanguages,
                    emptyText = "No separate subtitle tracks",
                )
            }

            // ---- Episode checklist ----
            if (!isMovie && templates.isNotEmpty()) {
                Spacer(Modifier.height(16.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        "Episodes",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        "${selected.size} of ${downloadable.size} selected",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .tvFocusRing(cornerRadius = 10.dp, focusedScale = 1.01f)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable(enabled = downloadable.isNotEmpty()) {
                            selectedKeys = if (allSelected) {
                                emptySet()
                            } else {
                                downloadable.map { it.episodeKey() }.toSet()
                            }
                        }
                        .padding(vertical = 4.dp),
                ) {
                    Checkbox(
                        checked = allSelected,
                        enabled = downloadable.isNotEmpty(),
                        modifier = Modifier.tvSkipFocus(),
                        onCheckedChange = { checked ->
                            selectedKeys = if (checked) {
                                downloadable.map { it.episodeKey() }.toSet()
                            } else {
                                emptySet()
                            }
                        },
                    )
                    Text("Select all", fontWeight = FontWeight.SemiBold)
                }
                HorizontalDivider()
                LazyColumn(
                    Modifier
                        .weight(1f, fill = false)
                        .heightIn(max = if (isTv) 360.dp else 280.dp)
                ) {
                    items(templates, key = { it.episodeKey() }) { template ->
                        val entry = entryFor(template)
                        val locked = !isDownloadable(template)
                        val checked = template.episodeKey() in selectedKeys && !locked
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .alpha(if (locked) 0.65f else 1f)
                                .tvFocusRing(
                                    cornerRadius = 10.dp,
                                    focusedScale = 1.01f,
                                )
                                .clip(RoundedCornerShape(10.dp))
                                .clickable(enabled = !locked) {
                                    selectedKeys = if (checked) {
                                        selectedKeys - template.episodeKey()
                                    } else {
                                        selectedKeys + template.episodeKey()
                                    }
                                }
                                .padding(vertical = 6.dp),
                        ) {
                            AsyncImage(
                                model = template.poster.ifBlank { null },
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(width = 40.dp, height = 56.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant),
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    buildString {
                                        append(
                                            "S${template.season ?: season} " +
                                                "E${template.episode ?: ""}"
                                        )
                                        if (template.episodeTitle.isNotBlank()) {
                                            append(" · ${template.episodeTitle}")
                                        }
                                    },
                                    style = MaterialTheme.typography.bodyLarge,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                val subParts = mutableListOf<String>()
                                val episodeDuration = durations[template.episodeKey()]
                                when {
                                    template.duration.isNotBlank() ->
                                        subParts.add(template.duration)
                                    // Length measured from the playlist:
                                    // show it, it is why sizes differ.
                                    episodeDuration != null && !episodeDuration.isFallback ->
                                        subParts.add(formatDurationShort(episodeDuration.seconds))
                                }
                                val episodeEstimate = estimateFor(template, selectedQuality)
                                when {
                                    episodeEstimate != null -> subParts.add(
                                        "~" + formatBytes(episodeEstimate.totalBytes) +
                                            if (episodeDuration?.isFallback == true) {
                                                " (estimated)"
                                            } else {
                                                ""
                                            }
                                    )
                                    selectedQuality?.videoBitrateBps != null &&
                                        durationsLoading ->
                                        subParts.add("Calculating size…")
                                    selectedQuality?.videoBitrateBps != null &&
                                        !loading ->
                                        subParts.add("Size unknown")
                                }
                                when {
                                    entry?.state == STATE_COMPLETED ->
                                        subParts.add("Downloaded")
                                    entry?.state == STATE_FAILED ->
                                        subParts.add("Failed — tap to retry")
                                    entry != null ->
                                        subParts.add(
                                            "Downloading ${entry.percent.toInt()}%"
                                        )
                                }
                                if (subParts.isNotEmpty()) {
                                    Text(
                                        subParts.joinToString(" · "),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = if (entry?.state == STATE_FAILED) {
                                            MaterialTheme.colorScheme.error
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                    )
                                }
                                if (entry != null &&
                                    entry.state != STATE_COMPLETED &&
                                    entry.state != STATE_FAILED
                                ) {
                                    Spacer(Modifier.height(4.dp))
                                    LinearProgressIndicator(
                                        progress = {
                                            (entry.percent / 100f).coerceIn(0f, 1f)
                                        },
                                        modifier = Modifier
                                            .fillMaxWidth(0.85f)
                                            .height(3.dp)
                                            .clip(RoundedCornerShape(2.dp)),
                                    )
                                }
                            }
                            when {
                                entry?.state == STATE_COMPLETED -> Icon(
                                    AppIcons.CheckCircle,
                                    contentDescription = "Downloaded",
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                                locked -> Text(
                                    "${entry?.percent?.toInt() ?: 0}%",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                                else -> Checkbox(
                                    checked = checked,
                                    modifier = Modifier.tvSkipFocus(),
                                    onCheckedChange = { nowChecked ->
                                        selectedKeys = if (nowChecked) {
                                            selectedKeys + template.episodeKey()
                                        } else {
                                            selectedKeys - template.episodeKey()
                                        }
                                    },
                                )
                            }
                        }
                    }
                }
            }

            // ---- Movie already downloaded / downloading ----
            if (isMovie && movieLocked) {
                Spacer(Modifier.height(14.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        AppIcons.CheckCircle,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        if (movieEntry?.state == STATE_COMPLETED) {
                            "Already downloaded"
                        } else {
                            "Downloading ${movieEntry?.percent?.toInt() ?: 0}%"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }

            // ---- Wi-Fi only ----
            Spacer(Modifier.height(14.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .tvFocusRing(cornerRadius = 12.dp, focusedScale = 1.01f)
                    .then(
                        if (isTv) {
                            Modifier.clickable {
                                wifiOnly = !wifiOnly
                                repository.setWifiOnly(wifiOnly)
                            }
                        } else {
                            Modifier
                        }
                    )
                    .padding(
                        horizontal = if (isTv) 12.dp else 0.dp,
                        vertical = if (isTv) 8.dp else 0.dp,
                    ),
            ) {
                Icon(
                    AppIcons.Wifi,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("Wi-Fi only", fontWeight = FontWeight.SemiBold)
                    Text(
                        "Download only on Wi-Fi / unmetered network",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = wifiOnly,
                    modifier = Modifier.tvSkipFocus(),
                    onCheckedChange = { enabled ->
                        wifiOnly = enabled
                        repository.setWifiOnly(enabled)
                    },
                )
            }

            // ---- Storage check ----
            if (selected.isNotEmpty() &&
                (totalBytes != null || totalCalculating ||
                    selectedQuality?.videoBitrateBps != null)
            ) {
                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (notEnoughStorage) {
                        Icon(
                            AppIcons.Warning,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                    }
                    Text(
                        when {
                            notEnoughStorage && totalBytes != null ->
                                "Not enough storage: needs ~${formatBytes(totalBytes)}, " +
                                    "only ${formatBytes(availableBytes)} free"
                            totalBytes != null ->
                                "Total ~${formatBytes(totalBytes)} · " +
                                    "${formatBytes(availableBytes)} free"
                            totalCalculating ->
                                "Calculating total size… · " +
                                    "${formatBytes(availableBytes)} free"
                            else ->
                                "Total size unknown · " +
                                    "${formatBytes(availableBytes)} free"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (notEnoughStorage) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }
            }

            Spacer(Modifier.height(16.dp))
            Button(
                onClick = {
                    val quality = selectedQuality ?: return@Button
                    quality.height?.let { height ->
                        sheetPrefs.edit()
                            .putInt(KEY_LAST_QUALITY_HEIGHT, height)
                            .apply()
                    }
                    onDownload(
                        quality.label,
                        quality.variantUrl,
                        probeUrl,
                        selected,
                        wifiOnly,
                    )
                },
                enabled = selectedQuality != null &&
                    selected.isNotEmpty() &&
                    !loading &&
                    !notEnoughStorage &&
                    !movieLocked,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(if (isTv) 60.dp else 52.dp)
                    .tvFocusRing(cornerRadius = 28.dp, focusedScale = 1.02f),
            ) {
                Icon(AppIcons.Download, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                val totalSuffix = totalBytes
                    ?.takeIf { it > 0 }
                    ?.let { " · ~" + formatBytes(it) }
                    .orEmpty()
                Text(
                    when {
                        isMovie && movieEntry?.state == STATE_COMPLETED ->
                            "Downloaded"
                        isMovie -> "Download" + totalSuffix
                        selected.size == 1 -> "Download 1 episode" + totalSuffix
                        else -> "Download ${selected.size} episodes" + totalSuffix
                    }
                )
            }
        }
    }
}

private const val KEY_LAST_QUALITY_HEIGHT = "last_quality_height"

private fun DownloadRequestData.episodeKey(): String =
    "${season ?: 0}-${episode ?: 0}-$m3u8Url"

/**
 * Fetch + parse the master playlist: video variants (with their declared
 * `BANDWIDTH`) plus every `EXT-X-MEDIA` audio/subtitle rendition (all
 * included in the download; declared `BANDWIDTH` when present, otherwise
 * 128 kbps per audio track / 8 kbps per subtitle track — see
 * [parseMasterRenditions]). No size is computed here: an option only
 * carries its video bitrate, and each episode's size is estimated later
 * from that bitrate + all rendition bitrates, times that episode's own
 * duration (see [fetchEpisodeDurationSeconds]).
 */
private suspend fun loadQualityOptions(
    m3u8Url: String,
): QualityProbe =
    withContext(Dispatchers.IO) {
        val playlist = fetchText(m3u8Url)
        val renditions = parseMasterRenditions(playlist)
        val variants = parseMasterPlaylist(playlist, m3u8Url)
        if (variants.isEmpty()) {
            return@withContext QualityProbe(
                options = listOf(
                    QualityOption(label = "Original", detail = "", variantUrl = null, videoBitrateBps = null)
                ),
                renditions = renditions,
            )
        }

        val sorted = variants.sortedWith(
            compareByDescending<RawVariant> { it.height ?: 0 }
                .thenByDescending { it.bandwidth ?: 0L }
        )
        // If two variants share a height (e.g. two 720p bitrates), the label
        // must still differ, otherwise both map to the same download id.
        val heightCounts = sorted.groupingBy { it.height }.eachCount()

        val options = sorted.take(MAX_VARIANTS).map { variant ->
            val mbps = variant.bandwidth?.let { it / 1_000_000.0 }
            val baseLabel = when {
                variant.height != null && variant.height > 0 -> "${variant.height}p"
                mbps != null -> String.format(Locale.US, "%.1f Mbps", mbps)
                else -> "Variant"
            }
            val label = if (variant.height != null && (heightCounts[variant.height] ?: 0) > 1 && mbps != null) {
                String.format(Locale.US, "%s (%.1f Mbps)", baseLabel, mbps)
            } else {
                baseLabel
            }

            QualityOption(
                label = label,
                detail = if (mbps != null && mbps > 0) {
                    String.format(Locale.US, "%.1f Mbps", mbps)
                } else {
                    ""
                },
                variantUrl = variant.url,
                videoBitrateBps = variant.bandwidth?.takeIf { it > 0 },
                height = variant.height,
            )
        }
        QualityProbe(options = options, renditions = renditions)
    }

private const val MAX_VARIANTS = 10

/** Cap on simultaneous episode-playlist fetches for duration probing. */
private const val MAX_PARALLEL_DURATION_FETCHES = 4

/**
 * Real length of one episode/movie from its own m3u8: fetch the playlist;
 * if it is a media playlist, sum its `#EXTINF` segment durations; if it
 * is a master playlist, follow one variant (the lowest-bandwidth one —
 * every variant has the same length, and its playlist is no larger) and
 * sum that variant's `#EXTINF`. Results are cached per URL in
 * [EpisodeDurationCache]; failures return null (the caller falls back to
 * a marked estimate) and are only remembered for
 * [EpisodeDurationCache.FAILURE_TTL_MS].
 */
private suspend fun fetchEpisodeDurationSeconds(m3u8Url: String): Double? {
    EpisodeDurationCache.successes[m3u8Url]?.let { return it }
    val failedAt = EpisodeDurationCache.failures[m3u8Url]
    if (failedAt != null &&
        System.currentTimeMillis() - failedAt < EpisodeDurationCache.FAILURE_TTL_MS
    ) {
        return null
    }
    val seconds = try {
        withContext(Dispatchers.IO) {
            val playlist = fetchText(m3u8Url)
            sumExtInfSeconds(playlist) ?: run {
                val variant = parseMasterPlaylist(playlist, m3u8Url)
                    .minByOrNull { it.bandwidth ?: Long.MAX_VALUE }
                    ?: return@run null
                sumExtInfSeconds(fetchText(variant.url))
            }
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }
    if (seconds != null && seconds > 0) {
        EpisodeDurationCache.successes[m3u8Url] = seconds
        EpisodeDurationCache.failures.remove(m3u8Url)
        return seconds
    }
    EpisodeDurationCache.failures[m3u8Url] = System.currentTimeMillis()
    return null
}

/** Median of [values], or null when empty. */
private fun medianOrNull(values: List<Double>): Double? {
    if (values.isEmpty()) return null
    val sorted = values.sorted()
    val mid = sorted.size / 2
    return if (sorted.size % 2 == 1) {
        sorted[mid]
    } else {
        (sorted[mid - 1] + sorted[mid]) / 2.0
    }
}

/**
 * Compact byte range: "1.31 GB" when both ends are equal, "1.10–1.31 GB"
 * when they share a unit, "950.00 MB–1.31 GB" otherwise.
 */
private fun formatBytesRange(minBytes: Long, maxBytes: Long): String {
    if (minBytes >= maxBytes) return formatBytes(maxBytes)
    val minText = formatBytes(minBytes)
    val maxText = formatBytes(maxBytes)
    val minUnit = minText.substringAfterLast(' ', "")
    val maxUnit = maxText.substringAfterLast(' ', "")
    return if (minUnit.isNotEmpty() && minUnit == maxUnit) {
        minText.substringBeforeLast(' ') + "–" + maxText
    } else {
        "$minText–$maxText"
    }
}

/** Short length label for a measured duration: "1h 05m", "52m", "45s". */
private fun formatDurationShort(seconds: Double): String {
    val total = seconds.toLong().coerceAtLeast(0)
    val hours = total / 3600
    val minutes = (total % 3600) / 60
    val secs = total % 60
    return when {
        hours > 0 -> String.format(Locale.US, "%dh %02dm", hours, minutes)
        minutes > 0 -> "${minutes}m"
        else -> "${secs}s"
    }
}

private data class RawVariant(
    val url: String,
    val bandwidth: Long?,
    val height: Int?,
)

private fun parseMasterPlaylist(playlist: String, baseUrl: String): List<RawVariant> {
    val lines = playlist.lines().map { it.trim() }
    val variants = mutableListOf<RawVariant>()
    var index = 0
    while (index < lines.size) {
        val line = lines[index]
        if (line.startsWith("#EXT-X-STREAM-INF")) {
            val attrs = line.substringAfter(':', "")
            // (?:^|,) so AVERAGE-BANDWIDTH is not mistaken for BANDWIDTH.
            val bandwidth = Regex("""(?:^|,)BANDWIDTH=(\d+)""")
                .find(attrs)?.groupValues?.get(1)?.toLongOrNull()
            val height = Regex("""(?:^|,)RESOLUTION=\d+x(\d+)""")
                .find(attrs)?.groupValues?.get(1)?.toIntOrNull()
            // The variant URI is the next non-empty, non-tag line.
            var uri: String? = null
            var next = index + 1
            while (next < lines.size) {
                val candidate = lines[next]
                if (candidate.isNotEmpty() && !candidate.startsWith("#")) {
                    uri = candidate
                    break
                }
                if (candidate.startsWith("#EXT-X-STREAM-INF")) break
                next++
            }
            if (uri != null) {
                variants.add(
                    RawVariant(
                        url = resolveUrl(baseUrl, uri),
                        bandwidth = bandwidth,
                        height = height,
                    )
                )
                index = next
            }
        }
        index++
    }
    return variants
}

private fun sumExtInfSeconds(playlist: String): Double? {
    var total = 0.0
    var found = false
    for (match in Regex("""#EXTINF:([0-9]+(?:\.[0-9]+)?)""").findAll(playlist)) {
        val value = match.groupValues[1].toDoubleOrNull() ?: continue
        total += value
        found = true
        if (total > 24 * 60 * 60) break // sanity cap: >24h means bad data
    }
    return if (found && total > 0) total else null
}

private fun resolveUrl(baseUrl: String, uri: String): String {
    return try {
        URI(baseUrl).resolve(uri).toString()
    } catch (e: Exception) {
        uri
    }
}

private fun fetchText(url: String): String {
    val request = Request.Builder()
        .url(url)
        .header("User-Agent", CLYPZO_USER_AGENT)
        .build()
    qualityHttpClient.newCall(request).execute().use { response ->
        if (!response.isSuccessful) {
            throw IOException("HTTP ${response.code}")
        }
        return response.body?.string() ?: throw IOException("Empty playlist")
    }
}

/**
 * One "Included in download" row: a fixed label ("Audio" / "Subtitles")
 * plus one chip per language, or [emptyText] when the master playlist
 * declares no rendition of that type. All listed renditions are
 * downloaded with whichever quality is picked; this is information, not
 * a choice.
 */
@Composable
private fun IncludedRenditionRow(
    label: String,
    languages: List<String>,
    emptyText: String,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            label,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(72.dp),
            maxLines = 1,
        )
        if (languages.isEmpty()) {
            Text(
                emptyText,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        } else {
            // weight(1f) bounds the LazyRow width inside the Row.
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f),
            ) {
                items(languages, key = { it }) { language ->
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                    ) {
                        Text(
                            language,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

/**
 * Parse an API duration string into seconds: "1h 5m", "65min", "45m",
 * "90s", and colon forms "1:05:30" (h:mm:ss) / "1:05" (h:mm) / "45:30"
 * (mm:ss). A bare number ("65") is deliberately NOT guessed at — its
 * unit is unknowable, and the playlist probe measures the real length
 * instead. Returns null when nothing usable is found, the value is zero,
 * or it is implausible (> 24h); the caller then probes the playlist.
 */
private fun parseDurationHintSeconds(duration: String?): Double? {
    val text = duration?.trim()?.lowercase(Locale.US).orEmpty()
    if (text.isEmpty()) return null
    // Colon form, only when the whole string is colon-separated numbers.
    if (Regex("\\d+(?::\\d{1,2}){1,2}").matches(text)) {
        val parts = text.split(':').map { it.toDouble() }
        val total = when (parts.size) {
            3 -> parts[0] * 3600.0 + parts[1] * 60.0 + parts[2]
            // "1:05" is 1h05m; "45:30" cannot be hours, so it is 45m30s.
            else -> if (parts[0] <= 6) {
                parts[0] * 3600.0 + parts[1] * 60.0
            } else {
                parts[0] * 60.0 + parts[1]
            }
        }
        return if (total > 0 && total <= 24 * 60 * 60) total else null
    }
    val hours = Regex("""(\d+(?:\.\d+)?)\s*h""").find(text)
        ?.groupValues?.get(1)?.toDoubleOrNull() ?: 0.0
    val minutes = Regex("""(\d+(?:\.\d+)?)\s*m(?!s)""").find(text)
        ?.groupValues?.get(1)?.toDoubleOrNull() ?: 0.0
    val seconds = Regex("""(\d+(?:\.\d+)?)\s*s""").find(text)
        ?.groupValues?.get(1)?.toDoubleOrNull() ?: 0.0
    val total = hours * 3600.0 + minutes * 60.0 + seconds
    return if (total > 0 && total <= 24 * 60 * 60) total else null
}
