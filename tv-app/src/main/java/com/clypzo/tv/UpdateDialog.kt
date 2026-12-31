package com.clypzo.tv

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import java.io.File
import java.io.IOException
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Direct in-app update for NetCut TV.
 *
 * Md. asked (2026-12-30, from his TV photo showing the old
 * "Update 1.9.6 available - open Settings to download" banner) that
 * whichever interface theme is active, the update must be doable
 * straight from the screen like the demo: an "Update Available"
 * dialog in the active theme's colours, Update Now downloads the
 * APK here with progress, then Install hands it to the system
 * installer, and Later dismisses it (Settings can reopen it).
 * No browser / external download app is involved any more.
 *
 * The downloaded file is verified before Install is offered: it
 * must be a valid APK for this package whose versionCode is newer
 * than the installed build and matches tv-update.json. That stops
 * the old-link loop (manifest bumped to a new versionCode while
 * apkUrl still points at the previous APK) from reinstalling the
 * same build forever -- the dialog says what is wrong instead.
 */

private enum class UpdatePhase { Available, Downloading, Ready, Failed }

private data class UpdateProgress(
    val downloaded: Long = 0L,
    val total: Long = 0L,
    val bytesPerSecond: Long = 0L,
) {
    val fraction: Float
        get() = if (total > 0) (downloaded.toFloat() / total).coerceIn(0f, 1f) else 0f
    val percent: Int get() = (fraction * 100).toInt()
}

private object UpdateDownloader {
    private val http = TvTrust.builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        // No call timeout: a 17 MB APK on a slow TV connection may
        // legitimately take minutes; Cancel is always available.
        .build()

    fun apkFile(context: Context, info: TvUpdateInfo): File =
        File(File(context.cacheDir, "updates"), "netcut-tv-${info.versionCode}.apk")

    /** Null when [file] is a valid, newer NetCut TV APK for [info]. */
    fun validationError(context: Context, info: TvUpdateInfo, file: File): String? {
        if (!file.isFile || file.length() == 0L) return "The update file is missing."
        if (info.apkSize > 0 && file.length() != info.apkSize) {
            return "The download is incomplete. Please try again."
        }
        @Suppress("DEPRECATION")
        val archive = context.packageManager.getPackageArchiveInfo(file.absolutePath, 0)
            ?: return "The downloaded file is not a valid APK."
        if (archive.packageName != context.packageName) {
            return "The downloaded APK is for a different app."
        }
        val archiveCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            archive.longVersionCode.toInt()
        } else {
            @Suppress("DEPRECATION") archive.versionCode
        }
        if (archiveCode <= TvVersion.CODE) {
            return "This update file is version ${archive.versionName ?: archiveCode}, " +
                "which is not newer than the installed ${TvVersion.NAME}. " +
                "The update link needs the new APK."
        }
        if (archiveCode != info.versionCode) {
            return "The downloaded APK version does not match the update information."
        }
        return null
    }

    suspend fun download(
        context: Context,
        info: TvUpdateInfo,
        registerCall: (Call?) -> Unit,
        onProgress: (UpdateProgress) -> Unit,
    ): File = withContext(Dispatchers.IO) {
        val target = apkFile(context, info)
        target.parentFile?.mkdirs()
        if (validationError(context, info, target) == null) {
            onProgress(UpdateProgress(target.length(), target.length()))
            return@withContext target
        }
        val part = File(target.parentFile, target.name + ".part")
        part.delete()
        val request = Request.Builder()
            .url(info.apkUrl)
            .header("User-Agent", "NetCutTV/${TvVersion.NAME}")
            .build()
        val call = http.newCall(request)
        registerCall(call)
        try {
            call.execute().use { response ->
                if (!response.isSuccessful) {
                    throw IOException("Download failed (${response.code}). Please try again.")
                }
                val body = response.body
                    ?: throw IOException("Download failed. Please try again.")
                val total = body.contentLength().takeIf { it > 0 } ?: info.apkSize
                var downloaded = 0L
                var lastEmitAt = 0L
                var lastEmitBytes = 0L
                var speed = 0L
                onProgress(UpdateProgress(0L, total))
                body.byteStream().use { input ->
                    part.outputStream().use { output ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            ensureActive()
                            val read = input.read(buffer)
                            if (read < 0) break
                            output.write(buffer, 0, read)
                            downloaded += read
                            val now = System.currentTimeMillis()
                            if (now - lastEmitAt >= 200 || downloaded == total) {
                                if (lastEmitAt > 0 && now > lastEmitAt) {
                                    val instant =
                                        (downloaded - lastEmitBytes) * 1000 / (now - lastEmitAt)
                                    speed = if (speed == 0L) instant
                                    else (speed * 2 + instant) / 3
                                }
                                lastEmitAt = now
                                lastEmitBytes = downloaded
                                onProgress(UpdateProgress(downloaded, total, speed))
                            }
                        }
                    }
                }
                if (total > 0 && downloaded != total) {
                    throw IOException("The download is incomplete. Please try again.")
                }
                onProgress(UpdateProgress(downloaded, if (total > 0) total else downloaded, speed))
            }
            target.delete()
            if (!part.renameTo(target)) {
                part.copyTo(target, overwrite = true)
                part.delete()
            }
            validationError(context, info, target)?.let { throw IOException(it) }
            target
        } catch (e: CancellationException) {
            part.delete()
            throw e
        } catch (e: Exception) {
            part.delete()
            if (e is IOException && !e.message.isNullOrBlank()) throw e
            throw IOException("Download failed. Check the connection and try again.")
        } finally {
            registerCall(null)
        }
    }
}

