package com.clypzo.tv

import android.os.Bundle
import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlinx.coroutines.launch

private val Bg = Color(0xFF050607)
private val Panel = Color(0xCC15181D)
private val Amber = Color(0xFFF5B544)
private val Teal = Color(0xFF2DD4BF)
private val Muted = Color(0xFFB8BDC7)

private enum class Screen { Home, Drama, Movies, Search, Watchlist, Settings }

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(background = Bg, primary = Amber)) {
                ClypzoTvApp()
            }
        }
    }
}

@Composable
private fun ClypzoTvApp() {
    val context = LocalContext.current
    val store = remember { Store(context) }
    var accent by remember { mutableStateOf(if (store.accentAmber) Amber else Teal) }
    var screen by remember { mutableStateOf(Screen.Home) }
    var detail by remember { mutableStateOf<ContentDetail?>(null) }
    var playRequest by remember { mutableStateOf<PlayRequest?>(null) }
    var loadingDetail by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    fun openDetail(item: ContentSummary) {
        loadingDetail = true; error = null
        scope.launch {
            runCatching { ApiClient.detail(item.type, item.id) }
                .onSuccess { detail = it }
                .onFailure { error = it.message ?: "Could not load this title" }
            loadingDetail = false
        }
    }

    fun play(detailValue: ContentDetail, episode: Episode?) {
        val url = episode?.m3u8Url ?: detailValue.movieM3u8Url
        if (url.isBlank()) { error = "No playable stream for this title yet"; return }
        val saved = store.progressFor(
            detailValue.summary.type, detailValue.summary.id,
            episode?.season ?: 1, episode?.number ?: 0,
        )
        playRequest = PlayRequest(detailValue, episode, url, saved?.positionMs ?: 0)
    }

    BackHandler(enabled = playRequest == null && detail != null) { detail = null }
    BackHandler(enabled = playRequest == null && detail == null && screen != Screen.Home) { screen = Screen.Home }

    Box(Modifier.fillMaxSize().background(Bg)) {
        when {
            playRequest != null -> {
                val req = playRequest!!
                TvPlayer(
                    request = req, accent = accent, autoNext = store.autoNext,
                    onProgress = { pos, dur ->
                        store.saveProgress(
                            ProgressItem(
                                req.detail.summary.type, req.detail.summary.id,
                                req.detail.summary.title, req.detail.summary.poster,
                                req.detail.summary.backdrop, req.episode?.season ?: 1,
                                req.episode?.number ?: 0, pos, dur, System.currentTimeMillis(),
                            )
                        )
                    },
                    onNextEpisode = {
                        val current = req.episode
                        val next = if (current == null) null else req.detail.episodes
                            .filter { it.m3u8Url.isNotBlank() }
                            .sortedWith(compareBy({ it.season }, { it.number }))
                            .firstOrNull { it.season > current.season || (it.season == current.season && it.number > current.number) }
                        if (next != null) play(req.detail, next) else playRequest = null
                    },
                    onBack = { playRequest = null },
                )
            }
            detail != null -> DetailScreen(
                detail = detail!!, accent = accent, store = store,
                onPlay = { ep -> play(detail!!, ep) },
                onOpenRelated = { openDetail(it) },
                onBack = { detail = null },
            )
            else -> Row(Modifier.fillMaxSize()) {
                SideMenu(screen, accent) { screen = it }
                Box(Modifier.weight(1f).fillMaxHeight()) {
                    when (screen) {
                        Screen.Home -> HomeScreen(accent, store, onOpen = ::openDetail)
                        Screen.Drama -> CatalogScreen("Drama", accent, onOpen = ::openDetail) {
                            ApiClient.contents(type = "drama", limit = 48)
                        }
                        Screen.Movies -> CatalogScreen("Movies", accent, onOpen = ::openDetail) {
                            ApiClient.contents(type = "movies", limit = 48)
                        }
                        Screen.Search -> SearchScreen(accent, onOpen = ::openDetail)
                        Screen.Watchlist -> WatchlistScreen(accent, store, onOpen = ::openDetail)
                        Screen.Settings -> SettingsScreen(accent, store) { accent = it }
                    }
                }
            }
        }
        if (loadingDetail) {
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.55f)), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = accent)
            }
        }
        error?.let { message ->
            Box(Modifier.fillMaxSize().padding(48.dp), contentAlignment = Alignment.BottomCenter) {
                Row(
                    Modifier.background(Color(0xFF3A1518), RoundedCornerShape(14.dp)).padding(20.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(message, color = Color.White, fontSize = 17.sp)
                    Spacer(Modifier.width(20.dp))
                    PlayerButton("OK", accent) { error = null }
                }
            }
        }
    }
}

