package com.clypzo.tv

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.focus.FocusRequester
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Browse state hoisted to the app root (see ClypzoTvApp) so it survives
 * the browse UI being disposed while Detail / Player / See All is on
 * top. Back therefore returns to the same tab, section, filter, scroll
 * position and focused card with NO reload or refetch: screens check
 * these caches before touching the network, and the lazy-list/grid
 * state objects themselves are kept here and handed back in.
 *
 * All caches are [mutableStateMapOf] snapshot maps, so a row / catalog /
 * duration that arrives in the background recomposes exactly the cards
 * reading it (progressive Home rows, seeded See All, episode durations)
 * instead of waiting for a whole screen state swap.
 */

/** Identity of one catalog card, used in caches and focus keys. */
internal fun ContentSummary.cardKey(): String = "$type:$id"

/**
 * Focus identities. Home keys carry the row id first
 * (`<rowId>|poster:<type>:<id>`, `<rowId>|continue:<type>:<id>`,
 * `<rowId>|ott:<name>`, `<rowId>|seeall:header|tile`) so the same title
 * in two rows restores to the row the user actually left from. Grid
 * screens use `card:<type>:<id>` plus `ui:...` for header controls.
 */
internal object FocusKeys {
    fun homePoster(rowId: String, item: ContentSummary) = "$rowId|poster:${item.cardKey()}"
    fun homeContinue(rowId: String, type: String, id: String) = "$rowId|continue:$type:$id"
    fun homeOtt(rowId: String, name: String) = "$rowId|ott:$name"
    fun homeSeeAllHeader(rowId: String) = "$rowId|seeall:header"
    fun homeSeeAllTile(rowId: String) = "$rowId|seeall:tile"
    fun card(item: ContentSummary) = "card:${item.cardKey()}"
    fun ui(name: String) = "ui:$name"

    // Detail identities (see DetailBrowseState.focusedKey).
    const val DETAIL_PLAY = "play"
    const val DETAIL_BACK = "back"
    const val DETAIL_MY_LIST = "mylist"
    fun detailSeason(season: Int) = "season:$season"
    fun detailEpisode(season: Int, number: Int) = "episode:$season:$number"
    fun detailCast(index: Int, name: String) = "cast:$index:$name"
    fun detailRelated(item: ContentSummary) = "related:${item.cardKey()}"
}

/**
 * Who owns D-pad focus at the browse root: the overlay navigation or
 * the page content, plus the one-shot "nav exit was pressed, content
 * entry may run" request that bridges the gap between the exit key
 * and focus actually leaving the nav.
 *
 * Rules this enforces (all six presets):
 * - Selecting a tab while the nav holds focus must NOT steal focus
 *   into the new page: [contentEntryEnabled] stays false while
 *   [navHasFocus], so screens compose without requesting entry focus.
 * - Pressing the nav-exit direction (Down / Right / Left / Up per
 *   preset) calls [requestContentEntry], which re-enables content
 *   entry exactly once so the page restores its previous focused
 *   element (not a Filter button / hero reset).
 * - Moving within the nav after an exit request, or selecting a tab,
 *   cancels the request, so a late-arriving row/catalog cannot yank
 *   focus out of the nav the user is still using.
 * - Content asking for the nav ([beginNavEntry]) disables content
 *   entry immediately, before nav focus actually lands, so a row
 *   landing in between cannot steal it back.
 */
class NavFocusState {
    var navHasFocus by mutableStateOf(false)
        private set
    var contentEntryRequested by mutableStateOf(false)
        private set

    /** Screens may request/restore entry focus only when true. */
    val contentEntryEnabled: Boolean
        get() = contentEntryRequested || !navHasFocus

    fun onNavContainerFocusChanged(hasFocus: Boolean) {
        navHasFocus = hasFocus
        if (!hasFocus) contentEntryRequested = false
    }

    /** A nav item gained focus (entry, or moving inside the nav). */
    fun onNavItemFocused() {
        navHasFocus = true
        contentEntryRequested = false
    }

    /** Content -> nav: disable content entry before focus moves. */
    fun beginNavEntry() {
        navHasFocus = true
        contentEntryRequested = false
    }

    /** Nav -> content exit key: allow one content entry/restore. */
    fun requestContentEntry() {
        contentEntryRequested = true
    }

