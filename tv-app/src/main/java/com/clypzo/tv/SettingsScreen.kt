package com.clypzo.tv

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

@Composable
fun TvSettingsScreen(accent: Color, store: Store, preset: UiPreset, entryFocus: FocusRequester, onPresetChange: (UiPreset) -> Unit) {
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
    var updateText by remember { mutableStateOf("Checking for updates...") }
    var updateInfo by remember { mutableStateOf<TvUpdateInfo?>(null) }
    var checking by remember { mutableStateOf(false) }

    fun openUpdate(info: TvUpdateInfo) {
        runCatching {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(info.apkUrl)))
        }.onFailure { updateText = "Could not open the update link" }
    }

    fun runUpdateCheck() {
        if (checking) return
        checking = true
        updateText = "Checking for updates..."
        scope.launch {
            runCatching { UpdateChecker.check() }
                .onSuccess {
                    updateInfo = it
                    updateText = when {
                        it.isNewer && it.apkUrl.isNotBlank() ->
                            "Update ${it.versionName} available" +
                                if (it.apkSize > 0) {
                                    " (${"%.1f".format(it.apkSize / 1048576.0)} MB)"
                                } else {
                                    ""
                                } + " - select to download"
                        it.isNewer -> "Update ${it.versionName} available soon"
                        // Manifest versionCode == installed versionCode:
                        // the apkUrl points at this same build, so there
                        // is nothing newer to offer. Say so plainly
                        // instead of silently showing nothing.
                        else -> "Latest version installed (${TvVersion.NAME})"
                    }
                }
                .onFailure { updateText = "Update check failed - select to retry" }
            checking = false
        }
    }

    fun <T> next(current: T, options: List<T>): T {
        val index = options.indexOf(current)
        return options[(index + 1).mod(options.size)]
    }

    val layout = LocalTvLayout.current
    val initialFocus = entryFocus
    // First visit: land on the active preset card, not the nav pill.
    LaunchedEffect(Unit) { restoreFocus(initialFocus) }
    // Auto-check on entering Settings: "Update available" must show
    // by itself, not only after finding and selecting the update row
    // at the very bottom of this list.
    LaunchedEffect(Unit) { runUpdateCheck() }
    LazyColumn(
        Modifier.fillMaxSize().padding(start = layout.pagePadding, end = layout.pagePadding, top = layout.pagePadding + layout.topInset, bottom = layout.pagePadding + layout.bottomInset),
        userScrollEnabled = false,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Text("Settings", color = Color.White, fontSize = layout.titleSize, fontWeight = FontWeight.Black)
            Spacer(Modifier.height(18.dp))
            Text("Interface & Theme", color = accent, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(6.dp))
            Text(
                "Changes the layout and theme together. Applies instantly and is saved.",
                color = Muted, fontSize = 15.sp,
            )
            Spacer(Modifier.height(14.dp))
        }
        // Prominent update banner at the top when a newer build is
        // published in tv-update.json (manifest versionCode higher
        // than the installed app), so it is seen immediately.
        updateInfo?.takeIf { it.isNewer && it.apkUrl.isNotBlank() }?.let { info ->
            item {
                TvSettingRow(
                    "Update ${info.versionName} available",
                    if (info.apkSize > 0) {
                        "Download (${"%.1f".format(info.apkSize / 1048576.0)} MB)"
                    } else {
                        "Download"
                    },
                    accent,
                ) { openUpdate(info) }
                if (info.changelog.isNotBlank()) {
                    Spacer(Modifier.height(6.dp))
                    Text(info.changelog, color = Muted, fontSize = 14.sp)
                }
                Spacer(Modifier.height(10.dp))
            }
        }
        // Six presets: two rows of three preview cards. Each row is
        // its own lazy item -- one giant first item filled the whole
        // viewport, so the setting rows below were never composed
        // and D-pad Down from the preset cards went dead.
        items(UiPresets.all.chunked(3), key = { it.first().preset.name }) { rowPresets ->
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                rowPresets.forEach { cfg ->
                    PresetPreviewCard(
                        cfg = cfg,
                        active = cfg.preset == preset,
                        modifier = Modifier.weight(1f).then(
                            if (cfg.preset == preset) {
                                Modifier.focusRequester(initialFocus)
                            } else Modifier
                        ),
                    ) { onPresetChange(cfg.preset) }
                }
            }
        }
        item {
            Spacer(Modifier.height(6.dp))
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
            TvSettingRow("Clear watch history", "Clear", accent) { store.clearHistory() }
        }
        item {
            TvSettingRow("Clear My List", "Clear", accent) { store.clearWatchlist() }
        }
        item {
            TvSettingRow(updateText, "Clypzo TV ${TvVersion.NAME}", accent) {
                val info = updateInfo
                if (info != null && info.isNewer && info.apkUrl.isNotBlank()) {
                    openUpdate(info)
                } else {
                    // Re-check manually (also the retry path after a
                    // failed auto-check).
                    runUpdateCheck()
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
            .background(if (focused) accent.copy(alpha = 0.22f) else Panel, RoundedCornerShape(presetCorner(14.dp)))
            .border(if (focused) 2.dp else 0.dp, accent, RoundedCornerShape(presetCorner(14.dp)))
            .onFocusChanged { focused = it.isFocused }
            .tvClickable { onClick() }
            .padding(horizontal = 22.dp, vertical = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, color = Color.White, fontSize = 18.sp, modifier = Modifier.weight(1f))
        Text(value, color = accent, fontSize = 17.sp, fontWeight = FontWeight.Bold)
    }
}

/**
 * One Interface & Theme preset preview: miniature layout schematic
 * (nav position + card style), colour swatches, name, description
 * and an Active badge. D-pad focusable; selecting applies the
 * preset immediately (persisted by the caller via Store).
 */
@Composable
private fun PresetPreviewCard(
    cfg: UiPresetConfig,
    active: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    Column(
        modifier
            .background(cfg.background, RoundedCornerShape(presetCorner(16.dp)))
            .border(
                if (focused) 3.dp else if (active) 2.dp else 1.dp,
                if (focused || active) cfg.accent else Color.White.copy(alpha = 0.18f),
                RoundedCornerShape(presetCorner(16.dp)),
            )
            .onFocusChanged { focused = it.isFocused }
            .tvClickable { onClick() }
            .padding(16.dp),
    ) {
        // Miniature layout schematic.
        Box(
            Modifier.fillMaxWidth().height(92.dp)
                .background(cfg.surface, RoundedCornerShape(presetCorner(10.dp)))
                .padding(8.dp),
        ) {
            when (cfg.navStyle) {
                TvNavStyle.FLOATING_TOP_PILL -> Column {
                    Row(
                        Modifier.align(Alignment.CenterHorizontally)
                            .background(Color.White.copy(alpha = 0.10f), RoundedCornerShape(50))
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        repeat(4) {
                            Box(Modifier.size(16.dp, 6.dp).background(
                                if (it == 0) cfg.accent else cfg.textSecondary,
                                RoundedCornerShape(50),
                            ))
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        repeat(3) {
                            Box(Modifier.weight(1f).height(34.dp).background(
                                Color.White.copy(alpha = 0.10f),
                                RoundedCornerShape(presetCorner(12.dp)),
                            ))
                        }
                    }
                }
                TvNavStyle.BOTTOM_DOCK -> Column {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        repeat(3) {
                            Box(Modifier.weight(1f).height(38.dp).background(
                                Color.White.copy(alpha = 0.10f),
                                RoundedCornerShape(presetCorner(12.dp)),
                            ))
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(
                        Modifier.align(Alignment.CenterHorizontally)
                            .background(Color.White.copy(alpha = 0.10f), RoundedCornerShape(50))
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        repeat(5) {
                            Box(Modifier.size(10.dp).background(
                                if (it == 0) cfg.accent else cfg.textSecondary,
                                RoundedCornerShape(50),
                            ))
                        }
                    }
                }
                TvNavStyle.RIGHT_RAIL -> Row {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box(Modifier.fillMaxWidth().height(30.dp).background(
                            cfg.accent.copy(alpha = 0.35f),
                            RoundedCornerShape(presetCorner(8.dp)),
                        ))
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            repeat(3) {
                                Box(Modifier.weight(1f).height(30.dp).background(
                                    Color.White.copy(alpha = 0.10f),
                                    RoundedCornerShape(presetCorner(8.dp)),
                                ))
                            }
                        }
                    }
                    Spacer(Modifier.width(8.dp))
                    Column(
                        Modifier.width(30.dp).fillMaxHeight()
                            .background(Color.White.copy(alpha = 0.08f), RoundedCornerShape(presetCorner(8.dp)))
                            .padding(4.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        repeat(5) {
                            Box(Modifier.fillMaxWidth().height(6.dp).background(
                                if (it == 0) cfg.accent else cfg.textSecondary,
                                RoundedCornerShape(presetCorner(4.dp)),
                            ))
                        }
                    }
                }
                TvNavStyle.TOP_STRIP -> Column {
                    Row(
                        Modifier.fillMaxWidth()
                            .background(Color.White.copy(alpha = 0.10f), RoundedCornerShape(presetCorner(6.dp)))
                            .padding(horizontal = 8.dp, vertical = 5.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        repeat(5) {
                            Box(Modifier.size(18.dp, 6.dp).background(
                                if (it == 0) cfg.accent else cfg.textSecondary,
                                RoundedCornerShape(presetCorner(4.dp)),
                            ))
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        repeat(4) {
                            Box(Modifier.weight(1f).height(34.dp).background(
                                Color.White.copy(alpha = 0.10f),
                                RoundedCornerShape(presetCorner(6.dp)),
                            ))
                        }
                    }
                }
                else -> Row {
                    Column(
                        Modifier.width(if (cfg.navStyle == TvNavStyle.ICON_ONLY_LEFT_RAIL) 14.dp else 30.dp)
                            .fillMaxHeight()
                            .background(Color.White.copy(alpha = 0.08f), RoundedCornerShape(presetCorner(8.dp)))
                            .padding(4.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        repeat(5) {
                            Box(Modifier.fillMaxWidth().height(6.dp).background(
                                if (it == 0) cfg.accent else cfg.textSecondary,
                                RoundedCornerShape(presetCorner(4.dp)),
                            ))
                        }
                    }
                    Spacer(Modifier.width(8.dp))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box(Modifier.fillMaxWidth().height(30.dp).background(
                            cfg.accent.copy(alpha = 0.35f),
                            RoundedCornerShape(presetCorner(8.dp)),
                        ))
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            repeat(if (cfg.preset == UiPreset.OTAKU_GRID) 5 else 4) {
                                Box(Modifier.weight(1f).height(30.dp).background(
                                    Color.White.copy(alpha = 0.10f),
                                    RoundedCornerShape(presetCorner(8.dp)),
                                ))
                            }
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(cfg.displayName, color = cfg.textPrimary, fontSize = 19.sp,
                fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            if (active) {
                Text(
                    "Active", color = Color.Black, fontSize = 12.sp,
                    fontWeight = FontWeight.Black,
                    modifier = Modifier.background(cfg.accent, RoundedCornerShape(50))
                        .padding(horizontal = 10.dp, vertical = 3.dp),
                )
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(cfg.description, color = cfg.textSecondary, fontSize = 13.sp, minLines = 2)
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(cfg.background, cfg.surface, cfg.accent, cfg.secondaryAccent, cfg.textPrimary)
                .forEach { swatch ->
                    Box(
                        Modifier.size(20.dp)
                            .background(swatch, RoundedCornerShape(presetCorner(6.dp)))
                            .border(1.dp, Color.White.copy(alpha = 0.25f), RoundedCornerShape(presetCorner(6.dp))),
                    )
                }
        }
    }
}
