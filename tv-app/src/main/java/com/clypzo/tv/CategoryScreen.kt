package com.clypzo.tv

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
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
import kotlinx.coroutines.launch

/** One labelled chip row inside the Filter panel. */
internal data class FilterGroup(
    val label: String,
    val options: List<String>,
    val selected: String,
    val onSelect: (String) -> Unit,
)

@Composable
internal fun FilterChipRow(
    label: String,
    options: List<String>,
    selected: String,
    accent: Color,
    onSelect: (String) -> Unit,
) {
    if (options.size <= 1) return
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = Muted, fontSize = 14.sp, fontWeight = FontWeight.Bold, modifier = Modifier.width(92.dp))
        LazyRow(userScrollEnabled = false, horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.weight(1f)) {
            items(options, key = { it }) { option ->
                PlayerButton(option, accent, selected = option == selected) { onSelect(option) }
            }
        }
    }
    Spacer(Modifier.height(8.dp))
}

/**
 * The single Filter panel: opened from one "Filter" button, never
 * always-visible. Right-side overlay; Back or Done closes it and
 * focus returns to the Filter button (handled by the caller).
 */
@Composable
internal fun FilterPanel(
    groups: List<FilterGroup>,
    accent: Color,
    onClear: (() -> Unit)?,
    onClose: () -> Unit,
) {
    val doneFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        delay(60)
        runCatching { doneFocus.requestFocus() }
    }
    BackHandler { onClose() }
    var panelVisible by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { panelVisible = true }
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.55f))) {
        AnimatedVisibility(
            visible = panelVisible,
            enter = slideInHorizontally(TvMotion.panelSpring()) { it } + fadeIn(TvMotion.fade()),
            modifier = Modifier.align(Alignment.CenterEnd),
        ) {
        Column(
            Modifier.align(Alignment.CenterEnd).fillMaxHeight().widthIn(min = 480.dp, max = 620.dp).fillMaxWidth(0.62f)
                .background(Color(0xFF101318), RoundedCornerShape(topStart = presetCorner(24.dp), bottomStart = presetCorner(24.dp)))
                .padding(32.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Filter", color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.Black, modifier = Modifier.weight(1f))
                if (onClear != null) {
                    PlayerButton("Clear All", accent) { onClear() }
                    Spacer(Modifier.width(10.dp))
                }
                Box(Modifier.focusRequester(doneFocus)) {
                    PlayerButton("Done", accent) { onClose() }
                }
            }
            Spacer(Modifier.height(20.dp))
            LazyColumn(Modifier.weight(1f), userScrollEnabled = false) {
                items(groups, key = { it.label }) { group ->
                    FilterChipRow(group.label, group.options, group.selected, accent, group.onSelect)
                }
            }
        }
        }
    }
}

/** Filter groups for a catalog: audio, subtitles, genre, year, rating, sort. */
internal fun catalogFilterGroups(
    items: List<ContentSummary>,
    state: CatalogFilterState,
    onChange: (CatalogFilterState) -> Unit,
): List<FilterGroup> = listOf(
    FilterGroup("Audio", CatalogFilters.audioLanguages(items), state.audio) {
        onChange(state.copy(audio = it))
    },
    FilterGroup("Subtitles", CatalogFilters.subtitleLanguages(items), state.subtitle) {
        onChange(state.copy(subtitle = it))
    },
    FilterGroup("Genre", CatalogFilters.genres(items), state.genre) {
        onChange(state.copy(genre = it))
    },
    FilterGroup("Year", CatalogFilters.years(items), state.year) {
        onChange(state.copy(year = it))
    },
    FilterGroup(
        "Rating",
        listOf("All", "6.0+", "7.0+", "8.0+", "9.0+"),
        if (state.minRating == 0.0) "All" else "${state.minRating}+",
    ) { label ->
        onChange(state.copy(minRating = label.removeSuffix("+").toDoubleOrNull() ?: 0.0))
    },
    FilterGroup("Sort", CatalogSort.values().map { it.label }, state.sort.label) { label ->
        onChange(state.copy(sort = CatalogSort.values().first { it.label == label }))
    },
)

/**
 * One browse tab (Drama/Series/Movies/Anime) or one See All / OTT
 * catalog. Sections come from the JSON config; [state] is hoisted to
 * the app root (BrowseCache) so Back from Detail/Player/See All
 * returns to the same section, filter, scroll position and focused
 * card without any refetch -- items are served from
 * [CatalogBrowseState.itemsByKey] when present.
 *
 * When [fixedSection] is set (See All / OTT) there are no section
 * chips, just that one section's titles plus the Filter button.
 */