    fun cancelContentEntryRequest() {
        contentEntryRequested = false
    }
}

/**
 * Restore focus to [requester]: scroll the target into composition
 * first (only when it is not already visible, so a retained scroll
 * position is not yanked), then retry `requestFocus()` a few times --
 * on TV the first attempt often lands before the lazy item is laid out.
 * Returns true once focus was accepted. Cancellation is never swallowed.
 */
internal suspend fun restoreFocus(
    requester: FocusRequester,
    scroll: suspend () -> Unit = {},
    isFocused: (() -> Boolean)? = null,
): Boolean {
    repeat(8) { attempt ->
        try {
            // Let a just-changed focusedKey recompose so a shared
            // requester has actually moved to the target element
            // before it is requested (the Browse-by-OTT trap: the
            // request landed back on the old card and "succeeded").
            withFrameNanos { }
            // Scroll on EVERY attempt, not every other one: a
            // failed first request must recover by scrolling
            // again (the 1.12.0 hero trap detected the failure
            // but repeated the same skipped scroll 8 times).
            // Scroll lambdas are idempotent checks, except the
            // hero/header ones, which force scrollToItem(0).
            // A scroll competing with the still-focused source
            // card's bring-into-view relocation can suspend far
            // longer than a D-pad move may take. Bound every
            // attempt: timeout cancels that scroll and the next
            // attempt starts clean instead of one stuck job
            // swallowing every later Up press.
            withTimeoutOrNull(900L) { scroll() }
            withFrameNanos { }
            requester.requestFocus()
            if (isFocused == null) return true
            // Verified success only: no-exception is not enough.
            repeat(4) {
                if (isFocused()) return true
                delay(40L)
            }
            if (isFocused()) return true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Target not composed yet; retry after a frame or two.
        }
        delay(if (attempt < 2) 60L else 120L)
    }
    return isFocused?.invoke() == true
}

/**
 * True only when item [index] is composed AND its start is inside
 * the real viewport. An item can sit in `visibleItemsInfo` while
 * clipped above/left of the screen inside the content-padding
 * zone (the tall hero item at Browse-by-OTT scroll: composed,
 * but its Play button is off-screen). "Present" must never be
 * read as "usable visible" -- that skipped the top scroll and
 * trapped D-pad Up on the first Home row (Md.'s video,
 * 2026-12-31). A bottom/right-clipped item still counts: the
 * pivot bring-into-view pulls it in once focus lands.
 */
internal fun LazyListState.itemUsablyVisible(index: Int): Boolean {
    val info = layoutInfo
    val item = info.visibleItemsInfo.firstOrNull { it.index == index }
        ?: return false
    // offset < 0: the item start is clipped above/left of the
    // content area (possibly still composed in the padding
    // zone). scrollToItem(index) can always align it to 0, so
    // requiring offset >= 0 is reachable for every index.
    val viewportMain = if (info.orientation ==
        androidx.compose.foundation.gestures.Orientation.Vertical
    ) info.viewportSize.height else info.viewportSize.width
    return item.offset >= 0 && item.offset < viewportMain
}

/** Grid twin of [itemUsablyVisible] (vertical clipping). */
internal fun LazyGridState.itemUsablyVisible(index: Int): Boolean {
    val info = layoutInfo
    val item = info.visibleItemsInfo.firstOrNull { it.index == index }
        ?: return false
    return item.offset.y >= 0 &&
        item.offset.y < info.viewportSize.height
}

/** [restoreFocus] for one item of a [LazyListState] (row or column). */
internal suspend fun restoreListFocus(
    listState: LazyListState,
    index: Int,
    requester: FocusRequester,
): Boolean {
    if (index < 0) return false
    return restoreFocus(requester, scroll = {
        if (!listState.itemUsablyVisible(index)) {
            listState.scrollToItem(index)
        }
    })
}

/** [restoreFocus] for one item of a [LazyGridState]. */
internal suspend fun restoreGridFocus(
    gridState: LazyGridState,
    index: Int,
    requester: FocusRequester,
): Boolean {
    if (index < 0) return false
    return restoreFocus(requester, scroll = {
        if (!gridState.itemUsablyVisible(index)) {
            gridState.scrollToItem(index)
        }
    })
}

