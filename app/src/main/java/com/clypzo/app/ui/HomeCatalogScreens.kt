package com.clypzo.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.clypzo.app.data.ApiClient
import com.clypzo.app.data.ContentSummary
import kotlinx.coroutines.delay

@Composable
fun HomeScreen(onItem: (ContentSummary) -> Unit) {
    var reloadKey by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var popular by remember { mutableStateOf<List<ContentSummary>>(emptyList()) }
    var recent by remember { mutableStateOf<List<ContentSummary>>(emptyList()) }
    var movies by remember { mutableStateOf<List<ContentSummary>>(emptyList()) }
    var series by remember { mutableStateOf<List<ContentSummary>>(emptyList()) }
    var anime by remember { mutableStateOf<List<ContentSummary>>(emptyList()) }
    var drama by remember { mutableStateOf<List<ContentSummary>>(emptyList()) }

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
        } catch (e: Exception) {
            error = e.message ?: "Could not load. Check your internet."
        }
        loading = false
    }

    when {
        loading && popular.isEmpty() -> LoadingState()
        error != null && popular.isEmpty() -> ErrorState(error!!) { reloadKey++ }
        else -> LazyColumn(Modifier.fillMaxSize()) {
            item {
                Spacer(Modifier.height(12.dp))
                popular.firstOrNull()?.let { hero -> HeroBanner(hero) { onItem(hero) } }
                Spacer(Modifier.height(16.dp))
            }
            item { ContentRow("Trending Now", popular, onItem) }
            item { ContentRow("Recently Added", recent, onItem) }
            item { ContentRow("Movies", movies, onItem) }
            item { ContentRow("TV Series", series, onItem) }
            item { ContentRow("Anime", anime, onItem) }
            item { ContentRow("Drama", drama, onItem) }
            item { Spacer(Modifier.height(24.dp)) }
        }
    }
}

@Composable
fun CatalogScreen(type: String, onItem: (ContentSummary) -> Unit) {
    var reloadKey by remember(type) { mutableIntStateOf(0) }
    var page by remember(type) { mutableIntStateOf(1) }
    var loading by remember(type) { mutableStateOf(true) }
    var loadingMore by remember(type) { mutableStateOf(false) }
    var error by remember(type) { mutableStateOf<String?>(null) }
    var items by remember(type) { mutableStateOf<List<ContentSummary>>(emptyList()) }
    var hasMore by remember(type) { mutableStateOf(true) }
    val gridState = rememberLazyGridState()

    LaunchedEffect(type, reloadKey) {
        loading = true
        error = null
        page = 1
        try {
            val first = ApiClient.contents(type = type, page = 1, limit = 24)
            items = first
            hasMore = first.size >= 24
        } catch (e: Exception) {
            error = e.message ?: "Could not load. Check your internet."
        }
        loading = false
    }

    LaunchedEffect(gridState, hasMore, loadingMore) {
        snapshotFlow { gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }
            .collect { lastVisible ->
                if (hasMore && !loadingMore && !loading && items.isNotEmpty() &&
                    lastVisible >= items.size - 6
                ) {
                    loadingMore = true
                    try {
                        val next = ApiClient.contents(type = type, page = page + 1, limit = 24)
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
    }

    when {
        loading && items.isEmpty() -> LoadingState()
        error != null && items.isEmpty() -> ErrorState(error!!) { reloadKey++ }
        items.isEmpty() -> EmptyState("Nothing here yet.")
        else -> LazyVerticalGrid(
            columns = GridCells.Adaptive(minSize = 110.dp),
            state = gridState,
            contentPadding = PaddingValues(16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            items(items, key = { it.type + "/" + it.id }) { item ->
                PosterCard(item) { onItem(item) }
            }
        }
    }
}

@Composable
fun SearchScreen(onItem: (ContentSummary) -> Unit) {
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<ContentSummary>>(emptyList()) }
    var trending by remember { mutableStateOf<List<ContentSummary>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        runCatching { trending = ApiClient.trending(14).first }
    }

    LaunchedEffect(query) {
        val q = query.trim()
        if (q.length < 2) {
            results = emptyList()
            loading = false
            error = null
            return@LaunchedEffect
        }
        delay(300) // debounce
        loading = true
        error = null
        try {
            val suggested = ApiClient.suggest(q)
            results = suggested.ifEmpty { ApiClient.contents(query = q, limit = 24) }
        } catch (e: Exception) {
            error = e.message ?: "Search failed. Check your internet."
        }
        loading = false
    }

    Column(Modifier.fillMaxSize()) {
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = { Text("Search movies, series, anime…") },
            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
            trailingIcon = {
                if (query.isNotEmpty()) {
                    IconButton(onClick = { query = "" }) {
                        Icon(Icons.Filled.Close, contentDescription = "Clear")
                    }
                }
            },
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
        )
        when {
            loading -> LoadingState()
            error != null -> ErrorState(error!!) { query = query.trim() + " " }
            query.trim().length >= 2 && results.isEmpty() ->
                EmptyState("No matching titles.")
            query.trim().length >= 2 -> LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 110.dp),
                contentPadding = PaddingValues(16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                items(results, key = { it.type + "/" + it.id }) { item ->
                    PosterCard(item) { onItem(item) }
                }
            }
            else -> LazyColumn(Modifier.fillMaxSize()) {
                item { ContentRow("Trending Now", trending, onItem) }
            }
        }
    }
}
