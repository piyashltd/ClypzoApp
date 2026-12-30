package com.clypzo.tv

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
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

    // Focus restore (Back from Detail, and after Remove): card
    // scrolled back into view, Filter / Clear by identity.
    val restoreFocusRequester = remember { FocusRequester() }
    val filterButtonFocus = entryFocus
    var focusRestored by remember { mutableStateOf(false) }
    var lastRestoreTick by remember { mutableIntStateOf(state.restoreTick) }
    LaunchedEffect(visible.isNotEmpty(), state.restoreTick) {
        if (state.restoreTick != lastRestoreTick) {
            lastRestoreTick = state.restoreTick
            focusRestored = false
        }
        if (focusRestored || state.panelOpen) return@LaunchedEffect
        val key = state.focusedKey
        if (key == null) {
            // First visit: land on the first card, not the nav pill.
            if (visible.isNotEmpty()) {
                focusRestored = true
                restoreGridFocus(state.gridState, 0, restoreFocusRequester)
            }
            return@LaunchedEffect
        }
        focusRestored = true
        when {
            key == FocusKeys.ui("filter") -> restoreFocus(filterButtonFocus)
            key.startsWith("card:") || key.startsWith("remove:") -> {
                val cardKey = "card:" + key.substringAfter(':')
                val index = visible.indexOfFirst { FocusKeys.card(it) == cardKey }
                if (index >= 0) {
                    restoreGridFocus(state.gridState, index, restoreFocusRequester)
                } else if (visible.isEmpty()) {
                    focusRestored = false
                }
            }
            else -> restoreFocus(restoreFocusRequester) // Clear My List
        }
    }
    var panelWasOpen by remember { mutableStateOf(false) }
    LaunchedEffect(state.panelOpen) {
        if (state.panelOpen) {
            panelWasOpen = true
        } else if (panelWasOpen) {
            panelWasOpen = false
            delay(60)
            restoreFocus(filterButtonFocus)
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
                        .then(
                            if (state.focusedKey == FocusKeys.ui("clear")) {
                                Modifier.focusRequester(restoreFocusRequester)
                            } else Modifier
                        )
                        .onFocusChanged {
                            if (it.hasFocus) state.focusedKey = FocusKeys.ui("clear")
                        }
                ) {
                    PlayerButton(if (confirmClear) "Tap Again to Clear" else "Clear My List", accent) {
                        if (confirmClear) {
                            store.clearWatchlist()
                            items = emptyList()
                            confirmClear = false
                            state.focusedKey = null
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
                    contentPadding = PaddingValues(bottom = layout.pagePadding + layout.bottomInset),
                    modifier = Modifier.weight(1f),
                ) {
                    gridItems(visible, key = { it.type + ":" + it.id }) { item ->
                        val key = FocusKeys.card(item)
                        val removeKey = "remove:${item.cardKey()}"
                        Column {
                            PosterCard(
                                item, accent,
                                fillWidth = true,
                                modifier = Modifier.then(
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
        )
    }
}
}
