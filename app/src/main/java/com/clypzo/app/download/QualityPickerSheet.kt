package com.clypzo.app.download

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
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
)

private val qualityHttpClient: OkHttpClient = OkHttpClient.Builder()
    .connectTimeout(15, TimeUnit.SECONDS)
    .readTimeout(20, TimeUnit.SECONDS)
    .build()

/**
 * Bottom sheet that probes an HLS master playlist and lets the user pick a
 * download quality. [onPick] receives a label like "720p" and the resolved
 * variant playlist URL (null for "Original" when the URL is not a master
 * playlist or has no variants).
 *
 * The caller owns visibility: hide the sheet inside [onPick] / [onDismiss].
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QualityPickerSheet(
    m3u8Url: String,
    onPick: (qualityLabel: String, variantUrl: String?) -> Unit,
    onDismiss: () -> Unit,
) {
    var loading by remember(m3u8Url) { mutableStateOf(true) }
    var error by remember(m3u8Url) { mutableStateOf<String?>(null) }
    var options by remember(m3u8Url) { mutableStateOf<List<QualityOption>>(emptyList()) }
    var reloadKey by remember(m3u8Url) { mutableStateOf(0) }

    LaunchedEffect(m3u8Url, reloadKey) {
        loading = true
        error = null
        try {
            options = loadQualityOptions(m3u8Url)
        } catch (e: Exception) {
            error = e.message ?: "Could not load qualities"
            options = emptyList()
        }
        loading = false
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
        ) {
            Text(
                text = "Download quality",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(modifier = Modifier.height(12.dp))
            when {
                loading -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator()
                        Spacer(modifier = Modifier.width(16.dp))
                        Text("Loading qualities…")
                    }
                }
                error != null -> {
                    Text(
                        text = "Could not load qualities. $error",
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                        TextButton(onClick = { onPick("Original", null) }) {
                            Text("Download original")
                        }
                        TextButton(onClick = { reloadKey++ }) { Text("Retry") }
                    }
                }
                else -> {
                    for (option in options) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onPick(option.label, option.variantUrl) }
                                .padding(vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = option.label,
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.weight(1f),
                            )
                            if (option.detail.isNotBlank()) {
                                Text(
                                    text = option.detail,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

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
                QualityOption(label = "Original", detail = "", variantUrl = null)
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
            if (variant.bandwidth != null && variant.bandwidth > 0) {
                val durationSeconds = runCatching {
                    val variantPlaylist = fetchText(variant.url)
                    sumExtInfSeconds(variantPlaylist)
                }.getOrNull()
                if (durationSeconds != null && durationSeconds > 0) {
                    val estimatedBytes =
                        (variant.bandwidth.toDouble() * durationSeconds / 8.0).toLong()
                    detailParts.add("~" + formatBytes(estimatedBytes))
                }
            }
            QualityOption(
                label = label,
                detail = detailParts.joinToString(" · "),
                variantUrl = variant.url,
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
