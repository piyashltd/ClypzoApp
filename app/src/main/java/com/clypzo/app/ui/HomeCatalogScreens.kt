package com.clypzo.app.ui

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.clypzo.app.data.ApiClient
import com.clypzo.app.data.ContentSummary
import com.clypzo.app.data.ContinueEntry
import com.clypzo.app.data.ContinueWatchingStore
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONArray

/**
 * One-shot TV hero initial focus, remembered for the whole session.
 * Home is disposed/recreated on tab switches and Back from detail; only
 * the very first successful landing on the hero Watch button is forced.
 * After that, focus memory (rail steering / row restorers) decides, so
 * returning to Home never steals focus from where the user left it.
 */
private object TvHeroInitialFocusMemory {
    var landed: Boolean = false
}

/**
 * Home filter tabs (Phase 4): All / Movies / Series / Asian Drama /
 * Anime. [type] is the API content type ("drama" is the existing
 * Asian-drama catalog: Korean/Chinese/Turkish drama); null = All.
 * Selecting a tab re-slices the rows Home already fetched -- no extra
 * network round-trip, so tab switches are instant on phone and TV.
 */
private data class HomeTab(val label: String, val type: String?)

private val HOME_TABS = listOf(
    HomeTab("All", null),
    HomeTab("Movies", "movies"),
    HomeTab("Series", "series"),
    HomeTab("Asian Drama", "drama"),
    HomeTab("Anime", "anime"),
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    onItem: (ContentSummary) -> Unit,
    onContinue: (ContinueEntry) -> Unit = { onItem(it.summary) },
) {
    val isTv = LocalIsTv.current
    val heroWatchRequester = remember { FocusRequester() }
    var heroInitialFocusDone by remember {
        mutableStateOf(TvHeroInitialFocusMemory.landed)
    }
    var reloadKey by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var popular by remember { mutableStateOf<List<ContentSummary>>(emptyList()) }
    var recent by remember { mutableStateOf<List<ContentSummary>>(emptyList()) }
    var movies by remember { mutableStateOf<List<ContentSummary>>(emptyList()) }
    var series by remember { mutableStateOf<List<ContentSummary>>(emptyList()) }
    var anime by remember { mutableStateOf<List<ContentSummary>>(emptyList()) }
    var drama by remember { mutableStateOf<List<ContentSummary>>(emptyList()) }
    var banglaDubbed by remember { mutableStateOf<List<ContentSummary>>(emptyList()) }
    var homeTab by remember { mutableStateOf(HOME_TABS.first()) }
    val context = LocalContext.current
    var continueEntries by remember {
        mutableStateOf(ContinueWatchingStore.load(context))
    }
    // Refresh when Home comes back to the foreground (returning from a
    // title/player), so a just-watched title appears without a restart.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                continueEntries = ContinueWatchingStore.load(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(reloadKey) {
        loading = true
        error = null
        try {
            val (pop, rec) = ApiClient.trending(14)
            popular = pop
            recent = rec
            movies = ApiClient.contents(type = "movies", limit = 14)
            series = ApiClient.contents(type = "series", limit = 14)
            anime = ApiClient.contents(type = "anime", limit = 14)
            drama = ApiClient.contents(type = "drama", limit = 14)
            // Bangla Dubbed row: every category, ONLY the
            // bangla-dub/bangla-dubbed tags (filter=bangla-dubbed) --
            // not merely a Bangla audio track. Isolated with
            // runCatching so a failure here hides just this row
            // (ContentRow renders nothing when empty) instead of
            // failing the whole Home screen.
            banglaDubbed = runCatching {
                ApiClient.contents(filter = "bangla-dubbed", limit = 14)
            }.getOrDefault(emptyList())
        } catch (e: Exception) {
            error = e.message ?: "Could not load. Check your internet."
        }
        loading = false
    }

    // ---- Tab-filtered rows, derived from the lists already fetched ----
    val tabType = homeTab.type
    fun List<ContentSummary>.forTab(): List<ContentSummary> =
        if (tabType == null) this else filter { it.type == tabType }
    val category = when (tabType) {
        "movies" -> movies
        "series" -> series
        "anime" -> anime
        "drama" -> drama
        else -> emptyList()
    }
    val pool = (popular + recent + movies + series + anime + drama + banglaDubbed)
        .distinctBy { it.type + "/" + it.id }
    // Hero slider: latest updated titles first (the trending
    // endpoint's recently-added list), topped up from popular (and the
    // selected tab's category) so the slider always has up to 10
    // slides. Status ("Completed"/"Ongoing") is not shown in the hero
    // meta line; blank it on the copies handed to the slider (the
    // catalog filter sheet still filters by status).
    val heroItems = ((recent + popular).forTab() + category)
        .distinctBy { it.type + "/" + it.id }
        .take(10)
        .map { it.copy(status = "") }
    val trendingRow = (popular.forTab() +
        category.sortedByDescending { it.views })
        .distinctBy { it.type + "/" + it.id }
        .take(14)
    val latestRow = (recent.forTab() + category)
        .distinctBy { it.type + "/" + it.id }
        .take(14)
    val topRatedRow = pool.forTab()
        .filter { it.rating > 0 }
        .sortedWith(
            compareByDescending<ContentSummary> { it.rating }
                .thenByDescending { it.views }
        )
        .take(14)
    val rows = buildList {
        add("Trending Now" to trendingRow)
        add("Latest Releases" to latestRow)
        add("Top Rated" to topRatedRow)
        add("Bangla Dubbed" to banglaDubbed.forTab())
        if (tabType == null) {
            add("Movies" to movies)
            add("TV Series" to series)
            add("Anime" to anime)
            add("Asian Drama" to drama)
        } else {
            add(homeTab.label to category)
        }
    }

    when {
        loading && popular.isEmpty() -> HomeLoadingSkeleton()
        error != null && popular.isEmpty() -> ErrorState(error!!) { reloadKey++ }
        else -> {
            val feed: @Composable () -> Unit = {
                HomeFeed(
                    isTv = isTv,
                    homeTab = homeTab,
                    onTab = { homeTab = it },
                    heroItems = heroItems,
                    // Continue Watching is an All-tab row; a category
                    // tab stays focused on that category.
                    continueEntries = if (tabType == null) {
                        continueEntries
                    } else {
                        emptyList()
                    },
                    rows = rows,
                    // A failed pull-to-refresh keeps the old rows and
                    // shows this banner instead of blanking Home.
                    errorBanner = error,
                    onRetry = { reloadKey++ },
                    onItem = onItem,
                    onContinue = onContinue,
                    heroWatchRequester = heroWatchRequester,
                    requestHeroInitialFocus = isTv && !heroInitialFocusDone,
                    onHeroWatchFocusLanded = {
                        TvHeroInitialFocusMemory.landed = true
                        heroInitialFocusDone = true
                    },
                )
            }
            if (isTv) {
                // No pull-to-refresh on TV: D-pad overscroll at the top
                // must never trigger a reload.
                feed()
            } else {
                PullToRefreshBox(
                    isRefreshing = loading && popular.isNotEmpty(),
                    onRefresh = {
                        continueEntries = ContinueWatchingStore.load(context)
                        reloadKey++
                    },
                    modifier = Modifier.fillMaxSize(),
                ) { feed() }
            }
        }
    }
}

