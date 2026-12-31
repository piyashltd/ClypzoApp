package com.clypzo.tv

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import android.content.Intent
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.launch

@Composable
fun TvSettingsScreen(
    accent: Color,
    store: Store,
    preset: UiPreset,
    entryFocus: FocusRequester,
    onOpenUpdate: (TvUpdateInfo) -> Unit,
    entryFocusEnabled: Boolean = true,
    onFocusNav: () -> Unit = {},
    // Last so existing trailing-lambda call sites keep binding here.
    onPresetChange: (UiPreset) -> Unit,
) {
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
    var showCrashReports by remember { mutableStateOf(false) }
    var supportNotice by remember { mutableStateOf<String?>(null) }
    val context = LocalContext.current

    // Direct update: reopen the same themed Update Available
    // dialog (download progress + install) instead of sending
    // the APK link to a browser/external app.
    fun openUpdate(info: TvUpdateInfo) = onOpenUpdate(info)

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
                                } + " - select to update"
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
    val navStyle = UiPresetState.config.navStyle
    // Scroll + focused row survive leaving/returning to the tab
    // (saveable state), so a deep-scrolled Settings restores focus
    // on the row the user left instead of resetting to the top
    // while the list stays scrolled (or vice versa).
    val listState = rememberSaveable(saver = LazyListState.Saver) {
        LazyListState()
    }
    var focusedKey by rememberSaveable { mutableStateOf<String?>(null) }
    val bannerVisible = updateInfo?.let {
        it.isNewer && it.apkUrl.isNotBlank()
    } == true
    // Lazy item keys in composition order; focus keys map onto them
    // for scroll-into-view restore. Every item is keyed so the
    // async update banner inserting at the top does not shift the
    // scroll position / focused row.
    val itemKeys = buildList {
        add("header")
        if (bannerVisible) add("update-banner")
        UiPresets.all.chunked(3).forEachIndexed { row, _ -> add("presets:$row") }
        add("playback-header")
        addAll(
            listOf(
                "row:auto-next", "row:quality", "row:audio",
                "row:subtitles", "row:speed", "row:aspect",
                "row:subtitle-size", "row:subtitle-position",
            )
        )
        add("app-header")
        addAll(
            listOf(
                "row:data-saver", "row:low-ram", "row:clear-history",
                "row:clear-list", "row:update",
            )
        )
        add("support-header")
        addAll(
            listOf(
                "row:community", "row:crash-reports", "row:safe-mode",
                "row:clear-cache", "row:reset-settings",
            )
        )
        add("footer")
    }
    fun itemIndexFor(focusKey: String?): Int {
        if (focusKey == null) return -1
        val itemKey = when {
            focusKey == "banner" -> "update-banner"
            focusKey.startsWith("preset:") -> {
                val name = focusKey.removePrefix("preset:")
                val presetIndex = UiPresets.all.indexOfFirst { it.preset.name == name }
                if (presetIndex < 0) return -1
                "presets:${presetIndex / 3}"
            }
            else -> focusKey
        }
        return itemKeys.indexOf(itemKey)
    }
    // entryFocus rides on the current restore target (last focused
    // row, else the active preset card) so nav -> content always
    // lands somewhere composed and deterministic.
    fun Modifier.entryTarget(key: String): Modifier =
        if (focusedKey == key) Modifier.focusRequester(entryFocus) else this
    var focusRestored by remember { mutableStateOf(false) }
    LaunchedEffect(entryFocusEnabled) {
        if (!entryFocusEnabled || focusRestored) return@LaunchedEffect
        focusRestored = true
        val index = itemIndexFor(focusedKey)
        if (index >= 0) {
            // Deep scroll: scroll the remembered row back into
            // composition, then focus it.
            restoreListFocus(listState, index, entryFocus)
        } else {
            // First visit (or remembered row gone): active preset.
            focusedKey = null
            restoreFocus(entryFocus)
        }
    }
    // Banner appearing / theme switch changing insets must not push
    // the focused row off-screen: scroll it back into view (focus
    // itself stays on the same keyed row/card).
    LaunchedEffect(bannerVisible, preset) {
        if (!focusRestored) return@LaunchedEffect
        val index = itemIndexFor(focusedKey)
        if (index >= 0 && !listState.itemUsablyVisible(index)) {
            // Composed-but-clipped counts as not visible (same
            // pattern as the Home hero trap). Cancellation must
            // propagate; other scroll failures are ignored here
            // because focus itself never left the row.
            try {
                listState.scrollToItem(index)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                // Row not composed yet; entry restore handles it.
            }
        }
    }
    // Auto-check on entering Settings: "Update available" must show
    // by itself, not only after finding and selecting the update row
    // at the very bottom of this list.
    LaunchedEffect(Unit) { runUpdateCheck() }
    LazyColumn(
        Modifier.fillMaxSize().padding(start = layout.pagePadding, end = layout.pagePadding, top = layout.pagePadding + layout.topInset, bottom = layout.pagePadding + layout.bottomInset),
        state = listState,
        userScrollEnabled = false,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "header") {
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
            item(key = "update-banner") {
                TvSettingRow(
                    "Update ${info.versionName} available",
                    if (info.apkSize > 0) {
                        "Update now (${"%.1f".format(info.apkSize / 1048576.0)} MB)"
                    } else {
                        "Update now"
                    },
                    accent,
                    modifier = Modifier
                        .tvContentEdge(
                            navStyle, onFocusNav,
                            top = true, left = true, right = true,
                        )
                        .entryTarget("banner"),
                    onFocused = { focusedKey = "banner" },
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
        items(
            UiPresets.all.chunked(3),
            key = { "presets:${UiPresets.all.indexOf(it.first()) / 3}" },
        ) { rowPresets ->
            val rowIndex = UiPresets.all.indexOf(rowPresets.first()) / 3
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                rowPresets.forEachIndexed { colIndex, cfg ->
                    val cardKey = "preset:${cfg.preset.name}"
                    PresetPreviewCard(
                        cfg = cfg,
                        active = cfg.preset == preset,
                        modifier = Modifier.weight(1f)
                            .tvContentEdge(
                                navStyle, onFocusNav,
                                // Top row Up to top nav (unless the
                                // update banner sits above it).
                                top = rowIndex == 0 && !bannerVisible,
                                left = colIndex == 0,
                                right = colIndex == rowPresets.lastIndex,
                            )
                            .then(
                                when {
                                    focusedKey == cardKey ->
                                        Modifier.focusRequester(entryFocus)
                                    focusedKey == null && cfg.preset == preset ->
                                        Modifier.focusRequester(entryFocus)
                                    else -> Modifier
                                }
                            ),
                        onFocused = { focusedKey = cardKey },
                    ) { onPresetChange(cfg.preset) }
                }
            }
        }
        item(key = "playback-header") {
            Spacer(Modifier.height(6.dp))
            Text("Playback", color = accent, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        }
        item(key = "row:auto-next") {
            TvSettingRow("Auto-play next episode", if (autoNext) "On" else "Off", accent,
                modifier = Modifier
                    .tvContentEdge(navStyle, onFocusNav, left = true, right = true)
                    .entryTarget("row:auto-next"),
                onFocused = { focusedKey = "row:auto-next" },
            ) {
                autoNext = !autoNext
                store.autoNext = autoNext
            }
        }
        item(key = "row:quality") {
            TvSettingRow("Default quality", quality, accent,
                modifier = Modifier
                    .tvContentEdge(navStyle, onFocusNav, left = true, right = true)
                    .entryTarget("row:quality"),
                onFocused = { focusedKey = "row:quality" },
            ) {
                quality = next(quality, listOf("Auto", "480p", "720p", "1080p"))
                store.defaultQuality = quality
            }
        }
        item(key = "row:audio") {
            TvSettingRow("Default audio", audio, accent,
                modifier = Modifier
                    .tvContentEdge(navStyle, onFocusNav, left = true, right = true)
                    .entryTarget("row:audio"),
                onFocused = { focusedKey = "row:audio" },
            ) {
                audio = next(audio, listOf("Auto", "Bengali", "Hindi", "English", "Korean", "Telugu"))
                store.defaultAudio = audio
            }
        }
        item(key = "row:subtitles") {
            TvSettingRow("Default subtitles", subtitle, accent,
                modifier = Modifier
                    .tvContentEdge(navStyle, onFocusNav, left = true, right = true)
                    .entryTarget("row:subtitles"),
                onFocused = { focusedKey = "row:subtitles" },
            ) {
                subtitle = next(subtitle, listOf("Auto", "Off", "Bengali", "English", "Hindi", "Korean"))
                store.defaultSubtitle = subtitle
            }
        }
        item(key = "row:speed") {
            TvSettingRow("Default speed", "${speed}x", accent,
                modifier = Modifier
                    .tvContentEdge(navStyle, onFocusNav, left = true, right = true)
                    .entryTarget("row:speed"),
                onFocused = { focusedKey = "row:speed" },
            ) {
                speed = next(speed, listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f))
                store.defaultSpeed = speed
            }
        }
        item(key = "row:aspect") {
            TvSettingRow("Aspect ratio", aspect, accent,
                modifier = Modifier
                    .tvContentEdge(navStyle, onFocusNav, left = true, right = true)
                    .entryTarget("row:aspect"),
                onFocused = { focusedKey = "row:aspect" },
            ) {
                aspect = next(aspect, listOf("Fit", "Fill", "Zoom"))
                store.aspectMode = aspect
            }
        }
        item(key = "row:subtitle-size") {
            TvSettingRow("Subtitle size", subtitleSize, accent,
                modifier = Modifier
                    .tvContentEdge(navStyle, onFocusNav, left = true, right = true)
                    .entryTarget("row:subtitle-size"),
                onFocused = { focusedKey = "row:subtitle-size" },
            ) {
                subtitleSize = next(subtitleSize, PlayerOptions.subtitleSizes)
                store.subtitleSize = subtitleSize
            }
        }
        item(key = "row:subtitle-position") {
            TvSettingRow("Subtitle position", subtitlePosition, accent,
                modifier = Modifier
                    .tvContentEdge(navStyle, onFocusNav, left = true, right = true)
                    .entryTarget("row:subtitle-position"),
                onFocused = { focusedKey = "row:subtitle-position" },
            ) {
                subtitlePosition = next(subtitlePosition, PlayerOptions.subtitlePositions)
                store.subtitlePosition = subtitlePosition
            }
        }
        item(key = "app-header") {
            Spacer(Modifier.height(10.dp))
            Text("App", color = accent, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        }
        item(key = "row:data-saver") {
            TvSettingRow("Data saver", if (dataSaver) "On (max 480p)" else "Off", accent,
                modifier = Modifier
                    .tvContentEdge(navStyle, onFocusNav, left = true, right = true)
                    .entryTarget("row:data-saver"),
                onFocused = { focusedKey = "row:data-saver" },
            ) {
                dataSaver = !dataSaver
                store.dataSaver = dataSaver
            }
        }
        item(key = "row:low-ram") {
            TvSettingRow("Low-RAM mode", if (lowRam) "On" else "Off", accent,
                modifier = Modifier
                    .tvContentEdge(navStyle, onFocusNav, left = true, right = true)
                    .entryTarget("row:low-ram"),
                onFocused = { focusedKey = "row:low-ram" },
            ) {
                lowRam = !lowRam
                store.lowRam = lowRam
            }
        }
        item(key = "row:clear-history") {
            TvSettingRow("Clear watch history", "Clear", accent,
                modifier = Modifier
                    .tvContentEdge(navStyle, onFocusNav, left = true, right = true)
                    .entryTarget("row:clear-history"),
                onFocused = { focusedKey = "row:clear-history" },
            ) { store.clearHistory() }
        }
        item(key = "row:clear-list") {
            TvSettingRow("Clear My List", "Clear", accent,
                modifier = Modifier
                    .tvContentEdge(navStyle, onFocusNav, left = true, right = true)
                    .entryTarget("row:clear-list"),
                onFocused = { focusedKey = "row:clear-list" },
            ) { store.clearWatchlist() }
        }
        item(key = "row:update") {
            TvSettingRow(
                updateText, "NetCut TV ${TvVersion.NAME}", accent,
                modifier = Modifier
                    .tvContentEdge(navStyle, onFocusNav, left = true, right = true)
                    .entryTarget("row:update"),
                onFocused = { focusedKey = "row:update" },
            ) {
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
        item(key = "support-header") {
            Spacer(Modifier.height(10.dp))
            Text("Support", color = accent, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            supportNotice?.let {
                Spacer(Modifier.height(6.dp))
                Text(it, color = Color(0xFF7EE2A8), fontSize = 15.sp, fontWeight = FontWeight.Bold)
            }
        }
        item(key = "row:community") {
            TvSettingRow(
                "Community Support", NetCutBrand.COMMUNITY_URL, accent,
                modifier = Modifier
                    .tvContentEdge(navStyle, onFocusNav, left = true, right = true)
                    .entryTarget("row:community"),
                onFocused = { focusedKey = "row:community" },
            ) { openCommunity(context) }
        }
        item(key = "row:crash-reports") {
            TvSettingRow(
                "Support & Crash Reports",
                "${CrashGuard.reports(context).size} saved", accent,
                modifier = Modifier
                    .tvContentEdge(navStyle, onFocusNav, left = true, right = true)
                    .entryTarget("row:crash-reports"),
                onFocused = { focusedKey = "row:crash-reports" },
            ) { showCrashReports = true }
        }
        item(key = "row:safe-mode") {
            TvSettingRow(
                "Restart in Safe Mode",
                if (CrashGuard.safeMode) "Active now" else "Restart", accent,
                modifier = Modifier
                    .tvContentEdge(navStyle, onFocusNav, left = true, right = true)
                    .entryTarget("row:safe-mode"),
                onFocused = { focusedKey = "row:safe-mode" },
            ) {
                CrashGuard.requestSafeMode(context)
                context.startActivity(
                    Intent(context, MainActivity::class.java).addFlags(
                        Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
                    )
                )
            }
        }
        item(key = "row:clear-cache") {
            TvSettingRow(
                "Clear cache", "Clear", accent,
                modifier = Modifier
                    .tvContentEdge(navStyle, onFocusNav, left = true, right = true)
                    .entryTarget("row:clear-cache"),
                onFocused = { focusedKey = "row:clear-cache" },
            ) {
                CrashGuard.clearCache(context)
                supportNotice = "Cache cleared."
            }
        }
        item(key = "row:reset-settings") {
            TvSettingRow(
                "Reset settings", "Reset", accent,
                modifier = Modifier
                    .tvContentEdge(
                        navStyle, onFocusNav,
                        left = true, right = true,
                        // Lowest focusable row: Down to bottom dock.
                        bottom = true,
                    )
                    .entryTarget("row:reset-settings"),
                onFocused = { focusedKey = "row:reset-settings" },
            ) {
                CrashGuard.resetSettings(context)
                supportNotice = "Settings reset. Watchlist and history kept. Restart the app."
            }
        }
        item(key = "footer") {
            Spacer(Modifier.height(14.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                NetCutNLogo(Modifier.size(40.dp), fontSize = 38)
                Spacer(Modifier.width(12.dp))
                Column {
                    Text(
                        "NetCut TV ${TvVersion.NAME}  •  Android 7.0 and newer",
                        color = Color.White, fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        "Powered by Clypzo  •  ${NetCutBrand.COMMUNITY_URL}",
                        color = Muted, fontSize = 14.sp,
                    )
                }
                Spacer(Modifier.width(18.dp))
                CommunityQr(72)
            }
        }
    }
    var crashReportsWasOpen by remember { mutableStateOf(false) }
    LaunchedEffect(showCrashReports) {
        if (showCrashReports) {
            crashReportsWasOpen = true
        } else if (crashReportsWasOpen) {
            crashReportsWasOpen = false
            // Overlay close returns focus to its Settings row.
            if (entryFocusEnabled) restoreFocus(entryFocus)
        }
    }
    if (showCrashReports) {
        CrashReportsOverlay { showCrashReports = false }
    }
}

@Composable
private fun TvSettingRow(
    title: String,
    value: String,
    accent: Color,
    modifier: Modifier = Modifier,
    onFocused: () -> Unit = {},
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    Row(
        modifier.fillMaxWidth(0.82f)
            .background(if (focused) accent.copy(alpha = 0.22f) else Panel, RoundedCornerShape(presetCorner(14.dp)))
            .border(if (focused) 2.dp else 0.dp, accent, RoundedCornerShape(presetCorner(14.dp)))
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused) onFocused()
            }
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
    onFocused: () -> Unit = {},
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
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused) onFocused()
            }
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
