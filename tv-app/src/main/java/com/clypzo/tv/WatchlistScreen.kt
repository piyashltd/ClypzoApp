package com.clypzo.tv

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridItemsIndexed
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

@Composable
fun TvWatchlistScreen(
    accent: Color,
    store: Store,
    state: WatchlistBrowseState,
    entryFocus: FocusRequester,
    onOpen: (ContentSummary) -> Unit,
    entryFocusEnabled: Boolean = true,
    onFocusNav: () -> Unit = {},
) {
    // Filter/scroll state hoisted to the app root (Back from Detail
    // restores it); the list itself is local and re-read on entry so
    // Add/Remove from Detail is reflected.
    var items by remember { mutableStateOf(store.watchlist()) }
    var type by state::type
    var genre by state::genre
    var sort by state::sort
    var confirmClear by remember { mutableStateOf(false) }

    val typed = items.filter {
        type == "All" || it.type.equals(if (type == "Movies") "movies" else type.lowercase(), true)
    }
    val visible = remember(typed, genre, sort) {
        CatalogFilters.apply(typed, CatalogFilterState(genre = genre, sort = sort))
    }
    LaunchedEffect(items) {
        items.forEach { state.knownItems[it.cardKey()] = it }
    }
    // Armed "Tap Again to Clear" disarms itself: focus leaving the
    // button (below) or a short timeout, so a later stray press can
    // never wipe the list.
    LaunchedEffect(confirmClear) {
        if (confirmClear) {
            delay(4000)
            confirmClear = false
        }
    }

    // Focus restore (Back from Detail, and after Remove): card
    // scrolled back into view, Filter / Clear by identity.
    val restoreFocusRequester = remember { FocusRequester() }
    val filterButtonFocus = entryFocus
    val navStyle = UiPresetState.config.navStyle
    var focusRestored by remember { mutableStateOf(false) }
    var lastRestoreTick by remember { mutableIntStateOf(state.restoreTick) }
    LaunchedEffect(visible.isNotEmpty(), state.restoreTick, entryFocusEnabled) {
        if (state.restoreTick != lastRestoreTick) {
            // Remove / Clear All happened: refocus the neighbour (or
            // fallback) even though this entry already restored once.
            lastRestoreTick = state.restoreTick
            focusRestored = false
        }
        if (!entryFocusEnabled || focusRestored || state.panelOpen) {
            return@LaunchedEffect
        }
        focusRestored = true
        // Deterministic fallback: first card, else Filter (filtered
        // empty), else the nav (empty My List has no focusable
        // content at all -- header buttons are hidden).
        suspend fun fallback() {
            when {
                visible.isNotEmpty() -> {
                    state.focusedKey = FocusKeys.card(visible.first())
                    restoreGridFocus(state.gridState, 0, restoreFocusRequester)
                }
                items.isNotEmpty() -> restoreFocus(filterButtonFocus)
                else -> onFocusNav()
            }
        }
        val key = state.focusedKey
        when {
            key == null -> fallback() // first visit / after Clear All
            key == FocusKeys.ui("filter") ->
                if (items.isEmpty()) onFocusNav()
                else restoreFocus(filterButtonFocus)
            key.startsWith("card:") || key.startsWith("remove:") -> {
                val cardKey = "card:" + key.substringAfter(':')
                val index = visible.indexOfFirst { FocusKeys.card(it) == cardKey }
                if (index >= 0) {
                    restoreGridFocus(state.gridState, index, restoreFocusRequester)
                } else {
                    // Removed/filtered away: neighbour logic sets a
                    // live key after Remove; anything else falls back.
                    fallback()
                }
            }
            else -> { // Clear My List
                if (items.isEmpty() || !restoreFocus(restoreFocusRequester)) {
                    fallback()
                }
            }
        }
    }
    var panelWasOpen by remember { mutableStateOf(false) }
    LaunchedEffect(state.panelOpen) {
        if (state.panelOpen) {
            panelWasOpen = true
        } else if (panelWasOpen) {
            panelWasOpen = false
            if (entryFocusEnabled) {
                focusRestored = true
                delay(60)
                restoreFocus(filterButtonFocus)
            }
        }
    }

    val layout = LocalTvLayout.current
    var backdropItem by remember { mutableStateOf<ContentSummary?>(null) }
    Box(Modifier.fillMaxSize()) {
    TvFocusBackdrop(backdropItem)
    Column(Modifier.fillMaxSize().padding(start = layout.pagePadding, end = layout.pagePadding, top = layout.pagePadding + layout.topInset, bottom = layout.pagePadding)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("My List", color = Color.White, fontSize = layout.titleSize, fontWeight = FontWeight.Black)
                Text("${visible.size} of ${items.size} titles", color = Muted, fontSize = 15.sp)
            }
            if (items.isNotEmpty()) {
                val active = listOf(type, genre).count { it != "All" }
                Box(
                    Modifier.focusRequester(filterButtonFocus)
                        .tvContentEdge(
                            navStyle, onFocusNav,
                            top = true, left = true,
                            // Filtered-empty: header is the lowest
                            // focusable row, so Down exits to the dock.
                            bottom = visible.isEmpty(),
                        )
                        .onFocusChanged {
                            if (it.hasFocus) state.focusedKey = FocusKeys.ui("filter")
                        }
                ) {
                    PlayerButton(
                        if (active > 0) "Filter ($active)" else "Filter",
                        accent, selected = active > 0,
                    ) { state.panelOpen = true }
                }
                Spacer(Modifier.width(10.dp))
                Box(
                    Modifier
                        .tvContentEdge(
                            navStyle, onFocusNav,
                            top = true, right = true,
                            bottom = visible.isEmpty(),
                        )
                        .then(
                            if (state.focusedKey == FocusKeys.ui("clear")) {
                                Modifier.focusRequester(restoreFocusRequester)
                            } else Modifier
                        )
                        .onFocusChanged {
                            if (it.hasFocus) {
                                state.focusedKey = FocusKeys.ui("clear")
                            } else {
                                // Leaving the button disarms the
                                // two-tap clear confirm.
                                confirmClear = false
                            }
                        }
                ) {
                    PlayerButton(if (confirmClear) "Tap Again to Clear" else "Clear My List", accent) {
                        if (confirmClear) {
                            store.clearWatchlist()
                            items = emptyList()
                            confirmClear = false
                            state.focusedKey = null
                            // Header buttons disappear with the last
                            // item; refocus falls back to the nav.
                            state.restoreTick++
                        } else confirmClear = true
                    }
                }
            }
        }
        Spacer(Modifier.height(18.dp))
        if (items.isEmpty()) {
            Text(
                "Your watchlist is empty. Add titles from the details screen.",
                color = Muted,
                fontSize = 18.sp,
            )
        } else {
            Spacer(Modifier.height(4.dp))
            if (visible.isEmpty()) {
                Text("No titles match these filters.", color = Muted, fontSize = 18.sp)
            } else {
                LazyVerticalGrid(userScrollEnabled = false, 
                    columns = GridCells.Fixed(layout.gridColumns),
                    state = state.gridState,
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalArrangement = Arrangement.spacedBy(22.dp),
                    contentPadding = PaddingValues(bottom = layout.bottomInset),
                    modifier = Modifier.weight(1f),
                ) {
                    gridItemsIndexed(visible, key = { _, it -> it.type + ":" + it.id }) { index, item ->
                        val key = FocusKeys.card(item)
                        val removeKey = "remove:${item.cardKey()}"
                        val columns = layout.gridColumns
                        val lastRow = index >= visible.size - columns
                        Column {
                            PosterCard(
                                item, accent,
                                fillWidth = true,
                                modifier = Modifier
                                    .tvContentEdge(
                                        navStyle, onFocusNav,
                                        left = index % columns == 0,
                                        right = index % columns == columns - 1 ||
                                            index == visible.lastIndex,
                                    )
                                    .then(
                                    if (key == state.focusedKey ||
                                        (state.focusedKey == null && item == visible.firstOrNull())
                                    ) {
                                        Modifier.focusRequester(restoreFocusRequester)
                                    } else Modifier
                                ),
                                onFocused = { state.focusedKey = key; backdropItem = item },
                            ) { state.focusedKey = key; onOpen(item) }
                            Spacer(Modifier.height(6.dp))
                            Box(
                                Modifier
                                    .tvContentEdge(
                                        navStyle, onFocusNav,
                                        // Last row's Remove is the lowest
                                        // focusable: Down to the dock.
                                        bottom = lastRow,
                                        left = index % columns == 0,
                                        right = index % columns == columns - 1 ||
                                            index == visible.lastIndex,
                                    )
                                    .then(
                                        if (removeKey == state.focusedKey) {
                                            Modifier.focusRequester(restoreFocusRequester)
                                        } else Modifier
                                    )
                                    .onFocusChanged {
                                        if (it.hasFocus) state.focusedKey = removeKey
                                    }
                            ) {
                                PlayerButton("Remove", accent) {
                                    // Focus the neighbour that takes this
                                    // card's place (or the previous one).
                                    val index = visible.indexOf(item)
                                    val neighbour = visible.getOrNull(index + 1)
                                        ?: visible.getOrNull(index - 1)
                                    state.focusedKey =
                                        neighbour?.let { FocusKeys.card(it) }
                                    store.toggleWatchlist(item)
                                    items = store.watchlist()
                                    state.restoreTick++
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    if (state.panelOpen) {
        FilterPanel(
            groups = listOf(
                FilterGroup("Type", listOf("All", "Drama", "Series", "Movies", "Anime"), type) {
                    type = it; genre = "All"
                },
                FilterGroup("Genre", CatalogFilters.genres(typed), genre) { genre = it },
                FilterGroup("Sort", CatalogSort.values().map { it.label }, sort.label) { label ->
                    sort = CatalogSort.values().first { it.label == label }
                },
            ),
            accent = accent,
            onClear = if (type != "All" || genre != "All") {
                { type = "All"; genre = "All" }
            } else null,
            onClose = { state.panelOpen = false },
            entryFocusEnabled = entryFocusEnabled,
        )
    }
}
}
