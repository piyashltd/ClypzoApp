package com.clypzo.app.data.local

import androidx.room.Entity
import androidx.room.TypeConverter
import com.clypzo.app.data.ContentSummary
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken

/**
 * Room rows for local-only state (guest app: no account, so watchlist /
 * history / downloads live on-device). Each row snapshots the catalog
 * fields needed to render offline, mirroring [ContentSummary].
 * Composite keys use type + contentId because slugs are only unique
 * within a type; season/episode use -1 (not null) so they can sit in a
 * primary key for movies.
 */

class StringListConverter {
    private val gson = Gson()

    @TypeConverter
    fun fromList(values: List<String>?): String = gson.toJson(values.orEmpty())

    @TypeConverter
    fun toList(raw: String?): List<String> {
        if (raw.isNullOrBlank()) return emptyList()
        val type = object : TypeToken<List<String>>() {}.type
        return runCatching { gson.fromJson<List<String>>(raw, type) }
            .getOrNull().orEmpty()
    }
}

/** Shared snapshot columns -> domain summary. */
internal fun summaryFromSnapshot(
    title: String,
    contentId: String,
    type: String,
    poster: String,
    backdrop: String,
    rating: Double,
    quality: String,
    releaseDate: String,
    genres: List<String>,
    status: String,
    languages: List<String>,
    views: Long,
    subtitleKey: String,
): ContentSummary = ContentSummary(
    title = title,
    slug = contentId.takeIf { it.isNotBlank() },
    token = null,
    type = type,
    poster = poster,
    backdrop = backdrop,
    rating = rating,
    quality = quality,
    releaseDate = releaseDate,
    genres = genres,
    status = status,
    languages = languages,
    views = views,
    subtitleKey = subtitleKey,
)

@Entity(tableName = "watchlist", primaryKeys = ["type", "contentId"])
data class WatchlistEntity(
    val contentId: String,
    val type: String,
    val title: String,
    val poster: String = "",
    val backdrop: String = "",
    val rating: Double = 0.0,
    val quality: String = "",
    val releaseDate: String = "",
    val genres: List<String> = emptyList(),
    val status: String = "",
    val languages: List<String> = emptyList(),
    val views: Long = 0,
    val subtitleKey: String = "",
    val addedAtMs: Long = System.currentTimeMillis(),
) {
    fun toSummary(): ContentSummary = summaryFromSnapshot(
        title, contentId, type, poster, backdrop, rating, quality,
        releaseDate, genres, status, languages, views, subtitleKey,
    )

    companion object {
        fun from(summary: ContentSummary, addedAtMs: Long = System.currentTimeMillis()) =
            WatchlistEntity(
                contentId = summary.id,
                type = summary.type,
                title = summary.title,
                poster = summary.poster,
                backdrop = summary.backdrop,
                rating = summary.rating,
                quality = summary.quality,
                releaseDate = summary.releaseDate,
                genres = summary.genres,
                status = summary.status,
                languages = summary.languages,
                views = summary.views,
                subtitleKey = summary.subtitleKey,
                addedAtMs = addedAtMs,
            )
    }
}

