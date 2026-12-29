package com.clypzo.tv

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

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

@Composable
fun CategoryScreen(
    title: String,
    type: String,
    accent: Color,
    onOpen: (ContentSummary) -> Unit,
) {
    var allItems by remember(type) { mutableStateOf<List<ContentSummary>>(emptyList()) }
    var state by remember(type) { mutableStateOf(CatalogFilterState()) }
    var loading by remember(type) { mutableStateOf(true) }
    var error by remember(type) { mutableStateOf<String?>(null) }
    var reload by remember(type) { mutableIntStateOf(0) }

    LaunchedEffect(type, reload) {
        loading = true
        error = null
        runCatching { ApiClient.allContents(type = type) }
            .onSuccess { allItems = it }
            .onFailure { error = it.message ?: "Could not load $title" }
        loading = false
    }

    val visible = remember(allItems, state) { CatalogFilters.apply(allItems, state) }

    Column(Modifier.fillMaxSize().padding(start = 42.dp, top = 34.dp, end = 42.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, color = Color.White, fontSize = 38.sp, fontWeight = FontWeight.Black)
                Text(
                    if (loading) "Loading..." else "${visible.size} of ${allItems.size} titles",
                    color = Muted, fontSize = 15.sp,
                )
            }
            if (state.activeCount > 0) {
                PlayerButton("Clear Filters (${state.activeCount})", accent) {
                    state = CatalogFilterState(sort = state.sort)
                }
            }
        }
        Spacer(Modifier.height(16.dp))

        if (!loading && error == null && allItems.isNotEmpty()) {
            FilterChipRow("Sort", CatalogSort.entries.map { it.label }, state.sort.label, accent) { label ->
                state = state.copy(sort = CatalogSort.entries.first { it.label == label })
            }
            FilterChipRow("Genre", CatalogFilters.genres(allItems), state.genre, accent) {
                state = state.copy(genre = it)
            }
            FilterChipRow("Audio", CatalogFilters.audioLanguages(allItems), state.audio, accent) {
                state = state.copy(audio = it)
            }
            FilterChipRow("Subtitles", CatalogFilters.subtitleLanguages(allItems), state.subtitle, accent) {
                state = state.copy(subtitle = it)
            }
            FilterChipRow("Year", CatalogFilters.years(allItems), state.year, accent) {
                state = state.copy(year = it)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Rating", color = Muted, fontSize = 14.sp, fontWeight = FontWeight.Bold, modifier = Modifier.width(92.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.weight(1f)) {
                    items(listOf(0.0, 6.0, 7.0, 8.0, 9.0)) { rating ->
                        PlayerButton(
                            if (rating == 0.0) "All" else "$rating+",
                            accent,
                            selected = state.minRating == rating,
                        ) { state = state.copy(minRating = rating) }
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            FilterChipRow("Quality", CatalogFilters.qualities(allItems), state.quality, accent) {
                state = state.copy(quality = it)
            }
            FilterChipRow("Status", CatalogFilters.statuses(allItems), state.status, accent) {
                state = state.copy(status = it)
            }
            Spacer(Modifier.height(10.dp))
        }

        when {
            loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = accent)
            }
            error != null -> Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center) {
                Text("Something went wrong", color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.Bold)
                Text(error.orEmpty(), color = Muted, fontSize = 16.sp)
                Spacer(Modifier.height(18.dp))
                PlayerButton("Retry", accent) { reload++ }
            }
            allItems.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("No $title titles are available yet.", color = Muted, fontSize = 19.sp)
            }
            visible.isEmpty() -> Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center) {
                Text("No titles match these filters.", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(16.dp))
                PlayerButton("Clear Filters", accent) { state = CatalogFilterState(sort = state.sort) }
            }
            else -> LazyVerticalGrid(
                columns = GridCells.Fixed(6),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalArrangement = Arrangement.spacedBy(22.dp),
                contentPadding = PaddingValues(bottom = 42.dp),
                modifier = Modifier.weight(1f),
            ) {
                gridItems(visible, key = { it.type + ":" + it.id }) { item ->
                    PosterCard(item, accent) { onOpen(item) }
                }
            }
        }
    }
}