/**
 * One tab (or one See All / OTT catalog): section + filter + items.
 *
 * [itemsByKey], [completeKeys], [loadingKeys] and [knownItems] are
 * SHARED across every tab and See All (see [BrowseCache]): a catalog
 * fetched once is instant everywhere its cache key matches, and any
 * title already loaded on Home / Search / another tab can seed a
 * not-yet-fetched catalog so it renders immediately while the full
 * list loads behind it. A seed is partial (e.g. one Home row), so it
 * never marks the key complete -- the fetch still runs and replaces it.
 */
class CatalogBrowseState(
    val itemsByKey: SnapshotStateMap<String, List<ContentSummary>> = mutableStateMapOf(),
    val completeKeys: SnapshotStateMap<String, Boolean> = mutableStateMapOf(),
    val loadingKeys: SnapshotStateMap<String, Boolean> = mutableStateMapOf(),
    val knownItems: SnapshotStateMap<String, ContentSummary> = mutableStateMapOf(),
) {
    var sectionId by mutableStateOf<String?>(null)
    var filter by mutableStateOf(CatalogFilterState())
    var panelOpen by mutableStateOf(false)

    /** Bumped by Retry so the fetch effect reruns for the same key. */
    var reloadTick by mutableStateOf(0)
    var error by mutableStateOf<String?>(null)
    var errorKey by mutableStateOf<String?>(null)

    val gridState = LazyGridState()
    var focusedKey by mutableStateOf<String?>(null)

    fun isComplete(key: String): Boolean = completeKeys[key] == true
    fun isLoading(key: String): Boolean = loadingKeys[key] == true

    fun invalidate(key: String) {
        itemsByKey.remove(key)
        completeKeys.remove(key)
        if (errorKey == key) { error = null; errorKey = null }
    }

    /** Remember titles so other catalogs can seed from them. */
    fun rememberItems(items: List<ContentSummary>) {
        items.forEach { knownItems[it.cardKey()] = it }
    }

    /**
     * Seed [key] with already-loaded [items] (a Home row, an OTT match)
     * unless the full catalog is already cached. The seed renders at
     * once; the normal fetch still runs and replaces it.
     */
    fun seed(key: String, items: List<ContentSummary>) {
        if (items.isEmpty() || isComplete(key)) return
        val distinct = items.distinctBy { it.cardKey() }
        val current = itemsByKey[key]
        if (current == null || distinct.size > current.size) {
            itemsByKey[key] = distinct
        }
        rememberItems(distinct)
    }

    /**
     * Seed one section from the shared pool of already-loaded titles,
     * applying the same matching the server would: type, ANY tag, and
     * the dedicated filters (Bangla Dubbed = `bangla-dub` /
     * `bangla-dubbed` tag ONLY; Bangla Movies = Bangla-audio movies).
     */
    fun seedFromKnown(type: String?, section: SectionConfig) {
        val key = section.cacheKey(type)
        if (isComplete(key) || knownItems.isEmpty()) return
        val pool = knownItems.values.filter { item ->
            (type.isNullOrBlank() || item.type.equals(type, ignoreCase = true)) &&
                when {
                    section.filter.equals("bangla-dubbed", ignoreCase = true) ->
                        item.tags.any {
                            it.equals("bangla-dub", true) ||
                                it.equals("bangla-dubbed", true)
                        }
                    section.filter.equals("bangla-movies", ignoreCase = true) ->
                        item.type.equals("movies", ignoreCase = true) &&
                            item.languages.any {
                                it.equals("Bangla", true) || it.equals("BN", true) ||
                                    it.equals("Bengali", true)
                            }
                    section.tags.isNotEmpty() ->
                        item.tags.any { tag ->
                            section.tags.any { it.equals(tag, ignoreCase = true) }
                        }
                    else -> true
                }
        }
        seed(key, pool)
    }
}

data class HomeRowData(val config: HomeRowConfig, val items: List<ContentSummary>)