@Entity(
    tableName = "watch_history",
    primaryKeys = ["type", "contentId", "season", "episode"],
)
data class WatchHistoryEntity(
    val contentId: String,
    val type: String,
    /** -1 for movies / unknown. */
    val season: Int = -1,
    /** -1 for movies / unknown. */
    val episode: Int = -1,
    val title: String,
    val episodeTitle: String = "",
    val poster: String = "",
    val backdrop: String = "",
    val rating: Double = 0.0,
    val quality: String = "",
    val releaseDate: String = "",
    val genres: List<String> = emptyList(),
    val status: String = "",
    val languages: List<String> = emptyList(),
    val views: Long = 0,
    val subtitleKey: String = "",
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    val updatedAtMs: Long = System.currentTimeMillis(),
) {
    val fraction: Float
        get() = if (durationMs > 0L) {
            (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
        } else {
            0f
        }

    fun toSummary(): ContentSummary = summaryFromSnapshot(
        title, contentId, type, poster, backdrop, rating, quality,
        releaseDate, genres, status, languages, views, subtitleKey,
    )

    companion object {
        fun from(
            summary: ContentSummary,
            season: Int?,
            episode: Int?,
            episodeTitle: String = "",
            positionMs: Long,
            durationMs: Long,
            updatedAtMs: Long = System.currentTimeMillis(),
        ) = WatchHistoryEntity(
            contentId = summary.id,
            type = summary.type,
            season = season?.takeIf { it > 0 } ?: -1,
            episode = episode?.takeIf { it > 0 } ?: -1,
            title = summary.title,
            episodeTitle = episodeTitle,
            poster = summary.poster,
            backdrop = summary.backdrop,
            rating = summary.rating,
            quality = summary.quality,
            releaseDate = summary.releaseDate,
            genres = summary.genres,
            status = summary.status,
            languages = summary.languages,
            views = summary.views,
            subtitleKey = summary.subtitleKey,
            positionMs = positionMs.coerceAtLeast(0L),
            durationMs = durationMs.coerceAtLeast(0L),
            updatedAtMs = updatedAtMs,
        )
    }
}

enum class DownloadStatus { QUEUED, DOWNLOADING, PAUSED, COMPLETED, FAILED, REMOVING }

@Entity(
    tableName = "downloads",
    primaryKeys = ["type", "contentId", "season", "episode"],
)
data class DownloadEntity(
    val contentId: String,
    val type: String,
    /** -1 for movies / unknown. */
    val season: Int = -1,
    /** -1 for movies / unknown. */
    val episode: Int = -1,
    val title: String,
    val episodeTitle: String = "",
    val poster: String = "",
    val backdrop: String = "",
    val rating: Double = 0.0,
    val quality: String = "",
    val releaseDate: String = "",
    val genres: List<String> = emptyList(),
    val status: String = "",
    val languages: List<String> = emptyList(),
    val views: Long = 0,
    val subtitleKey: String = "",
    /** Source playlist/file URL the download was enqueued from. */
    val sourceUrl: String = "",
    /** Local file path once downloaded ("" while only queued/streaming). */
    val localPath: String = "",
    val qualityLabel: String = "",
    val downloadStatus: String = DownloadStatus.QUEUED.name,
    val percent: Float = 0f,
    val bytesDownloaded: Long = 0,
    val contentLength: Long = -1,
    val updatedAtMs: Long = System.currentTimeMillis(),
) {
    val statusEnum: DownloadStatus
        get() = runCatching { DownloadStatus.valueOf(downloadStatus) }
            .getOrDefault(DownloadStatus.QUEUED)

    fun toSummary(): ContentSummary = summaryFromSnapshot(
        title, contentId, type, poster, backdrop, rating, quality,
        releaseDate, genres, status, languages, views, subtitleKey,
    )

    companion object {
        fun from(
            summary: ContentSummary,
            season: Int?,
            episode: Int?,
            episodeTitle: String = "",
            sourceUrl: String = "",
            localPath: String = "",
            qualityLabel: String = "",
            downloadStatus: DownloadStatus = DownloadStatus.QUEUED,
            percent: Float = 0f,
            bytesDownloaded: Long = 0,
            contentLength: Long = -1,
            updatedAtMs: Long = System.currentTimeMillis(),
        ) = DownloadEntity(
            contentId = summary.id,
            type = summary.type,
            season = season?.takeIf { it > 0 } ?: -1,
            episode = episode?.takeIf { it > 0 } ?: -1,
            title = summary.title,
            episodeTitle = episodeTitle,
            poster = summary.poster,
            backdrop = summary.backdrop,
            rating = summary.rating,
            quality = summary.quality,
            releaseDate = summary.releaseDate,
            genres = summary.genres,
            status = summary.status,
            languages = summary.languages,
            views = summary.views,
            subtitleKey = summary.subtitleKey,
            sourceUrl = sourceUrl,
            localPath = localPath,
            qualityLabel = qualityLabel,
            downloadStatus = downloadStatus.name,
            percent = percent.coerceIn(0f, 100f),
            bytesDownloaded = bytesDownloaded.coerceAtLeast(0L),
            contentLength = contentLength,
            updatedAtMs = updatedAtMs,
        )
    }
}
