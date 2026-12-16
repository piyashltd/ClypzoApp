package com.clypzo.app

import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SettingsBrightness
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material.icons.outlined.Animation
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.clypzo.app.data.ContentSummary
import com.clypzo.app.download.DownloadsScreen
import com.clypzo.app.player.PlayerScreen
import com.clypzo.app.ui.CatalogScreen
import com.clypzo.app.ui.DetailScreen
import com.clypzo.app.ui.HomeScreen
import com.clypzo.app.ui.PlayRequest
import com.clypzo.app.ui.SearchScreen
import com.clypzo.app.ui.theme.ClypzoAccent
import com.clypzo.app.ui.theme.ClypzoAccent2
import com.clypzo.app.ui.theme.ClypzoTheme
import com.clypzo.app.ui.theme.ThemeMode

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { ClypzoApp() }
    }
}

private enum class Tab(val label: String, val icon: ImageVector) {
    HOME("Home", Icons.Filled.Home),
    MOVIES("Movies", Icons.Filled.Movie),
    SERIES("TV Series", Icons.Filled.Tv),
    ANIME("Anime", Icons.Outlined.Animation),
    DOWNLOADS("Downloads", Icons.Filled.Download),
}

/**
 * Snapshot of the visible page, used as AnimatedContent's target state so
 * the exiting page keeps rendering its own tab/detail during the transition
 * instead of reading already-changed navigation state.
 */
private data class ScreenState(
    val tab: Tab,
    val searching: Boolean,
    val detail: ContentSummary?,
)

