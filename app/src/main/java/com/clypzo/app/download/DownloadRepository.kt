@file:OptIn(androidx.media3.common.util.UnstableApi::class)

package com.clypzo.app.download

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import androidx.media3.common.MimeTypes
import androidx.media3.common.StreamKey
import androidx.media3.exoplayer.offline.Download
import androidx.media3.exoplayer.offline.DownloadManager
import androidx.media3.exoplayer.offline.DownloadRequest
import androidx.media3.exoplayer.offline.DownloadService
import androidx.media3.exoplayer.scheduler.Requirements
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

/**
 * Download queue + metadata for the Downloads screen.
 *
 * Media3's [DownloadManager] persists the actual download state (queued /
 * downloading / completed, bytes, percent) in its own database. It does not
 * know our titles/posters, so that metadata is persisted separately here as a
 * JSON map in SharedPreferences (org.json, no extra dependency) and merged
 * with the manager's index into [entries]. That merge is what makes the
 * Downloads screen survive an app restart.
 *
 * Enqueueing first prepares the MASTER playlist via
 * [DownloadEngine.prepareMasterDownload] so the download includes the
 * chosen video quality plus ALL audio/subtitle renditions (stream keys).
 * Preparation is asynchronous and runs one item at a time (a season enqueue
 * must not fire off a master-playlist fetch per episode in parallel); the
 * entry shows as queued meanwhile. A failed preparation is retried once
 * (a transient network error must not silently drop the separate
 * audio/subtitle renditions); only if that also fails is the old
 * variant-playlist download enqueued instead, so downloads never break
 * because of rendition selection.
 *
 * All commands go through [DownloadService] intents so the foreground service
 * (and its notification) is started even if it was not running; if starting
 * the service somehow fails we fall back to calling the manager directly.
 *
 * Enqueueing also fetches any external `.ass` subtitles for the title from
 * the subtitle manifest into `filesDir/subtitles/{downloadId}/` (see
 * [DownloadSubtitles]), on a background scope so a subtitle failure never
 * blocks or breaks the video download. [remove] cancels that fetch and
 * deletes the folder with the download.
 */
class DownloadRepository private constructor(context: Context) {

    private val appContext: Context = context.applicationContext
    private val manager: DownloadManager = DownloadEngine.downloadManager(appContext)
    private val prefs: SharedPreferences =
        appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    /** id -> request metadata, loaded from prefs once, kept in sync on change. */
    private val metadata: MutableMap<String, DownloadRequestData> = loadMetadata()

    /**
     * Ids the user just removed. Removal is asynchronous in Media3, so without
     * this a deleted row would briefly reappear (metadata gone, download still
     * in the index) until the manager finishes removing it. Also stops a
     * still-preparing download from being added after the user deleted it.
     */
    private val removedIds: MutableSet<String> = mutableSetOf()

    // Master-playlist preparation queue: one prepare at a time, in enqueue
    // order. Guarded by prepareLock; callbacks arrive on the main thread.
    private val prepareLock = Any()
    private val prepareQueue = ArrayDeque<Pair<String, DownloadRequestData>>()
    private val preparingIds = mutableSetOf<String>()
    private var activePrepareId: String? = null

    /** Ids whose master preparation already used its one retry. */
    private val retriedPrepareIds = mutableSetOf<String>()

    /** Guards the one-shot recovery of metadata entries never added (below). */
    private var recoveredMissingDownloads = false

    /**
     * Background scope for external-subtitle fetching/deletion. Supervisor
     * so one failed subtitle fetch cannot cancel the others; IO because
     * the work is network + disk and must never block enqueue/remove.
     */
    private val subtitleScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** In-flight subtitle fetch per download id, so remove() can cancel it. */
    private val subtitleJobs = mutableMapOf<String, Job>()

    private val _entries = MutableStateFlow<List<DownloadEntry>>(emptyList())

    /** Current downloads, sorted by title, then season, then episode. */
    val entries: StateFlow<List<DownloadEntry>> = _entries.asStateFlow()

