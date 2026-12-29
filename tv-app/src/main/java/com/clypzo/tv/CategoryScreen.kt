package com.clypzo.tv

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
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
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.weight(1f)) {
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
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.55f))) {
        Column(
            Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(620.dp)
                .background(Color(0xFF101318), RoundedCornerShape(topStart = 24.dp, bottomStart = 24.dp))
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
            LazyColumn(Modifier.weight(1f)) {
                items(groups, key = { it.label }) { group ->
                    FilterChipRow(group.label, group.options, group.selected, accent, group.onSelect)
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
    fixedSection: SectionConfig? = null,
    onBack: (() -> Unit)? = null,
) {
    val scope = rememberCoroutineScope()
    val effectiveSections = if (fixedSection != null) listOf(fixedSection) else sections
    val section = effectiveSections.firstOrNull { it.id == state.sectionId }
        ?: effectiveSections.firstOrNull()
    val cacheKey = section?.cacheKey(type)
    val allItems = cacheKey?.let { state.itemsByKey[it] }
    val loading = allItems == null && state.errorKey != cacheKey
    val error = if (state.errorKey == cacheKey) state.error else null

    // Fetch only on a cache miss. Returning from Detail/Player/See All
    // (or switching tabs and back) finds the items already cached and
    // does not touch the network.
    LaunchedEffect(cacheKey, state.reloadTick) {
        if (section == null || cacheKey == null) return@LaunchedEffect
        if (state.itemsByKey.containsKey(cacheKey)) return@LaunchedEffect
        if (state.loadingKey == cacheKey) return@LaunchedEffect
        state.loadingKey = cacheKey
        runCatching { ApiClient.sectionContents(type, section.tags, section.filter) }
            .onSuccess {
                state.itemsByKey[cacheKey] = it
                if (state.errorKey == cacheKey) { state.error = null; state.errorKey = null }
            }
            .onFailure {
                state.error = it.message ?: "Could not load $title"
                state.errorKey = cacheKey
            }
        if (state.loadingKey == cacheKey) state.loadingKey = null
    }

    val filterState = state.filter
    val visible = remember(allItems, filterState) {
        CatalogFilters.apply(allItems.orEmpty(), filterState)
    }

    val filterButtonFocus = remember { FocusRequester() }
    val restoreCardFocus = remember { FocusRequester() }
    var panelWasOpen by remember { mutableStateOf(false) }
    LaunchedEffect(state.panelOpen) {
        if (state.panelOpen) {
            panelWasOpen = true
        } else if (panelWasOpen) {
            panelWasOpen = false
            delay(60)
            runCatching { filterButtonFocus.requestFocus() }
        }
    }
    // Restore focus to the card the user left from (Back from Detail).
    LaunchedEffect(Unit) {
        if (state.focusedKey != null && !state.panelOpen) {
            delay(80)
            runCatching { restoreCardFocus.requestFocus() }
        }
    }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().padding(start = 42.dp, top = 34.dp, end = 42.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (onBack != null) {
                    PlayerButton("Back", accent) { onBack() }
                    Spacer(Modifier.width(16.dp))
                }
                Column(Modifier.weight(1f)) {
                    Text(title, color = Color.White, fontSize = 38.sp, fontWeight = FontWeight.Black)
                    Text(
                        when {
                            loading -> "Loading..."
                            allItems == null -> ""
                            else -> "${visible.size} of ${allItems.size} titles"
                        },
                        color = Muted, fontSize = 15.sp,
                    )
                }
                Box(Modifier.focusRequester(filterButtonFocus)) {
                    PlayerButton(
                        if (filterState.activeCount > 0) "Filter (${filterState.activeCount})" else "Filter",
                        accent,
                        selected = filterState.activeCount > 0,
                    ) { state.panelOpen = true }
                }
            }
            Spacer(Modifier.height(16.dp))

            if (fixedSection == null && effectiveSections.size > 1) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(effectiveSections, key = { it.id }) { candidate ->
                        PlayerButton(
                            candidate.title,
                            accent,
                            selected = candidate.id == section?.id,
                        ) {
                            if (candidate.id != section?.id) {
                                state.sectionId = candidate.id
                                state.focusedKey = null
                                scope.launch { state.gridState.scrollToItem(0) }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
            }

            when {
                loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = accent)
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
                else -> LazyVerticalGrid(
                    columns = GridCells.Fixed(6),
                    state = state.gridState,
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalArrangement = Arrangement.spacedBy(22.dp),
                    contentPadding = PaddingValues(bottom = 42.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    gridItems(visible, key = { it.type + ":" + it.id }) { item ->
                        val key = item.type + ":" + item.id
                        PosterCard(
                            item, accent,
                            modifier = if (key == state.focusedKey) {
                                Modifier.focusRequester(restoreCardFocus)
                            } else Modifier,
                            onFocused = { state.focusedKey = key },
                        ) { onOpen(item) }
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
