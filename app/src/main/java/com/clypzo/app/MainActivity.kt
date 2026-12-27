@file:OptIn(
    androidx.compose.foundation.ExperimentalFoundationApi::class,
    androidx.compose.ui.ExperimentalComposeUiApi::class,
)

package com.clypzo.app

import com.clypzo.app.ui.AppIcons

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.onFocusedBoundsChanged
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.NavigationBarItem
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Switch
import androidx.compose.material3.TextButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.clypzo.app.data.ApiClient
import com.clypzo.app.data.ContentSummary
import com.clypzo.app.data.ContinueEntry
import com.clypzo.app.notifications.NotificationPermissionEffect
import com.clypzo.app.notifications.PushDeepLinks
import com.clypzo.app.notifications.parsePushDeepLink
import com.clypzo.app.download.DownloadRepository
import com.clypzo.app.download.DownloadsScreen
import com.clypzo.app.player.PlayerScreen
import com.clypzo.app.ui.CatalogScreen
import com.clypzo.app.ui.DetailScreen
import com.clypzo.app.ui.HomeScreen
import com.clypzo.app.ui.LocalIsTv
import com.clypzo.app.ui.TvCinematicBackground
import com.clypzo.app.ui.TvRailCollapsedWidth
import com.clypzo.app.ui.PlayRequest
import com.clypzo.app.ui.SearchScreen
import com.clypzo.app.ui.isTv
import com.clypzo.app.ui.theme.ClypzoAccent
import com.clypzo.app.ui.theme.ClypzoAccent2
import com.clypzo.app.ui.theme.ClypzoTheme
import com.clypzo.app.ui.theme.ThemeMode
import com.clypzo.app.ui.theme.ThemePalette
import com.clypzo.app.ui.tvInitialFocus
import com.clypzo.app.update.AppPingEffect
import com.clypzo.app.update.UpdateGate
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // Notification tap (cold start): hand the target to Compose.
        parsePushDeepLink(intent)?.let { PushDeepLinks.offer(it) }
        setContent { ClypzoApp() }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        // Notification tap while already running (singleTop).
        parsePushDeepLink(intent)?.let { PushDeepLinks.offer(it) }
    }
}

private enum class Tab(val label: String, val icon: ImageVector) {
    HOME("Home", AppIcons.Home),
    MOVIES("Movies", AppIcons.Movie),
    SERIES("TV Series", AppIcons.Tv),
    ANIME("Anime", AppIcons.Animation),
    DOWNLOADS("Downloads", AppIcons.Download),
}

/**
 * Snapshot of the visible page, used as AnimatedContent's target state so
 * the exiting page keeps rendering its own tab/detail during the transition
 * instead of reading already-changed navigation state.
 */
private data class ScreenState(
    val tab: Tab,
    val searching: Boolean,
    val detail: ContentSummary?,
    val resume: ContinueEntry? = null,
)

