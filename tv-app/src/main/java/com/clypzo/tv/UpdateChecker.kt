package com.clypzo.tv

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

object TvVersion {
    const val CODE = 11
    const val NAME = "1.9.0"
}

data class TvUpdateInfo(
    val versionCode: Int,
    val versionName: String,
    val apkUrl: String,
    val apkSize: Long,
    val changelog: String,
) {
    val isNewer: Boolean get() = versionCode > TvVersion.CODE
}

object UpdateChecker {
    private const val UPDATE_URL =
        "https://raw.githubusercontent.com/piyashltd/ClypzoApp/main/tv-update.json"

    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    suspend fun check(): TvUpdateInfo = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url(UPDATE_URL)
            .header("Accept", "application/json")
            .header("User-Agent", "ClypzoTV/${TvVersion.NAME}")
            .build()
        http.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) throw IOException("Update check failed (${response.code})")
            val json = runCatching { JSONObject(body) }.getOrNull()
                ?: throw IOException("Update information is unavailable")
            TvUpdateInfo(
                versionCode = json.optInt("versionCode", TvVersion.CODE),
                versionName = json.optString("versionName", TvVersion.NAME),
                apkUrl = json.optString("apkUrl"),
                apkSize = json.optLong("apkSize", 0L),
                changelog = json.optString("changelog"),
            )
        }
    }
}
