package com.clypzo.app.update

import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.clypzo.app.ui.AppIcons
import com.clypzo.app.ui.isTv
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * In-app update, following the Nexaplay-v1 UpdateManager logic:
 * fetch a hosted update.json, compare its versionCode with the installed
 * one, and when newer show a prompt, download the APK with the system
 * DownloadManager (polling progress), then hand the file to the system
 * installer through FileProvider.
 *
 * Nexaplay manifest format (kept compatible):
 *   { "versionCode": 5, "apkUrl": "https://.../app.apk",
 *     "updateMessage": "What's new text" }
 * Clypzo adds optional fields: versionName, changelog (array of strings),
 * apkSize (bytes), forceUpdate (bool), minVersionCode (int).
 * The manifest lives in the ClypzoApp repo root as update.json; publishing
 * a release = upload the APK somewhere public + bump update.json.
 */
private const val UPDATE_JSON_URL =
    "https://raw.githubusercontent.com/piyashltd/ClypzoApp/main/update.json"
private const val PING_URL = "https://api-backend1.up.railway.app/api/v1/app/ping"
private const val PREFS = "clypzo_app"
private const val SNOOZE_MS = 24L * 60 * 60 * 1000
private const val PING_INTERVAL_MS = 10L * 60 * 1000

private data class UpdateInfo(
    val versionCode: Int,
    val versionName: String,
    val apkUrl: String,
    val message: String,
    val changelog: List<String>,
    val apkSize: Long,
    val force: Boolean,
)

private sealed interface UpdateState {
    data object Hidden : UpdateState
    data class Available(val info: UpdateInfo) : UpdateState
    data class Downloading(val info: UpdateInfo, val percent: Int, val downloaded: Long, val total: Long) : UpdateState
    data class Failed(val info: UpdateInfo, val reason: String) : UpdateState
    data class NeedsInstallPermission(val info: UpdateInfo, val file: File) : UpdateState
}

private fun currentVersion(context: Context): Pair<Int, String> = try {
    val info = context.packageManager.getPackageInfo(context.packageName, 0)
    val code = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        info.longVersionCode.toInt()
    } else {
        @Suppress("DEPRECATION") info.versionCode
    }
    code to (info.versionName ?: "")
} catch (_: Exception) {
    0 to ""
}

private suspend fun fetchUpdate(context: Context): UpdateInfo? = withContext(Dispatchers.IO) {
    try {
        val connection = URL(UPDATE_JSON_URL).openConnection() as HttpURLConnection
        connection.connectTimeout = 5000
        connection.readTimeout = 5000
        connection.setRequestProperty("Cache-Control", "no-cache")
        val json = connection.inputStream.bufferedReader().use { it.readText() }
        val data = JSONObject(json)
        val serverCode = data.getInt("versionCode")
        val (currentCode, _) = currentVersion(context)
        if (serverCode <= currentCode) return@withContext null
        val changelog = mutableListOf<String>()
        data.optJSONArray("changelog")?.let { arr ->
            for (i in 0 until arr.length()) arr.optString(i).takeIf { it.isNotBlank() }?.let(changelog::add)
        }
        val minCode = data.optInt("minVersionCode", 0)
        UpdateInfo(
            versionCode = serverCode,
            versionName = data.optString("versionName", ""),
            apkUrl = data.getString("apkUrl"),
            message = data.optString("updateMessage", ""),
            changelog = changelog,
            apkSize = data.optLong("apkSize", 0L),
            force = data.optBoolean("forceUpdate", false) || (minCode > 0 && currentCode < minCode),
        )
    } catch (_: Exception) {
        null
    }
}

/**
 * Anonymous install/active ping for the admin dashboard, every
 * 10 minutes while the app is in the foreground. Silent on failure.
 *
 * repeatOnLifecycle(STARTED) runs the loop only while the activity
 * is visible: backgrounding cancels the wait, and returning to the
 * foreground resumes it. The persisted last-success time keeps the
 * cadence at most one ping per 10 minutes even across restarts and
 * quick background/foreground switches, so returning early waits
 * out the remainder instead of pinging again at once.
 */
