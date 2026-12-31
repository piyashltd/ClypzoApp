package com.clypzo.tv

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * JSON-configurable browse layout for NetCut TV.
 *
 * The owner edits `tv-sections.json` in the GitHub repo (main branch)
 * and the app picks it up on next launch -- no app update needed:
 *  - `tabs.<type>[]`  sections for the Drama / Series / Movies / Anime
 *    tabs: `id`, `title`, `tags` (catalog tag ids, ANY match),
 *    `filter` (special server filter, e.g. `bangla-dubbed` = ONLY the
 *    `bangla-dub`/`bangla-dubbed` tags, `bangla-movies` = Bangla-audio
 *    movies), `order` (lower first), `enabled`.
 *  - `homeRows[]`     Home rows in order: `kind` is `continue`
 *    (Continue Watching), `ott` (Browse by OTT), `type` (latest of
 *    `type`), `tag`/`filter` (latest matching `tags`/`filter`) or
 *    `latest`/`trending`; plus `title`, `order`, `enabled`, `limit`.
 *  - `ott[]`          Browse-by-OTT platforms: `name`, `tag` or
 *    `tags`, `logo` (image URL, blank = name tile), `order`, `enabled`.
 *
 * Fallback chain: last good remote copy (SharedPreferences cache) ->
 * bundled `assets/tv-sections.json` -> [TvConfigDefaults] in code.
 * A tab/row/platform list that is missing or empty in the remote file
 * falls back to the bundled defaults for that part only, so a partial
 * edit can never blank the app.
 */
data class SectionConfig(
    val id: String,
    val title: String,
    val tags: List<String> = emptyList(),
    val filter: String = "",
    val order: Int = 0,
    val enabled: Boolean = true,
) {
    /** Cache identity: editing tags/filter in JSON refetches this section. */
    fun cacheKey(type: String?): String =
        "${type.orEmpty()}|$id|${tags.joinToString(",")}|$filter"
}

data class HomeRowConfig(
    val id: String,
    val title: String,
    val kind: String, // continue | ott | type | tag | filter | latest | trending
    val type: String = "",
    val tags: List<String> = emptyList(),
    val filter: String = "",
    val order: Int = 0,
    val enabled: Boolean = true,
    val limit: Int = 20,
) {
    val isDataRow: Boolean get() = kind !in listOf("continue", "ott")
    fun asSection(): SectionConfig = SectionConfig(id, title, tags, filter, order, enabled)
}

data class OttConfig(
    val name: String,
    val tags: List<String>,
    val logo: String = "",
    val order: Int = 0,
    val enabled: Boolean = true,
) {
    fun asSection(): SectionConfig =
        SectionConfig(id = "ott-" + name.lowercase().replace(Regex("[^a-z0-9]+"), "-"), title = name, tags = tags)
}

data class AdConfig(
    val enabled: Boolean = false,
    val directLink: String = "",
    val delaySeconds: Int = 5,
    val cooldownSeconds: Long = 0L,
)

data class TvConfig(
    val tabs: Map<String, List<SectionConfig>>,
    val homeRows: List<HomeRowConfig>,
    val ott: List<OttConfig>,
    val ads: AdConfig = AdConfig(),
) {
    fun sectionsFor(type: String): List<SectionConfig> {
        val raw = tabs[type]
        // Fall back to defaults only when the tab is absent/empty in
        // the config. A tab whose sections are all enabled:false is
        // the owner disabling it -- defaults must not resurrect.
        if (raw.isNullOrEmpty()) {
            return TvConfigDefaults.config.tabs[type].orEmpty().filter { it.enabled }
        }
        return raw.filter { it.enabled }
    }

    val enabledHomeRows: List<HomeRowConfig> get() = homeRows.filter { it.enabled }
    val enabledOtt: List<OttConfig> get() = ott.filter { it.enabled }

    /** Changes when the owner edits the JSON; Home refetches only then. */
    val signature: String get() = buildString {
        tabs.toSortedMap().forEach { (type, sections) ->
            append(type).append(':')
            sections.forEach { append(it.cacheKey(type)).append(it.title).append(it.order).append(it.enabled).append(';') }
        }
        homeRows.forEach { append(it.id).append(it.title).append(it.order).append(it.kind).append(it.type).append(it.tags).append(it.filter).append(it.enabled).append(it.limit).append(';') }
        ott.forEach { append(it.name).append(it.order).append(it.tags).append(it.logo).append(it.enabled).append(';') }
    }
}

