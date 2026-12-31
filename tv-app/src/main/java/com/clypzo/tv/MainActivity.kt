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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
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
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.lifecycle.compose.LocalLifecycleOwner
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
import kotlinx.coroutines.Job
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
        // Crash guard + data migration FIRST, before trust roots,
        // the image loader or any stored-data read: an update with
        // incompatible old data must self-heal or open Safe Mode /
        // the crash-details screen, never loop splash -> launcher
        // until the user clears app data by hand.
        val safeMode = CrashGuard.install(this)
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
                        // Safe Mode: smaller memory cache, no disk cache.
                        .maxSizePercent(if (safeMode) 0.10 else 0.25)
                        .build()
                }
                .apply {
                    if (!safeMode) {
                        diskCache {
                            DiskCache.Builder()
                                // Versioned namespace: pre-rebrand
                                // caches are never read again.
                                .directory(cacheDir.resolve("image_cache_v2"))
                                .maxSizeBytes(256L * 1024 * 1024)
                                .build()
                        }
                    }
                }
                .crossfade(220)
                .build()
        )
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(background = Bg, primary = UiPresetState.config.accent, surface = Panel)) {
                NetCutTvApp(safeMode)
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun NetCutTvApp(safeMode: Boolean = false) {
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
    var config by remember {
        mutableStateOf(
            // Safe Mode ignores the cached/remote section config.
            if (safeMode) TvConfigLoader.bundled(context)
            else TvConfigLoader.initial(context)
        )
    }
    // Anonymous activity ping every 10 minutes while foreground.
    val lifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(lifecycleOwner) {
        ActivityPing.pingWhileForeground(context, lifecycleOwner)
    }
    LaunchedEffect(Unit) {
        if (safeMode) return@LaunchedEffect
        TvConfigLoader.fetchRemote(context)?.let { remote ->
            if (remote != config) config = remote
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
    // Detail itself is a stack in the cache: a related title pushes,
    // Back pops to the parent title, then to browsing.
    val browse = remember { BrowseCache() }
    var seeAll by remember { mutableStateOf<SeeAllRequest?>(null) }
    val detail = browse.currentDetail
    var playRequest by remember { mutableStateOf<PlayRequest?>(null) }
    LaunchedEffect(screen, seeAll, detail?.summary?.id, playRequest?.detail?.summary?.id) {
        CrashGuard.breadcrumb(
            context,
            when {
                playRequest != null -> "Player: ${playRequest!!.detail.summary.title}"
                detail != null -> "Detail: ${detail!!.summary.title}"
                seeAll != null -> "See All: ${seeAll!!.title}"
                else -> screen.name
            },
        )
    }
    var loadingDetail by remember { mutableStateOf(false) }
    var detailLoadJob by remember { mutableStateOf<Job?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    // Pending poster click waiting behind the 5-second Adsterra Direct Link overlay.
    var pendingAdDetail by remember { mutableStateOf<Pair<ContentSummary, Boolean>?>(null) }
    val scope = rememberCoroutineScope()
    // Cinematic opening splash in the active theme's colours; Home
    // loads behind it and initial focus waits until it finishes.
    var showSplash by remember { mutableStateOf(true) }
    // Pre-warm the Adsterra WebView + DNS right after splash so the
    // first poster click opens the ad immediately without Chromium
    // cold-start lag (1.5-2.5s faster on Android TV).
    LaunchedEffect(showSplash, config.ads.enabled, config.ads.directLink) {
        if (!showSplash && !safeMode && config.ads.enabled) {
            delay(800L)
            AdWebViewPool.warmUp(context, config.ads, safeMode)
        }
    }
    // Deterministic focus entry/exit between navigation and content.
    // Geometry-only D-pad search from the overlay nav could not reach
    // the content below it (focus on the Home tab, Down did nothing --
    // Md.'s TV, 2026-12-30), so every preset has an explicit
    // content<->nav path instead: Ambient/Neon top nav (content Up /
    // nav Down), Cinema/Otaku left rail (content Left / nav Right),
    // Aurora right rail (content Right / nav Left), Regal bottom
    // dock (content Down from the last row / nav Up).
    //
    // Nav exit and modal dismiss restore the PREVIOUS focused
    // element, never a fixed Filter/hero reset (see
    // restoreContentFocus). navFocus is attached to the
    // selected nav item. NavFocusState decides when a screen may
    // request entry focus at all: selecting a tab while the nav holds
    // focus composes the new page WITHOUT stealing focus into it;
    // only the nav-exit key re-enables one content entry.
    val contentEntryFocus = remember { FocusRequester() }
    val navFocus = remember { FocusRequester() }
    val navFocusState = remember { NavFocusState() }
    // Entry generation for the catalog/search/watchlist screens:
    // their entryFocus requester sits on the Filter button, while
    // their exact previous-focus restore runs once per composition
    // entry (gated on entryFocusEnabled). Bumping the generation on
    // nav exit / modal dismiss remounts just that screen -- all its
    // state is hoisted in the browse cache, so nothing refetches or
    // loses scroll/filter -- and its entry restore lands on the
    // exact previous card instead of the Filter button. Home and
    // Settings attach entryFocus to the exact element themselves,
    // so they are restored directly without a remount.
    var contentEntryGeneration by remember { mutableIntStateOf(0) }
    // Whether the nav held focus when the update dialog appeared, so
    // Later returns focus to the nav instead of into the page.
    var updateOpenedFromNav by remember { mutableStateOf(false) }
    LaunchedEffect(updateDialogVisible) {
        if (updateDialogVisible) updateOpenedFromNav = navFocusState.navHasFocus
    }

    // Modal surfaces: FilterPanel (state hoisted in the browse
    // cache, so the root can see it), the update dialog, the
    // detail-loading scrim and the error card.
    val filterPanelOpen = when {
        seeAll != null -> browse.seeAll(seeAll!!.key).panelOpen
        screen == Screen.Drama -> browse.tab("drama").panelOpen
        screen == Screen.Series -> browse.tab("series").panelOpen
        screen == Screen.Movies -> browse.tab("movies").panelOpen
        screen == Screen.Anime -> browse.tab("anime").panelOpen
        screen == Screen.Search -> browse.search.panelOpen
        screen == Screen.Watchlist -> browse.watchlist.panelOpen
        else -> false
    }
    // Root modals (update / loading / error) disable content entry;
    // a FilterPanel does not: it is part of the content surface and
    // its entryFocusEnabled must stay true while it owns focus so it
    // captures focus and Back closes it. It only goes false when the
    // nav owns focus (panel left open across a tab switch).
    val rootModalOpen = updateDialogVisible || loadingDetail || error != null || pendingAdDetail != null
    val modalOpen = filterPanelOpen || rootModalOpen
    // Dim the nav only when a modal actually owns focus: a panel
    // left open while the nav is focused must not trap the nav.
    val navDimmed = rootModalOpen ||
        (filterPanelOpen && !navFocusState.navHasFocus)
    val contentEntryEnabled = !showSplash && !rootModalOpen &&
        navFocusState.contentEntryEnabled

    /** Content -> nav (explicit boundary key in the page). */
    fun focusNav() {
        navFocusState.beginNavEntry()
        scope.launch { restoreFocus(navFocus) }
    }

    /**
     * Restore the previous content focus (nav exit, modal dismiss):
     * never a Filter/hero reset. Catalog/search/watchlist screens
     * restore by identity on a fresh entry generation (see above);
     * Home/Settings are requested directly on their exact element.
     * No scroll reset anywhere: Down from the Home tab preserves the
     * exact card when there is one, hero Play is only the
     * no-previous-focus fallback.
     */
    fun restoreContentFocus() {
        navFocusState.requestContentEntry()
        if (seeAll != null || screen == Screen.Drama ||
            screen == Screen.Series || screen == Screen.Movies ||
            screen == Screen.Anime || screen == Screen.Search ||
            screen == Screen.Watchlist
        ) {
            contentEntryGeneration++
        } else {
            scope.launch {
                if (!restoreFocus(contentEntryFocus)) {
                    // Entry target not composed yet: keep focus in
                    // the nav rather than dropping it; the user
                    // presses the exit key again once it lands.
                    restoreFocus(navFocus)
                }
            }
        }
    }

    /** Nav -> content exit key. */
    fun exitNavToContent() = restoreContentFocus()

    fun openDetailNow(item: ContentSummary, fromRelated: Boolean = false) {
        // Detail cache: a title opened once this session reopens
        // instantly, with its season/focus state intact.
        browse.detailByKey[item.cardKey()]?.let {
            browse.openDetail(it, fromRelated)
            error = null
            return
        }
        detailLoadJob?.cancel()
        loadingDetail = true; error = null
        detailLoadJob = scope.launch {
            catching { ApiClient.detail(item.type, item.id) }
                .onSuccess {
                    browse.rememberDetail(it)
                    browse.openDetail(it, fromRelated)
                }
                .onFailure { error = it.message ?: "Could not load this title" }
            loadingDetail = false
        }
    }

    fun openDetail(item: ContentSummary, fromRelated: Boolean = false) {
        // Poster click ad gate: show Adsterra Direct Link for 5s,
        // pre-fetching the detail API in parallel so the content page
        // opens immediately once the timer finishes. Play/Episode
        // clicks call play() directly and never trigger this gate.
        if (AdGateController.shouldShow(config.ads, safeMode)) {
            AdGateController.markShown()
            error = null
            pendingAdDetail = item to fromRelated
            if (!browse.detailByKey.containsKey(item.cardKey())) {
                detailLoadJob?.cancel()
                detailLoadJob = scope.launch {
                    catching { ApiClient.detail(item.type, item.id) }
                        .onSuccess { browse.rememberDetail(it) }
                }
            }
            return
        }
        openDetailNow(item, fromRelated)
    }

    /** Back / OK on the loading scrim: cancel the load, restore focus. */
    fun cancelDetailLoad() {
        detailLoadJob?.cancel()
        detailLoadJob = null
        loadingDetail = false
        if (detail == null) restoreContentFocus()
        // With a detail underneath, DetailScreen re-restores its own
        // focused element when its entryEnabled flips back on.
    }

    /** Dismiss the error card and restore the previous focus. */
    fun dismissError() {
        error = null
        if (detail == null && playRequest == null) restoreContentFocus()
    }

    fun selectScreen(next: Screen) {
        // Tab select while the nav holds focus must not steal focus
        // into the new page: cancel any armed entry request; the
        // page composes with entryFocusEnabled=false and focus stays
        // on the nav item until the exit key is pressed.
        if (navFocusState.navHasFocus) navFocusState.cancelContentEntryRequest()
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
        val detailState = browse.detailState(detailValue)
        if (episode != null) {
            detailState.season = episode.season
            detailState.focusedKey =
                FocusKeys.detailEpisode(episode.season, episode.number)
        } else {
            detailState.focusedKey = FocusKeys.DETAIL_PLAY
        }
        playRequest = PlayRequest(detailValue, episode, url, saved?.positionMs ?: 0)
    }

    // Detail Back pops the related-title stack first; only the last
    // title returns to browsing. Modals handle their own Back below.
    BackHandler(
        enabled = playRequest == null && detail != null && !modalOpen,
    ) { browse.popDetail() }
    // Responsive density: metrics follow the actual TV window size.
    BoxWithConstraints(Modifier.fillMaxSize()) {
    val layout = remember(maxWidth, maxHeight, preset) {
        tvLayoutMetrics(maxWidth.value, maxHeight.value, preset)
    }
    CompositionLocalProvider(
        LocalTvLayout provides layout,
        LocalBringIntoViewSpec provides TvPivotSpec,
    ) {
    BackHandler(
        enabled = playRequest == null && detail == null && seeAll != null && !modalOpen,
    ) { seeAll = null }
    BackHandler(
        enabled = playRequest == null && detail == null && seeAll == null &&
            screen != Screen.Home && !modalOpen,
    ) { screen = Screen.Home }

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
                // Keyed by title id: opening a related title pushes a
                // fresh detail on the stack; Back pops to this title
                // and its hoisted season/focus state restores the
                // exact related card. Player Back likewise restores
                // the launched episode. entryEnabled drops while a
                // modal (loading/error) covers the page, so dismissing
                // it re-restores the element that had focus.
                key(currentDetail.summary.cardKey()) {
                    DetailScreen(
                        detail = currentDetail, accent = accent, store = store,
                        state = browse.detailState(currentDetail), browse = browse,
                        entryEnabled = !showSplash && !rootModalOpen,
                        onPlay = { ep -> play(currentDetail, ep) },
                        onOpenRelated = { openDetail(it, fromRelated = true) },
                        onBack = { browse.popDetail() },
                    )
                }
            }
            else -> {
              val content: @Composable () -> Unit = {
                Box(Modifier.fillMaxSize()) {
                    val seeAllRequest = seeAll
                    if (seeAllRequest != null) {
                      key(contentEntryGeneration) {
                        CategoryScreen(
                            title = seeAllRequest.title,
                            type = seeAllRequest.type,
                            sections = listOf(seeAllRequest.section),
                            state = browse.seeAll(seeAllRequest.key),
                            accent = accent,
                            onOpen = ::openDetail,
                            entryFocus = contentEntryFocus,
                            entryFocusEnabled = contentEntryEnabled,
                            onFocusNav = ::focusNav,
                            fixedSection = seeAllRequest.section,
                            onBack = { seeAll = null },
                        )
                      }
                    } else when (screen) {
                        Screen.Home -> HomeScreen(
                            accent, store, config, browse.home,
                            safeMode = safeMode,
                            onOpen = ::openDetail,
                            onSeeAll = { openSeeAll(it) },
                            entryFocus = contentEntryFocus,
                            entryEnabled = contentEntryEnabled,
                            onFocusNav = ::focusNav,
                        )
                        Screen.Drama -> key(contentEntryGeneration) { CategoryScreen(
                            "Drama", "drama", config.sectionsFor("drama"),
                            browse.tab("drama"), accent, onOpen = ::openDetail,
                            entryFocus = contentEntryFocus,
                            entryFocusEnabled = contentEntryEnabled,
                            onFocusNav = ::focusNav,
                        ) }
                        Screen.Series -> key(contentEntryGeneration) { CategoryScreen(
                            "Series", "series", config.sectionsFor("series"),
                            browse.tab("series"), accent, onOpen = ::openDetail,
                            entryFocus = contentEntryFocus,
                            entryFocusEnabled = contentEntryEnabled,
                            onFocusNav = ::focusNav,
                        ) }
                        Screen.Movies -> key(contentEntryGeneration) { CategoryScreen(
                            "Movies", "movies", config.sectionsFor("movies"),
                            browse.tab("movies"), accent, onOpen = ::openDetail,
                            entryFocus = contentEntryFocus,
                            entryFocusEnabled = contentEntryEnabled,
                            onFocusNav = ::focusNav,
                        ) }
                        Screen.Anime -> key(contentEntryGeneration) { CategoryScreen(
                            "Anime", "anime", config.sectionsFor("anime"),
                            browse.tab("anime"), accent, onOpen = ::openDetail,
                            entryFocus = contentEntryFocus,
                            entryFocusEnabled = contentEntryEnabled,
                            onFocusNav = ::focusNav,
                        ) }
                        Screen.Search -> key(contentEntryGeneration) { TvSearchScreen(
                            accent, browse.search, contentEntryFocus,
                            entryFocusEnabled = contentEntryEnabled,
                            onFocusNav = ::focusNav,
                            onOpen = ::openDetail,
                        ) }
                        Screen.Watchlist -> key(contentEntryGeneration) { TvWatchlistScreen(
                            accent, store, browse.watchlist, contentEntryFocus,
                            entryFocusEnabled = contentEntryEnabled,
                            onFocusNav = ::focusNav,
                            onOpen = ::openDetail,
                        ) }
                        Screen.Settings -> TvSettingsScreen(
                            accent, store, preset, contentEntryFocus,
                            entryFocusEnabled = contentEntryEnabled,
                            onFocusNav = ::focusNav,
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
                    // Dimmed + unfocusable while a FilterPanel / update
                    // dialog / loading / error modal owns focus, so
                    // D-pad cannot escape into the nav behind it.
                    TvNavigation(
                        screen, accent, preset, navFocus,
                        dimmed = navDimmed,
                        onNavFocusChanged = navFocusState::onNavContainerFocusChanged,
                        onNavItemFocused = navFocusState::onNavItemFocused,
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
                    // Restore the focus the dialog interrupted: the nav
                    // if it held focus, else the page's previous
                    // element (contentEntryFocus), not a reset.
                    if (updateOpenedFromNav) {
                        navFocusState.beginNavEntry()
                        scope.launch { restoreFocus(navFocus) }
                    } else {
                        restoreContentFocus()
                    }
                },
            )
        }
        pendingAdDetail?.let { (adItem, adFromRelated) ->
            AdGateOverlay(
                url = config.ads.directLink.trim(),
                accent = accent,
                delaySeconds = config.ads.delaySeconds,
                onCancel = {
                    detailLoadJob?.cancel()
                    detailLoadJob = null
                    pendingAdDetail = null
                    if (detail == null) restoreContentFocus()
                },
                onComplete = {
                    pendingAdDetail = null
                    openDetailNow(adItem, adFromRelated)
                },
            )
        }
        if (loadingDetail) {
            // Modal scrim: takes focus itself (D-pad cannot move the
            // page behind it), Back cancels the load and restores the
            // previous focus. OK/Center also cancels, harmlessly.
            val loadingFocus = remember { FocusRequester() }
            LaunchedEffect(Unit) { restoreFocus(loadingFocus) }
            BackHandler { cancelDetailLoad() }
            Box(
                Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.55f))
                    .modalKeyTrap()
                    .focusRequester(loadingFocus)
                    .focusable(),
                contentAlignment = Alignment.Center,
            ) {
                TvLoading()
            }
        }
        error?.let { message ->
            // Modal error card: OK takes focus, directions are trapped,
            // Back dismisses; either way the previous focus (exact
            // card / detail element) is restored, never a reset.
            val errorFocus = remember { FocusRequester() }
            LaunchedEffect(message) { restoreFocus(errorFocus) }
            BackHandler { dismissError() }
            Box(
                Modifier.fillMaxSize().padding(48.dp)
                    .modalKeyTrap(),
                contentAlignment = Alignment.BottomCenter,
            ) {
                Row(
                    Modifier.background(Color(0xFF3A1518), RoundedCornerShape(presetCorner(14.dp))).padding(20.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(message, color = Color.White, fontSize = 17.sp)
                    Spacer(Modifier.width(20.dp))
                    PlayerButton("OK", accent, focusRequester = errorFocus) {
                        dismissError()
                    }
                }
            }
        }
        if (safeMode && !showSplash && playRequest == null) {
            Box(
                Modifier.align(Alignment.TopCenter).padding(top = 10.dp)
                    .background(NetCutBrand.Red, RoundedCornerShape(50))
                    .padding(horizontal = 18.dp, vertical = 7.dp),
            ) {
                Text(
                    "SAFE MODE  •  Settings > Support & Crash Reports",
                    color = Color.White, fontSize = 13.sp,
                    fontWeight = FontWeight.Black, maxLines = 1,
                )
            }
        }
        if (showSplash) {
            TvSplash(UiPresets.configFor(preset)) {
                showSplash = false
                CrashGuard.markStartupSucceeded(context)
                // If an update dialog is waiting behind the splash,
                // it takes focus itself; do not yank focus to Home.
                if (updateInfo == null || !updateDialogVisible) {
                    navFocusState.requestContentEntry()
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
/**
 * Pivot spec with overlay-nav insets: [startInsetPx] / [endInsetPx]
 * reserve the strip the floating nav covers (Ambient pill / Neon
 * strip at the top, Regal dock at the bottom) so a focused row is
 * never parked underneath it. Provided around the Home column only;
 * horizontal rows and grids keep the plain [TvPivotSpec], whose
 * margins stay small enough to never demand an impossible scroll.
 */
@OptIn(ExperimentalFoundationApi::class)
private class TvInsetPivotSpec(
    private val startInsetPx: Float = 0f,
    private val endInsetPx: Float = 0f,
) : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
        val startMargin = maxOf(containerSize * 0.04f, startInsetPx)
        val endMargin = maxOf(containerSize * 0.04f, endInsetPx)
        return when {
            // Already fully visible clear of the nav overlay: never
            // scroll. The old centre pivot demanded an impossible
            // negative scroll for left/top items (first card centre
            // vs 32% pivot at scroll 0); the cancelled request could
            // abort the parent LazyColumn scroll, so Home rows below
            // the hero never came into composition and D-pad Down
            // went dead (Md.'s TV video, 2026-12-30).
            offset >= startMargin &&
                offset + size <= containerSize - endMargin -> 0f
            // Above/left of the clear region: minimal scroll back.
            offset < startMargin -> offset - startMargin
            // Below/right: park the item at the 30% pivot so the
            // next row/card is already partly visible, but never so
            // low that its end slides under the bottom dock.
            else -> offset - minOf(
                containerSize * 0.30f,
                containerSize - size - endMargin,
            ).coerceAtLeast(startMargin)
        }
    }
}

private val TvPivotSpec = TvInsetPivotSpec()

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
    dimmed: Boolean,
    onNavFocusChanged: (Boolean) -> Unit,
    onNavItemFocused: () -> Unit,
    onExitToContent: () -> Unit,
    onSelect: (Screen) -> Unit,
) {
    // While a modal owns focus the nav is dimmed and its items are
    // unfocusable, so D-pad cannot escape behind the modal; the exit
    // key is likewise inert until the modal closes.
    val exit = if (dimmed) ({}) else onExitToContent
    Box(
        Modifier.fillMaxSize()
            .graphicsLayer { alpha = if (dimmed) 0.25f else 1f }
            .onFocusChanged { onNavFocusChanged(it.hasFocus) },
    ) {
        when (preset) {
            UiPreset.AMBIENT_GLASS -> TopTextNav(current, accent, navFocus, dimmed, onNavItemFocused, exit, onSelect)
            UiPreset.CINEMA_DARK -> LeftRailNav(current, accent, expandable = true, navFocus, dimmed, onNavItemFocused, exit, onSelect)
            UiPreset.OTAKU_GRID -> LeftRailNav(current, accent, expandable = false, navFocus, dimmed, onNavItemFocused, exit, onSelect)
            UiPreset.REGAL_GOLD -> BottomDockNav(current, accent, navFocus, dimmed, onNavItemFocused, exit, onSelect)
            UiPreset.AURORA_WAVE -> RightRailNav(current, accent, navFocus, dimmed, onNavItemFocused, exit, onSelect)
            UiPreset.NEON_ARCADE -> TopStripNav(current, accent, navFocus, dimmed, onNavItemFocused, exit, onSelect)
        }
    }
}

/** Nav items cannot take focus while a modal dims the nav. */
private fun Modifier.navItemFocus(dimmed: Boolean): Modifier =
    focusProperties { canFocus = !dimmed }

/**
 * Local modal focus trap (no shared FocusTrap dependency): consume
 * every D-pad direction so focus cannot leave the modal. Back is
 * handled by the modal's BackHandler and Center still reaches the
 * modal's own button via tvClickable.
 */
private fun Modifier.modalKeyTrap(): Modifier =
    onPreviewKeyEvent { event ->
        event.type == KeyEventType.KeyDown && event.key in setOf(
            Key.DirectionUp, Key.DirectionDown,
            Key.DirectionLeft, Key.DirectionRight,
        )
    }

/**
 * The D-pad direction from page content into the nav for [preset]:
 * top navs are reached with Up, the left rails with Left, the right
 * rail with Right, the bottom dock with Down. Boundary elements in
 * Home/Detail intercept exactly this direction; every other
 * direction keeps its in-page meaning.
 */
private fun navEntryKey(preset: UiPreset): Key = when (preset) {
    UiPreset.AMBIENT_GLASS, UiPreset.NEON_ARCADE -> Key.DirectionUp
    UiPreset.CINEMA_DARK, UiPreset.OTAKU_GRID -> Key.DirectionLeft
    UiPreset.AURORA_WAVE -> Key.DirectionRight
    UiPreset.REGAL_GOLD -> Key.DirectionDown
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

/**
 * Nav dead ends: directions with no nav target (Up from a top nav,
 * Left from its first item, Down from the bottom dock, ...) are
 * consumed so geometry search cannot drop focus into the page at a
 * random element -- the only way out of the nav is its exit key.
 */
private fun Modifier.navDeadEndKeys(keys: List<Key>): Modifier =
    if (keys.isEmpty()) this else onPreviewKeyEvent { event ->
        event.type == KeyEventType.KeyDown && event.key in keys
    }

private fun navEndKeys(index: Int, always: List<Key>): List<Key> = buildList {
    addAll(always)
    if (index == 0) add(Key.DirectionLeft)
    if (index == NavItems.lastIndex) add(Key.DirectionRight)
}

private fun railEndKeys(index: Int, side: Key): List<Key> = buildList {
    add(side)
    if (index == 0) add(Key.DirectionUp)
    if (index == NavItems.lastIndex) add(Key.DirectionDown)
}

/** Ambient Glass: floating centered glass pill with text labels. */
@Composable
private fun BoxScope.TopTextNav(current: Screen, accent: Color, navFocus: FocusRequester, dimmed: Boolean, onNavItemFocused: () -> Unit, onExitToContent: () -> Unit, onSelect: (Screen) -> Unit) {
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
            Modifier.size(40.dp).background(Color.Black, RoundedCornerShape(50)),
            contentAlignment = Alignment.Center,
        ) {
            NetCutNLogo(Modifier.size(40.dp), fontSize = 32)
        }
        Spacer(Modifier.width(6.dp))
        NavItems.forEachIndexed { index, item ->
            TopNavItem(
                item, selected = current == item.screen, accent = accent,
                onFocused = onNavItemFocused,
                modifier = Modifier
                    .then(
                        if (current == item.screen) {
                            Modifier.focusRequester(navFocus)
                        } else Modifier
                    )
                    .navItemFocus(dimmed)
                    .navExitKey(Key.DirectionDown, onExitToContent)
                    .navDeadEndKeys(navEndKeys(index, listOf(Key.DirectionUp))),
            ) {
                onSelect(item.screen)
            }
        }
    }
}

@Composable
private fun TopNavItem(item: NavItem, selected: Boolean, accent: Color, modifier: Modifier = Modifier, onFocused: () -> Unit = {}, onClick: () -> Unit) {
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
            .onFocusChanged { focused = it.isFocused; if (it.isFocused) onFocused() }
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
private fun BoxScope.BottomDockNav(current: Screen, accent: Color, navFocus: FocusRequester, dimmed: Boolean, onNavItemFocused: () -> Unit, onExitToContent: () -> Unit, onSelect: (Screen) -> Unit) {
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
        NavItems.forEachIndexed { index, item ->
            var focused by remember(item.screen) { mutableStateOf(false) }
            val selected = current == item.screen
            Column(
                Modifier.width(86.dp)
                    .then(
                        if (selected) Modifier.focusRequester(navFocus) else Modifier
                    )
                    .navItemFocus(dimmed)
                    .navExitKey(Key.DirectionUp, onExitToContent)
                    .navDeadEndKeys(navEndKeys(index, listOf(Key.DirectionDown)))
                    .background(
                        when {
                            focused -> accent
                            selected -> accent.copy(alpha = 0.22f)
                            else -> Color.Transparent
                        },
                        RoundedCornerShape(20.dp),
                    )
                    .onFocusChanged { focused = it.isFocused; if (it.isFocused) onNavItemFocused() }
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
private fun BoxScope.RightRailNav(current: Screen, accent: Color, navFocus: FocusRequester, dimmed: Boolean, onNavItemFocused: () -> Unit, onExitToContent: () -> Unit, onSelect: (Screen) -> Unit) {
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
                .background(Color.Black, RoundedCornerShape(50)),
            contentAlignment = Alignment.Center,
        ) {
            NetCutNLogo(Modifier.size(48.dp), fontSize = 36)
        }
        Spacer(Modifier.height(6.dp))
        NavItems.forEachIndexed { index, item ->
            var focused by remember(item.screen) { mutableStateOf(false) }
            val selected = current == item.screen
            Row(
                Modifier.fillMaxWidth().height(46.dp)
                    .then(
                        if (selected) Modifier.focusRequester(navFocus) else Modifier
                    )
                    .navItemFocus(dimmed)
                    .navExitKey(Key.DirectionLeft, onExitToContent)
                    .navDeadEndKeys(railEndKeys(index, Key.DirectionRight))
                    .background(
                        when {
                            focused -> accent
                            selected -> accent.copy(alpha = 0.20f)
                            else -> Color.Transparent
                        },
                        RoundedCornerShape(50),
                    )
                    .onFocusChanged { focused = it.isFocused; if (it.isFocused) onNavItemFocused() }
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
private fun BoxScope.TopStripNav(current: Screen, accent: Color, navFocus: FocusRequester, dimmed: Boolean, onNavItemFocused: () -> Unit, onExitToContent: () -> Unit, onSelect: (Screen) -> Unit) {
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
            Modifier.size(38.dp).background(Color.Black, RoundedCornerShape(8.dp)),
            contentAlignment = Alignment.Center,
        ) {
            NetCutNLogo(Modifier.size(38.dp), fontSize = 32)
        }
        Text("NetCut", color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Black)
        Spacer(Modifier.width(12.dp))
        NavItems.forEachIndexed { index, item ->
            var focused by remember(item.screen) { mutableStateOf(false) }
            val selected = current == item.screen
            Column(
                Modifier
                    .then(
                        if (selected) Modifier.focusRequester(navFocus) else Modifier
                    )
                    .navItemFocus(dimmed)
                    .navExitKey(Key.DirectionDown, onExitToContent)
                    .navDeadEndKeys(navEndKeys(index, listOf(Key.DirectionUp)))
                    .background(
                        if (focused) accent else Color.Transparent,
                        RoundedCornerShape(6.dp),
                    )
                    .onFocusChanged { focused = it.isFocused; if (it.isFocused) onNavItemFocused() }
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
    dimmed: Boolean,
    onNavItemFocused: () -> Unit,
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
                    .background(Color.Black, RoundedCornerShape(presetCorner(16.dp))),
                contentAlignment = Alignment.Center,
            ) {
                NetCutNLogo(Modifier.size(48.dp), fontSize = 36)
            }
            if (expanded) {
                Spacer(Modifier.width(12.dp))
                Text("NetCut TV", color = cfg.textPrimary, fontSize = 19.sp,
                    fontWeight = FontWeight.Black, maxLines = 1)
            }
        }
        Spacer(Modifier.height(6.dp))
        NavItems.forEachIndexed { index, item ->
            RailItem(
                item, selected = current == item.screen, accent = accent,
                expanded = expanded,
                onFocused = onNavItemFocused,
                modifier = Modifier
                    .then(
                        if (current == item.screen) {
                            Modifier.focusRequester(navFocus)
                        } else Modifier
                    )
                    .navItemFocus(dimmed)
                    .navExitKey(Key.DirectionRight, onExitToContent)
                    .navDeadEndKeys(railEndKeys(index, Key.DirectionLeft)),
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
    onFocused: () -> Unit = {},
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
            .onFocusChanged { focused = it.isFocused; if (it.isFocused) onFocused() }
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
/** One focusable Home row: ordered focus keys + optional See All header. */
private data class HomeRowFocus(
    val rowId: String,
    val columnIndex: Int,
    val keys: List<String>,
    val headerKey: String?,
)

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun HomeScreen(
    accent: Color,
    store: Store,
    config: TvConfig,
    state: HomeBrowseState,
    safeMode: Boolean = false,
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
    // One Continue Watching card per title: Store keeps every
    // episode, but duplicate type:id lazy keys crash Home when the
    // same show has two partially watched episodes. Latest first
    // is preserved; stored history itself is untouched.
    val progress = if (safeMode) emptyList() else
        store.progress().distinctBy { "${it.type}:${it.id}" }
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
    // Rotation pauses while the nav or a modal owns focus
    // (entryEnabled false): the hero must not change under the nav,
    // and the focused hero button keeps its identity across the
    // crossfade (buttons live outside the AnimatedContent title).
    val heroIdle = !safeMode && entryEnabled &&
        (state.focusedKey == null || state.focusedKey == "ui:loading" ||
            state.focusedKey!!.startsWith("hero|")) &&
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
    DisposableEffect(Unit) { onDispose { backdropJob?.cancel() } }

    // Focusable rows in config order, placeholders/empty rows
    // excluded: explicit row-to-row D-pad moves skip them and never
    // land on a See All header (the header is reachable only from
    // its own row's Left/Right edge or by restore). Data-row keys end
    // with the See All tile. This gives the settled Up chain
    // Browse by OTT -> Continue Watching -> hero top, and the same
    // chain in reverse for Down, in every preset.
    val focusRows: List<HomeRowFocus> = config.enabledHomeRows
        .mapIndexedNotNull { index, row ->
            val keys = when (row.kind) {
                "continue" -> progress.map {
                    FocusKeys.homeContinue(row.id, it.type, it.id)
                }
                "ott" -> config.enabledOtt.map {
                    FocusKeys.homeOtt(row.id, it.name)
                }
                else -> state.rowsById[row.id]?.items?.takeIf { it.isNotEmpty() }
                    ?.map { FocusKeys.homePoster(row.id, it) }
                    ?.plus(FocusKeys.homeSeeAllTile(row.id))
                    .orEmpty()
            }
            if (keys.isEmpty()) null else HomeRowFocus(
                rowId = row.id,
                columnIndex = index + 1, // hero item sits at 0
                keys = keys,
                headerKey = if (row.isDataRow) {
                    FocusKeys.homeSeeAllHeader(row.id)
                } else null,
            )
        }
    val preset = UiPresetState.config.preset
    val navKey = navEntryKey(preset)
    val latestFocusRows by rememberUpdatedState(focusRows)
    val latestNavKey by rememberUpdatedState(navKey)

    // Dedicated per-item FocusRequesters so row-to-row moves never
    // race with recomposition of the shared entryFocus requester.
    val itemRequesters = remember { mutableMapOf<String, FocusRequester>() }
    fun requesterFor(key: String): FocusRequester =
        itemRequesters.getOrPut(key) { FocusRequester() }

    /**
     * IMPORTANT: Must chain onto `this` (not `Modifier`), otherwise
     * every preceding modifier (homeItemKeys / heroKeys / homeFallbackKeys)
     * is silently discarded!
     */
    fun Modifier.homeEntryFocus(key: String): Modifier =
        this
            .focusRequester(requesterFor(key))
            .then(
                if (state.focusedKey == key ||
                    (key == "hero|play" && (state.focusedKey == null ||
                        state.focusedKey == "ui:loading" ||
                        state.focusedKey == "ui:retry"))
                ) Modifier.focusRequester(entryFocus) else Modifier
            )
            .onFocusChanged {
                if (it.hasFocus) {
                    state.actualFocusedKey = key
                } else if (state.actualFocusedKey == key) {
                    // Focus left this element (nav, modal, another
                    // card that has not reported yet): never keep
                    // a stale identity for verification/resync.
                    state.actualFocusedKey = null
                }
            }

    // Dedicated hero Play requester, permanently attached to the
    // Play button itself (not the parent Box, not the shared
    // entryFocus that rotates between cards).
    val heroPlayFocus = remember { FocusRequester() }

    // Permanently composed, invisible focus anchor OUTSIDE the
    // LazyColumn. A move whose target is not already usably visible
    // FIRST parks focus on this anchor so the source card's
    // bring-into-view relocation cannot fight the scroll.
    val homeMoveAnchorFocus = remember { FocusRequester() }
    var homeMoveAnchorEnabled by remember { mutableStateOf(false) }
    var homeMoveAnchorFocused by remember { mutableStateOf(false) }
    var homeFocusJob by remember { mutableStateOf<Job?>(null) }
    var homeFocusTarget by remember { mutableStateOf<String?>(null) }
    var homeFocusGeneration by remember { mutableStateOf(0) }

    /** Park focus on the anchor; true once it actually holds it. */
    suspend fun parkFocusOnAnchor(): Boolean {
        homeMoveAnchorEnabled = true
        repeat(6) {
            withFrameNanos { }
            runCatching { homeMoveAnchorFocus.requestFocus() }
            repeat(4) {
                if (homeMoveAnchorFocused) return true
                delay(16L)
            }
        }
        return homeMoveAnchorFocused
    }

    fun focusHomeKey(key: String, columnIndex: Int, rowId: String?, itemIndex: Int) {
        val generation = ++homeFocusGeneration
        homeFocusJob?.cancel()
        homeFocusTarget = key
        val needsPark = !state.listState.itemUsablyVisible(columnIndex) ||
            (rowId != null && itemIndex >= 0 &&
                !state.rowState(rowId).itemUsablyVisible(itemIndex))
        homeFocusJob = scope.launch {
            var landed = false
            try {
                if (needsPark) parkFocusOnAnchor()
                state.focusedKey = key
                landed = restoreFocus(requesterFor(key), scroll = {
                    if (!state.listState.itemUsablyVisible(columnIndex)) {
                        state.listState.scrollToItem(columnIndex)
                    }
                    if (rowId != null && itemIndex >= 0) {
                        val rowState = state.rowState(rowId)
                        if (!rowState.itemUsablyVisible(itemIndex)) {
                            rowState.scrollToItem(itemIndex)
                        }
                    }
                }, isFocused = { state.actualFocusedKey == key })
                if (!landed) {
                    state.actualFocusedKey?.let { state.focusedKey = it }
                }
            } finally {
                if (homeFocusGeneration == generation) {
                    homeFocusTarget = null
                    if (landed || !homeMoveAnchorFocused) {
                        homeMoveAnchorEnabled = false
                    }
                }
            }
        }
    }

    fun focusRowItem(row: HomeRowFocus, itemIndex: Int) {
        val index = itemIndex.coerceIn(0, row.keys.lastIndex)
        focusHomeKey(row.keys[index], row.columnIndex, row.rowId, index)
    }

    /**
     * First row -> hero Play: park focus on the anchor when scrolled
     * down so the source card cannot relocate the column back, force
     * the column to (0, 0) so the FEATURED badge and hero title match
     * initial app launch, then request heroPlayFocus.
     */
    fun focusHeroTop() {
        val generation = ++homeFocusGeneration
        homeFocusJob?.cancel()
        homeFocusTarget = "hero|play"
        homeFocusJob = scope.launch {
            var landed = false
            try {
                val needScroll = state.listState.firstVisibleItemIndex != 0 ||
                    state.listState.firstVisibleItemScrollOffset != 0
                if (needScroll) parkFocusOnAnchor()
                state.focusedKey = "hero|play"
                landed = restoreFocus(
                    if (state.hero != null) heroPlayFocus else requesterFor("ui:loading"),
                    scroll = { state.listState.scrollToItem(0, 0) },
                    isFocused = { state.actualFocusedKey == "hero|play" },
                )
                if (!landed) {
                    state.actualFocusedKey?.let { state.focusedKey = it }
                }
            } finally {
                if (homeFocusGeneration == generation) {
                    homeFocusTarget = null
                    if (landed || !homeMoveAnchorFocused) {
                        homeMoveAnchorEnabled = false
                    }
                }
            }
        }
    }

    /**
     * Explicit keys for one row item ([itemIndex] -1 = See All
     * header). Reads [latestFocusRows] and [latestNavKey] so rows
     * that did not recompose after async data loads still route Up/Down
     * accurately across all 6 presets.
     */
    fun Modifier.homeItemKeys(rowId: String, itemIndex: Int): Modifier =
        onPreviewKeyEvent { event ->
            if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
            val rows = latestFocusRows
            val currentNavKey = latestNavKey
            val rowPos = rows.indexOfFirst { it.rowId == rowId }
            if (rowPos < 0) return@onPreviewKeyEvent false
            val row = rows[rowPos]
            when (event.key) {
                Key.DirectionUp -> {
                    if (rowPos > 0) {
                        focusRowItem(
                            rows[rowPos - 1],
                            if (itemIndex < 0) Int.MAX_VALUE else itemIndex,
                        )
                    } else {
                        focusHeroTop()
                    }
                    true
                }
                Key.DirectionDown -> {
                    when {
                        itemIndex < 0 -> focusRowItem(row, 0) // header -> own row
                        rowPos < rows.lastIndex ->
                            focusRowItem(rows[rowPos + 1], itemIndex)
                        currentNavKey == Key.DirectionDown -> onFocusNav() // Regal dock
                        else -> Unit // dead end, consumed
                    }
                    true
                }
                Key.DirectionLeft -> when {
                    itemIndex < 0 -> { focusRowItem(row, 0); true }
                    itemIndex == 0 -> {
                        if (currentNavKey == Key.DirectionLeft) onFocusNav()
                        true
                    }
                    else -> false // geometry within the row
                }
                Key.DirectionRight -> when {
                    itemIndex < 0 || itemIndex >= row.keys.lastIndex -> {
                        if (currentNavKey == Key.DirectionRight) onFocusNav()
                        true
                    }
                    else -> false
                }
                else -> false
            }
        }

    /** Hero buttons: Down to the first row, boundary key to the nav. */
    fun Modifier.heroKeys(index: Int): Modifier =
        onPreviewKeyEvent { event ->
            if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
            val currentNavKey = latestNavKey
            when (event.key) {
                Key.DirectionDown -> {
                    val first = latestFocusRows.firstOrNull()
                    when {
                        first != null -> focusRowItem(first, 0)
                        currentNavKey == Key.DirectionDown -> onFocusNav()
                        else -> Unit
                    }
                    true
                }
                Key.DirectionUp -> {
                    if (currentNavKey == Key.DirectionUp) onFocusNav()
                    true
                }
                Key.DirectionLeft -> if (index == 0) {
                    if (currentNavKey == Key.DirectionLeft) onFocusNav()
                    true
                } else false
                Key.DirectionRight -> if (index == 2) {
                    if (currentNavKey == Key.DirectionRight) onFocusNav()
                    true
                } else false
                else -> false
            }
        }

    /** Loading / Retry fallback: only the nav boundary key leaves. */
    fun Modifier.homeFallbackKeys(): Modifier =
        onPreviewKeyEvent { event ->
            if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
            when (event.key) {
                Key.DirectionUp, Key.DirectionDown,
                Key.DirectionLeft, Key.DirectionRight -> {
                    if (event.key == latestNavKey) onFocusNav()
                    true
                }
                else -> false
            }
        }

    var focusRestored by remember { mutableStateOf(false) }
    // Focus identity when this Home entry started; if the user has
    // already moved while rows were still landing, a late restore
    // must not yank focus back.
    val entryFocusedKey = remember { state.focusedKey }
    // Entry/restore, gated on entryEnabled: while the nav holds
    // focus (tab just selected from the nav) or a modal is open,
    // Home composes without stealing focus; the nav-exit key flips
    // entryEnabled on and the exact previous element is restored.
    // Cold start lands on hero Play, the loading fallback, or Retry.
    LaunchedEffect(entryEnabled, state.rowsById.size, hero != null, state.error) {
        if (!entryEnabled || focusRestored) return@LaunchedEffect
        if (state.focusedKey != entryFocusedKey &&
            state.focusedKey != "ui:loading" && state.focusedKey != "ui:retry"
        ) {
            focusRestored = true // user already moved; do not steal
            return@LaunchedEffect
        }
        val key = state.focusedKey
        when {
            key == null || key == "ui:loading" -> {
                if (hero != null) {
                    focusRestored = true
                    // Verified, forced-top hero move (also correct
                    // when rows landed while scrolled down).
                    focusHeroTop()
                } else if (state.error != null && !state.loading) {
                    restoreFocus(entryFocus) // Retry fallback
                } else {
                    restoreFocus(entryFocus) // loading fallback
                }
            }
            key == "ui:retry" -> restoreFocus(entryFocus)
            key.startsWith("hero|") -> {
                if (hero != null) {
                    focusRestored = true
                    if (key == "hero|play") {
                        focusHeroTop()
                    } else {
                        // Details/Watchlist restore through the
                        // same parked move (column 0); the shared
                        // entry requester is attached to that
                        // exact button's Box.
                        focusHomeKey(key, 0, null, -1)
                    }
                }
            }
            else -> {
                val row = focusRows.firstOrNull {
                    it.rowId == key.substringBefore('|')
                }
                if (row == null) {
                    // Row still loading (placeholder) or gone. Wait
                    // for it while loading; once loaded and absent,
                    // fall back to hero Play instead of no focus.
                    if (state.loaded || !state.loading) {
                        focusRestored = true
                        focusHeroTop()
                    }
                    return@LaunchedEffect
                }
                val itemIndex = when (key) {
                    row.headerKey -> -1
                    else -> row.keys.indexOf(key)
                }
                if (itemIndex < 0 && key != row.headerKey) {
                    focusRestored = true
                    focusHeroTop() // item gone (progress/config changed)
                    return@LaunchedEffect
                }
                focusRestored = true
                focusHomeKey(key, row.columnIndex, row.rowId, itemIndex)
            }
        }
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
                // Entry fallback in the error state: nav exit and
                // cold start land here, boundary key returns to nav.
                Box(
                    Modifier.homeFallbackKeys()
                        .homeEntryFocus("ui:retry")
                        .onFocusChanged {
                            if (it.hasFocus) state.focusedKey = "ui:retry"
                        }
                ) {
                    PlayerButton("Retry", accent) {
                        state.focusedKey = null
                        state.rowsById.clear()
                        state.loaded = false
                        state.error = null
                        state.reloadTick++
                    }
                }
            }
        } else {
            // Whenever any hero button (Play / Details / Watchlist)
            // holds focus, ensure LazyColumn is at (0, 0) so the
            // FEATURED badge and title match initial app launch.
            LaunchedEffect(state.actualFocusedKey) {
                if (state.actualFocusedKey?.startsWith("hero|") == true) {
                    if (state.listState.firstVisibleItemIndex != 0 ||
                        state.listState.firstVisibleItemScrollOffset != 0
                    ) {
                        state.listState.scrollToItem(0, 0)
                    }
                }
            }

            // LazyColumn contentPadding already reserves topInset and
            // bottomInset, so avoid double-insetting here. While any
            // hero button is focused, return 0f so BringIntoView never
            // scrolls the FEATURED header off the top of the screen.
            val homeSpec = remember(state) {
                object : BringIntoViewSpec {
                    override fun calculateScrollDistance(
                        offset: Float,
                        size: Float,
                        containerSize: Float,
                    ): Float {
                        if (state.focusedKey?.startsWith("hero|") == true ||
                            state.actualFocusedKey?.startsWith("hero|") == true
                        ) {
                            return 0f
                        }
                        val margin = containerSize * 0.04f
                        return when {
                            offset >= margin &&
                                offset + size <= containerSize - margin -> 0f
                            offset < margin -> offset - margin
                            else -> offset - minOf(
                                containerSize * 0.30f,
                                containerSize - size - margin,
                            ).coerceAtLeast(margin)
                        }
                    }
                }
            }
            CompositionLocalProvider(LocalBringIntoViewSpec provides homeSpec) {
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
                                            Modifier.heroKeys(index)
                                                .homeEntryFocus(focusKey)
                                                .onFocusChanged {
                                                    if (it.hasFocus) {
                                                        state.focusedKey = focusKey
                                                    }
                                                }
                                        ) {
                                            PlayerButton(
                                                label, accent,
                                                selected = label == "Watchlist" && store.isWatchlisted(item),
                                                focusRequester = if (focusKey == "hero|play") {
                                                    heroPlayFocus
                                                } else null,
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
                        // Focusable entry fallback while loading: nav
                        // exit lands here instead of nowhere, the
                        // boundary key returns to the nav, and focus
                        // moves to hero Play when the hero lands
                        // (only while entry is enabled, so it never
                        // steals from the nav).
                        Column(
                            Modifier.width(layout.heroTextWidth)
                                .homeFallbackKeys()
                                .homeEntryFocus("ui:loading")
                                .onFocusChanged {
                                    if (it.hasFocus) {
                                        state.focusedKey = "ui:loading"
                                    }
                                }
                                .focusable()
                        ) {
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
                                HomeLazyRow(
                                    state = state.rowState(row.id),
                                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                                    contentPadding = PaddingValues(start = 8.dp, end = layout.pagePadding),
                                ) {
                                    itemsIndexed(progress, key = { _, it -> it.type + ":" + it.id }) { itemIndex, p ->
                                        val key = FocusKeys.homeContinue(row.id, p.type, p.id)
                                        ContinueCard(
                                            p, accent,
                                            modifier = Modifier.homeItemKeys(row.id, itemIndex)
                                                .homeEntryFocus(key),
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
                                HomeLazyRow(
                                    state = state.rowState(row.id),
                                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                                    contentPadding = PaddingValues(start = 8.dp, end = layout.pagePadding),
                                ) {
                                    itemsIndexed(config.enabledOtt, key = { _, it -> it.name }) { itemIndex, ott ->
                                        val key = FocusKeys.homeOtt(row.id, ott.name)
                                        OttCard(
                                            ott, accent,
                                            modifier = Modifier.homeItemKeys(row.id, itemIndex)
                                                .homeEntryFocus(key),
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
                                        HomeLazyRow(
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
                                                Modifier.homeItemKeys(row.id, -1)
                                                    .homeEntryFocus(headerKey)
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
                                        HomeLazyRow(
                                            state = state.rowState(row.id),
                                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                                            contentPadding = PaddingValues(start = 8.dp, end = layout.pagePadding),
                                        ) {
                                            itemsIndexed(data.items, key = { _, it -> it.type + ":" + it.id }) { itemIndex, item ->
                                                val key = FocusKeys.homePoster(row.id, item)
                                                PosterCard(
                                                    item, accent,
                                                    modifier = Modifier.homeItemKeys(row.id, itemIndex)
                                                        .homeEntryFocus(key),
                                                    onFocused = {
                                                        state.focusedKey = key
                                                        // Backdrop (and hero)
                                                        // follows poster focus,
                                                        // debounced so fast
                                                        // scrolling does not
                                                        // flicker.
                                                        backdropJob?.cancel()
                                                        if (!safeMode) backdropJob = scope.launch {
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
                                                    modifier = Modifier.homeItemKeys(row.id, data.items.size)
                                                        .homeEntryFocus(tileKey),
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
        // Invisible move anchor (see parkFocusOnAnchor): outside
        // the LazyColumn, focusable only during a focus move.
        // While a move runs it consumes D-pad keys so geometry
        // cannot wander; parked after a failed move, any D-pad
        // press retries straight to the hero top.
        Box(
            Modifier.align(Alignment.TopStart).size(1.dp)
                .focusProperties { canFocus = homeMoveAnchorEnabled }
                .focusRequester(homeMoveAnchorFocus)
                .onPreviewKeyEvent { event ->
                    if (event.type != KeyEventType.KeyDown) {
                        false
                    } else when (event.key) {
                        Key.DirectionUp, Key.DirectionDown,
                        Key.DirectionLeft, Key.DirectionRight,
                        Key.DirectionCenter, Key.Enter,
                        Key.NumPadEnter -> {
                            if (homeFocusJob?.isActive != true) {
                                focusHeroTop()
                            }
                            true
                        }
                        else -> false
                    }
                }
                .onFocusChanged {
                    homeMoveAnchorFocused = it.isFocused
                    if (it.isFocused) state.actualFocusedKey = null
                }
                .focusable()
        )
    }
}

/** Home row: plain pivot spec horizontally (see HomeScreen insets). */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun HomeLazyRow(
    state: LazyListState,
    horizontalArrangement: Arrangement.Horizontal,
    contentPadding: PaddingValues,
    content: LazyListScope.() -> Unit,
) {
    CompositionLocalProvider(LocalBringIntoViewSpec provides TvPivotSpec) {
        LazyRow(
            userScrollEnabled = false,
            state = state,
            horizontalArrangement = horizontalArrangement,
            contentPadding = contentPadding,
            content = content,
        )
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

/** Bundled OTT artwork: brand gradient + wordmark drawn edge-to-edge
 *  like a poster. Static Compose drawing only -- no image files, no
 *  network dependency, no build-time generation. A configured remote
 *  logo still wins (Md. can set one in tv-sections.json); it is drawn
 *  full-bleed with Crop over the brand background, never inset. */
private data class OttArt(
    val label: String,
    val bg: List<Color>,
    val fg: Color,
    val accent: Color,
    val textScale: Float,
    val letterSpacing: Float = 0f,
)

private fun ottArtwork(ott: OttConfig): OttArt? {
    val keys = (ott.tags + ott.name.lowercase()
        .replace(Regex("[^a-z0-9]+"), "-").trim('-')).toSet()
    return when {
        "netflix" in keys -> OttArt("NETFLIX",
            listOf(Color(0xFF000000), Color(0xFF1A0507)),
            Color(0xFFE50914), Color.Transparent, 0.175f, 3f)
        keys.any { it in setOf("prime-video", "amazon-prime", "prime") } ->
            OttArt("prime video",
                listOf(Color(0xFF00A8E1), Color(0xFF146EB4)),
                Color.White, Color(0xFFFF9900), 0.145f)
        "hoichoi" in keys -> OttArt("hoichoi",
            listOf(Color(0xFFC8102E), Color(0xFF7A0C1E)),
            Color.White, Color(0xFFFFC72C), 0.17f)
        "chorki" in keys -> OttArt("chorki",
            listOf(Color(0xFF111111), Color(0xFF232323)),
            Color.White, Color(0xFFF5C518), 0.19f)
        "bongo" in keys -> OttArt("BONGO",
            listOf(Color(0xFFE31E24), Color(0xFF8F0F14)),
            Color.White, Color.White, 0.20f, 3f)
        keys.any { it in setOf("hotstar", "disney-hotstar") } ->
            OttArt("Disney+ hotstar",
                listOf(Color(0xFF0C1B4D), Color(0xFF1F80E0)),
                Color.White, Color(0xFF2BD9FE), 0.105f)
        "zee5" in keys -> OttArt("ZEE5",
            listOf(Color(0xFF8230C6), Color(0xFF3B0A6D)),
            Color.White, Color(0xFFFF7AC6), 0.22f, 2f)
        keys.any { it in setOf("sonyliv", "sony-liv") } ->
            OttArt("Sony LIV",
                listOf(Color(0xFF000000), Color(0xFF1B1B3A)),
                Color.White, Color(0xFFE50914), 0.16f)
        "hulu" in keys -> OttArt("hulu",
            listOf(Color(0xFF1CE783), Color(0xFF0E9F5A)),
            Color(0xFF0B0F0C), Color.Transparent, 0.24f, 1f)
        keys.any { it in setOf("hbo-max", "max") } ->
            OttArt("max",
                listOf(Color(0xFF002BE7), Color(0xFF5B2EE5)),
                Color.White, Color.Transparent, 0.26f)
        keys.any { it in setOf("apple-tv", "apple-tv-plus") } ->
            OttArt("Apple TV+",
                listOf(Color(0xFF000000), Color(0xFF222222)),
                Color.White, Color.Transparent, 0.15f)
        "crunchyroll" in keys -> OttArt("Crunchyroll",
            listOf(Color(0xFFF47521), Color(0xFFC94F0A)),
            Color.White, Color(0xFF1B1B1B), 0.135f)
        else -> null
    }
}

@Composable
private fun OttArtworkTile(art: OttArt, cardWidthDp: Float) {
    Box(
        Modifier.fillMaxSize().background(Brush.linearGradient(art.bg)),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                art.label, color = art.fg,
                fontSize = (cardWidthDp * art.textScale).sp,
                fontWeight = FontWeight.Black,
                letterSpacing = art.letterSpacing.sp, maxLines = 1,
            )
            if (art.accent != Color.Transparent) {
                Spacer(Modifier.height(6.dp))
                Box(
                    Modifier.width((cardWidthDp * 0.34f).dp).height(3.dp)
                        .background(art.accent, RoundedCornerShape(2.dp)),
                )
            }
        }
    }
}

/** One Browse-by-OTT tile: artwork fills the whole tile like a
 *  poster, light 11dp radius in every preset, no inner box or
 *  padding. Focus is scale + white ring + shadow, never an
 *  accent/yellow fill over the logo. */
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
    val art = remember(ott.name, ott.tags) { ottArtwork(ott) }
    val shape = RoundedCornerShape(11.dp)
    val scale by animateFloatAsState(
        if (focused) UiPresetState.config.focusScale else 1f,
        TvMotion.focusSpring(), label = "ottScale",
    )
    Box(
        modifier.width(layout.ottWidth).height(layout.ottHeight)
            .graphicsLayer {
                scaleX = scale; scaleY = scale
                shadowElevation = if (focused) 24f else 0f
                this.shape = shape; clip = true
            }
            .onFocusChanged { focused = it.isFocused; if (it.isFocused) onFocused() }
            .tvClickable { onClick() },
    ) {
        when {
            ott.logo.isNotBlank() -> Box(
                Modifier.fillMaxSize().background(
                    if (art != null) Brush.linearGradient(art.bg)
                    else Brush.linearGradient(listOf(Panel, Panel))
                )
            ) {
                AsyncImage(
                    model = ott.logo, contentDescription = ott.name,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                )
            }
            art != null -> OttArtworkTile(art, layout.ottWidth.value)
            else -> Box(
                Modifier.fillMaxSize().background(Panel),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    ott.name, color = Color.White,
                    fontSize = 21.sp, fontWeight = FontWeight.Black,
                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Box(
            Modifier.matchParentSize().border(
                if (focused) 3.dp else 1.dp,
                if (focused) Color.White else Color.White.copy(alpha = 0.14f),
                shape,
            ),
        )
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
 * First entry starts at the top with focus on Play and NO scrolling.
 * Later entries restore the exact element left from: player Back ->
 * the launched episode, related Back -> the clicked related card,
 * modal dismiss -> whatever held focus. Play Down moves explicitly
 * to the first section row (season chips / episodes / cast /
 * related), and section rows move Up/Down explicitly at the same
 * index, so geometry never skips a row or lands on a header.
 *
 * Episode durations: the API duration wins; blank ones are probed
 * from the episode's m3u8 playlist (EXTINF sum) for the VISIBLE
 * season only, at most 4 probes in parallel, cached by URL in the
 * BrowseCache. Cards show "…" while probing and update one by one
 * as each probe lands.
 */
/** One focusable Detail section row: ordered focus keys + column item. */
private data class DetailSectionFocus(
    val id: String,
    val columnIndex: Int,
    val keys: List<String>,
)

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DetailScreen(
    detail: ContentDetail,
    accent: Color,
    store: Store,
    state: DetailBrowseState,
    browse: BrowseCache,
    entryEnabled: Boolean,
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

    val scope = rememberCoroutineScope()
    val restoreRequester = remember { FocusRequester() }

    // Focusable sections below the header, in page order. Season
    // chips and episodes share one LazyColumn item; cast and related
    // are their own items. Column indices follow that layout.
    val sections: List<DetailSectionFocus> = buildList {
        var column = 1 // header item sits at 0
        if (!detail.isMovie && detail.episodes.isNotEmpty()) {
            if (detail.seasons.size > 1) {
                add(DetailSectionFocus(
                    "seasons", column,
                    detail.seasons.map { FocusKeys.detailSeason(it) },
                ))
            }
            add(DetailSectionFocus(
                "episodes", column,
                visibleEpisodes.map {
                    FocusKeys.detailEpisode(it.season, it.number)
                },
            ))
            column++
        }
        if (detail.cast.isNotEmpty()) {
            add(DetailSectionFocus(
                "cast", column,
                detail.cast.take(16).mapIndexed { index, member ->
                    FocusKeys.detailCast(index, member.name)
                },
            ))
            column++
        }
        if (detail.related.isNotEmpty()) {
            add(DetailSectionFocus(
                "related", column,
                detail.related.map { FocusKeys.detailRelated(it) },
            ))
        }
    }
    val validKeys = setOf(
        FocusKeys.DETAIL_PLAY, FocusKeys.DETAIL_BACK, FocusKeys.DETAIL_MY_LIST,
    ) + sections.flatMap { it.keys }
    // First entry: Play at the top. Later entries: the exact element
    // left from, validated against what still exists.
    val restoreTarget = if (!state.entered) {
        FocusKeys.DETAIL_PLAY
    } else {
        state.focusedKey?.takeIf { it in validKeys } ?: FocusKeys.DETAIL_PLAY
    }

    fun Modifier.detailRestoreFocus(key: String): Modifier =
        this
            .then(
                if (restoreTarget == key) {
                    Modifier.focusRequester(restoreRequester)
                } else Modifier
            )
            .onFocusChanged {
                if (it.hasFocus) {
                    state.actualFocusedKey = key
                } else if (state.actualFocusedKey == key) {
                    state.actualFocusedKey = null // no stale identity
                }
            }

    var detailFocusJob by remember { mutableStateOf<Job?>(null) }
    var detailFocusTarget by remember { mutableStateOf<String?>(null) }

    /** Move focus to [key] by identity, scrolling it into
     *  composition and verifying focus actually landed there. */
    fun focusDetailKey(key: String) {
        // Every press restarts the move (see Home): a stuck
        // job must never swallow later D-pad presses.
        detailFocusJob?.cancel()
        detailFocusTarget = key
        detailFocusJob = scope.launch {
            try {
                state.focusedKey = key
                val section = sections.firstOrNull { key in it.keys }
                val landed = restoreFocus(restoreRequester, scroll = {
                    if (section == null) {
                        // Header (Back/Play/My List): unconditional
                        // top scroll on every attempt. Checking
                        // firstVisibleItemIndex != 0 skipped the
                        // scroll when item 0 was composed but
                        // scrolled within itself (offset > 0),
                        // leaving Play clipped -- the Home hero
                        // trap pattern on the Detail page.
                        state.listState.scrollToItem(0)
                    } else {
                        if (!state.listState.itemUsablyVisible(
                                section.columnIndex
                            )
                        ) {
                            state.listState.scrollToItem(section.columnIndex)
                        }
                        val rowState = when (section.id) {
                            "seasons" -> state.seasonRowState
                            "episodes" -> state.episodeRowState(season)
                            "cast" -> state.castState
                            else -> state.relatedState
                        }
                        val itemIndex = section.keys.indexOf(key)
                        if (itemIndex >= 0 &&
                            !rowState.itemUsablyVisible(itemIndex)
                        ) {
                            rowState.scrollToItem(itemIndex)
                        }
                    }
                }, isFocused = { state.actualFocusedKey == key })
                if (!landed) {
                    state.actualFocusedKey?.let { state.focusedKey = it }
                }
            } finally {
                if (detailFocusTarget == key) detailFocusTarget = null
            }
        }
    }

    // Entry / modal-dismiss restore. entryEnabled drops while the
    // loading scrim or error card covers the page; when it flips
    // back, the exact focused element is restored.
    LaunchedEffect(entryEnabled) {
        if (!entryEnabled) return@LaunchedEffect
        if (!state.entered) {
            state.entered = true
            state.focusedKey = FocusKeys.DETAIL_PLAY
            if (state.listState.firstVisibleItemIndex != 0 ||
                state.listState.firstVisibleItemScrollOffset != 0
            ) {
                state.listState.scrollToItem(0)
            }
            restoreFocus(restoreRequester)
        } else {
            focusDetailKey(restoreTarget)
        }
    }

    /** Section row keys: explicit Up/Down, dead-end Left/Right edges. */
    fun Modifier.detailSectionKeys(sectionId: String, itemIndex: Int): Modifier =
        onPreviewKeyEvent { event ->
            if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
            val pos = sections.indexOfFirst { it.id == sectionId }
            if (pos < 0) return@onPreviewKeyEvent false
            val section = sections[pos]
            when (event.key) {
                Key.DirectionUp -> {
                    if (pos > 0) {
                        val prev = sections[pos - 1]
                        focusDetailKey(
                            prev.keys[itemIndex.coerceIn(0, prev.keys.lastIndex)]
                        )
                    } else {
                        focusDetailKey(FocusKeys.DETAIL_PLAY)
                    }
                    true
                }
                Key.DirectionDown -> {
                    if (pos < sections.lastIndex) {
                        val next = sections[pos + 1]
                        focusDetailKey(
                            next.keys[itemIndex.coerceIn(0, next.keys.lastIndex)]
                        )
                    }
                    true // last section: dead end, consumed
                }
                Key.DirectionLeft -> itemIndex == 0
                Key.DirectionRight -> itemIndex >= section.keys.lastIndex
                else -> false
            }
        }

    /** Play / My List keys: Down to the first section, Up to Back. */
    fun Modifier.detailHeaderKeys(isPlay: Boolean): Modifier =
        onPreviewKeyEvent { event ->
            if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
            when (event.key) {
                Key.DirectionDown -> {
                    val first = sections.firstOrNull()
                    if (first != null) {
                        // Season chips: land on the selected season;
                        // every other first row: its first item.
                        val index = if (first.id == "seasons") {
                            detail.seasons.indexOf(season).coerceAtLeast(0)
                        } else 0
                        focusDetailKey(first.keys[index])
                    }
                    true
                }
                Key.DirectionUp -> {
                    focusDetailKey(FocusKeys.DETAIL_BACK)
                    true
                }
                Key.DirectionLeft -> isPlay
                Key.DirectionRight -> !isPlay
                else -> false
            }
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
                            .onPreviewKeyEvent { event ->
                                if (event.type != KeyEventType.KeyDown) {
                                    false
                                } else when (event.key) {
                                    Key.DirectionDown -> {
                                        focusDetailKey(FocusKeys.DETAIL_PLAY)
                                        true
                                    }
                                    Key.DirectionUp, Key.DirectionLeft,
                                    Key.DirectionRight -> true // dead ends
                                    else -> false
                                }
                            }
                            .detailRestoreFocus(FocusKeys.DETAIL_BACK)
                            .onFocusChanged {
                                if (it.hasFocus) {
                                    state.focusedKey = FocusKeys.DETAIL_BACK
                                }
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
                            Modifier.detailHeaderKeys(isPlay = true)
                                .detailRestoreFocus(FocusKeys.DETAIL_PLAY)
                                .onFocusChanged {
                                    if (it.hasFocus) {
                                        state.focusedKey = FocusKeys.DETAIL_PLAY
                                    }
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
                                state.focusedKey = FocusKeys.DETAIL_PLAY
                                onPlay(detail.defaultEpisode)
                            }
                        }
                        Spacer(Modifier.width(12.dp))
                        Box(
                            Modifier.detailHeaderKeys(isPlay = false)
                                .detailRestoreFocus(FocusKeys.DETAIL_MY_LIST)
                                .onFocusChanged {
                                    if (it.hasFocus) {
                                        state.focusedKey = FocusKeys.DETAIL_MY_LIST
                                    }
                                }
                        ) {
                            PlayerButton(if (inList) "In My List" else "Add to My List", accent) {
                                state.focusedKey = FocusKeys.DETAIL_MY_LIST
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
                                itemsIndexed(detail.seasons, key = { _, it -> it }) { itemIndex, s ->
                                    val chipKey = FocusKeys.detailSeason(s)
                                    Box(
                                        Modifier.detailSectionKeys("seasons", itemIndex)
                                            .detailRestoreFocus(chipKey)
                                            .onFocusChanged {
                                                if (it.hasFocus) state.focusedKey = chipKey
                                            }
                                    ) {
                                        PlayerButton("Season $s", accent, selected = season == s) {
                                            season = s
                                            state.season = s
                                            state.focusedKey = chipKey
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
                            itemsIndexed(
                                visibleEpisodes,
                                key = { _, it -> "${it.season}:${it.number}" },
                            ) { itemIndex, ep ->
                                val episodeKey =
                                    FocusKeys.detailEpisode(ep.season, ep.number)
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
                                    modifier = Modifier
                                        .detailSectionKeys("episodes", itemIndex)
                                        .detailRestoreFocus(episodeKey),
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
                        LazyRow(
                            userScrollEnabled = false,
                            state = state.castState,
                            horizontalArrangement = Arrangement.spacedBy(18.dp),
                        ) {
                            itemsIndexed(
                                detail.cast.take(16),
                                key = { index, member -> "$index:${member.name}" },
                            ) { itemIndex, member ->
                                // Focusable so D-pad Down can reach the
                                // Cast row (it was display-only and
                                // focus jumped over it). OK is harmless:
                                // it flashes the avatar/name as feedback
                                // and focus stays on the cast member.
                                val castKey = FocusKeys.detailCast(itemIndex, member.name)
                                var castFocused by remember(castKey) { mutableStateOf(false) }
                                var castPressed by remember(castKey) { mutableStateOf(false) }
                                LaunchedEffect(castPressed) {
                                    if (castPressed) {
                                        delay(400)
                                        castPressed = false
                                    }
                                }
                                val castScale by animateFloatAsState(
                                    if (castFocused) 1.06f else 1f,
                                    TvMotion.focusSpring(), label = "castScale",
                                )
                                Column(
                                    Modifier.width(110.dp)
                                        .detailSectionKeys("cast", itemIndex)
                                        .detailRestoreFocus(castKey)
                                        .graphicsLayer(scaleX = castScale, scaleY = castScale)
                                        .onFocusChanged {
                                            castFocused = it.isFocused
                                            if (it.isFocused) state.focusedKey = castKey
                                        }
                                        .tvClickable {
                                            state.focusedKey = castKey
                                            castPressed = true
                                        }
                                        .padding(4.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                ) {
                                    AsyncImage(
                                        member.avatar, contentDescription = member.name,
                                        modifier = Modifier.size(86.dp)
                                            .clip(RoundedCornerShape(presetCorner(43.dp)))
                                            .background(if (castPressed) accent else Panel)
                                            .border(
                                                if (castFocused) 3.dp else 0.dp,
                                                if (castFocused) accent else Color.Transparent,
                                                RoundedCornerShape(presetCorner(43.dp)),
                                            ),
                                        contentScale = ContentScale.Crop,
                                    )
                                    Spacer(Modifier.height(8.dp))
                                    Text(member.name, color = if (castFocused || castPressed) accent else Color.White, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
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
                            itemsIndexed(detail.related, key = { _, it -> it.cardKey() }) { itemIndex, item ->
                                val relatedKey = FocusKeys.detailRelated(item)
                                PosterCard(
                                    item, accent,
                                    modifier = Modifier
                                        .detailSectionKeys("related", itemIndex)
                                        .detailRestoreFocus(relatedKey),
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
