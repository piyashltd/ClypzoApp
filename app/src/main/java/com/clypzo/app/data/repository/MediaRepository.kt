package com.clypzo.app.data.repository

import com.clypzo.app.data.ApiClient
import com.clypzo.app.data.ContentDetail
import com.clypzo.app.data.ContentSummary
import com.clypzo.app.data.local.AppDatabase
import com.clypzo.app.data.local.DownloadEntity
import com.clypzo.app.data.local.DownloadStatus
import com.clypzo.app.data.local.PreferencesManager
import com.clypzo.app.data.local.UserPreferences
import com.clypzo.app.data.local.WatchHistoryEntity
import com.clypzo.app.data.local.WatchlistEntity
import com.clypzo.app.data.model.toSummaries
import com.clypzo.app.data.remote.ApiService
import com.clypzo.app.data.remote.NetworkClient
import com.clypzo.app.data.remote.SampleCatalog
import com.clypzo.app.ui.theme.ThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * Single data entry point for ViewModels (guest-only, no login).
 *
 * Remote reads go through the existing, proven [ApiClient] first; the
 * Retrofit [ApiService] is exposed for typed calls and used as a second
 * attempt, and [SampleCatalog] (legal Blender open movies) is the last
 * fallback so catalog/search/detail never dead-end offline. Local state:
 * Room watchlist/history/downloads + DataStore preferences/recent searches.
 */