@Composable
private fun HomeFeed(
    isTv: Boolean,
    homeTab: HomeTab,
    onTab: (HomeTab) -> Unit,
    heroItems: List<ContentSummary>,
    continueEntries: List<ContinueEntry>,
    rows: List<Pair<String, List<ContentSummary>>>,
    errorBanner: String?,
    onRetry: () -> Unit,
    onItem: (ContentSummary) -> Unit,
    onContinue: (ContinueEntry) -> Unit,
    heroWatchRequester: FocusRequester,
    requestHeroInitialFocus: Boolean,
    onHeroWatchFocusLanded: () -> Unit,
) {
    // ▲ from the first rows returns to the hero Watch button, but only
    // when a hero is actually composed for this tab.
    val tvUpTarget = if (isTv && heroItems.isNotEmpty()) {
        heroWatchRequester
    } else {
        null
    }
    LazyColumn(
        // TV: remember/restore the focused row+poster when focus
        // leaves and re-enters the page column.
        modifier = Modifier.fillMaxSize().tvFocusRestorer(),
        contentPadding = PaddingValues(
            bottom = if (isTv) 32.dp else 0.dp
        ),
    ) {
        item {
            Spacer(Modifier.height(if (isTv) 24.dp else 12.dp))
            // Top filter tabs: All / Movies / Series / Asian Drama /
            // Anime. One D-pad row on TV (◀▶ between tabs, ▼ exits
            // to the hero).
            LazyRow(
                modifier = Modifier.tvFocusRestorer(),
                contentPadding = PaddingValues(
                    horizontal = if (isTv) TvContentPaddingH else 16.dp,
                ),
                horizontalArrangement = Arrangement.spacedBy(
                    if (isTv) 10.dp else 8.dp
                ),
            ) {
                items(HOME_TABS, key = { it.label }) { tab ->
                    FilterChip(
                        selected = homeTab == tab,
                        onClick = { onTab(tab) },
                        label = { Text(tab.label) },
                        modifier = Modifier.tvFocusRing(
                            cornerRadius = 10.dp,
                            focusedScale = 1.06f,
                        ),
                    )
                }
            }
            Spacer(Modifier.height(if (isTv) 20.dp else 12.dp))
            if (errorBanner != null) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(
                            horizontal = if (isTv) TvContentPaddingH else 16.dp,
                        )
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.errorContainer)
                        .padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                ) {
                    Text(
                        errorBanner,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(
                        onClick = onRetry,
                        modifier = Modifier.tvFocusRing(
                            cornerRadius = 28.dp,
                            focusedScale = 1.06f,
                        ),
                    ) { Text("Retry") }
                }
                Spacer(Modifier.height(12.dp))
            }
            if (heroItems.isNotEmpty()) {
                // TV initial focus: hero Watch, deterministically on
                // first load only (the rail does not race it; see
                // TvHeroInitialFocusMemory). The requester also lets
                // the first row's ▲ return straight to Watch.
                HeroSlider(
                    items = heroItems,
                    onItem = onItem,
                    requestInitialFocus = requestHeroInitialFocus,
                    tvWatchFocusRequester = heroWatchRequester,
                    onTvWatchFocusLanded = onHeroWatchFocusLanded,
                )
            }
            Spacer(Modifier.height(if (isTv) 28.dp else 16.dp))
        }
        item {
            ContinueWatchingRow(
                entries = continueEntries,
                onResume = onContinue,
                tvUpFocusTarget = tvUpTarget,
            )
        }
        items(rows, key = { it.first }) { (title, rowItems) ->
            ContentRow(
                title,
                rowItems,
                // ▲ from the first row always returns to the hero.
                tvUpFocusTarget = if (title == "Trending Now") {
                    tvUpTarget
                } else {
                    null
                },
                onItem = onItem,
            )
        }
        item { Spacer(Modifier.height(if (isTv) 8.dp else 24.dp)) }
    }
}

