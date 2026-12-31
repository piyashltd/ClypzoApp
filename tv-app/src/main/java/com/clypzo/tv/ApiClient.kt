package com.clypzo.tv

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.URI
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * [runCatching] that never swallows cancellation: a cancelled browse
 * fetch must stop, not turn into an empty row / error state. Every
 * browse screen uses this instead of plain `runCatching`.
 */
internal suspend fun <T> catching(block: suspend () -> T): Result<T> =
    try {
        Result.success(block())
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }

/**
 * Guest (no-auth) client for the existing Clypzo API.
 * Base + shapes mirror the web frontend (`frontend/src/config/api.js`,
 * `backend/routes/publicRoutes.js`):
 *  - GET /api/v1/contents?type=&page=&limit=&q=      -> { success, data[], pagination }
 *    Dedicated filters via `filter=` (combined with `type=` when given):
 *      filter=bangla-dubbed -> ONLY titles tagged `bangla-dub` or
 *        `bangla-dubbed` (a Bangla audio/language track alone does NOT
 *        qualify; the plain `tag=` param matches a single tag, so it
 *        cannot cover both spellings).
 *      filter=bangla-movies -> movies with Bangla (BN) audio/language.
 *  - GET /api/v1/contents/:type/:slugOrToken        -> { success, data, related[] }
 *  - GET /api/v1/search/suggest?q=&limit=           -> { success, data[], didYouMean }
 *  - GET /api/v1/search/trending?limit=             -> { success, popular[], recent[] }
 */
object ApiClient {

    const val DEFAULT_BASE_URL = "https://api-backend1.up.railway.app"

    @Volatile
    var baseUrl: String = DEFAULT_BASE_URL
        set(value) {
            field = value.trim().trimEnd('/').ifBlank { DEFAULT_BASE_URL }
        }

    val BASE_URL: String get() = baseUrl

