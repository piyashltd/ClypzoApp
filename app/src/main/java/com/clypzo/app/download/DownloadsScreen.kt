@file:OptIn(androidx.media3.common.util.UnstableApi::class, androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.clypzo.app.download

import android.os.StatFs
import android.os.SystemClock
import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download as DownloadIcon
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.media3.exoplayer.offline.Download
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import java.util.Locale

/**
 * Downloads tab, organised as folders.
 *
 * A series (or a title with several downloads, e.g. two qualities of one
 * movie) is one folder card: poster, "x of y episodes downloaded", downloaded
 * / total size, overall progress, live speed and a status summary. Tapping it
 * opens the episode list in-screen (back button / system back returns here);
 * tapping a completed episode or movie calls [onPlay] and the caller opens
 * the fullscreen player offline. A single movie is shown as its own card.
 *
 * Speed is computed here, in the UI: [DownloadRepository.entries] is polled
 * once a second and each entry's bytesDownloaded delta over elapsed time is
 * smoothed (EMA) into a bytes/second figure. Nothing here needs repository
 * support beyond the existing entries / pause / resume / remove APIs.
 *
 * Note on "x of y": the entry metadata carries no season/episode total for a
 * show, so y is the number of known entries for that series (the episodes the
 * user actually queued), not the show's full episode count.
 */
@Composable
fun DownloadsScreen(onPlay: (DownloadEntry) -> Unit) {
    val context = LocalContext.current
    val repository = remember { DownloadRepository.get(context) }
    val entries by repository.entries.collectAsState()

    // Percent/bytes move without a state-change event, so poll while visible.
    // The tick also drives speed decay when bytes stop moving (stall/pause).
    var tick by remember { mutableStateOf(0) }
    LaunchedEffect(repository) {
        while (true) {
            repository.refresh()
            tick++
            delay(1_000)
        }
    }

    // ---- live speed, derived from bytesDownloaded deltas ----
    val samples = remember { mutableMapOf<String, SpeedSample>() }
    var speeds by remember { mutableStateOf<Map<String, Double>>(emptyMap()) }
    LaunchedEffect(entries, tick) {
        val now = SystemClock.elapsedRealtime()
        val presentIds = entries.mapTo(HashSet()) { it.id }
        samples.keys.retainAll(presentIds)
        val next = mutableMapOf<String, Double>()
        for (entry in entries) {
            if (entry.state != Download.STATE_DOWNLOADING) {
                // Reset the baseline so resuming does not produce a spike.
                samples[entry.id] = SpeedSample(entry.bytesDownloaded, now, 0.0)
                continue
            }
            val prev = samples[entry.id]
            if (prev == null || entry.bytesDownloaded < prev.bytes) {
                samples[entry.id] = SpeedSample(entry.bytesDownloaded, now, 0.0)
                continue
            }
            val dtMs = now - prev.atMs
            if (dtMs < 250) {
                if (prev.bytesPerSecond > 0) next[entry.id] = prev.bytesPerSecond
                continue
            }
            val delta = entry.bytesDownloaded - prev.bytes
            val raw = delta * 1000.0 / dtMs
            val smoothed = when {
                delta <= 0L -> prev.bytesPerSecond * 0.45
                prev.bytesPerSecond <= 0.0 -> raw
                else -> prev.bytesPerSecond * 0.65 + raw * 0.35
            }.let { if (it < 1024.0) 0.0 else it }
            samples[entry.id] = SpeedSample(entry.bytesDownloaded, now, smoothed)
            if (smoothed > 0) next[entry.id] = smoothed
        }
        speeds = next
    }

    val folders = remember(entries) { buildFolders(entries) }
    var selectedKey by remember { mutableStateOf<String?>(null) }
    val selectedFolder = folders.firstOrNull { it.key == selectedKey }

    // Folder deleted (or its last episode removed) while open: go back.
    LaunchedEffect(folders, selectedKey) {
        if (selectedKey != null && folders.none { it.key == selectedKey }) {
            selectedKey = null
        }
    }
    BackHandler(enabled = selectedKey != null) { selectedKey = null }

    var pendingDeleteEntry by remember { mutableStateOf<DownloadEntry?>(null) }
    var pendingDeleteFolder by remember { mutableStateOf<DownloadFolder?>(null) }

    fun pauseAll(list: List<DownloadEntry>) =
        list.filter { it.isPausable }.forEach { repository.pause(it.id) }

    fun resumeAll(list: List<DownloadEntry>) =
        list.filter { it.isResumable }.forEach { repository.resume(it.id) }

    when {
        entries.isEmpty() -> EmptyDownloads(
            freeBytes = rememberFreeBytes(entries),
        )
        selectedFolder != null -> FolderDetail(
            folder = selectedFolder,
            speeds = speeds,
            onBack = { selectedKey = null },
            onPlay = onPlay,
            onPause = { repository.pause(it.id) },
            onResume = { repository.resume(it.id) },
            onDeleteEntry = { pendingDeleteEntry = it },
            onPauseAll = { pauseAll(selectedFolder.entries) },
            onResumeAll = { resumeAll(selectedFolder.entries) },
            onDeleteFolder = { pendingDeleteFolder = selectedFolder },
        )
        else -> FolderList(
            folders = folders,
            entries = entries,
            speeds = speeds,
            onOpenFolder = { selectedKey = it.key },
            onPlay = onPlay,
            onPause = { repository.pause(it.id) },
            onResume = { repository.resume(it.id) },
            onDeleteEntry = { pendingDeleteEntry = it },
            onPauseFolder = { pauseAll(it.entries) },
            onResumeFolder = { resumeAll(it.entries) },
            onDeleteFolder = { pendingDeleteFolder = it },
            onPauseAll = { pauseAll(entries) },
            onResumeAll = { resumeAll(entries) },
        )
    }

    val entryToDelete = pendingDeleteEntry
    if (entryToDelete != null) {
        AlertDialog(
            onDismissRequest = { pendingDeleteEntry = null },
            title = { Text("Delete download?") },
            text = {
                Text(
                    "\"${entryTitle(entryToDelete)}\" " +
                        "(${formatBytes(entryToDelete.bytesDownloaded)}) " +
                        "will be removed from this device."
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        repository.remove(entryToDelete.id)
                        pendingDeleteEntry = null
                    },
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.error,
                    ),
                ) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteEntry = null }) { Text("Cancel") }
            },
        )
    }

    val folderToDelete = pendingDeleteFolder
    if (folderToDelete != null) {
        val count = folderToDelete.entries.size
        val noun = if (folderToDelete.isSeries) {
            if (count == 1) "episode" else "episodes"
        } else {
            if (count == 1) "download" else "downloads"
        }
        AlertDialog(
            onDismissRequest = { pendingDeleteFolder = null },
            title = { Text("Delete folder?") },
            text = {
                Text(
                    "All $count $noun of \"${folderToDelete.title}\" " +
                        "(${formatBytes(folderToDelete.downloadedBytes)}) " +
                        "will be removed from this device."
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (selectedKey == folderToDelete.key) selectedKey = null
                        folderToDelete.entries.forEach { repository.remove(it.id) }
                        pendingDeleteFolder = null
                    },
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.error,
                    ),
                ) { Text("Delete all") }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteFolder = null }) { Text("Cancel") }
            },
        )
    }
}

