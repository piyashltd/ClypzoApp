package com.clypzo.tv

import android.view.KeyEvent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

@Composable
fun TvSearchScreen(accent: Color, state: SearchBrowseState, entryFocus: FocusRequester, onOpen: (ContentSummary) -> Unit) {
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
    var focusRestored by remember { mutableStateOf(false) }
    // First visit: land on the on-screen keyboard, not the nav pill.
    LaunchedEffect(Unit) {
        if (state.focusedKey == null) restoreFocus(restoreFocusRequester)
    }
    LaunchedEffect(visible.isNotEmpty()) {
        if (focusRestored || state.panelOpen) return@LaunchedEffect
        val key = state.focusedKey ?: return@LaunchedEffect
        focusRestored = true
        when {
            key == FocusKeys.ui("filter") -> restoreFocus(filterButtonFocus)
            key.startsWith("card:") -> {
                val index = visible.indexOfFirst { FocusKeys.card(it) == key }
                if (index >= 0) {
                    restoreGridFocus(state.gridState, index, restoreFocusRequester)
                } else if (visible.isEmpty()) {
                    focusRestored = false // results not back yet
                }
            }
            else -> restoreFocus(restoreFocusRequester) // an on-screen key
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
    Row(
        Modifier.fillMaxSize().padding(start = layout.pagePadding, end = layout.pagePadding, top = layout.pagePadding + layout.topInset, bottom = layout.pagePadding + layout.bottomInset)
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
        Column(Modifier.width((layout.posterWidth * 2.8f).coerceIn(340.dp, 470.dp))) {
            Text("Search", color = Color.White, fontSize = layout.titleSize, fontWeight = FontWeight.Black)
            Spacer(Modifier.height(18.dp))
            Box(
                Modifier.fillMaxWidth().background(Panel, RoundedCornerShape(presetCorner(14.dp)))
                    .border(2.dp, accent, RoundedCornerShape(presetCorner(14.dp))).padding(18.dp),
            ) {
                Text(
                    query.ifBlank { "Type a title..." },
                    color = if (query.isBlank()) Muted else Color.White,
                    fontSize = 22.sp,
                )
            }
            Spacer(Modifier.height(20.dp))
            listOf("ABCDEFG", "HIJKLMN", "OPQRSTU", "VWXYZ12", "3456789").forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { ch ->
                        val keyId = FocusKeys.ui("key:$ch")
                        SearchKey(
                            ch.toString(), accent,
                            modifier = if (state.focusedKey == keyId ||
                                (state.focusedKey == null && ch == 'A')
                            ) {
                                Modifier.focusRequester(restoreFocusRequester)
                            } else Modifier,
                            onFocused = { state.focusedKey = keyId },
                        ) { query += ch }
                    }
                }
                Spacer(Modifier.height(8.dp))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(
                    Triple("Space", true) { query += " " },
                    Triple("Delete", true) { query = query.dropLast(1) },
                    Triple("Clear", true) { query = "" },
                ).forEach { (label, wide, action) ->
                    val keyId = FocusKeys.ui("key:$label")
                    SearchKey(
                        label, accent, wide = wide,
                        modifier = if (state.focusedKey == keyId) {
                            Modifier.focusRequester(restoreFocusRequester)
                        } else Modifier,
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
                contentPadding = PaddingValues(bottom = layout.pagePadding + layout.bottomInset),
            ) {
                gridItems(visible, key = { it.type + ":" + it.id }) { item ->
                    val key = FocusKeys.card(item)
                    PosterCard(
                        item, accent,
                        fillWidth = true,
                        modifier = Modifier.then(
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
        )
    }
    }
}

@Composable
private fun SearchKey(
    label: String,
    accent: Color,
    wide: Boolean = false,
    modifier: Modifier = Modifier,
    onFocused: () -> Unit = {},
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    Box(
        modifier.width(if (wide) 132.dp else 52.dp).height(52.dp)
            .background(if (focused) accent else Panel, RoundedCornerShape(presetCorner(10.dp)))
            .onFocusChanged { focused = it.isFocused; if (it.isFocused) onFocused() }
            .tvClickable { onClick() },
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = if (focused) Color.Black else Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
    }
}
