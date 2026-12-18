@file:OptIn(androidx.media3.common.util.UnstableApi::class, androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.clypzo.app.download

import com.clypzo.app.ui.AppIcons
import com.clypzo.app.ui.LocalIsTv
import com.clypzo.app.ui.TvContentPaddingH
import com.clypzo.app.ui.tvFocusRing

import android.net.Uri
import android.os.StatFs
import android.provider.DocumentsContract
import android.os.SystemClock
import androidx.activity.compose.BackHandler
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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.media3.exoplayer.offline.Download
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

/**
 * Downloads tab, organised as folders, with a minimal UI: a one-line
 * storage summary, compact folder/movie cards (poster, name, "x of y",
 * thin progress, speed/ETA, icon-only actions) and a plain episode list
 * inside a folder. Tapping a folder opens its episodes in-screen (back
 * button / system back returns here); tapping a completed episode or
 * movie calls [onPlay] and the caller opens the fullscreen player
 * offline. A single movie is shown as its own card.
 *
 * Speed is computed here, in the UI: [DownloadRepository.entries] is
 * polled once a second and each entry's bytesDownloaded delta over
 * elapsed time is smoothed (EMA) into a bytes/second figure. Nothing
 * here needs repository support beyond the existing entries / pause /
 * resume / remove APIs.
 *
 * Note on "x of y": the entry metadata carries no season/episode total
 * for a show, so y is the number of known entries for that series (the
 * episodes the user actually queued), not the show's full episode count.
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
    var pendingDeleteEntry by remember { mutableStateOf<DownloadEntry?>(null) }
    var pendingDeleteFolder by remember { mutableStateOf<DownloadFolder?>(null) }

    // ---- Save to Gallery (MP4 export to a user-picked folder) ----
    val exportScope = rememberCoroutineScope()
    var pendingExport by remember { mutableStateOf<List<DownloadEntry>>(emptyList()) }
    var exportState by remember { mutableStateOf<ExportUiState?>(null) }
    var selectMode by remember { mutableStateOf(false) }
    var selectedIds by remember { mutableStateOf<Set<String>>(emptySet()) }

    BackHandler(enabled = selectMode) {
        selectMode = false
        selectedIds = emptySet()
    }
    BackHandler(enabled = selectedKey != null && !selectMode) { selectedKey = null }


    fun startExport(list: List<DownloadEntry>, treeUri: Uri) {
        if (list.isEmpty()) return
        selectMode = false
        selectedIds = emptySet()
        exportState = ExportUiState(
            title = if (list.size == 1) {
                "Saving ${entryTitle(list.first())}"
            } else {
                "Saving ${list.size} downloads"
            },
            label = "Preparing…",
            fraction = 0f,
            finishedMessage = null,
        )
        exportScope.launch {
            val failures = mutableListOf<String>()
            var saved = 0
            withContext(Dispatchers.IO) {
                for ((index, entry) in list.withIndex()) {
                    try {
                        val parentDocUri = DocumentsContract.buildDocumentUriUsingTree(
                            treeUri,
                            DocumentsContract.getTreeDocumentId(treeUri),
                        )
                        val fileUri = DocumentsContract.createDocument(
                            context.contentResolver,
                            parentDocUri,
                            "video/mp4",
                            ExportEngine.fileNameFor(entry),
                        ) ?: throw java.io.IOException("Could not create the file in that folder.")
                        val stream = context.contentResolver.openOutputStream(fileUri)
                            ?: throw java.io.IOException("Could not open the file for writing.")
                        // Same base name .ass sidecar when a subtitle exists;
                        // it is also embedded into the MP4 as a text track.
                        val subtitleStream = if (
                            ExportEngine.hasSubtitle(context, repository, entry)
                        ) {
                            val subtitleUri = DocumentsContract.createDocument(
                                context.contentResolver,
                                parentDocUri,
                                "text/plain",
                                ExportEngine.subtitleFileNameFor(entry),
                            )
                            subtitleUri?.let {
                                context.contentResolver.openOutputStream(it)
                            }
                        } else {
                            null
                        }
                        stream.use { output ->
                            subtitleStream.use { subtitleOutput ->
                            ExportEngine.export(
                                context, repository, entry, output, subtitleOutput,
                            ) { progress ->
                                val overall = (index + progress.fraction) / list.size
                                exportState = exportState?.copy(
                                    label = if (list.size > 1) {
                                        "${index + 1} of ${list.size} · ${progress.label}"
                                    } else {
                                        progress.label
                                    },
                                    fraction = overall.coerceIn(0f, 1f),
                                )
                            }
                            }
                        }
                        saved++
                    } catch (e: Exception) {
                        failures.add(
                            "${entryTitle(entry)}: ${e.message ?: "export failed"}"
                        )
                    }
                }
            }
            exportState = exportState?.copy(
                label = when {
                    failures.isEmpty() && saved == 1 -> "Saved to your folder as MP4 (subtitle embedded + .ass when available)."
                    failures.isEmpty() -> "Saved $saved files to your folder as MP4."
                    saved > 0 -> "Saved $saved, failed ${failures.size}:\n" +
                        failures.joinToString("\n")
                    else -> "Could not save:\n" + failures.joinToString("\n")
                },
                fraction = 1f,
                finishedMessage = "done",
            )
        }
    }

    val folderPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        val list = pendingExport
        pendingExport = emptyList()
        if (uri != null && list.isNotEmpty()) startExport(list, uri)
    }

    fun requestExport(list: List<DownloadEntry>) {
        val completed = list.filter { it.state == Download.STATE_COMPLETED }
        val exportRunning = exportState != null && exportState?.finishedMessage == null
        if (completed.isEmpty() || exportRunning) return
        pendingExport = completed
        folderPicker.launch(null)
    }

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
            onSaveEntry = { requestExport(listOf(it)) },
            onSaveFolder = { requestExport(it.entries) },
            selectMode = selectMode,
            selectedIds = selectedIds,
            onSelectModeChange = { enabled ->
                selectMode = enabled
                if (!enabled) selectedIds = emptySet()
            },
            onToggleSelected = { entry ->
                selectedIds = if (entry.id in selectedIds) {
                    selectedIds - entry.id
                } else {
                    selectedIds + entry.id
                }
            },
            onSelectAllCompleted = {
                selectedIds = selectedFolder.entries
                    .filter { it.state == Download.STATE_COMPLETED }
                    .map { it.id }.toSet()
            },
            onSaveSelected = {
                requestExport(selectedFolder.entries.filter { it.id in selectedIds })
            },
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
            onSaveEntry = { requestExport(listOf(it)) },
            onSaveFolder = { requestExport(it.entries) },
        )
    }

    val currentExport = exportState
    if (currentExport != null) {
        AlertDialog(
            onDismissRequest = {
                if (currentExport.finishedMessage != null) exportState = null
            },
            title = { Text(currentExport.title) },
            text = {
                Column {
                    Text(currentExport.label)
                    Spacer(modifier = Modifier.height(12.dp))
                    ProgressBar(
                        fraction = currentExport.fraction,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        "${(currentExport.fraction * 100).toInt()}%",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = {
                if (currentExport.finishedMessage != null) {
                    TextButton(
                        onClick = { exportState = null },
                        modifier = Modifier.tvFocusRing(
                            cornerRadius = 28.dp,
                            focusedScale = 1.06f,
                        ),
                    ) { Text("OK") }
                }
            },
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
                    modifier = Modifier.tvFocusRing(
                        cornerRadius = 28.dp,
                        focusedScale = 1.06f,
                    ),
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
                TextButton(
                    onClick = { pendingDeleteEntry = null },
                    modifier = Modifier.tvFocusRing(
                        cornerRadius = 28.dp,
                        focusedScale = 1.06f,
                    ),
                ) { Text("Cancel") }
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
                    modifier = Modifier.tvFocusRing(
                        cornerRadius = 28.dp,
                        focusedScale = 1.06f,
                    ),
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
                TextButton(
                    onClick = { pendingDeleteFolder = null },
                    modifier = Modifier.tvFocusRing(
                        cornerRadius = 28.dp,
                        focusedScale = 1.06f,
                    ),
                ) { Text("Cancel") }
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
    onSaveEntry: (DownloadEntry) -> Unit,
    onSaveFolder: (DownloadFolder) -> Unit,
) {
    val isTv = LocalIsTv.current
    val totalSpeed = speeds.values.sum()
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            horizontal = if (isTv) TvContentPaddingH else 16.dp,
            vertical = if (isTv) 24.dp else 12.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(if (isTv) 14.dp else 10.dp),
    ) {
        item(key = "header") {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "Downloads",
                        style = if (isTv) {
                            MaterialTheme.typography.headlineMedium
                        } else {
                            MaterialTheme.typography.headlineSmall
                        },
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f),
                    )
                    if (totalSpeed > 0) {
                        Text(
                            text = formatSpeed(totalSpeed),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                    // Compact pause all / resume all: icon-only, shown
                    // only when there is something to pause/resume.
                    if (entries.any { it.isPausable }) {
                        SmallIconButton(
                            icon = AppIcons.Pause,
                            contentDescription = "Pause all downloads",
                            onClick = onPauseAll,
                        )
                    }
                    if (entries.any { it.isResumable }) {
                        SmallIconButton(
                            icon = AppIcons.PlayArrow,
                            contentDescription = "Resume all downloads",
                            onClick = onResumeAll,
                        )
                    }
                }
                Spacer(modifier = Modifier.height(4.dp))
                StorageLine(
                    usedBytes = entries.sumOf { it.bytesDownloaded.coerceAtLeast(0L) },
                    freeBytes = rememberFreeBytes(entries),
                )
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
                    onSave = { onSaveEntry(entry) },
                )
            } else {
                FolderCard(
                    folder = folder,
                    speed = folder.entries.sumOf { speeds[it.id] ?: 0.0 },
                    onOpen = { onOpenFolder(folder) },
                    onPauseAll = { onPauseFolder(folder) },
                    onResumeAll = { onResumeFolder(folder) },
                    onDelete = { onDeleteFolder(folder) },
                    onSave = { onSaveFolder(folder) },
                )
            }
        }
    }
}

/**
 * Compact one-line storage summary: "1.24 GB used · 18.50 GB free",
 * with a thin device-storage bar under the line when the device total
 * is known.
 */
@Composable
private fun StorageLine(usedBytes: Long, freeBytes: Long?) {
    val context = LocalContext.current
    val totalDeviceBytes = remember(freeBytes) {
        runCatching { StatFs(context.filesDir.path).totalBytes }
            .getOrNull()?.takeIf { it > 0 }
    }
    Column {
        Text(
            text = buildString {
                append(formatBytes(usedBytes))
                append(" used by downloads")
                if (freeBytes != null) {
                    append(" · ")
                    append(formatBytes(freeBytes))
                    append(" free")
                }
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (freeBytes != null && totalDeviceBytes != null) {
            Spacer(modifier = Modifier.height(6.dp))
            val deviceUsed = (totalDeviceBytes - freeBytes).coerceIn(0L, totalDeviceBytes)
            LinearProgressIndicator(
                progress = { deviceUsed.toFloat() / totalDeviceBytes.toFloat() },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(3.dp)
                    .clip(RoundedCornerShape(2.dp)),
                color = MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.surfaceVariant,
            )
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

/**
 * Minimal folder card: poster, name, "x of y", one status/size/speed
 * line, thin progress, icon-only pause/resume/delete. Tap opens the
 * episode list.
 */
@Composable
private fun FolderCard(
    folder: DownloadFolder,
    speed: Double,
    onOpen: () -> Unit,
    onPauseAll: () -> Unit,
    onResumeAll: () -> Unit,
    onDelete: () -> Unit,
    onSave: () -> Unit,
) {
    val isTv = LocalIsTv.current
    Card(
        onClick = onOpen,
        // Flat card: no corner shadow/elevation in any state.
        elevation = CardDefaults.cardElevation(
            defaultElevation = 0.dp,
            pressedElevation = 0.dp,
            focusedElevation = 0.dp,
            hoveredElevation = 0.dp,
        ),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier
            .fillMaxWidth()
            .tvFocusRing(cornerRadius = 14.dp, focusedScale = 1.015f),
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                PosterImage(
                    url = folder.poster,
                    isSeries = folder.isSeries,
                    width = if (isTv) 64 else 48,
                    height = if (isTv) 96 else 72,
                )
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = folder.title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = folder.countLabel(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = folder.statusLine(speed),
                        style = MaterialTheme.typography.bodySmall,
                        color = folder.statusColor(),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                FolderActionIcons(
                    folder = folder,
                    onPauseAll = onPauseAll,
                    onResumeAll = onResumeAll,
                    onDelete = onDelete,
                    onSave = onSave,
                )
            }
            Spacer(modifier = Modifier.height(10.dp))
            ProgressBar(
                fraction = folder.progressFraction(),
                color = folder.statusColor(),
            )
        }
    }
}

/** Minimal single-movie card, same shape as [FolderCard]. */
@Composable
private fun MovieCard(
    entry: DownloadEntry,
    speed: Double,
    onPlay: () -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onDelete: () -> Unit,
    onSave: () -> Unit,
) {
    val isTv = LocalIsTv.current
    val completed = entry.state == Download.STATE_COMPLETED
    Card(
        // Flat card: no corner shadow/elevation in any state.
        elevation = CardDefaults.cardElevation(
            defaultElevation = 0.dp,
            pressedElevation = 0.dp,
            focusedElevation = 0.dp,
            hoveredElevation = 0.dp,
        ),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier
            .fillMaxWidth()
            .tvFocusRing(cornerRadius = 14.dp, focusedScale = 1.015f)
            .then(if (completed) Modifier.clickable { onPlay() } else Modifier)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                PosterImage(
                    url = entry.poster,
                    isSeries = false,
                    width = if (isTv) 64 else 48,
                    height = if (isTv) 96 else 72,
                )
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = entry.title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = listOf("Movie", entry.qualityLabel)
                            .filter { it.isNotBlank() }
                            .joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = entry.statusLine(speed),
                        style = MaterialTheme.typography.bodySmall,
                        color = entryStatusColor(entry),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                EntryActionIcons(
                    entry = entry,
                    onPlay = onPlay,
                    onPause = onPause,
                    onResume = onResume,
                    onDelete = onDelete,
                    onSave = onSave,
                )
            }
            Spacer(modifier = Modifier.height(10.dp))
            ProgressBar(
                fraction = (entry.percent / 100f).coerceIn(0f, 1f),
                color = entryStatusColor(entry),
            )
        }
    }
}

/** Pause all / resume all icons plus a ⋮ menu (Save to Gallery, Delete). */
@Composable
private fun FolderActionIcons(
    folder: DownloadFolder,
    onPauseAll: () -> Unit,
    onResumeAll: () -> Unit,
    onDelete: () -> Unit,
    onSave: () -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (folder.entries.any { it.isPausable }) {
            SmallIconButton(
                icon = AppIcons.Pause,
                contentDescription = "Pause all in ${folder.title}",
                onClick = onPauseAll,
            )
        }
        if (folder.entries.any { it.isResumable }) {
            SmallIconButton(
                icon = AppIcons.PlayArrow,
                contentDescription = "Resume all in ${folder.title}",
                onClick = onResumeAll,
            )
        }
        var menuOpen by remember { mutableStateOf(false) }
        Box {
            SmallIconButton(
                icon = AppIcons.MoreVert,
                contentDescription = "More options for ${folder.title}",
                onClick = { menuOpen = true },
            )
            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                DropdownMenuItem(
                    text = { Text("Save to Gallery") },
                    enabled = folder.completedCount > 0,
                    onClick = {
                        menuOpen = false
                        onSave()
                    },
                )
                DropdownMenuItem(
                    text = { Text("Delete folder") },
                    onClick = {
                        menuOpen = false
                        onDelete()
                    },
                )
            }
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
    onSaveEntry: (DownloadEntry) -> Unit,
    onSaveFolder: (DownloadFolder) -> Unit,
    selectMode: Boolean,
    selectedIds: Set<String>,
    onSelectModeChange: (Boolean) -> Unit,
    onToggleSelected: (DownloadEntry) -> Unit,
    onSelectAllCompleted: () -> Unit,
    onSaveSelected: () -> Unit,
) {
    val isTv = LocalIsTv.current
    val folderSpeed = folder.entries.sumOf { speeds[it.id] ?: 0.0 }
    val bySeason = remember(folder.entries) {
        folder.entries.groupBy { it.season }
            .toSortedMap(compareBy<Int?> { it ?: Int.MAX_VALUE })
    }
    val showSeasonHeaders = bySeason.size > 1 || bySeason.keys.firstOrNull() != null

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            horizontal = if (isTv) TvContentPaddingH else 16.dp,
            vertical = if (isTv) 24.dp else 12.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        item(key = "folder-header") {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SmallIconButton(
                        icon = AppIcons.ArrowBack,
                        contentDescription = "Back to downloads",
                        onClick = onBack,
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    PosterImage(
                        url = folder.poster,
                        isSeries = folder.isSeries,
                        width = if (isTv) 52 else 40,
                        height = if (isTv) 78 else 60,
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = folder.title,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = folder.countLabel(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = folder.statusLine(folderSpeed),
                            style = MaterialTheme.typography.bodySmall,
                            color = folder.statusColor(),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    FolderActionIcons(
                        folder = folder,
                        onPauseAll = onPauseAll,
                        onResumeAll = onResumeAll,
                        onDelete = onDeleteFolder,
                        onSave = { onSaveFolder(folder) },
                    )
                }
                Spacer(modifier = Modifier.height(10.dp))
                ProgressBar(
                    fraction = folder.progressFraction(),
                    color = folder.statusColor(),
                )
                Spacer(modifier = Modifier.height(10.dp))
                if (folder.completedCount > 0) {
                    if (!selectMode) {
                        TextButton(
                            onClick = { onSelectModeChange(true) },
                            modifier = Modifier.tvFocusRing(
                                cornerRadius = 28.dp,
                                focusedScale = 1.04f,
                            ),
                        ) { Text("Select to save to Gallery") }
                    } else {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "${selectedIds.size} selected",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(onClick = onSelectAllCompleted) {
                                Text("Select all")
                            }
                            TextButton(onClick = { onSelectModeChange(false) }) {
                                Text("Cancel")
                            }
                        }
                        Button(
                            onClick = onSaveSelected,
                            enabled = selectedIds.isNotEmpty(),
                            modifier = Modifier
                                .fillMaxWidth()
                                .tvFocusRing(cornerRadius = 28.dp, focusedScale = 1.02f),
                        ) {
                            Text("Save Selected (${selectedIds.size}) to Gallery")
                        }
                    }
                }
                Spacer(modifier = Modifier.height(6.dp))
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
                        modifier = Modifier.padding(top = 10.dp, bottom = 2.dp),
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
                    onSave = { onSaveEntry(entry) },
                )
            }
        }
    }
}

/**
 * Minimal episode row: label, one status/size/speed line, thin progress
 * while not completed, icon-only actions. Tap plays when completed.
 */
@Composable
private fun EpisodeRow(
    entry: DownloadEntry,
    speed: Double,
    onPlay: () -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onDelete: () -> Unit,
    onSave: () -> Unit,
    selectMode: Boolean = false,
    selected: Boolean = false,
    onToggleSelected: () -> Unit = {},
) {
    val isTv = LocalIsTv.current
    val completed = entry.state == Download.STATE_COMPLETED
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .tvFocusRing(cornerRadius = 12.dp, focusedScale = 1.01f)
            .then(
                when {
                    selectMode && completed ->
                        Modifier.clickable { onToggleSelected() }
                    completed && !selectMode -> Modifier.clickable { onPlay() }
                    else -> Modifier
                }
            )
            .padding(
                horizontal = if (isTv) 12.dp else 0.dp,
                vertical = if (isTv) 12.dp else 8.dp,
            ),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (selectMode) {
                SelectTick(selected = selected, enabled = completed)
                Spacer(modifier = Modifier.width(12.dp))
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = episodeLabel(entry),
                    style = if (isTv) {
                        MaterialTheme.typography.titleMedium
                    } else {
                        MaterialTheme.typography.bodyLarge
                    },
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = listOf(
                        entry.statusLine(speed),
                        entry.qualityLabel,
                    ).filter { it.isNotBlank() }.joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = entryStatusColor(entry),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (!selectMode) {
                EntryActionIcons(
                    entry = entry,
                    onPlay = onPlay,
                    onPause = onPause,
                    onResume = onResume,
                    onDelete = onDelete,
                    onSave = onSave,
                )
            }
        }
        if (!completed) {
            Spacer(modifier = Modifier.height(8.dp))
            ProgressBar(
                fraction = (entry.percent / 100f).coerceIn(0f, 1f),
                color = entryStatusColor(entry),
            )
        }
        Spacer(modifier = Modifier.height(8.dp))
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    }
}

