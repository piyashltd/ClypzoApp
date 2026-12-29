package com.clypzo.tv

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
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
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
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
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
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(background = Bg, primary = UiPresetState.config.accent, surface = Panel)) {
                ClypzoTvApp()
            }
        }
    }
}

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
    // Hoisted browse cache: tab/section/filter/scroll/focus survive
    // Detail, Player and See All, so Back returns with no refetch.
    val browse = remember { BrowseCache() }
    var seeAll by remember { mutableStateOf<SeeAllRequest?>(null) }
    var detail by remember { mutableStateOf<ContentDetail?>(null) }
    var playRequest by remember { mutableStateOf<PlayRequest?>(null) }
    var loadingDetail by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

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
    val layout = remember(maxWidth, maxHeight) {
        tvLayoutMetrics(maxWidth.value, maxHeight.value)
    }
    CompositionLocalProvider(LocalTvLayout provides layout) {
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
                            fixedSection = seeAllRequest.section,
                            onBack = { seeAll = null },
                        )
                    } else when (screen) {
                        Screen.Home -> HomeScreen(
                            accent, store, config, browse.home,
                            onOpen = ::openDetail,
                            onSeeAll = { openSeeAll(it) },
                        )
                        Screen.Drama -> CategoryScreen(
                            "Drama", "drama", config.sectionsFor("drama"),
                            browse.tab("drama"), accent, onOpen = ::openDetail,
                        )
                        Screen.Series -> CategoryScreen(
                            "Series", "series", config.sectionsFor("series"),
                            browse.tab("series"), accent, onOpen = ::openDetail,
                        )
                        Screen.Movies -> CategoryScreen(
                            "Movies", "movies", config.sectionsFor("movies"),
                            browse.tab("movies"), accent, onOpen = ::openDetail,
                        )
                        Screen.Anime -> CategoryScreen(
                            "Anime", "anime", config.sectionsFor("anime"),
                            browse.tab("anime"), accent, onOpen = ::openDetail,
                        )
                        Screen.Search -> TvSearchScreen(accent, browse.search, onOpen = ::openDetail)
                        Screen.Watchlist -> TvWatchlistScreen(accent, store, browse.watchlist, onOpen = ::openDetail)
                        Screen.Settings -> TvSettingsScreen(accent, store, preset) { next ->
                            preset = next
                            store.uiPreset = next
                            UiPresetState.apply(next)
                        }
                    }
                }
              }
              // Layout structure follows the preset: Ambient Glass
              // floats a centered top pill bar; Cinema Dark and
              // Otaku Grid keep a left rail (collapsible labels vs
              // icon-only). Browse/detail/player state lives above
              // this, so switching presets keeps tab and backstack.
              CompositionLocalProvider(LocalUiPreset provides UiPresets.configFor(preset)) {
                when (UiPresets.configFor(preset).navStyle) {
                    TvNavStyle.FLOATING_TOP_PILL -> Column(Modifier.fillMaxSize()) {
                        TopPillMenu(screen, accent) { selectScreen(it) }
                        Box(Modifier.weight(1f).fillMaxWidth()) { content() }
                    }
                    else -> Row(Modifier.fillMaxSize()) {
                        SideMenu(screen, accent, preset) { selectScreen(it) }
                        Box(Modifier.weight(1f).fillMaxHeight()) { content() }
                    }
                }
              }
            }
        }
        if (loadingDetail) {
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.55f)), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = accent)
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
    }
    }
    }
}

private val NavItems = listOf(
    Screen.Home to "Home", Screen.Drama to "Drama", Screen.Series to "Series",
    Screen.Movies to "Movies", Screen.Anime to "Anime",
    Screen.Search to "Search", Screen.Watchlist to "My List", Screen.Settings to "Settings",
)

/**
 * Left navigation rail. Cinema Dark: collapsible translucent rail --
 * icons only until focus enters, then labels expand. Otaku Grid:
 * ultra-slim icon-only rail that never expands, maximising the
 * browsing width. Ambient Glass does not use this (top pill bar).
 */
