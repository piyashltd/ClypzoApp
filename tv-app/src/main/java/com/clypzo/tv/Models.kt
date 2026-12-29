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
) {
    /** Permanent slug when present, otherwise the rotating token. */
    val id: String get() = slug?.takeIf { it.isNotBlank() } ?: token.orEmpty()
    val year: String get() = releaseDate.take(4).filter { it.isDigit() }
}

data class Episode(
    val season: Int,
    val number: Int,
    val title: String,
    val duration: String,
    val m3u8Url: String,
    val isNew: Boolean,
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
    val trailerUrl: String = "",
    /** Admin-bound subtitles.json key from the detail payload ("" = unbound). */
    val subtitleKey: String = "",
    val episodes: List<Episode>,
    val related: List<ContentSummary>,
) {
    val isMovie: Boolean get() = summary.type == "movies"
    val seasons: List<Int> get() = episodes.map { it.season }.distinct().sorted()
    fun episodesOf(season: Int): List<Episode> =
        episodes.filter { it.season == season }.sortedBy { it.number }
    val isOngoing: Boolean get() = summary.status.equals("Ongoing", ignoreCase = true)
    val latestPlayableEpisode: Episode? get() = episodes.filter { it.m3u8Url.isNotBlank() }
        .maxWithOrNull(compareBy({ it.season }, { it.number }))
    val defaultEpisode: Episode? get() = if (isOngoing) latestPlayableEpisode
        else episodes.filter { it.m3u8Url.isNotBlank() }
            .minWithOrNull(compareBy({ it.season }, { it.number }))
}