    private val http: OkHttpClient = TvTrust.builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .callTimeout(45, TimeUnit.SECONDS)
        .build()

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
        val params = mutableListOf("page=$page", "limit=$limit")
        if (!type.isNullOrBlank()) params += "type=${enc(type)}"
        if (!query.isNullOrBlank()) params += "q=${enc(query)}"
        if (!tag.isNullOrBlank()) params += "tag=${enc(tag)}"
        if (!filter.isNullOrBlank()) params += "filter=${enc(filter)}"
        if (!status.isNullOrBlank()) params += "status=${enc(status)}"
        if (!language.isNullOrBlank()) params += "language=${enc(language)}"
        val json = getJson("/api/v1/contents?${params.joinToString("&")}")
        return json.optJSONArray("data").toSummaries()
    }

    /** One page plus the RAW item count (before blank filtering). */
    private suspend fun contentsPage(
        type: String?, page: Int, limit: Int, tag: String?, filter: String?,
    ): Pair<List<ContentSummary>, Int> {
        val params = mutableListOf("page=$page", "limit=$limit")
        if (!type.isNullOrBlank()) params += "type=${enc(type)}"
        if (!tag.isNullOrBlank()) params += "tag=${enc(tag)}"
        if (!filter.isNullOrBlank()) params += "filter=${enc(filter)}"
        val json = getJson("/api/v1/contents?${params.joinToString("&")}")
        val data = json.optJSONArray("data")
        return data.toSummaries() to (data?.length() ?: 0)
    }

    /** Fetch every page for one section so TV filters can work locally. */
    suspend fun allContents(
        type: String? = null,
        filter: String? = null,
        tag: String? = null,
    ): List<ContentSummary> {
        val all = mutableListOf<ContentSummary>()
        var page = 1
        while (page <= 20) {
            val (batch, rawCount) = contentsPage(type, page, 100, tag, filter)
            all += batch
            // Terminate on the RAW page size: one blank item in a
            // full page used to stop pagination early.
            if (rawCount < 100) break
            page++
        }
        return all.distinctBy { it.type + ":" + it.id }
    }

    /**
     * Every title for one JSON-configured section: a dedicated server
     * `filter=` wins; otherwise titles matching ANY of `tags` (one
     * `tag=` request per tag, merged); no tags/filter = whole type.
     */
    suspend fun sectionContents(
        type: String?,
        tags: List<String>,
        filter: String,
    ): List<ContentSummary> {
        val items = when {
            filter.isNotBlank() -> allContents(type = type, filter = filter)
            tags.isEmpty() -> allContents(type = type)
            tags.size == 1 -> allContents(type = type, tag = tags.first())
            // One request per tag, all in parallel; one failing tag
            // yields nothing for that tag, cancellation still stops all.
            else -> coroutineScope {
                tags.map { tag ->
                    async {
                        catching { allContents(type = type, tag = tag) }
                            .getOrDefault(emptyList())
                    }
                }.awaitAll().interleave()
            }.distinctBy { it.type + ":" + it.id }
        }
        return enforceBanglaDubbedRule(filter, items)
    }

    /** Round-robin merge so no single tag fills a row/section. */
    private fun List<List<ContentSummary>>.interleave(): List<ContentSummary> {
        val out = mutableListOf<ContentSummary>()
        var index = 0
        while (true) {
            var added = false
            for (list in this) {
                list.getOrNull(index)?.let { out += it; added = true }
            }
            if (!added) break
            index++
        }
        return out
    }

    /** First [limit] titles for one Home row (same matching as sections). */
    suspend fun rowContents(
        type: String?,
        tags: List<String>,
        filter: String,
        limit: Int,
    ): List<ContentSummary> {
        val items = when {
            filter.isNotBlank() -> contents(type = type, filter = filter, limit = limit)
            tags.isEmpty() -> contents(type = type, limit = limit)
            tags.size == 1 -> contents(type = type, tag = tags.first(), limit = limit)
            else -> coroutineScope {
                tags.map { tag ->
                    async {
                        catching { contents(type = type, tag = tag, limit = limit) }
                            .getOrDefault(emptyList())
                    }
                }.awaitAll().interleave()
            }.distinctBy { it.type + ":" + it.id }.take(limit)
        }
        return enforceBanglaDubbedRule(filter, items)
    }

    /**
     * Bangla Dubbed means ONLY the `bangla-dub`/`bangla-dubbed` tags --
     * a Bangla audio track alone never qualifies. The server
     * `filter=bangla-dubbed` already applies this; when the payload
     * carries tags we re-check locally so the rule holds even if the
     * server filter ever loosens. If no item carries a matching tag
     * (tags absent from the payload) the server result is kept as-is
     * instead of blanking the section.
     */
    private fun enforceBanglaDubbedRule(
        filter: String,
        items: List<ContentSummary>,
    ): List<ContentSummary> {
        if (!filter.equals("bangla-dubbed", ignoreCase = true)) return items
        val tagged = items.filter { item ->
            item.tags.any {
                it.equals("bangla-dub", true) || it.equals("bangla-dubbed", true)
            }
        }
        return tagged.ifEmpty { items }
    }

    suspend fun trending(limit: Int = 12): Pair<List<ContentSummary>, List<ContentSummary>> {
        val json = getJson("/api/v1/search/trending?limit=$limit")
        return json.optJSONArray("popular").toSummaries() to
            json.optJSONArray("recent").toSummaries()
    }

    suspend fun suggest(query: String, limit: Int = 12): List<ContentSummary> {
        if (query.isBlank()) return emptyList()
        val json = getJson("/api/v1/search/suggest?q=${enc(query)}&limit=$limit")
        return json.optJSONArray("data").toSummaries()
    }

    suspend fun detail(type: String, id: String): ContentDetail {
        val json = getJson("/api/v1/contents/${enc(type)}/${enc(id)}")
        val data = json.optJSONObject("data")
            ?: throw IOException(json.optString("message", "Title not found"))
        // subtitle_key normally rides inside `data` (it is a Content
        // field); accept it at the envelope level too, just in case.
        val envelopeKey = json.str("subtitle_key").ifBlank { json.str("subtitleKey") }
        return parseDetail(data, json.optJSONArray("related").toSummaries(), envelopeKey)
    }

    // ---- episode duration probing (m3u8 EXTINF) ----

    /** Probed playlist lengths by stream URL, for the whole session. */
    private val durationCache = ConcurrentHashMap<String, String>()

    fun cachedDuration(url: String): String? = durationCache[url]

    /**
     * Length of one HLS stream as "1h 5m", or null when it cannot be
     * measured. Used for episode cards whose API `duration` is blank:
     * fetch the playlist, follow a master playlist to its first variant,
     * and sum the `#EXTINF` segment durations. Successes are cached by
     * URL; the caller caps how many probes run at once.
     */
    suspend fun probeDuration(url: String): String? {
        if (url.isBlank()) return null
        durationCache[url]?.let { return it }
        val seconds = catching { playlistSeconds(url, depth = 0) }.getOrNull()
            ?: return null
        val formatted = formatDurationSeconds(seconds)
        if (formatted.isBlank()) return null
        if (durationCache.size > 500) durationCache.clear()
        durationCache[url] = formatted
        return formatted
    }

    private suspend fun playlistSeconds(url: String, depth: Int): Double? {
        val text = fetchText(url) ?: return null
        // A truncated read or a live/event playlist (no ENDLIST)
        // sums to a partial length; never cache that as truth.
        val complete = text.contains("#EXT-X-ENDLIST") ||
            text.contains("#EXT-X-STREAM-INF")
        var total = 0.0
        var segments = 0
        var variant: String? = null
        var expectVariantUri = false
        for (rawLine in text.lineSequence()) {
            val line = rawLine.trim()
            when {
                line.startsWith("#EXTINF:") -> {
                    val value = line.removePrefix("#EXTINF:")
                        .substringBefore(',').trim().toDoubleOrNull()
                    if (value != null && value > 0) { total += value; segments++ }
                }
                line.startsWith("#EXT-X-STREAM-INF") -> expectVariantUri = true
                expectVariantUri && line.isNotEmpty() && !line.startsWith("#") -> {
                    if (variant == null) variant = line
                    expectVariantUri = false
                }
            }
        }
        if (segments > 0) return if (complete) total else null
        // Master playlist: measure the first variant instead.
        val next = variant ?: return null
        if (depth >= 2) return null
        return playlistSeconds(resolveUrl(url, next), depth + 1)
    }

    private fun resolveUrl(base: String, relative: String): String =
        try {
            URI(base).resolve(relative).toString()
        } catch (e: Exception) {
            relative
        }

    private suspend fun fetchText(url: String): String? = withContext(Dispatchers.IO) {
        currentCoroutineContext().ensureActive()
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "NetCutTV/${TvVersion.NAME}")
            .build()
        http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return@use null
            // Playlists are small; cap the read so a mislabelled stream
            // can never pull a whole segment into memory.
            val body = response.body ?: return@use null
            val out = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            body.byteStream().use { input ->
                while (out.size() < MAX_PLAYLIST_BYTES) {
                    val want = minOf(
                        buffer.size.toLong(), MAX_PLAYLIST_BYTES - out.size(),
                    ).toInt()
                    val read = input.read(buffer, 0, want)
                    if (read < 0) break
                    out.write(buffer, 0, read)
                }
            }
            currentCoroutineContext().ensureActive()
            out.toString("UTF-8")
        }
    }

    private const val MAX_PLAYLIST_BYTES = 2_000_000L

    // ---- parsing helpers (org.json, tolerant of missing fields) ----

    private fun enc(value: String): String =
        URLEncoder.encode(value, "UTF-8").replace("+", "%20")

    private suspend fun getJson(path: String): JSONObject = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url(BASE_URL + path)
            .header("Accept", "application/json")
            .header("User-Agent", "NetCutTV/${TvVersion.NAME}")
            .build()
        currentCoroutineContext().ensureActive()
        http.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            currentCoroutineContext().ensureActive()
            val json = runCatching { JSONObject(body) }.getOrNull()
            if (!response.isSuccessful || json == null || !json.optBoolean("success", false)) {
                throw IOException(
                    json?.optString("message")?.takeIf { it.isNotBlank() }
                        ?: "Request failed (${response.code})"
                )
            }
            json
        }
    }

    private fun JSONArray?.toSummaries(): List<ContentSummary> {
        if (this == null) return emptyList()
        return (0 until length()).mapNotNull { i -> optJSONObject(i)?.let(::parseSummary) }
            .filter { it.title.isNotBlank() && it.id.isNotBlank() }
    }

    private fun JSONObject.stringList(key: String): List<String> {
        val arr = optJSONArray(key) ?: return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            arr.optString(i).takeIf { it.isNotBlank() && it != "null" }
        }
    }

    private fun JSONObject.str(key: String): String =
        optString(key).takeIf { it != "null" }.orEmpty()

    private fun JSONObject.firstStr(vararg keys: String): String =
        keys.firstNotNullOfOrNull { key -> str(key).trim().takeIf { it.isNotBlank() } }
            .orEmpty()

    /**
     * Episode length as a human string ("1h 5m"), used for the download
     * sheet's per-episode size estimate. The API's `duration` string is
     * the primary source but is often blank; when it is, fall back to a
     * numeric minutes field (`duration_minutes` / `runtime_minutes` /
     * `runtime`, TMDB-style). Still blank when the API carries no
     * length at all -- the episode card then probes the episode's own
     * m3u8 playlist instead (see [probeDuration]).
     */
    private fun JSONObject.episodeDuration(): String = runtimeString()

    /**
     * Content/episode runtime as "1h 5m". Accepts every shape the API
     * and TMDB use: a human `duration`/`runtime` string ("61min",
     * "1h 5m" -- kept as-is), a bare number or numeric string of
     * minutes (`runtime`, `duration_minutes`, `runtime_minutes`,
     * `duration`), and TMDB's `episode_run_time` array. "" when the
     * payload carries no length at all.
     */
    private fun JSONObject.runtimeString(): String {
        for (key in listOf("duration", "runtime")) {
            val text = str(key).trim()
            if (text.isBlank()) continue
            val minutes = text.toDoubleOrNull()
            if (minutes == null) return text // already human, e.g. "61min"
            formatRuntimeMinutes(minutes).takeIf { it.isNotBlank() }?.let { return it }
        }
        val minutes = listOf("duration_minutes", "runtime_minutes", "runtime", "duration")
            .firstNotNullOfOrNull { key ->
                optDouble(key, 0.0).takeIf { it > 0 && it <= 24 * 60 }
            }
            ?: optJSONArray("episode_run_time")?.let { arr ->
                (0 until arr.length()).firstNotNullOfOrNull { i ->
                    arr.optDouble(i, 0.0).takeIf { it > 0 && it <= 24 * 60 }
                }
            }
            ?: return ""
        return formatRuntimeMinutes(minutes)
    }

    private fun parseSummary(obj: JSONObject): ContentSummary = ContentSummary(
        title = obj.str("title"),
        slug = obj.str("slug").takeIf { it.isNotBlank() },
        token = obj.str("token").takeIf { it.isNotBlank() },
        type = obj.str("type").ifBlank { "movies" },
        poster = obj.str("poster"),
        backdrop = obj.str("backdrop").ifBlank { obj.stringList("screenshots").firstOrNull().orEmpty() },
        rating = obj.optDouble("rating", 0.0),
        quality = obj.str("quality"),
        releaseDate = obj.str("release_date"),
        genres = obj.stringList("genres"),
        status = obj.str("status"),
        languages = obj.stringList("languages"),
        views = obj.optLong("views", 0),
        subtitleKey = obj.str("subtitle_key").ifBlank { obj.str("subtitleKey") }.trim(),
        subtitles = obj.stringList("subtitles"),
        tags = obj.stringList("tags"),
        country = obj.str("country"),
        runtime = obj.runtimeString(),
    )

    private fun parseDetail(
        obj: JSONObject,
        related: List<ContentSummary>,
        envelopeSubtitleKey: String = "",
    ): ContentDetail {
        val episodesArr = obj.optJSONArray("episodes")
        val episodes = if (episodesArr == null) emptyList() else
            (0 until episodesArr.length()).mapNotNull { i ->
                val ep = episodesArr.optJSONObject(i) ?: return@mapNotNull null
                Episode(
                    season = ep.optInt("season", 1).coerceAtLeast(1),
                    number = ep.optInt("episode_number", 0),
                    title = ep.str("title"),
                    duration = ep.episodeDuration(),
                    m3u8Url = ep.str("m3u8_url"),
                    isNew = ep.optBoolean("is_new", false),
                    thumbnailUrl = ep.firstStr("thumbnailUrl", "thumbnail_url"),
                    spriteImageUrl = ep.firstStr(
                        "spriteImageUrl", "sprite_image_url", "spriteUrl", "sprite_url",
                    ),
                    spriteVttUrl = ep.firstStr(
                        "spriteVttUrl", "sprite_vtt_url", "spriteVTTUrl", "sprite_vtt",
                    ),
                )
            }.filter { it.number > 0 }
        val castArr = obj.optJSONArray("cast")
        val cast = if (castArr == null) emptyList() else
            (0 until castArr.length()).mapNotNull { i ->
                val member = castArr.optJSONObject(i) ?: return@mapNotNull null
                CastMember(member.str("name"), member.str("character"), member.str("avatar"))
                    .takeIf { it.name.isNotBlank() }
            }
        return ContentDetail(
            summary = parseSummary(obj),
            storyline = obj.str("storyline").ifBlank { obj.str("overview") }
                .ifBlank { obj.str("description") },
            country = obj.str("country"),
            subtitles = obj.stringList("subtitles"),
            screenshots = obj.stringList("screenshots"),
            cast = cast,
            movieM3u8Url = obj.str("movie_m3u8_url"),
            movieThumbnailUrl = obj.firstStr(
                "movie_thumbnail_url", "movieThumbnailUrl", "thumbnail_url", "thumbnailUrl",
            ),
            movieSpriteImageUrl = obj.firstStr(
                "movie_sprite_image_url", "movieSpriteImageUrl",
                "sprite_image_url", "spriteImageUrl", "sprite_url", "spriteUrl",
            ),
            movieSpriteVttUrl = obj.firstStr(
                "movie_sprite_vtt_url", "movieSpriteVttUrl",
                "sprite_vtt_url", "spriteVttUrl", "sprite_vtt",
            ),
            trailerUrl = obj.str("trailer_url").ifBlank { obj.str("trailerUrl") },
            subtitleKey = obj.str("subtitle_key").ifBlank { obj.str("subtitleKey") }
                .ifBlank { envelopeSubtitleKey }.trim(),
            episodes = episodes,
            related = related,
        )
    }
}
