package com.clypzo.app.data.model

import com.clypzo.app.data.CastMember
import com.clypzo.app.data.ContentDetail
import com.clypzo.app.data.ContentSummary
import com.clypzo.app.data.Episode
import com.google.gson.annotations.SerializedName

/**
 * Wire DTOs for the existing guest Clypzo API (see
 * [com.clypzo.app.data.ApiClient] for the canonical shapes) plus mappers
 * onto the app's existing domain models in `data/Models.kt`, so Retrofit
 * and the current OkHttp client feed the exact same UI models.
 * No auth DTOs: the API is used without login.
 */

enum class MediaType(val apiValue: String) {
    MOVIES("movies"),
    SERIES("series"),
    ANIME("anime"),
    DRAMA("drama"),
    ;

    companion object {
        fun fromApi(value: String?): MediaType =
            entries.firstOrNull { it.apiValue == value?.lowercase() } ?: MOVIES
    }
}

data class ContentsResponseDto(
    @SerializedName("success") val success: Boolean = false,
    @SerializedName("data") val data: List<ContentDto>? = null,
    @SerializedName("pagination") val pagination: PaginationDto? = null,
    @SerializedName("message") val message: String? = null,
)

data class DetailResponseDto(
    @SerializedName("success") val success: Boolean = false,
    @SerializedName("data") val data: ContentDto? = null,
    @SerializedName("related") val related: List<ContentDto>? = null,
    @SerializedName("message") val message: String? = null,
)

data class SuggestResponseDto(
    @SerializedName("success") val success: Boolean = false,
    @SerializedName("data") val data: List<ContentDto>? = null,
    @SerializedName("didYouMean") val didYouMean: String? = null,
    @SerializedName("message") val message: String? = null,
)

data class TrendingResponseDto(
    @SerializedName("success") val success: Boolean = false,
    @SerializedName("popular") val popular: List<ContentDto>? = null,
    @SerializedName("recent") val recent: List<ContentDto>? = null,
    @SerializedName("message") val message: String? = null,
)

data class PaginationDto(
    @SerializedName("page") val page: Int = 1,
    @SerializedName("limit") val limit: Int = 0,
    @SerializedName("total") val total: Long = 0,
    @SerializedName("totalPages") val totalPages: Int = 0,
)

data class EpisodeDto(
    @SerializedName("season") val season: Int? = null,
    @SerializedName("episode_number") val episodeNumber: Int? = null,
    @SerializedName("title") val title: String? = null,
    @SerializedName("duration") val duration: String? = null,
    @SerializedName("duration_minutes") val durationMinutes: Double? = null,
    @SerializedName("runtime_minutes") val runtimeMinutes: Double? = null,
    @SerializedName("runtime") val runtime: Double? = null,
    @SerializedName("m3u8_url") val m3u8Url: String? = null,
    @SerializedName("embed_url") val embedUrl: String? = null,
    @SerializedName("embedUrl") val embedUrlCamel: String? = null,
    @SerializedName("is_new") val isNew: Boolean? = null,
) {
    fun toEpisode(): Episode? {
        val number = episodeNumber ?: return null
        if (number <= 0) return null
        val minutes = listOf(durationMinutes, runtimeMinutes, runtime)
            .firstOrNull { it != null && it > 0 && it <= 24 * 60 }
        val durationText = duration?.takeIf { it.isNotBlank() }
            ?: minutes?.let { if (it % 1.0 == 0.0) "${it.toInt()}m" else "${it}m" }
            ?: ""
        return Episode(
            season = (season ?: 1).coerceAtLeast(1),
            number = number,
            title = title.orEmpty(),
            duration = durationText,
            m3u8Url = m3u8Url.orEmpty(),
            embedUrl = embedUrl?.takeIf { it.isNotBlank() } ?: embedUrlCamel.orEmpty(),
            isNew = isNew ?: false,
        )
    }
}

data class CastDto(
    @SerializedName("name") val name: String? = null,
    @SerializedName("character") val character: String? = null,
    @SerializedName("avatar") val avatar: String? = null,
) {
    fun toCastMember(): CastMember? =
        name?.takeIf { it.isNotBlank() }?.let {
            CastMember(it, character.orEmpty(), avatar.orEmpty())
        }
}