    private val listener = object : DownloadManager.Listener {
        override fun onInitialized(downloadManager: DownloadManager) {
            refresh()
            recoverMissingDownloads()
        }

        override fun onDownloadChanged(
            downloadManager: DownloadManager,
            download: Download,
            finalException: Exception?,
        ) = refresh()

        override fun onDownloadRemoved(downloadManager: DownloadManager, download: Download) {
            synchronized(removedIds) { removedIds.remove(download.request.id) }
            refresh()
        }

        override fun onDownloadsPausedChanged(
            downloadManager: DownloadManager,
            downloadsPaused: Boolean,
        ) = refresh()
    }

    /** Persisted "Wi-Fi only" preference, enforced via Media3 [Requirements]. */
    var wifiOnly: Boolean = prefs.getBoolean(KEY_WIFI_ONLY, false)
        private set

    init {
        manager.addListener(listener)
        applyRequirements()
        refresh()
    }

    /**
     * Set + persist Wi-Fi-only. When on, downloads only run on an unmetered
     * network (Wi-Fi); Media3 pauses them on mobile data and resumes when an
     * unmetered network returns. Applies to the whole queue, not per item.
     */
    fun setWifiOnly(enabled: Boolean) {
        wifiOnly = enabled
        prefs.edit().putBoolean(KEY_WIFI_ONLY, enabled).apply()
        applyRequirements()
        try {
            manager.resumeDownloads()
        } catch (ignored: Exception) {
        }
        refresh()
    }

    private fun applyRequirements() {
        val requirements = Requirements(
            if (wifiOnly) Requirements.NETWORK_UNMETERED else Requirements.NETWORK
        )
        try {
            manager.requirements = requirements
        } catch (ignored: Exception) {
        }
        try {
            DownloadService.sendSetRequirements(
                appContext,
                ClypzoDownloadService::class.java,
                requirements,
                /* foreground = */ false,
            )
        } catch (ignored: Exception) {
            // Service not running yet; manager.requirements above still applies
            // and is picked up when the service starts.
        }
    }

    /**
     * Enqueue one movie/episode. Re-enqueueing a completed item is a no-op
     * (so a legacy variant-only download stays as-is until the user deletes
     * and re-downloads it). Otherwise the master playlist is prepared
     * asynchronously; see the class doc.
     */
    fun enqueue(request: DownloadRequestData) {
        val id = DownloadEngine.stableId(request)
        val existingState = try {
            manager.downloadIndex.getDownload(id)?.state
        } catch (e: Exception) {
            null
        }
        // Preserve rendition metadata learned by an earlier prepare of the
        // same id; the sheet's fresh request does not carry it.
        val merged = synchronized(metadata) {
            val existing = metadata[id]
            val value = request.copy(
                audioLanguages = request.audioLanguages.ifEmpty {
                    existing?.audioLanguages ?: emptyList()
                },
                subtitleLanguages = request.subtitleLanguages.ifEmpty {
                    existing?.subtitleLanguages ?: emptyList()
                },
                downloadedViaMaster = existing?.downloadedViaMaster
                    ?: request.downloadedViaMaster,
                audioChoice = request.audioChoice ?: existing?.audioChoice,
                subtitleChoice = request.subtitleChoice ?: existing?.subtitleChoice,
            )
            metadata[id] = value
            saveMetadataLocked()
            value
        }
        synchronized(removedIds) { removedIds.remove(id) }
        synchronized(prepareLock) { retriedPrepareIds.remove(id) }
        // Bundle external .ass subtitles (manifest) with the download.
        // Fire-and-forget on IO: never blocks enqueue, and a failure only
        // means those subtitle files are missing, not a failed download.
        // Runs even for an already-completed item so re-enqueueing can
        // backfill subtitles for a legacy download; existing files are
        // skipped inside DownloadSubtitles.
        fetchExternalSubtitles(id, merged)
        if (existingState == Download.STATE_COMPLETED) {
            refresh()
            return
        }
        synchronized(prepareLock) {
            if (id !in preparingIds) {
                preparingIds.add(id)
                prepareQueue.addLast(id to merged)
            }
        }
        refresh()
        processNextPrepare()
    }

    /** Enqueue a whole season. Prepares run sequentially, downloads max 2 parallel. */
    fun enqueueSeason(requests: List<DownloadRequestData>) {
        requests.forEach { enqueue(it) }
    }