class HomeBrowseState(
    val knownItems: SnapshotStateMap<String, ContentSummary> = mutableStateMapOf(),
) {
    /**
     * Settled data rows by row id. Rows are fetched in parallel and put
     * here one by one as they land, so Home renders progressively in
     * config order instead of waiting for the slowest row. An entry
     * with empty items means "fetched, nothing to show" (row hidden).
     */
    val rowsById: SnapshotStateMap<String, HomeRowData> = mutableStateMapOf()
    var hero by mutableStateOf<ContentSummary?>(null)
    /** Idle hero rotation position, kept across Detail/Player Back. */
    var heroIndex by mutableStateOf(0)
    /** True once every data row for [configSignature] has settled. */
    var loaded by mutableStateOf(false)
    var loading by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)

    /** Config the rows in [rowsById] belong to; refetch only if it changes. */
    var configSignature by mutableStateOf<String?>(null)
    /** Bumped by Retry so the fetch effect reruns. */
    var reloadTick by mutableStateOf(0)

    val listState = LazyListState()

    /** Per-row horizontal scroll, hoisted so Back restores each row. */
    private val rowListStates = mutableMapOf<String, LazyListState>()
    fun rowState(rowId: String): LazyListState =
        rowListStates.getOrPut(rowId) { LazyListState() }

    /** Full focus identity (see [FocusKeys]), not just the card id. */
    var focusedKey by mutableStateOf<String?>(null)
    /** Identity that ACTUALLY holds D-pad focus right now, set from
     *  onFocusChanged. Explicit moves verify against this instead
     *  of trusting requestFocus() not throwing. */
    var actualFocusedKey by mutableStateOf<String?>(null)
}

