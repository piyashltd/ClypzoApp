package com.clypzo.tv

import android.app.Activity
import android.app.Application
import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Process
import android.os.StatFs
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

/**
 * NetCut TV brand + crash safety.
 *
 * The package stays `com.clypzo.tv` (same signing key, same backend),
 * so this build installs over Clypzo TV and keeps watchlist,
 * progress and settings. Only the display brand changed.
 */
object NetCutBrand {
    const val NAME = "NetCut TV"
    const val COMMUNITY_URL = "https://t.me/netcut_community"
    val Red = Color(0xFFE50914)
    val DarkRed = Color(0xFF8F060D)
}

/** Stylised original red "N" (Netflix-like ribbon, not a copy). */
@Composable
internal fun NetCutNLogo(modifier: Modifier = Modifier, fontSize: Int = 34) {
    Box(modifier, contentAlignment = Alignment.Center) {
        // Dark ribbon shadow offset behind the bright face.
        Text(
            "N", color = NetCutBrand.DarkRed, fontSize = fontSize.sp,
            fontWeight = FontWeight.Black,
            modifier = Modifier.graphicsLayer {
                translationX = fontSize * 0.07f
                scaleY = 1.12f
            },
        )
        Text(
            "N", color = NetCutBrand.Red, fontSize = fontSize.sp,
            fontWeight = FontWeight.Black,
            modifier = Modifier.graphicsLayer { scaleY = 1.12f },
        )
    }
}

@Composable
internal fun CommunityQr(size: Int = 132) {
    val bitmap = remember { qrBitmap(NetCutBrand.COMMUNITY_URL, 320) }
    Box(
        Modifier.size(size.dp).clip(RoundedCornerShape(10.dp))
            .background(Color.White).padding(7.dp),
        contentAlignment = Alignment.Center,
    ) {
        if (bitmap != null) {
            Image(
                bitmap.asImageBitmap(), contentDescription = "Community QR code",
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Text("QR", color = Color.Black, fontWeight = FontWeight.Black)
        }
    }
}

private fun qrBitmap(text: String, pixels: Int): Bitmap? = runCatching {
    val hints = mapOf(
        EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M,
        EncodeHintType.MARGIN to 1,
        EncodeHintType.CHARACTER_SET to "UTF-8",
    )
    val matrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, pixels, pixels, hints)
    Bitmap.createBitmap(pixels, pixels, Bitmap.Config.ARGB_8888).apply {
        for (y in 0 until pixels) for (x in 0 until pixels) {
            setPixel(x, y, if (matrix[x, y]) android.graphics.Color.BLACK else android.graphics.Color.WHITE)
        }
    }
}.getOrNull()

internal fun openCommunity(context: Context) {
    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(NetCutBrand.COMMUNITY_URL))
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { context.startActivity(intent) }
}

data class CrashReport(
    val id: String,
    val code: String,
    val timeMs: Long,
    val versionName: String,
    val versionCode: Int,
    val previousVersion: String,
    val androidVersion: String,
    val device: String,
    val screen: String,
    val exception: String,
    val message: String,
    val likelyCause: String,
    val details: String,
) {
    val timeText: String
        get() = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date(timeMs))

    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id); put("code", code); put("timeMs", timeMs)
        put("versionName", versionName); put("versionCode", versionCode)
        put("previousVersion", previousVersion)
        put("androidVersion", androidVersion); put("device", device)
        put("screen", screen); put("exception", exception)
        put("message", message); put("likelyCause", likelyCause)
        put("details", details)
    }

    companion object {
        fun fromJson(o: JSONObject): CrashReport = CrashReport(
            id = o.optString("id"), code = o.optString("code"),
            timeMs = o.optLong("timeMs"),
            versionName = o.optString("versionName"),
            versionCode = o.optInt("versionCode"),
            previousVersion = o.optString("previousVersion"),
            androidVersion = o.optString("androidVersion"),
            device = o.optString("device"), screen = o.optString("screen"),
            exception = o.optString("exception"),
            message = o.optString("message"),
            likelyCause = o.optString("likelyCause"),
            details = o.optString("details"),
        )
    }
}