@Composable
private fun SideMenu(current: Screen, accent: Color, preset: UiPreset, onSelect: (Screen) -> Unit) {
    val layout = LocalTvLayout.current
    val iconOnly = preset == UiPreset.OTAKU_GRID
    var menuFocused by remember { mutableStateOf(false) }
    val expanded = !iconOnly && menuFocused
    val width by androidx.compose.animation.core.animateDpAsState(
        when {
            iconOnly -> 72.dp
            expanded -> layout.menuWidth + 44.dp
            else -> 84.dp
        },
        tween(220), label = "railWidth",
    )
    Column(
        Modifier.width(width).fillMaxHeight()
            .padding(start = 14.dp, top = 18.dp, bottom = 18.dp)
            .background(Panel, RoundedCornerShape(presetCorner(24.dp)))
            .onFocusChanged { menuFocused = it.hasFocus }
            .padding(vertical = 16.dp, horizontal = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("C", color = accent, fontSize = 34.sp, fontWeight = FontWeight.Black)
        if (expanded) {
            Text("CLYPZO TV", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.height(18.dp))
        NavItems.forEach { (screen, label) ->
            MenuItem(
                label, selected = current == screen, accent = accent,
                showLabel = expanded,
            ) { onSelect(screen) }
            Spacer(Modifier.height(8.dp))
        }
    }
}

/** Ambient Glass: floating centered top pill navigation bar. */
@Composable
private fun TopPillMenu(current: Screen, accent: Color, onSelect: (Screen) -> Unit) {
    Box(Modifier.fillMaxWidth().padding(top = 16.dp), contentAlignment = Alignment.Center) {
        Row(
            Modifier.background(Panel, RoundedCornerShape(50))
                .border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(50))
                .padding(horizontal = 10.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("C", color = accent, fontSize = 22.sp, fontWeight = FontWeight.Black,
                modifier = Modifier.padding(horizontal = 8.dp))
            NavItems.forEach { (screen, label) ->
                MenuItem(label, selected = current == screen, accent = accent, pill = true) {
                    onSelect(screen)
                }
            }
        }
    }
}

@Composable
private fun MenuItem(
    label: String,
    selected: Boolean,
    accent: Color,
    showLabel: Boolean = true,
    pill: Boolean = false,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val cfg = UiPresetState.config
    val scale by animateFloatAsState(
        if (focused) cfg.focusScale else 1f, tween(160), label = "menuScale",
    )
    val background by animateColorAsState(
        if (focused) accent else if (selected) accent.copy(alpha = 0.22f) else Color.Transparent,
        tween(160), label = "menuBackground",
    )
    Box(
        Modifier.then(if (pill) Modifier else Modifier.fillMaxWidth())
            .scale(scale)
            .background(
                background,
                if (pill) RoundedCornerShape(50) else RoundedCornerShape(presetCorner(12.dp)),
            )
            .onFocusChanged { focused = it.isFocused }
            .focusable().clickable { onClick() }
            .padding(vertical = 10.dp, horizontal = if (pill) 16.dp else 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            if (showLabel) label else label.take(1),
            color = if (focused) Color.Black else Color.White,
            fontSize = if (showLabel) 14.sp else 17.sp,
            fontWeight = FontWeight.SemiBold, maxLines = 1,
        )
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
    // Restore the exact item left from: scroll the column to its row
    // and the row to the item (only when not already visible), then
    // retry requestFocus. Waits for the row if it is still loading.
    LaunchedEffect(state.rowsById.size) {
        if (focusRestored) return@LaunchedEffect
        val key = state.focusedKey ?: return@LaunchedEffect
        if (key.startsWith("hero|")) {
            focusRestored = true
            restoreFocus(restoreCardFocus)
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
                animationSpec = tween(900),
                label = "heroBackdrop",
            ) { current ->
                AsyncImage(
                    model = current.backdrop.ifBlank { current.poster },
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
                    start = layout.pagePadding, top = layout.pagePadding,
                    bottom = layout.pagePadding,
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
                                    (fadeIn(tween(600)) + slideInVertically(tween(600)) { it / 6 })
                                        .togetherWith(fadeOut(tween(400)))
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
                                                    if (state.focusedKey == focusKey) {
                                                        Modifier.focusRequester(restoreCardFocus)
                                                    } else Modifier
                                                )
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
                                    contentPadding = PaddingValues(end = layout.pagePadding),
                                ) {
                                    items(progress, key = { it.type + ":" + it.id }) { p ->
                                        val key = FocusKeys.homeContinue(row.id, p.type, p.id)
                                        ContinueCard(
                                            p, accent,
                                            modifier = Modifier.animateItem().then(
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
                                    contentPadding = PaddingValues(end = layout.pagePadding),
                                ) {
                                    items(config.enabledOtt, key = { it.name }) { ott ->
                                        val key = FocusKeys.homeOtt(row.id, ott.name)
                                        OttCard(
                                            ott, accent,
                                            modifier = Modifier.animateItem().then(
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
                                            contentPadding = PaddingValues(end = layout.pagePadding),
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
                                                Modifier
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
                                            contentPadding = PaddingValues(end = layout.pagePadding),
                                        ) {
                                            items(data.items, key = { it.type + ":" + it.id }) { item ->
                                                val key = FocusKeys.homePoster(row.id, item)
                                                PosterCard(
                                                    item, accent,
                                                    modifier = Modifier.animateItem().then(
                                                        if (key == state.focusedKey) {
                                                            Modifier.focusRequester(restoreCardFocus)
                                                        } else Modifier
                                                    ),
                                                    onFocused = {
                                                        state.hero = item
                                                        state.focusedKey = key
                                                    },
                                                ) { state.focusedKey = key; onOpen(item) }
                                            }
                                            // Trailing See All tile at the end
                                            // of the row, same as the header.
                                            item(key = "see-all-tile") {
                                                val tileKey = FocusKeys.homeSeeAllTile(row.id)
                                                SeeAllTile(
                                                    row.title, accent,
                                                    modifier = if (tileKey == state.focusedKey) {
                                                        Modifier.focusRequester(restoreCardFocus)
                                                    } else Modifier,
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
        Box(
            Modifier.width(110.dp).height(14.dp)
                .clip(RoundedCornerShape(presetCorner(7.dp))).background(Panel),
        )
        Spacer(Modifier.height(6.dp))
        Box(
            Modifier.width(70.dp).height(11.dp)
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
    val scale by animateFloatAsState(if (focused) UiPresetState.config.focusScale else 1f, tween(170), label = "seeAllScale")
    Column(
        modifier.width(layout.posterWidth)
            .scale(scale)
            .onFocusChanged { focused = it.isFocused; if (it.isFocused) onFocused() }
            .focusable().clickable { onClick() },
    ) {
        Box(
            Modifier.width(layout.posterWidth).height(layout.posterHeight)
                .clip(RoundedCornerShape(presetCorner(14.dp)))
                .background(if (focused) accent else Panel)
                .border(if (focused) 3.dp else 0.dp, Color.White, RoundedCornerShape(presetCorner(14.dp))),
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
    val scale by animateFloatAsState(if (focused) UiPresetState.config.focusScale else 1f, tween(170), label = "ottScale")
    Box(
        modifier.width(layout.ottWidth).height(layout.ottHeight)
            .scale(scale)
            .clip(RoundedCornerShape(presetCorner(16.dp)))
            .background(if (focused) accent else Panel)
            .border(if (focused) 3.dp else 0.dp, Color.White, RoundedCornerShape(presetCorner(16.dp)))
            .onFocusChanged { focused = it.isFocused; if (it.isFocused) onFocused() }
            .focusable().clickable { onClick() }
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
 * Catalog card, shaped by the active preset:
 * - Cinema Dark: portrait poster shelf card; focused card previews
 *   genre metadata inline.
 * - Ambient Glass: 16:9 landscape backdrop card, frosted-glass
 *   border, title/meta cleanly below the artwork.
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
        if (focused) cfg.focusScale else 1f, tween(170), label = "posterScale",
    )
    val borderColor by animateColorAsState(
        when {
            focused -> accent
            cfg.preset == UiPreset.AMBIENT_GLASS -> Color.White.copy(alpha = 0.16f)
            else -> Color.Transparent
        },
        tween(170), label = "posterBorder",
    )
    val landscape = cfg.cardStyle == TvCardStyle.LANDSCAPE_GLASS
    val cardWidth = when {
        landscape -> layout.posterWidth * 1.55f
        cfg.cardStyle == TvCardStyle.COMPACT_POSTER_GRID -> layout.posterWidth * 0.94f
        else -> layout.posterWidth
    }
    Column(
        modifier
            .then(if (fillWidth) Modifier.fillMaxWidth() else Modifier.width(cardWidth))
            .scale(scale)
            .onFocusChanged { focused = it.isFocused; if (it.isFocused) onFocused() }
            .focusable().clickable { onClick() },
    ) {
        Box(
            Modifier.fillMaxWidth()
                .then(
                    when {
                        landscape -> Modifier.aspectRatio(16f / 9f)
                        fillWidth -> Modifier.aspectRatio(1f / 1.4f)
                        else -> Modifier.height(layout.posterHeight * 0.94f)
                    }
                )
                .clip(RoundedCornerShape(presetCorner(14.dp)))
                .background(Panel)
                .border(
                    if (focused) cfg.focusBorder else 1.dp,
                    borderColor, RoundedCornerShape(presetCorner(14.dp)),
                ),
        ) {
            AsyncImage(
                if (landscape) item.backdrop.ifBlank { item.poster } else item.poster,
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
        }
        Spacer(Modifier.height(8.dp))
        Text(
            item.title,
            color = if (focused) accent else cfg.textPrimary,
            fontSize = layout.cardTitleSize, fontWeight = FontWeight.SemiBold,
            maxLines = if (landscape) 1 else 2, overflow = TextOverflow.Ellipsis,
        )
        Text(metaLine(item), color = Muted, fontSize = layout.cardMetaSize, maxLines = 1)
        // Cinema Dark: inline metadata preview on the focused card.
        if (focused && cfg.preset == UiPreset.CINEMA_DARK && item.genres.isNotEmpty()) {
            Text(
                item.genres.take(3).joinToString(" \u00B7 "),
                color = accent, fontSize = layout.cardMetaSize, maxLines = 1,
                overflow = TextOverflow.Ellipsis,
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
    val scale by animateFloatAsState(if (focused) UiPresetState.config.focusScale else 1f, tween(170), label = "continueScale")
    Column(
        modifier.width(layout.continueWidth).scale(scale)
            .onFocusChanged { focused = it.isFocused; if (it.isFocused) onFocused() }
            .focusable().clickable { onClick() },
    ) {
        Box(
            Modifier.width(layout.continueWidth).height(layout.continueHeight)
                .clip(RoundedCornerShape(presetCorner(14.dp)))
                .background(Color(0xFF1A1E25))
                .border(if (focused) 3.dp else 0.dp, accent, RoundedCornerShape(presetCorner(14.dp))),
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
            summary.backdrop.ifBlank { summary.poster }, contentDescription = null,
            modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop,
        )
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(listOf(Bg, Bg.copy(alpha = 0.78f), Color.Transparent))))
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, Bg.copy(alpha = 0.7f), Bg))))

        LazyColumn(
            Modifier.fillMaxSize(),
            userScrollEnabled = false,
            state = state.listState,
            contentPadding = PaddingValues(horizontal = layout.pagePadding, vertical = layout.pagePadding * 0.6f),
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
                            Spacer(Modifier.height(16.dp))
                        }
                        Text("Episodes", color = Color.White, fontSize = layout.rowTitleSize, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(14.dp))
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
                                    modifier = Modifier.animateItem().then(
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
            if (detail.cast.isNotEmpty()) {
                item {
                    Column {
                        Text("Cast", color = Color.White, fontSize = layout.rowTitleSize, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(12.dp))
                        LazyRow(userScrollEnabled = false, horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                            items(detail.cast.take(16)) { member ->
                                Column(Modifier.width(110.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                    AsyncImage(
                                        member.avatar, contentDescription = member.name,
                                        modifier = Modifier.size(86.dp).clip(RoundedCornerShape(presetCorner(43.dp))).background(Panel),
                                        contentScale = ContentScale.Crop,
                                    )
                                    Spacer(Modifier.height(8.dp))
                                    Text(member.name, color = Color.White, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    if (member.character.isNotBlank()) {
                                        Text(member.character, color = Muted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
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
                        LazyRow(userScrollEnabled = false, 
                            state = state.relatedState,
                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                        ) {
                            items(detail.related, key = { it.cardKey() }) { item ->
                                val relatedKey = "related:${item.cardKey()}"
                                PosterCard(
                                    item, accent,
                                    modifier = Modifier.animateItem().then(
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
    val scale by animateFloatAsState(if (focused) 1.05f else 1f, tween(170), label = "episodeScale")
    Column(
        modifier.width(layout.episodeWidth).scale(scale)
            .background(if (focused) accent else Panel, RoundedCornerShape(presetCorner(14.dp)))
            .border(if (focused) 2.dp else 0.dp, Color.White, RoundedCornerShape(presetCorner(14.dp)))
            .onFocusChanged { focused = it.isFocused; if (it.isFocused) onFocused() }
            .focusable().clickable { onClick() }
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