/** One catalog item; list payloads simply leave the detail fields empty. */
data class ContentDto(
    @SerializedName("title") val title: String? = null,
    @SerializedName("slug") val slug: String? = null,
    @SerializedName("token") val token: String? = null,
    @SerializedName("type") val type: String? = null,
    @SerializedName("poster") val poster: String? = null,
    @SerializedName("backdrop") val backdrop: String? = null,
    @SerializedName("rating") val rating: Double? = null,
    @SerializedName("quality") val quality: String? = null,
    @SerializedName("release_date") val releaseDate: String? = null,
    @SerializedName("genres") val genres: List<String>? = null,
    @SerializedName("status") val status: String? = null,
    @SerializedName("languages") val languages: List<String>? = null,
    @SerializedName("views") val views: Long? = null,
    @SerializedName("subtitle_key") val subtitleKey: String? = null,
    @SerializedName("subtitleKey") val subtitleKeyCamel: String? = null,
    @SerializedName("storyline") val storyline: String? = null,
    @SerializedName("overview") val overview: String? = null,
    @SerializedName("description") val description: String? = null,
    @SerializedName("country") val country: String? = null,
    @SerializedName("subtitles") val subtitles: List<String>? = null,
    @SerializedName("screenshots") val screenshots: List<String>? = null,
    @SerializedName("cast") val cast: List<CastDto>? = null,
    @SerializedName("movie_m3u8_url") val movieM3u8Url: String? = null,
    @SerializedName("movie_embed_url") val movieEmbedUrl: String? = null,
    @SerializedName("embed_url") val embedUrl: String? = null,
    @SerializedName("movieEmbedUrl") val movieEmbedUrlCamel: String? = null,
    @SerializedName("episodes") val episodes: List<EpisodeDto>? = null,
) {
    private fun clean(value: String?): String =
        value?.takeIf { it != "null" }.orEmpty()

    private fun cleanList(values: List<String>?): List<String> =
        values.orEmpty().filter { it.isNotBlank() && it != "null" }

    private val resolvedSubtitleKey: String
        get() = clean(subtitleKey).ifBlank { clean(subtitleKeyCamel) }.trim()

    fun toSummary(): ContentSummary = ContentSummary(
        title = clean(title),
        slug = clean(slug).takeIf { it.isNotBlank() },
        token = clean(token).takeIf { it.isNotBlank() },
        type = clean(type).ifBlank { MediaType.MOVIES.apiValue },
        poster = clean(poster),
        backdrop = clean(backdrop).ifBlank { cleanList(screenshots).firstOrNull().orEmpty() },
        rating = rating ?: 0.0,
        quality = clean(quality),
        releaseDate = clean(releaseDate),
        genres = cleanList(genres),
        status = clean(status),
        languages = cleanList(languages),
        views = views ?: 0L,
        subtitleKey = resolvedSubtitleKey,
    )

    fun toDetail(related: List<ContentSummary> = emptyList()): ContentDetail =
        ContentDetail(
            summary = toSummary(),
            storyline = clean(storyline).ifBlank { clean(overview) }
                .ifBlank { clean(description) },
            country = clean(country),
            subtitles = cleanList(subtitles),
            screenshots = cleanList(screenshots),
            cast = cast.orEmpty().mapNotNull { it.toCastMember() },
            movieM3u8Url = clean(movieM3u8Url),
            movieEmbedUrl = clean(movieEmbedUrl).ifBlank { clean(embedUrl) }
                .ifBlank { clean(movieEmbedUrlCamel) },
            subtitleKey = resolvedSubtitleKey,
            episodes = episodes.orEmpty().mapNotNull { it.toEpisode() },
            related = related,
        )
}

/** DTO list -> UI summaries, dropping blank/unaddressable rows like ApiClient. */
fun List<ContentDto>?.toSummaries(): List<ContentSummary> =
    orEmpty().map { it.toSummary() }
        .filter { it.title.isNotBlank() && it.id.isNotBlank() }
