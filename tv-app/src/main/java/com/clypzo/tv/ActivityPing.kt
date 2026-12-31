package com.clypzo.tv

import android.content.Context
import android.os.Build
import kotlinx.coroutines.Dispatchers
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
 * viewing data, at most once every six hours, silent on failure.
 */
object ActivityPing {
    private const val PREFS = "clypzo_tv_activity"
    private const val THROTTLE_MS = 6L * 60L * 60L * 1000L

    private val http = TvTrust.builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(5, TimeUnit.SECONDS)
        .callTimeout(10, TimeUnit.SECONDS)
        .build()

    suspend fun ping(context: Context) {
        withContext(Dispatchers.IO) {
            try {
                val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                val now = System.currentTimeMillis()
                if (now - prefs.getLong("last_ping_at", 0L) < THROTTLE_MS) {
                    return@withContext
                }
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
                    }
                }
            } catch (_: Exception) {
                // Activity stats must never disturb browsing/playback.
            }
        }
    }
}
