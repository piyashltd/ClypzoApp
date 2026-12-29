package com.clypzo.tv

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

@Composable
fun TvSettingsScreen(accent: Color, store: Store, onAccentChange: (Color) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var autoNext by remember { mutableStateOf(store.autoNext) }
    var lowRam by remember { mutableStateOf(store.lowRam) }
    var dataSaver by remember { mutableStateOf(store.dataSaver) }
    var quality by remember { mutableStateOf(store.defaultQuality) }
    var audio by remember { mutableStateOf(store.defaultAudio) }
    var subtitle by remember { mutableStateOf(store.defaultSubtitle) }
    var speed by remember { mutableFloatStateOf(store.defaultSpeed) }
    var aspect by remember { mutableStateOf(store.aspectMode) }
    var subtitleSize by remember { mutableStateOf(store.subtitleSize) }
    var subtitlePosition by remember { mutableStateOf(store.subtitlePosition) }
    var updateText by remember { mutableStateOf("Check for updates") }
    var updateInfo by remember { mutableStateOf<TvUpdateInfo?>(null) }
    var checking by remember { mutableStateOf(false) }

    fun <T> next(current: T, options: List<T>): T {
        val index = options.indexOf(current)
        return options[(index + 1).mod(options.size)]
    }

    val layout = LocalTvLayout.current
    LazyColumn(
        Modifier.fillMaxSize().padding(horizontal = layout.pagePadding, vertical = layout.pagePadding),
        userScrollEnabled = false,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Text("Settings", color = Color.White, fontSize = layout.titleSize, fontWeight = FontWeight.Black)
            Spacer(Modifier.height(18.dp))
            Text("Playback", color = accent, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        }
        item {
            TvSettingRow("Auto-play next episode", if (autoNext) "On" else "Off", accent) {
                autoNext = !autoNext
                store.autoNext = autoNext
            }
        }
        item {
            TvSettingRow("Default quality", quality, accent) {
                quality = next(quality, listOf("Auto", "480p", "720p", "1080p"))
                store.defaultQuality = quality
            }
        }
        item {
            TvSettingRow("Default audio", audio, accent) {
                audio = next(audio, listOf("Auto", "Bengali", "Hindi", "English", "Korean", "Telugu"))
                store.defaultAudio = audio
            }
        }
        item {
            TvSettingRow("Default subtitles", subtitle, accent) {
                subtitle = next(subtitle, listOf("Auto", "Off", "Bengali", "English", "Hindi", "Korean"))
                store.defaultSubtitle = subtitle
            }
        }
        item {
            TvSettingRow("Default speed", "${speed}x", accent) {
                speed = next(speed, listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f))
                store.defaultSpeed = speed
            }
        }
        item {
            TvSettingRow("Aspect ratio", aspect, accent) {
                aspect = next(aspect, listOf("Fit", "Fill", "Zoom"))
                store.aspectMode = aspect
            }
        }
        item {
            TvSettingRow("Subtitle size", subtitleSize, accent) {
                subtitleSize = next(subtitleSize, PlayerOptions.subtitleSizes)
                store.subtitleSize = subtitleSize
            }
        }
        item {
            TvSettingRow("Subtitle position", subtitlePosition, accent) {
                subtitlePosition = next(subtitlePosition, PlayerOptions.subtitlePositions)
                store.subtitlePosition = subtitlePosition
            }
        }
        item {
            Spacer(Modifier.height(10.dp))
            Text("App", color = accent, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        }
        item {
            TvSettingRow("Data saver", if (dataSaver) "On (max 480p)" else "Off", accent) {
                dataSaver = !dataSaver
                store.dataSaver = dataSaver
            }
        }
        item {
            TvSettingRow("Low-RAM mode", if (lowRam) "On" else "Off", accent) {
                lowRam = !lowRam
                store.lowRam = lowRam
            }
        }
        item {
            TvSettingRow("Accent colour", if (accent == Amber) "Amber" else "Teal", accent) {
                val nextAccent = if (accent == Amber) Teal else Amber
                store.accentAmber = nextAccent == Amber
                onAccentChange(nextAccent)
            }
        }
        item {
            TvSettingRow("Clear watch history", "Clear", accent) { store.clearHistory() }
        }
        item {
            TvSettingRow("Clear My List", "Clear", accent) { store.clearWatchlist() }
        }
        item {
            TvSettingRow(updateText, "Clypzo TV ${TvVersion.NAME}", accent) {
                val info = updateInfo
                if (info != null && info.isNewer && info.apkUrl.isNotBlank()) {
                    runCatching {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(info.apkUrl)))
                    }.onFailure { updateText = "Could not open the update link" }
                } else if (!checking) {
                    checking = true
                    updateText = "Checking for updates..."
                    scope.launch {
                        runCatching { UpdateChecker.check() }
                            .onSuccess {
                                updateInfo = it
                                updateText = when {
                                    it.isNewer && it.apkUrl.isNotBlank() ->
                                        "Update ${it.versionName} available - select to download"
                                    it.isNewer -> "Update ${it.versionName} is coming soon"
                                    else -> "You are using the latest version"
                                }
                            }
                            .onFailure { updateText = "Update check failed - select to retry" }
                        checking = false
                    }
                }
            }
        }
        item {
            Spacer(Modifier.height(14.dp))
            Text(
                "Clypzo TV ${TvVersion.NAME}  •  Android 7.0 and newer",
                color = Muted,
                fontSize = 15.sp,
            )
        }
    }
}

@Composable
private fun TvSettingRow(title: String, value: String, accent: Color, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth(0.82f)
            .background(if (focused) accent.copy(alpha = 0.22f) else Panel, RoundedCornerShape(14.dp))
            .border(if (focused) 2.dp else 0.dp, accent, RoundedCornerShape(14.dp))
            .onFocusChanged { focused = it.isFocused }
            .focusable().clickable { onClick() }
            .padding(horizontal = 22.dp, vertical = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, color = Color.White, fontSize = 18.sp, modifier = Modifier.weight(1f))
        Text(value, color = accent, fontSize = 17.sp, fontWeight = FontWeight.Bold)
    }
}