@Composable
fun CategoryScreen(
    title: String,
    type: String?,
    sections: List<SectionConfig>,
    state: CatalogBrowseState,
    accent: Color,
    onOpen: (ContentSummary) -> Unit,
    entryFocus: FocusRequester,
    fixedSection: SectionConfig? = null,
    onBack: (() -> Unit)? = null,
) {
    val scope = rememberCoroutineScope()
    val effectiveSections = if (fixedSection != null) listOf(fixedSection) else sections
    val section = effectiveSections.firstOrNull { it.id == state.sectionId }
        ?: effectiveSections.firstOrNull()
    val cacheKey = section?.cacheKey(type)
    val allItems = cacheKey?.let { state.itemsByKey[it] }
    val complete = cacheKey != null && state.isComplete(cacheKey)
    // A seed (Home row / shared pool) renders at once; only a catalog
    // with nothing at all shows the spinner.
    val loading = allItems == null && state.errorKey != cacheKey
    val error = if (state.errorKey == cacheKey) state.error else null

    // Seed from already-loaded titles, then fetch the full catalog
    // unless the shared cache already holds it complete. Returning
    // from Detail/Player/See All (or switching tabs and back) finds it
    // complete and does not touch the network. The loading mark is
    // shared too, so the same catalog opened as a tab and as See All
    // never fetches twice at once.
    LaunchedEffect(cacheKey, state.reloadTick) {
        if (section == null || cacheKey == null) return@LaunchedEffect
        state.seedFromKnown(type, section)
        if (state.isComplete(cacheKey) || state.isLoading(cacheKey)) {
            return@LaunchedEffect
        }
        state.loadingKeys[cacheKey] = true
        try {
            catching { ApiClient.sectionContents(type, section.tags, section.filter) }
                .onSuccess {
                    state.itemsByKey[cacheKey] = it
                    state.completeKeys[cacheKey] = true
                    state.rememberItems(it)
                    if (state.errorKey == cacheKey) {
                        state.error = null; state.errorKey = null
                    }
                }
                .onFailure {
                    // Keep showing the seed if we have one.
                    if (state.itemsByKey[cacheKey].isNullOrEmpty()) {
                        state.error = it.message ?: "Could not load $title"
                        state.errorKey = cacheKey
                    }
                }
        } finally {
            state.loadingKeys.remove(cacheKey)
        }
    }

    val filterState = state.filter
    val visible = remember(allItems, filterState) {
        CatalogFilters.apply(allItems.orEmpty(), filterState)
    }

    // Nav D-pad exit lands on the Filter button (always composed
    // header), so entryFocus doubles as its requester.
    val filterButtonFocus = entryFocus
    val restoreCardFocus = remember { FocusRequester() }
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
    // Restore focus to whatever the user left from (Back from Detail):
    // a card (scrolled back into view first), a section chip, Back or
    // the Filter button. Runs once per entry, as soon as items exist
    // (a seed counts); the focused card keeps focus by key when the
    // full catalog replaces the seed underneath it.
    var focusRestored by remember { mutableStateOf(false) }
    val entryFocusedKey = remember { state.focusedKey }
    LaunchedEffect(visible.isNotEmpty(), complete) {
        if (focusRestored || state.panelOpen) return@LaunchedEffect
        if (state.focusedKey != entryFocusedKey) {
            focusRestored = true // user already moved; do not steal
            return@LaunchedEffect
        }
        val key = state.focusedKey
        if (key == null) {
            // First visit: land on the first card, not the nav pill.
            if (visible.isNotEmpty()) {
                focusRestored = true
                restoreGridFocus(state.gridState, 0, restoreCardFocus)
            }
            return@LaunchedEffect
        }
        focusRestored = true
        when {
            key == FocusKeys.ui("filter") -> restoreFocus(filterButtonFocus)
            key.startsWith("card:") -> {
                val index = visible.indexOfFirst { FocusKeys.card(it) == key }
                if (index >= 0) restoreGridFocus(state.gridState, index, restoreCardFocus)
                else if (!complete) focusRestored = false // seed may not hold it yet
            }
            else -> restoreFocus(restoreCardFocus) // Back / section chip
        }
    }

    val layout = LocalTvLayout.current
    var backdropItem by remember { mutableStateOf<ContentSummary?>(null) }
    Box(Modifier.fillMaxSize()) {
        TvFocusBackdrop(backdropItem)
        Column(
            Modifier.fillMaxSize().padding(
                start = layout.pagePadding, top = layout.pagePadding * 0.8f + layout.topInset,
                end = layout.pagePadding,
            )
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (onBack != null) {
                    Box(
                        Modifier
                            .then(
                                if (state.focusedKey == FocusKeys.ui("back")) {
                                    Modifier.focusRequester(restoreCardFocus)
                                } else Modifier
                            )
                            .onFocusChanged {
                                if (it.hasFocus) state.focusedKey = FocusKeys.ui("back")
                            }
                    ) {
                        PlayerButton("Back", accent) { onBack() }
                    }
                    Spacer(Modifier.width(16.dp))
                }
                Column(Modifier.weight(1f)) {
                    Text(title, color = Color.White, fontSize = layout.titleSize, fontWeight = FontWeight.Black)
                    Text(
                        when {
                            loading -> "Loading..."
                            allItems == null -> ""
                            !complete -> "${visible.size} of ${allItems.size} titles • Loading..."
                            else -> "${visible.size} of ${allItems.size} titles"
                        },
                        color = Muted, fontSize = 15.sp,
                    )
                }
                Box(
                    Modifier.focusRequester(filterButtonFocus)
                        .onFocusChanged {
                            if (it.hasFocus) state.focusedKey = FocusKeys.ui("filter")
                        }
                ) {
                    PlayerButton(
                        if (filterState.activeCount > 0) "Filter (${filterState.activeCount})" else "Filter",
                        accent,
                        selected = filterState.activeCount > 0,
                    ) { state.panelOpen = true }
                }
            }
            Spacer(Modifier.height(16.dp))

            if (fixedSection == null && effectiveSections.size > 1) {
                LazyRow(userScrollEnabled = false, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(effectiveSections, key = { it.id }) { candidate ->
                        val chipKey = FocusKeys.ui("section:${candidate.id}")
                        Box(
                            Modifier
                                .then(
                                    if (state.focusedKey == chipKey) {
                                        Modifier.focusRequester(restoreCardFocus)
                                    } else Modifier
                                )
                                .onFocusChanged {
                                    if (it.hasFocus) state.focusedKey = chipKey
                                }
                        ) {
                            PlayerButton(
                                candidate.title,
                                accent,
                                selected = candidate.id == section?.id,
                            ) {
                                if (candidate.id != section?.id) {
                                    // Seed the new section from loaded
                                    // titles so it renders instantly.
                                    state.seedFromKnown(type, candidate)
                                    state.sectionId = candidate.id
                                    scope.launch { state.gridState.scrollToItem(0) }
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
            }

            if (UiPresetState.config.preset == UiPreset.OTAKU_GRID) {
                // Otaku Grid: prominent top filter chips. Sub/Dub map
                // onto the existing subtitle/audio filter state; the
                // full Filter panel stays available as before.
                val subActive = filterState.subtitle != "All"
                val dubActive = filterState.audio != "All"
                LazyRow(
                    userScrollEnabled = false,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    item {
                        PlayerButton("All", accent, selected = !subActive && !dubActive) {
                            state.filter = filterState.copy(audio = "All", subtitle = "All")
                        }
                    }
                    item {
                        PlayerButton("Sub", accent, selected = subActive) {
                            val options = CatalogFilters.subtitleLanguages(allItems.orEmpty())
                            val next = options.firstOrNull { it != "All" } ?: "All"
                            state.filter = filterState.copy(
                                subtitle = if (subActive) "All" else next,
                            )
                        }
                    }
                    item {
                        PlayerButton("Dub", accent, selected = dubActive) {
                            val options = CatalogFilters.audioLanguages(allItems.orEmpty())
                            val next = options.firstOrNull {
                                it.equals("Bengali", true) || it.equals("Hindi", true)
                            } ?: options.firstOrNull { it != "All" } ?: "All"
                            state.filter = filterState.copy(
                                audio = if (dubActive) "All" else next,
                            )
                        }
                    }
                    items(CatalogFilters.genres(allItems.orEmpty()).filter { it != "All" }.take(8), key = { "genre:$it" }) { genre ->
                        PlayerButton(genre, accent, selected = filterState.genre == genre) {
                            state.filter = filterState.copy(
                                genre = if (filterState.genre == genre) "All" else genre,
                            )
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
            }

            when {
                loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    TvLoading()
                }
                error != null -> Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center) {
                    Text("Something went wrong", color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.Bold)
                    Text(error, color = Muted, fontSize = 16.sp)
                    Spacer(Modifier.height(18.dp))
                    PlayerButton("Retry", accent) {
                        if (cacheKey != null) state.invalidate(cacheKey)
                        state.reloadTick++
                    }
                }
                allItems.isNullOrEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        "No ${section?.title ?: title} titles are available yet.",
                        color = Muted, fontSize = 19.sp,
                    )
                }
                visible.isEmpty() -> Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center) {
                    Text("No titles match these filters.", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(16.dp))
                    PlayerButton("Clear Filters", accent) {
                        state.filter = CatalogFilterState(sort = filterState.sort)
                    }
                }
                else -> LazyVerticalGrid(userScrollEnabled = false, 
                    // Ambient Glass uses original vertical posters;
                    // Otaku Grid packs one extra column (see TvLayout).
                    columns = GridCells.Fixed(layout.gridColumns),
                    state = state.gridState,
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalArrangement = Arrangement.spacedBy(22.dp),
                    contentPadding = PaddingValues(bottom = layout.pagePadding + layout.bottomInset),
                    modifier = Modifier.weight(1f),
                ) {
                    gridItems(visible, key = { it.type + ":" + it.id }) { item ->
                        val key = FocusKeys.card(item)
                        PosterCard(
                            item, accent,
                            fillWidth = true,
                            modifier = Modifier.then(
                                if (key == state.focusedKey ||
                                    (state.focusedKey == null && item == visible.firstOrNull())
                                ) {
                                    Modifier.focusRequester(restoreCardFocus)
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
                groups = catalogFilterGroups(allItems.orEmpty(), filterState) {
                    state.filter = it
                },
                accent = accent,
                onClear = if (filterState.activeCount > 0) {
                    { state.filter = CatalogFilterState(sort = filterState.sort) }
                } else null,
                onClose = { state.panelOpen = false },
            )
        }
    }
}