private fun formatMb(bytes: Long): String =
    String.format(Locale.US, "%.1f MB", bytes / 1048576.0)

@Composable
fun TvUpdateDialog(
    info: TvUpdateInfo,
    config: UiPresetConfig,
    onLater: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var phase by remember(info.versionCode) { mutableStateOf(UpdatePhase.Available) }
    var progress by remember(info.versionCode) {
        mutableStateOf(UpdateProgress(total = info.apkSize))
    }
    var error by remember(info.versionCode) { mutableStateOf<String?>(null) }
    var note by remember(info.versionCode) { mutableStateOf<String?>(null) }
    var downloadJob by remember { mutableStateOf<Job?>(null) }
    var activeCall by remember { mutableStateOf<Call?>(null) }
    val primaryFocus = remember { FocusRequester() }
    val cancelFocus = remember { FocusRequester() }
    val laterFocus = remember { FocusRequester() }

    // A valid APK from an earlier attempt goes straight to Install.
    LaunchedEffect(info.versionCode) {
        val existing = UpdateDownloader.apkFile(context, info)
        if (withContext(Dispatchers.IO) {
                UpdateDownloader.validationError(context, info, existing) == null
            }
        ) {
            progress = UpdateProgress(existing.length(), existing.length())
            phase = UpdatePhase.Ready
        }
    }
    // Every phase lands focus on its primary action (Update Now /
    // Cancel while downloading / Install / Retry). Later is always
    // one Right press away and Back/Later dismissal focus restore
    // is the caller's existing onLater handling.
    LaunchedEffect(phase) {
        restoreFocus(if (phase == UpdatePhase.Downloading) cancelFocus else primaryFocus)
    }

    fun cancelDownload() {
        activeCall?.cancel()
        downloadJob?.cancel()
        downloadJob = null
        phase = UpdatePhase.Available
        progress = UpdateProgress(total = info.apkSize)
    }

    fun startDownload() {
        if (phase == UpdatePhase.Downloading) return
        error = null
        note = null
        phase = UpdatePhase.Downloading
        progress = UpdateProgress(total = info.apkSize)
        downloadJob = scope.launch {
            runCatching {
                UpdateDownloader.download(
                    context = context,
                    info = info,
                    registerCall = { activeCall = it },
                    onProgress = { progress = it },
                )
            }.onSuccess {
                phase = UpdatePhase.Ready
            }.onFailure { failure ->
                if (failure is CancellationException) return@onFailure
                error = failure.message ?: "Download failed. Please try again."
                phase = UpdatePhase.Failed
            }
            downloadJob = null
        }
    }

    fun install() {
        val file = UpdateDownloader.apkFile(context, info)
        val invalid = UpdateDownloader.validationError(context, info, file)
        if (invalid != null) {
            error = invalid
            phase = UpdatePhase.Failed
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            !context.packageManager.canRequestPackageInstalls()
        ) {
            note = "Allow NetCut TV to install updates, then press Install again."
            runCatching {
                context.startActivity(
                    Intent(
                        Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:${context.packageName}"),
                    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            }.onFailure {
                error = "Could not open the install permission settings."
                phase = UpdatePhase.Failed
            }
            return
        }
        runCatching {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.provider", file)
            context.startActivity(
                Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(uri, "application/vnd.android.package-archive")
                    addFlags(
                        Intent.FLAG_GRANT_READ_URI_PERMISSION or
                            Intent.FLAG_ACTIVITY_NEW_TASK
                    )
                }
            )
            note = "The installer is open. Confirm there to finish updating."
        }.onFailure {
            error = "Could not open the installer. Please try again."
            phase = UpdatePhase.Failed
        }
    }

    BackHandler {
        if (phase == UpdatePhase.Downloading) cancelDownload() else onLater()
    }

    val accent = config.accent
    val shape = RoundedCornerShape(config.cornerFor(24.dp))
    // Scrim is a plain background only: never clickable/focusable,
    // so focus can never land on an invisible target. The card
    // below traps focus in every D-pad direction.
    Box(
        Modifier.fillMaxSize()
            .background(Color.Black.copy(alpha = 0.72f)),
        contentAlignment = Alignment.Center,
    ) {
        BoxWithConstraints(Modifier.fillMaxWidth(0.88f)) {
            val cardWidth = minOf(maxWidth, 720.dp)
            Column(
                Modifier.width(cardWidth)
                    .tvModalFocusTrap()
                    .shadow(32.dp, shape)
                    .clip(shape)
                    .background(
                        Brush.linearGradient(
                            listOf(
                                config.background.copy(alpha = 0.98f),
                                config.surface.copy(alpha = 0.98f),
                                config.background.copy(alpha = 0.98f),
                            )
                        )
                    )
                    .border(1.dp, accent.copy(alpha = 0.55f), shape)
                    .padding(horizontal = 38.dp, vertical = 32.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(58.dp)
                            .background(accent, RoundedCornerShape(config.cornerFor(16.dp))),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            if (phase == UpdatePhase.Ready) {
                                Icons.Rounded.CheckCircle
                            } else {
                                Icons.Rounded.Download
                            },
                            contentDescription = null,
                            tint = Color.Black,
                            modifier = Modifier.size(32.dp),
                        )
                    }
                    Spacer(Modifier.width(18.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            "Update Available",
                            color = config.textPrimary,
                            fontSize = 30.sp,
                            fontWeight = FontWeight.Black,
                            maxLines = 1,
                        )
                        Text(
                            "NetCut TV ${TvVersion.NAME}  →  ${info.versionName}" +
                                if (info.apkSize > 0) "  •  ${formatMb(info.apkSize)}" else "",
                            color = accent,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                        )
                    }
                    Text(
                        config.displayName,
                        color = config.textSecondary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                    )
                }

                if (info.changelog.isNotBlank()) {
                    Spacer(Modifier.height(18.dp))
                    Text(
                        info.changelog,
                        color = config.textSecondary,
                        fontSize = 15.sp,
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                Spacer(Modifier.height(22.dp))
                when (phase) {
                    UpdatePhase.Available -> Text(
                        "Update now and the new version downloads and installs " +
                            "right here on this TV.",
                        color = config.textSecondary,
                        fontSize = 15.sp,
                    )
                    UpdatePhase.Downloading -> {
                        val animated by animateFloatAsState(
                            progress.fraction,
                            label = "updateProgress",
                        )
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "Downloading update…",
                                color = config.textPrimary,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                "${progress.percent}%",
                                color = accent,
                                fontSize = 20.sp,
                                fontWeight = FontWeight.Black,
                            )
                        }
                        Spacer(Modifier.height(10.dp))
                        Box(
                            Modifier.fillMaxWidth().height(12.dp)
                                .clip(RoundedCornerShape(50))
                                .background(Color.White.copy(alpha = 0.16f))
                        ) {
                            Box(
                                Modifier.fillMaxWidth(animated).fillMaxHeight()
                                    .clip(RoundedCornerShape(50))
                                    .background(
                                        Brush.horizontalGradient(
                                            listOf(accent, config.secondaryAccent)
                                        )
                                    )
                            )
                        }
                        Spacer(Modifier.height(9.dp))
                        Text(
                            buildString {
                                append(formatMb(progress.downloaded))
                                if (progress.total > 0) append(" / ${formatMb(progress.total)}")
                                if (progress.bytesPerSecond > 0) {
                                    append("  •  ${formatMb(progress.bytesPerSecond)}/s")
                                }
                            },
                            color = config.textSecondary,
                            fontSize = 14.sp,
                        )
                    }
                    UpdatePhase.Ready -> Text(
                        note ?: "Download complete. Press Install to finish updating.",
                        color = config.textSecondary,
                        fontSize = 15.sp,
                    )
                    UpdatePhase.Failed -> Text(
                        error ?: "Something went wrong. Please try again.",
                        color = Color(0xFFFF8A80),
                        fontSize = 15.sp,
                    )
                }

                Spacer(Modifier.height(26.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    when (phase) {
                        UpdatePhase.Available -> {
                            UpdateDialogButton(
                                label = "Update Now",
                                config = config,
                                primary = true,
                                focusRequester = primaryFocus,
                            ) { startDownload() }
                            UpdateDialogButton(
                                label = "Later",
                                config = config,
                                primary = false,
                                focusRequester = laterFocus,
                            ) { onLater() }
                        }
                        UpdatePhase.Downloading -> {
                            UpdateDialogButton(
                                label = "Cancel",
                                config = config,
                                primary = false,
                                focusRequester = cancelFocus,
                            ) { cancelDownload() }
                        }
                        UpdatePhase.Ready -> {
                            UpdateDialogButton(
                                label = "Install",
                                config = config,
                                primary = true,
                                focusRequester = primaryFocus,
                            ) { install() }
                            UpdateDialogButton(
                                label = "Later",
                                config = config,
                                primary = false,
                                focusRequester = laterFocus,
                            ) { onLater() }
                        }
                        UpdatePhase.Failed -> {
                            UpdateDialogButton(
                                label = "Retry",
                                config = config,
                                primary = true,
                                focusRequester = primaryFocus,
                            ) { startDownload() }
                            UpdateDialogButton(
                                label = "Later",
                                config = config,
                                primary = false,
                                focusRequester = laterFocus,
                            ) { onLater() }
                        }
                    }
                }
                Spacer(Modifier.height(20.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CommunityQr(54)
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text(
                            "Community Support",
                            color = config.textPrimary, fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            NetCutBrand.COMMUNITY_URL,
                            color = config.textSecondary, fontSize = 13.sp,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun UpdateDialogButton(
    label: String,
    config: UiPresetConfig,
    primary: Boolean,
    focusRequester: FocusRequester? = null,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(config.cornerFor(14.dp))
    val scale by animateFloatAsState(if (focused) 1.05f else 1f, label = "updateButtonScale")
    Box(
        Modifier.graphicsLayer(scaleX = scale, scaleY = scale)
            .background(
                when {
                    focused -> config.accent
                    primary -> config.accent.copy(alpha = 0.32f)
                    else -> Color.White.copy(alpha = 0.12f)
                },
                shape,
            )
            .border(
                if (focused) 3.dp else 1.dp,
                if (focused) Color.White else config.accent.copy(alpha = 0.45f),
                shape,
            )
            .then(focusRequester?.let { Modifier.focusRequester(it) } ?: Modifier)
            .onFocusChanged { focused = it.isFocused }
            .tvClickable(onClick)
            .padding(horizontal = 28.dp, vertical = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (primary) {
                Icon(
                    Icons.Rounded.PlayArrow,
                    contentDescription = null,
                    tint = if (focused) Color.Black else config.textPrimary,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(Modifier.width(7.dp))
            }
            Text(
                label,
                color = if (focused) Color.Black else config.textPrimary,
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
            )
        }
    }
}
