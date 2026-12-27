package com.clypzo.app.data.download

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.clypzo.app.ClypzoApplication
import com.clypzo.app.data.local.DownloadStatus
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Prompt Phase 8 direct-file downloader.
 *
 * HLS downloads keep using the existing Media3 offline engine. This
 * foreground service handles direct MP4 files with OkHttp Range resume,
 * pause/cancel/retry intents, Wi-Fi-only checks, progress notification,
 * app-specific external storage, and Room status updates.
 */
class DownloadService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val jobs = ConcurrentHashMap<String, Job>()
    private val http = OkHttpClient()

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        ensureChannel()
        startForeground(NOTIFICATION_ID, notification("Preparing download…", -1))
        val action = intent?.action ?: ACTION_START
        val id = intent?.getStringExtra(EXTRA_ID).orEmpty()
        when (action) {
            ACTION_PAUSE, ACTION_CANCEL -> {
                jobs.remove(id)?.cancel()
                updateStatus(intent, DownloadStatus.PAUSED)
                stopIfIdle()
            }
            ACTION_START, ACTION_RESUME, ACTION_RETRY -> {
                if (id.isNotBlank() && jobs[id]?.isActive != true) {
                    jobs[id] = scope.launch { download(intent!!) }
                }
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private suspend fun download(intent: Intent) {
        val id = intent.getStringExtra(EXTRA_ID).orEmpty()
        val url = intent.getStringExtra(EXTRA_URL).orEmpty()
        val title = intent.getStringExtra(EXTRA_TITLE).orEmpty().ifBlank { "Download" }
        val wifiOnly = intent.getBooleanExtra(EXTRA_WIFI_ONLY, false)
        try {
            if (url.contains(".m3u8", ignoreCase = true)) {
                throw IOException("HLS downloads use the Media3 offline engine")
            }
            if (wifiOnly && !isUnmeteredNetwork()) {
                updateStatus(intent, DownloadStatus.PAUSED)
                notifyProgress("$title paused — waiting for Wi-Fi", -1)
                return
            }
            val dir = File(getExternalFilesDir(null), "downloads").apply { mkdirs() }
            val safeName = title.replace(Regex("[^A-Za-z0-9._ -]"), "_").trim()
                .ifBlank { id }
            val file = File(dir, "$safeName.mp4")
            val existing = if (file.exists()) file.length() else 0L
            val request = Request.Builder().url(url).apply {
                if (existing > 0L) header("Range", "bytes=$existing-")
            }.build()
            http.newCall(request).execute().use { response ->
                if (!response.isSuccessful && response.code != 206) {
                    throw IOException("Download failed (${response.code})")
                }
                val append = existing > 0L && response.code == 206
                val total = if (append) {
                    existing + (response.body?.contentLength() ?: -1L)
                } else {
                    response.body?.contentLength() ?: -1L
                }
                var downloaded = if (append) existing else 0L
                val input = response.body?.byteStream()
                    ?: throw IOException("Empty download response")
                FileOutputStream(file, append).use { output ->
                    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                    while (scope.isActive) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        downloaded += read
                        val percent = if (total > 0L) {
                            (downloaded * 100L / total).toInt().coerceIn(0, 100)
                        } else -1
                        notifyProgress(title, percent)
                        updateStatus(
                            intent,
                            DownloadStatus.DOWNLOADING,
                            percent.toFloat(),
                            downloaded,
                            total,
                            file.absolutePath,
                        )
                    }
                }
            }
            updateStatus(
                intent,
                DownloadStatus.COMPLETED,
                100f,
                file.length(),
                file.length(),
                file.absolutePath,
            )
            notifyProgress("$title downloaded", 100)
        } catch (error: Exception) {
            if (scope.isActive) {
                updateStatus(intent, DownloadStatus.FAILED)
                notifyProgress("$title failed — tap retry in Downloads", -1)
            }
        } finally {
            jobs.remove(id)
            stopIfIdle()
        }
    }

    private fun updateStatus(
        intent: Intent?,
        status: DownloadStatus,
        percent: Float = 0f,
        downloaded: Long = 0L,
        total: Long = -1L,
        localPath: String = "",
    ) {
        intent ?: return
        val repository = (application as? ClypzoApplication)?.container?.mediaRepository ?: return
        scope.launch {
            repository.updateDownloadStatus(
                type = intent.getStringExtra(EXTRA_TYPE).orEmpty(),
                contentId = intent.getStringExtra(EXTRA_CONTENT_ID).orEmpty(),
                season = intent.getIntExtra(EXTRA_SEASON, -1).takeIf { it > 0 },
                episode = intent.getIntExtra(EXTRA_EPISODE, -1).takeIf { it > 0 },
                status = status,
                percent = percent,
                bytesDownloaded = downloaded,
                contentLength = total,
                localPath = localPath,
            )
        }
    }

    private fun isUnmeteredNetwork(): Boolean {
        val manager = getSystemService(ConnectivityManager::class.java) ?: return false
        val network = manager.activeNetwork ?: return false
        val capabilities = manager.getNetworkCapabilities(network) ?: return false
        return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) == null) {
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    "Direct downloads",
                    NotificationManager.IMPORTANCE_LOW,
                )
            )
        }
    }

    private fun notification(text: String, percent: Int): Notification =
        NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("Clypzo downloads")
            .setContentText(text)
            .setOngoing(percent in 0..99)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .apply {
                if (percent >= 0) setProgress(100, percent, false)
                else setProgress(0, 0, true)
            }
            .build()

    private fun notifyProgress(text: String, percent: Int) {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        runCatching { manager.notify(NOTIFICATION_ID, notification(text, percent)) }
    }

    private fun stopIfIdle() {
        if (jobs.isEmpty()) {
            stopForeground(STOP_FOREGROUND_DETACH)
            stopSelf()
        }
    }

    companion object {
        const val ACTION_START = "com.clypzo.app.download.START"
        const val ACTION_PAUSE = "com.clypzo.app.download.PAUSE"
        const val ACTION_RESUME = "com.clypzo.app.download.RESUME"
        const val ACTION_CANCEL = "com.clypzo.app.download.CANCEL"
        const val ACTION_RETRY = "com.clypzo.app.download.RETRY"
        const val EXTRA_ID = "id"
        const val EXTRA_URL = "url"
        const val EXTRA_TITLE = "title"
        const val EXTRA_TYPE = "type"
        const val EXTRA_CONTENT_ID = "contentId"
        const val EXTRA_SEASON = "season"
        const val EXTRA_EPISODE = "episode"
        const val EXTRA_WIFI_ONLY = "wifiOnly"
        private const val CHANNEL_ID = "clypzo_direct_downloads"
        private const val NOTIFICATION_ID = 1002

        fun start(
            context: Context,
            id: String,
            url: String,
            title: String,
            type: String,
            contentId: String,
            season: Int? = null,
            episode: Int? = null,
            wifiOnly: Boolean = false,
        ) {
            val intent = Intent(context, DownloadService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_ID, id)
                putExtra(EXTRA_URL, url)
                putExtra(EXTRA_TITLE, title)
                putExtra(EXTRA_TYPE, type)
                putExtra(EXTRA_CONTENT_ID, contentId)
                putExtra(EXTRA_SEASON, season ?: -1)
                putExtra(EXTRA_EPISODE, episode ?: -1)
                putExtra(EXTRA_WIFI_ONLY, wifiOnly)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }
    }
}
