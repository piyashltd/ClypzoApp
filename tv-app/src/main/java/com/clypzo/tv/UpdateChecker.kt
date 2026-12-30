package com.clypzo.tv

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

object TvVersion {
    const val CODE = 20
    const val NAME = "1.9.6"
}

data class TvUpdateInfo(
    val versionCode: Int,
    val versionName: String,
    val apkUrl: String,
    val apkSize: Long,
    val changelog: String,
) {
    // "Update available" only when the manifest versionCode is
    // HIGHER than the installed app. Giving tv-update.json an
    // apkUrl for the same versionCode as the installed build
    // (e.g. both 15 / 1.9.4) correctly shows no update -- the
    // manifest must be bumped together with the new APK link.
    val isNewer: Boolean get() = versionCode > TvVersion.CODE
    val isLatest: Boolean get() = versionCode <= TvVersion.CODE
}

object UpdateChecker {
    private const val UPDATE_URL =
        "https://raw.githubusercontent.com/piyashltd/ClypzoApp/main/tv-update.json"

    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .callTimeout(30, TimeUnit.SECONDS)
        .build()

    suspend fun check(): TvUpdateInfo = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url("$UPDATE_URL?t=${System.currentTimeMillis()}")
            .header("Accept", "application/json")
            .header("User-Agent", "ClypzoTV/${TvVersion.NAME}")
            .build()
        http.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) throw IOException("Update check failed (${response.code})")
            val json = runCatching { JSONObject(body) }.getOrNull()
                ?: throw IOException("Update information is unavailable")
            // A broken manifest must fail loudly, not masquerade as
            // "latest version" via defaults.
            if (!json.has("versionCode")) {
                throw IOException("Update information is unavailable")
            }
            fun str(key: String): String =
                json.optString(key).takeIf { it != "null" }.orEmpty()
            val changelog = json.optJSONArray("changelog")?.let { arr ->
                (0 until arr.length()).mapNotNull {
                    arr.optString(it).takeIf { v -> v.isNotBlank() && v != "null" }
                }.joinToString("\n")
            } ?: str("changelog")
            TvUpdateInfo(
                versionCode = json.optInt("versionCode", TvVersion.CODE),
                versionName = str("versionName").ifBlank { TvVersion.NAME },
                apkUrl = str("apkUrl"),
                apkSize = json.optLong("apkSize", 0L),
                changelog = changelog,
            )
        }
    }
}
