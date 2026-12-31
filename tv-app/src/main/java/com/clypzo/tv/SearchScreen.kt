package com.clypzo.tv

import android.view.KeyEvent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridItemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

@Composable
fun TvSearchScreen(
    accent: Color,
    state: SearchBrowseState,
    entryFocus: FocusRequester,
    onOpen: (ContentSummary) -> Unit,
    entryFocusEnabled: Boolean = true,
    onFocusNav: () -> Unit = {},
) {
    // State is hoisted to the app root: Back from Detail returns to the
    // same query, filter, results and scroll with no refetch.
    var query by state::query
    var type by state::type
    var genre by state::genre
    var sort by state::sort
    var results by state::results
    var popular by state::popular
    var searching by state::searching
    var error by state::error

    LaunchedEffect(Unit) {
        if (!state.popularLoaded) {
            popular = catching { ApiClient.trending(24).first }.getOrDefault(emptyList())
            popular.forEach { state.knownItems[it.cardKey()] = it }
            state.popularLoaded = true
        }
    }
    LaunchedEffect(query, type) {
        if (query.trim().length < 2) {
            results = emptyList()
            searching = false
            error = null
            return@LaunchedEffect
        }
        if (state.fetchedQuery == query.trim() && state.fetchedType == type) {
            searching = false
            return@LaunchedEffect // already have these results cached
        }
        searching = true
        delay(350)
        val apiType = when (type) {
            "Drama" -> "drama"
            "Series" -> "series"
            "Movies" -> "movies"
            "Anime" -> "anime"
            else -> null
        }
        catching {
            val direct = ApiClient.contents(type = apiType, query = query.trim(), limit = 100)
            if (direct.isNotEmpty() || apiType != null) direct
            else ApiClient.suggest(query.trim(), 48)
        }.onSuccess {
            results = it
            it.forEach { item -> state.knownItems[item.cardKey()] = item }
            error = null
            state.fetchedQuery = query.trim()
            state.fetchedType = type
        }.onFailure {
            results = emptyList()
            error = it.message ?: "Search failed"
        }
        searching = false
    }

    val source = if (query.trim().length < 2) {
        popular.filter {
            type == "All" || it.type.equals(
                when (type) {
                    "Movies" -> "movies"
                    else -> type.lowercase()
                },
                true,
            )
        }
    } else results
    val visible = remember(source, genre, sort) {
        CatalogFilters.apply(source, CatalogFilterState(genre = genre, sort = sort))
    }

    // Focus restore (Back from Detail): card scrolled back into view,
    // Filter button and on-screen keys by identity. Once per entry.
    val restoreFocusRequester = remember { FocusRequester() }
    val filterButtonFocus = entryFocus
    val navStyle = UiPresetState.config.navStyle
    var focusRestored by remember { mutableStateOf(false) }
    LaunchedEffect(visible.isNotEmpty(), entryFocusEnabled, searching) {
        // Nav owns focus: restore previous focus once the user
        // deliberately moves into the content.
        if (!entryFocusEnabled || focusRestored || state.panelOpen) {
            return@LaunchedEffect
        }
        val key = state.focusedKey
        if (key == null) {
            // First visit: land on the on-screen keyboard ('A'),
            // not the nav pill -- same landing every entry.
            focusRestored = true
            restoreFocus(restoreFocusRequester)
            return@LaunchedEffect
        }
        when {
            key == FocusKeys.ui("filter") -> {
                focusRestored = true
                restoreFocus(filterButtonFocus)
            }
            key.startsWith("card:") -> {
                val index = visible.indexOfFirst { FocusKeys.card(it) == key }
                when {
                    index >= 0 -> {
                        focusRestored = true
                        restoreGridFocus(state.gridState, index, restoreFocusRequester)
                    }
                    searching -> Unit // results not back yet
                    else -> {
                        // Results changed under us (query/filter):
                        // fall back to the keyboard, never strand.
                        focusRestored = true
                        state.focusedKey = FocusKeys.ui("key:A")
                        restoreFocus(restoreFocusRequester)
                    }
                }
            }
            else -> {
                focusRestored = true
                if (!restoreFocus(restoreFocusRequester)) {
                    state.focusedKey = FocusKeys.ui("key:A")
                    restoreFocus(restoreFocusRequester)
                }
            }
        }
    }
    // Typing (physical keyboard) can remove the focused result card
    // from under the user; fall back to the keyboard deterministically.
    LaunchedEffect(visible, searching) {
        if (!entryFocusEnabled || !focusRestored || state.panelOpen || searching) {
            return@LaunchedEffect
        }
        val key = state.focusedKey ?: return@LaunchedEffect
        if (key.startsWith("card:") &&
            visible.none { FocusKeys.card(it) == key }
        ) {
            state.focusedKey = FocusKeys.ui("key:A")
            restoreFocus(restoreFocusRequester)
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
    BoxWithConstraints(
        Modifier.fillMaxSize().padding(start = layout.pagePadding, end = layout.pagePadding, top = layout.pagePadding + layout.topInset, bottom = layout.pagePadding + layout.bottomInset)
    ) {
    // Six keyboard rows must fit beside the title/query inside the
    // inset-reduced height (Regal bottom dock, Ambient top pill):
    // shrink keys/spacers instead of clipping the bottom row.
    val keyHeight = ((maxHeight - 150.dp) / 6).coerceIn(36.dp, 52.dp)
    val compactKeyboard = keyHeight < 48.dp
    Row(
        Modifier.fillMaxSize()
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                val native = event.nativeKeyEvent
                when {
                    native.keyCode == KeyEvent.KEYCODE_DEL -> {
                        query = query.dropLast(1); true
                    }
                    native.keyCode == KeyEvent.KEYCODE_SPACE -> {
                        query += " "; true
                    }
                    native.unicodeChar != 0 && !native.isCtrlPressed && !native.isAltPressed -> {
                        query += native.unicodeChar.toChar(); true
                    }
                    else -> false
                }
            }
    ) {
        // Keys flex to this column (weight), so the keyboard never
        // overflows its column on small/Regal layouts the way the
        // old fixed 52dp keys (412dp row) did.
        Column(Modifier.width((layout.posterWidth * 2.7f).coerceIn(308.dp, 432.dp))) {
            Text("Search", color = Color.White, fontSize = layout.titleSize, fontWeight = FontWeight.Black)
            Spacer(Modifier.height(if (compactKeyboard) 10.dp else 18.dp))
            Box(
                Modifier.fillMaxWidth().background(Panel, RoundedCornerShape(presetCorner(14.dp)))
                    .border(2.dp, accent, RoundedCornerShape(presetCorner(14.dp)))
                    .padding(if (compactKeyboard) 12.dp else 18.dp),
            ) {
                Text(
                    query.ifBlank { "Type a title..." },
                    color = if (query.isBlank()) Muted else Color.White,
                    fontSize = 22.sp,
                )
            }
            Spacer(Modifier.height(if (compactKeyboard) 12.dp else 20.dp))
            listOf("ABCDEFG", "HIJKLMN", "OPQRSTU", "VWXYZ12", "3456789")
                .forEachIndexed { rowIndex, row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        row.forEachIndexed { colIndex, ch ->
                            val keyId = FocusKeys.ui("key:$ch")
                            SearchKey(
                                ch.toString(), accent,
                                height = keyHeight,
                                modifier = Modifier.weight(1f)
                                    .tvContentEdge(
                                        navStyle, onFocusNav,
                                        // Top row Up to top nav; first
                                        // column Left to a left rail.
                                        // Right always goes to results.
                                        top = rowIndex == 0,
                                        left = colIndex == 0,
                                    )
                                    .then(
                                        if (state.focusedKey == keyId ||
                                            (state.focusedKey == null && ch == 'A')
                                        ) {
                                            Modifier.focusRequester(restoreFocusRequester)
                                        } else Modifier
                                    ),
                                onFocused = { state.focusedKey = keyId },
                            ) { query += ch }
                        }
                    }
                    Spacer(Modifier.height(if (compactKeyboard) 6.dp else 8.dp))
                }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(
                    "Space" to { query += " " },
                    "Delete" to { query = query.dropLast(1) },
                    "Clear" to { query = "" },
                ).forEachIndexed { colIndex, (label, action) ->
                    val keyId = FocusKeys.ui("key:$label")
                    SearchKey(
                        label, accent,
                        height = keyHeight,
                        modifier = Modifier.weight(1f)
                            .tvContentEdge(
                                navStyle, onFocusNav,
                                // Bottom row Down to the bottom dock:
                                // the deterministic dock path when
                                // there are no results.
                                bottom = true,
                                left = colIndex == 0,
                            )
                            .then(
                                if (state.focusedKey == keyId) {
                                    Modifier.focusRequester(restoreFocusRequester)
                                } else Modifier
                            ),
                        onFocused = { state.focusedKey = keyId },
                    ) { action() }
                }
            }
        }
        Spacer(Modifier.width(36.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                val active = listOf(type, genre).count { it != "All" }
                Text(
                    if (type == "All") "All types" else type,
                    color = Muted, fontSize = 15.sp, modifier = Modifier.weight(1f),
                )
                Box(
                    Modifier.focusRequester(filterButtonFocus)
                        .tvContentEdge(
                            navStyle, onFocusNav, top = true, right = true,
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
            }
            Spacer(Modifier.height(10.dp))
            Text(
                when {
                    searching -> "Searching..."
                    error != null -> error.orEmpty()
                    query.trim().length < 2 -> "Popular titles"
                    visible.isEmpty() -> "No results for \"$query\""
                    else -> "${visible.size} results"
                },
                color = Muted,
                fontSize = 17.sp,
            )
            Spacer(Modifier.height(18.dp))
            LazyVerticalGrid(userScrollEnabled = false, 
                columns = GridCells.Fixed(layout.searchColumns),
                state = state.gridState,
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalArrangement = Arrangement.spacedBy(22.dp),
                // The outer Row already reserves pagePadding +
                // bottomInset (Regal dock); repeating it here only
                // added a dead scroll tail.
                contentPadding = PaddingValues(bottom = layout.pagePadding),
            ) {
                gridItemsIndexed(visible, key = { _, it -> it.type + ":" + it.id }) { index, item ->
                    val key = FocusKeys.card(item)
                    val columns = layout.searchColumns
                    PosterCard(
                        item, accent,
                        fillWidth = true,
                        modifier = Modifier
                            .tvContentEdge(
                                navStyle, onFocusNav,
                                bottom = index >= visible.size - columns,
                                right = index % columns == columns - 1 ||
                                    index == visible.lastIndex,
                            )
                            .then(
                            if (key == state.focusedKey) {
                                Modifier.focusRequester(restoreFocusRequester)
                            } else Modifier
                        ),
                        onFocused = { state.focusedKey = key; backdropItem = item },
                    ) { state.focusedKey = key; onOpen(item) }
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
                FilterGroup("Genre", CatalogFilters.genres(source), genre) { genre = it },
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

@Composable
private fun SearchKey(
    label: String,
    accent: Color,
    height: Dp = 52.dp,
    modifier: Modifier = Modifier,
    onFocused: () -> Unit = {},
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    Box(
        modifier.height(height)
            .background(if (focused) accent else Panel, RoundedCornerShape(presetCorner(10.dp)))
            .onFocusChanged { focused = it.isFocused; if (it.isFocused) onFocused() }
            .tvClickable { onClick() },
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = if (focused) Color.Black else Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
    }
}
