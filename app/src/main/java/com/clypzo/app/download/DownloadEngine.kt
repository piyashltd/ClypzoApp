@file:OptIn(androidx.media3.common.util.UnstableApi::class)

package com.clypzo.app.download

import android.content.Context
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.cache.NoOpCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.exoplayer.offline.DownloadManager
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.Executors

/** User-Agent sent for playlist/segment requests (player, downloads, quality probe). */
internal const val CLYPZO_USER_AGENT = "Clypzo/1.0 (Android)"

/**
 * Process-wide singletons for offline downloads.
 *
 * There must be exactly ONE [SimpleCache] per directory per process (a second
 * instance on the same folder throws), and the [DownloadManager] used by
 * [ClypzoDownloadService], [DownloadRepository] and offline playback in the
 * player must all share that cache — so everything goes through here.
 *
 * NOTE (v1 limit): a downloaded variant playlist includes the audio/subtitles
 * muxed into its segments. If a stream carries audio or subtitles as separate
 * HLS renditions (EXT-X-MEDIA), those separate renditions may NOT be included
 * in the download, so offline playback of such a stream can be silent or lose
 * subtitles. Downloading a master playlist (variantUrl == null) may also pull
 * more than one quality. See README note in this package.
 */
internal object DownloadEngine {

    private var cache: SimpleCache? = null
    private var manager: DownloadManager? = null

    @Synchronized
    fun downloadCache(context: Context): SimpleCache {
        ensure(context)
        return cache!!
    }

    @Synchronized
    fun downloadManager(context: Context): DownloadManager {
        ensure(context)
        return manager!!
    }

    private fun ensure(context: Context) {
        if (manager != null) return
        val appContext = context.applicationContext
        val databaseProvider = StandaloneDatabaseProvider(appContext)
        val downloadDir = File(appContext.filesDir, "downloads")
        if (!downloadDir.exists()) downloadDir.mkdirs()
        val simpleCache = SimpleCache(downloadDir, NoOpCacheEvictor(), databaseProvider)
        cache = simpleCache
        val downloadManager = DownloadManager(
            appContext,
            databaseProvider,
            simpleCache,
            httpDataSourceFactory(),
            Executors.newFixedThreadPool(4),
        )
        downloadManager.maxParallelDownloads = 2
        manager = downloadManager
    }

    /** Shared HTTP factory (cross-protocol redirects on: CDNs often 302 http<->https). */
    fun httpDataSourceFactory(): DefaultHttpDataSource.Factory =
        DefaultHttpDataSource.Factory()
            .setUserAgent(CLYPZO_USER_AGENT)
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(15_000)
            .setReadTimeoutMs(30_000)

    /**
     * Stable download id for one piece of content at one quality, so enqueueing
     * the same episode+quality twice maps to the same Media3 download instead
     * of creating a duplicate.
     */
    fun stableId(request: DownloadRequestData): String {
        val raw = buildString {
            append(request.contentSlug)
            append('|')
            append(request.season?.toString() ?: "")
            append('|')
            append(request.episode?.toString() ?: "")
            append('|')
            append(request.qualityLabel)
        }
        val digest = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { byte -> "%02x".format(byte.toInt() and 0xFF) }.take(32)
    }
}