@Composable
private fun ClypzoApp() {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("clypzo_app", Context.MODE_PRIVATE) }
    var themeMode by remember {
        mutableStateOf(
            runCatching { ThemeMode.valueOf(prefs.getString("theme_mode", "DARK") ?: "DARK") }
                .getOrDefault(ThemeMode.DARK)
        )
    }

    ClypzoTheme(mode = themeMode) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background,
        ) {
            var tab by remember { mutableStateOf(Tab.HOME) }
            var searching by remember { mutableStateOf(false) }
            var detail by remember { mutableStateOf<ContentSummary?>(null) }
            var play by remember { mutableStateOf<PlayRequest?>(null) }

            BackHandler(enabled = play != null) { play = null }
            BackHandler(enabled = play == null && detail != null) { detail = null }
            BackHandler(enabled = play == null && detail == null && searching) {
                searching = false
            }

            val currentPlay = play
            if (currentPlay != null) {
                PlayerScreen(
                    title = currentPlay.title,
                    m3u8Url = currentPlay.m3u8Url,
                    downloadId = currentPlay.downloadId,
                    onBack = { play = null },
                    subtitleTitle = currentPlay.contentTitle,
                    season = currentPlay.season,
                    episode = currentPlay.episode,
                    isMovie = currentPlay.isMovie,
                )
                return@Surface
            }

            Scaffold(
                topBar = {
                    if (detail == null) {
                        AppTopBar(
                            themeMode = themeMode,
                            onSearch = { searching = true },
                            onToggleTheme = {
                                themeMode = when (themeMode) {
                                    ThemeMode.DARK -> ThemeMode.LIGHT
                                    ThemeMode.LIGHT -> ThemeMode.SYSTEM
                                    ThemeMode.SYSTEM -> ThemeMode.DARK
                                }
                                prefs.edit().putString("theme_mode", themeMode.name).apply()
                            },
                        )
                    }
                },
                bottomBar = {
                    // Visible on every page (detail/search/downloads too);
                    // only the fullscreen player (returned above) hides it.
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surfaceContainer,
                    ) {
                        Tab.entries.forEach { entry ->
                            NavigationBarItem(
                                selected = tab == entry && !searching,
                                onClick = {
                                    tab = entry
                                    searching = false
                                    detail = null
                                },
                                icon = { Icon(entry.icon, contentDescription = entry.label) },
                                label = { Text(entry.label) },
                            )
                        }
                    }
                },
            ) { padding ->
                Box(
                    Modifier
                        .fillMaxSize()
                        .padding(padding)
                ) {
                    // Directional fade/slide between tabs and pages: detail
                    // and search slide in from the right, back slides left,
                    // tab switches follow bottom-nav order. Bottom bar and
                    // the fullscreen-player early return above are unchanged.
                    AnimatedContent(
                        targetState = ScreenState(tab, searching, detail),
                        transitionSpec = {
                            val forward = when {
                                targetState.detail != null || targetState.searching -> true
                                initialState.detail != null || initialState.searching -> false
                                else -> targetState.tab.ordinal >= initialState.tab.ordinal
                            }
                            val dir = if (forward) 1 else -1
                            (fadeIn(tween(280)) +
                                slideInHorizontally(tween(320)) { width -> dir * width / 10 } +
                                scaleIn(tween(320), initialScale = 0.985f)) togetherWith
                                (fadeOut(tween(200)) +
                                    slideOutHorizontally(tween(320)) { width ->
                                        -dir * width / 10
                                    })
                        },
                        label = "pageTransition",
                    ) { screen ->
                        val currentDetail = screen.detail
                        when {
                            currentDetail != null -> DetailScreen(
                                summary = currentDetail,
                                onBack = { detail = null },
                                onPlay = { play = it },
                                onItem = { detail = it },
                                onOpenDownloads = {
                                    detail = null
                                    searching = false
                                    tab = Tab.DOWNLOADS
                                },
                            )
                            screen.searching -> SearchScreen(onItem = { detail = it })
                            screen.tab == Tab.HOME -> HomeScreen(onItem = { detail = it })
                            screen.tab == Tab.MOVIES ->
                                CatalogScreen("movies", onItem = { detail = it })
                            screen.tab == Tab.SERIES ->
                                CatalogScreen("series", onItem = { detail = it })
                            screen.tab == Tab.ANIME ->
                                CatalogScreen("anime", onItem = { detail = it })
                            screen.tab == Tab.DOWNLOADS -> DownloadsScreen { entry ->
                                play = PlayRequest(
                                    title = entry.title + when {
                                        entry.season != null && entry.episode != null ->
                                            " S%02d E%02d".format(entry.season, entry.episode)
                                        else -> ""
                                    },
                                    m3u8Url = "",
                                    downloadId = entry.id,
                                    contentTitle = entry.title,
                                    season = entry.season,
                                    episode = entry.episode,
                                    isMovie = entry.type == "movies",
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AppTopBar(
    themeMode: ThemeMode,
    onSearch: () -> Unit,
    onToggleTheme: () -> Unit,
) {
    TopAppBar(
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = MaterialTheme.colorScheme.background,
        ),
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(34.dp)
                        .clip(RoundedCornerShape(9.dp))
                        .background(Brush.linearGradient(listOf(ClypzoAccent, ClypzoAccent2))),
                ) {
                    Text(
                        "C",
                        color = Color.White,
                        fontWeight = FontWeight.ExtraBold,
                        style = MaterialTheme.typography.titleMedium,
                    )
                }
                Spacer(Modifier.width(10.dp))
                Text(
                    "Clypzo",
                    fontWeight = FontWeight.Bold,
                    style = MaterialTheme.typography.titleLarge,
                )
            }
        },
        actions = {
            IconButton(onClick = onSearch) {
                Icon(Icons.Filled.Search, contentDescription = "Search")
            }
            IconButton(onClick = onToggleTheme) {
                Icon(
                    when (themeMode) {
                        ThemeMode.DARK -> Icons.Filled.DarkMode
                        ThemeMode.LIGHT -> Icons.Filled.LightMode
                        ThemeMode.SYSTEM -> Icons.Filled.SettingsBrightness
                    },
                    contentDescription = "Theme: ${themeMode.name.lowercase()}",
                )
            }
        },
    )
}
