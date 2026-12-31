package com.clypzo.tv

/** One catalog card (list / search / trending payloads). */
data class ContentSummary(
    val title: String,
    val slug: String?,
    val token: String?,
    val type: String, // movies | series | anime | drama
    val poster: String,
    val backdrop: String,
    val rating: Double,
    val quality: String,
    val releaseDate: String,
    val genres: List<String>,
    val status: String,
    val languages: List<String>,
    val views: Long = 0,
    /**
     * Admin-bound subtitles.json key (`subtitle_key` in the API), "" when
     * unbound. When set it wins over the title-derived manifest key.
     */
    val subtitleKey: String = "",
    val subtitles: List<String> = emptyList(),
    val tags: List<String> = emptyList(),
    val country: String = "",
    /**
     * Content runtime as a human string ("1h 5m" / "45m"), parsed from
     * the payload's `runtime` / `duration` / `duration_minutes` fields
     * (see ApiClient). "" when the API carries no length -- episode
     * cards then probe their m3u8 playlist instead.
     */
    val runtime: String = "",
) {
    /** Permanent slug when present, otherwise the rotating token. */
    val id: String get() = slug?.takeIf { it.isNotBlank() } ?: token.orEmpty()
    val year: String get() = releaseDate.take(4).filter { it.isDigit() }
}

/** "1h 5m" / "45m" / "<1m" for a length in minutes; "" when unknown. */
internal fun formatRuntimeMinutes(minutes: Double): String {
    if (minutes <= 0 || minutes > 24 * 60) return ""
    val total = kotlin.math.round(minutes).toInt()
    if (total < 1) return "<1m"
    val hours = total / 60
    val rest = total % 60
    return when {
        hours == 0 -> "${rest}m"
        rest == 0 -> "${hours}h"
        else -> "${hours}h ${rest}m"
    }
}

/** Same, for a probed playlist length in seconds. */
internal fun formatDurationSeconds(seconds: Double): String =
    if (seconds <= 0) "" else formatRuntimeMinutes(seconds / 60.0)

data class Episode(
    val season: Int,
    val number: Int,
    val title: String,
    val duration: String,
    val m3u8Url: String,
    val isNew: Boolean,
    /** Bot/admin episode assets; blank means no image/preview (no fallback). */
    val thumbnailUrl: String = "",
    val spriteImageUrl: String = "",
    val spriteVttUrl: String = "",
)

data class CastMember(val name: String, val character: String, val avatar: String)

/** Full detail payload (`GET /api/v1/contents/:type/:slugOrToken`). */
data class ContentDetail(
    val summary: ContentSummary,
    val storyline: String,
    val country: String,
    val subtitles: List<String>,
    val screenshots: List<String>,
    val cast: List<CastMember>,
    val movieM3u8Url: String,
    val movieThumbnailUrl: String = "",
    val movieSpriteImageUrl: String = "",
    val movieSpriteVttUrl: String = "",
    val trailerUrl: String = "",
    /** Admin-bound subtitles.json key from the detail payload ("" = unbound). */
    val subtitleKey: String = "",
    val episodes: List<Episode>,
    val related: List<ContentSummary>,
) {
    val isMovie: Boolean get() = summary.type == "movies"
    val seasons: List<Int> get() = episodes.map { it.season }.distinct().sorted()
    fun episodesOf(season: Int): List<Episode> =
        // Duplicate season+number rows exist in the catalog; lazy
        // lists key by that identity, so duplicates crash compose.
        episodes.filter { it.season == season }
            .distinctBy { it.number }
            .sortedBy { it.number }
    val isOngoing: Boolean get() = summary.status.equals("Ongoing", ignoreCase = true)
    val latestPlayableEpisode: Episode? get() = episodes.filter { it.m3u8Url.isNotBlank() }
        .maxWithOrNull(compareBy({ it.season }, { it.number }))
    val defaultEpisode: Episode? get() = if (isOngoing) latestPlayableEpisode
        else episodes.filter { it.m3u8Url.isNotBlank() }
            .minWithOrNull(compareBy({ it.season }, { it.number }))
}
