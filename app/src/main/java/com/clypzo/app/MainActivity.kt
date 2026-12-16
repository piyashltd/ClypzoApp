package com.clypzo.app

import com.clypzo.app.ui.AppIcons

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
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.runtime.CompositionLocalProvider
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
import com.clypzo.app.ui.LocalIsTv
import com.clypzo.app.ui.PlayRequest
import com.clypzo.app.ui.SearchScreen
import com.clypzo.app.ui.isTv
import com.clypzo.app.ui.theme.ClypzoAccent
import com.clypzo.app.ui.theme.ClypzoAccent2
import com.clypzo.app.ui.theme.ClypzoTheme
import com.clypzo.app.ui.theme.ThemeMode
import com.clypzo.app.ui.tvFocusRing
import com.clypzo.app.ui.tvInitialFocus
import com.clypzo.app.update.AppPingEffect
import com.clypzo.app.update.UpdateGate

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { ClypzoApp() }
    }
}

private enum class Tab(val label: String, val icon: ImageVector) {
    HOME("Home", AppIcons.Home),
    MOVIES("Movies", AppIcons.Movie),
    SERIES("TV Series", AppIcons.Tv),
    ANIME("Anime", AppIcons.Animation),
    DOWNLOADS("Downloads", AppIcons.Download),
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
    // Detected once; published via LocalIsTv so every screen can adapt its
    // layout/focus behaviour on TV while the phone UI stays as it was.
    val tv = remember(context) { isTv(context) }
    val prefs = remember { context.getSharedPreferences("clypzo_app", Context.MODE_PRIVATE) }
    var themeMode by remember {
        mutableStateOf(
            runCatching { ThemeMode.valueOf(prefs.getString("theme_mode", "DARK") ?: "DARK") }
                .getOrDefault(ThemeMode.DARK)
        )
    }

    AppPingEffect()