/**
 * Startup guard, data migration, breadcrumbs and crash reports.
 * Meta state lives in its own preferences file so a corrupt or
 * wrong-typed value in the main store can never crash the guard
 * itself (the update-crash loop Md. hit: splash, then launcher,
 * until app data was cleared by hand).
 */
/**
 * Earliest possible crash-guard install: Application.onCreate runs
 * before any Activity, theme inflation or stored-data read, so a
 * startup crash can no longer die before the handler exists
 * (Md., 2026-12-31: direct crash, no crash screen).
 */
class NetCutApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        CrashGuard.onApplicationCreate(this)
    }
}

object CrashGuard {
    private const val META = "netcut_tv_meta"
    private const val DATA_SCHEMA = 2
    private var installed = false
    private var countedThisProcess = false

    /**
     * Application.onCreate entry. The handler installs in every
     * process; failed-start counting + migration run only in the
     * main process, and at process start -- before Activity/theme
     * inflation -- so even a crash before MainActivity.onCreate
     * counts toward Safe Mode instead of looping forever.
     */
    fun onApplicationCreate(context: Context) {
        installHandler(context)
        if (isMainProcess(context)) install(context)
    }

    private fun isMainProcess(context: Context): Boolean {
        val name = if (Build.VERSION.SDK_INT >= 28) {
            Application.getProcessName()
        } else {
            val manager = context.getSystemService(Context.ACTIVITY_SERVICE)
                as? ActivityManager
            manager?.runningAppProcesses
                ?.firstOrNull { it.pid == Process.myPid() }?.processName
        }
        return name == null || name == context.packageName
    }

    @Volatile
    var safeMode: Boolean = false
        private set

    private fun meta(context: Context) =
        context.getSharedPreferences(META, Context.MODE_PRIVATE)

    private fun safeInt(prefs: android.content.SharedPreferences, key: String, fallback: Int): Int =
        (prefs.all[key] as? Number)?.toInt() ?: fallback

    private fun safeBoolean(prefs: android.content.SharedPreferences, key: String, fallback: Boolean): Boolean =
        prefs.all[key] as? Boolean ?: fallback

    private fun safeString(prefs: android.content.SharedPreferences, key: String): String =
        prefs.all[key] as? String ?: ""

    /**
     * Call first in MainActivity.onCreate, before trust roots, image
     * loader or any stored-data read. Returns true in Safe Mode.
     */
    fun install(context: Context): Boolean {
        installHandler(context)
        val app = context.applicationContext
        val prefs = meta(app)
        if (countedThisProcess) {
            // Activity recreate (crash-screen Restart / Safe Mode):
            // this process start was already counted; only a manual
            // Safe Mode request can still change the mode.
            if (safeBoolean(prefs, "safe_mode_next", false)) {
                safeMode = true
                prefs.edit()
                    .putBoolean("safe_mode_next", false)
                    .putBoolean("safe_mode_active", true)
                    .commit()
            }
            return safeMode
        }
        countedThisProcess = true
        val previousVersion = safeString(prefs, "last_version")
        val manualSafe = safeBoolean(prefs, "safe_mode_next", false)
        // Count launches that never reached a healthy Home (healthy
        // = still alive seconds after the splash, see MainActivity).
        // One crashed launch makes the next launch Safe Mode.
        val failedStarts = safeInt(prefs, "failed_starts", 0) + 1
        safeMode = manualSafe || failedStarts >= 2
        prefs.edit()
            .putInt("failed_starts", failedStarts)
            .putBoolean("safe_mode_next", false)
            .putBoolean("safe_mode_active", safeMode)
            .putString("previous_version", previousVersion)
            .putString("last_version", "${TvVersion.NAME} (${TvVersion.CODE})")
            .commit()
        runCatching { migrate(app) }
        breadcrumb(app, if (safeMode) "Startup (Safe Mode)" else "Startup")
        return safeMode
    }

