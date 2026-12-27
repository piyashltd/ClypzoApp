package com.clypzo.app.notifications

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import com.google.firebase.FirebaseApp
import com.google.firebase.messaging.FirebaseMessaging
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import org.json.JSONObject

/**
 * Firebase Cloud Messaging scaffold.
 *
 * The app builds and runs WITHOUT `app/google-services.json`: the
 * google-services Gradle plugin is only applied when that file exists
 * (see app/build.gradle.kts), and every entry point here first checks
 * [isFirebaseConfigured]. Until Md. creates the Firebase project and
 * commits the real `google-services.json` (see FIREBASE_SETUP.md),
 * nothing in this file does anything — no permission prompt, no token
 * fetch, no crash. Once the file is in, the next build activates all
 * of it with no further code change.
 *
 * Token contract with the backend (assumed; align the backend slice
 * to this or change [TOKEN_URL]/the body keys here):
 *   POST /api/v1/notifications/fcm/register
 *   { "token": "...", "deviceId": "...", "platform": "android" }
 * `deviceId` is the same anonymous id the app ping already sends
 * (`clypzo_app` prefs / `device_id`), so the backend can join a token
 * to the phone-or-TV ping record. Registration is best-effort: the
 * token is stored first and re-sent on every launch until the backend
 * answers 2xx, so it also works while the endpoint is not live yet.
 *
 * Notification payload the backend should send (FCM data values are
 * always strings):
 *   notification: { title, body }
 *   data: { slug, type, season, episode }
 * `type` is the catalog type (movies | series | anime | drama),
 * `season`/`episode` only for episode pushes. Tapping opens that
 * title's watch page and plays the named episode (the movie itself
 * for movies); a slug-only series push just opens the watch page.
 */
object PushNotifications {

    const val CHANNEL_ID = "new_releases"
    private const val CHANNEL_NAME = "New episodes & movies"

    private const val TOKEN_URL =
        "https://api-backend1.up.railway.app/api/v1/notifications/fcm/register"
    private const val PREFS = "clypzo_app"
    private const val KEY_DEVICE_ID = "device_id"
    private const val KEY_FCM_TOKEN = "fcm_token"
    private const val KEY_FCM_REGISTERED_TOKEN = "fcm_registered_token"
    private const val KEY_PERMISSION_ASKED = "notification_permission_asked"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /**
     * True only when a real google-services.json was baked into this
     * build (FirebaseInitProvider auto-initialised the default app).
     * Without it FirebaseApp has no options and must not be touched:
     * `FirebaseMessaging.getInstance()` would throw.
     */
    fun isFirebaseConfigured(context: Context): Boolean =
        runCatching {
            FirebaseApp.getApps(context).isNotEmpty() ||
                FirebaseApp.initializeApp(context) != null
        }.getOrDefault(false)

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager =
            context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                CHANNEL_NAME,
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply {
                description = "New episodes and movies added to Clypzo"
            }
        )
    }

    /** Same anonymous id as the app ping, generated once and kept. */
    fun deviceId(context: Context): String {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        var id = prefs.getString(KEY_DEVICE_ID, null)
        if (id.isNullOrBlank()) {
            id = UUID.randomUUID().toString()
            prefs.edit().putString(KEY_DEVICE_ID, id).apply()
        }
        return id
    }

    /**
     * Fetches the current FCM token and registers it if the backend
     * has not confirmed this exact token yet. Called on every launch;
     * a no-op until Firebase is configured.
     */
    fun fetchAndRegisterToken(context: Context) {
        val appContext = context.applicationContext
        if (!isFirebaseConfigured(appContext)) return
        ensureChannel(appContext)
        runCatching {
            FirebaseMessaging.getInstance().token.addOnCompleteListener { task ->
                if (task.isSuccessful) {
                    task.result?.takeIf { it.isNotBlank() }?.let { token ->
                        registerToken(appContext, token)
                    }
                }
            }
        }
    }

    /**
     * Stores [token] (so a failed send retries next launch) and POSTs
     * it to the backend unless this token is already confirmed.
     */
    fun registerToken(context: Context, token: String) {
        val appContext = context.applicationContext
        val prefs = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        // commit(), not apply(): onNewToken can run in a process the
        // system kills right after, and the stored token is the retry.
        prefs.edit().putString(KEY_FCM_TOKEN, token).commit()
        if (prefs.getString(KEY_FCM_REGISTERED_TOKEN, null) == token) return
        scope.launch {
            try {
                val body = JSONObject()
                    .put("token", token)
                    .put("deviceId", deviceId(appContext))
                    .put("platform", "android")
                    .toString()
                val connection = URL(TOKEN_URL).openConnection() as HttpURLConnection
                connection.requestMethod = "POST"
                connection.connectTimeout = 8000
                connection.readTimeout = 8000
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json")
                connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
                if (connection.responseCode in 200..299) {
                    prefs.edit().putString(KEY_FCM_REGISTERED_TOKEN, token).apply()
                }
                // Non-2xx (endpoint not live yet, offline, ...): leave
                // the token unconfirmed; next launch retries.
            } catch (_: Exception) {
                // Push registration must never disturb the app.
            }
        }
    }

    fun permissionAsked(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean(KEY_PERMISSION_ASKED, false)

    fun markPermissionAsked(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_PERMISSION_ASKED, true).apply()
    }
}