/**
 * One quick-filter chip. Most chips are a single server `tag=` (same tag
 * ids as the website catalog); the Bangla chips use the dedicated
 * `filter=` param instead, because neither rule is a single tag:
 *  - Bangla Dubbed (every category): ONLY titles tagged `bangla-dub`
 *    or `bangla-dubbed` -- a Bangla audio/language track alone does
 *    not qualify.
 *  - Bangla Movies (Movies only): movies with Bangla (BN)
 *    audio/language, regardless of tag.
 * `key` is the stable chip identity ("all" chip uses ""); exactly one
 * of [tag]/[filter] is set, or neither for All.
 */
private data class CatalogSection(
    val key: String,
    val label: String,
    val tag: String? = null,
    val filter: String? = null,
)

private fun tagSection(id: String, label: String) =
    CatalogSection(key = id, label = label, tag = id)

private val banglaDubbedSection = CatalogSection(
    key = "bangla-dubbed", label = "Bangla Dubbed", filter = "bangla-dubbed",
)

private fun catalogSections(type: String): List<CatalogSection> = when (type) {
    "movies" -> listOf(
        CatalogSection("", "All"),
        tagSection("south-indian", "South Indian"),
        tagSection("bollywood", "Bollywood"),
        tagSection("hollywood", "Hollywood"),
        CatalogSection(
            key = "bangla-movies", label = "Bangla Movies",
            filter = "bangla-movies",
        ),
        banglaDubbedSection,
        tagSection("hindi-dubbed", "Hindi Dubbed"),
        tagSection("dual-audio", "Dual Audio"),
    )
    "series" -> listOf(
        CatalogSection("", "All"),
        tagSection("south-indian", "South Indian Series"),
        tagSection("k-drama", "K-Drama"),
        tagSection("netflix", "Netflix Originals"),
        tagSection("hindi-dubbed", "Hindi Dubbed"),
        banglaDubbedSection,
        tagSection("bangla", "Bangla Series & Natok"),
        tagSection("ongoing", "Ongoing Series"),
    )
    "anime" -> listOf(
        CatalogSection("", "All"),
        tagSection("hindi-dubbed", "Hindi Dubbed Anime"),
        banglaDubbedSection,
        tagSection("sub", "Subbed Anime"),
        tagSection("ongoing", "Ongoing Anime"),
        tagSection("action", "Action & Shonen"),
    )
    "drama" -> listOf(
        CatalogSection("", "All"),
        tagSection("k-drama", "Korean Drama"),
        tagSection("c-drama", "Chinese Drama"),
        tagSection("turkish", "Turkish Drama"),
        tagSection("hindi-dubbed", "Hindi Dubbed"),
        banglaDubbedSection,
        tagSection("bangla", "Bangla Natok"),
    )
    else -> listOf(CatalogSection("", "All"), banglaDubbedSection)
}