    /** Handler only; safe to call from Application.onCreate. */
    fun installHandler(context: Context) {
        if (installed) return
        installed = true
        val app = context.applicationContext
        val fallback = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            val shown = runCatching { handleCrash(app, error) }.getOrDefault(false)
            if (!shown) {
                fallback?.uncaughtException(thread, error)
                    ?: run {
                        Process.killProcess(Process.myPid())
                        kotlin.system.exitProcess(10)
                    }
            }
        }
    }

    /**
     * Report saved by a crash whose screen may not have appeared
     * (background-activity-launch block / process killed first).
     * MainActivity shows it before composing Home, so the user
     * always sees the crash screen on the next open at the latest.
     */
    fun pendingReport(context: Context): CrashReport? {
        val id = safeString(meta(context.applicationContext), "pending_crash_id")
        if (id.isBlank()) return null
        return reports(context).firstOrNull { it.id == id }
    }

    fun clearPendingReport(context: Context) {
        meta(context.applicationContext).edit().remove("pending_crash_id").commit()
    }

    /** Synchronous marker: a crash on the crash screen itself must
     *  not re-arm the pending report and trap every next launch. */
    fun markCrashScreen(context: Context) {
        meta(context.applicationContext).edit()
            .putString("last_screen", "Crash screen").commit()
    }

    /** Home composed and splash finished: this launch is healthy. */
    fun markStartupSucceeded(context: Context) {
        meta(context.applicationContext).edit()
            .putInt("failed_starts", 0)
            .apply()
        breadcrumb(context, "Home ready")
    }

    fun requestSafeMode(context: Context) {
        meta(context.applicationContext).edit()
            .putBoolean("safe_mode_next", true).commit()
    }

    fun breadcrumb(context: Context, action: String) {
        runCatching {
            val prefs = meta(context.applicationContext)
            val list = runCatching {
                JSONArray(safeString(prefs, "breadcrumbs").ifBlank { "[]" })
            }.getOrElse { JSONArray() }
            val time = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())
            list.put("$time $action")
            while (list.length() > 12) list.remove(0)
            // Synchronous: last_screen must survive the process
            // being killed by the crash handler moments later.
            prefs.edit()
                .putString("breadcrumbs", list.toString())
                .putString("last_screen", action)
                .commit()
        }
    }

    fun reports(context: Context): List<CrashReport> {
        val text = safeString(meta(context.applicationContext), "crash_reports")
        val arr = runCatching { JSONArray(text.ifBlank { "[]" }) }.getOrElse { JSONArray() }
        return (0 until arr.length()).mapNotNull { i ->
            arr.optJSONObject(i)?.let { runCatching { CrashReport.fromJson(it) }.getOrNull() }
        }.filter { it.id.isNotBlank() }
    }

    fun clearReports(context: Context) {
        meta(context.applicationContext).edit().remove("crash_reports").apply()
    }

    /** Cache only: posters, update APK, subtitle/font caches. */
    fun clearCache(context: Context) {
        runCatching { context.cacheDir.deleteRecursively() }
        runCatching { File(context.filesDir, "subtitle_cache_v2").deleteRecursively() }
        runCatching { File(context.filesDir, "subtitle_cache_v2").deleteRecursively() }
    }

    /** Settings only: watchlist and Continue Watching stay. */
    fun resetSettings(context: Context) {
        val keys = listOf(
            "auto_next", "low_ram", "accent_amber", "ui_preset",
            "default_quality", "default_audio", "default_subtitle",
            "default_speed", "aspect_mode", "subtitle_size",
            "subtitle_position", "data_saver",
        )
        val editor = context.getSharedPreferences("clypzo_tv", Context.MODE_PRIVATE).edit()
        keys.forEach { editor.remove(it) }
        editor.apply()
        context.getSharedPreferences("clypzo_tv_config", Context.MODE_PRIVATE)
            .edit().clear().apply()
    }

    private fun handleCrash(context: Context, error: Throwable): Boolean {
        // Never loop: a crash inside the crash screen falls through
        // to the system handler.
        val prefs = meta(context)
        val lastScreen = safeString(prefs, "last_screen")
        val report = buildReport(context, error)
        val existing = reports(context)
        val arr = JSONArray()
        (listOf(report) + existing).take(5).forEach { arr.put(it.toJson()) }
        val fromCrashScreen = lastScreen.startsWith("Crash screen")
        // Pending flag first: even if the activity launch below is
        // blocked or the process dies first, the next open shows
        // this report before Home. A crash ON the crash screen does
        // NOT re-arm pending -- otherwise every launch would show
        // the crashing screen again and Home/Safe Mode would never
        // be reached. The report stays in Settings history.
        val editor = prefs.edit().putString("crash_reports", arr.toString())
        if (fromCrashScreen) editor.remove("pending_crash_id")
        else editor.putString("pending_crash_id", report.id)
        editor.commit()
        if (fromCrashScreen) return false
        val intent = Intent(context, CrashActivity::class.java).apply {
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TASK or
                    Intent.FLAG_ACTIVITY_NO_ANIMATION
            )
            putExtra("report_id", report.id)
        }
        // Guarded: a blocked background launch must not throw out
        // of the handler; pending above surfaces on next open.
        runCatching { context.startActivity(intent) }
        // CrashActivity runs in its own :crash process, so killing
        // this crashed process cannot take the crash screen down
        // with it (the old same-process launch raced the kill and
        // the launcher came back with no crash screen).
        Process.killProcess(Process.myPid())
        kotlin.system.exitProcess(10)
        return true
    }

    private fun buildReport(context: Context, error: Throwable): CrashReport {
        val prefs = meta(context)
        val screen = safeString(prefs, "last_screen").ifBlank { "Unknown" }
        val previous = safeString(prefs, "previous_version")
        val exception = error.javaClass.name
        val message = sanitize(error.message.orEmpty()).take(300)
        val category = when {
            error is ClassCastException || exception.contains("JSONException") -> "DATA"
            screen.contains("Player", true) -> "PLAYER"
            screen.contains("Startup", true) || screen.contains("Splash", true) ||
                screen.contains("Home", true) -> "START"
            else -> "APP"
        }
        val suffix = (abs((exception + message + screen).hashCode()) % 9000) + 1000
        val cause = when {
            error is ClassCastException ->
                "Saved data from the previous version has an incompatible type."
            exception.contains("JSONException") ->
                "Saved or cached JSON data is damaged or incompatible."
            error is OutOfMemoryError ->
                "The TV ran out of memory. Safe Mode uses less memory."
            exception.contains("IllegalArgumentException") &&
                message.contains("key", true) ->
                "A list received duplicate or invalid item keys."
            category == "START" ->
                "The app crashed while starting, possibly from old saved data or cache."
            category == "PLAYER" ->
                "The player crashed while loading or playing this title."
            else -> "An unexpected app error. The full details below identify it."
        }
        val writer = StringWriter()
        error.printStackTrace(PrintWriter(writer))
        val breadcrumbs = runCatching {
            val arr = JSONArray(safeString(prefs, "breadcrumbs").ifBlank { "[]" })
            (0 until arr.length()).joinToString("\n") { arr.optString(it) }
        }.getOrDefault("")
        val details = buildString {
            appendLine("NetCut TV crash report")
            appendLine("Error code: NTV-$category-$suffix")
            appendLine("Time: ${SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())}")
            appendLine("App: ${TvVersion.NAME} (${TvVersion.CODE})")
            appendLine("Previous app: ${previous.ifBlank { "unknown / first install" }}")
            appendLine("Data schema: ${safeInt(prefs, "data_schema", 0)}")
            appendLine("Safe Mode: $safeMode")
            appendLine("Android: ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})")
            appendLine("TV: ${Build.MANUFACTURER} ${Build.MODEL}")
            appendLine("Screen/action: $screen")
            appendLine("Theme: ${runCatching { UiPresetState.config.displayName }.getOrDefault("unknown")}")
            appendLine("Free storage: ${freeStorageMb(context)} MB")
            appendLine("Available RAM: ${availableRamMb(context)} MB")
            appendLine("Network: ${if (networkConnected(context)) "connected" else "not connected"}")
            appendLine()
            appendLine("Exception: $exception")
            if (message.isNotBlank()) appendLine("Message: $message")
            appendLine("Likely cause: $cause")
            appendLine()
            appendLine("Recent actions:")
            appendLine(breadcrumbs.ifBlank { "(none)" })
            appendLine()
            appendLine("Stack trace:")
            append(sanitize(writer.toString()).take(12000))
        }
        return CrashReport(
            id = System.currentTimeMillis().toString(),
            code = "NTV-$category-$suffix",
            timeMs = System.currentTimeMillis(),
            versionName = TvVersion.NAME,
            versionCode = TvVersion.CODE,
            previousVersion = previous,
            androidVersion = "${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})",
            device = "${Build.MANUFACTURER} ${Build.MODEL}",
            screen = screen,
            exception = exception.substringAfterLast('.'),
            message = message,
            likelyCause = cause,
            details = details,
        )
    }

    /** Strip URL queries and token-looking values from reports. */
    private fun sanitize(text: String): String = text
        .replace(Regex("""https?://[^\s"']+""")) { match ->
            match.value.substringBefore('?').substringBefore('#')
        }
        .replace(
            Regex("""(?i)(token|password|secret|authorization|api[_-]?key)\s*[:=]\s*\S+"""),
            "$1=[hidden]",
        )

    private fun freeStorageMb(context: Context): Long = runCatching {
        StatFs(context.filesDir.absolutePath).availableBytes / (1024 * 1024)
    }.getOrDefault(-1)

    private fun availableRamMb(context: Context): Long = runCatching {
        val manager = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val info = ActivityManager.MemoryInfo()
        manager.getMemoryInfo(info)
        info.availMem / (1024 * 1024)
    }.getOrDefault(-1)

    private fun networkConnected(context: Context): Boolean = runCatching {
        val manager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            val network = manager.activeNetwork ?: return false
            val caps = manager.getNetworkCapabilities(network) ?: return false
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        } else {
            @Suppress("DEPRECATION")
            manager.activeNetworkInfo?.isConnected == true
        }
    }.getOrDefault(false)

    /**
     * One-time data migration. Only the incompatible key/item is
     * quarantined or dropped; watchlist, progress, theme and
     * settings are preserved wherever they are still valid.
     */
    private fun migrate(context: Context) {
        val prefs = meta(context)
        val schema = safeInt(prefs, "data_schema", 0)
        sanitizeStore(context)
        sanitizeConfigCache(context)
        if (schema < DATA_SCHEMA) {
            // Cache namespaces changed with the rebrand; old caches
            // are deleted, never read by the new build.
            runCatching { File(context.cacheDir, "image_cache").deleteRecursively() }
            runCatching { File(context.cacheDir, "updates").deleteRecursively() }
            runCatching { File(context.filesDir, "subtitle_cache_v2").deleteRecursively() }
            prefs.edit().putInt("data_schema", DATA_SCHEMA).commit()
        }
    }

    private fun sanitizeStore(context: Context) {
        val store = context.getSharedPreferences("clypzo_tv", Context.MODE_PRIVATE)
        val all = store.all
        val editor = store.edit()
        var changed = false
        fun drop(key: String) {
            if (all.containsKey(key)) {
                editor.remove(key)
                changed = true
            }
        }
        listOf(
            "auto_next", "low_ram", "accent_amber", "data_saver",
        ).forEach { key ->
            if (all.containsKey(key) && all[key] !is Boolean) drop(key)
        }
        val stringOptions = mapOf(
            "ui_preset" to UiPreset.values().map { it.name }.toSet(),
            "default_quality" to setOf("Auto", "480p", "720p", "1080p"),
            "aspect_mode" to setOf("Fit", "Fill", "Zoom"),
            "subtitle_size" to setOf("Small", "Medium", "Large", "Extra Large"),
            "subtitle_position" to setOf("Bottom", "Raised", "Center", "Top"),
        )
        stringOptions.forEach { (key, options) ->
            val value = all[key]
            if (value != null && (value !is String || value !in options)) drop(key)
        }
        listOf("default_audio", "default_subtitle").forEach { key ->
            val value = all[key]
            if (value != null && (value !is String || value.length > 40)) drop(key)
        }
        val speed = all["default_speed"]
        if (speed != null && (speed !is Number ||
                speed.toFloat() !in listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f))
        ) drop("default_speed")

        // Watchlist: valid objects only, blank ids and duplicates out.
        (all["watchlist"] as? String)?.let { text ->
            val cleaned = cleanJsonArray(text) { o ->
                val id = o.optString("slug").ifBlank { o.optString("id") }
                    .ifBlank { o.optString("token") }
                if (id.isBlank() || id == "null") null
                else "${o.optString("type", "movies")}:$id"
            }
            if (cleaned == null) drop("watchlist")
            else if (cleaned != text) {
                editor.putString("watchlist", cleaned)
                changed = true
            }
        } ?: run { if (all.containsKey("watchlist")) drop("watchlist") }

        // Progress: sane season/episode/position/duration only.
        (all["progress"] as? String)?.let { text ->
            val cleaned = cleanJsonArray(text) { o ->
                val id = o.optString("id")
                val season = o.optInt("season", 1)
                val episode = o.optInt("episode", 0)
                val position = o.optLong("positionMs", -1)
                val duration = o.optLong("durationMs", -1)
                if (id.isBlank() || id == "null" || season !in 0..100 ||
                    episode !in 0..10000 || position < 0 ||
                    duration <= 0 || position > duration
                ) null else "${o.optString("type")}:$id:$season:$episode"
            }
            if (cleaned == null) drop("progress")
            else if (cleaned != text) {
                editor.putString("progress", cleaned)
                changed = true
            }
        } ?: run { if (all.containsKey("progress")) drop("progress") }

        if (changed) editor.commit()
    }

    /** Null when unparseable; otherwise deduped JSON text. */
    private fun cleanJsonArray(text: String, keyOf: (JSONObject) -> String?): String? {
        val arr = runCatching { JSONArray(text) }.getOrNull() ?: return null
        val seen = mutableSetOf<String>()
        val out = JSONArray()
        for (i in 0 until arr.length()) {
            val item = arr.optJSONObject(i) ?: continue
            val key = keyOf(item) ?: continue
            if (seen.add(key)) out.put(item)
        }
        return out.toString()
    }

    private fun sanitizeConfigCache(context: Context) {
        val prefs = context.getSharedPreferences("clypzo_tv_config", Context.MODE_PRIVATE)
        val value = prefs.all["sections_json"]
        if (value != null && (value !is String || TvConfigLoader.parse(value) == null)) {
            prefs.edit().remove("sections_json").commit()
        }
    }
}

