@file:OptIn(androidx.media3.common.util.UnstableApi::class)

package com.clypzo.app.download

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.media3.exoplayer.offline.Download
import androidx.media3.exoplayer.offline.DownloadManager
import androidx.media3.exoplayer.offline.DownloadService
import androidx.media3.exoplayer.scheduler.Scheduler

/**
 * Foreground service that keeps downloads running while the app is in the
 * background. Declared in the manifest by the app team as:
 * exported=false, foregroundServiceType="dataSync".
 *
 * POST_NOTIFICATIONS permission is requested by the UI team; if the user has
 * not granted it the download still runs, the notification is simply not
 * shown (Android may still surface the foreground-service indicator).
 */
class ClypzoDownloadService : DownloadService(FOREGROUND_NOTIFICATION_ID) {

    override fun onCreate() {
        super.onCreate()
        ensureChannel(this)
    }

    override fun getDownloadManager(): DownloadManager =
        DownloadEngine.downloadManager(this)

    /** No network/charging scheduler in v1: downloads run whenever queued. */
    override fun getScheduler(): Scheduler? = null

    override fun getForegroundNotification(
        downloads: MutableList<Download>,
        notMetRequirements: Int,
    ): Notification {
        ensureChannel(this)
        val active = downloads.filter {
            it.state == Download.STATE_DOWNLOADING || it.state == Download.STATE_QUEUED
        }
        val knownPercents = active
            .map { it.percentDownloaded }
            .filter { !it.isNaN() && it >= 0f }
        val averagePercent = if (knownPercents.isEmpty()) {
            -1
        } else {
            knownPercents.average().toInt().coerceIn(0, 100)
        }

        val title = when {
            active.isEmpty() -> "Clypzo downloads"
            active.size == 1 -> "Downloading 1 item"
            else -> "Downloading ${active.size} items"
        }
        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(title)
            .setContentText(
                if (averagePercent >= 0) "$averagePercent% complete" else "Preparing download…"
            )
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
        if (averagePercent >= 0) {
            builder.setProgress(100, averagePercent, false)
        } else {
            builder.setProgress(0, 0, true)
        }
        return builder.build()
    }

    companion object {
        const val CHANNEL_ID = "clypzo_downloads"
        private const val FOREGROUND_NOTIFICATION_ID = 1001

        fun ensureChannel(context: Context) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
            val manager =
                context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                    ?: return
            if (manager.getNotificationChannel(CHANNEL_ID) != null) return
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Downloads",
                NotificationManager.IMPORTANCE_LOW,
            )
            channel.description = "Offline download progress"
            manager.createNotificationChannel(channel)
        }
    }
}