class MediaRepository(
    private val database: AppDatabase,
    private val preferencesManager: PreferencesManager,
    val apiService: ApiService = NetworkClient.apiService,
) {
    private val watchlistDao get() = database.watchlistDao()
    private val historyDao get() = database.watchHistoryDao()
    private val downloadDao get() = database.downloadDao()

    // ---- Remote catalog (ApiClient -> Retrofit -> SampleCatalog) ----

    suspend fun contents(
        type: String? = null,
        page: Int = 1,
        limit: Int = 24,
        query: String? = null,
        tag: String? = null,
        filter: String? = null,
        status: String? = null,
        language: String? = null,
    ): List<ContentSummary> {
        runCatching {
            ApiClient.contents(type, page, limit, query, tag, filter, status, language)
        }.getOrNull()?.takeIf { it.isNotEmpty() }?.let { return it }

        runCatching {
            val response = apiService.contents(
                type, page, limit, query, tag, filter, status, language,
            )
            if (response.success) response.data.toSummaries() else emptyList()
        }.getOrNull()?.takeIf { it.isNotEmpty() }?.let { return it }

        // Sample fallback only makes sense for the first unfiltered page.
        return if (page <= 1 && tag.isNullOrBlank() && filter.isNullOrBlank() &&
            status.isNullOrBlank() && language.isNullOrBlank()
        ) {
            SampleCatalog.summaries(type = type, query = query, limit = limit)
        } else {
            emptyList()
        }
    }

    suspend fun trending(
        limit: Int = 12,
    ): Pair<List<ContentSummary>, List<ContentSummary>> {
        runCatching { ApiClient.trending(limit) }.getOrNull()
            ?.takeIf { it.first.isNotEmpty() || it.second.isNotEmpty() }
            ?.let { return it }

        runCatching {
            val response = apiService.trending(limit)
            if (response.success) {
                response.popular.toSummaries() to response.recent.toSummaries()
            } else {
                emptyList<ContentSummary>() to emptyList()
            }
        }.getOrNull()
            ?.takeIf { it.first.isNotEmpty() || it.second.isNotEmpty() }
            ?.let { return it }

        return SampleCatalog.trending(limit)
    }

    suspend fun suggest(query: String, limit: Int = 12): List<ContentSummary> {
        if (query.isBlank()) return emptyList()
        runCatching { ApiClient.suggest(query, limit) }.getOrNull()
            ?.takeIf { it.isNotEmpty() }?.let { return it }

        runCatching {
            val response = apiService.suggest(query, limit)
            if (response.success) response.data.toSummaries() else emptyList()
        }.getOrNull()?.takeIf { it.isNotEmpty() }?.let { return it }

        return SampleCatalog.summaries(query = query, limit = limit)
    }

    /** Search + remember the query in DataStore recent searches. */
    suspend fun search(query: String, limit: Int = 24): List<ContentSummary> {
        val clean = query.trim()
        if (clean.isEmpty()) return emptyList()
        preferencesManager.addRecentSearch(clean)
        val results = contents(page = 1, limit = limit, query = clean)
        return results.ifEmpty { suggest(clean, limit) }
    }

    suspend fun detail(type: String, id: String): ContentDetail? {
        if (SampleCatalog.isSampleId(id)) return SampleCatalog.detail(id)

        runCatching { ApiClient.detail(type, id) }.getOrNull()?.let { return it }

        runCatching {
            val response = apiService.detail(type, id)
            if (response.success) {
                response.data?.toDetail(response.related.toSummaries())
            } else {
                null
            }
        }.getOrNull()?.let { return it }

        return SampleCatalog.detail(id)
    }

    // ---- Watchlist (Room) ----

    val watchlist: Flow<List<WatchlistEntity>> = watchlistDao.observeAll()

    val watchlistSummaries: Flow<List<ContentSummary>> =
        watchlist.map { rows -> rows.map { it.toSummary() } }

    fun observeIsWatchlisted(summary: ContentSummary): Flow<Boolean> =
        watchlistDao.observeIsWatchlisted(summary.type, summary.id)

    suspend fun isWatchlisted(summary: ContentSummary): Boolean =
        summary.id.isNotBlank() &&
            watchlistDao.isWatchlisted(summary.type, summary.id)

    suspend fun addToWatchlist(summary: ContentSummary) {
        if (summary.id.isBlank() || summary.title.isBlank()) return
        watchlistDao.upsert(WatchlistEntity.from(summary))
    }

    suspend fun removeFromWatchlist(summary: ContentSummary) {
        watchlistDao.deleteById(summary.type, summary.id)
    }

    /** Returns the new watchlisted state. */
    suspend fun toggleWatchlist(summary: ContentSummary): Boolean {
        return if (isWatchlisted(summary)) {
            removeFromWatchlist(summary)
            false
        } else {
            addToWatchlist(summary)
            summary.id.isNotBlank()
        }
    }

    suspend fun clearWatchlist() = watchlistDao.clear()

    // ---- Watch history / continue watching (Room) ----

    fun watchHistory(limit: Int = 50): Flow<List<WatchHistoryEntity>> =
        historyDao.observeRecent(limit)

    suspend fun latestHistory(
        type: String,
        contentId: String,
    ): WatchHistoryEntity? = historyDao.latestFor(type, contentId)

    suspend fun recordProgress(
        summary: ContentSummary,
        season: Int? = null,
        episode: Int? = null,
        episodeTitle: String = "",
        positionMs: Long,
        durationMs: Long,
    ) {
        if (summary.id.isBlank() || summary.title.isBlank()) return
        historyDao.upsert(
            WatchHistoryEntity.from(
                summary = summary,
                season = season,
                episode = episode,
                episodeTitle = episodeTitle,
                positionMs = positionMs,
                durationMs = durationMs,
            )
        )
    }

    suspend fun removeFromHistory(type: String, contentId: String) =
        historyDao.deleteForContent(type, contentId)

    suspend fun clearHistory() = historyDao.clear()

    // ---- Downloads (Room index; Media3 engine stays in download/) ----

    val downloads: Flow<List<DownloadEntity>> = downloadDao.observeAll()

    fun observeDownload(
        type: String,
        contentId: String,
        season: Int? = null,
        episode: Int? = null,
    ): Flow<DownloadEntity?> = downloadDao.observeOne(
        type, contentId, season?.takeIf { it > 0 } ?: -1,
        episode?.takeIf { it > 0 } ?: -1,
    )

    suspend fun upsertDownload(entity: DownloadEntity) =
        downloadDao.upsert(entity)

    suspend fun enqueueDownload(
        summary: ContentSummary,
        season: Int? = null,
        episode: Int? = null,
        episodeTitle: String = "",
        sourceUrl: String = "",
        qualityLabel: String = "",
    ) {
        if (summary.id.isBlank() || summary.title.isBlank()) return
        downloadDao.upsert(
            DownloadEntity.from(
                summary = summary,
                season = season,
                episode = episode,
                episodeTitle = episodeTitle,
                sourceUrl = sourceUrl,
                qualityLabel = qualityLabel,
                downloadStatus = DownloadStatus.QUEUED,
            )
        )
    }

    suspend fun updateDownloadStatus(
        type: String,
        contentId: String,
        season: Int? = null,
        episode: Int? = null,
        status: DownloadStatus,
        percent: Float = 0f,
        bytesDownloaded: Long = 0,
        contentLength: Long = -1,
        localPath: String = "",
    ): Int = downloadDao.updateStatus(
        type = type,
        contentId = contentId,
        season = season?.takeIf { it > 0 } ?: -1,
        episode = episode?.takeIf { it > 0 } ?: -1,
        status = status.name,
        percent = percent.coerceIn(0f, 100f),
        bytesDownloaded = bytesDownloaded.coerceAtLeast(0L),
        contentLength = contentLength,
        localPath = localPath,
        updatedAtMs = System.currentTimeMillis(),
    )

    suspend fun removeDownload(
        type: String,
        contentId: String,
        season: Int? = null,
        episode: Int? = null,
    ) = downloadDao.deleteById(
        type, contentId, season?.takeIf { it > 0 } ?: -1,
        episode?.takeIf { it > 0 } ?: -1,
    )

    suspend fun clearDownloads() = downloadDao.clear()

    // ---- Preferences + recent searches (DataStore) ----

    val preferences: Flow<UserPreferences> = preferencesManager.preferences
    val themeMode: Flow<ThemeMode> = preferencesManager.themeMode
    val recentSearches: Flow<List<String>> = preferencesManager.recentSearches

    suspend fun setThemeMode(mode: ThemeMode) =
        preferencesManager.setThemeMode(mode)

    suspend fun setAutoplayNextEpisode(enabled: Boolean) =
        preferencesManager.setAutoplayNextEpisode(enabled)

    suspend fun setPreferredQuality(quality: String) =
        preferencesManager.setPreferredQuality(quality)

    suspend fun setPreferredSubtitleLanguage(language: String) =
        preferencesManager.setPreferredSubtitleLanguage(language)

    suspend fun setNotificationsEnabled(enabled: Boolean) =
        preferencesManager.setNotificationsEnabled(enabled)

    suspend fun addRecentSearch(query: String) =
        preferencesManager.addRecentSearch(query)

    suspend fun removeRecentSearch(query: String) =
        preferencesManager.removeRecentSearch(query)

    suspend fun clearRecentSearches() =
        preferencesManager.clearRecentSearches()
}