// ---------------------------------------------------------------------------
// Folder list (top level)
// ---------------------------------------------------------------------------

@Composable
private fun FolderList(
    folders: List<DownloadFolder>,
    entries: List<DownloadEntry>,
    speeds: Map<String, Double>,
    onOpenFolder: (DownloadFolder) -> Unit,
    onPlay: (DownloadEntry) -> Unit,
    onPause: (DownloadEntry) -> Unit,
    onResume: (DownloadEntry) -> Unit,
    onDeleteEntry: (DownloadEntry) -> Unit,
    onPauseFolder: (DownloadFolder) -> Unit,
    onResumeFolder: (DownloadFolder) -> Unit,
    onDeleteFolder: (DownloadFolder) -> Unit,
    onPauseAll: () -> Unit,
    onResumeAll: () -> Unit,
) {
    val totalSpeed = speeds.values.sum()
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "header") {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "Downloads",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f),
                    )
                    if (totalSpeed > 0) {
                        StatusChip(
                            text = formatSpeed(totalSpeed),
                            color = MaterialTheme.colorScheme.primary,
                            icon = Icons.Filled.DownloadIcon,
                        )
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))
                StorageHeader(
                    usedBytes = entries.sumOf { it.bytesDownloaded.coerceAtLeast(0L) },
                    freeBytes = rememberFreeBytes(entries),
                    summary = listSummary(folders, entries),
                )
                if (entries.any { it.isPausable } || entries.any { it.isResumable }) {
                    Spacer(modifier = Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (entries.any { it.isPausable }) {
                            OutlinedButton(onClick = onPauseAll) {
                                Icon(
                                    Icons.Filled.Pause,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Pause all")
                            }
                        }
                        if (entries.any { it.isResumable }) {
                            OutlinedButton(onClick = onResumeAll) {
                                Icon(
                                    Icons.Filled.PlayArrow,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Resume all")
                            }
                        }
                    }
                }
            }
        }

        items(folders, key = { it.key }) { folder ->
            if (!folder.isSeries && folder.entries.size == 1) {
                val entry = folder.entries.first()
                MovieCard(
                    entry = entry,
                    speed = speeds[entry.id] ?: 0.0,
                    onPlay = { onPlay(entry) },
                    onPause = { onPause(entry) },
                    onResume = { onResume(entry) },
                    onDelete = { onDeleteEntry(entry) },
                )
            } else {
                FolderCard(
                    folder = folder,
                    speed = folder.entries.sumOf { speeds[it.id] ?: 0.0 },
                    onOpen = { onOpenFolder(folder) },
                    onPauseAll = { onPauseFolder(folder) },
                    onResumeAll = { onResumeFolder(folder) },
                    onDelete = { onDeleteFolder(folder) },
                )
            }
        }
    }
}