/**
 * Per-entry actions: play/pause/resume/retry icon plus a ⋮ menu with
 * Save to Gallery (completed only) and Delete.
 */
@Composable
private fun EntryActionIcons(
    entry: DownloadEntry,
    onPlay: () -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onDelete: () -> Unit,
    onSave: () -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        when (entry.state) {
            Download.STATE_COMPLETED -> SmallIconButton(
                icon = AppIcons.PlayArrow,
                contentDescription = "Play ${entryTitle(entry)}",
                tint = MaterialTheme.colorScheme.primary,
                onClick = onPlay,
            )
            Download.STATE_DOWNLOADING, Download.STATE_QUEUED,
            Download.STATE_RESTARTING -> SmallIconButton(
                icon = AppIcons.Pause,
                contentDescription = "Pause ${entryTitle(entry)}",
                onClick = onPause,
            )
            Download.STATE_STOPPED -> SmallIconButton(
                icon = AppIcons.PlayArrow,
                contentDescription = "Resume ${entryTitle(entry)}",
                onClick = onResume,
            )
            Download.STATE_FAILED -> SmallIconButton(
                icon = AppIcons.Refresh,
                contentDescription = "Retry ${entryTitle(entry)}",
                tint = MaterialTheme.colorScheme.error,
                onClick = onResume,
            )
            else -> {
                // REMOVING etc.: no action while it settles.
            }
        }
        var menuOpen by remember { mutableStateOf(false) }
        Box {
            SmallIconButton(
                icon = AppIcons.MoreVert,
                contentDescription = "More options for ${entryTitle(entry)}",
                onClick = { menuOpen = true },
            )
            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                DropdownMenuItem(
                    text = { Text("Save to Gallery") },
                    enabled = entry.state == Download.STATE_COMPLETED,
                    onClick = {
                        menuOpen = false
                        onSave()
                    },
                )
                DropdownMenuItem(
                    text = { Text("Delete") },
                    onClick = {
                        menuOpen = false
                        onDelete()
                    },
                )
            }
        }
    }
}

