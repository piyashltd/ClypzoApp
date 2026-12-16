@file:OptIn(androidx.media3.common.util.UnstableApi::class)

package com.clypzo.app.download

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import androidx.media3.common.MimeTypes
import androidx.media3.exoplayer.offline.Download
import androidx.media3.exoplayer.offline.DownloadManager
import androidx.media3.exoplayer.offline.DownloadRequest
import androidx.media3.exoplayer.offline.Requirements
import androidx.media3.exoplayer.offline.DownloadService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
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
 * All commands go through [DownloadService] intents so the foreground service
 * (and its notification) is started even if it was not running; if starting
 * the service somehow fails we fall back to calling the manager directly.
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
     * in the index) until the manager finishes removing it.
     */
    private val removedIds: MutableSet<String> = mutableSetOf()

    private val _entries = MutableStateFlow<List<DownloadEntry>>(emptyList())

    /** Current downloads, sorted by title, then season, then episode. */
    val entries: StateFlow<List<DownloadEntry>> = _entries.asStateFlow()

    private val listener = object : DownloadManager.Listener {
        override fun onInitialized(downloadManager: DownloadManager) = refresh()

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

    /** Enqueue one movie/episode. Re-enqueueing a completed item is a no-op. */
    fun enqueue(request: DownloadRequestData) {
        val id = DownloadEngine.stableId(request)
        val existingState = try {
            manager.downloadIndex.getDownload(id)?.state
        } catch (e: Exception) {
            null
        }
        synchronized(metadata) {
            metadata[id] = request
            saveMetadataLocked()
        }
        synchronized(removedIds) { removedIds.remove(id) }
        if (existingState == Download.STATE_COMPLETED) {
            refresh()
            return
        }
        // NOTE: variant playlist download includes muxed audio/subtitles;
        // separate-rendition audio (EXT-X-MEDIA) may not be included in v1.
        val uri = request.variantUrl ?: request.m3u8Url
        val downloadRequest = DownloadRequest.Builder(id, Uri.parse(uri))
            .setMimeType(MimeTypes.APPLICATION_M3U8)
            .build()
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
        refresh()
    }

    /** Enqueue a whole season. The manager runs at most 2 in parallel. */
    fun enqueueSeason(requests: List<DownloadRequestData>) {
        requests.forEach { enqueue(it) }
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
     * its stop reason, so it is re-enqueued from its saved metadata instead.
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

    /** Delete a download and its cached data. */
    fun remove(id: String) {
        synchronized(removedIds) { removedIds.add(id) }
        synchronized(metadata) {
            metadata.remove(id)
            saveMetadataLocked()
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
     * The exact URI that was downloaded for [id] (variant playlist if one was
     * chosen). The player uses this for offline playback so the playlist URI
     * matches what is actually in the download cache.
     */
    internal fun downloadedUriFor(id: String): String? {
        val request = synchronized(metadata) { metadata[id] } ?: return null
        return request.variantUrl ?: request.m3u8Url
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
                )
            }
        } catch (e: Exception) {
            // Corrupt prefs must never crash the app; downloads still list
            // from the Media3 index with fallback titles.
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
