package com.clypzo.app.download

import android.content.Context
import android.os.StatFs
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.net.URI
import java.util.Locale
import java.util.concurrent.TimeUnit

private data class QualityOption(
    val label: String,
    val detail: String,
    val variantUrl: String?,
    /** Estimated size for ONE episode/movie at this quality, if known. */
    val estimatedBytes: Long?,
    val height: Int? = null,
)

/**
 * Audio/subtitle renditions declared in the master playlist
 * (`EXT-X-MEDIA`), as display names. Every one of them is included in the
 * download, whichever video quality is picked.
 */
private data class RenditionInfo(
    val audioLanguages: List<String> = emptyList(),
    val subtitleLanguages: List<String> = emptyList(),
)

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
 * The master playlist's `EXT-X-MEDIA` audio/subtitle renditions are shown
 * as "Included in download" chips — all of them are downloaded with the
 * chosen quality (the repository re-discovers them per episode when it
 * prepares each master playlist, so no signature change is needed here).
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
    val totalBytes = selectedQuality?.estimatedBytes?.let { it * selected.size }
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
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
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
                            seasons.forEach { s ->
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
                                        season = s
                                        seasonMenuOpen = false
                                    },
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
            Spacer(Modifier.height(8.dp))
            when {
                loading -> Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(22.dp))
                    Spacer(Modifier.width(12.dp))
                    Text("Loading qualities…")
                }
                error != null -> {
                    Text(
                        "Could not load qualities. $error",
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                        TextButton(onClick = {
                            options = listOf(QualityOption("Original", "", null, null))
                            renditions = RenditionInfo()
                            selectedQualityLabel = "Original"
                            error = null
                        }) { Text("Use original") }
                        TextButton(onClick = { reloadKey++ }) { Text("Retry") }
                    }
                }
                else -> LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(options, key = { it.label }) { option ->
                        val isSelected = option.label == selectedQualityLabel
                        Column(
                            modifier = Modifier
                                .width(128.dp)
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
                                        Icons.Filled.CheckCircle,
                                        contentDescription = "Selected",
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(
                                option.detail.ifBlank { "Original stream" } +
                                    if (!isMovie && option.detail.isNotBlank()) {
                                        " / episode"
                                    } else {
                                        ""
                                    },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            // ---- Included audio/subtitle renditions ----
            // All EXT-X-MEDIA renditions are downloaded with whichever
            // quality is picked, so this is information, not a choice.
            if (!loading && error == null &&
                (renditions.audioLanguages.isNotEmpty() ||
                    renditions.subtitleLanguages.isNotEmpty())
            ) {
                Spacer(Modifier.height(14.dp))
                Text(
                    "Included in download",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                )
                Spacer(Modifier.height(8.dp))
                val chips = renditions.audioLanguages.map { "Audio: $it" } +
                    renditions.subtitleLanguages.map { "Subtitles: $it" }
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(chips, key = { it }) { chip ->
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(MaterialTheme.colorScheme.surfaceVariant)
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                        ) {
                            Text(
                                chip,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                            )
                        }
                    }
                }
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
                LazyColumn(Modifier.heightIn(max = 280.dp)) {
                    items(templates, key = { it.episodeKey() }) { template ->
                        val entry = entryFor(template)
                        val locked = !isDownloadable(template)
                        val checked = template.episodeKey() in selectedKeys && !locked
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .alpha(if (locked) 0.65f else 1f)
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
                                if (template.duration.isNotBlank()) {
                                    subParts.add(template.duration)
                                }
                                selectedQuality?.estimatedBytes?.let { bytes ->
                                    subParts.add("~" + formatBytes(bytes))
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
                                        modifier = Modifier.fillMaxWidth(0.85f),
                                    )
                                }
                            }
                            when {
                                entry?.state == STATE_COMPLETED -> Icon(
                                    Icons.Filled.CheckCircle,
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
                        Icons.Filled.CheckCircle,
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
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(
                    Icons.Filled.Wifi,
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
                    onCheckedChange = { enabled ->
                        wifiOnly = enabled
                        repository.setWifiOnly(enabled)
                    },
                )
            }

            // ---- Storage check ----
            if (totalBytes != null) {
                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (notEnoughStorage) {
                        Icon(
                            Icons.Filled.Warning,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                    }
                    Text(
                        if (notEnoughStorage) {
                            "Not enough storage: needs ~${formatBytes(totalBytes)}, " +
                                "only ${formatBytes(availableBytes)} free"
                        } else {
                            "Total ~${formatBytes(totalBytes)} · " +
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
                    .height(52.dp),
            ) {
                Icon(Icons.Filled.Download, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(
                    when {
                        isMovie && movieEntry?.state == STATE_COMPLETED ->
                            "Downloaded"
                        isMovie -> "Download" +
                            (totalBytes?.let { " · ~" + formatBytes(it) } ?: "")
                        selected.size == 1 -> "Download 1 episode" +
                            (totalBytes?.let { " · ~" + formatBytes(it) } ?: "")
                        else -> "Download ${selected.size} episodes" +
                            (totalBytes?.let { " · ~" + formatBytes(it) } ?: "")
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
 * Fetch + parse the master playlist: video variants plus every
 * `EXT-X-MEDIA` audio/subtitle rendition (all included in the download).
 * For each variant (capped) also fetch the variant playlist and sum EXTINF
 * durations so we can estimate the download size as bitrate * duration / 8.
 * Every extra fetch fails gracefully: the option is still shown, just
 * without a size. The estimate covers the video variant only; separate
 * audio renditions add a little on top.
 */
private suspend fun loadQualityOptions(m3u8Url: String): QualityProbe =
    withContext(Dispatchers.IO) {
        val playlist = fetchText(m3u8Url)
        val renditions = parseRenditions(playlist)
        val variants = parseMasterPlaylist(playlist, m3u8Url)
        if (variants.isEmpty()) {
            return@withContext QualityProbe(
                options = listOf(
                    QualityOption(label = "Original", detail = "", variantUrl = null, estimatedBytes = null)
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

            val detailParts = mutableListOf<String>()
            if (mbps != null && mbps > 0) {
                detailParts.add(String.format(Locale.US, "%.1f Mbps", mbps))
            }
            var estimatedBytes: Long? = null
            if (variant.bandwidth != null && variant.bandwidth > 0) {
                val durationSeconds = runCatching {
                    val variantPlaylist = fetchText(variant.url)
                    sumExtInfSeconds(variantPlaylist)
                }.getOrNull()
                if (durationSeconds != null && durationSeconds > 0) {
                    estimatedBytes =
                        (variant.bandwidth.toDouble() * durationSeconds / 8.0).toLong()
                    detailParts.add("~" + formatBytes(estimatedBytes))
                }
            }
            QualityOption(
                label = label,
                detail = detailParts.joinToString(" · "),
                variantUrl = variant.url,
                estimatedBytes = estimatedBytes,
                height = variant.height,
            )
        }
        QualityProbe(options = options, renditions = renditions)
    }

private const val MAX_VARIANTS = 10

/**
 * Parse `EXT-X-MEDIA` audio/subtitle renditions from a master playlist
 * into display names, e.g.
 * `#EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="aud",NAME="Hindi",LANGUAGE="hi",URI="hi.m3u8"`.
 * Closed captions are skipped (in-band, no playlist of their own).
 * Renditions are de-duplicated by display name: two Hindi audio tracks
 * (stereo + 5.1) still show one "Audio: Hindi" chip, though both tracks
 * are downloaded.
 */
private fun parseRenditions(playlist: String): RenditionInfo {
    val audio = mutableListOf<String>()
    val subtitles = mutableListOf<String>()
    for (rawLine in playlist.lines()) {
        val line = rawLine.trim()
        if (!line.startsWith("#EXT-X-MEDIA:")) continue
        val attrs = line.substringAfter(':', "")
        val type = Regex("""(?:^|,)TYPE=([^,]+)""")
            .find(attrs)?.groupValues?.get(1)?.trim()?.uppercase(Locale.US)
            ?: continue
        if (type != "AUDIO" && type != "SUBTITLES") continue
        val name = Regex("""(?:^|,)NAME="([^"]*)"""")
            .find(attrs)?.groupValues?.get(1)
        val language = Regex("""(?:^|,)LANGUAGE="([^"]*)"""")
            .find(attrs)?.groupValues?.get(1)
        val displayName = renditionDisplayName(name, language)
        if (displayName.isEmpty()) continue
        if (type == "AUDIO") audio.add(displayName) else subtitles.add(displayName)
    }
    return RenditionInfo(
        audioLanguages = distinctRenditionNames(audio),
        subtitleLanguages = distinctRenditionNames(subtitles),
    )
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