@Composable
private fun SideMenu(current: Screen, accent: Color, onSelect: (Screen) -> Unit) {
    Column(
        Modifier.width(118.dp).fillMaxHeight().padding(start = 22.dp, top = 34.dp, bottom = 34.dp)
            .background(Panel, RoundedCornerShape(24.dp)).padding(vertical = 22.dp, horizontal = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("C", color = accent, fontSize = 38.sp, fontWeight = FontWeight.Black)
        Text("CLYPZO", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
        Text("TV", color = accent, fontSize = 11.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(28.dp))
        listOf(
            Screen.Home to "Home", Screen.Drama to "Drama", Screen.Movies to "Movies",
            Screen.Search to "Search", Screen.Watchlist to "My List", Screen.Settings to "Settings",
        ).forEach { (screen, label) ->
            MenuItem(label, selected = current == screen, accent = accent) { onSelect(screen) }
            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
private fun MenuItem(label: String, selected: Boolean, accent: Color, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Box(
        Modifier.fillMaxWidth()
            .background(if (focused) accent else if (selected) accent.copy(alpha = 0.22f) else Color.Transparent, RoundedCornerShape(12.dp))
            .onFocusChanged { focused = it.isFocused }
            .focusable().clickable { onClick() }
            .padding(vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = if (focused) Color.Black else Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
    }
}

private data class RowData(val title: String, val items: List<ContentSummary>)

@Composable
private fun HomeScreen(accent: Color, store: Store, onOpen: (ContentSummary) -> Unit) {
    var rows by remember { mutableStateOf<List<RowData>>(emptyList()) }
    var hero by remember { mutableStateOf<ContentSummary?>(null) }
    var loading by remember { mutableStateOf(true) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableIntStateOf(0) }

    LaunchedEffect(reload) {
        loading = true; loadError = null
        runCatching {
            val trending = ApiClient.trending(16)
            val latest = ApiClient.contents(limit = 24)
            val bangla = runCatching { ApiClient.contents(filter = "bangla-dubbed", limit = 24) }.getOrDefault(emptyList())
            val drama = ApiClient.contents(type = "drama", limit = 24)
            val movies = ApiClient.contents(type = "movies", limit = 24)
            listOf(
                RowData("Trending Now", trending.first),
                RowData("Latest Added", latest),
                RowData("Bangla Dubbed", bangla),
                RowData("Drama", drama),
                RowData("Movies", movies),
            ).filter { it.items.isNotEmpty() }
        }.onSuccess { rows = it; hero = it.firstOrNull()?.items?.firstOrNull() }
            .onFailure { loadError = it.message ?: "Could not load the catalog" }
        loading = false
    }

    Box(Modifier.fillMaxSize()) {
        hero?.let { item ->
            AsyncImage(
                model = item.backdrop.ifBlank { item.poster }, contentDescription = null,
                modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop,
            )
            Box(
                Modifier.fillMaxSize().background(
                    Brush.horizontalGradient(listOf(Bg, Bg.copy(alpha = 0.72f), Color.Transparent))
                )
            )
            Box(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(listOf(Color.Transparent, Bg.copy(alpha = 0.55f), Bg))
                )
            )
        }
        when {
            loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = accent)
            }
            loadError != null -> Column(
                Modifier.fillMaxSize().padding(56.dp),
                verticalArrangement = Arrangement.Center,
            ) {
                Text("Something went wrong", color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.Bold)
                Text(loadError!!, color = Muted, fontSize = 17.sp)
                Spacer(Modifier.height(20.dp))
                PlayerButton("Retry", accent) { reload++ }
            }
            else -> LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 42.dp, top = 42.dp, bottom = 48.dp),
                verticalArrangement = Arrangement.spacedBy(26.dp),
            ) {
                item {
                    hero?.let { item ->
                        Column(Modifier.width(620.dp)) {
                            Text("FEATURED", color = accent, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                            Text(item.title, color = Color.White, fontSize = 46.sp, lineHeight = 50.sp, fontWeight = FontWeight.Black, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Spacer(Modifier.height(10.dp))
                            Text(metaLine(item), color = Muted, fontSize = 16.sp)
                            Spacer(Modifier.height(18.dp))
                            Row {
                                PlayerButton("Play", accent) { onOpen(item) }
                                Spacer(Modifier.width(12.dp))
                                PlayerButton("Details", accent) { onOpen(item) }
                            }
                        }
                    }
                }
                val progress = store.progress()
                if (progress.isNotEmpty()) {
                    item {
                        Column {
                            Text("Continue Watching", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                            Spacer(Modifier.height(12.dp))
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(16.dp), contentPadding = PaddingValues(end = 42.dp)) {
                                items(progress) { p ->
                                    ContinueCard(p, accent) {
                                        onOpen(
                                            ContentSummary(p.title, p.id, null, p.type, p.poster, p.backdrop, 0.0, "", "", emptyList(), "", emptyList())
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                items(rows) { row ->
                    Column {
                        Text(row.title, color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(12.dp))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(16.dp), contentPadding = PaddingValues(end = 42.dp)) {
                            items(row.items) { item ->
                                PosterCard(item, accent, onFocused = { hero = item }) { onOpen(item) }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PosterCard(item: ContentSummary, accent: Color, onFocused: () -> Unit = {}, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Column(
        Modifier.width(154.dp)
            .scale(if (focused) 1.06f else 1f)
            .onFocusChanged { focused = it.isFocused; if (it.isFocused) onFocused() }
            .focusable().clickable { onClick() },
    ) {
        Box(
            Modifier.width(154.dp).height(216.dp).clip(RoundedCornerShape(14.dp))
                .background(Color(0xFF1A1E25))
                .border(if (focused) 3.dp else 0.dp, accent, RoundedCornerShape(14.dp)),
        ) {
            AsyncImage(item.poster, contentDescription = item.title, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            if (item.quality.isNotBlank()) {
                Text(
                    item.quality, color = Color.Black, fontSize = 11.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.align(Alignment.TopStart).padding(8.dp)
                        .background(accent, RoundedCornerShape(6.dp)).padding(horizontal = 7.dp, vertical = 3.dp),
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(item.title, color = if (focused) accent else Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(metaLine(item), color = Muted, fontSize = 12.sp, maxLines = 1)
    }
}

@Composable
private fun ContinueCard(p: ProgressItem, accent: Color, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Column(
        Modifier.width(270.dp)
            .onFocusChanged { focused = it.isFocused }
            .focusable().clickable { onClick() },
    ) {
        Box(
            Modifier.width(270.dp).height(152.dp).clip(RoundedCornerShape(14.dp))
                .background(Color(0xFF1A1E25))
                .border(if (focused) 3.dp else 0.dp, accent, RoundedCornerShape(14.dp)),
        ) {
            AsyncImage(p.backdrop.ifBlank { p.poster }, contentDescription = p.title, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(5.dp).background(Color.White.copy(alpha = 0.3f))) {
                Box(Modifier.fillMaxWidth(p.fraction).fillMaxHeight().background(accent))
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(p.title, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(p.label, color = accent, fontSize = 13.sp)
    }
}

@Composable
private fun CatalogScreen(title: String, accent: Color, onOpen: (ContentSummary) -> Unit, load: suspend () -> List<ContentSummary>) {
    var items by remember { mutableStateOf<List<ContentSummary>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    LaunchedEffect(title) {
        loading = true
        items = runCatching { load() }.getOrDefault(emptyList())
        loading = false
    }
    Column(Modifier.fillMaxSize().padding(start = 42.dp, top = 42.dp, end = 42.dp)) {
        Text(title, color = Color.White, fontSize = 38.sp, fontWeight = FontWeight.Black)
        Spacer(Modifier.height(22.dp))
        if (loading) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = accent) }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(6),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalArrangement = Arrangement.spacedBy(22.dp),
                contentPadding = PaddingValues(bottom = 42.dp),
            ) {
                gridItems(items) { item -> PosterCard(item, accent) { onOpen(item) } }
            }
        }
    }
}

@Composable
private fun SearchScreen(accent: Color, onOpen: (ContentSummary) -> Unit) {
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<ContentSummary>>(emptyList()) }
    var searching by remember { mutableStateOf(false) }
    LaunchedEffect(query) {
        if (query.length < 2) { results = emptyList(); return@LaunchedEffect }
        searching = true
        kotlinx.coroutines.delay(350)
        results = runCatching { ApiClient.suggest(query, 24) }.getOrDefault(emptyList())
        searching = false
    }
    Row(Modifier.fillMaxSize().padding(42.dp)) {
        Column(Modifier.width(430.dp)) {
            Text("Search", color = Color.White, fontSize = 38.sp, fontWeight = FontWeight.Black)
            Spacer(Modifier.height(18.dp))
            Box(
                Modifier.fillMaxWidth().background(Panel, RoundedCornerShape(14.dp))
                    .border(2.dp, accent, RoundedCornerShape(14.dp)).padding(18.dp),
            ) {
                Text(query.ifBlank { "Type a title..." }, color = if (query.isBlank()) Muted else Color.White, fontSize = 22.sp)
            }
            Spacer(Modifier.height(20.dp))
            val keys = listOf("ABCDEFG", "HIJKLMN", "OPQRSTU", "VWXYZ12", "3456789")
            keys.forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { ch ->
                        KeyButton(ch.toString(), accent) { query += ch }
                    }
                }
                Spacer(Modifier.height(8.dp))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                KeyButton("Space", accent, wide = true) { query += " " }
                KeyButton("Delete", accent, wide = true) { query = query.dropLast(1) }
                KeyButton("Clear", accent, wide = true) { query = "" }
            }
        }
        Spacer(Modifier.width(36.dp))
        Column(Modifier.weight(1f)) {
            Text(
                when {
                    searching -> "Searching..."
                    query.length < 2 -> "Popular titles will appear here"
                    results.isEmpty() -> "No results for \"$query\""
                    else -> "${results.size} results"
                },
                color = Muted, fontSize = 17.sp,
            )
            Spacer(Modifier.height(18.dp))
            LazyVerticalGrid(
                columns = GridCells.Fixed(4),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalArrangement = Arrangement.spacedBy(22.dp),
            ) {
                gridItems(results) { item -> PosterCard(item, accent) { onOpen(item) } }
            }
        }
    }
}

@Composable
private fun KeyButton(label: String, accent: Color, wide: Boolean = false, onClick: () -> Unit) {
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

@Composable
private fun WatchlistScreen(accent: Color, store: Store, onOpen: (ContentSummary) -> Unit) {
    val items = remember { store.watchlist() }
    Column(Modifier.fillMaxSize().padding(42.dp)) {
        Text("My List", color = Color.White, fontSize = 38.sp, fontWeight = FontWeight.Black)
        Spacer(Modifier.height(22.dp))
        if (items.isEmpty()) {
            Text("Your watchlist is empty. Add titles from the details screen.", color = Muted, fontSize = 18.sp)
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(6),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalArrangement = Arrangement.spacedBy(22.dp),
            ) {
                gridItems(items) { item -> PosterCard(item, accent) { onOpen(item) } }
            }
        }
    }
}

@Composable
private fun SettingsScreen(accent: Color, store: Store, onAccentChange: (Color) -> Unit) {
    var autoNext by remember { mutableStateOf(store.autoNext) }
    var lowRam by remember { mutableStateOf(store.lowRam) }
    Column(Modifier.fillMaxSize().padding(56.dp)) {
        Text("Settings", color = Color.White, fontSize = 38.sp, fontWeight = FontWeight.Black)
        Spacer(Modifier.height(30.dp))
        SettingRow("Auto-play next episode", if (autoNext) "On" else "Off", accent) {
            autoNext = !autoNext; store.autoNext = autoNext
        }
        SettingRow("Low-RAM mode", if (lowRam) "On" else "Off", accent) {
            lowRam = !lowRam; store.lowRam = lowRam
        }
        SettingRow("Accent colour", if (accent == Amber) "Amber" else "Teal", accent) {
            val next = if (accent == Amber) Teal else Amber
            store.accentAmber = next == Amber
            onAccentChange(next)
        }
        SettingRow("Clear watch history", "Clear", accent) { store.clearHistory() }
        Spacer(Modifier.height(28.dp))
        Text("Clypzo TV 1.0.0  •  Android 7.0 and newer", color = Muted, fontSize = 15.sp)
    }
}

@Composable
private fun SettingRow(title: String, value: String, accent: Color, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Row(
        Modifier.width(720.dp)
            .background(if (focused) accent.copy(alpha = 0.22f) else Panel, RoundedCornerShape(14.dp))
            .border(if (focused) 2.dp else 0.dp, accent, RoundedCornerShape(14.dp))
            .onFocusChanged { focused = it.isFocused }
            .focusable().clickable { onClick() }
            .padding(horizontal = 22.dp, vertical = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, color = Color.White, fontSize = 18.sp, modifier = Modifier.weight(1f))
        Text(value, color = accent, fontSize = 17.sp, fontWeight = FontWeight.Bold)
    }
    Spacer(Modifier.height(12.dp))
}

@Composable
private fun DetailScreen(
    detail: ContentDetail,
    accent: Color,
    store: Store,
    onPlay: (Episode?) -> Unit,
    onOpenRelated: (ContentSummary) -> Unit,
    onBack: () -> Unit,
) {
    val summary = detail.summary
    var season by remember { mutableIntStateOf(detail.seasons.firstOrNull() ?: 1) }
    var inList by remember { mutableStateOf(store.isWatchlisted(summary)) }
    val playFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { playFocus.requestFocus() } }

    Box(Modifier.fillMaxSize()) {
        AsyncImage(
            summary.backdrop.ifBlank { summary.poster }, contentDescription = null,
            modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop,
        )
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(listOf(Bg, Bg.copy(alpha = 0.78f), Color.Transparent))))
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, Bg.copy(alpha = 0.7f), Bg))))

        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(56.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            item {
                Column(Modifier.width(760.dp)) {
                    PlayerButton("Back", accent) { onBack() }
                    Spacer(Modifier.height(26.dp))
                    Text(summary.title, color = Color.White, fontSize = 52.sp, lineHeight = 56.sp, fontWeight = FontWeight.Black)
                    Spacer(Modifier.height(12.dp))
                    Text(metaLine(summary), color = accent, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                    if (summary.genres.isNotEmpty()) {
                        Text(summary.genres.joinToString("  •  "), color = Muted, fontSize = 15.sp)
                    }
                    if (detail.storyline.isNotBlank()) {
                        Spacer(Modifier.height(16.dp))
                        Text(detail.storyline, color = Color.White.copy(alpha = 0.88f), fontSize = 17.sp, lineHeight = 25.sp, maxLines = 4, overflow = TextOverflow.Ellipsis)
                    }
                    Spacer(Modifier.height(24.dp))
                    Row {
                        Box(Modifier.focusRequester(playFocus)) {
                            PlayerButton(
                                when {
                                    detail.isMovie -> "Play Movie"
                                    detail.isOngoing -> "Play Latest Episode"
                                    else -> "Play Episode 1"
                                },
                                accent,
                            ) { onPlay(detail.defaultEpisode) }
                        }
                        Spacer(Modifier.width(12.dp))
                        PlayerButton(if (inList) "In My List" else "Add to My List", accent) {
                            inList = store.toggleWatchlist(summary)
                        }
                    }
                }
            }
            if (!detail.isMovie && detail.episodes.isNotEmpty()) {
                item {
                    Column {
                        if (detail.seasons.size > 1) {
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                items(detail.seasons) { s ->
                                    PlayerButton("Season $s", accent, selected = season == s) { season = s }
                                }
                            }
                            Spacer(Modifier.height(16.dp))
                        }
                        Text("Episodes", color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(14.dp))
                        val episodes = detail.episodesOf(season).sortedByDescending { it.number }
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            items(episodes) { ep ->
                                EpisodeButton(ep, accent) { onPlay(ep) }
                            }
                        }
                    }
                }
            }
            if (detail.cast.isNotEmpty()) {
                item {
                    Column {
                        Text("Cast", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(12.dp))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                            items(detail.cast.take(16)) { member ->
                                Column(Modifier.width(110.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                    AsyncImage(
                                        member.avatar, contentDescription = member.name,
                                        modifier = Modifier.size(86.dp).clip(RoundedCornerShape(43.dp)).background(Panel),
                                        contentScale = ContentScale.Crop,
                                    )
                                    Spacer(Modifier.height(8.dp))
                                    Text(member.name, color = Color.White, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    if (member.character.isNotBlank()) {
                                        Text(member.character, color = Muted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                            }
                        }
                    }
                }
            }
            if (detail.related.isNotEmpty()) {
                item {
                    Column {
                        Text("More Like This", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(12.dp))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                            items(detail.related) { item ->
                                PosterCard(item, accent) { onOpenRelated(item) }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EpisodeButton(episode: Episode, accent: Color, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Column(
        Modifier.width(190.dp)
            .background(if (focused) accent else Panel, RoundedCornerShape(14.dp))
            .border(if (focused) 2.dp else 0.dp, Color.White, RoundedCornerShape(14.dp))
            .onFocusChanged { focused = it.isFocused }
            .focusable().clickable { onClick() }
            .padding(16.dp),
    ) {
        Text("Episode ${episode.number}", color = if (focused) Color.Black else Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
        if (episode.title.isNotBlank()) {
            Text(episode.title, color = if (focused) Color.Black.copy(alpha = 0.75f) else Muted, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        if (episode.duration.isNotBlank()) {
            Text(episode.duration, color = if (focused) Color.Black else accent, fontSize = 12.sp)
        }
    }
}

private fun metaLine(item: ContentSummary): String {
    val parts = mutableListOf<String>()
    if (item.year.isNotBlank()) parts += item.year
    if (item.rating > 0) parts += "★ %.1f".format(item.rating)
    if (item.quality.isNotBlank()) parts += item.quality
    parts += item.type.replaceFirstChar { it.uppercase() }
    if (item.languages.isNotEmpty()) parts += item.languages.take(3).joinToString(", ")
    return parts.joinToString("  •  ")
}
