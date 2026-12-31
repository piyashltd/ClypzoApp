package com.clypzo.tv

import android.content.Context
import android.os.Build
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.UUID
import java.util.concurrent.TimeUnit

/**
 * Anonymous install/active ping for Admin > System > App Stats.
 * Mirrors the phone app: random device id only, no account or
 * viewing data, every 10 minutes while the app is in the
 * foreground, silent on failure.
 *
 * repeatOnLifecycle(STARTED) runs the loop only while the activity
 * is visible: backgrounding (Home, TV sleep) cancels the wait, and
 * returning to the foreground resumes it. The persisted
 * last-success time keeps the cadence at most one ping per
 * 10 minutes even across restarts and quick background/foreground
 * switches, so returning early waits out the remainder instead of
 * pinging again at once.
 */
object ActivityPing {
    private const val PREFS = "clypzo_tv_activity"
    private const val INTERVAL_MS = 10L * 60L * 1000L

    private val http = TvTrust.builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(5, TimeUnit.SECONDS)
        .callTimeout(10, TimeUnit.SECONDS)
        .build()

    suspend fun pingWhileForeground(context: Context, lifecycleOwner: LifecycleOwner) {
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (isActive) {
                val lastPingAt = context
                    .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                    .getLong("last_ping_at", 0L)
                val waitMs = (lastPingAt + INTERVAL_MS - System.currentTimeMillis())
                    .coerceIn(0L, INTERVAL_MS)
                if (waitMs > 0L) {
                    delay(waitMs)
                    continue
                }
                if (!pingOnce(context)) {
                    // Failed attempt: wait a full interval before
                    // retrying instead of hammering the backend.
                    delay(INTERVAL_MS)
                }
            }
        }
    }

    /** One ping attempt. Returns true only on a 2xx response. */
    private suspend fun pingOnce(context: Context): Boolean = withContext(Dispatchers.IO) {
        try {
            val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val now = System.currentTimeMillis()
            var deviceId = prefs.getString("device_id", null)
            if (deviceId.isNullOrBlank()) {
                deviceId = UUID.randomUUID().toString()
                prefs.edit().putString("device_id", deviceId).apply()
            }
            val body = JSONObject()
                .put("deviceId", deviceId)
                .put("appVersion", TvVersion.NAME)
                .put("versionCode", TvVersion.CODE)
                .put("platform", "tv")
                .put("androidVersion", Build.VERSION.RELEASE ?: "")
                .put("model", Build.MODEL ?: "")
                .toString()
            val request = Request.Builder()
                .url("${ApiClient.BASE_URL}/api/v1/app/ping")
                .post(body.toRequestBody("application/json".toMediaType()))
                .build()
            http.newCall(request).execute().use { response ->
                if (response.isSuccessful) {
                    prefs.edit().putLong("last_ping_at", now).apply()
                    true
                } else {
                    false
                }
            }
        } catch (_: Exception) {
            // Activity stats must never disturb browsing/playback.
            false
        }
    }
}
