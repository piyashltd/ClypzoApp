package com.clypzo.tv

import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.*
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
import androidx.compose.ui.input.key.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Animation
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.TheaterComedy
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import coil.Coil
import coil.ImageLoader
import coil.compose.AsyncImage
import coil.decode.GifDecoder
import coil.decode.ImageDecoderDecoder
import coil.decode.SvgDecoder
import coil.request.ImageRequest
import coil.disk.DiskCache
import coil.memory.MemoryCache
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

// Theme tokens follow the selected UiPreset (see UiPreset.kt).
// Getters read snapshot state, so switching presets in Settings
// re-renders every screen -- Home, categories, detail, search,
// watchlist and the player HUD -- with no Activity recreate.
internal val Bg: Color get() = UiPresetState.config.background
internal val Panel: Color get() = UiPresetState.config.surface
internal val Amber = Color(0xFFF5B544)
internal val Teal = Color(0xFF2DD4BF)
internal val Muted: Color get() = UiPresetState.config.textSecondary

private enum class Screen { Home, Drama, Series, Movies, Anime, Search, Watchlist, Settings }

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Bundled modern trust roots first: every HTTP client below
        // (Coil here, API/player/subtitles/update later) uses them.
        TvTrust.init(this)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        // Rich image pipeline: SVG OTT logos, animated GIF/WebP artwork,
        // memory + disk cache so posters/backdrops never re-decode (and
        // never flicker) while browsing with the remote.
        Coil.setImageLoader(
            ImageLoader.Builder(this)
                .okHttpClient(TvTrust.builder().build())
                .components {
                    add(SvgDecoder.Factory())
                    if (Build.VERSION.SDK_INT >= 28) {
                        add(ImageDecoderDecoder.Factory())
                    } else {
                        add(GifDecoder.Factory())
                    }
                }
                .memoryCache {
                    MemoryCache.Builder(this@MainActivity)
                        .maxSizePercent(0.25)
                        .build()
                }
                .diskCache {
                    DiskCache.Builder()
                        .directory(cacheDir.resolve("image_cache"))
                        .maxSizeBytes(256L * 1024 * 1024)
                        .build()
                }
                .crossfade(220)
                .build()
        )
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(background = Bg, primary = UiPresetState.config.accent, surface = Panel)) {
                ClypzoTvApp()
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ClypzoTvApp() {
    val context = LocalContext.current
    val store = remember { Store(context) }
    // Restore the persisted interface preset before first render.
    remember { UiPresetState.apply(store.uiPreset); true }
    var preset by remember { mutableStateOf(store.uiPreset) }
    val accent = UiPresets.configFor(preset).accent
    var screen by remember { mutableStateOf(Screen.Home) }
    // JSON-configurable sections/Home rows/OTT: bundled or last cached
    // remote copy first, then refreshed from GitHub in the background
    // so the owner can change them without an app update.
    var config by remember { mutableStateOf(TvConfigLoader.initial(context)) }
    LaunchedEffect(Unit) {
        TvConfigLoader.fetchRemote(context)?.let { remote ->
            if (remote.signature != config.signature) config = remote
        }
    }
    // Direct in-app update: check tv-update.json once at launch.
    // A newer manifest versionCode opens the Update Available
    // dialog (below) in the active theme's colours -- Update Now
    // downloads and installs right here, Later dismisses it for
    // this session and Settings can reopen the same dialog. The
    // same versionCode as the installed app correctly shows
    // nothing. (Md.'s TV photo, 2026-12-30: the old banner only
    // told him to go to Settings; he wants the demo's direct
    // screen in whichever theme is active.)
    var updateInfo by remember { mutableStateOf<TvUpdateInfo?>(null) }
    var updateDialogVisible by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        runCatching { UpdateChecker.check() }.onSuccess { info ->
            if (info.isNewer && info.apkUrl.isNotBlank()) {
                updateInfo = info
                updateDialogVisible = true
            }
        }
    }
    // Hoisted browse cache: tab/section/filter/scroll/focus survive
    // Detail, Player and See All, so Back returns with no refetch.
    val browse = remember { BrowseCache() }
    var seeAll by remember { mutableStateOf<SeeAllRequest?>(null) }
    var detail by remember { mutableStateOf<ContentDetail?>(null) }
    var playRequest by remember { mutableStateOf<PlayRequest?>(null) }
    var loadingDetail by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    // Cinematic opening splash in the active theme's colours; Home
    // loads behind it and initial focus waits until it finishes.
    var showSplash by remember { mutableStateOf(true) }
    // Deterministic focus entry/exit between navigation and content.
    // Geometry-only D-pad search from the overlay nav could not reach
    // the content below it (focus on the Home tab, Down did nothing --
    // Md.'s TV, 2026-12-30), so nav exit keys and hero Up/Down move
    // focus explicitly through these requesters instead.
    val contentEntryFocus = remember { FocusRequester() }
    val navFocus = remember { FocusRequester() }

    fun exitNavToContent() {
        scope.launch {
            if (screen == Screen.Home && seeAll == null) {
                // Hero Play is the Home entry; it is disposed while the
                // list is scrolled deep, so return to the top first --
                // Down from the Home tab always lands on Play.
                runCatching { browse.home.listState.scrollToItem(0) }
            }
            restoreFocus(contentEntryFocus)
        }
    }

    fun openDetail(item: ContentSummary) {
        // Detail cache: a title opened once this session reopens
        // instantly, with its season/focus state intact.
        browse.detailByKey[item.cardKey()]?.let {
            detail = it
            error = null
            return
        }
        loadingDetail = true; error = null
        scope.launch {
            catching { ApiClient.detail(item.type, item.id) }
                .onSuccess {
                    browse.rememberDetail(it)
                    detail = it
                }
                .onFailure { error = it.message ?: "Could not load this title" }
            loadingDetail = false
        }
    }

    fun selectScreen(next: Screen) {
        // Seed the tab's current section from already-loaded titles so
        // it renders instantly while the full catalog loads behind it.
        when (next) {
            Screen.Drama -> browse.seedTab("drama", config.sectionsFor("drama"))
            Screen.Series -> browse.seedTab("series", config.sectionsFor("series"))
            Screen.Movies -> browse.seedTab("movies", config.sectionsFor("movies"))
            Screen.Anime -> browse.seedTab("anime", config.sectionsFor("anime"))
            else -> Unit
        }
        screen = next
        seeAll = null
    }

    fun openSeeAll(request: SeeAllRequest) {
        // Seed from the Home row that was on screen + the shared pool.
        browse.seedSeeAll(request)
        if (request.fromOtt) {
            // OTT page always opens at the top, focus on the first
            // title -- not wherever a previous visit left it.
            val ottState = browse.resetOttOpen(request)
            scope.launch { runCatching { ottState.gridState.scrollToItem(0) } }
        }
        seeAll = request
    }

    fun play(detailValue: ContentDetail, episode: Episode?) {
        val url = episode?.m3u8Url ?: detailValue.movieM3u8Url
        if (url.isBlank()) { error = "No playable stream for this title yet"; return }
        val saved = store.progressFor(
            detailValue.summary.type, detailValue.summary.id,
            episode?.season ?: 1, episode?.number ?: 0,
        )
        // Remember the episode actually playing (auto-next / picker
        // included) so player Back refocuses it on the detail screen.
        if (episode != null) {
            val detailState = browse.detailState(detailValue)
            detailState.season = episode.season
            detailState.focusedKey = "episode:${episode.season}:${episode.number}"
        }
        playRequest = PlayRequest(detailValue, episode, url, saved?.positionMs ?: 0)
    }

    BackHandler(enabled = playRequest == null && detail != null) { detail = null }
    // Responsive density: metrics follow the actual TV window size.
    BoxWithConstraints(Modifier.fillMaxSize()) {
    val layout = remember(maxWidth, maxHeight, preset) {
        tvLayoutMetrics(maxWidth.value, maxHeight.value, preset)
    }
    CompositionLocalProvider(
        LocalTvLayout provides layout,
        LocalBringIntoViewSpec provides TvPivotSpec,
    ) {
    BackHandler(enabled = playRequest == null && detail == null && seeAll != null) { seeAll = null }
    BackHandler(enabled = playRequest == null && detail == null && seeAll == null && screen != Screen.Home) { screen = Screen.Home }

    Box(Modifier.fillMaxSize().background(Bg)) {
        when {
            playRequest != null -> {
                val req = playRequest!!
                TvPlayer(
                    request = req, accent = accent, autoNext = store.autoNext,
                    defaults = PlayerDefaults.from(store),
                    onProgress = { pos, dur ->
                        store.saveProgress(
                            ProgressItem(
                                req.detail.summary.type, req.detail.summary.id,
                                req.detail.summary.title, req.detail.summary.poster,
                                req.detail.summary.backdrop, req.episode?.season ?: 1,
                                req.episode?.number ?: 0, pos, dur, System.currentTimeMillis(),
                            )
                        )
                    },
                    onNextEpisode = {
                        val current = req.episode
                        val next = if (current == null) null else req.detail.episodes
                            .filter { it.m3u8Url.isNotBlank() }
                            .sortedWith(compareBy({ it.season }, { it.number }))
                            .firstOrNull { it.season > current.season || (it.season == current.season && it.number > current.number) }
                        if (next != null) play(req.detail, next) else playRequest = null
                    },
                    onBack = { playRequest = null },
                    onPlayEpisode = { ep -> play(req.detail, ep) },
                    onSubtitleStyleChange = { size, position ->
                        store.subtitleSize = size
                        store.subtitlePosition = position
                    },
                )
            }
            detail != null -> {
                val currentDetail = detail!!
                // Keyed by title id: opening a related title starts a
                // fresh detail; returning from the player keeps the
                // hoisted season/focus state for this title.
                key(currentDetail.summary.cardKey()) {
                    DetailScreen(
                        detail = currentDetail, accent = accent, store = store,
                        state = browse.detailState(currentDetail), browse = browse,
                        onPlay = { ep -> play(currentDetail, ep) },
                        onOpenRelated = { openDetail(it) },
                        onBack = { detail = null },
                    )
                }
            }
            else -> {
              val content: @Composable () -> Unit = {
                Box(Modifier.fillMaxSize()) {
                    val seeAllRequest = seeAll
                    if (seeAllRequest != null) {
                        CategoryScreen(
                            title = seeAllRequest.title,
                            type = seeAllRequest.type,
                            sections = listOf(seeAllRequest.section),
                            state = browse.seeAll(seeAllRequest.key),
                            accent = accent,
                            onOpen = ::openDetail,
                            entryFocus = contentEntryFocus,
                            fixedSection = seeAllRequest.section,
                            onBack = { seeAll = null },
                        )
                    } else when (screen) {
                        Screen.Home -> HomeScreen(
                            accent, store, config, browse.home,
                            onOpen = ::openDetail,
                            onSeeAll = { openSeeAll(it) },
                            entryFocus = contentEntryFocus,
                            entryEnabled = !showSplash,
                            onFocusNav = {
                                scope.launch { restoreFocus(navFocus) }
                            },
                        )
                        Screen.Drama -> CategoryScreen(
                            "Drama", "drama", config.sectionsFor("drama"),
                            browse.tab("drama"), accent, onOpen = ::openDetail,
                            entryFocus = contentEntryFocus,
                        )
                        Screen.Series -> CategoryScreen(
                            "Series", "series", config.sectionsFor("series"),
                            browse.tab("series"), accent, onOpen = ::openDetail,
                            entryFocus = contentEntryFocus,
                        )
                        Screen.Movies -> CategoryScreen(
                            "Movies", "movies", config.sectionsFor("movies"),
                            browse.tab("movies"), accent, onOpen = ::openDetail,
                            entryFocus = contentEntryFocus,
                        )
                        Screen.Anime -> CategoryScreen(
                            "Anime", "anime", config.sectionsFor("anime"),
                            browse.tab("anime"), accent, onOpen = ::openDetail,
                            entryFocus = contentEntryFocus,
                        )
                        Screen.Search -> TvSearchScreen(accent, browse.search, contentEntryFocus, onOpen = ::openDetail)
                        Screen.Watchlist -> TvWatchlistScreen(accent, store, browse.watchlist, contentEntryFocus, onOpen = ::openDetail)
                        Screen.Settings -> TvSettingsScreen(
                            accent, store, preset, contentEntryFocus,
                            onOpenUpdate = { info ->
                                updateInfo = info
                                updateDialogVisible = true
                            },
                        ) { next ->
                            preset = next
                            store.uiPreset = next
                            UiPresetState.apply(next)
                        }
                    }
                }
              }
              // Navigation is an overlay in every preset, so focus
              // moving into/out of it never pushes the page:
              // Ambient Glass = floating top text pill, Cinema Dark =
              // expanding left rail, Otaku Grid = slim icon rail.
              // Browse/detail/player state lives above this, so
              // switching presets keeps tab and backstack.
              CompositionLocalProvider(LocalUiPreset provides UiPresets.configFor(preset)) {
                Box(Modifier.fillMaxSize()) {
                    // iOS-like screen transition: soft fade + rise,
                    // draw-only, content composed once (no duplicate
                    // focusables, no layout movement).
                    val transition = remember(screen, seeAll) { Animatable(0f) }
                    LaunchedEffect(screen, seeAll) {
                        transition.animateTo(1f, TvMotion.screenSpring())
                    }
                    Box(
                        Modifier.fillMaxSize()
                            .padding(start = if (layout.navOnRight) 0.dp else layout.menuWidth, end = if (layout.navOnRight) layout.menuWidth else 0.dp)
                            .graphicsLayer {
                                alpha = 0.35f + 0.65f * transition.value
                                translationY = (1f - transition.value) * 36f
                            }
                    ) { content() }
                    TvNavigation(
                        screen, accent, preset, navFocus,
                        onExitToContent = { exitNavToContent() },
                    ) { selectScreen(it) }
                }
              }
            }
        }
        // Direct Update Available dialog, themed by the active
        // preset. It waits for the splash to finish and never
        // interrupts the player or a detail page: if the launch
        // check lands late, it appears on return to browsing.
        val pendingUpdate = updateInfo
        if (updateDialogVisible && pendingUpdate != null && !showSplash &&
            playRequest == null && detail == null
        ) {
            TvUpdateDialog(
                info = pendingUpdate,
                config = UiPresets.configFor(preset),
                onLater = {
                    updateDialogVisible = false
                    scope.launch { restoreFocus(contentEntryFocus) }
                },
            )
        }
        if (loadingDetail) {
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.55f)), contentAlignment = Alignment.Center) {
                TvLoading()
            }
        }
        error?.let { message ->
            Box(Modifier.fillMaxSize().padding(48.dp), contentAlignment = Alignment.BottomCenter) {
                Row(
                    Modifier.background(Color(0xFF3A1518), RoundedCornerShape(presetCorner(14.dp))).padding(20.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(message, color = Color.White, fontSize = 17.sp)
                    Spacer(Modifier.width(20.dp))
                    PlayerButton("OK", accent) { error = null }
                }
            }
        }
        if (showSplash) {
            TvSplash(UiPresets.configFor(preset)) {
                showSplash = false
                // If an update dialog is waiting behind the splash,
                // it takes focus itself; do not yank focus to Home.
                if (updateInfo == null || !updateDialogVisible) {
                    scope.launch { restoreFocus(contentEntryFocus) }
                }
            }
        }
    }
    }
    }
}