/**
 * Full-screen crash report. The first screen is designed for one
 * screenshot/photo: error code, versions, TV, screen, cause and
 * the community QR are all readable at once. Full Details carries
 * the stack trace for support. No token/password/private URL query
 * is ever included, and nothing is sent automatically.
 */
class CrashActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        CrashGuard.clearPendingReport(this)
        CrashGuard.markCrashScreen(this)
        val reportId = intent?.getStringExtra("report_id")
        val reports = CrashGuard.reports(this)
        val report = reports.firstOrNull { it.id == reportId } ?: reports.firstOrNull()
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(background = Color(0xFF0B0B0F))) {
                CrashReportScreen(
                    report = report,
                    onRestart = { restartApp(safeMode = false) },
                    onSafeMode = { restartApp(safeMode = true) },
                    onClose = { finish() },
                )
            }
        }
    }

    private fun restartApp(safeMode: Boolean) {
        if (safeMode) CrashGuard.requestSafeMode(this)
        startActivity(
            Intent(this, MainActivity::class.java).addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
            )
        )
        finish()
    }
}

@Composable
internal fun CrashReportScreen(
    report: CrashReport?,
    onRestart: () -> Unit,
    onSafeMode: () -> Unit,
    onClose: () -> Unit,
    showActions: Boolean = true,
) {
    val context = LocalContext.current
    var fullDetails by remember(report?.id) { mutableStateOf(false) }
    var notice by remember { mutableStateOf<String?>(null) }
    val primaryFocus = remember { FocusRequester() }
    LaunchedEffect(report?.id, fullDetails) {
        runCatching { primaryFocus.requestFocus() }
    }
    BackHandler {
        if (fullDetails) fullDetails = false else onClose()
    }
    Box(
        Modifier.fillMaxSize().background(Color(0xFF0B0B0F)).padding(36.dp),
    ) {
        Column(Modifier.fillMaxSize()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                NetCutNLogo(Modifier.size(54.dp), fontSize = 52)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        "NetCut TV crashed", color = Color.White, fontSize = 32.sp,
                        fontWeight = FontWeight.Black, maxLines = 1,
                    )
                    Text(
                        "Take a photo of this screen and send it to Community Support.",
                        color = Color(0xFFB8BDC7), fontSize = 16.sp, maxLines = 1,
                    )
                }
                if (report != null) {
                    Text(
                        report.code, color = Color.White, fontSize = 22.sp,
                        fontWeight = FontWeight.Black,
                        modifier = Modifier.clip(RoundedCornerShape(10.dp))
                            .background(NetCutBrand.Red)
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                }
            }
            Spacer(Modifier.height(20.dp))
            if (report == null) {
                Text(
                    "No crash report is saved.", color = Color.White, fontSize = 20.sp,
                )
            } else if (fullDetails) {
                Box(
                    Modifier.weight(1f).fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color(0xFF15151C))
                        .border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(14.dp))
                        .padding(18.dp),
                ) {
                    Text(
                        report.details, color = Color(0xFFE8EAF0), fontSize = 14.sp,
                        fontFamily = FontFamily.Monospace,
                        modifier = Modifier.fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .focusable(),
                    )
                }
            } else {
                Row(Modifier.weight(1f).fillMaxWidth()) {
                    Column(
                        Modifier.weight(1f)
                            .clip(RoundedCornerShape(14.dp))
                            .background(Color(0xFF15151C))
                            .border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(14.dp))
                            .padding(22.dp),
                        verticalArrangement = Arrangement.spacedBy(9.dp),
                    ) {
                        CrashInfoRow("Error code", report.code)
                        CrashInfoRow("Time", report.timeText)
                        CrashInfoRow(
                            "App version",
                            "${report.versionName} (${report.versionCode})" +
                                if (report.previousVersion.isNotBlank() &&
                                    report.previousVersion != "${report.versionName} (${report.versionCode})"
                                ) "  •  updated from ${report.previousVersion}" else "",
                        )
                        CrashInfoRow("Android", report.androidVersion)
                        CrashInfoRow("TV", report.device)
                        CrashInfoRow("Screen", report.screen)
                        CrashInfoRow(
                            "Error",
                            report.exception +
                                if (report.message.isNotBlank()) ": ${report.message}" else "",
                        )
                        CrashInfoRow("Likely cause", report.likelyCause)
                    }
                    Spacer(Modifier.width(22.dp))
                    Column(
                        Modifier.width(230.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(Color(0xFF15151C))
                            .border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(14.dp))
                            .padding(18.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            "Community Support", color = Color.White, fontSize = 18.sp,
                            fontWeight = FontWeight.Bold, maxLines = 1,
                        )
                        Spacer(Modifier.height(12.dp))
                        CommunityQr(150)
                        Spacer(Modifier.height(12.dp))
                        Text(
                            "Scan with your phone", color = Color(0xFFB8BDC7),
                            fontSize = 14.sp, maxLines = 1,
                        )
                        Text(
                            NetCutBrand.COMMUNITY_URL, color = Color.White,
                            fontSize = 13.sp, fontWeight = FontWeight.Bold,
                            maxLines = 2,
                        )
                    }
                }
            }
            notice?.let {
                Spacer(Modifier.height(12.dp))
                Text(it, color = Color(0xFF7EE2A8), fontSize = 15.sp, fontWeight = FontWeight.Bold)
            }
            if (showActions) {
                Spacer(Modifier.height(18.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CrashButton(
                        "Restart NetCut TV", Modifier.focusRequester(primaryFocus),
                    ) { onRestart() }
                    CrashButton("Open in Safe Mode") { onSafeMode() }
                    CrashButton(if (fullDetails) "Summary" else "View Full Details") {
                        fullDetails = !fullDetails
                    }
                    CrashButton("Community Support") { openCommunity(context) }
                    CrashButton("Clear Cache") {
                        CrashGuard.clearCache(context)
                        notice = "Cache cleared. Restart NetCut TV."
                    }
                    CrashButton("Reset Settings") {
                        CrashGuard.resetSettings(context)
                        notice = "Settings reset. Watchlist and history kept."
                    }
                    CrashButton("Close") { onClose() }
                }
            }
        }
    }
}