/** In-code mirror of the bundled JSON, used if even the asset fails. */
object TvConfigDefaults {
    private fun section(id: String, title: String, order: Int, tags: List<String> = emptyList(), filter: String = "") =
        SectionConfig(id, title, tags, filter, order)

    val config: TvConfig = TvConfig(
        tabs = mapOf(
            "drama" to listOf(
                section("all", "All", 1),
                section("korean-drama", "Korean Drama", 2, listOf("k-drama")),
                section("chinese-drama", "Chinese Drama", 3, listOf("c-drama")),
                section("japanese-drama", "Japanese Drama", 4, listOf("j-drama", "japanese-drama")),
                section("turkish-drama", "Turkish Drama", 5, listOf("turkish")),
                section("bengali-drama", "Bengali Drama", 6, listOf("bangla")),
                section("hindi-dubbed", "Hindi Dubbed", 7, listOf("hindi-dubbed")),
                section("bangla-dubbed", "Bangla Dubbed", 8, filter = "bangla-dubbed"),
            ),
            "series" to listOf(
                section("all", "All", 1),
                section("south-indian", "South Indian Series", 2, listOf("south-indian")),
                section("netflix", "Netflix Originals", 3, listOf("netflix")),
                section("hindi-dubbed", "Hindi Dubbed", 4, listOf("hindi-dubbed")),
                section("bangla", "Bangla Series & Natok", 5, listOf("bangla")),
                section("bangla-dubbed", "Bangla Dubbed", 6, filter = "bangla-dubbed"),
                section("ongoing", "Ongoing Series", 7, listOf("ongoing")),
            ),
            "movies" to listOf(
                section("all", "All", 1),
                section("bengali-movies", "Bengali Movies", 2, filter = "bangla-movies"),
                section("bangla-dubbed", "Bangla Dubbed", 3, filter = "bangla-dubbed"),
                section("bollywood", "Bollywood", 4, listOf("bollywood")),
                section("south-indian", "South Indian", 5, listOf("south-indian")),
                section("hollywood", "Hollywood", 6, listOf("hollywood")),
                section("hindi-dubbed", "Hindi Dubbed", 7, listOf("hindi-dubbed")),
                section("dual-audio", "Dual Audio", 8, listOf("dual-audio")),
            ),
            "anime" to listOf(
                section("all", "All", 1),
                section("hindi-dubbed", "Hindi Dubbed Anime", 2, listOf("hindi-dubbed")),
                section("bangla-dubbed", "Bangla Dubbed", 3, filter = "bangla-dubbed"),
                section("sub", "Subbed Anime", 4, listOf("sub")),
                section("ongoing", "Ongoing Anime", 5, listOf("ongoing")),
                section("action", "Action & Shonen", 6, listOf("action")),
            ),
        ),
        homeRows = listOf(
            HomeRowConfig("continue-watching", "Continue Watching", "continue", order = 1),
            HomeRowConfig("browse-by-ott", "Browse by OTT", "ott", order = 2),
            HomeRowConfig("latest-movies", "Latest Movies", "type", type = "movies", order = 3),
            HomeRowConfig("latest-drama", "Latest Drama", "type", type = "drama", order = 4),
            HomeRowConfig("latest-series", "Latest Series", "type", type = "series", order = 5),
            HomeRowConfig("latest-anime", "Latest Anime", "type", type = "anime", order = 6),
            HomeRowConfig("bangla-dubbed", "Bangla Dubbed", "filter", filter = "bangla-dubbed", order = 7),
        ),
        ott = listOf(
            OttConfig("Netflix", listOf("netflix"), order = 1),
            OttConfig("Prime Video", listOf("prime-video", "amazon-prime", "prime"), order = 2),
            OttConfig("Hoichoi", listOf("hoichoi"), order = 3),
            OttConfig("Chorki", listOf("chorki"), order = 4),
            OttConfig("Bongo", listOf("bongo"), order = 5),
            OttConfig("Disney+ Hotstar", listOf("hotstar", "disney-hotstar"), order = 6),
            OttConfig("Zee5", listOf("zee5"), order = 7),
            OttConfig("SonyLIV", listOf("sonyliv", "sony-liv"), order = 8),
            OttConfig("Hulu", listOf("hulu"), order = 9),
            OttConfig("Max", listOf("hbo-max", "max"), order = 10),
            OttConfig("Apple TV+", listOf("apple-tv", "apple-tv-plus"), order = 11),
            OttConfig("Crunchyroll", listOf("crunchyroll"), order = 12),
        ),
    )
}