    CompositionLocalProvider(LocalIsTv provides tv) {
        ClypzoTheme(mode = themeMode) {
            Surface(
                modifier = Modifier.fillMaxSize(),
                color = MaterialTheme.colorScheme.background,
            ) {
                UpdateGate()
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

                fun toggleTheme() {
                    themeMode = when (themeMode) {
                        ThemeMode.DARK -> ThemeMode.LIGHT
                        ThemeMode.LIGHT -> ThemeMode.SYSTEM
                        ThemeMode.SYSTEM -> ThemeMode.DARK
                    }
                    prefs.edit().putString("theme_mode", themeMode.name).apply()
                }

                if (tv) {
                    // TV: left side rail instead of the bottom bar, content
                    // inset by the standard overscan margins (48dp
                    // horizontal / 27dp vertical) so nothing is clipped by
                    // the TV frame. The rail stays visible on detail/search
                    // pages too, like the phone bottom bar does.
                    Row(Modifier.fillMaxSize()) {
                        TvSideRail(
                            tab = tab,
                            searching = searching,
                            themeMode = themeMode,
                            onSelectTab = { entry ->
                                tab = entry
                                searching = false
                                detail = null
                            },
                            onSearch = {
                                searching = true
                                detail = null
                            },
                            onToggleTheme = { toggleTheme() },
                        )
                        Box(
                            Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .padding(horizontal = 48.dp, vertical = 27.dp)
                        ) {
                            PageContent(
                                screen = ScreenState(tab, searching, detail),
                                onItem = { detail = it },
                                onDetailBack = { detail = null },
                                onPlay = { play = it },
                                onOpenDownloads = {
                                    detail = null
                                    searching = false
                                    tab = Tab.DOWNLOADS
                                },
                            )
                        }
                    }
                } else {
                    Scaffold(
                        topBar = {
                            if (detail == null) {
                                AppTopBar(
                                    themeMode = themeMode,
                                    onSearch = { searching = true },
                                    onToggleTheme = { toggleTheme() },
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
                                        icon = {
                                            Icon(
                                                entry.icon,
                                                contentDescription = entry.label,
                                            )
                                        },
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
                            PageContent(
                                screen = ScreenState(tab, searching, detail),
                                onItem = { detail = it },
                                onDetailBack = { detail = null },
                                onPlay = { play = it },
                                onOpenDownloads = {
                                    detail = null
                                    searching = false
                                    tab = Tab.DOWNLOADS
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * The visible page (detail / search / tab) with the directional
 * fade/slide transition. Shared by the phone scaffold and the TV
 * side-rail layout so both navigate identically.
 */
@Composable
private fun PageContent(
    screen: ScreenState,
    onItem: (ContentSummary) -> Unit,
    onDetailBack: () -> Unit,
    onPlay: (PlayRequest) -> Unit,
    onOpenDownloads: () -> Unit,
) {
    // Detail and search slide in from the right, back slides left, tab
    // switches follow navigation order.
    AnimatedContent(
        targetState = screen,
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
    ) { current ->
        val currentDetail = current.detail
        when {
            currentDetail != null -> DetailScreen(
                summary = currentDetail,
                onBack = onDetailBack,
                onPlay = onPlay,
                onItem = onItem,
                onOpenDownloads = onOpenDownloads,
            )
            current.searching -> SearchScreen(onItem = onItem)
            current.tab == Tab.HOME -> HomeScreen(onItem = onItem)
            current.tab == Tab.MOVIES -> CatalogScreen("movies", onItem = onItem)
            current.tab == Tab.SERIES -> CatalogScreen("series", onItem = onItem)
            current.tab == Tab.ANIME -> CatalogScreen("anime", onItem = onItem)
            current.tab == Tab.DOWNLOADS -> DownloadsScreen { entry ->
                onPlay(
                    PlayRequest(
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
                )
            }
        }
    }
}

/**
 * TV navigation: logo, the five tabs plus Search (the phone top-bar search
 * action), and the theme toggle pinned to the bottom. Every item is a
 * D-pad focus target with the teal focus ring; Home takes initial focus.
 */
@Composable
private fun TvSideRail(
    tab: Tab,
    searching: Boolean,
    themeMode: ThemeMode,
    onSelectTab: (Tab) -> Unit,
    onSearch: () -> Unit,
    onToggleTheme: () -> Unit,
) {
    Column(
        modifier = Modifier
            .width(216.dp)
            .fillMaxHeight()
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .padding(horizontal = 16.dp, vertical = 27.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 8.dp),
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Brush.linearGradient(listOf(ClypzoAccent, ClypzoAccent2))),
            ) {
                Text(
                    "C",
                    color = Color.White,
                    fontWeight = FontWeight.ExtraBold,
                    style = MaterialTheme.typography.titleLarge,
                )
            }
            Spacer(Modifier.width(12.dp))
            Text(
                "Clypzo",
                fontWeight = FontWeight.Bold,
                style = MaterialTheme.typography.headlineSmall,
            )
        }
        Spacer(Modifier.height(32.dp))
        Tab.entries.forEach { entry ->
            TvRailItem(
                label = entry.label,
                icon = entry.icon,
                selected = tab == entry && !searching,
                initialFocus = entry == Tab.HOME,
                onClick = { onSelectTab(entry) },
            )
            Spacer(Modifier.height(6.dp))
        }
        TvRailItem(
            label = "Search",
            icon = AppIcons.Search,
            selected = searching,
            initialFocus = false,
            onClick = onSearch,
        )
        Spacer(Modifier.weight(1f))
        TvRailItem(
            label = "Theme: " + when (themeMode) {
                ThemeMode.DARK -> "Dark"
                ThemeMode.LIGHT -> "Light"
                ThemeMode.SYSTEM -> "System"
            },
            icon = when (themeMode) {
                ThemeMode.DARK -> AppIcons.DarkMode
                ThemeMode.LIGHT -> AppIcons.LightMode
                ThemeMode.SYSTEM -> AppIcons.SettingsBrightness
            },
            selected = false,
            initialFocus = false,
            onClick = onToggleTheme,
        )
    }
}

@Composable
private fun TvRailItem(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    initialFocus: Boolean,
    onClick: () -> Unit,
) {
    val contentColor = if (selected) {
        MaterialTheme.colorScheme.onPrimaryContainer
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .height(56.dp)
            .tvFocusRing(cornerRadius = 14.dp, focusedScale = 1.03f)
            .tvInitialFocus(enabled = initialFocus)
            .clip(RoundedCornerShape(14.dp))
            .background(
                if (selected) {
                    MaterialTheme.colorScheme.primaryContainer
                } else {
                    Color.Transparent
                }
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp),
    ) {
        Icon(icon, contentDescription = label, tint = contentColor)
        Spacer(Modifier.width(14.dp))
        Text(
            label,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
            color = contentColor,
        )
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
                Icon(AppIcons.Search, contentDescription = "Search")
            }
            IconButton(onClick = onToggleTheme) {
                Icon(
                    when (themeMode) {
                        ThemeMode.DARK -> AppIcons.DarkMode
                        ThemeMode.LIGHT -> AppIcons.LightMode
                        ThemeMode.SYSTEM -> AppIcons.SettingsBrightness
                    },
                    contentDescription = "Theme: ${themeMode.name.lowercase()}",
                )
            }
        },
    )
}