private enum class CatalogSort(val label: String) {
    LATEST("Latest"), TOP_RATED("Top Rated"), POPULAR("Popular")
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun CatalogScreen(type: String, onItem: (ContentSummary) -> Unit) {
    val isTv = LocalIsTv.current
    val scope = rememberCoroutineScope()
    var reloadKey by remember(type) { mutableIntStateOf(0) }
    var page by remember(type) { mutableIntStateOf(1) }
    var loading by remember(type) { mutableStateOf(true) }
    var loadingMore by remember(type) { mutableStateOf(false) }
    var error by remember(type) { mutableStateOf<String?>(null) }
    var items by remember(type) { mutableStateOf<List<ContentSummary>>(emptyList()) }
    var hasMore by remember(type) { mutableStateOf(true) }
    val gridState = rememberLazyGridState()

    // Server-side filters (API params). The selected chip carries
    // either a tag= or a dedicated filter= (see CatalogSection).
    val sections = remember(type) { catalogSections(type) }
    var sectionKey by remember(type) { mutableStateOf("") }
    val section = sections.firstOrNull { it.key == sectionKey } ?: sections.first()
    var status by remember(type) { mutableStateOf<String?>(null) }
    var language by remember(type) { mutableStateOf<String?>(null) }
    var query by remember(type) { mutableStateOf("") }
    var debouncedQuery by remember(type) { mutableStateOf("") }
    // Client-side filters (API has no genre/year params)
    var genre by remember(type) { mutableStateOf<String?>(null) }
    var year by remember(type) { mutableStateOf<String?>(null) }
    var sort by remember(type) { mutableStateOf(CatalogSort.LATEST) }
    var sheetOpen by remember(type) { mutableStateOf(false) }
    var autoPages by remember(type) { mutableIntStateOf(0) }
    // TV: the first poster takes initial focus once, when the grid first
    // appears; after that, filtering/searching must not steal focus back
    // from the controls the user is operating.
    var initialPosterFocusDone by remember(type) { mutableStateOf(false) }

    val activeCount = listOf(status, language, genre, year).count { it != null }
    val anyFilter = sectionKey.isNotEmpty() || activeCount > 0 || debouncedQuery.isNotBlank()

    fun clearAll() {
        sectionKey = ""; status = null; language = null; genre = null; year = null
        query = ""; debouncedQuery = ""; sort = CatalogSort.LATEST
    }

    LaunchedEffect(query) {
        delay(400)
        debouncedQuery = query.trim()
    }

    suspend fun fetchPage(p: Int): List<ContentSummary> = ApiClient.contents(
        type = type, page = p, limit = 24,
        query = debouncedQuery.ifBlank { null },
        tag = section.tag, filter = section.filter,
        status = status, language = language,
    )

    LaunchedEffect(type, reloadKey, sectionKey, status, language, debouncedQuery) {
        loading = true
        error = null
        page = 1
        autoPages = 0
        try {
            val first = fetchPage(1)
            items = first
            hasMore = first.size >= 24
        } catch (e: Exception) {
            error = e.message ?: "Could not load. Check your internet."
        }
        loading = false
    }

    fun loadMore() {
        if (loadingMore || loading || !hasMore) return
        loadingMore = true
        scope.launch {
            try {
                val next = fetchPage(page + 1)
                if (next.isEmpty()) {
                    hasMore = false
                } else {
                    page += 1
                    items = (items + next).distinctBy { it.type + "/" + it.id }
                    hasMore = next.size >= 24
                }
            } catch (_: Exception) {
                hasMore = false
            }
            loadingMore = false
        }
    }

    val filtered = remember(items, genre, year, sort) {
        val base = items.filter { item ->
            (genre == null || item.genres.any { it.equals(genre, ignoreCase = true) }) &&
                (year == null || item.year == year)
        }
        when (sort) {
            CatalogSort.LATEST -> base
            CatalogSort.TOP_RATED -> base.sortedByDescending { it.rating }
            CatalogSort.POPULAR -> base.sortedByDescending { it.views }
        }
    }

    // Client filter matched nothing on loaded pages: pull more (bounded).
    LaunchedEffect(filtered.size, hasMore, loading, loadingMore, genre, year) {
        if ((genre != null || year != null) && filtered.isEmpty() && items.isNotEmpty() &&
            hasMore && !loading && !loadingMore && autoPages < 5
        ) {
            autoPages++
            loadMore()
        }
    }

    LaunchedEffect(gridState, hasMore, loadingMore, filtered.size) {
        snapshotFlow { gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }
            .collect { lastVisible ->
                if (filtered.isNotEmpty() && lastVisible >= filtered.size - 6) loadMore()
            }
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    start = if (isTv) TvContentPaddingH else 16.dp,
                    end = if (isTv) 16.dp else 8.dp,
                    top = if (isTv) 16.dp else 12.dp,
                ),
        ) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("Search in this category…") },
                leadingIcon = { Icon(AppIcons.Search, contentDescription = null) },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { query = "" }) {
                            Icon(AppIcons.Close, contentDescription = "Clear search")
                        }
                    }
                },
                singleLine = true,
                modifier = Modifier
                    .weight(1f)
                    .tvFocusRing(cornerRadius = 12.dp, focusedScale = 1.01f),
            )
            IconButton(
                onClick = { sheetOpen = true },
                modifier = Modifier.tvFocusRing(
                    cornerRadius = 28.dp,
                    focusedScale = 1.1f,
                ),
            ) {
                BadgedBox(badge = {
                    if (activeCount > 0) Badge { Text(activeCount.toString()) }
                }) {
                    Icon(AppIcons.Tune, contentDescription = "Filters")
                }
            }
        }

        LazyRow(
            modifier = Modifier.tvFocusRestorer(),
            contentPadding = PaddingValues(
                horizontal = if (isTv) TvContentPaddingH else 16.dp,
                vertical = if (isTv) 12.dp else 10.dp,
            ),
            horizontalArrangement = Arrangement.spacedBy(
                if (isTv) 10.dp else 8.dp
            ),
        ) {
            items(sections, key = { it.key.ifEmpty { "all" } }) { chip ->
                FilterChip(
                    selected = sectionKey == chip.key,
                    onClick = { sectionKey = chip.key },
                    label = { Text(chip.label) },
                    modifier = Modifier.tvFocusRing(
                        cornerRadius = 10.dp,
                        focusedScale = 1.06f,
                    ),
                )
            }
        }

        SingleChoiceSegmentedButtonRow(
            // One D-pad group on TV: ◀▶ moves between sort options,
            // ▲▼ exits to the chips/grid.
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = if (isTv) TvContentPaddingH else 16.dp)
                .tvFocusGroup(),
        ) {
            CatalogSort.entries.forEachIndexed { index, entry ->
                SegmentedButton(
                    selected = sort == entry,
                    onClick = { sort = entry },
                    shape = SegmentedButtonDefaults.itemShape(
                        index = index, count = CatalogSort.entries.size,
                    ),
                    label = { Text(entry.label) },
                    modifier = Modifier.tvFocusRing(
                        cornerRadius = 10.dp,
                        focusedScale = 1.04f,
                    ),
                )
            }
        }
        Spacer(Modifier.height(if (isTv) 12.dp else 8.dp))

        when {
            loading && items.isEmpty() -> GridLoadingSkeleton()
            error != null && items.isEmpty() -> ErrorState(error!!) { reloadKey++ }
            filtered.isEmpty() -> Box(
                Modifier.fillMaxSize().padding(24.dp),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        if (anyFilter) "No titles match these filters."
                        else "Nothing here yet.",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (anyFilter) {
                        Spacer(Modifier.height(12.dp))
                        OutlinedButton(
                            onClick = { clearAll() },
                            modifier = Modifier.tvFocusRing(
                                cornerRadius = 28.dp,
                                focusedScale = 1.06f,
                            ),
                        ) { Text("Clear filters") }
                    }
                }
            }
            else -> LazyVerticalGrid(
                columns = GridCells.Adaptive(
                    minSize = if (isTv) 148.dp else 110.dp,
                ),
                state = gridState,
                contentPadding = if (isTv) {
                    PaddingValues(horizontal = TvContentPaddingH, vertical = 16.dp)
                } else {
                    PaddingValues(16.dp)
                },
                horizontalArrangement = Arrangement.spacedBy(
                    if (isTv) 20.dp else 12.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(
                    if (isTv) 24.dp else 16.dp,
                ),
                modifier = Modifier.fillMaxSize().tvFocusRestorer(),
            ) {
                itemsIndexed(
                    filtered,
                    key = { _, item -> item.type + "/" + item.id },
                ) { index, item ->
                    PosterCard(
                        item = item,
                        // TV initial focus: first poster, once per
                        // catalog entry (see initialPosterFocusDone).
                        requestTvInitialFocus =
                            index == 0 && !initialPosterFocusDone,
                        onTvFocusChanged = if (index == 0) {
                            { focused ->
                                if (focused) initialPosterFocusDone = true
                            }
                        } else {
                            null
                        },
                    ) { onItem(item) }
                }
                if (loadingMore) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            repeat(3) { PosterSkeleton(Modifier.weight(1f)) }
                        }
                    }
                }
            }
        }
    }

    if (sheetOpen) {
        var draftStatus by remember { mutableStateOf(status) }
        var draftLanguage by remember { mutableStateOf(language) }
        var draftGenre by remember { mutableStateOf(genre) }
        var draftYear by remember { mutableStateOf(year) }
        val genres = remember(items) {
            items.flatMap { it.genres }.distinct().sorted()
        }
        val years = remember(items) {
            items.map { it.year }.filter { it.length == 4 }.distinct().sortedDescending()
        }
        ModalBottomSheet(
            onDismissRequest = { sheetOpen = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = if (isTv) 48.dp else 20.dp)
                    .padding(bottom = 28.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "Filters",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(
                        onClick = {
                            draftStatus = null; draftLanguage = null
                            draftGenre = null; draftYear = null
                        },
                        modifier = Modifier.tvFocusRing(
                            cornerRadius = 28.dp,
                            focusedScale = 1.06f,
                        ),
                    ) { Text("Clear all") }
                }
                Spacer(Modifier.height(8.dp))

                FilterSection("Status") {
                    listOf<String?>(null, "Ongoing", "Completed").forEach { value ->
                        FilterChip(
                            selected = draftStatus == value,
                            onClick = { draftStatus = value },
                            label = { Text(value ?: "All") },
                            modifier = Modifier.tvFocusRing(
                                cornerRadius = 10.dp,
                                focusedScale = 1.06f,
                            ),
                        )
                    }
                }
                FilterSection("Language") {
                    listOf<String?>(
                        null, "Hindi", "English", "Bangla", "Korean", "Japanese",
                    ).forEach { value ->
                        FilterChip(
                            selected = draftLanguage == value,
                            onClick = { draftLanguage = value },
                            label = { Text(value ?: "All") },
                            modifier = Modifier.tvFocusRing(
                                cornerRadius = 10.dp,
                                focusedScale = 1.06f,
                            ),
                        )
                    }
                }
                if (genres.isNotEmpty()) {
                    FilterSection("Genre") {
                        FilterChip(
                            selected = draftGenre == null,
                            onClick = { draftGenre = null },
                            label = { Text("All") },
                            modifier = Modifier.tvFocusRing(
                                cornerRadius = 10.dp,
                                focusedScale = 1.06f,
                            ),
                        )
                        genres.forEach { value ->
                            FilterChip(
                                selected = draftGenre == value,
                                onClick = { draftGenre = value },
                                label = { Text(value) },
                                modifier = Modifier.tvFocusRing(
                                    cornerRadius = 10.dp,
                                    focusedScale = 1.06f,
                                ),
                            )
                        }
                    }
                }
                if (years.isNotEmpty()) {
                    FilterSection("Year") {
                        FilterChip(
                            selected = draftYear == null,
                            onClick = { draftYear = null },
                            label = { Text("All") },
                            modifier = Modifier.tvFocusRing(
                                cornerRadius = 10.dp,
                                focusedScale = 1.06f,
                            ),
                        )
                        years.forEach { value ->
                            FilterChip(
                                selected = draftYear == value,
                                onClick = { draftYear = value },
                                label = { Text(value) },
                                modifier = Modifier.tvFocusRing(
                                    cornerRadius = 10.dp,
                                    focusedScale = 1.06f,
                                ),
                            )
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
                Button(
                    onClick = {
                        status = draftStatus; language = draftLanguage
                        genre = draftGenre; year = draftYear
                        autoPages = 0
                        sheetOpen = false
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(if (isTv) 56.dp else 50.dp)
                        .tvFocusRing(cornerRadius = 28.dp, focusedScale = 1.02f),
                ) { Text("Apply filters") }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FilterSection(title: String, content: @Composable () -> Unit) {
    Text(
        title,
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(top = 14.dp, bottom = 8.dp),
    )
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) { content() }
}

/**
 * Recent searches (Phase 5), newest first, capped at 10. Stored as a
 * small JSON array in SharedPreferences -- the same lightweight store
 * pattern as ContinueWatchingStore (no extra dependency). A query is
 * saved only on an explicit commit (keyboard Search action or opening
 * a result), never per keystroke, so partial typing does not pollute
 * the chips.
 */
private object RecentSearchStore {
    private const val PREFS_NAME = "clypzo_search"
    private const val KEY_RECENT = "recent_queries_json"
    private const val MAX_RECENT = 10

    fun load(context: Context): List<String> {
        val raw = prefs(context).getString(KEY_RECENT, null) ?: return emptyList()
        val array = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        return (0 until array.length())
            .map { array.optString(it).trim() }
            .filter { it.isNotEmpty() }
            .distinctBy { it.lowercase() }
            .take(MAX_RECENT)
    }

    fun save(context: Context, query: String) {
        val q = query.trim()
        if (q.length < 2) return
        val updated = (listOf(q) + load(context)
            .filterNot { it.equals(q, ignoreCase = true) })
            .take(MAX_RECENT)
        prefs(context).edit()
            .putString(KEY_RECENT, JSONArray(updated).toString())
            .apply()
    }

    fun clear(context: Context) {
        prefs(context).edit().remove(KEY_RECENT).apply()
    }

    private fun prefs(context: Context) =
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SearchScreen(onItem: (ContentSummary) -> Unit) {
    val isTv = LocalIsTv.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<ContentSummary>>(emptyList()) }
    var trending by remember { mutableStateOf<List<ContentSummary>>(emptyList()) }
    var recents by remember { mutableStateOf(RecentSearchStore.load(context)) }
    var loading by remember { mutableStateOf(false) }
    var loadingMore by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var reloadKey by remember { mutableIntStateOf(0) }
    var page by remember { mutableIntStateOf(1) }
    var hasMore by remember { mutableStateOf(false) }
    var autoPages by remember { mutableIntStateOf(0) }
    val gridState = rememberLazyGridState()

    // Multi-filter state (Phase 5). Type + language go to the server
    // (ApiClient.contents params); genre/year have no API params, so
    // they filter the loaded pages client-side, exactly like
    // CatalogScreen. Sort is client-side over loaded pages.
    var typeTab by remember { mutableStateOf(HOME_TABS.first()) }
    var language by remember { mutableStateOf<String?>(null) }
    var genre by remember { mutableStateOf<String?>(null) }
    var year by remember { mutableStateOf<String?>(null) }
    var sort by remember { mutableStateOf(CatalogSort.LATEST) }
    var sheetOpen by remember { mutableStateOf(false) }

    val sheetFilterCount = listOf(language, genre, year).count { it != null }
    val anyFilter = typeTab.type != null || sheetFilterCount > 0

    fun clearFilters() {
        typeTab = HOME_TABS.first()
        language = null; genre = null; year = null
        sort = CatalogSort.LATEST
    }

    fun openItem(item: ContentSummary) {
        RecentSearchStore.save(context, query)
        recents = RecentSearchStore.load(context)
        onItem(item)
    }

    LaunchedEffect(Unit) {
        runCatching { trending = ApiClient.trending(14).first }
    }

    LaunchedEffect(query, typeTab, language, reloadKey) {
        val q = query.trim()
        if (q.length < 2) {
            results = emptyList()
            loading = false
            error = null
            page = 1
            hasMore = false
            return@LaunchedEffect
        }
        delay(350) // debounce (Phase 5)
        loading = true
        error = null
        page = 1
        autoPages = 0
        try {
            val first = ApiClient.contents(
                type = typeTab.type, page = 1, limit = 24,
                query = q, language = language,
            )
            // Unfiltered search keeps the typo-tolerant suggest
            // fallback when the exact catalog search finds nothing.
            results = if (first.isEmpty() && typeTab.type == null &&
                language == null
            ) {
                ApiClient.suggest(q, limit = 24)
            } else {
                first
            }
            hasMore = first.size >= 24
        } catch (e: Exception) {
            error = e.message ?: "Search failed. Check your internet."
        }
        loading = false
    }

    fun loadMore() {
        if (loadingMore || loading || !hasMore) return
        val q = query.trim()
        if (q.length < 2) return
        val typeSnapshot = typeTab.type
        val languageSnapshot = language
        val nextPage = page + 1
        loadingMore = true
        scope.launch {
            try {
                val next = ApiClient.contents(
                    type = typeSnapshot, page = nextPage, limit = 24,
                    query = q, language = languageSnapshot,
                )
                // Discard the page if the search changed meanwhile.
                if (query.trim() == q && typeTab.type == typeSnapshot &&
                    language == languageSnapshot
                ) {
                    if (next.isEmpty()) {
                        hasMore = false
                    } else {
                        page = nextPage
                        results = (results + next)
                            .distinctBy { it.type + "/" + it.id }
                        hasMore = next.size >= 24
                    }
                }
            } catch (_: Exception) {
                hasMore = false
            }
            loadingMore = false
        }
    }

    val filtered = remember(results, genre, year, sort) {
        val base = results.filter { item ->
            (genre == null ||
                item.genres.any { it.equals(genre, ignoreCase = true) }) &&
                (year == null || item.year == year)
        }
        when (sort) {
            // Server order is latest-first for catalog search.
            CatalogSort.LATEST -> base
            CatalogSort.TOP_RATED -> base.sortedByDescending { it.rating }
            CatalogSort.POPULAR -> base.sortedByDescending { it.views }
        }
    }

    // Client filter matched nothing on loaded pages: pull more (bounded).
    LaunchedEffect(filtered.size, hasMore, loading, loadingMore, genre, year) {
        if ((genre != null || year != null) && filtered.isEmpty() &&
            results.isNotEmpty() && hasMore && !loading && !loadingMore &&
            autoPages < 5
        ) {
            autoPages++
            loadMore()
        }
    }

    LaunchedEffect(gridState, hasMore, loadingMore, filtered.size) {
        snapshotFlow { gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }
            .collect { lastVisible ->
                if (filtered.isNotEmpty() && lastVisible >= filtered.size - 6) {
                    loadMore()
                }
            }
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    start = if (isTv) TvContentPaddingH else 16.dp,
                    end = if (isTv) 16.dp else 8.dp,
                    top = 16.dp,
                ),
        ) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("Search movies, series, anime…") },
                leadingIcon = { Icon(AppIcons.Search, contentDescription = null) },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { query = "" }) {
                            Icon(AppIcons.Close, contentDescription = "Clear")
                        }
                    }
                },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(
                    onSearch = {
                        RecentSearchStore.save(context, query)
                        recents = RecentSearchStore.load(context)
                    },
                ),
                modifier = Modifier
                    .weight(1f)
                    .tvFocusRing(cornerRadius = 12.dp, focusedScale = 1.01f)
                    // On TV the field takes focus as soon as Search opens, so
                    // the on-screen keyboard is ready for the remote.
                    .tvInitialFocus(),
            )
            IconButton(
                onClick = { sheetOpen = true },
                modifier = Modifier.tvFocusRing(
                    cornerRadius = 28.dp,
                    focusedScale = 1.1f,
                ),
            ) {
                BadgedBox(badge = {
                    if (sheetFilterCount > 0) {
                        Badge { Text(sheetFilterCount.toString()) }
                    }
                }) {
                    Icon(AppIcons.Tune, contentDescription = "Filters")
                }
            }
        }

        // Type tabs: All / Movies / Series / Asian Drama / Anime.
        LazyRow(
            modifier = Modifier.tvFocusRestorer(),
            contentPadding = PaddingValues(
                horizontal = if (isTv) TvContentPaddingH else 16.dp,
                vertical = if (isTv) 12.dp else 10.dp,
            ),
            horizontalArrangement = Arrangement.spacedBy(
                if (isTv) 10.dp else 8.dp
            ),
        ) {
            items(HOME_TABS, key = { it.label }) { tab ->
                FilterChip(
                    selected = typeTab == tab,
                    onClick = { typeTab = tab },
                    label = { Text(tab.label) },
                    modifier = Modifier.tvFocusRing(
                        cornerRadius = 10.dp,
                        focusedScale = 1.06f,
                    ),
                )
            }
        }

        if (query.trim().length >= 2) {
            SingleChoiceSegmentedButtonRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(
                        horizontal = if (isTv) TvContentPaddingH else 16.dp,
                    )
                    .tvFocusGroup(),
            ) {
                CatalogSort.entries.forEachIndexed { index, entry ->
                    SegmentedButton(
                        selected = sort == entry,
                        onClick = { sort = entry },
                        shape = SegmentedButtonDefaults.itemShape(
                            index = index, count = CatalogSort.entries.size,
                        ),
                        label = { Text(entry.label) },
                        modifier = Modifier.tvFocusRing(
                            cornerRadius = 10.dp,
                            focusedScale = 1.04f,
                        ),
                    )
                }
            }
            // Active filter chips: tap one to clear just that filter.
            if (sheetFilterCount > 0) {
                LazyRow(
                    modifier = Modifier.tvFocusRestorer(),
                    contentPadding = PaddingValues(
                        horizontal = if (isTv) TvContentPaddingH else 16.dp,
                        vertical = 8.dp,
                    ),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    genre?.let { value ->
                        item(key = "genre") {
                            FilterChip(
                                selected = true,
                                onClick = { genre = null },
                                label = { Text("$value ×") },
                                modifier = Modifier.tvFocusRing(
                                    cornerRadius = 10.dp,
                                    focusedScale = 1.06f,
                                ),
                            )
                        }
                    }
                    year?.let { value ->
                        item(key = "year") {
                            FilterChip(
                                selected = true,
                                onClick = { year = null },
                                label = { Text("$value ×") },
                                modifier = Modifier.tvFocusRing(
                                    cornerRadius = 10.dp,
                                    focusedScale = 1.06f,
                                ),
                            )
                        }
                    }
                    language?.let { value ->
                        item(key = "language") {
                            FilterChip(
                                selected = true,
                                onClick = { language = null },
                                label = { Text("$value ×") },
                                modifier = Modifier.tvFocusRing(
                                    cornerRadius = 10.dp,
                                    focusedScale = 1.06f,
                                ),
                            )
                        }
                    }
                }
            } else {
                Spacer(Modifier.height(if (isTv) 12.dp else 8.dp))
            }
        }

        when {
            loading && results.isEmpty() -> GridLoadingSkeleton()
            error != null && results.isEmpty() ->
                ErrorState(error!!) { reloadKey++ }
            query.trim().length >= 2 && filtered.isEmpty() && !loading ->
                Box(
                    Modifier.fillMaxSize().padding(24.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            if (anyFilter) {
                                "No titles match these filters."
                            } else {
                                "No matching titles."
                            },
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (anyFilter) {
                            Spacer(Modifier.height(12.dp))
                            OutlinedButton(
                                onClick = { clearFilters() },
                                modifier = Modifier.tvFocusRing(
                                    cornerRadius = 28.dp,
                                    focusedScale = 1.06f,
                                ),
                            ) { Text("Clear filters") }
                        }
                    }
                }
            query.trim().length >= 2 -> LazyVerticalGrid(
                columns = GridCells.Adaptive(
                    minSize = if (isTv) 148.dp else 110.dp,
                ),
                state = gridState,
                contentPadding = if (isTv) {
                    PaddingValues(horizontal = TvContentPaddingH, vertical = 16.dp)
                } else {
                    PaddingValues(16.dp)
                },
                horizontalArrangement = Arrangement.spacedBy(
                    if (isTv) 20.dp else 12.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(
                    if (isTv) 24.dp else 16.dp,
                ),
                modifier = Modifier.fillMaxSize().tvFocusRestorer(),
            ) {
                items(filtered, key = { it.type + "/" + it.id }) { item ->
                    PosterCard(item) { openItem(item) }
                }
                if (loadingMore) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            repeat(3) { PosterSkeleton(Modifier.weight(1f)) }
                        }
                    }
                }
            }
            else -> LazyColumn(
                Modifier.fillMaxSize().tvFocusRestorer()
            ) {
                if (recents.isNotEmpty()) {
                    item {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(
                                    horizontal = if (isTv) {
                                        TvContentPaddingH
                                    } else {
                                        16.dp
                                    },
                                ),
                        ) {
                            Text(
                                "Recent searches",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(
                                onClick = {
                                    RecentSearchStore.clear(context)
                                    recents = emptyList()
                                },
                                modifier = Modifier.tvFocusRing(
                                    cornerRadius = 28.dp,
                                    focusedScale = 1.06f,
                                ),
                            ) { Text("Clear All") }
                        }
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.padding(
                                horizontal = if (isTv) {
                                    TvContentPaddingH
                                } else {
                                    16.dp
                                },
                                vertical = 8.dp,
                            ),
                        ) {
                            recents.forEach { recentQuery ->
                                FilterChip(
                                    selected = false,
                                    onClick = { query = recentQuery },
                                    label = { Text(recentQuery) },
                                    modifier = Modifier.tvFocusRing(
                                        cornerRadius = 10.dp,
                                        focusedScale = 1.06f,
                                    ),
                                )
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                    }
                }
                item { ContentRow("Trending Now", trending, onItem) }
            }
        }
    }

    if (sheetOpen) {
        var draftLanguage by remember { mutableStateOf(language) }
        var draftGenre by remember { mutableStateOf(genre) }
        var draftYear by remember { mutableStateOf(year) }
        val genres = remember(results) {
            results.flatMap { it.genres }.distinct().sorted()
        }
        val years = remember(results) {
            results.map { it.year }.filter { it.length == 4 }
                .distinct().sortedDescending()
        }
        ModalBottomSheet(
            onDismissRequest = { sheetOpen = false },
            sheetState = rememberModalBottomSheetState(
                skipPartiallyExpanded = true
            ),
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = if (isTv) 48.dp else 20.dp)
                    .padding(bottom = 28.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "Filters",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(
                        onClick = {
                            draftLanguage = null
                            draftGenre = null; draftYear = null
                        },
                        modifier = Modifier.tvFocusRing(
                            cornerRadius = 28.dp,
                            focusedScale = 1.06f,
                        ),
                    ) { Text("Clear all") }
                }
                Spacer(Modifier.height(8.dp))

                FilterSection("Language") {
                    listOf<String?>(
                        null, "Hindi", "English", "Bangla", "Korean", "Japanese",
                    ).forEach { value ->
                        FilterChip(
                            selected = draftLanguage == value,
                            onClick = { draftLanguage = value },
                            label = { Text(value ?: "All") },
                            modifier = Modifier.tvFocusRing(
                                cornerRadius = 10.dp,
                                focusedScale = 1.06f,
                            ),
                        )
                    }
                }
                if (genres.isNotEmpty()) {
                    FilterSection("Genre") {
                        FilterChip(
                            selected = draftGenre == null,
                            onClick = { draftGenre = null },
                            label = { Text("All") },
                            modifier = Modifier.tvFocusRing(
                                cornerRadius = 10.dp,
                                focusedScale = 1.06f,
                            ),
                        )
                        genres.forEach { value ->
                            FilterChip(
                                selected = draftGenre == value,
                                onClick = { draftGenre = value },
                                label = { Text(value) },
                                modifier = Modifier.tvFocusRing(
                                    cornerRadius = 10.dp,
                                    focusedScale = 1.06f,
                                ),
                            )
                        }
                    }
                }
                if (years.isNotEmpty()) {
                    FilterSection("Year") {
                        FilterChip(
                            selected = draftYear == null,
                            onClick = { draftYear = null },
                            label = { Text("All") },
                            modifier = Modifier.tvFocusRing(
                                cornerRadius = 10.dp,
                                focusedScale = 1.06f,
                            ),
                        )
                        years.forEach { value ->
                            FilterChip(
                                selected = draftYear == value,
                                onClick = { draftYear = value },
                                label = { Text(value) },
                                modifier = Modifier.tvFocusRing(
                                    cornerRadius = 10.dp,
                                    focusedScale = 1.06f,
                                ),
                            )
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
                Button(
                    onClick = {
                        language = draftLanguage
                        genre = draftGenre; year = draftYear
                        autoPages = 0
                        sheetOpen = false
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(if (isTv) 56.dp else 50.dp)
                        .tvFocusRing(cornerRadius = 28.dp, focusedScale = 1.02f),
                ) { Text("Apply filters") }
            }
        }
    }
}
