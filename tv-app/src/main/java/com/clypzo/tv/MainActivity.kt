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

internal val Bg = Color(0xFF050607)
internal val Panel = Color(0xCC15181D)
internal val Amber = Color(0xFFF5B544)
internal val Teal = Color(0xFF2DD4BF)
internal val Muted = Color(0xFFB8BDC7)

private enum class Screen { Home, Drama, Series, Movies, Anime, Search, Watchlist, Settings }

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
                    defaults = PlayerDefaults.from(store),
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
                        Screen.Drama -> CategoryScreen("Drama", "drama", accent, onOpen = ::openDetail)
                        Screen.Series -> CategoryScreen("Series", "series", accent, onOpen = ::openDetail)
                        Screen.Movies -> CategoryScreen("Movies", "movies", accent, onOpen = ::openDetail)
                        Screen.Anime -> CategoryScreen("Anime", "anime", accent, onOpen = ::openDetail)
                        Screen.Search -> TvSearchScreen(accent, onOpen = ::openDetail)
                        Screen.Watchlist -> TvWatchlistScreen(accent, store, onOpen = ::openDetail)
                        Screen.Settings -> TvSettingsScreen(accent, store) { accent = it }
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
        Modifier.width(118.dp).fillMaxHeight().padding(start = 22.dp, top = 24.dp, bottom = 24.dp)
            .background(Panel, RoundedCornerShape(24.dp)).padding(vertical = 16.dp, horizontal = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("C", color = accent, fontSize = 38.sp, fontWeight = FontWeight.Black)
        Text("CLYPZO", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
        Text("TV", color = accent, fontSize = 11.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(18.dp))
        listOf(
            Screen.Home to "Home", Screen.Drama to "Drama", Screen.Series to "Series",
            Screen.Movies to "Movies", Screen.Anime to "Anime",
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
            .padding(vertical = 10.dp),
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
            val series = ApiClient.contents(type = "series", limit = 24)
            val movies = ApiClient.contents(type = "movies", limit = 24)
            val anime = runCatching { ApiClient.contents(type = "anime", limit = 24) }.getOrDefault(emptyList())
            listOf(
                RowData("Trending Now", trending.first),
                RowData("Latest Added", latest),
                RowData("Bangla Dubbed", bangla),
                RowData("Drama", drama),
                RowData("Series", series),
                RowData("Movies", movies),
                RowData("Anime", anime),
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
internal fun PosterCard(item: ContentSummary, accent: Color, onFocused: () -> Unit = {}, onClick: () -> Unit) {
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
                    if (summary.languages.isNotEmpty()) {
                        Text("Audio: ${summary.languages.joinToString(", ")}", color = Muted, fontSize = 15.sp)
                    }
                    val subtitleLanguages = detail.subtitles.ifEmpty { summary.subtitles }
                    if (subtitleLanguages.isNotEmpty()) {
                        Text("Subtitles: ${subtitleLanguages.joinToString(", ")}", color = Muted, fontSize = 15.sp)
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

internal fun metaLine(item: ContentSummary): String {
    val parts = mutableListOf<String>()
    if (item.year.isNotBlank()) parts += item.year
    if (item.rating > 0) parts += "★ %.1f".format(item.rating)
    if (item.quality.isNotBlank()) parts += item.quality
    parts += item.type.replaceFirstChar { it.uppercase() }
    if (item.languages.isNotEmpty()) parts += item.languages.take(3).joinToString(", ")
    return parts.joinToString("  •  ")
}