/** Round tick for select-to-save mode. */
@Composable
private fun SelectTick(selected: Boolean, enabled: Boolean) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(26.dp)
            .clip(CircleShape)
            .background(
                when {
                    selected -> MaterialTheme.colorScheme.primary
                    enabled -> MaterialTheme.colorScheme.surfaceVariant
                    else -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
                }
            ),
    ) {
        if (selected) {
            Icon(
                AppIcons.Check,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.size(16.dp),
            )
        }
    }
}

/** Compact 36dp icon button (the only button style on this screen). */
@Composable
private fun SmallIconButton(
    icon: ImageVector,
    contentDescription: String,
    tint: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    onClick: () -> Unit,
) {
    val isTv = LocalIsTv.current
    IconButton(
        onClick = onClick,
        modifier = Modifier
            .size(if (isTv) 44.dp else 36.dp)
            .tvFocusRing(cornerRadius = 28.dp, focusedScale = 1.1f),
    ) {
        Icon(
            icon,
            contentDescription = contentDescription,
            tint = tint,
            modifier = Modifier.size(if (isTv) 24.dp else 20.dp),
        )
    }
}

// ---------------------------------------------------------------------------
// Empty state + small shared pieces
// ---------------------------------------------------------------------------

@Composable
private fun EmptyDownloads(freeBytes: Long?) {
    val isTv = LocalIsTv.current
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        Text(
            text = "Downloads",
            style = if (isTv) {
                MaterialTheme.typography.headlineMedium
            } else {
                MaterialTheme.typography.headlineSmall
            },
            fontWeight = FontWeight.Bold,
        )
        Spacer(modifier = Modifier.height(4.dp))
        StorageLine(usedBytes = 0L, freeBytes = freeBytes)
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
                        .size(72.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                ) {
                    Icon(
                        AppIcons.Folder,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(36.dp),
                    )
                }
                Spacer(modifier = Modifier.height(14.dp))
                Text(
                    text = "No downloads yet",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Open a movie or series and tap Download. " +
                        "Downloads appear here and play offline.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** Thin (3dp) progress bar used everywhere on this screen. */
@Composable
private fun ProgressBar(fraction: Float, color: Color) {
    LinearProgressIndicator(
        progress = { fraction.coerceIn(0f, 1f) },
        modifier = Modifier
            .fillMaxWidth()
            .height(3.dp)
            .clip(RoundedCornerShape(2.dp)),
        color = color,
        trackColor = MaterialTheme.colorScheme.surfaceVariant,
    )
}

/**
 * Local shimmer placeholder (no dependency on shared UI components):
 * a surface-variant box with a highlight sweeping across it. Used for
 * the quality-picker loading cards and behind posters while they load,
 * instead of spinners.
 */
@Composable
internal fun DownloadShimmerBox(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 12.dp,
) {
    val transition = rememberInfiniteTransition(label = "download-shimmer")
    val progress by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1_200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "download-shimmer-progress",
    )
    var widthPx by remember { mutableIntStateOf(0) }
    val base = MaterialTheme.colorScheme.surfaceVariant
    val highlight = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.18f)
    val brush = if (widthPx > 0) {
        val sweepX = -widthPx + 2f * widthPx * progress
        Brush.linearGradient(
            colors = listOf(base, highlight, base),
            start = Offset(sweepX, 0f),
            end = Offset(sweepX + widthPx, 0f),
        )
    } else {
        Brush.linearGradient(colors = listOf(base, base))
    }
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(cornerRadius))
            .background(brush)
            .onSizeChanged { widthPx = it.width },
    )
}

