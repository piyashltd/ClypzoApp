@file:OptIn(androidx.media3.common.util.UnstableApi::class)

package com.clypzo.app.download

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.media3.exoplayer.offline.Download
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Downloads tab: grouped by series/movie title, with progress, pause/resume,
 * delete and total storage used. Tapping a completed item calls [onPlay];
 * the caller opens the player with that entry's id as the downloadId.
 */
@Composable
fun DownloadsScreen(onPlay: (DownloadEntry) -> Unit) {
    val context = LocalContext.current
    val repository = remember { DownloadRepository.get(context) }
    val entries by repository.entries.collectAsState()

    // Percent/bytes move without a state-change event, so poll while visible.
    LaunchedEffect(repository) {
        while (true) {
            repository.refresh()
            delay(1_000)
        }
    }

    var pendingDelete by remember { mutableStateOf<DownloadEntry?>(null) }
    val totalBytes = entries.sumOf { it.bytesDownloaded.coerceAtLeast(0L) }
    val grouped = remember(entries) { entries.groupBy { it.title } }

    if (entries.isEmpty()) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("No downloads yet", style = MaterialTheme.typography.titleMedium)
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    "Downloaded movies and episodes will appear here.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        return
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "storage-total") {
            Text(
                text = "Storage used: ${formatBytes(totalBytes)}",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        for ((title, group) in grouped) {
            item(key = "group-$title") {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
            for (entry in group) {
                item(key = entry.id) {
                    DownloadRow(
                        entry = entry,
                        onPlay = { onPlay(entry) },
                        onPause = { repository.pause(entry.id) },
                        onResume = { repository.resume(entry.id) },
                        onDelete = { pendingDelete = entry },
                    )
                }
            }
        }
    }

    val toDelete = pendingDelete
    if (toDelete != null) {
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("Delete download?") },
            text = {
                Text(
                    "\"${episodeLabel(toDelete)}\" will be removed from this device."
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        repository.remove(toDelete.id)
                        pendingDelete = null
                    }
                ) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) { Text("Cancel") }
            },
        )
    }
}

@Composable
private fun DownloadRow(
    entry: DownloadEntry,
    onPlay: () -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onDelete: () -> Unit,
) {
    val completed = entry.state == Download.STATE_COMPLETED
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (completed) Modifier.clickable { onPlay() } else Modifier)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (entry.poster.isNotBlank()) {
                PosterImage(url = entry.poster)
                Spacer(modifier = Modifier.width(12.dp))
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = episodeLabel(entry),
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = stateLabel(entry),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (!completed) {
                    Spacer(modifier = Modifier.height(8.dp))
                    LinearProgressIndicator(
                        progress = { (entry.percent / 100f).coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                    when (entry.state) {
                        Download.STATE_COMPLETED -> {
                            TextButton(onClick = onPlay) { Text("Play") }
                        }
                        Download.STATE_DOWNLOADING, Download.STATE_QUEUED,
                        Download.STATE_RESTARTING -> {
                            TextButton(onClick = onPause) { Text("Pause") }
                        }
                        Download.STATE_STOPPED -> {
                            TextButton(onClick = onResume) { Text("Resume") }
                        }
                        Download.STATE_FAILED -> {
                            TextButton(onClick = onResume) { Text("Retry") }
                        }
                        else -> {
                            // REMOVING etc.: no action while it settles.
                        }
                    }
                    TextButton(onClick = onDelete) { Text("Delete") }
                }
            }
        }
    }
}

private fun episodeLabel(entry: DownloadEntry): String {
    val parts = mutableListOf<String>()
    if (entry.season != null && entry.episode != null) {
        parts.add("S${entry.season} E${entry.episode}")
    } else if (entry.episode != null) {
        parts.add("Episode ${entry.episode}")
    } else {
        parts.add(entry.title)
    }
    if (entry.qualityLabel.isNotBlank()) parts.add(entry.qualityLabel)
    return parts.joinToString(" · ")
}

private fun stateLabel(entry: DownloadEntry): String {
    val percentText = "${entry.percent.toInt()}%"
    val sizeText = when {
        entry.contentLength > 0 ->
            "${formatBytes(entry.bytesDownloaded)} / ${formatBytes(entry.contentLength)}"
        entry.bytesDownloaded > 0 -> formatBytes(entry.bytesDownloaded)
        else -> ""
    }
    val base = when (entry.state) {
        Download.STATE_QUEUED -> "Queued"
        Download.STATE_STOPPED -> "Paused · $percentText"
        Download.STATE_DOWNLOADING -> "Downloading · $percentText"
        Download.STATE_COMPLETED -> "Downloaded"
        Download.STATE_FAILED -> "Failed · $percentText"
        Download.STATE_REMOVING -> "Removing…"
        Download.STATE_RESTARTING -> "Restarting…"
        else -> "State ${entry.state}"
    }
    return if (sizeText.isEmpty()) base else "$base · $sizeText"
}

private val posterHttpClient: OkHttpClient = OkHttpClient.Builder()
    .connectTimeout(10, TimeUnit.SECONDS)
    .readTimeout(15, TimeUnit.SECONDS)
    .build()

/**
 * Small poster thumbnail loaded with OkHttp + BitmapFactory. Deliberately not
 * Coil: the Coil 2 (`coil.compose`) vs Coil 3 (`coil3.compose`) import differs
 * by version, and a 52dp thumbnail does not need an image pipeline. Failures
 * just leave the placeholder box.
 */
@Composable
private fun PosterImage(url: String) {
    var bitmap by remember(url) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(url) {
        bitmap = withContext(Dispatchers.IO) {
            try {
                val request = Request.Builder().url(url).build()
                posterHttpClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        null
                    } else {
                        response.body?.byteStream()?.use { stream ->
                            BitmapFactory.decodeStream(stream)
                        }
                    }
                }
            } catch (e: Exception) {
                null
            }
        }
    }
    val loaded = bitmap
    val modifier = Modifier
        .size(width = 52.dp, height = 76.dp)
        .clip(RoundedCornerShape(8.dp))
    if (loaded != null) {
        Image(
            bitmap = loaded.asImageBitmap(),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = modifier,
        )
    } else {
        Box(modifier = modifier.background(MaterialTheme.colorScheme.surfaceVariant))
    }
}

/** Human-readable byte size, e.g. 850 MB, 1.24 GB. Shared in this package. */
internal fun formatBytes(bytes: Long): String {
    if (bytes < 0) return "Unknown size"
    if (bytes < 1024) return "$bytes B"
    val units = arrayOf("KB", "MB", "GB", "TB")
    var value = bytes.toDouble() / 1024.0
    var unitIndex = 0
    while (value >= 1024.0 && unitIndex < units.lastIndex) {
        value /= 1024.0
        unitIndex++
    }
    return String.format(Locale.US, "%.2f %s", value, units[unitIndex])
}