@Composable
private fun CrashInfoRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth()) {
        Text(
            label, color = Color(0xFF9AA3B2), fontSize = 15.sp,
            fontWeight = FontWeight.Bold, modifier = Modifier.width(132.dp),
            maxLines = 1,
        )
        Text(
            value, color = Color.White, fontSize = 16.sp,
            fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f),
            maxLines = 2, overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Solid White D-pad focus, same as the player. */
@Composable
internal fun CrashButton(
    label: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    Box(
        modifier.clip(RoundedCornerShape(10.dp))
            .background(if (focused) Color.White else Color(0xFF23232E))
            .border(
                1.dp,
                if (focused) Color.White else Color.White.copy(alpha = 0.22f),
                RoundedCornerShape(10.dp),
            )
            .onFocusChanged { focused = it.isFocused }
            .tvClickable { onClick() }
            .padding(horizontal = 15.dp, vertical = 11.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label, color = if (focused) Color.Black else Color.White,
            fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1,
        )
    }
}

/** Settings -> Support & Crash Reports: last five, newest first. */
@Composable
internal fun CrashReportsOverlay(onClose: () -> Unit) {
    val context = LocalContext.current
    var reports by remember { mutableStateOf(CrashGuard.reports(context)) }
    var selected by remember { mutableStateOf<CrashReport?>(null) }
    BackHandler {
        if (selected != null) selected = null else onClose()
    }
    val current = selected
    if (current != null) {
        CrashReportScreen(
            report = current,
            onRestart = {
                context.startActivity(
                    Intent(context, MainActivity::class.java).addFlags(
                        Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
                    )
                )
                (context as? Activity)?.finish()
            },
            onSafeMode = {
                CrashGuard.requestSafeMode(context)
                context.startActivity(
                    Intent(context, MainActivity::class.java).addFlags(
                        Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
                    )
                )
                (context as? Activity)?.finish()
            },
            onClose = { selected = null },
        )
        return
    }
    Box(
        Modifier.fillMaxSize().background(Color(0xF20B0B0F)).padding(44.dp),
    ) {
        Column(Modifier.fillMaxSize()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                NetCutNLogo(Modifier.size(44.dp), fontSize = 42)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        "Support & Crash Reports", color = Color.White,
                        fontSize = 30.sp, fontWeight = FontWeight.Black,
                    )
                    Text(
                        "Send a screenshot to ${NetCutBrand.COMMUNITY_URL}",
                        color = Color(0xFFB8BDC7), fontSize = 15.sp,
                    )
                }
                CommunityQr(92)
            }
            Spacer(Modifier.height(22.dp))
            if (reports.isEmpty()) {
                Text("No crash reports saved.", color = Color.White, fontSize = 19.sp)
            } else {
                reports.forEach { report ->
                    var focused by remember(report.id) { mutableStateOf(false) }
                    Row(
                        Modifier.fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (focused) Color.White else Color(0xFF1B1B24))
                            .onFocusChanged { focused = it.isFocused }
                            .tvClickable { selected = report }
                            .padding(horizontal = 20.dp, vertical = 15.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            report.code,
                            color = if (focused) Color.Black else NetCutBrand.Red,
                            fontSize = 17.sp, fontWeight = FontWeight.Black,
                            modifier = Modifier.width(190.dp), maxLines = 1,
                        )
                        Text(
                            "${report.timeText}  •  ${report.exception}  •  ${report.screen}",
                            color = if (focused) Color.Black else Color.White,
                            fontSize = 16.sp, modifier = Modifier.weight(1f),
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                }
            }
            Spacer(Modifier.weight(1f))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                CrashButton("Community Support") { openCommunity(context) }
                if (reports.isNotEmpty()) {
                    CrashButton("Clear Reports") {
                        CrashGuard.clearReports(context)
                        reports = emptyList()
                    }
                }
                CrashButton("Back") { onClose() }
            }
        }
    }
}
