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
fun TvSearchScreen(accent: Color, onOpen: (ContentSummary) -> Unit) {
    var query by remember { mutableStateOf("") }
    var type by remember { mutableStateOf("All") }
    var genre by remember { mutableStateOf("All") }
    var sort by remember { mutableStateOf(CatalogSort.Latest) }
    var results by remember { mutableStateOf<List<ContentSummary>>(emptyList()) }
    var popular by remember { mutableStateOf<List<ContentSummary>>(emptyList()) }
    var searching by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        popular = runCatching { ApiClient.trending(24).first }.getOrDefault(emptyList())
    }
    LaunchedEffect(query, type) {
        if (query.trim().length < 2) {
            results = emptyList()
            searching = false
            error = null
            return@LaunchedEffect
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
        runCatching {
            val direct = ApiClient.contents(type = apiType, query = query.trim(), limit = 100)
            if (direct.isNotEmpty() || apiType != null) direct
            else ApiClient.suggest(query.trim(), 48)
        }.onSuccess {
            results = it
            error = null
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

    Row(
        Modifier.fillMaxSize().padding(42.dp)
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
            .focusable(),
    ) {
        Column(Modifier.width(430.dp)) {
            Text("Search", color = Color.White, fontSize = 38.sp, fontWeight = FontWeight.Black)
            Spacer(Modifier.height(18.dp))
            Box(
                Modifier.fillMaxWidth().background(Panel, RoundedCornerShape(14.dp))
                    .border(2.dp, accent, RoundedCornerShape(14.dp)).padding(18.dp),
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
                    row.forEach { ch -> SearchKey(ch.toString(), accent) { query += ch } }
                }
                Spacer(Modifier.height(8.dp))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SearchKey("Space", accent, wide = true) { query += " " }
                SearchKey("Delete", accent, wide = true) { query = query.dropLast(1) }
                SearchKey("Clear", accent, wide = true) { query = "" }
            }
        }
        Spacer(Modifier.width(36.dp))
        Column(Modifier.weight(1f)) {
            FilterChipRow(
                "Type",
                listOf("All", "Drama", "Series", "Movies", "Anime"),
                type,
                accent,
            ) { type = it; genre = "All" }
            FilterChipRow("Genre", CatalogFilters.genres(source), genre, accent) { genre = it }
            FilterChipRow("Sort", CatalogSort.entries.map { it.label }, sort.label, accent) { label ->
                sort = CatalogSort.entries.first { it.label == label }
            }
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
            LazyVerticalGrid(
                columns = GridCells.Fixed(4),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalArrangement = Arrangement.spacedBy(22.dp),
                contentPadding = PaddingValues(bottom = 42.dp),
            ) {
                gridItems(visible, key = { it.type + ":" + it.id }) { item ->
                    PosterCard(item, accent) { onOpen(item) }
                }
            }
        }
    }
}

@Composable
private fun SearchKey(label: String, accent: Color, wide: Boolean = false, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Box(
        Modifier.width(if (wide) 132.dp else 52.dp).height(52.dp)
            .background(if (focused) accent else Panel, RoundedCornerShape(10.dp))
            .onFocusChanged { focused = it.isFocused }
            .focusable().clickable { onClick() },
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = if (focused) Color.Black else Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
    }
}