/**
 * Android 13+ (API 33) notification permission, asked once on first
 * launch after Firebase is configured — never before (no pointless
 * prompt in a build that cannot receive pushes yet) and never again
 * after a refusal. The download flow keeps its own request as before.
 */
@Composable
fun NotificationPermissionEffect() {
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { /* granted or not, the app runs the same */ }
    val configured = remember(context) { PushNotifications.isFirebaseConfigured(context) }
    LaunchedEffect(configured) {
        if (!configured) return@LaunchedEffect
        PushNotifications.fetchAndRegisterToken(context)
        if (Build.VERSION.SDK_INT < 33) return@LaunchedEffect
        if (ContextCompat.checkSelfPermission(
                context, Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        ) return@LaunchedEffect
        if (PushNotifications.permissionAsked(context)) return@LaunchedEffect
        // Let the first screen (and any update sheet) settle first.
        delay(1500)
        PushNotifications.markPermissionAsked(context)
        launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
}

/** Where a notification tap wants to land. */
data class PushDeepLink(
    val type: String,
    val slug: String,
    val season: Int? = null,
    val episode: Int? = null,
    val title: String = "",
)

/**
 * One-slot hand-off from MainActivity's intent (cold start or
 * onNewIntent while running) to the Compose navigation state.
 */
object PushDeepLinks {
    val pending = MutableStateFlow<PushDeepLink?>(null)

    fun offer(link: PushDeepLink) {
        pending.value = link
    }

    fun consume(link: PushDeepLink) {
        if (pending.value == link) pending.value = null
    }
}

/**
 * Parses a notification tap intent. Accepts the extras our own
 * PendingIntent sets, the raw FCM data extras a system-tray tap
 * delivers (all strings), and `clypzo://watch?type=&slug=&season=&episode=`
 * for future use. Returns null for a plain launcher intent.
 */
fun parsePushDeepLink(intent: Intent?): PushDeepLink? {
    if (intent == null) return null
    val extras = intent.extras
    fun extra(vararg keys: String): String? {
        for (key in keys) {
            val value = extras?.get(key)?.toString()?.takeIf { it.isNotBlank() }
            if (value != null) return value
        }
        return null
    }
    val data = intent.data
    fun query(key: String): String? =
        data?.getQueryParameter(key)?.takeIf { it.isNotBlank() }

    val slug = extra("slug", "contentSlug", "content_slug") ?: query("slug")
        ?: return null
    val episode = (extra("episode", "episodeNumber", "episode_number")
        ?: query("episode"))?.toIntOrNull()
    val season = (extra("season") ?: query("season"))?.toIntOrNull()
    val rawType = extra("type", "contentType", "content_type") ?: query("type")
    val type = when (rawType?.lowercase()) {
        "movies", "movie" -> "movies"
        "series", "tv", "show" -> "series"
        "anime" -> "anime"
        "drama" -> "drama"
        // No type in the payload: an episode number means a series.
        else -> if (episode != null) "series" else "movies"
    }
    return PushDeepLink(
        type = type,
        slug = slug,
        season = season ?: if (episode != null) 1 else null,
        episode = episode,
        title = extra("title", "contentTitle") ?: query("title") ?: "",
    )
}