/** Stable key for the page focus memory is stored under (TV only). */
private fun pageKey(tab: Tab, searching: Boolean, detail: ContentSummary?): String =
    when {
        detail != null -> "detail:${detail.type}/${detail.id}"
        searching -> "search"
        else -> "tab:${tab.name}"
    }

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ClypzoApp() {
    val context = LocalContext.current
    // Detected once; published via LocalIsTv so every screen can adapt its
    // layout/focus behaviour on TV while the phone UI stays as it was.
    val tv = remember(context) { isTv(context) }
    val prefs = remember { context.getSharedPreferences("clypzo_app", Context.MODE_PRIVATE) }
    var themeMode by remember {
        mutableStateOf(
            runCatching { ThemeMode.valueOf(prefs.getString("theme_mode", "DARK") ?: "DARK") }
                .getOrDefault(ThemeMode.DARK)
        )
    }

    ApiClient.baseUrl = ApiClient.DEFAULT_BASE_URL
    var themePalette by remember {
        mutableStateOf(runCatching { ThemePalette.valueOf(prefs.getString("theme_palette", "EMERALD") ?: "EMERALD") }.getOrDefault(ThemePalette.EMERALD))
    }
    AppPingEffect()
    // Android 13+ notification permission + FCM token registration.
    // No-op until google-services.json is in the build.
    NotificationPermissionEffect()

    CompositionLocalProvider(LocalIsTv provides tv) {
        ClypzoTheme(mode = themeMode, palette = themePalette, isTv = tv) {
            Surface(
                modifier = Modifier.fillMaxSize(),
                color = MaterialTheme.colorScheme.background,
            ) {
                UpdateGate()
                var tab by remember { mutableStateOf(Tab.HOME) }
                var searching by remember { mutableStateOf(false) }
                var detail by remember { mutableStateOf<ContentSummary?>(null) }
                var detailResume by remember { mutableStateOf<ContinueEntry?>(null) }
                var play by remember { mutableStateOf<PlayRequest?>(null) }
                var showSettings by remember { mutableStateOf(false) }
                if (showSettings) SettingsDialog(
                    themeMode = themeMode,
                    themePalette = themePalette,
                    onThemeMode = { themeMode = it; prefs.edit().putString("theme_mode", it.name).apply() },
                    onThemePalette = { themePalette = it; prefs.edit().putString("theme_palette", it.name).apply() },
                    onDismiss = { showSettings = false },
                )

                // Notification tap deep link: open the title's watch
                // page; with an episode (or a movie) start playing it
                // through the same resume path Continue Watching uses.
                val pushLink by PushDeepLinks.pending.collectAsState()
                LaunchedEffect(pushLink) {
                    val link = pushLink ?: return@LaunchedEffect
                    PushDeepLinks.consume(link)
                    val summary = runCatching {
                        ApiClient.detail(link.type, link.slug).summary
                    }.getOrElse {
                        // Offline / unknown slug: DetailScreen loads
                        // (and shows its own retry) from type + slug.
                        ContentSummary(
                            title = link.title,
                            slug = link.slug,
                            token = null,
                            type = link.type,
                            poster = "",
                            backdrop = "",
                            rating = 0.0,
                            quality = "",
                            releaseDate = "",
                            genres = emptyList(),
                            status = "",
                            languages = emptyList(),
                        )
                    }
                    play = null
                    searching = false
                    detailResume = if (link.episode != null || link.type == "movies") {
                        ContinueEntry(
                            summary = summary,
                            season = link.season,
                            episode = link.episode,
                            positionMs = 0L,
                            durationMs = 0L,
                            updatedAtMs = System.currentTimeMillis(),
                        )
                    } else {
                        null
                    }
                    detail = summary
                }
                // TV rail initial focus is only for returning from the
                // fullscreen player (which remounts the rail). On first
                // launch the hero Watch button owns initial focus
                // deterministically — the rail must not race it.
                var hasOpenedPlayer by remember { mutableStateOf(false) }

                // ---- TV focus memory -------------------------------------
                // The content screens (Home/Catalog/Search/Downloads and
                // the rows inside Detail) own their focusable items, so
                // from here we cannot hold a FocusRequester for the exact
                // poster that was focused. Instead we remember the window
                // centre of the last focused content item per page (via
                // onFocusedBoundsChanged on the content container) and,
                // when focus re-enters the content (rail ▶, or Back from
                // detail), steer D-pad focus step by step toward that
                // centre. Within a page that lands back on the same item;
                // after a page was disposed and recreated (Back from
                // detail) it lands on the item nearest the remembered
                // position, scrolling the list as it goes. The rail items
                // are ours, so rail memory is exact (requesters below).
                val focusManager = LocalFocusManager.current
                val scope = rememberCoroutineScope()
                val contentFocusMemory = remember { mutableMapOf<String, Offset>() }
                var currentFocusCenter by remember { mutableStateOf<Offset?>(null) }
                var lastFocusCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
                var steering by remember { mutableStateOf(false) }
                var steerJob by remember { mutableStateOf<Job?>(null) }
                // Page whose remembered focus should be restored once it is
                // composed again (set when leaving detail with Back).
                var pendingRestorePage by remember { mutableStateOf<String?>(null) }
                val railRequesters = remember { mutableMapOf<String, FocusRequester>() }
                var lastRailKey by remember { mutableStateOf(Tab.HOME.name) }

                fun railRequester(key: String): FocusRequester =
                    railRequesters.getOrPut(key) { FocusRequester() }

                /**
                 * Moves focus from the rail into the content and steers it
                 * to the remembered item centre for [page]. Bounded and
                 * loop-safe: stops on arrival, on a repeated position, on
                 * a failed move, or after 24 steps; never steers back out
                 * into the rail.
                 */
                fun steerIntoContent(page: String) {
                    steerJob?.cancel()
                    steerJob = scope.launch {
                        steering = true
                        try {
                            if (!focusManager.moveFocus(FocusDirection.Right)) {
                                return@launch
                            }
                            val target = contentFocusMemory[page]
                                ?: return@launch
                            val visited = mutableSetOf<Offset>()
                            var steps = 0
                            while (steps++ < 24) {
                                val current = currentFocusCenter ?: break
                                if (!visited.add(current)) break
                                val dx = target.x - current.x
                                val dy = target.y - current.y
                                if (abs(dx) < 56f && abs(dy) < 56f) break
                                val verticalFirst = abs(dy) >= abs(dx)
                                val primary = when {
                                    verticalFirst && abs(dy) >= 56f ->
                                        if (dy > 0) FocusDirection.Down
                                        else FocusDirection.Up
                                    abs(dx) >= 56f ->
                                        if (dx > 0) FocusDirection.Right
                                        else FocusDirection.Left
                                    abs(dy) >= 56f ->
                                        if (dy > 0) FocusDirection.Down
                                        else FocusDirection.Up
                                    else -> break
                                }
                                val secondary = when {
                                    primary == FocusDirection.Up ||
                                        primary == FocusDirection.Down ->
                                        if (abs(dx) >= 56f) {
                                            if (dx > 0) FocusDirection.Right
                                            else FocusDirection.Left
                                        } else {
                                            null
                                        }
                                    abs(dy) >= 56f ->
                                        if (dy > 0) FocusDirection.Down
                                        else FocusDirection.Up
                                    else -> null
                                }
                                val before = currentFocusCenter
                                var moved = focusManager.moveFocus(primary)
                                if (!moved && secondary != null) {
                                    moved = focusManager.moveFocus(secondary)
                                }
                                if (!moved) break
                                if (currentFocusCenter == null) {
                                    // Steered out of the content (into the
                                    // rail); step back in and stop.
                                    focusManager.moveFocus(FocusDirection.Right)
                                    break
                                }
                                if (currentFocusCenter == before) {
                                    // The newly focused item may not be
                                    // laid out yet (lazy list boundary);
                                    // give it one frame, then re-check.
                                    withFrameNanos { }
                                    if (currentFocusCenter == before ||
                                        currentFocusCenter == null
                                    ) {
                                        break
                                    }
                                }
                            }
                        } finally {
                            steering = false
                        }
                    }
                }

                fun leaveDetailToPreviousPage() {
                    // Remember where focus should land on the page under
                    // the detail (tab or search) before it recomposes.
                    pendingRestorePage = pageKey(tab, searching, null)
                    detail = null
                    detailResume = null
                }

                // Back from detail: once the previous page is composed and
                // the (short, TV) transition has settled, put focus back
                // into the content at its remembered position. The delay
                // also lets any initial-focus request inside the page
                // (e.g. the search field) happen first, so steering wins.
                val visiblePage = pageKey(tab, searching, detail)
                LaunchedEffect(visiblePage, pendingRestorePage, tv) {
                    val target = pendingRestorePage ?: return@LaunchedEffect
                    if (!tv || play != null || target != visiblePage) {
                        return@LaunchedEffect
                    }
                    delay(260)
                    if (pendingRestorePage != target) return@LaunchedEffect
                    pendingRestorePage = null
                    // Start from the rail so entry into the content is a
                    // normal ▶ move, then steer to the remembered item.
                    runCatching { railRequester(lastRailKey).requestFocus() }
                    steerIntoContent(target)
                }

                // Closing the player back to a tab page (Downloads) also
                // restores that page's remembered focus; closing back to
                // detail is handled by DetailScreen's own focus memory.
                fun closePlayer() {
                    play = null
                    if (tv && detail == null) {
                        pendingRestorePage = visiblePage
                    }
                }

                BackHandler(enabled = play != null) { closePlayer() }
                BackHandler(enabled = play == null && detail != null) {
                    if (tv) {
                        leaveDetailToPreviousPage()
                    } else {
                        detail = null
                        detailResume = null
                    }
                }
                BackHandler(enabled = play == null && detail == null && searching) {
                    searching = false
                }

                val currentPlay = play
                if (currentPlay != null) {
                    // Fullscreen player replaces the whole surface: no side
                    // rail, no bottom bar, on phone and TV alike.
                    PlayerScreen(
                        title = currentPlay.title,
                        m3u8Url = currentPlay.m3u8Url,
                        downloadId = currentPlay.downloadId,
                        onBack = { closePlayer() },
                        // Explicit resume state from the inline player;
                        // with the shared ExoPlayer instance this only
                        // sets play/pause (same media is not reloaded).
                        startPositionMs = currentPlay.startPositionMs,
                        startPlaying = currentPlay.startPlaying,
                        subtitleTitle = currentPlay.contentTitle,
                        subtitleKey = currentPlay.subtitleKey,
                        season = currentPlay.season,
                        episode = currentPlay.episode,
                        isMovie = currentPlay.isMovie,
                        continueSummary = currentPlay.summary,
                    )
                    return@Surface
                }

                fun toggleTheme() {
                    themeMode = when (themeMode) {
                        ThemeMode.DARK -> ThemeMode.LIGHT
                        ThemeMode.LIGHT -> ThemeMode.SYSTEM
                        ThemeMode.SYSTEM -> ThemeMode.DARK
                    }
                    prefs.edit().putString("theme_mode", themeMode.name).apply()
                }

                if (tv) {
                    // TV shell: cinematic gradient background, content in
                    // a fixed inset (collapsed rail width on the start,
                    // screens add their own 32dp overscan padding), and
                    // the navigation rail as an overlay on top. The rail
                    // expands over the content when focused — the content
                    // inset never changes, so expanding cannot shift or
                    // shake the page (YouTube-style). The rail stays
                    // visible on detail/search pages too; only the
                    // fullscreen player (returned above) hides it.
                    Box(Modifier.fillMaxSize()) {
                        TvCinematicBackground()
                        Box(
                            Modifier
                                .fillMaxSize()
                                .padding(start = TvRailCollapsedWidth)
                                .onFocusedBoundsChanged { coords ->
                                    if (coords == null) {
                                        currentFocusCenter = null
                                    } else {
                                        val center = coords.boundsInWindow().center
                                        currentFocusCenter = center
                                        // Record only when focus lands on a
                                        // new item (new coordinates object),
                                        // not when the same item is merely
                                        // repositioned by scrolling or the
                                        // page transition.
                                        if (!steering && coords !== lastFocusCoords) {
                                            contentFocusMemory[visiblePage] = center
                                        }
                                        lastFocusCoords = coords
                                    }
                                }
                        ) {
                            PageContent(
                                screen = ScreenState(tab, searching, detail, detailResume),
                                onItem = {
                                    steerJob?.cancel()
                                    pendingRestorePage = null
                                    detailResume = null
                                    detail = it
                                },
                                onContinue = { entry ->
                                    steerJob?.cancel()
                                    pendingRestorePage = null
                                    detailResume = entry
                                    detail = entry.summary
                                },
                                onDetailBack = { leaveDetailToPreviousPage() },
                                onPlay = { hasOpenedPlayer = true; play = it },
                                onOpenDownloads = {
                                    detail = null
                                    searching = false
                                    tab = Tab.DOWNLOADS
                                    pendingRestorePage =
                                        pageKey(Tab.DOWNLOADS, false, null)
                                },
                            )
                        }
                        TvSideRail(
                            tab = tab,
                            searching = searching,
                            themeMode = themeMode,
                            lastRailKey = lastRailKey,
                            // Only reclaim focus after the player remounts
                            // the rail, and only on pages without their
                            // own initial-focus target (Home hero Watch,
                            // detail actions, search field own theirs).
                            initialFocusEnabled = hasOpenedPlayer &&
                                detail == null && !searching &&
                                tab != Tab.HOME,
                            requesterFor = { key -> railRequester(key) },
                            onRailFocused = { key -> lastRailKey = key },
                            onMoveRightToContent = {
                                steerIntoContent(visiblePage)
                            },
                            onSelectTab = { entry ->
                                steerJob?.cancel()
                                pendingRestorePage = null
                                tab = entry
                                searching = false
                                detail = null
                            },
                            onSearch = {
                                steerJob?.cancel()
                                pendingRestorePage = null
                                searching = true
                                detail = null
                            },
                            onLogoClick = {
                                steerJob?.cancel()
                                pendingRestorePage = null
                                tab = Tab.HOME
                                searching = false
                                detail = null
                            },
                            onToggleTheme = { toggleTheme() },
                            modifier = Modifier.align(Alignment.CenterStart),
                        )
                    }
                } else {
                    Scaffold(
                        topBar = {
                            // Branding + search + theme on every page,
                            // watch/detail included: the bar sits above
                            // the thumbnail/inline player (fullscreen
                            // returns earlier and has no bar).
                            AppTopBar(
                                themeMode = themeMode,
                                onSettings = { showSettings = true },
                                onLogoClick = {
                                    tab = Tab.HOME
                                    searching = false
                                    detail = null
                                },
                                onSearch = {
                                    detail = null
                                    searching = true
                                },
                                onToggleTheme = { toggleTheme() },
                            )
                        },
                        bottomBar = {
                            // Visible on every page (detail/search/downloads too);
                            // only the fullscreen player (returned above) hides it.
                            NavigationBar(
                                containerColor = MaterialTheme.colorScheme.surfaceContainer,
                            ) {
                                Tab.entries.forEach { entry ->
                                    NavigationBarItem(
                                        selected = tab == entry && !searching,
                                        onClick = {
                                            tab = entry
                                            searching = false
                                            detail = null
                                        },
                                        icon = {
                                            Icon(
                                                entry.icon,
                                                contentDescription = entry.label,
                                            )
                                        },
                                        label = { Text(entry.label) },
                                    )
                                }
                            }
                        },
                    ) { padding ->
                        Box(
                            Modifier
                                .fillMaxSize()
                                .padding(padding)
                        ) {
                            PageContent(
                                screen = ScreenState(tab, searching, detail, detailResume),
                                onItem = {
                                    detailResume = null
                                    detail = it
                                },
                                onContinue = { entry ->
                                    detailResume = entry
                                    detail = entry.summary
                                },
                                onDetailBack = { detail = null },
                                onPlay = { hasOpenedPlayer = true; play = it },
                                onOpenDownloads = {
                                    detail = null
                                    searching = false
                                    tab = Tab.DOWNLOADS
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsDialog(
    themeMode: ThemeMode,
    themePalette: ThemePalette,
    onThemeMode: (ThemeMode) -> Unit,
    onThemePalette: (ThemePalette) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("clypzo_app", Context.MODE_PRIVATE) }
    var quality by remember { mutableStateOf(prefs.getString("default_quality", "Auto") ?: "Auto") }
    val downloadRepository = remember { DownloadRepository.get(context) }
    var wifiOnly by remember { mutableStateOf(downloadRepository.wifiOnly) }
    var autoPlayNext by remember { mutableStateOf(prefs.getBoolean("auto_play_next", true)) }
    val playerPrefs = remember { context.getSharedPreferences("clypzo_player", Context.MODE_PRIVATE) }
    var subtitleSize by remember { mutableStateOf(playerPrefs.getString("subtitle_size", "MEDIUM") ?: "MEDIUM") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Settings") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("Theme layout", fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(6.dp)) {
                    ThemePalette.entries.forEach { option ->
                        TextButton(onClick = { onThemePalette(option) }) {
                            Text(option.label, fontWeight = if (themePalette == option) FontWeight.Black else FontWeight.Normal)
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
                Text("Appearance", fontWeight = FontWeight.Bold)
                Row(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(6.dp)) {
                    listOf(ThemeMode.DARK to "Dark", ThemeMode.LIGHT to "Light", ThemeMode.SYSTEM to "System").forEach { (mode, label) ->
                        TextButton(onClick = { onThemeMode(mode) }) {
                            Text(label, fontWeight = if (themeMode == mode) FontWeight.Black else FontWeight.Normal)
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
                Text("Default quality", fontWeight = FontWeight.Bold)
                Row(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(6.dp)) {
                    listOf("Auto", "360p", "480p", "720p", "1080p").forEach { option ->
                        TextButton(onClick = { quality = option }) {
                            Text(option, fontWeight = if (quality == option) FontWeight.Black else FontWeight.Normal)
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
                Text("Subtitle size", fontWeight = FontWeight.Bold)
                Row(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(6.dp)) {
                    listOf("SMALL" to "Small", "MEDIUM" to "Medium", "LARGE" to "Large").forEach { (value, label) ->
                        TextButton(onClick = { subtitleSize = value }) {
                            Text(label, fontWeight = if (subtitleSize == value) FontWeight.Black else FontWeight.Normal)
                        }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Wi-Fi only downloads", modifier = Modifier.weight(1f))
                    Switch(checked = wifiOnly, onCheckedChange = { wifiOnly = it; downloadRepository.setWifiOnly(it) })
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Auto-play next episode", modifier = Modifier.weight(1f))
                    Switch(checked = autoPlayNext, onCheckedChange = { autoPlayNext = it })
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                prefs.edit()
                    .putString("default_quality", quality)
                    .putBoolean("auto_play_next", autoPlayNext)
                    .apply()
                playerPrefs.edit().putString("subtitle_size", subtitleSize).apply()
                onDismiss()
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/**
 * The visible page (detail / search / tab) with the directional
 * fade/slide transition. Shared by the phone scaffold and the TV
 * side-rail layout so both navigate identically. On TV the transition is
 * a short fade only: sliding would move the focused item's bounds while
 * focus memory is being restored, and TV UIs favour minimal motion.
 */
@Composable
private fun PageContent(
    screen: ScreenState,
    onItem: (ContentSummary) -> Unit,
    onContinue: (ContinueEntry) -> Unit = { onItem(it.summary) },
    onDetailBack: () -> Unit,
    onPlay: (PlayRequest) -> Unit,
    onOpenDownloads: () -> Unit,
) {
    val tv = LocalIsTv.current
    // Detail and search slide in from the right, back slides left, tab
    // switches follow navigation order.
    AnimatedContent(
        targetState = screen,
        transitionSpec = {
            if (tv) {
                fadeIn(tween(180)) togetherWith fadeOut(tween(140))
            } else {
                val forward = when {
                    targetState.detail != null || targetState.searching -> true
                    initialState.detail != null || initialState.searching -> false
                    else -> targetState.tab.ordinal >= initialState.tab.ordinal
                }
                val dir = if (forward) 1 else -1
                (fadeIn(tween(280)) +
                    slideInHorizontally(tween(320)) { width -> dir * width / 10 } +
                    scaleIn(tween(320), initialScale = 0.985f)) togetherWith
                    (fadeOut(tween(200)) +
                        slideOutHorizontally(tween(320)) { width ->
                            -dir * width / 10
                        })
            }
        },
        label = "pageTransition",
    ) { current ->
        val currentDetail = current.detail
        when {
            currentDetail != null -> DetailScreen(
                summary = currentDetail,
                initialResume = current.resume?.takeIf {
                    it.summary.type == currentDetail.type &&
                        it.summary.id == currentDetail.id
                },
                onBack = onDetailBack,
                onPlay = onPlay,
                onItem = onItem,
                onOpenDownloads = onOpenDownloads,
            )
            current.searching -> SearchScreen(onItem = onItem)
            current.tab == Tab.HOME -> HomeScreen(onItem = onItem, onContinue = onContinue)
            current.tab == Tab.MOVIES -> CatalogScreen("movies", onItem = onItem)
            current.tab == Tab.SERIES -> CatalogScreen("series", onItem = onItem)
            current.tab == Tab.ANIME -> CatalogScreen("anime", onItem = onItem)
            current.tab == Tab.DOWNLOADS -> DownloadsScreen { entry ->
                onPlay(
                    PlayRequest(
                        title = entry.title + when {
                            entry.season != null && entry.episode != null ->
                                " S%02d E%02d".format(entry.season, entry.episode)
                            else -> ""
                        },
                        m3u8Url = "",
                        downloadId = entry.id,
                        contentTitle = entry.title,
                        subtitleKey = entry.subtitleKey,
                        season = entry.season,
                        episode = entry.episode,
                        isMovie = entry.type == "movies",
                        summary = ContentSummary(
                            title = entry.title,
                            slug = entry.contentSlug.takeIf { it.isNotBlank() },
                            token = null,
                            type = entry.type,
                            poster = entry.poster,
                            backdrop = "",
                            rating = 0.0,
                            quality = entry.qualityLabel,
                            releaseDate = "",
                            genres = emptyList(),
                            status = "",
                            languages = emptyList(),
                            subtitleKey = entry.subtitleKey,
                        ),
                    )
                )
            }
        }
    }
}

/**
 * TV navigation rail: logo, the five tabs plus Search (the phone top-bar
 * search action), and the theme toggle pinned to the bottom.
 *
 * Icon-only rail: a fixed slim strip ([TvRailCollapsedWidth], the
 * fixed content inset) with no visible names anywhere — Home, Watch
 * and every other page. Focus is shown by the icon growing slightly
 * with an accent tint, a soft wash and a white border; the panel
 * background fades in behind the strip while it holds focus. The
 * content underneath never moves, so focus cannot jitter the page.
 * Item labels remain as accessibility content descriptions only.
 *
 * Styling is independent of the app theme: a dark charcoal-teal panel,
 * the selected page as a solid teal pill with a white icon. Focus memory
 * is exact: the rail is a focus group whose entry redirects to the last
 * focused rail item, so ◀ from the content returns to the item you
 * left, and ▶ is intercepted to re-enter the content at its remembered
 * item (see ClypzoApp's steering). [initialFocusEnabled] is only true
 * when returning from the fullscreen player to a page without its own
 * initial-focus target — on first launch the hero Watch button owns
 * initial focus and the rail must not race it.
 */
@Composable
private fun TvSideRail(
    tab: Tab,
    searching: Boolean,
    themeMode: ThemeMode,
    lastRailKey: String,
    initialFocusEnabled: Boolean,
    requesterFor: (String) -> FocusRequester,
    onRailFocused: (String) -> Unit,
    onMoveRightToContent: () -> Unit,
    onSelectTab: (Tab) -> Unit,
    onSearch: () -> Unit,
    onLogoClick: () -> Unit,
    onToggleTheme: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var railHasFocus by remember { mutableStateOf(false) }
    var logoFocused by remember { mutableStateOf(false) }
    val logoScale by animateFloatAsState(
        targetValue = if (logoFocused) 1.14f else 1f,
        animationSpec = tween(durationMillis = 180, easing = FastOutSlowInEasing),
        label = "tvRailLogoScale",
    )
    val panelAlpha by animateFloatAsState(
        targetValue = if (railHasFocus) 0.97f else 0f,
        animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing),
        label = "tvRailPanelAlpha",
    )
    Row(modifier = modifier.fillMaxHeight()) {
        Column(
            modifier = Modifier
                .width(TvRailCollapsedWidth)
                .fillMaxHeight()
                .clip(RectangleShape)
                .background(
                    Brush.verticalGradient(
                        listOf(
                            Color(0xFF0D1B1E).copy(alpha = panelAlpha),
                            Color(0xFF060E10).copy(alpha = panelAlpha),
                        )
                    )
                )
                .onFocusChanged { state -> railHasFocus = state.hasFocus }
                .focusGroup()
                .focusProperties {
                    // ◀ from the content (or any entry into the rail)
                    // lands on the last focused rail item, not merely the
                    // spatially nearest one.
                    enter = { requesterFor(lastRailKey) }
                }
                .onPreviewKeyEvent { event ->
                    if (event.type == KeyEventType.KeyDown &&
                        event.key == Key.DirectionRight
                    ) {
                        onMoveRightToContent()
                        true
                    } else {
                        false
                    }
                }
                .padding(horizontal = 10.dp, vertical = 27.dp),
        ) {
            // Logo is a real rail item: D-pad can land on it (◀ from the
            // detail content, ▲ from Home), OK goes home. It never takes
            // initial focus on a fresh page, so the detail Play button /
            // hero Watch keep owning that.
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .focusRequester(requesterFor("LOGO"))
                    .onFocusChanged { state ->
                        logoFocused = state.isFocused
                        if (state.isFocused) onRailFocused("LOGO")
                    }
                    .clip(RoundedCornerShape(14.dp))
                    .background(
                        if (logoFocused) Color.White.copy(alpha = 0.14f)
                        else Color.Transparent
                    )
                    .clickable(onClick = onLogoClick)
                    .drawWithContent {
                        drawContent()
                        if (logoFocused) {
                            val strokePx = 2.5.dp.toPx()
                            val inset = strokePx / 2f
                            drawRoundRect(
                                color = Color.White,
                                topLeft = Offset(inset, inset),
                                size = Size(
                                    width = (size.width - strokePx)
                                        .coerceAtLeast(0f),
                                    height = (size.height - strokePx)
                                        .coerceAtLeast(0f),
                                ),
                                cornerRadius = CornerRadius(
                                    14.dp.toPx(), 14.dp.toPx()
                                ),
                                style = Stroke(width = strokePx),
                            )
                        }
                    }
                    .tvInitialFocus(
                        enabled = initialFocusEnabled && lastRailKey == "LOGO"
                    )
                    .padding(start = 8.dp),
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .graphicsLayer {
                            scaleX = logoScale
                            scaleY = logoScale
                            shadowElevation = 0f
                        }
                        .size(40.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(
                            Brush.linearGradient(listOf(ClypzoAccent, ClypzoAccent2))
                        ),
                ) {
                    Text(
                        "C",
                        color = Color.White,
                        fontWeight = FontWeight.ExtraBold,
                        style = MaterialTheme.typography.titleLarge,
                    )
                }
            }
            Spacer(Modifier.height(28.dp))
            Tab.entries.forEach { entry ->
                TvRailItem(
                    label = entry.label,
                    icon = entry.icon,
                    selected = tab == entry && !searching,
                    initialFocus = initialFocusEnabled &&
                        entry.name == lastRailKey,
                    requester = requesterFor(entry.name),
                    onFocused = { onRailFocused(entry.name) },
                    onClick = { onSelectTab(entry) },
                )
                Spacer(Modifier.height(6.dp))
            }
            TvRailItem(
                label = "Search",
                icon = AppIcons.Search,
                selected = searching,
                initialFocus = initialFocusEnabled && lastRailKey == "SEARCH",
                requester = requesterFor("SEARCH"),
                onFocused = { onRailFocused("SEARCH") },
                onClick = onSearch,
            )
            Spacer(Modifier.weight(1f))
            TvRailItem(
                label = "Theme: " + when (themeMode) {
                    ThemeMode.DARK -> "Dark"
                    ThemeMode.LIGHT -> "Light"
                    ThemeMode.SYSTEM -> "System"
                },
                icon = when (themeMode) {
                    ThemeMode.DARK -> AppIcons.DarkMode
                    ThemeMode.LIGHT -> AppIcons.LightMode
                    ThemeMode.SYSTEM -> AppIcons.SettingsBrightness
                },
                selected = false,
                initialFocus = initialFocusEnabled && lastRailKey == "THEME",
                requester = requesterFor("THEME"),
                onFocused = { onRailFocused("THEME") },
                onClick = onToggleTheme,
            )
        }
        // Hairline at the panel edge; visible while the rail holds focus.
        Box(
            Modifier
                .width(1.dp)
                .fillMaxHeight()
                .background(Color.White.copy(alpha = 0.10f * panelAlpha))
        )
    }
}

@Composable
private fun TvRailItem(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    initialFocus: Boolean,
    requester: FocusRequester,
    onFocused: () -> Unit,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val borderAlpha by animateFloatAsState(
        targetValue = if (focused) 1f else 0f,
        animationSpec = tween(durationMillis = 150, easing = FastOutSlowInEasing),
        label = "tvRailBorderAlpha",
    )
    val iconScale by animateFloatAsState(
        targetValue = if (focused) 1.22f else 1f,
        animationSpec = tween(durationMillis = 180, easing = FastOutSlowInEasing),
        label = "tvRailIconScale",
    )
    val contentColor = when {
        selected -> Color.White
        focused -> ClypzoAccent2
        else -> Color(0xFFB9CBD0)
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .height(56.dp)
            .focusRequester(requester)
            .onFocusChanged { state ->
                focused = state.isFocused
                if (state.isFocused) onFocused()
            }
            .clip(RoundedCornerShape(14.dp))
            .background(
                when {
                    // Selected page: solid teal pill.
                    selected -> ClypzoAccent
                    // Focused but not selected: soft white wash.
                    focused -> Color.White.copy(alpha = 0.14f)
                    else -> Color.Transparent
                }
            )
            .clickable(onClick = onClick)
            .drawWithContent {
                drawContent()
                if (borderAlpha > 0.01f) {
                    val strokePx = 2.5.dp.toPx()
                    val inset = strokePx / 2f
                    drawRoundRect(
                        color = Color.White.copy(alpha = borderAlpha),
                        topLeft = Offset(inset, inset),
                        size = Size(
                            width = (size.width - strokePx).coerceAtLeast(0f),
                            height = (size.height - strokePx).coerceAtLeast(0f),
                        ),
                        cornerRadius = CornerRadius(14.dp.toPx(), 14.dp.toPx()),
                        style = Stroke(width = strokePx),
                    )
                }
            }
            .tvInitialFocus(enabled = initialFocus)
            // Icon centre stays at the rail's centre (38dp from the
            // screen edge): column padding 10 + this 15 + half the
            // 26dp icon = 38. Icon only — [label] is the accessibility
            // description, never drawn.
            .padding(start = 15.dp, end = 16.dp),
    ) {
        Icon(
            icon,
            contentDescription = label,
            tint = contentColor,
            modifier = Modifier
                .graphicsLayer {
                    scaleX = iconScale
                    scaleY = iconScale
                    shadowElevation = 0f
                }
                .size(26.dp),
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AppTopBar(
    themeMode: ThemeMode,
    onSettings: () -> Unit = {},
    onLogoClick: () -> Unit,
    onSearch: () -> Unit,
    onToggleTheme: () -> Unit,
) {
    TopAppBar(
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = MaterialTheme.colorScheme.background,
        ),
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(onClick = onLogoClick)
                    .padding(horizontal = 4.dp, vertical = 6.dp),
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(34.dp)
                        .clip(RoundedCornerShape(9.dp))
                        .background(Brush.linearGradient(listOf(ClypzoAccent, ClypzoAccent2))),
                ) {
                    Text(
                        "C",
                        color = Color.White,
                        fontWeight = FontWeight.ExtraBold,
                        style = MaterialTheme.typography.titleMedium,
                    )
                }
                Spacer(Modifier.width(10.dp))
                Text(
                    "Clypzo",
                    fontWeight = FontWeight.Bold,
                    style = MaterialTheme.typography.titleLarge,
                )
            }
        },
        actions = {
            IconButton(onClick = onSearch) {
                Icon(AppIcons.Search, contentDescription = "Search")
            }
            IconButton(onClick = onSettings) {
                Icon(AppIcons.Settings, contentDescription = "Settings")
            }
            IconButton(onClick = onToggleTheme) {
                Icon(
                    when (themeMode) {
                        ThemeMode.DARK -> AppIcons.DarkMode
                        ThemeMode.LIGHT -> AppIcons.LightMode
                        ThemeMode.SYSTEM -> AppIcons.SettingsBrightness
                    },
                    contentDescription = "Theme: ${themeMode.name.lowercase()}",
                )
            }
        },
    )
}