@Composable
fun AppPingEffect() {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(lifecycleOwner) {
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (isActive) {
                val lastPingAt = context
                    .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                    .getLong("last_ping_at", 0L)
                val waitMs = (lastPingAt + PING_INTERVAL_MS - System.currentTimeMillis())
                    .coerceIn(0L, PING_INTERVAL_MS)
                if (waitMs > 0L) {
                    delay(waitMs)
                    continue
                }
                if (!pingOnce(context)) {
                    // Failed attempt: wait a full interval before
                    // retrying instead of hammering the backend.
                    delay(PING_INTERVAL_MS)
                }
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
        val (code, name) = currentVersion(context)
        val body = JSONObject()
            .put("deviceId", deviceId)
            .put("appVersion", name)
            .put("versionCode", code)
            .put("platform", if (isTv(context)) "tv" else "phone")
            .put("androidVersion", Build.VERSION.RELEASE ?: "")
            .put("model", Build.MODEL ?: "")
            .toString()
        val connection = URL(PING_URL).openConnection() as HttpURLConnection
        connection.requestMethod = "POST"
        connection.connectTimeout = 5000
        connection.readTimeout = 5000
        connection.doOutput = true
        connection.setRequestProperty("Content-Type", "application/json")
        connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
        if (connection.responseCode in 200..299) {
            prefs.edit().putLong("last_ping_at", now).apply()
            true
        } else {
            false
        }
    } catch (_: Exception) {
        // Analytics must never disturb the app.
        false
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UpdateGate() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var state by remember { mutableStateOf<UpdateState>(UpdateState.Hidden) }
    var downloadJob by remember { mutableStateOf<Job?>(null) }
    var downloadId by remember { mutableLongStateOf(-1L) }

    LaunchedEffect(Unit) {
        val info = fetchUpdate(context) ?: return@LaunchedEffect
        if (!info.force) {
            val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val snoozedVersion = prefs.getInt("update_snooze_version", 0)
            val snoozedAt = prefs.getLong("update_snooze_at", 0L)
            if (snoozedVersion == info.versionCode &&
                System.currentTimeMillis() - snoozedAt < SNOOZE_MS
            ) return@LaunchedEffect
        }
        state = UpdateState.Available(info)
    }

    fun install(file: File, info: UpdateInfo) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            !context.packageManager.canRequestPackageInstalls()
        ) {
            state = UpdateState.NeedsInstallPermission(info, file)
            return
        }
        try {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.provider", file)
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            state = UpdateState.Hidden
        } catch (_: Exception) {
            state = UpdateState.Failed(info, "Could not open the installer.")
        }
    }

    fun startDownload(info: UpdateInfo) {
        state = UpdateState.Downloading(info, 0, 0L, info.apkSize)
        downloadJob = scope.launch {
            try {
                val dir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
                    ?: context.filesDir
                val file = File(dir, "Clypzo_Update.apk")
                if (file.exists()) file.delete()
                val dm = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
                val request = DownloadManager.Request(Uri.parse(info.apkUrl))
                    .setDestinationUri(Uri.fromFile(file))
                    .setTitle("Updating Clypzo")
                    .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE)
                val id = dm.enqueue(request)
                downloadId = id
                var done = false
                while (!done) {
                    delay(500)
                    dm.query(DownloadManager.Query().setFilterById(id))?.use { cursor ->
                        if (cursor.moveToFirst()) {
                            val status = cursor.getInt(
                                cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS)
                            )
                            val downloaded = cursor.getLong(
                                cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)
                            )
                            val total = cursor.getLong(
                                cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES)
                            )
                            when (status) {
                                DownloadManager.STATUS_SUCCESSFUL -> {
                                    done = true
                                    install(file, info)
                                }
                                DownloadManager.STATUS_FAILED -> {
                                    done = true
                                    state = UpdateState.Failed(info, "Download failed. Check your connection and try again.")
                                }
                                else -> {
                                    val percent = if (total > 0) ((downloaded * 100) / total).toInt() else 0
                                    state = UpdateState.Downloading(info, percent, downloaded, total)
                                }
                            }
                        } else {
                            done = true
                            state = UpdateState.Failed(info, "Download was cancelled.")
                        }
                    } ?: run {
                        done = true
                        state = UpdateState.Failed(info, "Download failed. Please try again.")
                    }
                }
            } catch (_: Exception) {
                state = UpdateState.Failed(info, "Download failed. Please try again.")
            }
        }
    }

    fun cancelDownload(info: UpdateInfo) {
        downloadJob?.cancel()
        if (downloadId != -1L) {
            try {
                val dm = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
                dm.remove(downloadId)
            } catch (_: Exception) {
            }
            downloadId = -1L
        }
        state = UpdateState.Available(info)
    }

    val current = state
    if (current is UpdateState.Hidden) return
    val info = when (current) {
        is UpdateState.Available -> current.info
        is UpdateState.Downloading -> current.info
        is UpdateState.Failed -> current.info
        is UpdateState.NeedsInstallPermission -> current.info
        UpdateState.Hidden -> return
    }

    ModalBottomSheet(
        onDismissRequest = {
            if (!info.force && current !is UpdateState.Downloading) state = UpdateState.Hidden
        },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
                .padding(bottom = 32.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    AppIcons.Download,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(28.dp),
                )
                Spacer(Modifier.width(12.dp))
                Column {
                    Text(
                        "Update available",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                    )
                    val (_, currentName) = currentVersion(context)
                    Text(
                        buildString {
                            if (currentName.isNotBlank()) append("v$currentName  →  ")
                            append(if (info.versionName.isNotBlank()) "v${info.versionName}" else "New version")
                            if (info.apkSize > 0) append("  ·  ${formatSize(info.apkSize)}")
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Spacer(Modifier.height(16.dp))

            when (current) {
                is UpdateState.Available, is UpdateState.Failed -> {
                    if (info.message.isNotBlank()) {
                        Text(info.message, style = MaterialTheme.typography.bodyMedium)
                        Spacer(Modifier.height(8.dp))
                    }
                    if (info.changelog.isNotEmpty()) {
                        Text(
                            "What's new",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                        )
                        Spacer(Modifier.height(4.dp))
                        info.changelog.forEach { line ->
                            Text("•  $line", style = MaterialTheme.typography.bodyMedium)
                        }
                        Spacer(Modifier.height(8.dp))
                    }
                    if (current is UpdateState.Failed) {
                        Text(
                            current.reason,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error,
                        )
                        Spacer(Modifier.height(8.dp))
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (!info.force) {
                            TextButton(onClick = {
                                context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                                    .edit()
                                    .putInt("update_snooze_version", info.versionCode)
                                    .putLong("update_snooze_at", System.currentTimeMillis())
                                    .apply()
                                state = UpdateState.Hidden
                            }) { Text("Remind me later") }
                            Spacer(Modifier.width(8.dp))
                        }
                        Button(onClick = { startDownload(info) }) {
                            Text(if (current is UpdateState.Failed) "Retry download" else "Update now")
                        }
                    }
                }
                is UpdateState.Downloading -> {
                    Text(
                        "Downloading update… ${current.percent}%",
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Spacer(Modifier.height(12.dp))
                    LinearProgressIndicator(
                        progress = { current.percent / 100f },
                        modifier = Modifier.fillMaxWidth().height(8.dp),
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        if (current.total > 0) {
                            "${formatSize(current.downloaded)} of ${formatSize(current.total)}"
                        } else {
                            formatSize(current.downloaded)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(16.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                    ) {
                        OutlinedButton(onClick = { cancelDownload(info) }) { Text("Cancel") }
                    }
                }
                is UpdateState.NeedsInstallPermission -> {
                    Text(
                        "To install the update, allow Clypzo to install apps from this source, then tap Install again.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Spacer(Modifier.height(16.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (!info.force) {
                            TextButton(onClick = { state = UpdateState.Hidden }) { Text("Later") }
                            Spacer(Modifier.width(8.dp))
                        }
                        OutlinedButton(onClick = {
                            try {
                                val intent = Intent(
                                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                    Uri.parse("package:${context.packageName}"),
                                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                context.startActivity(intent)
                            } catch (_: Exception) {
                            }
                        }) { Text("Open settings") }
                        Spacer(Modifier.width(8.dp))
                        Button(onClick = { install(current.file, info) }) { Text("Install") }
                    }
                }
                UpdateState.Hidden -> Unit
            }
        }
    }
}

private fun formatSize(bytes: Long): String = when {
    bytes <= 0 -> "0 KB"
    bytes < 1024 * 1024 -> String.format(Locale.US, "%.0f KB", bytes / 1024.0)
    else -> String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
}
