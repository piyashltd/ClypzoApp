package com.clypzo.app.download

import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Download
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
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
)

private val qualityHttpClient: OkHttpClient = OkHttpClient.Builder()
    .connectTimeout(15, TimeUnit.SECONDS)
    .readTimeout(20, TimeUnit.SECONDS)
    .build()

/**
 * Download window: quality filter on top, episode checklist below
 * (Select All or one by one), total estimated size, Download button.
 * For a movie [templates] has one entry and no checklist is shown.
 * Qualities are probed from the first template's master playlist;
 * the caller resolves the same quality for every selected episode.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DownloadSheet(
    title: String,
    templates: List<DownloadRequestData>,
    isMovie: Boolean,
    onDismiss: () -> Unit,
    onDownload: (
        qualityLabel: String,
        probeVariantUrl: String?,
        selected: List<DownloadRequestData>,
    ) -> Unit,
) {
    val probeUrl = templates.firstOrNull()?.m3u8Url.orEmpty()
    var loading by remember(probeUrl) { mutableStateOf(true) }
    var error by remember(probeUrl) { mutableStateOf<String?>(null) }
    var options by remember(probeUrl) { mutableStateOf<List<QualityOption>>(emptyList()) }
    var selectedQuality by remember(probeUrl) { mutableStateOf<QualityOption?>(null) }
    var reloadKey by remember(probeUrl) { mutableStateOf(0) }
    var selectedKeys by remember(templates) {
        mutableStateOf(templates.map { it.episodeKey() }.toSet())
    }

    LaunchedEffect(probeUrl, reloadKey) {
        loading = true
        error = null
        try {
            options = loadQualityOptions(probeUrl)
            if (selectedQuality == null) selectedQuality = options.firstOrNull()
        } catch (e: Exception) {
            error = e.message ?: "Could not load qualities"
            options = emptyList()
        }
        loading = false
    }

    val selected = templates.filter { it.episodeKey() in selectedKeys }
    val allSelected = templates.isNotEmpty() && selected.size == templates.size
    val totalBytes = selectedQuality?.estimatedBytes?.let { it * selected.size }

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
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.primaryContainer),
                ) {
                    Icon(
                        Icons.Filled.Download,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        "Download",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        title,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
            }
            Spacer(Modifier.height(18.dp))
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
                            selectedQuality = QualityOption("Original", "", null, null)
                            error = null
                        }) { Text("Use original") }
                        TextButton(onClick = { reloadKey++ }) { Text("Retry") }
                    }
                }
                else -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    options.chunked(3).forEach { rowOptions ->
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            rowOptions.forEach { option ->
                                FilterChip(
                                    selected = selectedQuality?.label == option.label,
                                    onClick = { selectedQuality = option },
                                    label = { Text(option.label) },
                                    leadingIcon = if (selectedQuality?.label == option.label) {
                                        {
                                            Icon(
                                                Icons.Filled.Check,
                                                contentDescription = null,
                                                modifier = Modifier.size(16.dp),
                                            )
                                        }
                                    } else {
                                        null
                                    },
                                )
                            }
                        }
                    }
                    selectedQuality?.detail?.takeIf { it.isNotBlank() }?.let { detail ->
                        Text(
                            detail + if (!isMovie) " per episode" else "",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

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
                        "${selected.size} of ${templates.size} selected",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .clickable {
                            selectedKeys = if (allSelected) {
                                emptySet()
                            } else {
                                templates.map { it.episodeKey() }.toSet()
                            }
                        }
                        .padding(vertical = 4.dp),
                ) {
                    Checkbox(
                        checked = allSelected,
                        onCheckedChange = { checked ->
                            selectedKeys = if (checked) {
                                templates.map { it.episodeKey() }.toSet()
                            } else {
                                emptySet()
                            }
                        },
                    )
                    Text("Select all", fontWeight = FontWeight.SemiBold)
                }
                HorizontalDivider()
                LazyColumn(Modifier.heightIn(max = 300.dp)) {
                    items(templates, key = { it.episodeKey() }) { template ->
                        val checked = template.episodeKey() in selectedKeys
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable {
                                    selectedKeys = if (checked) {
                                        selectedKeys - template.episodeKey()
                                    } else {
                                        selectedKeys + template.episodeKey()
                                    }
                                }
                                .padding(vertical = 2.dp),
                        ) {
                            Checkbox(
                                checked = checked,
                                onCheckedChange = { nowChecked ->
                                    selectedKeys = if (nowChecked) {
                                        selectedKeys + template.episodeKey()
                                    } else {
                                        selectedKeys - template.episodeKey()
                                    }
                                },
                            )
                            Text(
                                "Episode ${template.episode ?: ""}".trim(),
                                style = MaterialTheme.typography.bodyLarge,
                                modifier = Modifier.weight(1f),
                            )
                            selectedQuality?.estimatedBytes?.let { bytes ->
                                Text(
                                    "~" + formatBytes(bytes),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(18.dp))
            Button(
                onClick = {
                    val quality = selectedQuality ?: return@Button
                    onDownload(quality.label, quality.variantUrl, selected)
                },
                enabled = selectedQuality != null && selected.isNotEmpty() && !loading,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp),
            ) {
                Icon(Icons.Filled.Download, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(
                    when {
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

private fun DownloadRequestData.episodeKey(): String =
    "${season ?: 0}-${episode ?: 0}-$m3u8Url"

/**
 * Fetch + parse the master playlist. For each variant (capped) also fetch the
 * variant playlist and sum EXTINF durations so we can estimate the download
 * size as bitrate * duration / 8. Every extra fetch fails gracefully: the
 * option is still shown, just without a size.
 */
private suspend fun loadQualityOptions(m3u8Url: String): List<QualityOption> =
    withContext(Dispatchers.IO) {
        val playlist = fetchText(m3u8Url)
        val variants = parseMasterPlaylist(playlist, m3u8Url)
        if (variants.isEmpty()) {
            return@withContext listOf(
                QualityOption(label = "Original", detail = "", variantUrl = null, estimatedBytes = null)
            )
        }

        val sorted = variants.sortedWith(
            compareByDescending<RawVariant> { it.height ?: 0 }
                .thenByDescending { it.bandwidth ?: 0L }
        )
        // If two variants share a height (e.g. two 720p bitrates), the label
        // must still differ, otherwise both map to the same download id.
        val heightCounts = sorted.groupingBy { it.height }.eachCount()

        sorted.take(MAX_VARIANTS).map { variant ->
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
            )
        }
    }

private const val MAX_VARIANTS = 10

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