object TvConfigLoader {
    /** Same repo/branch convention as [UpdateChecker]'s tv-update.json. */
    const val REMOTE_URL =
        "https://raw.githubusercontent.com/piyashltd/ClypzoApp/main/tv-sections.json"
    private const val ASSET_NAME = "tv-sections.json"
    private const val PREFS = "clypzo_tv_config"
    private const val KEY_JSON = "sections_json"

    private val http = TvTrust.builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .callTimeout(30, TimeUnit.SECONDS)
        .build()

    /** Cached remote copy if present, else the bundled asset/defaults. */
    fun initial(context: Context): TvConfig {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val cached = prefs.all[KEY_JSON] as? String
        if (cached == null && prefs.contains(KEY_JSON)) {
            prefs.edit().remove(KEY_JSON).apply()
        }
        if (!cached.isNullOrBlank()) parse(cached)?.let { return it }
        return bundled(context)
    }

    fun bundled(context: Context): TvConfig {
        val text = runCatching {
            context.assets.open(ASSET_NAME).bufferedReader().use { it.readText() }
        }.getOrNull()
        return text?.let { parse(it) } ?: TvConfigDefaults.config
    }

    /**
     * Fetch the remote JSON; on success cache it and return the config.
     * Returns null on any failure (caller keeps the current config).
     */
    suspend fun fetchRemote(context: Context): TvConfig? = withContext(Dispatchers.IO) {
        runCatching {
            val request = Request.Builder()
                .url("$REMOTE_URL?t=${System.currentTimeMillis()}")
                .header("Accept", "application/json")
                .header("User-Agent", "NetCutTV/${TvVersion.NAME}")
                .build()
            http.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@runCatching null
                val body = response.body?.string().orEmpty()
                val parsed = parse(body) ?: return@runCatching null
                context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                    .edit().putString(KEY_JSON, body).apply()
                parsed
            }
        }.getOrNull()
    }

    /**
     * Tolerant parse: unknown fields ignored, `tag` may be a string or
     * `tags` an array, `title`/`label` and `logo`/`logoUrl`/`image`
     * aliases accepted. Null only when the text is not a JSON object
     * with at least one recognised part.
     */
    fun parse(text: String): TvConfig? {
        val root = runCatching { JSONObject(text) }.getOrNull() ?: return null
        val defaults = TvConfigDefaults.config

        val tabsJson = root.optJSONObject("tabs") ?: root.optJSONObject("sections")
        val tabs = defaults.tabs.keys.associateWith { type ->
            val parsed = tabsJson?.optJSONArray(type)?.let { parseSections(it) }.orEmpty()
            parsed.ifEmpty { defaults.tabs[type].orEmpty() }
        }

        val homeJson = root.optJSONArray("homeRows") ?: root.optJSONArray("home_rows")
        val homeRows = homeJson?.let { parseHomeRows(it) }.orEmpty()
            .ifEmpty { defaults.homeRows }

        val ottJson = root.optJSONArray("ott") ?: root.optJSONArray("platforms")
        val ott = ottJson?.let { parseOtt(it) }.orEmpty().ifEmpty { defaults.ott }

        val adsJson = root.optJSONObject("ads")
        val ads = adsJson?.let { parseAds(it) } ?: defaults.ads

        if (tabsJson == null && homeJson == null && ottJson == null && adsJson == null) return null
        return TvConfig(tabs, homeRows, ott, ads)
    }

    private fun parseAds(o: JSONObject): AdConfig {
        val link = o.str("directLink")
            .ifBlank { o.str("direct_link") }
            .ifBlank { o.str("url") }
            .ifBlank { o.str("link") }
        return AdConfig(
            enabled = o.optBoolean("enabled", false),
            directLink = link,
            delaySeconds = o.optInt("delaySeconds", o.optInt("delay_seconds", 5)).coerceIn(1, 30),
            cooldownSeconds = o.optLong("cooldownSeconds", o.optLong("cooldown_seconds", 0L)).coerceAtLeast(0L),
        )
    }

    private fun parseSections(arr: JSONArray): List<SectionConfig> =
        (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val title = o.str("title").ifBlank { o.str("label") }
            if (title.isBlank()) return@mapNotNull null
            SectionConfig(
                id = o.str("id").ifBlank { slug(title) },
                title = title,
                tags = o.tagList(),
                filter = o.str("filter"),
                order = o.optInt("order", i),
                enabled = o.optBoolean("enabled", true),
            )
        }.distinctBy { it.id }.sortedBy { it.order }

    private fun parseHomeRows(arr: JSONArray): List<HomeRowConfig> =
        (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val title = o.str("title").ifBlank { o.str("label") }
            if (title.isBlank()) return@mapNotNull null
            val tags = o.tagList()
            val filter = o.str("filter")
            val type = o.str("type")
            val kind = o.str("kind").ifBlank {
                when {
                    filter.isNotBlank() -> "filter"
                    tags.isNotEmpty() -> "tag"
                    type.isNotBlank() -> "type"
                    else -> "latest"
                }
            }.lowercase()
            HomeRowConfig(
                id = o.str("id").ifBlank { slug(title) },
                title = title,
                kind = kind,
                type = type,
                tags = tags,
                filter = filter,
                order = o.optInt("order", i),
                enabled = o.optBoolean("enabled", true),
                limit = o.optInt("limit", 20).coerceIn(1, 60),
            )
        }.distinctBy { it.id }.sortedBy { it.order }

    private fun parseOtt(arr: JSONArray): List<OttConfig> =
        (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val name = o.str("name").ifBlank { o.str("title") }
            if (name.isBlank()) return@mapNotNull null
            OttConfig(
                name = name,
                tags = o.tagList().ifEmpty { listOf(slug(name)) },
                logo = o.str("logo").ifBlank { o.str("logoUrl") }.ifBlank { o.str("image") },
                order = o.optInt("order", i),
                enabled = o.optBoolean("enabled", true),
            )
        }.distinctBy { it.name.lowercase() }.sortedBy { it.order }

    private fun slug(value: String): String =
        value.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-')

    private fun JSONObject.str(key: String): String =
        optString(key).takeIf { it != "null" }?.trim().orEmpty()

    private fun JSONObject.tagList(): List<String> {
        val fromArray = optJSONArray("tags")?.let { arr ->
            (0 until arr.length()).mapNotNull {
                arr.optString(it).trim().takeIf { tag -> tag.isNotBlank() && tag != "null" }
            }
        }.orEmpty()
        val single = str("tag")
        return (fromArray + listOf(single)).filter { it.isNotBlank() }.distinct()
    }
}