private data class NavItem(val screen: Screen, val label: String, val icon: androidx.compose.ui.graphics.vector.ImageVector)

private val NavItems = listOf(
    NavItem(Screen.Home, "Home", Icons.Rounded.Home),
    NavItem(Screen.Drama, "Drama", Icons.Rounded.TheaterComedy),
    NavItem(Screen.Series, "Series", Icons.Rounded.LiveTv),
    NavItem(Screen.Movies, "Movies", Icons.Rounded.Movie),
    NavItem(Screen.Anime, "Anime", Icons.Rounded.Animation),
    NavItem(Screen.Search, "Search", Icons.Rounded.Search),
    NavItem(Screen.Watchlist, "My List", Icons.Rounded.Bookmark),
    NavItem(Screen.Settings, "Settings", Icons.Rounded.Settings),
)

/**
 * Pivot scrolling: the focused card parks at a fixed anchor and the
 * content glides under it (tvOS/iOS feel), instead of the default
 * minimum-scroll that leaves focus at the screen edge and shifts the
 * whole page by one card on every D-pad press.
 */
@OptIn(ExperimentalFoundationApi::class)
private object TvPivotSpec : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
        val margin = containerSize * 0.04f
        return when {
            // Already fully visible: never scroll. The old centre
            // pivot demanded an impossible negative scroll for
            // left/top items (first card centre vs 32% pivot at
            // scroll 0); the cancelled request could abort the
            // parent LazyColumn scroll, so Home rows below the
            // hero never came into composition and D-pad Down
            // went dead (Md.'s TV video, 2026-12-30).
            offset >= margin && offset + size <= containerSize - margin -> 0f
            // Above/left of the viewport: minimal scroll back.
            offset < margin -> offset - margin
            // Below/right: park the item at the 30% pivot so the
            // next row/card is already partly visible.
            else -> offset - minOf(containerSize * 0.30f, containerSize - size - margin)
                .coerceAtLeast(margin)
        }
    }
}

/**
 * Detail page only: scroll the minimum needed, and not at all when
 * the focused button is already fully visible. The pivot spec above
 * dragged the whole detail page up on entry so Play parked at 32%
 * of the screen and Back/title were cut off at the top (Md.'s TV
 * video, 2026-12-30) -- detail must open at the very top with Play
 * focused and Back visible. Horizontal rows inside detail keep the
 * pivot spec via their own provider.
 */
@OptIn(ExperimentalFoundationApi::class)
private object TvDetailSpec : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
        val margin = containerSize * 0.04f
        return when {
            offset < margin -> offset - margin
            offset + size > containerSize - margin ->
                offset + size - (containerSize - margin)
            else -> 0f
        }
    }
}

/**
 * Preset navigation, always an overlay so it never pushes content:
 * Ambient Glass floats a text pill at the top (the settled look),
 * Cinema Dark expands its left rail with labels on focus, Otaku Grid
 * keeps a slim icon rail. Bar/rail size changes are draw-only or
 * overlay-only; the page underneath never moves.
 */
@Composable
private fun BoxScope.TvNavigation(
    current: Screen,
    accent: Color,
    preset: UiPreset,
    navFocus: FocusRequester,
    onExitToContent: () -> Unit,
    onSelect: (Screen) -> Unit,
) {
    when (preset) {
        UiPreset.AMBIENT_GLASS -> TopTextNav(current, accent, navFocus, onExitToContent, onSelect)
        UiPreset.CINEMA_DARK -> LeftRailNav(current, accent, expandable = true, navFocus, onExitToContent, onSelect)
        UiPreset.OTAKU_GRID -> LeftRailNav(current, accent, expandable = false, navFocus, onExitToContent, onSelect)
        UiPreset.REGAL_GOLD -> BottomDockNav(current, accent, navFocus, onExitToContent, onSelect)
        UiPreset.AURORA_WAVE -> RightRailNav(current, accent, navFocus, onExitToContent, onSelect)
        UiPreset.NEON_ARCADE -> TopStripNav(current, accent, navFocus, onExitToContent, onSelect)
    }
}

/**
 * Explicit nav -> content focus exit for one D-pad direction.
 * Geometry-only focus search from the overlay navigation did not
 * reliably reach the content (focus on the Home tab, D-pad Down,
 * indicator stayed -- Md.'s TV, 2026-12-30): the content entry is
 * a lazy-list item that may be disposed or far from the nav item's
 * beam. Consuming the exit key and requesting the entry focus
 * directly always lands the indicator in the page.
 */
private fun Modifier.navExitKey(key: Key, onExit: () -> Unit): Modifier =
    onPreviewKeyEvent { event ->
        if (event.type == KeyEventType.KeyDown && event.key == key) {
            onExit()
            true
        } else {
            false
        }
    }

/** Ambient Glass: floating centered glass pill with text labels. */
@Composable
private fun BoxScope.TopTextNav(current: Screen, accent: Color, navFocus: FocusRequester, onExitToContent: () -> Unit, onSelect: (Screen) -> Unit) {
    Row(
        Modifier.align(Alignment.TopCenter)
            .padding(top = 18.dp)
            .shadow(24.dp, RoundedCornerShape(50))
            .background(Color(0xD90D1321), RoundedCornerShape(50))
            .border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(50))
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(
            Modifier.size(40.dp).background(accent, RoundedCornerShape(50)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Rounded.PlayArrow, contentDescription = "Clypzo TV",
                tint = Color.Black, modifier = Modifier.size(24.dp))
        }
        Spacer(Modifier.width(6.dp))
        NavItems.forEach { item ->
            TopNavItem(
                item, selected = current == item.screen, accent = accent,
                modifier = Modifier
                    .then(
                        if (current == item.screen) {
                            Modifier.focusRequester(navFocus)
                        } else Modifier
                    )
                    .navExitKey(Key.DirectionDown, onExitToContent),
            ) {
                onSelect(item.screen)
            }
        }
    }
}

