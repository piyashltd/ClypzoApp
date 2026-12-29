package com.clypzo.tv

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun TvWatchlistScreen(accent: Color, store: Store, onOpen: (ContentSummary) -> Unit) {
    var items by remember { mutableStateOf(store.watchlist()) }
    var type by remember { mutableStateOf("All") }
    var genre by remember { mutableStateOf("All") }
    var sort by remember { mutableStateOf(CatalogSort.Latest) }
    var confirmClear by remember { mutableStateOf(false) }

    val typed = items.filter {
        type == "All" || it.type.equals(if (type == "Movies") "movies" else type.lowercase(), true)
    }
    val visible = remember(typed, genre, sort) {
        CatalogFilters.apply(typed, CatalogFilterState(genre = genre, sort = sort))
    }

    Column(Modifier.fillMaxSize().padding(42.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("My List", color = Color.White, fontSize = 38.sp, fontWeight = FontWeight.Black)
                Text("${visible.size} of ${items.size} titles", color = Muted, fontSize = 15.sp)
            }
            if (items.isNotEmpty()) {
                PlayerButton(if (confirmClear) "Tap Again to Clear" else "Clear My List", accent) {
                    if (confirmClear) {
                        store.clearWatchlist()
                        items = emptyList()
                        confirmClear = false
                    } else confirmClear = true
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
            FilterChipRow(
                "Type",
                listOf("All", "Drama", "Series", "Movies", "Anime"),
                type,
                accent,
            ) { type = it; genre = "All" }
            FilterChipRow("Genre", CatalogFilters.genres(typed), genre, accent) { genre = it }
            FilterChipRow("Sort", CatalogSort.entries.map { it.label }, sort.label, accent) { label ->
                sort = CatalogSort.entries.first { it.label == label }
            }
            Spacer(Modifier.height(10.dp))
            if (visible.isEmpty()) {
                Text("No titles match these filters.", color = Muted, fontSize = 18.sp)
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(6),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalArrangement = Arrangement.spacedBy(22.dp),
                    contentPadding = PaddingValues(bottom = 42.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    gridItems(visible, key = { it.type + ":" + it.id }) { item ->
                        Column {
                            PosterCard(item, accent) { onOpen(item) }
                            Spacer(Modifier.height(6.dp))
                            PlayerButton("Remove", accent) {
                                store.toggleWatchlist(item)
                                items = store.watchlist()
                            }
                        }
                    }
                }
            }
        }
    }
}