    /** Stored request metadata for [id] (export uses it), or null. */
    internal fun requestFor(id: String): DownloadRequestData? =
        synchronized(metadata) { metadata[id] }

    /**
     * Resolve each request's fallback variant URL in the background, on a
     * repository-owned scope. This must NOT run in a screen's composition
     * scope: the old flow resolved variants (after awaiting a snackbar)
     * before enqueueing, so leaving the detail page — e.g. tapping
     * Downloads right after selecting several episodes — cancelled the
     * coroutine and nothing was ever enqueued. Now the caller enqueues
     * immediately (entries show as queued) and this only fills in the
     * fallback variant URL in metadata; the master prepare is the normal
     * path and does not need it.
     */
    fun resolveVariantUrlsAsync(requests: List<DownloadRequestData>) {
        val pending = requests.filter { it.variantUrl.isNullOrBlank() }
        if (pending.isEmpty()) return
        subtitleScope.launch {
            for (request in pending) {
                val variant = resolveVariantUrl(request.m3u8Url, request.qualityLabel)
                    ?: continue
                val id = DownloadEngine.stableId(request)
                updateMetadata(id) { current ->
                    if (current.variantUrl.isNullOrBlank()) {
                        current.copy(variantUrl = variant)
                    } else {
                        current
                    }
                }
            }
        }
    }

