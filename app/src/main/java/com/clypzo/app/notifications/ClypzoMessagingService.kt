package com.clypzo.app.notifications

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import com.clypzo.app.MainActivity
import com.clypzo.app.R
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage

/**
 * Receives FCM pushes. Background notification messages are shown by
 * the system tray (tap extras = the data payload, parsed in
 * MainActivity); foreground messages and data-only messages land
 * here and are shown by [showNotification] with the same tap target.
 *
 * Inert until a real google-services.json is in the build: with no
 * Firebase project there is no sender, so this service is never
 * invoked.
 */
class ClypzoMessagingService : FirebaseMessagingService() {

    override fun onNewToken(token: String) {
        PushNotifications.registerToken(this, token)
    }

    override fun onMessageReceived(message: RemoteMessage) {
        val data = message.data
        val title = message.notification?.title
            ?: data["title"]
            ?: data["contentTitle"]
            ?: return
        val body = message.notification?.body
            ?: data["body"]
            ?: data["message"]
            ?: ""
        showNotification(title, body, data)
    }

    private fun showNotification(title: String, body: String, data: Map<String, String>) {
        PushNotifications.ensureChannel(this)
        val tapIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            // Same keys parsePushDeepLink reads; strings, like FCM data.
            data["slug"]?.let { putExtra("slug", it) }
            (data["type"] ?: data["contentType"])?.let { putExtra("type", it) }
            data["season"]?.let { putExtra("season", it) }
            (data["episode"] ?: data["episodeNumber"])?.let { putExtra("episode", it) }
            data["title"]?.let { putExtra("title", it) }
        }
        val pendingIntent = PendingIntent.getActivity(
            this,
            // One PendingIntent per title+episode so a newer push does
            // not reuse an older push's extras.
            (data["slug"].orEmpty() + ":" + data["episode"].orEmpty()).hashCode(),
            tapIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(this, PushNotifications.CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()
        val manager =
            getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        // Stable per title+episode: a re-send replaces, not stacks.
        val id = (data["slug"].orEmpty() + ":" + data["episode"].orEmpty())
            .hashCode() and 0x7fffffff
        runCatching { manager.notify(id, notification) }
    }
}