@Composable
private fun StorageHeader(usedBytes: Long, freeBytes: Long?, summary: String) {
    val context = LocalContext.current
    val totalDeviceBytes = remember(freeBytes) {
        runCatching { StatFs(context.filesDir.path).totalBytes }
            .getOrNull()?.takeIf { it > 0 }
    }
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
        ),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)),
                ) {
                    Icon(
                        Icons.Filled.Storage,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(22.dp),
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "${formatBytes(usedBytes)} used by downloads",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = summary,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (freeBytes != null) {
                    Column(horizontalAlignment = Alignment.End) {
                        Text(
                            text = formatBytes(freeBytes),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = "free on device",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            if (freeBytes != null && totalDeviceBytes != null) {
                Spacer(modifier = Modifier.height(12.dp))
                val deviceUsed = (totalDeviceBytes - freeBytes).coerceIn(0L, totalDeviceBytes)
                LinearProgressIndicator(
                    progress = { deviceUsed.toFloat() / totalDeviceBytes.toFloat() },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(RoundedCornerShape(3.dp)),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.surface,
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "${formatBytes(deviceUsed)} of " +
                        "${formatBytes(totalDeviceBytes)} device storage used",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** Free space on the volume holding the downloads, refreshed as entries change. */
@Composable
private fun rememberFreeBytes(entries: List<DownloadEntry>): Long? {
    val context = LocalContext.current
    val totalDownloaded = entries.sumOf { it.bytesDownloaded.coerceAtLeast(0L) }
    return remember(totalDownloaded, entries.size) {
        runCatching { StatFs(context.filesDir.path).availableBytes }
            .getOrNull()?.takeIf { it >= 0 }
    }
}

@Composable
private fun FolderCard(
    folder: DownloadFolder,
    speed: Double,
    onOpen: () -> Unit,
    onPauseAll: () -> Unit,
    onResumeAll: () -> Unit,
    onDelete: () -> Unit,
) {
    Card(onClick = onOpen, modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                PosterImage(
                    url = folder.poster,
                    isSeries = folder.isSeries,
                    width = 64,
                    height = 96,
                )
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = folder.title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = folder.countLabel(),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        StatusChip(
                            text = folder.statusLabel(),
                            color = folder.statusColor(),
                            icon = folder.statusIcon(),
                        )
                        if (speed > 0) {
                            Text(
                                text = formatSpeed(speed) + etaSuffix(folder, speed),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.Medium,
                            )
                        }
                    }
                    val mix = folder.mixLabel()
                    if (mix.isNotBlank()) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = mix,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Icon(
                    Icons.AutoMirrored.Filled.ArrowForward,
                    contentDescription = "Open ${folder.title}",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Spacer(modifier = Modifier.height(12.dp))
            ProgressBar(
                fraction = folder.progressFraction(),
                color = folder.statusColor(),
            )
            Spacer(modifier = Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = folder.sizeLabel(),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = "${(folder.progressFraction() * 100).toInt()}%",
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Medium,
                )
            }

            Spacer(modifier = Modifier.height(8.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
            FolderActions(
                folder = folder,
                onPauseAll = onPauseAll,
                onResumeAll = onResumeAll,
                onDelete = onDelete,
            )
        }
    }
}

@Composable
private fun MovieCard(
    entry: DownloadEntry,
    speed: Double,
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
        Column(modifier = Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                PosterImage(url = entry.poster, isSeries = false, width = 64, height = 96)
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = entry.title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        StatusChip(
                            text = entryStatusLabel(entry),
                            color = entryStatusColor(entry),
                            icon = entryStatusIcon(entry),
                        )
                        if (entry.qualityLabel.isNotBlank()) {
                            QualityChip(entry.qualityLabel)
                        }
                    }
                    if (speed > 0) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = formatSpeed(speed) + etaSuffix(listOf(entry), speed),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }
                if (completed) {
                    IconButton(onClick = onPlay) {
                        Icon(
                            Icons.Filled.PlayArrow,
                            contentDescription = "Play ${entry.title}",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(30.dp),
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
            ProgressBar(
                fraction = (entry.percent / 100f).coerceIn(0f, 1f),
                color = entryStatusColor(entry),
            )
            Spacer(modifier = Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = entrySizeLabel(entry),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = "${entry.percent.toInt()}%",
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Medium,
                )
            }

            Spacer(modifier = Modifier.height(8.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
            Row(
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                EntryActionButtons(
                    entry = entry,
                    onPlay = onPlay,
                    onPause = onPause,
                    onResume = onResume,
                    onDelete = onDelete,
                    showPlay = false,
                )
            }
        }
    }
}

/** Pause all / Resume all / Delete for one folder; only relevant actions show. */
@Composable
private fun FolderActions(
    folder: DownloadFolder,
    onPauseAll: () -> Unit,
    onResumeAll: () -> Unit,
    onDelete: () -> Unit,
) {
    Row(
        horizontalArrangement = Arrangement.End,
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth(),
    ) {
        if (folder.entries.any { it.isPausable }) {
            TextButton(onClick = onPauseAll) {
                Icon(
                    Icons.Filled.Pause,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text("Pause all")
            }
        }
        if (folder.entries.any { it.isResumable }) {
            TextButton(onClick = onResumeAll) {
                Icon(
                    Icons.Filled.PlayArrow,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text("Resume all")
            }
        }
        TextButton(
            onClick = onDelete,
            colors = ButtonDefaults.textButtonColors(
                contentColor = MaterialTheme.colorScheme.error,
            ),
        ) {
            Icon(
                Icons.Filled.Delete,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
            Spacer(modifier = Modifier.width(4.dp))
            Text("Delete folder")
        }
    }
}

// ---------------------------------------------------------------------------
// Folder detail (episode list)
// ---------------------------------------------------------------------------

@Composable
private fun FolderDetail(
    folder: DownloadFolder,
    speeds: Map<String, Double>,
    onBack: () -> Unit,
    onPlay: (DownloadEntry) -> Unit,
    onPause: (DownloadEntry) -> Unit,
    onResume: (DownloadEntry) -> Unit,
    onDeleteEntry: (DownloadEntry) -> Unit,
    onPauseAll: () -> Unit,
    onResumeAll: () -> Unit,
    onDeleteFolder: () -> Unit,
) {
    val folderSpeed = folder.entries.sumOf { speeds[it.id] ?: 0.0 }
    val bySeason = remember(folder.entries) {
        folder.entries.groupBy { it.season }
            .toSortedMap(compareBy<Int?> { it ?: Int.MAX_VALUE })
    }
    val showSeasonHeaders = bySeason.size > 1 || bySeason.keys.firstOrNull() != null

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item(key = "folder-header") {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onBack) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back to downloads",
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = folder.title,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = folder.countLabel(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant,
                    ),
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            PosterImage(
                                url = folder.poster,
                                isSeries = folder.isSeries,
                                width = 52,
                                height = 76,
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    StatusChip(
                                        text = folder.statusLabel(),
                                        color = folder.statusColor(),
                                        icon = folder.statusIcon(),
                                    )
                                    if (folderSpeed > 0) {
                                        Text(
                                            text = formatSpeed(folderSpeed) +
                                                etaSuffix(folder, folderSpeed),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.primary,
                                            fontWeight = FontWeight.Medium,
                                        )
                                    }
                                }
                                val mix = folder.mixLabel()
                                if (mix.isNotBlank()) {
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text(
                                        text = mix,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = folder.sizeLabel(),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Text(
                                text = "${(folder.progressFraction() * 100).toInt()}%",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                        Spacer(modifier = Modifier.height(12.dp))
                        ProgressBar(
                            fraction = folder.progressFraction(),
                            color = folder.statusColor(),
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        FolderActions(
                            folder = folder,
                            onPauseAll = onPauseAll,
                            onResumeAll = onResumeAll,
                            onDelete = onDeleteFolder,
                        )
                    }
                }
            }
        }

        for ((season, episodes) in bySeason) {
            if (showSeasonHeaders) {
                item(key = "season-${season ?: "unknown"}") {
                    Text(
                        text = if (season != null) "Season $season" else "Episodes",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }
            }
            items(episodes, key = { it.id }) { entry ->
                EpisodeRow(
                    entry = entry,
                    speed = speeds[entry.id] ?: 0.0,
                    onPlay = { onPlay(entry) },
                    onPause = { onPause(entry) },
                    onResume = { onResume(entry) },
                    onDelete = { onDeleteEntry(entry) },
                )
            }
        }
    }
}

@Composable
private fun EpisodeRow(
    entry: DownloadEntry,
    speed: Double,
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
        Column(modifier = Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                PosterImage(url = entry.poster, isSeries = true, width = 48, height = 72)
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = episodeLabel(entry),
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        StatusChip(
                            text = entryStatusLabel(entry),
                            color = entryStatusColor(entry),
                            icon = entryStatusIcon(entry),
                        )
                        if (entry.qualityLabel.isNotBlank()) {
                            QualityChip(entry.qualityLabel)
                        }
                    }
                    if (completed) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Tap to play offline",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                EntryActionButtons(
                    entry = entry,
                    onPlay = onPlay,
                    onPause = onPause,
                    onResume = onResume,
                    onDelete = onDelete,
                    showPlay = true,
                )
            }

            Spacer(modifier = Modifier.height(10.dp))
            ProgressBar(
                fraction = (entry.percent / 100f).coerceIn(0f, 1f),
                color = entryStatusColor(entry),
            )
            Spacer(modifier = Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = entrySizeLabel(entry),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                if (speed > 0) {
                    Text(
                        text = formatSpeed(speed) + etaSuffix(listOf(entry), speed),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Medium,
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                }
                Text(
                    text = "${entry.percent.toInt()}%",
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Medium,
                )
            }
        }
    }
}

/**
 * Per-entry actions as labelled text buttons (movie card) or compact icon
 * buttons (episode row, [showPlay] true). Pause for active, Resume for
 * paused, Retry for failed, Delete always.
 */
@Composable
private fun EntryActionButtons(
    entry: DownloadEntry,
    onPlay: () -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onDelete: () -> Unit,
    showPlay: Boolean,
) {
    if (showPlay) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            when (entry.state) {
                Download.STATE_COMPLETED -> IconButton(onClick = onPlay) {
                    Icon(
                        Icons.Filled.PlayArrow,
                        contentDescription = "Play ${episodeLabel(entry)}",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(28.dp),
                    )
                }
                Download.STATE_DOWNLOADING, Download.STATE_QUEUED,
                Download.STATE_RESTARTING -> IconButton(onClick = onPause) {
                    Icon(
                        Icons.Filled.Pause,
                        contentDescription = "Pause ${episodeLabel(entry)}",
                    )
                }
                Download.STATE_STOPPED -> IconButton(onClick = onResume) {
                    Icon(
                        Icons.Filled.PlayArrow,
                        contentDescription = "Resume ${episodeLabel(entry)}",
                    )
                }
                Download.STATE_FAILED -> IconButton(onClick = onResume) {
                    Icon(
                        Icons.Filled.Refresh,
                        contentDescription = "Retry ${episodeLabel(entry)}",
                        tint = MaterialTheme.colorScheme.error,
                    )
                }
                else -> {
                    // REMOVING etc.: no action while it settles.
                }
            }
            IconButton(onClick = onDelete) {
                Icon(
                    Icons.Filled.Delete,
                    contentDescription = "Delete ${episodeLabel(entry)}",
                    tint = MaterialTheme.colorScheme.error,
                )
            }
        }
    } else {
        when (entry.state) {
            Download.STATE_COMPLETED -> TextButton(onClick = onPlay) {
                Icon(
                    Icons.Filled.PlayArrow,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text("Play")
            }
            Download.STATE_DOWNLOADING, Download.STATE_QUEUED,
            Download.STATE_RESTARTING -> TextButton(onClick = onPause) {
                Icon(
                    Icons.Filled.Pause,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text("Pause")
            }
            Download.STATE_STOPPED -> TextButton(onClick = onResume) {
                Icon(
                    Icons.Filled.PlayArrow,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text("Resume")
            }
            Download.STATE_FAILED -> TextButton(onClick = onResume) {
                Icon(
                    Icons.Filled.Refresh,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text("Retry")
            }
            else -> {
                // REMOVING etc.: no action while it settles.
            }
        }
        TextButton(
            onClick = onDelete,
            colors = ButtonDefaults.textButtonColors(
                contentColor = MaterialTheme.colorScheme.error,
            ),
        ) {
            Icon(
                Icons.Filled.Delete,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
            Spacer(modifier = Modifier.width(4.dp))
            Text("Delete")
        }
    }
}

// ---------------------------------------------------------------------------
// Empty state + small shared pieces
// ---------------------------------------------------------------------------

@Composable
private fun EmptyDownloads(freeBytes: Long?) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
    ) {
        Text(
            text = "Downloads",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
        )
        Spacer(modifier = Modifier.height(12.dp))
        StorageHeader(
            usedBytes = 0L,
            freeBytes = freeBytes,
            summary = "Nothing downloaded yet",
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.padding(horizontal = 32.dp),
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(88.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                ) {
                    Icon(
                        Icons.Filled.Folder,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(42.dp),
                    )
                }
                Spacer(modifier = Modifier.height(16.dp))
                Text(
                    text = "No downloads yet",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Downloaded movies and episodes will appear here, " +
                        "grouped into folders you can play offline.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Open a movie or series and tap Download to get started.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun ProgressBar(fraction: Float, color: Color) {
    LinearProgressIndicator(
        progress = { fraction.coerceIn(0f, 1f) },
        modifier = Modifier
            .fillMaxWidth()
            .height(6.dp)
            .clip(RoundedCornerShape(3.dp)),
        color = color,
        trackColor = MaterialTheme.colorScheme.surfaceVariant,
    )
}

@Composable
private fun StatusChip(text: String, color: Color, icon: ImageVector) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(color.copy(alpha = 0.15f))
            .padding(horizontal = 8.dp, vertical = 3.dp),
    ) {
        Icon(
            icon,
            contentDescription = null,
            tint = color,
            modifier = Modifier.size(14.dp),
        )
        Spacer(modifier = Modifier.width(4.dp))
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = color,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
    }
}

@Composable
private fun QualityChip(quality: String) {
    Text(
        text = quality,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        fontWeight = FontWeight.Medium,
        maxLines = 1,
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(horizontal = 8.dp, vertical = 3.dp),
    )
}

/**
 * Poster thumbnail via Coil (already a dependency, cached), with a themed
 * placeholder icon behind it so a missing/offline poster still looks right.
 */
@Composable
private fun PosterImage(url: String, isSeries: Boolean, width: Int, height: Int) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(width = width.dp, height = height.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Icon(
            if (isSeries) Icons.Filled.Tv else Icons.Filled.Movie,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(28.dp),
        )
        if (url.isNotBlank()) {
            AsyncImage(
                model = posterThumbUrl(url),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

/** TMDB posters can be requested smaller; other URLs pass through unchanged. */
private fun posterThumbUrl(url: String): String {
    if (!url.contains("image.tmdb.org")) return url
    return url.replace(Regex("/t/p/(w\\d+|original)/"), "/t/p/w342/")
}

// ---------------------------------------------------------------------------
// Folder model + labels
// ---------------------------------------------------------------------------

private data class SpeedSample(val bytes: Long, val atMs: Long, val bytesPerSecond: Double)

private data class DownloadFolder(
    val key: String,
    val title: String,
    val poster: String,
    val isSeries: Boolean,
    val entries: List<DownloadEntry>,
) {
    val downloadedBytes: Long get() = entries.sumOf { it.bytesDownloaded.coerceAtLeast(0L) }
    val knownTotalBytes: Long
        get() = entries.filter { it.contentLength > 0 }.sumOf { it.contentLength }
    val hasUnknownTotal: Boolean get() = entries.any { it.contentLength <= 0 }
    val completedCount: Int get() = entries.count { it.state == Download.STATE_COMPLETED }
    val downloadingCount: Int
        get() = entries.count {
            it.state == Download.STATE_DOWNLOADING || it.state == Download.STATE_RESTARTING
        }
    val queuedCount: Int get() = entries.count { it.state == Download.STATE_QUEUED }
    val pausedCount: Int get() = entries.count { it.state == Download.STATE_STOPPED }
    val failedCount: Int get() = entries.count { it.state == Download.STATE_FAILED }

    /** Overall 0..1: byte ratio when every total is known, else mean percent. */
    fun progressFraction(): Float {
        if (entries.isEmpty()) return 0f
        if (!hasUnknownTotal && knownTotalBytes > 0) {
            return (downloadedBytes.toFloat() / knownTotalBytes.toFloat()).coerceIn(0f, 1f)
        }
        return (entries.sumOf { it.percent.toDouble() } / (entries.size * 100.0))
            .toFloat().coerceIn(0f, 1f)
    }

    fun countLabel(): String {
        val total = entries.size
        return if (isSeries) {
            val seasons = entries.mapNotNull { it.season }.distinct().sorted()
            val seasonPart = when {
                seasons.size == 1 -> " · Season ${seasons.first()}"
                seasons.size > 1 -> " · ${seasons.size} seasons"
                else -> ""
            }
            "$completedCount of $total episodes downloaded$seasonPart"
        } else {
            "$completedCount of $total downloads completed"
        }
    }

    /** "1.20 GB / 3.50 GB", degrading honestly when some totals are unknown. */
    fun sizeLabel(): String = when {
        knownTotalBytes > 0 && !hasUnknownTotal ->
            "${formatBytes(downloadedBytes)} / ${formatBytes(knownTotalBytes)}"
        knownTotalBytes > 0 ->
            "${formatBytes(downloadedBytes)} downloaded · total partly unknown"
        downloadedBytes > 0 -> "${formatBytes(downloadedBytes)} downloaded"
        else -> "Size unknown yet"
    }

    fun statusLabel(): String = when {
        downloadingCount > 0 -> "Downloading"
        queuedCount > 0 -> "Queued"
        failedCount > 0 && completedCount < entries.size -> "Failed"
        pausedCount > 0 -> "Paused"
        completedCount == entries.size && entries.isNotEmpty() -> "Completed"
        entries.any { it.state == Download.STATE_REMOVING } -> "Removing"
        else -> "Paused"
    }

    /** Per-state breakdown, only when the folder is in a mixed state. */
    fun mixLabel(): String {
        val parts = mutableListOf<String>()
        if (downloadingCount > 0) parts.add("$downloadingCount downloading")
        if (queuedCount > 0) parts.add("$queuedCount queued")
        if (pausedCount > 0) parts.add("$pausedCount paused")
        if (failedCount > 0) parts.add("$failedCount failed")
        if (completedCount > 0) parts.add("$completedCount completed")
        return if (parts.size > 1) parts.joinToString(" · ") else ""
    }
}

private fun buildFolders(entries: List<DownloadEntry>): List<DownloadFolder> {
    val grouped = entries.groupBy { entry ->
        if (entry.contentSlug.isNotBlank()) {
            "slug:${entry.contentSlug}"
        } else {
            "title:${entry.title.lowercase(Locale.US)}|${entry.type.lowercase(Locale.US)}"
        }
    }
    return grouped.map { (key, group) ->
        val sorted = group.sortedWith(
            compareBy<DownloadEntry> { it.season ?: 0 }
                .thenBy { it.episode ?: 0 }
                .thenBy { it.qualityLabel }
        )
        val type = sorted.firstOrNull()?.type?.lowercase(Locale.US).orEmpty()
        DownloadFolder(
            key = key,
            title = sorted.firstOrNull { it.title.isNotBlank() }?.title ?: "Download",
            poster = sorted.firstOrNull { it.poster.isNotBlank() }?.poster ?: "",
            isSeries = sorted.any { it.episode != null } ||
                type !in setOf("", "movie", "movies"),
            entries = sorted,
        )
    }.sortedWith(
        compareBy<DownloadFolder> { folderRank(it) }
            .thenBy { it.title.lowercase(Locale.US) }
    )
}

/** Active folders first, finished ones last. */
private fun folderRank(folder: DownloadFolder): Int = when {
    folder.downloadingCount > 0 -> 0
    folder.queuedCount > 0 -> 1
    folder.failedCount > 0 -> 2
    folder.pausedCount > 0 -> 3
    else -> 4
}

private val DownloadEntry.isPausable: Boolean
    get() = state == Download.STATE_DOWNLOADING ||
        state == Download.STATE_QUEUED ||
        state == Download.STATE_RESTARTING

private val DownloadEntry.isResumable: Boolean
    get() = state == Download.STATE_STOPPED || state == Download.STATE_FAILED

private fun listSummary(folders: List<DownloadFolder>, entries: List<DownloadEntry>): String {
    val folderCount = folders.size
    val downloading = entries.count { it.state == Download.STATE_DOWNLOADING }
    val completed = entries.count { it.state == Download.STATE_COMPLETED }
    val parts = mutableListOf(
        if (folderCount == 1) "1 folder" else "$folderCount folders",
        if (entries.size == 1) "1 download" else "${entries.size} downloads",
    )
    if (downloading > 0) parts.add("$downloading downloading")
    if (completed > 0) parts.add("$completed completed")
    return parts.joinToString(" · ")
}

private fun episodeLabel(entry: DownloadEntry): String = when {
    entry.season != null && entry.episode != null ->
        String.format(Locale.US, "S%02d E%02d", entry.season, entry.episode)
    entry.episode != null -> "Episode ${entry.episode}"
    else -> entry.title
}

private fun entryTitle(entry: DownloadEntry): String =
    if (entry.episode != null) "${entry.title} ${episodeLabel(entry)}" else entry.title

private fun entryStatusLabel(entry: DownloadEntry): String = when (entry.state) {
    Download.STATE_QUEUED -> "Queued"
    Download.STATE_STOPPED -> "Paused"
    Download.STATE_DOWNLOADING -> "Downloading"
    Download.STATE_COMPLETED -> "Downloaded"
    Download.STATE_FAILED -> "Failed"
    Download.STATE_REMOVING -> "Removing"
    Download.STATE_RESTARTING -> "Restarting"
    else -> "Unknown"
}

private fun entrySizeLabel(entry: DownloadEntry): String = when {
    entry.contentLength > 0 ->
        "${formatBytes(entry.bytesDownloaded)} / ${formatBytes(entry.contentLength)}"
    entry.bytesDownloaded > 0 -> "${formatBytes(entry.bytesDownloaded)} downloaded"
    else -> "Size unknown yet"
}

@Composable
private fun entryStatusColor(entry: DownloadEntry): Color = when (entry.state) {
    Download.STATE_DOWNLOADING, Download.STATE_RESTARTING ->
        MaterialTheme.colorScheme.primary
    Download.STATE_COMPLETED -> MaterialTheme.colorScheme.secondary
    Download.STATE_FAILED -> MaterialTheme.colorScheme.error
    else -> MaterialTheme.colorScheme.onSurfaceVariant
}

private fun entryStatusIcon(entry: DownloadEntry): ImageVector = when (entry.state) {
    Download.STATE_COMPLETED -> Icons.Filled.CheckCircle
    Download.STATE_FAILED -> Icons.Filled.Warning
    Download.STATE_STOPPED -> Icons.Filled.Pause
    else -> Icons.Filled.DownloadIcon
}

@Composable
private fun DownloadFolder.statusColor(): Color = when {
    downloadingCount > 0 || queuedCount > 0 -> MaterialTheme.colorScheme.primary
    failedCount > 0 && completedCount < entries.size -> MaterialTheme.colorScheme.error
    completedCount == entries.size && entries.isNotEmpty() ->
        MaterialTheme.colorScheme.secondary
    else -> MaterialTheme.colorScheme.onSurfaceVariant
}

private fun DownloadFolder.statusIcon(): ImageVector = when {
    downloadingCount > 0 || queuedCount > 0 -> Icons.Filled.DownloadIcon
    failedCount > 0 && completedCount < entries.size -> Icons.Filled.Warning
    completedCount == entries.size && entries.isNotEmpty() -> Icons.Filled.CheckCircle
    else -> Icons.Filled.Pause
}

/** " · ~12 min left" when the remaining size is known, else "". */
private fun etaSuffix(entries: List<DownloadEntry>, speedBytesPerSecond: Double): String {
    if (speedBytesPerSecond <= 0) return ""
    val active = entries.filter { it.state == Download.STATE_DOWNLOADING }
    if (active.isEmpty() || active.any { it.contentLength <= 0 }) return ""
    val remaining = active.sumOf {
        (it.contentLength - it.bytesDownloaded).coerceAtLeast(0L)
    }
    if (remaining <= 0) return ""
    val seconds = (remaining / speedBytesPerSecond).toLong()
    val text = when {
        seconds < 60 -> "${seconds.coerceAtLeast(1)} sec"
        seconds < 3600 -> "${(seconds + 59) / 60} min"
        else -> String.format(Locale.US, "%.1f hr", seconds / 3600.0)
    }
    return " · ~$text left"
}

private fun etaSuffix(folder: DownloadFolder, speedBytesPerSecond: Double): String =
    etaSuffix(folder.entries, speedBytesPerSecond)

/** Live speed, e.g. 2.4 MB/s (KB/s when slow). */
private fun formatSpeed(bytesPerSecond: Double): String {
    val mb = bytesPerSecond / (1024.0 * 1024.0)
    return if (mb >= 0.1) {
        String.format(Locale.US, "%.1f MB/s", mb)
    } else {
        String.format(Locale.US, "%.0f KB/s", bytesPerSecond / 1024.0)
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