@Composable
private fun TopNavItem(item: NavItem, selected: Boolean, accent: Color, modifier: Modifier = Modifier, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        if (focused) 1.05f else 1f, TvMotion.focusSpring(), label = "topNavScale",
    )
    val background by animateColorAsState(
        when {
            focused -> Color.White
            selected -> accent.copy(alpha = 0.28f)
            else -> Color.Transparent
        },
        TvMotion.fade(), label = "topNavBackground",
    )
    Box(
        modifier.height(42.dp)
            .graphicsLayer(scaleX = scale, scaleY = scale)
            .background(background, RoundedCornerShape(50))
            .border(
                1.dp,
                if (selected && !focused) accent.copy(alpha = 0.65f) else Color.Transparent,
                RoundedCornerShape(50),
            )
            .onFocusChanged { focused = it.isFocused }
            .tvClickable { onClick() }
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            item.label,
            color = when {
                focused -> Color.Black
                selected -> accent
                else -> Color.White.copy(alpha = 0.88f)
            },
            fontSize = 16.sp,
            fontWeight = if (selected || focused) FontWeight.Bold else FontWeight.SemiBold,
            maxLines = 1,
        )
    }
}


/** Regal Theatre: centered bottom dock, icon over label, gold capsule. */
@Composable
private fun BoxScope.BottomDockNav(current: Screen, accent: Color, navFocus: FocusRequester, onExitToContent: () -> Unit, onSelect: (Screen) -> Unit) {
    Row(
        Modifier.align(Alignment.BottomCenter)
            .padding(bottom = 16.dp)
            .shadow(24.dp, RoundedCornerShape(28.dp))
            .background(Color(0xE62A1218), RoundedCornerShape(28.dp))
            .border(1.dp, accent.copy(alpha = 0.45f), RoundedCornerShape(28.dp))
            .padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        NavItems.forEach { item ->
            var focused by remember(item.screen) { mutableStateOf(false) }
            val selected = current == item.screen
            Column(
                Modifier.width(86.dp)
                    .then(
                        if (selected) Modifier.focusRequester(navFocus) else Modifier
                    )
                    .navExitKey(Key.DirectionUp, onExitToContent)
                    .background(
                        when {
                            focused -> accent
                            selected -> accent.copy(alpha = 0.22f)
                            else -> Color.Transparent
                        },
                        RoundedCornerShape(20.dp),
                    )
                    .onFocusChanged { focused = it.isFocused }
                    .tvClickable { onSelect(item.screen) }
                    .padding(vertical = 7.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(item.icon, contentDescription = item.label,
                    tint = if (focused) Color.Black else if (selected) accent else Color.White.copy(alpha = 0.88f),
                    modifier = Modifier.size(24.dp))
                Text(item.label, fontSize = 12.sp, maxLines = 1,
                    fontWeight = if (selected || focused) FontWeight.Bold else FontWeight.SemiBold,
                    color = if (focused) Color.Black else if (selected) accent else Color.White.copy(alpha = 0.88f))
            }
        }
    }
}

/** Aurora Wave: right-side rail with icon + label always visible. */
@Composable
private fun BoxScope.RightRailNav(current: Screen, accent: Color, navFocus: FocusRequester, onExitToContent: () -> Unit, onSelect: (Screen) -> Unit) {
    Column(
        Modifier.align(Alignment.CenterEnd)
            .padding(end = 14.dp, top = 18.dp, bottom = 18.dp)
            .width(122.dp).fillMaxHeight()
            .shadow(20.dp, RoundedCornerShape(32.dp))
            .background(Color(0xD9071F2A), RoundedCornerShape(32.dp))
            .border(1.dp, accent.copy(alpha = 0.35f), RoundedCornerShape(32.dp))
            .padding(vertical = 16.dp, horizontal = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            Modifier.size(48.dp).align(Alignment.CenterHorizontally)
                .background(accent, RoundedCornerShape(50)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Rounded.PlayArrow, contentDescription = "Clypzo TV",
                tint = Color.Black, modifier = Modifier.size(28.dp))
        }
        Spacer(Modifier.height(6.dp))
        NavItems.forEach { item ->
            var focused by remember(item.screen) { mutableStateOf(false) }
            val selected = current == item.screen
            Row(
                Modifier.fillMaxWidth().height(46.dp)
                    .then(
                        if (selected) Modifier.focusRequester(navFocus) else Modifier
                    )
                    .navExitKey(Key.DirectionLeft, onExitToContent)
                    .background(
                        when {
                            focused -> accent
                            selected -> accent.copy(alpha = 0.20f)
                            else -> Color.Transparent
                        },
                        RoundedCornerShape(50),
                    )
                    .onFocusChanged { focused = it.isFocused }
                    .tvClickable { onSelect(item.screen) }
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(item.icon, contentDescription = item.label,
                    tint = if (focused) Color.Black else if (selected) accent else Color.White.copy(alpha = 0.9f),
                    modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(8.dp))
                Text(item.label, fontSize = 14.sp, maxLines = 1,
                    fontWeight = if (selected || focused) FontWeight.Bold else FontWeight.SemiBold,
                    color = if (focused) Color.Black else if (selected) accent else Color.White.copy(alpha = 0.9f))
            }
        }
    }
}

/** Neon Arcade: full-width top strip, logo left, underline indicator. */
@Composable
private fun BoxScope.TopStripNav(current: Screen, accent: Color, navFocus: FocusRequester, onExitToContent: () -> Unit, onSelect: (Screen) -> Unit) {
    val cfg = UiPresetState.config
    Row(
        Modifier.align(Alignment.TopCenter).fillMaxWidth().height(62.dp)
            .background(Color(0xE61B1035))
            .border(1.dp, accent.copy(alpha = 0.35f))
            .padding(horizontal = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Box(
            Modifier.size(38.dp).background(accent, RoundedCornerShape(8.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Rounded.PlayArrow, contentDescription = "Clypzo TV",
                tint = Color.Black, modifier = Modifier.size(24.dp))
        }
        Text("CLYPZO", color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Black)
        Spacer(Modifier.width(12.dp))
        NavItems.forEach { item ->
            var focused by remember(item.screen) { mutableStateOf(false) }
            val selected = current == item.screen
            Column(
                Modifier
                    .then(
                        if (selected) Modifier.focusRequester(navFocus) else Modifier
                    )
                    .navExitKey(Key.DirectionDown, onExitToContent)
                    .background(
                        if (focused) accent else Color.Transparent,
                        RoundedCornerShape(6.dp),
                    )
                    .onFocusChanged { focused = it.isFocused }
                    .tvClickable { onSelect(item.screen) }
                    .padding(horizontal = 9.dp, vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(item.label.uppercase(), fontSize = 13.sp, maxLines = 1,
                    fontWeight = FontWeight.Bold,
                    color = when {
                        focused -> Color.Black
                        selected -> cfg.secondaryAccent
                        else -> Color.White.copy(alpha = 0.85f)
                    })
                Spacer(Modifier.height(3.dp))
                Box(
                    Modifier.width(26.dp).height(3.dp).background(
                        when {
                            focused -> Color.Black
                            selected -> accent
                            else -> Color.Transparent
                        },
                        RoundedCornerShape(50),
                    )
                )
            }
        }
    }
}

/**
 * Cinema Dark / Otaku Grid left rail. Cinema expands with labels
 * while it holds focus; the expansion overlays content (fixed content
 * inset), so the page never shifts sideways.
 */
@Composable
private fun BoxScope.LeftRailNav(
    current: Screen,
    accent: Color,
    expandable: Boolean,
    navFocus: FocusRequester,
    onExitToContent: () -> Unit,
    onSelect: (Screen) -> Unit,
) {
    var railFocused by remember { mutableStateOf(false) }
    val expanded = expandable && railFocused
    val railWidth by animateDpAsState(
        if (expanded) 216.dp else 76.dp, TvMotion.panelSpring(), label = "railWidth",
    )
    val cfg = UiPresetState.config
    Column(
        Modifier.align(Alignment.CenterStart)
            .padding(start = 14.dp, top = 18.dp, bottom = 18.dp)
            .width(railWidth).fillMaxHeight()
            .shadow(20.dp, RoundedCornerShape(presetCorner(28.dp)))
            .background(
                if (expandable) Color(0xE6161A23) else Color(0xE6121218),
                RoundedCornerShape(presetCorner(28.dp)),
            )
            .border(1.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(presetCorner(28.dp)))
            .onFocusChanged { railFocused = it.hasFocus }
            .padding(vertical = 16.dp, horizontal = 9.dp),
        horizontalAlignment = Alignment.Start,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            Modifier.padding(start = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(48.dp)
                    .background(accent, RoundedCornerShape(presetCorner(16.dp))),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.PlayArrow, contentDescription = "Clypzo TV",
                    tint = Color.Black, modifier = Modifier.size(28.dp))
            }
            if (expanded) {
                Spacer(Modifier.width(12.dp))
                Text("Clypzo TV", color = cfg.textPrimary, fontSize = 19.sp,
                    fontWeight = FontWeight.Black, maxLines = 1)
            }
        }
        Spacer(Modifier.height(6.dp))
        NavItems.forEach { item ->
            RailItem(
                item, selected = current == item.screen, accent = accent,
                expanded = expanded,
                modifier = Modifier
                    .then(
                        if (current == item.screen) {
                            Modifier.focusRequester(navFocus)
                        } else Modifier
                    )
                    .navExitKey(Key.DirectionRight, onExitToContent),
            ) { onSelect(item.screen) }
        }
    }
}

@Composable
private fun RailItem(
    item: NavItem,
    selected: Boolean,
    accent: Color,
    expanded: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val cfg = UiPresetState.config
    val scale by animateFloatAsState(
        if (focused) 1.04f else 1f, TvMotion.focusSpring(), label = "railScale",
    )
    val background by animateColorAsState(
        when {
            focused -> accent
            selected -> accent.copy(alpha = 0.22f)
            else -> Color.Transparent
        },
        TvMotion.fade(), label = "railBackground",
    )
    Row(
        modifier.fillMaxWidth().height(54.dp)
            .graphicsLayer(scaleX = scale, scaleY = scale)
            .background(background, RoundedCornerShape(presetCorner(18.dp)))
            .border(
                cfg.focusBorder,
                if (focused) Color.White else Color.Transparent,
                RoundedCornerShape(presetCorner(18.dp)),
            )
            .onFocusChanged { focused = it.isFocused }
            .tvClickable { onClick() }
            .padding(horizontal = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = item.icon,
            contentDescription = item.label,
            tint = if (focused) Color.Black else if (selected) accent else cfg.textPrimary,
            modifier = Modifier.size(29.dp),
        )
        if (expanded) {
            Spacer(Modifier.width(14.dp))
            Text(
                item.label,
                color = if (focused) Color.Black else cfg.textPrimary,
                fontSize = 17.sp,
                fontWeight = if (selected || focused) FontWeight.Bold else FontWeight.SemiBold,
                maxLines = 1,
            )
        }
    }
}

/**
 * Home rows come from the JSON config (`homeRows`): Continue Watching,
 * Browse by OTT, then Latest Movies / Drama / Series / Anime and
 * Bangla Dubbed by default -- title, order and enabled are all
 * editable without an app update. Every data row is horizontal with
 * a See All button in its header AND a See All tile at the end of
 * the row. [state] is hoisted to the app root, so Back from
 * Detail/Player/See All restores rows, hero, per-row scroll and the
 * exact focused item (row + card identity) with no refetch.
 *
 * Data rows fetch in PARALLEL and render progressively: each row is
 * put into [HomeBrowseState.rowsById] as it lands, in config order,
 * with a placeholder row holding its place until then. Leaving Home
 * mid-load cancels the fetch (cancellation is rethrown, never turned
 * into an error); returning resumes only the rows still missing.
 */
@Composable
private fun HomeScreen(
    accent: Color,
    store: Store,
    config: TvConfig,
    state: HomeBrowseState,
    onOpen: (ContentSummary) -> Unit,
    onSeeAll: (SeeAllRequest) -> Unit,
    entryFocus: FocusRequester,
    entryEnabled: Boolean,
    onFocusNav: () -> Unit,
) {
    LaunchedEffect(config.signature, state.reloadTick) {
        if (state.loaded && state.configSignature == config.signature) {
            return@LaunchedEffect
        }
        if (state.configSignature != config.signature) {
            state.rowsById.clear()
            state.hero = null
            state.loaded = false
            state.configSignature = config.signature
        }
        val pending = config.enabledHomeRows
            .filter { it.isDataRow && !state.rowsById.containsKey(it.id) }
        if (pending.isEmpty()) {
            state.loaded = true
            state.loading = false
            return@LaunchedEffect
        }
        state.loading = true
        state.error = null
        var failures = 0
        var firstError: String? = null
        try {
            coroutineScope {
                pending.map { row ->
                    async {
                        catching {
                            when (row.kind) {
                                "trending" -> ApiClient.trending(row.limit).first
                                "latest" -> ApiClient.rowContents(
                                    null, row.tags, row.filter, row.limit,
                                )
                                else -> ApiClient.rowContents(
                                    row.type.ifBlank { null },
                                    row.tags, row.filter, row.limit,
                                )
                            }
                        }.onSuccess { items ->
                            // Progressive render: this row appears now,
                            // without waiting for the slowest row.
                            state.rowsById[row.id] = HomeRowData(row, items)
                            items.forEach { state.knownItems[it.cardKey()] = it }
                            if (state.hero == null && items.isNotEmpty()) {
                                state.hero = items.first()
                            }
                        }.onFailure {
                            failures++
                            if (firstError == null) firstError = it.message
                            state.rowsById[row.id] = HomeRowData(row, emptyList())
                        }
                    }
                }.awaitAll()
            }
            if (failures == pending.size &&
                state.rowsById.values.none { it.items.isNotEmpty() }
            ) {
                // Nothing loaded at all: surface the error and forget
                // the settled empties so Retry / return refetches.
                state.error = firstError ?: "Could not load the catalog"
                pending.forEach { state.rowsById.remove(it.id) }
            } else {
                state.loaded = true
            }
        } finally {
            if (currentCoroutineContext().isActive) state.loading = false
        }
    }

    val layout = LocalTvLayout.current
    val scope = rememberCoroutineScope()
    var backdropJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    val hero = state.hero
    val progress = store.progress()
    // Idle hero rotation: latest titles cycle with a crossfade while
    // Home is at the top and focus is on the hero (or nowhere yet).
    // Browsing any row pauses it -- the focused poster owns the
    // backdrop -- and scrolling down pauses it too.
    val heroCandidates = remember(state.rowsById.values.toList()) {
        val latest = config.enabledHomeRows
            .filter { it.kind == "latest" || it.kind == "trending" }
            .flatMap { state.rowsById[it.id]?.items.orEmpty() }
        latest.distinctBy { it.cardKey() }.take(6)
    }
    val heroIdle = (state.focusedKey == null || state.focusedKey!!.startsWith("hero|")) &&
        state.listState.firstVisibleItemIndex == 0 &&
        !state.listState.isScrollInProgress
    LaunchedEffect(heroCandidates, heroIdle) {
        if (!heroIdle || heroCandidates.size < 2) return@LaunchedEffect
        while (true) {
            delay(7_000)
            state.heroIndex = (state.heroIndex + 1) % heroCandidates.size
            state.hero = heroCandidates[state.heroIndex]
        }
    }
    val restoreCardFocus = remember { FocusRequester() }
    var focusRestored by remember { mutableStateOf(false) }
    // Focus identity when this Home entry started; if the user has
    // already moved (nav pill, hero, a card) while rows were still
    // landing, a late restore must not yank focus back.
    val entryFocusedKey = remember { state.focusedKey }
    // Cold start / first visit: nothing requested focus, so it sat
    // in the nav pill (the only focusables while loading) and Down
    // landed by geometry or nowhere. Land on hero Play instead.
    LaunchedEffect(hero != null, entryEnabled) {
        if (entryEnabled && hero != null && state.focusedKey == null && !focusRestored) {
            focusRestored = true
            restoreFocus(entryFocus)
        }
    }
    // Restore the exact item left from: scroll the column to its row
    // and the row to the item (only when not already visible), then
    // retry requestFocus. Waits for the row if it is still loading.
    LaunchedEffect(state.rowsById.size) {
        if (focusRestored) return@LaunchedEffect
        if (state.focusedKey != entryFocusedKey) {
            focusRestored = true // user already moved; do not steal
            return@LaunchedEffect
        }
        val key = state.focusedKey ?: return@LaunchedEffect
        if (key.startsWith("hero|")) {
            focusRestored = true
            // Play always carries the entry requester; Details/
            // Watchlist carry the restore requester by key.
            restoreFocus(if (key == "hero|play") entryFocus else restoreCardFocus)
            return@LaunchedEffect
        }
        val rowId = key.substringBefore('|')
        val rowIndex = config.enabledHomeRows.indexOfFirst { it.id == rowId }
        if (rowIndex < 0) return@LaunchedEffect
        val row = config.enabledHomeRows[rowIndex]
        val itemIndex = when (row.kind) {
            "continue" -> progress.indexOfFirst {
                FocusKeys.homeContinue(row.id, it.type, it.id) == key
            }
            "ott" -> config.enabledOtt.indexOfFirst {
                FocusKeys.homeOtt(row.id, it.name) == key
            }
            else -> {
                val data = state.rowsById[row.id]
                    ?: return@LaunchedEffect // row still loading; retry on arrival
                when (key) {
                    FocusKeys.homeSeeAllHeader(row.id) -> -1
                    FocusKeys.homeSeeAllTile(row.id) -> data.items.size
                    else -> data.items.indexOfFirst {
                        FocusKeys.homePoster(row.id, it) == key
                    }
                }
            }
        }
        if (itemIndex < 0 && key != FocusKeys.homeSeeAllHeader(row.id)) {
            return@LaunchedEffect // item gone (config/progress changed)
        }
        focusRestored = true
        restoreFocus(restoreCardFocus) {
            val columnIndex = rowIndex + 1 // hero item sits at 0
            if (state.listState.layoutInfo.visibleItemsInfo
                    .none { it.index == columnIndex }
            ) {
                state.listState.scrollToItem(columnIndex)
            }
            if (itemIndex >= 0) {
                val rowState = state.rowState(row.id)
                if (rowState.layoutInfo.visibleItemsInfo
                        .none { it.index == itemIndex }
                ) {
                    rowState.scrollToItem(itemIndex)
                }
            }
        }
    }

    // First focusable row below the hero, for explicit D-pad Down
    // from the hero buttons: the next row may not be composed yet
    // (below the fold), so geometry search from Play found nothing
    // below and the indicator stayed put. Down now scrolls that row
    // into composition and focuses its first card by identity.
    val firstRowEntry: Pair<Int, String>? = run {
        var found: Pair<Int, String>? = null
        for ((index, row) in config.enabledHomeRows.withIndex()) {
            val key = when (row.kind) {
                "continue" -> progress.firstOrNull()?.let {
                    FocusKeys.homeContinue(row.id, it.type, it.id)
                }
                "ott" -> config.enabledOtt.firstOrNull()?.let {
                    FocusKeys.homeOtt(row.id, it.name)
                }
                else -> state.rowsById[row.id]?.items?.firstOrNull()?.let {
                    FocusKeys.homePoster(row.id, it)
                }
            }
            if (key != null) {
                found = (index + 1) to key // hero item sits at 0
                break
            }
        }
        found
    }
    fun focusFirstRow() {
        val (columnIndex, key) = firstRowEntry ?: return
        scope.launch {
            state.focusedKey = key
            if (state.listState.layoutInfo.visibleItemsInfo
                    .none { it.index == columnIndex }
            ) {
                runCatching { state.listState.scrollToItem(columnIndex) }
            }
            val rowState = state.rowState(key.substringBefore('|'))
            if (rowState.layoutInfo.visibleItemsInfo.none { it.index == 0 }) {
                runCatching { rowState.scrollToItem(0) }
            }
            restoreFocus(restoreCardFocus)
        }
    }

    // Explicit D-pad Up chain at the top of Home: Browse by OTT
    // -> Continue Watching -> hero top (Md., 2026-12-30).
    // Geometry search could not reach the hero buttons once the
    // hero item scrolled out of composition, and Up from the OTT
    // row did not reliably land on Continue Watching either, so
    // scrolling back up stopped at Browse by OTT and never
    // returned to the first Home view. Each step now scrolls the
    // column to the target row and lands by focus identity; with
    // no Continue Watching, OTT is the first row and Up goes
    // straight to hero Play.
    val firstRowId = firstRowEntry?.let {
        config.enabledHomeRows.getOrNull(it.first - 1)?.id
    }
    val continueRowIndex = config.enabledHomeRows.indexOfFirst { it.kind == "continue" }
    val ottRowIndex = config.enabledHomeRows.indexOfFirst { it.kind == "ott" }
    val continueEntryKey = if (continueRowIndex >= 0) {
        progress.firstOrNull()?.let {
            FocusKeys.homeContinue(
                config.enabledHomeRows[continueRowIndex].id, it.type, it.id,
            )
        }
    } else null
    fun focusHeroTop() {
        scope.launch {
            state.focusedKey = "hero|play"
            runCatching { state.listState.scrollToItem(0) }
            restoreFocus(entryFocus)
        }
    }
    fun focusContinueRow() {
        val key = continueEntryKey ?: return focusHeroTop()
        scope.launch {
            state.focusedKey = key
            runCatching { state.listState.scrollToItem(continueRowIndex + 1) }
            val rowState = state.rowState(key.substringBefore('|'))
            if (rowState.layoutInfo.visibleItemsInfo.none { it.index == 0 }) {
                runCatching { rowState.scrollToItem(0) }
            }
            restoreFocus(restoreCardFocus)
        }
    }
    fun Modifier.rowUp(rowId: String): Modifier {
        val rowIndex = config.enabledHomeRows.indexOfFirst { it.id == rowId }
        val target: (() -> Unit)? = when {
            // OTT with Continue Watching above it: Up lands on
            // Continue Watching first, never skips to the hero.
            rowIndex == ottRowIndex && continueEntryKey != null &&
                continueRowIndex in 0 until ottRowIndex -> ::focusContinueRow
            rowId == firstRowId -> ::focusHeroTop
            else -> null
        }
        return if (target != null) {
            this.onPreviewKeyEvent { event ->
                if (event.type == KeyEventType.KeyDown &&
                    event.key == Key.DirectionUp
                ) {
                    target()
                    true
                } else false
            }
        } else this
    }

    Box(Modifier.fillMaxSize()) {
        if (UiPresetState.config.preset == UiPreset.AMBIENT_GLASS) {
            // Pre-tinted radial gradient instead of a blur shader,
            // so older/low-RAM TVs stay smooth.
            Box(
                Modifier.fillMaxSize().background(
                    Brush.radialGradient(
                        listOf(accent.copy(alpha = 0.20f), Bg),
                        radius = 1400f,
                    )
                )
            )
        }
        hero?.let { item ->
            Crossfade(
                targetState = item,
                animationSpec = TvMotion.backdropFade(),
                label = "heroBackdrop",
            ) { current ->
                AsyncImage(
                    model = ImageRequest.Builder(LocalContext.current)
                        .data(current.backdrop.ifBlank { current.poster })
                        .size(1280, 720)
                        .crossfade(true)
                        .build(),
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop,
                )
            }
            Box(
                Modifier.fillMaxSize().background(
                    Brush.horizontalGradient(listOf(Bg, Bg.copy(alpha = 0.72f), Color.Transparent))
                )
            )
            Box(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(listOf(Color.Transparent, Bg.copy(alpha = 0.55f), Bg))
                )
            )
        }
        if (state.error != null && !state.loading &&
            state.rowsById.values.none { it.items.isNotEmpty() }
        ) {
            Column(
                Modifier.fillMaxSize().padding(56.dp),
                verticalArrangement = Arrangement.Center,
            ) {
                Text("Something went wrong", color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.Bold)
                Text(state.error.orEmpty(), color = Muted, fontSize = 17.sp)
                Spacer(Modifier.height(20.dp))
                PlayerButton("Retry", accent) {
                    state.rowsById.clear()
                    state.loaded = false
                    state.error = null
                    state.reloadTick++
                }
            }
        } else {
            LazyColumn(
                Modifier.fillMaxSize(),
                state = state.listState,
                // D-pad focus moves the list; nothing scrolls on its
                // own (no touch fling, no auto-scroll while idle).
                userScrollEnabled = false,
                contentPadding = PaddingValues(
                    start = layout.pagePadding,
                    top = layout.pagePadding + layout.topInset,
                    bottom = layout.pagePadding + layout.bottomInset,
                ),
                verticalArrangement = Arrangement.spacedBy(24.dp),
            ) {
                item {
                    val item = hero
                    if (item != null) {
                        Column(Modifier.width(layout.heroTextWidth)) {
                            Text("FEATURED", color = accent, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                            AnimatedContent(
                                targetState = item,
                                transitionSpec = {
                                    fadeIn(TvMotion.fade(500)).togetherWith(fadeOut(TvMotion.fade(350)))
                                },
                                label = "heroTitle",
                            ) { current ->
                                Column {
                                    Text(
                                        current.title, color = Color.White,
                                        fontSize = layout.heroTitleSize,
                                        lineHeight = layout.heroTitleSize * 1.08f,
                                        fontWeight = FontWeight.Black, maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.height(layout.heroTitleSize.value.dp * 2.2f),
                                    )
                                    Spacer(Modifier.height(10.dp))
                                    Text(metaLine(current), color = Muted, fontSize = 16.sp, maxLines = 1)
                                }
                            }
                            Spacer(Modifier.height(18.dp))
                            Row {
                                listOf("hero|play" to "Play", "hero|details" to "Details", "hero|watchlist" to "Watchlist")
                                    .forEachIndexed { index, (focusKey, label) ->
                                        if (index > 0) Spacer(Modifier.width(12.dp))
                                        Box(
                                            Modifier
                                                .then(
                                                    when {
                                                        // Play is the Home content
                                                        // entry (nav Down lands
                                                        // here), so it always
                                                        // carries entryFocus.
                                                        focusKey == "hero|play" ->
                                                            Modifier.focusRequester(entryFocus)
                                                        state.focusedKey == focusKey ->
                                                            Modifier.focusRequester(restoreCardFocus)
                                                        else -> Modifier
                                                    }
                                                )
                                                .onPreviewKeyEvent { event ->
                                                    when {
                                                        event.type != KeyEventType.KeyDown -> false
                                                        event.key == Key.DirectionDown &&
                                                            firstRowEntry != null -> {
                                                            focusFirstRow()
                                                            true
                                                        }
                                                        event.key == Key.DirectionUp -> {
                                                            onFocusNav()
                                                            true
                                                        }
                                                        else -> false
                                                    }
                                                }
                                                .onFocusChanged {
                                                    if (it.hasFocus) {
                                                        state.focusedKey = focusKey
                                                    }
                                                }
                                        ) {
                                            PlayerButton(
                                                label, accent,
                                                selected = label == "Watchlist" && store.isWatchlisted(item),
                                            ) {
                                                state.focusedKey = focusKey
                                                if (label == "Watchlist") {
                                                    store.toggleWatchlist(item)
                                                } else {
                                                    onOpen(item)
                                                }
                                            }
                                        }
                                    }
                            }
                        }
                    } else if (state.loading) {
                        Column(Modifier.width(layout.heroTextWidth)) {
                            Text("CLYPZO TV", color = accent, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                            Spacer(Modifier.height(10.dp))
                            Text("Loading...", color = Muted, fontSize = 20.sp)
                            Spacer(Modifier.height(90.dp))
                        }
                    }
                }
                items(config.enabledHomeRows, key = { it.id }) { row ->
                    when (row.kind) {
                        "continue" -> if (progress.isNotEmpty()) {
                            Column {
                                Text(row.title, color = Color.White, fontSize = layout.rowTitleSize, fontWeight = FontWeight.Bold)
                                Spacer(Modifier.height(12.dp))
                                LazyRow(userScrollEnabled = false, 
                                    state = state.rowState(row.id),
                                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                                    contentPadding = PaddingValues(start = 8.dp, end = layout.pagePadding),
                                ) {
                                    items(progress, key = { it.type + ":" + it.id }) { p ->
                                        val key = FocusKeys.homeContinue(row.id, p.type, p.id)
                                        ContinueCard(
                                            p, accent,
                                            modifier = Modifier.rowUp(row.id).then(
                                                if (key == state.focusedKey) {
                                                    Modifier.focusRequester(restoreCardFocus)
                                                } else Modifier
                                            ),
                                            onFocused = { state.focusedKey = key },
                                        ) {
                                            state.focusedKey = key
                                            onOpen(
                                                ContentSummary(p.title, p.id, null, p.type, p.poster, p.backdrop, 0.0, "", "", emptyList(), "", emptyList())
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        "ott" -> if (config.enabledOtt.isNotEmpty()) {
                            Column {
                                Text(row.title, color = Color.White, fontSize = layout.rowTitleSize, fontWeight = FontWeight.Bold)
                                Spacer(Modifier.height(12.dp))
                                LazyRow(userScrollEnabled = false, 
                                    state = state.rowState(row.id),
                                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                                    contentPadding = PaddingValues(start = 8.dp, end = layout.pagePadding),
                                ) {
                                    items(config.enabledOtt, key = { it.name }) { ott ->
                                        val key = FocusKeys.homeOtt(row.id, ott.name)
                                        OttCard(
                                            ott, accent,
                                            modifier = Modifier.rowUp(row.id).then(
                                                if (key == state.focusedKey) {
                                                    Modifier.focusRequester(restoreCardFocus)
                                                } else Modifier
                                            ),
                                            onFocused = { state.focusedKey = key },
                                        ) {
                                            state.focusedKey = key
                                            val section = ott.asSection()
                                            onSeeAll(
                                                SeeAllRequest(
                                                    key = section.cacheKey(null),
                                                    title = ott.name,
                                                    type = null,
                                                    section = section,
                                                    fromOtt = true,
                                                )
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        else -> {
                            val data = state.rowsById[row.id]
                            when {
                                data == null -> {
                                    // Still loading: placeholder holds the
                                    // row's place until it lands.
                                    Column {
                                        Text(row.title, color = Color.White, fontSize = layout.rowTitleSize, fontWeight = FontWeight.Bold)
                                        Spacer(Modifier.height(12.dp))
                                        LazyRow(userScrollEnabled = false, 
                                            state = state.rowState(row.id),
                                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                                            contentPadding = PaddingValues(start = 8.dp, end = layout.pagePadding),
                                        ) {
                                            items(5) { PlaceholderCard() }
                                        }
                                    }
                                }
                                data.items.isNotEmpty() -> {
                                    val openSeeAll = {
                                        val section = row.asSection()
                                        onSeeAll(
                                            SeeAllRequest(
                                                key = section.cacheKey(row.type.ifBlank { null }),
                                                title = row.title,
                                                type = row.type.ifBlank { null },
                                                section = section,
                                                seedItems = data.items,
                                            )
                                        )
                                    }
                                    Column {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            modifier = Modifier.padding(end = layout.pagePadding),
                                        ) {
                                            Text(
                                                row.title, color = Color.White, fontSize = layout.rowTitleSize,
                                                fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f),
                                            )
                                            val headerKey = FocusKeys.homeSeeAllHeader(row.id)
                                            Box(
                                                Modifier.rowUp(row.id)
                                                    .then(
                                                        if (state.focusedKey == headerKey) {
                                                            Modifier.focusRequester(restoreCardFocus)
                                                        } else Modifier
                                                    )
                                                    .onFocusChanged {
                                                        if (it.hasFocus) {
                                                            state.focusedKey = headerKey
                                                        }
                                                    }
                                            ) {
                                                PlayerButton("See All", accent) {
                                                    state.focusedKey = headerKey
                                                    openSeeAll()
                                                }
                                            }
                                        }
                                        Spacer(Modifier.height(12.dp))
                                        LazyRow(userScrollEnabled = false, 
                                            state = state.rowState(row.id),
                                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                                            contentPadding = PaddingValues(start = 8.dp, end = layout.pagePadding),
                                        ) {
                                            items(data.items, key = { it.type + ":" + it.id }) { item ->
                                                val key = FocusKeys.homePoster(row.id, item)
                                                PosterCard(
                                                    item, accent,
                                                    modifier = Modifier.rowUp(row.id).then(
                                                        if (key == state.focusedKey) {
                                                            Modifier.focusRequester(restoreCardFocus)
                                                        } else Modifier
                                                    ),
                                                    onFocused = {
                                                        state.focusedKey = key
                                                        // Backdrop (and hero)
                                                        // follows poster focus,
                                                        // debounced so fast
                                                        // scrolling does not
                                                        // flicker.
                                                        backdropJob?.cancel()
                                                        backdropJob = scope.launch {
                                                            delay(300)
                                                            if (state.focusedKey == key) {
                                                                state.hero = item
                                                            }
                                                        }
                                                    },
                                                ) { state.focusedKey = key; onOpen(item) }
                                            }
                                            // Trailing See All tile at the end
                                            // of the row, same as the header.
                                            item(key = "see-all-tile") {
                                                val tileKey = FocusKeys.homeSeeAllTile(row.id)
                                                SeeAllTile(
                                                    row.title, accent,
                                                    modifier = Modifier.rowUp(row.id).then(
                                                        if (tileKey == state.focusedKey) {
                                                            Modifier.focusRequester(restoreCardFocus)
                                                        } else Modifier
                                                    ),
                                                    onFocused = { state.focusedKey = tileKey },
                                                ) {
                                                    state.focusedKey = tileKey
                                                    openSeeAll()
                                                }
                                            }
                                        }
                                    }
                                }
                                else -> Unit // fetched, empty: row hidden
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Grey stand-in while a Home row is still loading. */
@Composable
private fun PlaceholderCard() {
    val layout = LocalTvLayout.current
    Column(Modifier.width(layout.posterWidth)) {
        Box(
            Modifier.width(layout.posterWidth).height(layout.posterHeight)
                .clip(RoundedCornerShape(presetCorner(14.dp))).background(Panel),
        )
        Spacer(Modifier.height(8.dp))
        // Same fixed text block as a real card, so rows never jump
        // when data replaces placeholders.
        Box(
            Modifier.width(layout.posterWidth * 0.8f)
                .height((layout.cardTitleSize.value * 2.5f).dp)
                .clip(RoundedCornerShape(presetCorner(7.dp))).background(Panel),
        )
        Spacer(Modifier.height(4.dp))
        Box(
            Modifier.width(layout.posterWidth * 0.5f)
                .height((layout.cardMetaSize.value * 1.35f).dp)
                .clip(RoundedCornerShape(presetCorner(6.dp))).background(Panel),
        )
    }
}

/** Trailing "See All" tile at the end of a Home data row. */
@Composable
private fun SeeAllTile(
    rowTitle: String,
    accent: Color,
    modifier: Modifier = Modifier,
    onFocused: () -> Unit = {},
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val layout = LocalTvLayout.current
    val scale by animateFloatAsState(if (focused) UiPresetState.config.focusScale else 1f, TvMotion.focusSpring(), label = "seeAllScale")
    Column(
        modifier.width(layout.posterWidth)
            .graphicsLayer(scaleX = scale, scaleY = scale)
            .onFocusChanged { focused = it.isFocused; if (it.isFocused) onFocused() }
            .tvClickable { onClick() },
    ) {
        Box(
            Modifier.width(layout.posterWidth).height(layout.posterHeight)
                .clip(RoundedCornerShape(presetCorner(14.dp)))
                .background(if (focused) accent else Panel)
                .border(3.dp, if (focused) Color.White else Color.Transparent, RoundedCornerShape(presetCorner(14.dp))),
            contentAlignment = Alignment.Center,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    ">",
                    color = if (focused) Color.Black else accent,
                    fontSize = 40.sp, fontWeight = FontWeight.Black,
                )
                Text(
                    "See All",
                    color = if (focused) Color.Black else Color.White,
                    fontSize = 18.sp, fontWeight = FontWeight.Bold,
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            "See All",
            color = if (focused) accent else Color.White,
            fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
        )
        Text(rowTitle, color = Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** One Browse-by-OTT platform tile: logo image when configured, else name. */
@Composable
private fun OttCard(
    ott: OttConfig,
    accent: Color,
    modifier: Modifier = Modifier,
    onFocused: () -> Unit = {},
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val layout = LocalTvLayout.current
    val scale by animateFloatAsState(if (focused) UiPresetState.config.focusScale else 1f, TvMotion.focusSpring(), label = "ottScale")
    Box(
        modifier.width(layout.ottWidth).height(layout.ottHeight)
            .graphicsLayer(scaleX = scale, scaleY = scale)
            .clip(RoundedCornerShape(presetCorner(16.dp)))
            .background(if (focused) accent else Panel)
            .border(3.dp, if (focused) Color.White else Color.Transparent, RoundedCornerShape(presetCorner(16.dp)))
            .onFocusChanged { focused = it.isFocused; if (it.isFocused) onFocused() }
            .tvClickable { onClick() }
            .padding(16.dp),
        contentAlignment = Alignment.Center,
    ) {
        if (ott.logo.isNotBlank()) {
            AsyncImage(
                model = ott.logo, contentDescription = ott.name,
                modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Fit,
            )
        } else {
            Text(
                ott.name,
                color = if (focused) Color.Black else Color.White,
                fontSize = 21.sp, fontWeight = FontWeight.Black,
                maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}


/**
 * Full-screen backdrop that follows poster focus (Md.'s request,
 * 2026-12-30): as D-pad focus scrolls across posters, the backdrop
 * crossfades to the focused title. Debounced 300ms so rapid
 * scrolling does not flicker through every poster, and dimmed with
 * gradients so titles/cards stay readable.
 */
@Composable
internal fun TvFocusBackdrop(item: ContentSummary?) {
    var shown by remember { mutableStateOf<ContentSummary?>(null) }
    LaunchedEffect(item?.cardKey()) {
        if (item == null) return@LaunchedEffect
        delay(300)
        shown = item
    }
    val current = shown ?: return
    Crossfade(
        targetState = current,
        animationSpec = TvMotion.backdropFade(),
        label = "focusBackdrop",
    ) { target ->
        AsyncImage(
            model = ImageRequest.Builder(LocalContext.current)
                .data(target.backdrop.ifBlank { target.poster })
                .size(1280, 720)
                .crossfade(true)
                .build(),
            contentDescription = null,
            modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop,
        )
    }
    Box(
        Modifier.fillMaxSize().background(
            Brush.horizontalGradient(listOf(Bg, Bg.copy(alpha = 0.82f), Bg.copy(alpha = 0.45f)))
        )
    )
    Box(
        Modifier.fillMaxSize().background(
            Brush.verticalGradient(listOf(Bg.copy(alpha = 0.35f), Bg.copy(alpha = 0.72f), Bg))
        )
    )
}

/**
 * Catalog card, shaped by the active preset:
 * - Cinema Dark: portrait poster shelf card; focused card previews
 *   genre metadata inline.
 * - Ambient Glass: original vertical TMDB/IMDb poster card with a
 *   frosted-glass border; 16:9 artwork is reserved for hero and
 *   Continue Watching only.
 * - Otaku Grid: compact portrait poster with corner badges drawn
 *   strictly from existing metadata (SUB/DUB/quality/rating) --
 *   missing fields show no badge, nothing is hardcoded.
 * No poster quality badge in Cinema/Ambient (settled rule); the
 * Otaku preset's HD/4K badge is the prompt's explicit exception.
 */
@Composable
internal fun PosterCard(
    item: ContentSummary,
    accent: Color,
    modifier: Modifier = Modifier,
    fillWidth: Boolean = false,
    onFocused: () -> Unit = {},
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val layout = LocalTvLayout.current
    val cfg = UiPresetState.config
    val scale by animateFloatAsState(
        if (focused) cfg.focusScale else 1f, TvMotion.focusSpring(), label = "posterScale",
    )
    val borderColor by animateColorAsState(
        when {
            focused -> accent
            cfg.preset == UiPreset.AMBIENT_GLASS -> Color.White.copy(alpha = 0.16f)
            cfg.preset == UiPreset.REGAL_GOLD -> accent.copy(alpha = 0.40f)
            cfg.preset == UiPreset.AURORA_WAVE -> accent.copy(alpha = 0.30f)
            cfg.preset == UiPreset.NEON_ARCADE -> accent.copy(alpha = 0.55f)
            else -> Color.Transparent
        },
        TvMotion.focusSpring(), label = "posterBorder",
    )
    val cardWidth = when (cfg.cardStyle) {
        TvCardStyle.COMPACT_POSTER_GRID, TvCardStyle.NEON_POSTER -> layout.posterWidth * 0.94f
        TvCardStyle.REGAL_POSTER -> layout.posterWidth * 1.04f
        else -> layout.posterWidth
    }
    Column(
        modifier
            .then(if (fillWidth) Modifier.fillMaxWidth() else Modifier.width(cardWidth))
            .onFocusChanged { focused = it.isFocused; if (it.isFocused) onFocused() }
            .tvClickable { onClick() },
    ) {
        Box(
            Modifier.fillMaxWidth()
                .aspectRatio(2f / 3f)
                // Draw-only focus lift on the artwork alone: text
                // never shimmers and layout never moves.
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    shadowElevation = if (focused) 28f else 0f
                    shape = RoundedCornerShape(presetCorner(14.dp))
                    clip = true
                }
                .background(Panel)
                .border(
                    cfg.focusBorder,
                    borderColor, RoundedCornerShape(presetCorner(14.dp)),
                ),
        ) {
            AsyncImage(
                model = ImageRequest.Builder(LocalContext.current)
                    .data(item.poster.ifBlank { item.backdrop })
                    .size(360, 540)
                    .crossfade(true)
                    .build(),
                contentDescription = item.title,
                modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop,
            )
            if (cfg.preset == UiPreset.OTAKU_GRID) {
                val badges = buildList {
                    if (item.subtitles.isNotEmpty()) add("SUB")
                    if (item.tags.any { it.contains("dub", ignoreCase = true) }) add("DUB")
                    val q = item.quality.uppercase()
                    when {
                        q.contains("2160") || q.contains("4K") -> add("4K")
                        q.contains("1080") || q.contains("HD") -> add("HD")
                    }
                    if (item.rating > 0) add("\u2605 " + String.format("%.1f", item.rating))
                }
                if (badges.isNotEmpty()) {
                    Row(
                        Modifier.align(Alignment.TopStart).padding(6.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        badges.take(3).forEachIndexed { index, badge ->
                            Text(
                                badge,
                                color = if (index == 0) Color.Black else cfg.secondaryAccent,
                                fontSize = 10.sp, fontWeight = FontWeight.Black,
                                modifier = Modifier
                                    .background(
                                        if (index == 0) accent else Color.Black.copy(alpha = 0.72f),
                                        RoundedCornerShape(presetCorner(6.dp)),
                                    )
                                    .padding(horizontal = 5.dp, vertical = 2.dp),
                            )
                        }
                    }
                }
            }
            // New-preset corner items, from real metadata only:
            // Regal = gold rating pill, Aurora = year pill,
            // Neon = SUB/DUB chips.
            when (cfg.preset) {
                UiPreset.REGAL_GOLD -> if (item.rating > 0) {
                    Text(
                        "\u2605 " + String.format("%.1f", item.rating),
                        color = Color.Black, fontSize = 11.sp, fontWeight = FontWeight.Black,
                        modifier = Modifier.align(Alignment.TopEnd).padding(6.dp)
                            .background(accent, RoundedCornerShape(50))
                            .padding(horizontal = 7.dp, vertical = 2.dp),
                    )
                }
                UiPreset.AURORA_WAVE -> if (item.year.isNotBlank()) {
                    Text(
                        item.year, color = Color.Black, fontSize = 11.sp,
                        fontWeight = FontWeight.Black,
                        modifier = Modifier.align(Alignment.TopStart).padding(6.dp)
                            .background(accent.copy(alpha = 0.92f), RoundedCornerShape(50))
                            .padding(horizontal = 7.dp, vertical = 2.dp),
                    )
                }
                UiPreset.NEON_ARCADE -> {
                    val chips = buildList {
                        if (item.subtitles.isNotEmpty()) add("SUB")
                        if (item.tags.any { it.contains("dub", ignoreCase = true) }) add("DUB")
                    }
                    if (chips.isNotEmpty()) {
                        Row(
                            Modifier.align(Alignment.TopStart).padding(6.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            chips.forEachIndexed { index, chip ->
                                Text(
                                    chip,
                                    color = if (index == 0) Color.Black else cfg.secondaryAccent,
                                    fontSize = 10.sp, fontWeight = FontWeight.Black,
                                    modifier = Modifier
                                        .background(
                                            if (index == 0) accent else Color.Black.copy(alpha = 0.75f),
                                            RoundedCornerShape(4.dp),
                                        )
                                        .padding(horizontal = 5.dp, vertical = 2.dp),
                                )
                            }
                        }
                    }
                }
                else -> Unit
            }
        }
        Spacer(Modifier.height(8.dp))
        // Fixed two-line title + one-line meta in every preset, so
        // row height is constant and scrolling distance never varies.
        Text(
            item.title,
            color = if (focused) accent else cfg.textPrimary,
            fontSize = layout.cardTitleSize, fontWeight = FontWeight.SemiBold,
            lineHeight = layout.cardTitleSize * 1.25f,
            minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis,
        )
        Text(
            metaLine(item), color = Muted, fontSize = layout.cardMetaSize,
            lineHeight = layout.cardMetaSize * 1.35f,
            minLines = 1, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        // Cinema Dark genre preview: space always reserved, only the
        // opacity changes on focus (no row-height jump).
        if (cfg.preset == UiPreset.CINEMA_DARK) {
            Text(
                item.genres.take(3).joinToString(" \u00B7 ").ifBlank { " " },
                color = accent.copy(alpha = if (focused) 1f else 0f),
                fontSize = layout.cardMetaSize, lineHeight = layout.cardMetaSize * 1.35f,
                minLines = 1, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun ContinueCard(
    p: ProgressItem,
    accent: Color,
    modifier: Modifier = Modifier,
    onFocused: () -> Unit = {},
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val layout = LocalTvLayout.current
    val scale by animateFloatAsState(if (focused) UiPresetState.config.focusScale else 1f, TvMotion.focusSpring(), label = "continueScale")
    Column(
        modifier.width(layout.continueWidth).graphicsLayer(scaleX = scale, scaleY = scale)
            .onFocusChanged { focused = it.isFocused; if (it.isFocused) onFocused() }
            .tvClickable { onClick() },
    ) {
        Box(
            Modifier.width(layout.continueWidth).height(layout.continueHeight)
                .clip(RoundedCornerShape(presetCorner(14.dp)))
                .background(Color(0xFF1A1E25))
                .border(3.dp, if (focused) accent else Color.Transparent, RoundedCornerShape(presetCorner(14.dp))),
        ) {
            AsyncImage(p.backdrop.ifBlank { p.poster }, contentDescription = p.title, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(5.dp).background(Color.White.copy(alpha = 0.3f))) {
                Box(Modifier.fillMaxWidth(p.fraction).fillMaxHeight().background(accent))
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(p.title, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(p.label, color = accent, fontSize = 13.sp)
    }
}

/**
 * Title detail. Keyed by title id at the call site, with season /
 * scroll / focus hoisted in [state] (per title, in the BrowseCache).
 * Every entry (first open and player Back alike) starts at the top
 * with focus on Play and NO scrolling: the retained list position is
 * reset before focus is requested, and the header is compact enough
 * that Play is already on screen, so focus never drags the page.
 * Scrolling happens only when the user browses down with the D-pad.
 *
 * Episode durations: the API duration wins; blank ones are probed
 * from the episode's m3u8 playlist (EXTINF sum) for the VISIBLE
 * season only, at most 4 probes in parallel, cached by URL in the
 * BrowseCache. Cards show "…" while probing and update one by one
 * as each probe lands.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DetailScreen(
    detail: ContentDetail,
    accent: Color,
    store: Store,
    state: DetailBrowseState,
    browse: BrowseCache,
    onPlay: (Episode?) -> Unit,
    onOpenRelated: (ContentSummary) -> Unit,
    onBack: () -> Unit,
) {
    val layout = LocalTvLayout.current
    val summary = detail.summary
    var season by remember(summary.cardKey()) {
        mutableIntStateOf(
            state.season?.takeIf { it in detail.seasons }
                ?: detail.seasons.firstOrNull() ?: 1
        )
    }
    var inList by remember(summary.cardKey()) {
        mutableStateOf(store.isWatchlisted(summary))
    }
    val visibleEpisodes = remember(detail, season) {
        detail.episodesOf(season).sortedByDescending { it.number }
    }

    // Probe blank durations for the visible season only (and the movie
    // stream when the payload carried no runtime), capped at 4 parallel.
    LaunchedEffect(summary.cardKey(), season) {
        val urls = if (detail.isMovie) {
            if (summary.runtime.isBlank() && detail.movieM3u8Url.isNotBlank()) {
                listOf(detail.movieM3u8Url)
            } else emptyList()
        } else {
            visibleEpisodes
                .filter { it.duration.isBlank() && it.m3u8Url.isNotBlank() }
                .map { it.m3u8Url }
        }.distinct().filter { url ->
            browse.durationByUrl[url] == null &&
                browse.durationFailed[url] != true &&
                browse.durationPending[url] != true
        }
        if (urls.isEmpty()) return@LaunchedEffect
        urls.forEach { browse.durationPending[it] = true }
        val gate = Semaphore(4)
        try {
            coroutineScope {
                urls.map { url ->
                    async {
                        gate.withPermit {
                            val formatted = ApiClient.cachedDuration(url)
                                ?: ApiClient.probeDuration(url)
                            if (formatted != null) {
                                browse.durationByUrl[url] = formatted
                            } else {
                                browse.durationFailed[url] = true
                            }
                        }
                    }
                }.awaitAll()
            }
        } finally {
            urls.forEach { browse.durationPending.remove(it) }
        }
    }

    val restoreRequester = remember { FocusRequester() }
    // Entry always lands on Play at the very top, with no scroll: reset
    // the retained list position first, then request focus. (Restoring
    // the launched episode scrolled the page on its own -- removed.)
    val restoreTarget = "play"
    LaunchedEffect(Unit) {
        state.entered = true
        state.focusedKey = "play"
        if (state.listState.firstVisibleItemIndex != 0 ||
            state.listState.firstVisibleItemScrollOffset != 0
        ) {
            state.listState.scrollToItem(0)
        }
        restoreFocus(restoreRequester)
    }

    Box(Modifier.fillMaxSize()) {
        AsyncImage(
            model = ImageRequest.Builder(LocalContext.current)
                .data(summary.backdrop.ifBlank { summary.poster })
                .size(1280, 720)
                .crossfade(true)
                .build(),
            contentDescription = null,
            modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop,
        )
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(listOf(Bg, Bg.copy(alpha = 0.78f), Color.Transparent))))
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, Bg.copy(alpha = 0.7f), Bg))))

        CompositionLocalProvider(LocalBringIntoViewSpec provides TvDetailSpec) {
        LazyColumn(
            Modifier.fillMaxSize(),
            userScrollEnabled = false,
            state = state.listState,
            contentPadding = PaddingValues(start = layout.pagePadding, end = layout.pagePadding, top = layout.pagePadding * 0.6f, bottom = layout.pagePadding),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            item {
                Column(Modifier.width(layout.detailTextWidth)) {
                    Box(
                        Modifier
                            .then(
                                if (restoreTarget == "back") {
                                    Modifier.focusRequester(restoreRequester)
                                } else Modifier
                            )
                            .onFocusChanged {
                                if (it.hasFocus) state.focusedKey = "back"
                            }
                    ) {
                        PlayerButton("Back", accent) { onBack() }
                    }
                    Spacer(Modifier.height(12.dp))
                    Text(
                        summary.title, color = Color.White,
                        fontSize = layout.detailTitleSize,
                        lineHeight = layout.detailTitleSize * 1.08f,
                        fontWeight = FontWeight.Black, maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(metaLine(summary), color = accent, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                    if (detail.isMovie && summary.runtime.isBlank()) {
                        val probed = browse.durationByUrl[detail.movieM3u8Url]
                        when {
                            probed != null -> Text(
                                "Runtime: $probed", color = Muted, fontSize = 15.sp,
                            )
                            browse.durationPending[detail.movieM3u8Url] == true -> Text(
                                "Runtime: …", color = Muted, fontSize = 15.sp,
                            )
                        }
                    }
                    if (summary.genres.isNotEmpty()) {
                        Text(summary.genres.joinToString("  •  "), color = Muted, fontSize = 15.sp)
                    }
                    if (summary.languages.isNotEmpty()) {
                        Text("Audio: ${summary.languages.joinToString(", ")}", color = Muted, fontSize = 15.sp)
                    }
                    val subtitleLanguages = detail.subtitles.ifEmpty { summary.subtitles }
                    if (subtitleLanguages.isNotEmpty()) {
                        Text("Subtitles: ${subtitleLanguages.joinToString(", ")}", color = Muted, fontSize = 15.sp)
                    }
                    if (detail.storyline.isNotBlank()) {
                        Spacer(Modifier.height(12.dp))
                        Text(detail.storyline, color = Color.White.copy(alpha = 0.88f), fontSize = layout.bodySize, lineHeight = layout.bodySize * 1.45f, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    Spacer(Modifier.height(14.dp))
                    Row {
                        Box(
                            Modifier
                                .then(
                                    if (restoreTarget == "play") {
                                        Modifier.focusRequester(restoreRequester)
                                    } else Modifier
                                )
                                .onFocusChanged {
                                    if (it.hasFocus) state.focusedKey = "play"
                                }
                        ) {
                            PlayerButton(
                                when {
                                    detail.isMovie -> "Play Movie"
                                    detail.isOngoing -> "Play Latest Episode"
                                    else -> "Play Episode 1"
                                },
                                accent,
                            ) {
                                state.focusedKey = "play"
                                onPlay(detail.defaultEpisode)
                            }
                        }
                        Spacer(Modifier.width(12.dp))
                        Box(
                            Modifier
                                .then(
                                    if (restoreTarget == "mylist") {
                                        Modifier.focusRequester(restoreRequester)
                                    } else Modifier
                                )
                                .onFocusChanged {
                                    if (it.hasFocus) state.focusedKey = "mylist"
                                }
                        ) {
                            PlayerButton(if (inList) "In My List" else "Add to My List", accent) {
                                inList = store.toggleWatchlist(summary)
                            }
                        }
                    }
                }
            }
            if (!detail.isMovie && detail.episodes.isNotEmpty()) {
                item {
                    Column {
                        if (detail.seasons.size > 1) {
                            CompositionLocalProvider(LocalBringIntoViewSpec provides TvPivotSpec) {
                            LazyRow(userScrollEnabled = false, 
                                state = state.seasonRowState,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                items(detail.seasons, key = { it }) { s ->
                                    val chipKey = "season:$s"
                                    Box(
                                        Modifier
                                            .then(
                                                if (restoreTarget == chipKey) {
                                                    Modifier.focusRequester(restoreRequester)
                                                } else Modifier
                                            )
                                            .onFocusChanged {
                                                if (it.hasFocus) state.focusedKey = chipKey
                                            }
                                    ) {
                                        PlayerButton("Season $s", accent, selected = season == s) {
                                            season = s
                                            state.season = s
                                        }
                                    }
                                }
                            }
                            }
                            Spacer(Modifier.height(16.dp))
                        }
                        Text("Episodes", color = Color.White, fontSize = layout.rowTitleSize, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(14.dp))
                        CompositionLocalProvider(LocalBringIntoViewSpec provides TvPivotSpec) {
                        LazyRow(userScrollEnabled = false, 
                            state = state.episodeRowState(season),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            items(
                                visibleEpisodes,
                                key = { "${it.season}:${it.number}" },
                            ) { ep ->
                                val episodeKey = "episode:${ep.season}:${ep.number}"
                                val durationText = when {
                                    ep.duration.isNotBlank() -> ep.duration
                                    browse.durationByUrl[ep.m3u8Url] != null ->
                                        browse.durationByUrl[ep.m3u8Url].orEmpty()
                                    ep.m3u8Url.isBlank() ||
                                        browse.durationFailed[ep.m3u8Url] == true -> "—"
                                    else -> "…" // probing
                                }
                                EpisodeButton(
                                    ep, summary.title, accent,
                                    durationText = durationText,
                                    modifier = Modifier.then(
                                        if (restoreTarget == episodeKey) {
                                            Modifier.focusRequester(restoreRequester)
                                        } else Modifier
                                    ),
                                    onFocused = { state.focusedKey = episodeKey },
                                ) {
                                    state.focusedKey = episodeKey
                                    state.season = ep.season
                                    onPlay(ep)
                                }
                            }
                        }
                        }
                    }
                }
            }
            if (detail.cast.isNotEmpty()) {
                item {
                    Column {
                        Text("Cast", color = Color.White, fontSize = layout.rowTitleSize, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(12.dp))
                        CompositionLocalProvider(LocalBringIntoViewSpec provides TvPivotSpec) {
                        LazyRow(userScrollEnabled = false, horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                            items(detail.cast.take(16)) { member ->
                                // Focusable so D-pad Down can reach the
                                // Cast row (it was display-only and
                                // focus jumped over it).
                                var castFocused by remember(member.name) { mutableStateOf(false) }
                                val castScale by animateFloatAsState(
                                    if (castFocused) 1.06f else 1f,
                                    TvMotion.focusSpring(), label = "castScale",
                                )
                                Column(
                                    Modifier.width(110.dp)
                                        .graphicsLayer(scaleX = castScale, scaleY = castScale)
                                        .onFocusChanged {
                                            castFocused = it.isFocused
                                            if (it.isFocused) state.focusedKey = "cast:${member.name}"
                                        }
                                        .focusable()
                                        .padding(4.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                ) {
                                    AsyncImage(
                                        member.avatar, contentDescription = member.name,
                                        modifier = Modifier.size(86.dp)
                                            .clip(RoundedCornerShape(presetCorner(43.dp)))
                                            .background(Panel)
                                            .border(
                                                if (castFocused) 3.dp else 0.dp,
                                                if (castFocused) accent else Color.Transparent,
                                                RoundedCornerShape(presetCorner(43.dp)),
                                            ),
                                        contentScale = ContentScale.Crop,
                                    )
                                    Spacer(Modifier.height(8.dp))
                                    Text(member.name, color = if (castFocused) accent else Color.White, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    if (member.character.isNotBlank()) {
                                        Text(member.character, color = Muted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                            }
                        }
                        }
                    }
                }
            }
            if (detail.related.isNotEmpty()) {
                item {
                    Column {
                        Text("More Like This", color = Color.White, fontSize = layout.rowTitleSize, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(12.dp))
                        CompositionLocalProvider(LocalBringIntoViewSpec provides TvPivotSpec) {
                        LazyRow(userScrollEnabled = false, 
                            state = state.relatedState,
                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                        ) {
                            items(detail.related, key = { it.cardKey() }) { item ->
                                val relatedKey = "related:${item.cardKey()}"
                                PosterCard(
                                    item, accent,
                                    modifier = Modifier.then(
                                        if (restoreTarget == relatedKey) {
                                            Modifier.focusRequester(restoreRequester)
                                        } else Modifier
                                    ),
                                    onFocused = { state.focusedKey = relatedKey },
                                ) {
                                    state.focusedKey = relatedKey
                                    onOpenRelated(item)
                                }
                            }
                        }
                        }
                    }
                }
            }
        }
        }
    }
}

@Composable
private fun EpisodeButton(
    episode: Episode,
    showTitle: String,
    accent: Color,
    durationText: String,
    modifier: Modifier = Modifier,
    onFocused: () -> Unit = {},
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val layout = LocalTvLayout.current
    val scale by animateFloatAsState(if (focused) 1.05f else 1f, TvMotion.focusSpring(), label = "episodeScale")
    Column(
        modifier.width(layout.episodeWidth).graphicsLayer(scaleX = scale, scaleY = scale)
            .background(if (focused) accent else Panel, RoundedCornerShape(presetCorner(14.dp)))
            .border(if (focused) 2.dp else 0.dp, Color.White, RoundedCornerShape(presetCorner(14.dp)))
            .onFocusChanged { focused = it.isFocused; if (it.isFocused) onFocused() }
            .tvClickable { onClick() }
            .padding(16.dp),
    ) {
        // Uniform episode card: Episode X / Show Name S0X / Duration.
        Text("Episode ${episode.number}", color = if (focused) Color.Black else Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
        Text(
            "$showTitle S${episode.season.toString().padStart(2, '0')}",
            color = if (focused) Color.Black.copy(alpha = 0.75f) else Muted,
            fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        Text(
            durationText,
            color = if (focused) Color.Black else accent, fontSize = 12.sp,
        )
    }
}

internal fun metaLine(item: ContentSummary): String {
    val parts = mutableListOf<String>()
    if (item.year.isNotBlank()) parts += item.year
    if (item.rating > 0) parts += "★ %.1f".format(item.rating)
    if (item.runtime.isNotBlank()) parts += item.runtime
    parts += item.type.replaceFirstChar { it.uppercase() }
    if (item.languages.isNotEmpty()) parts += item.languages.take(3).joinToString(", ")
    return parts.joinToString("  •  ")
}