class SearchBrowseState(
    val knownItems: SnapshotStateMap<String, ContentSummary> = mutableStateMapOf(),
) {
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

class WatchlistBrowseState(
    val knownItems: SnapshotStateMap<String, ContentSummary> = mutableStateMapOf(),
) {
    var type by mutableStateOf("All")
    var genre by mutableStateOf("All")
    var sort by mutableStateOf(CatalogSort.Latest)
    var panelOpen by mutableStateOf(false)
    val gridState = LazyGridState()
    var focusedKey by mutableStateOf<String?>(null)
    /** Bumped after Remove so focus lands on the neighbouring card. */
    var restoreTick by mutableStateOf(0)
}

/**
 * Detail-screen state for one title, hoisted so returning from the
 * player keeps the selected season, scroll positions and the episode
 * the user launched from (instead of resetting to Play / season 1).
 */
class DetailBrowseState {
    /** Selected season; null until the screen picks its default. */
    var season by mutableStateOf<Int?>(null)
    /** `play` / `back` / `mylist` / `season:<n>` / `episode:<s>:<n>` /
     *  `cast:<index>:<name>` / `related:<type>:<id>` -- whatever held focus
     *  when we left (see [FocusKeys] detail helpers). */
    var focusedKey by mutableStateOf<String?>(null)
    /** Identity that actually holds focus (onFocusChanged). */
    var actualFocusedKey by mutableStateOf<String?>(null)
    /** True after first entry: first entry focuses Play at the top,
     *  later entries (player Back -> the launched episode, related
     *  Back -> the exact related card, modal dismiss) restore
     *  [focusedKey] with its scroll position. */
    var entered by mutableStateOf(false)

    val listState = LazyListState()
    val castState = LazyListState()
    val relatedState = LazyListState()
    val seasonRowState = LazyListState()
    private val episodeRowStates = mutableMapOf<Int, LazyListState>()
    fun episodeRowState(season: Int): LazyListState =
        episodeRowStates.getOrPut(season) { LazyListState() }
}

/** A See All / OTT catalog opened from Home. */
data class SeeAllRequest(
    val key: String,
    val title: String,
    val type: String?,
    val section: SectionConfig,
    /** Items already on screen (the Home row) to seed the catalog with. */
    val seedItems: List<ContentSummary> = emptyList(),
    /** Opened from a Browse by OTT card: always start at the top. */
    val fromOtt: Boolean = false,
)

/** Root-owned cache for every browse surface. */
class BrowseCache {
    /** Every title loaded anywhere this session, by `type:id`. */
    val knownItems: SnapshotStateMap<String, ContentSummary> = mutableStateMapOf()
    /** Shared catalog lists + completeness/loading, across tabs/See All. */
    private val catalogItems: SnapshotStateMap<String, List<ContentSummary>> =
        mutableStateMapOf()
    private val catalogComplete: SnapshotStateMap<String, Boolean> = mutableStateMapOf()
    private val catalogLoading: SnapshotStateMap<String, Boolean> = mutableStateMapOf()

    val home = HomeBrowseState(knownItems)
    val search = SearchBrowseState(knownItems)
    val watchlist = WatchlistBrowseState(knownItems)
    private val tabs = mutableMapOf<String, CatalogBrowseState>()
    private val seeAllStates = mutableMapOf<String, CatalogBrowseState>()

    /** Full detail payloads by `type:id`: reopening a title is instant. */
    val detailByKey: SnapshotStateMap<String, ContentDetail> = mutableStateMapOf()
    private val detailStates = mutableMapOf<String, DetailBrowseState>()

    /**
     * Detail back stack: opening a related title pushes it, Back pops
     * to the parent title (whose hoisted [DetailBrowseState] restores
     * the exact related card that was clicked), and only popping the
     * last title returns to browsing. Opening a title from browsing
     * replaces the stack with that single title.
     */
    val detailStack: SnapshotStateList<ContentDetail> = mutableStateListOf()
    val currentDetail: ContentDetail? get() = detailStack.lastOrNull()

    /** Open [detail] from browsing (fresh stack) or as a related push. */
    fun openDetail(detail: ContentDetail, fromRelated: Boolean) {
        if (currentDetail?.summary?.cardKey() == detail.summary.cardKey()) return
        if (!fromRelated) detailStack.clear()
        detailStack.add(detail)
    }

    /** Pop the top title; returns the new top, or null for browsing. */
    fun popDetail(): ContentDetail? {
        if (detailStack.isNotEmpty()) detailStack.removeAt(detailStack.lastIndex)
        return currentDetail
    }

    /**
     * Episode durations probed from m3u8 playlists, by stream URL.
     * Shared across titles/seasons; cards reading a URL recompose the
     * moment its duration lands.
     */
    val durationByUrl: SnapshotStateMap<String, String> = mutableStateMapOf()
    val durationPending: SnapshotStateMap<String, Boolean> = mutableStateMapOf()
    val durationFailed: SnapshotStateMap<String, Boolean> = mutableStateMapOf()

    fun tab(type: String): CatalogBrowseState = tabs.getOrPut(type) { newCatalogState() }
    fun seeAll(key: String): CatalogBrowseState =
        seeAllStates.getOrPut(key) { newCatalogState() }

    private fun newCatalogState() = CatalogBrowseState(
        itemsByKey = catalogItems,
        completeKeys = catalogComplete,
        loadingKeys = catalogLoading,
        knownItems = knownItems,
    )

    fun rememberItems(items: List<ContentSummary>) {
        items.forEach { knownItems[it.cardKey()] = it }
    }

    fun rememberDetail(detail: ContentDetail) {
        detailByKey[detail.summary.cardKey()] = detail
        rememberItems(listOf(detail.summary) + detail.related)
    }

    fun detailState(detail: ContentDetail): DetailBrowseState =
        detailStates.getOrPut(detail.summary.cardKey()) { DetailBrowseState() }

    /**
     * Fresh OTT open from Home: the catalog state is hoisted, so
     * without this a reopened OTT page kept its old deep scroll,
     * filter and focused card instead of opening at the top with
     * focus on the first title (Md., 2026-12-30). Returning from
     * Detail does not call this, so Back still restores the exact
     * card. The caller scrolls the grid to item 0.
     */
    fun resetOttOpen(request: SeeAllRequest): CatalogBrowseState {
        val state = seeAll(request.key)
        state.focusedKey = null
        state.filter = CatalogFilterState()
        state.panelOpen = false
        return state
    }

    /** Seed a See All catalog from its Home row + the shared pool. */
    fun seedSeeAll(request: SeeAllRequest) {
        val state = seeAll(request.key)
        state.seed(request.key, request.seedItems)
        state.seedFromKnown(request.type, request.section)
    }

    /** Seed a tab's current section from the shared pool before showing it. */
    fun seedTab(type: String, sections: List<SectionConfig>) {
        val state = tab(type)
        val section = sections.firstOrNull { it.id == state.sectionId }
            ?: sections.firstOrNull() ?: return
        state.seedFromKnown(type, section)
    }
}
