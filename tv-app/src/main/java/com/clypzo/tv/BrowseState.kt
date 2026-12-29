package com.clypzo.tv

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * Browse state hoisted to the app root (see ClypzoTvApp) so it survives
 * the browse UI being disposed while Detail / Player / See All is on
 * top. Back therefore returns to the same tab, section, filter, scroll
 * position and focused card with NO reload or refetch: screens check
 * these caches before touching the network, and the lazy-list/grid
 * state objects themselves are kept here and handed back in.
 */

/** One tab (or one See All / OTT catalog): section + filter + items. */
class CatalogBrowseState {
    var sectionId by mutableStateOf<String?>(null)
    var filter by mutableStateOf(CatalogFilterState())
    var panelOpen by mutableStateOf(false)

    /** Fetched items per section cache key (see SectionConfig.cacheKey). */
    val itemsByKey = mutableMapOf<String, List<ContentSummary>>()
    var loadingKey by mutableStateOf<String?>(null)
    /** Bumped by Retry so the fetch effect reruns for the same key. */
    var reloadTick by mutableStateOf(0)
    var error by mutableStateOf<String?>(null)
    var errorKey by mutableStateOf<String?>(null)

    val gridState = LazyGridState()
    var focusedKey by mutableStateOf<String?>(null)

    fun invalidate(key: String) {
        itemsByKey.remove(key)
        if (errorKey == key) { error = null; errorKey = null }
    }
}

data class HomeRowData(val config: HomeRowConfig, val items: List<ContentSummary>)

class HomeBrowseState {
    var rows by mutableStateOf<List<HomeRowData>>(emptyList())
    var hero by mutableStateOf<ContentSummary?>(null)
    var loaded by mutableStateOf(false)
    var loading by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)

    /** Config the rows were fetched for; refetch only if JSON changes. */
    var configSignature by mutableStateOf<String?>(null)
    /** Bumped by Retry so the fetch effect reruns. */
    var reloadTick by mutableStateOf(0)

    val listState = LazyListState()
    var focusedKey by mutableStateOf<String?>(null)
}

class SearchBrowseState {
    var query by mutableStateOf("")
    var type by mutableStateOf("All")
    var genre by mutableStateOf("All")
    var sort by mutableStateOf(CatalogSort.Latest)
    var panelOpen by mutableStateOf(false)
    var results by mutableStateOf<List<ContentSummary>>(emptyList())
    var popular by mutableStateOf<List<ContentSummary>>(emptyList())
    var popularLoaded by mutableStateOf(false)
    var searching by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)

    /** Last query/type actually fetched, so returning never refetches. */
    var fetchedQuery by mutableStateOf<String?>(null)
    var fetchedType by mutableStateOf<String?>(null)

    val gridState = LazyGridState()
    var focusedKey by mutableStateOf<String?>(null)
}

class WatchlistBrowseState {
    var type by mutableStateOf("All")
    var genre by mutableStateOf("All")
    var sort by mutableStateOf(CatalogSort.Latest)
    var panelOpen by mutableStateOf(false)
    val gridState = LazyGridState()
    var focusedKey by mutableStateOf<String?>(null)
}

/** A See All / OTT catalog opened from Home. */
data class SeeAllRequest(
    val key: String,
    val title: String,
    val type: String?,
    val section: SectionConfig,
)

/** Root-owned cache for every browse surface. */
class BrowseCache {
    val home = HomeBrowseState()
    val search = SearchBrowseState()
    val watchlist = WatchlistBrowseState()
    private val tabs = mutableMapOf<String, CatalogBrowseState>()
    private val seeAllStates = mutableMapOf<String, CatalogBrowseState>()

    fun tab(type: String): CatalogBrowseState = tabs.getOrPut(type) { CatalogBrowseState() }
    fun seeAll(key: String): CatalogBrowseState =
        seeAllStates.getOrPut(key) { CatalogBrowseState() }
}