    /** Variant playlist URL nearest the height in [qualityLabel], or null. */
    private fun resolveVariantUrl(masterUrl: String, qualityLabel: String): String? {
        val wantedHeight = Regex("""^(\d+)p""").find(qualityLabel)
            ?.groupValues?.get(1)?.toIntOrNull() ?: return null
        return try {
            val client = okhttp3.OkHttpClient.Builder()
                .connectTimeout(15, java.util.concurrent.TimeUnit.SECONDS)
                .readTimeout(30, java.util.concurrent.TimeUnit.SECONDS)
                .build()
            val httpRequest = okhttp3.Request.Builder().url(masterUrl)
                .header("User-Agent", CLYPZO_USER_AGENT)
                .build()
            val body = client.newCall(httpRequest).execute().use { response ->
                if (!response.isSuccessful) return null
                response.body?.string() ?: return null
            }
            var best: Pair<Int, String>? = null
            var pendingHeight: Int? = null
            for (rawLine in body.lineSequence()) {
                val line = rawLine.trim()
                if (line.startsWith("#EXT-X-STREAM-INF")) {
                    pendingHeight = Regex("""RESOLUTION=\d+x(\d+)""")
                        .find(line)?.groupValues?.get(1)?.toIntOrNull()
                } else if (line.isNotEmpty() && !line.startsWith("#")) {
                    val height = pendingHeight
                    pendingHeight = null
                    if (height != null) {
                        val resolved = java.net.URI(masterUrl).resolve(line).toString()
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
        } catch (e: Exception) {
            null
        }
    }

    /**
     * Fetch external `.ass` subtitles for [id] in the background (see
     * [DownloadSubtitles.downloadFor]). One fetch per id at a time — a
     * season enqueue or a retry must not stack duplicate fetches. The
     * fetch re-checks that the download still exists before writing, so
     * removing the download mid-fetch leaves no orphan files.
     */
    private fun fetchExternalSubtitles(id: String, request: DownloadRequestData) {
        synchronized(subtitleJobs) {
            if (subtitleJobs[id]?.isActive == true) return
            subtitleJobs[id] = subtitleScope.launch {
                try {
                    DownloadSubtitles.downloadFor(appContext, id, request) {
                        synchronized(metadata) { metadata.containsKey(id) } &&
                            synchronized(removedIds) { id !in removedIds }
                    }
                } catch (ignored: Exception) {
                    // Subtitles are best-effort; the video download and
                    // its state are completely unaffected by a failure.
                } finally {
                    synchronized(subtitleJobs) {
                        // Only clear our own entry; a newer fetch for the
                        // same id (remove + re-enqueue) must stay tracked.
                        if (subtitleJobs[id] === coroutineContext[Job]) {
                            subtitleJobs.remove(id)
                        }
                    }
                }
            }
        }
    }

    /** Start preparing the next queued master playlist, if none is active. */
    private fun processNextPrepare() {
        val next: Pair<String, DownloadRequestData> = synchronized(prepareLock) {
            if (activePrepareId != null) return
            val queued = prepareQueue.removeFirstOrNull() ?: return
            activePrepareId = queued.first
            queued
        }
        val (id, request) = next
        DownloadEngine.prepareMasterDownload(appContext, request, id) { plan ->
            onPrepareFinished(id, request, plan)
        }
    }

    /**
     * A master prepare finished: enqueue the master download (all
     * renditions), retry the preparation once when [plan] is null, or
     * fall back to the variant playlist when the retry also failed.
     * Skipped entirely if the user removed the entry while it was
     * preparing.
     */
    private fun onPrepareFinished(
        id: String,
        request: DownloadRequestData,
        plan: MasterDownloadPlan?,
    ) {
        synchronized(prepareLock) {
            preparingIds.remove(id)
            if (activePrepareId == id) activePrepareId = null
        }
        val stillWanted = synchronized(metadata) { metadata.containsKey(id) } &&
            synchronized(removedIds) { id !in removedIds }
        if (plan == null && stillWanted) {
            // One retry before giving up the separate audio/subtitle
            // renditions: most prepare failures are a transient fetch
            // error. The entry stays "queued" meanwhile; the worst case
            // is one extra prepare timeout before the fallback starts.
            val shouldRetry = synchronized(prepareLock) {
                if (retriedPrepareIds.add(id)) {
                    preparingIds.add(id)
                    prepareQueue.addFirst(id to request)
                    true
                } else {
                    false
                }
            }
            if (shouldRetry) {
                refresh()
                processNextPrepare()
                return
            }
        }
        if (stillWanted) {
            if (plan != null) {
                updateMetadata(id) { current ->
                    current.copy(
                        audioLanguages = plan.audioLanguages,
                        subtitleLanguages = plan.subtitleLanguages,
                        downloadedViaMaster = true,
                    )
                }
                sendAddDownload(plan.downloadRequest)
            } else {
                // Fallback: the exact pre-rendition behaviour. Audio/
                // subtitles muxed into the variant segments are included;
                // separate EXT-X-MEDIA renditions are not. Clear any
                // rendition languages learned earlier so metadata never
                // claims audio/subtitles this download does not contain.
                updateMetadata(id) { current ->
                    current.copy(
                        audioLanguages = emptyList(),
                        subtitleLanguages = emptyList(),
                        downloadedViaMaster = false,
                    )
                }
                // Variant URL may have been resolved into metadata after
                // enqueue (see resolveVariantUrlsAsync); prefer the latest.
                val uri = synchronized(metadata) { metadata[id]?.variantUrl }
                    ?: request.variantUrl ?: request.m3u8Url
                sendAddDownload(
                    DownloadRequest.Builder(id, Uri.parse(uri))
                        .setMimeType(MimeTypes.APPLICATION_M3U8)
                        .build()
                )
            }
        }
        refresh()
        processNextPrepare()
    }

    private fun sendAddDownload(downloadRequest: DownloadRequest) {
        try {
            DownloadService.sendAddDownload(
                appContext,
                ClypzoDownloadService::class.java,
                downloadRequest,
                /* foreground = */ false,
            )
        } catch (e: Exception) {
            try {
                manager.addDownload(downloadRequest)
            } catch (ignored: Exception) {
                // Entry stays visible as queued; user can retry from the UI.
            }
        }
    }

    /** Apply [transform] to the stored metadata for [id], if it still exists. */
    private fun updateMetadata(
        id: String,
        transform: (DownloadRequestData) -> DownloadRequestData,
    ) {
        synchronized(metadata) {
            val current = metadata[id] ?: return
            metadata[id] = transform(current)
            saveMetadataLocked()
        }
    }

    /**
     * Metadata entries with no download in the manager's index were enqueued
     * but never added (app killed while the master playlist was preparing,
     * or the add failed). Re-enqueue them once per process so they do not
     * sit "queued" forever. Entries the user removed have no metadata, so
     * this cannot resurrect a deleted download.
     */
    private fun recoverMissingDownloads() {
        synchronized(this) {
            if (recoveredMissingDownloads) return
            recoveredMissingDownloads = true
        }
        val indexIds = mutableSetOf<String>()
        try {
            val cursor = manager.downloadIndex.getDownloads()
            try {
                while (cursor.moveToNext()) {
                    indexIds.add(cursor.download.request.id)
                }
            } finally {
                cursor.close()
            }
        } catch (e: Exception) {
            return
        }
        val missing = synchronized(metadata) {
            metadata.entries
                .filter { (id, _) -> id !in indexIds }
                .map { it.value }
        }
        val removedCopy = synchronized(removedIds) { HashSet(removedIds) }
        for (request in missing) {
            if (DownloadEngine.stableId(request) !in removedCopy) {
                enqueue(request)
            }
        }
    }

    /** Pause one download (stop reason != NONE). */
    fun pause(id: String) {
        try {
            DownloadService.sendSetStopReason(
                appContext,
                ClypzoDownloadService::class.java,
                id,
                STOP_REASON_USER_PAUSED,
                /* foreground = */ false,
            )
        } catch (e: Exception) {
            try {
                manager.setStopReason(id, STOP_REASON_USER_PAUSED)
            } catch (ignored: Exception) {
            }
        }
        refresh()
    }

    /**
     * Resume a paused download. A FAILED download cannot be resumed by clearing
     * its stop reason, so it is re-enqueued from its saved metadata instead
     * (which re-prepares the master playlist, renditions included).
     */
    fun resume(id: String) {
        val state = try {
            manager.downloadIndex.getDownload(id)?.state
        } catch (e: Exception) {
            null
        }
        if (state == Download.STATE_FAILED) {
            val request = synchronized(metadata) { metadata[id] }
            if (request != null) {
                enqueue(request)
                return
            }
        }
        try {
            DownloadService.sendSetStopReason(
                appContext,
                ClypzoDownloadService::class.java,
                id,
                Download.STOP_REASON_NONE,
                /* foreground = */ false,
            )
        } catch (e: Exception) {
            try {
                manager.setStopReason(id, Download.STOP_REASON_NONE)
            } catch (ignored: Exception) {
            }
        }
        try {
            manager.resumeDownloads()
        } catch (ignored: Exception) {
        }
        refresh()
    }

    /**
     * Delete a download and its cached data, including any external
     * `.ass` subtitles bundled with it (`filesDir/subtitles/{id}/`).
     * Folder delete in the Downloads screen calls this per episode, so
     * deleting a whole series folder cleans up every episode's subtitles.
     */
    fun remove(id: String) {
        synchronized(removedIds) { removedIds.add(id) }
        synchronized(metadata) {
            metadata.remove(id)
            saveMetadataLocked()
        }
        // Cancel an in-flight subtitle fetch, then delete the subtitle
        // folder off the main thread. The fetch also re-checks
        // metadata/removedIds before writing, so it cannot recreate the
        // folder after this deletion if it was already past cancellation.
        synchronized(subtitleJobs) { subtitleJobs.remove(id)?.cancel() }
        subtitleScope.launch {
            // Skip if the same id was already re-enqueued (metadata back,
            // removed flag cleared): its fresh subtitle fetch owns the
            // folder now and this stale deletion must not wipe it.
            val reEnqueued = synchronized(metadata) { metadata.containsKey(id) } &&
                synchronized(removedIds) { id !in removedIds }
            if (!reEnqueued) DownloadSubtitles.deleteFor(appContext, id)
        }
        // If it is still queued for master preparation, drop it from the
        // queue; an already-active prepare is discarded on completion by
        // the metadata/removed check in onPrepareFinished.
        synchronized(prepareLock) {
            prepareQueue.removeAll { it.first == id }
            if (activePrepareId != id) preparingIds.remove(id)
            retriedPrepareIds.remove(id)
        }
        try {
            DownloadService.sendRemoveDownload(
                appContext,
                ClypzoDownloadService::class.java,
                id,
                /* foreground = */ false,
            )
        } catch (e: Exception) {
            try {
                manager.removeDownload(id)
            } catch (ignored: Exception) {
            }
        }
        refresh()
    }

    /**
     * The exact URI that was downloaded for [id]: the master playlist for
     * rendition-aware downloads, the variant playlist for fallback/legacy
     * ones. The player uses this for offline playback so the playlist URI
     * matches what is actually in the download cache. For master downloads
     * the player must ALSO pass [downloadedStreamKeysFor] to the media item,
     * otherwise its track selector may pick a variant/rendition that was
     * not downloaded.
     */
    internal fun downloadedUriFor(id: String): String? {
        // Media3 persisted request is authoritative (exact downloaded URI),
        // metadata is fallback for legacy entries.
        runCatching { manager.downloadIndex.getDownload(id)?.request?.uri?.toString() }
            .getOrNull()?.takeIf { it.isNotBlank() }?.let { return it }
        val request = synchronized(metadata) { metadata[id] } ?: return null
        return if (request.downloadedViaMaster) {
            request.m3u8Url
        } else {
            request.variantUrl ?: request.m3u8Url
        }
    }

    /**
     * Stream keys of the download [id] (chosen video + all audio/subtitle
     * renditions), read back from Media3's persisted download request so
     * they survive app restarts. Empty for fallback/legacy downloads and
     * unknown ids. The player should apply these via
     * `MediaItem.Builder.setStreamKeys(...)` for offline playback.
     */
    internal fun downloadedStreamKeysFor(id: String): List<StreamKey> {
        return try {
            manager.downloadIndex.getDownload(id)?.request?.streamKeys ?: emptyList()
        } catch (e: Exception) {
            emptyList()
        }
    }

    /**
     * Rebuild [entries] from metadata + Media3 state. Called on every manager
     * event; the Downloads screen also polls it once a second while visible
     * because percent/bytes change without a state-change event.
     */
    internal fun refresh() {
        val downloadsById = mutableMapOf<String, Download>()
        try {
            val cursor = manager.downloadIndex.getDownloads()
            try {
                while (cursor.moveToNext()) {
                    val download = cursor.download
                    downloadsById[download.request.id] = download
                }
            } finally {
                cursor.close()
            }
        } catch (e: Exception) {
            // Index not ready yet (manager still initializing); metadata-only
            // entries below still show, and onInitialized will refresh again.
        }
        // Live (non-terminal) downloads carry fresher percent/bytes than the index.
        try {
            for (download in manager.currentDownloads) {
                downloadsById[download.request.id] = download
            }
        } catch (e: Exception) {
        }

        val metadataCopy: Map<String, DownloadRequestData> =
            synchronized(metadata) { HashMap(metadata) }
        val removedCopy: Set<String> = synchronized(removedIds) { HashSet(removedIds) }

        val ids = (metadataCopy.keys + downloadsById.keys) - removedCopy
        val result = ids.map { id ->
            val meta = metadataCopy[id]
            val download = downloadsById[id]
            val state = download?.state ?: Download.STATE_QUEUED
            val rawPercent = download?.percentDownloaded ?: 0f
            val percent = when {
                state == Download.STATE_COMPLETED -> 100f
                rawPercent.isNaN() || rawPercent < 0f -> 0f
                else -> rawPercent.coerceIn(0f, 100f)
            }
            DownloadEntry(
                id = id,
                contentSlug = meta?.contentSlug ?: "",
                title = meta?.title ?: "Download",
                poster = meta?.poster ?: "",
                type = meta?.type ?: "movie",
                season = meta?.season,
                episode = meta?.episode,
                qualityLabel = meta?.qualityLabel ?: "",
                state = state,
                percent = percent,
                bytesDownloaded = (download?.bytesDownloaded ?: 0L).coerceAtLeast(0L),
                contentLength = download?.contentLength ?: -1L,
                audioLanguages = meta?.audioLanguages ?: emptyList(),
                subtitleLanguages = meta?.subtitleLanguages ?: emptyList(),
                subtitleKey = meta?.subtitleKey ?: "",
            )
        }.sortedWith(
            compareBy<DownloadEntry> { it.title.lowercase() }
                .thenBy { it.season ?: 0 }
                .thenBy { it.episode ?: 0 }
                .thenBy { it.qualityLabel }
        )
        _entries.value = result
    }

    // ---- metadata persistence (SharedPreferences JSON map) ----

    private fun loadMetadata(): MutableMap<String, DownloadRequestData> {
        val result = mutableMapOf<String, DownloadRequestData>()
        val raw = prefs.getString(KEY_METADATA, null) ?: return result
        try {
            val root = JSONObject(raw)
            val keys = root.keys()
            while (keys.hasNext()) {
                val id = keys.next()
                val obj = root.optJSONObject(id) ?: continue
                result[id] = DownloadRequestData(
                    contentSlug = obj.optString("contentSlug"),
                    title = obj.optString("title"),
                    poster = obj.optString("poster"),
                    type = obj.optString("type", "movie"),
                    season = if (obj.has("season") && !obj.isNull("season")) obj.optInt("season") else null,
                    episode = if (obj.has("episode") && !obj.isNull("episode")) obj.optInt("episode") else null,
                    m3u8Url = obj.optString("m3u8Url"),
                    qualityLabel = obj.optString("qualityLabel"),
                    variantUrl = if (obj.has("variantUrl") && !obj.isNull("variantUrl")) {
                        obj.optString("variantUrl").ifEmpty { null }
                    } else {
                        null
                    },
                    episodeTitle = obj.optString("episodeTitle"),
                    duration = obj.optString("duration"),
                    audioLanguages = obj.optJSONArray("audioLanguages").toStringList(),
                    subtitleLanguages = obj.optJSONArray("subtitleLanguages").toStringList(),
                    downloadedViaMaster = obj.optBoolean("downloadedViaMaster", false),
                    audioChoice = if (obj.has("audioChoice")) obj.optString("audioChoice") else null,
                    subtitleChoice = if (obj.has("subtitleChoice")) obj.optString("subtitleChoice") else null,
                    subtitleKey = obj.optString("subtitleKey"),
                )
            }
        } catch (e: Exception) {
            // Corrupt prefs must never crash the app; downloads still list
            // from the Media3 index with fallback titles.
        }
        return result
    }

    private fun JSONArray?.toStringList(): List<String> {
        if (this == null) return emptyList()
        val result = mutableListOf<String>()
        for (index in 0 until length()) {
            val value = optString(index)
            if (value.isNotBlank()) result.add(value)
        }
        return result
    }

    /** Caller must hold the lock on [metadata]. */
    private fun saveMetadataLocked() {
        try {
            val root = JSONObject()
            for ((id, request) in metadata) {
                val obj = JSONObject()
                obj.put("contentSlug", request.contentSlug)
                obj.put("title", request.title)
                obj.put("poster", request.poster)
                obj.put("type", request.type)
                if (request.season != null) obj.put("season", request.season)
                if (request.episode != null) obj.put("episode", request.episode)
                obj.put("m3u8Url", request.m3u8Url)
                obj.put("qualityLabel", request.qualityLabel)
                if (request.variantUrl != null) obj.put("variantUrl", request.variantUrl)
                if (request.episodeTitle.isNotBlank()) obj.put("episodeTitle", request.episodeTitle)
                if (request.duration.isNotBlank()) obj.put("duration", request.duration)
                if (request.audioLanguages.isNotEmpty()) {
                    obj.put("audioLanguages", JSONArray(request.audioLanguages))
                }
                if (request.subtitleLanguages.isNotEmpty()) {
                    obj.put("subtitleLanguages", JSONArray(request.subtitleLanguages))
                }
                if (request.downloadedViaMaster) obj.put("downloadedViaMaster", true)
                if (request.audioChoice != null) obj.put("audioChoice", request.audioChoice)
                if (request.subtitleChoice != null) obj.put("subtitleChoice", request.subtitleChoice)
                if (request.subtitleKey.isNotBlank()) obj.put("subtitleKey", request.subtitleKey)
                root.put(id, obj)
            }
            prefs.edit().putString(KEY_METADATA, root.toString()).apply()
        } catch (e: Exception) {
        }
    }

    companion object {
        private const val PREFS_NAME = "clypzo_downloads"
        private const val KEY_METADATA = "metadata_json"
        private const val KEY_WIFI_ONLY = "wifi_only"

        /** Any non-zero stop reason pauses; 1 = paused by the user. */
        private const val STOP_REASON_USER_PAUSED = 1

        @Volatile
        private var instance: DownloadRepository? = null

        fun get(context: Context): DownloadRepository {
            return instance ?: synchronized(this) {
                instance ?: DownloadRepository(context).also { instance = it }
            }
        }
    }
}