/**
 * Poster thumbnail via Coil (already a dependency, cached), with a
 * shimmer placeholder behind it while it loads and a themed icon for a
 * missing/offline poster.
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
        if (url.isNotBlank()) {
            DownloadShimmerBox(
                modifier = Modifier.fillMaxSize(),
                cornerRadius = 10.dp,
            )
        }
        Icon(
            if (isSeries) AppIcons.Tv else AppIcons.Movie,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(24.dp),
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

private data class ExportUiState(
    val title: String,
    val label: String,
    val fraction: Float,
    /** Non-null once finished; dialog can then be dismissed. */
    val finishedMessage: String?,
)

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

    /** "3 of 10 episodes · Season 1" / "1 of 2 downloads". */
    fun countLabel(): String {
        val total = entries.size
        return if (isSeries) {
            val seasons = entries.mapNotNull { it.season }.distinct().sorted()
            val seasonPart = when {
                seasons.size == 1 -> " · Season ${seasons.first()}"
                seasons.size > 1 -> " · ${seasons.size} seasons"
                else -> ""
            }
            "$completedCount of $total episodes$seasonPart"
        } else {
            "$completedCount of $total downloads"
        }
    }

    /** "1.20 GB / 3.50 GB", degrading honestly when some totals are unknown. */
    fun sizeLabel(): String = when {
        knownTotalBytes > 0 && !hasUnknownTotal ->
            "${formatBytes(downloadedBytes)} / ${formatBytes(knownTotalBytes)}"
        knownTotalBytes > 0 ->
            "${formatBytes(downloadedBytes)} downloaded"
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

    /**
     * One-line status for the minimal card, e.g.
     * "Downloading · 34% · 1.20 GB / 3.50 GB · 2.4 MB/s · ~3 min left"
     * or "Completed · 3.50 GB".
     */
    fun statusLine(speed: Double): String {
        val parts = mutableListOf(statusLabel())
        if (completedCount < entries.size) {
            parts.add("${(progressFraction() * 100).toInt()}%")
        }
        parts.add(sizeLabel())
        if (speed > 0) {
            parts.add(formatSpeed(speed) + etaSuffix(entries, speed))
        }
        return parts.joinToString(" · ")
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

/**
 * One-line status for a movie card / episode row, e.g.
 * "Downloading · 34% · 400 MB / 1.20 GB · 2.4 MB/s · ~3 min left"
 * or "Downloaded · 1.20 GB".
 */
private fun DownloadEntry.statusLine(speed: Double): String {
    val parts = mutableListOf(entryStatusLabel(this))
    if (state != Download.STATE_COMPLETED) {
        parts.add("${percent.toInt()}%")
    }
    parts.add(entrySizeLabel(this))
    if (speed > 0) {
        parts.add(formatSpeed(speed) + etaSuffix(listOf(this), speed))
    }
    return parts.joinToString(" · ")
}

@Composable
private fun entryStatusColor(entry: DownloadEntry): Color = when (entry.state) {
    Download.STATE_DOWNLOADING, Download.STATE_RESTARTING ->
        MaterialTheme.colorScheme.primary
    Download.STATE_COMPLETED -> MaterialTheme.colorScheme.secondary
    Download.STATE_FAILED -> MaterialTheme.colorScheme.error
    else -> MaterialTheme.colorScheme.onSurfaceVariant
}

@Composable
private fun DownloadFolder.statusColor(): Color = when {
    downloadingCount > 0 || queuedCount > 0 -> MaterialTheme.colorScheme.primary
    failedCount > 0 && completedCount < entries.size -> MaterialTheme.colorScheme.error
    completedCount == entries.size && entries.isNotEmpty() ->
        MaterialTheme.colorScheme.secondary
    else -> MaterialTheme.colorScheme.onSurfaceVariant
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
