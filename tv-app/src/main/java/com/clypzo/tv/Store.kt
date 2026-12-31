package com.clypzo.tv

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class ProgressItem(
    val type: String, val id: String, val title: String, val poster: String,
    val backdrop: String, val season: Int, val episode: Int,
    val positionMs: Long, val durationMs: Long, val updatedAt: Long,
) {
    val fraction: Float get() = if (durationMs > 0) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
    val label: String get() = if (episode > 0) "S$season E$episode" else "Movie"
}

class Store(context: Context) {
    private val prefs = context.getSharedPreferences("clypzo_tv", Context.MODE_PRIVATE)

    // Parsed-list caches: progress() is read in Home composition and
    // saveProgress fires every second during playback -- re-parsing
    // and rewriting the whole JSON array each time is main-thread
    // work a low-end TV feels. Invalidated on every write.
    private var watchlistCache: List<ContentSummary>? = null
    private var progressCache: List<ProgressItem>? = null
    private var lastSaveKey: String? = null
    private var lastSavePositionMs: Long = 0

    /** Corrupt stored JSON must self-heal, never crash-loop the app. */
    private fun storedArray(key: String): JSONArray {
        // Type-safe read: a wrong-typed value from an older build
        // must never throw ClassCastException during startup.
        val text = prefs.all[key] as? String ?: run {
            if (prefs.contains(key)) prefs.edit().remove(key).apply()
            return JSONArray()
        }
        return runCatching { JSONArray(text) }.getOrElse {
            prefs.edit().remove(key).apply()
            JSONArray()
        }
    }

    private fun bool(key: String, fallback: Boolean): Boolean =
        prefs.all[key] as? Boolean ?: fallback

    private fun text(key: String, fallback: String, options: Set<String>? = null): String {
        val value = prefs.all[key] as? String ?: return fallback
        return if (options == null || value in options) value else fallback
    }

    var autoNext: Boolean
        get() = bool("auto_next", true)
        set(v) = prefs.edit().putBoolean("auto_next", v).apply()
    var lowRam: Boolean
        get() = bool("low_ram", false)
        set(v) = prefs.edit().putBoolean("low_ram", v).apply()
    var accentAmber: Boolean
        get() = bool("accent_amber", true)
        set(v) = prefs.edit().putBoolean("accent_amber", v).apply()
    /** Selected interface & theme preset; survives restarts. */
    var uiPreset: UiPreset
        get() = UiPresets.fromStored(prefs.all["ui_preset"] as? String)
        set(v) = prefs.edit().putString("ui_preset", v.name).apply()
    var defaultQuality: String
        get() = text("default_quality", "Auto", setOf("Auto", "480p", "720p", "1080p"))
        set(v) = prefs.edit().putString("default_quality", v).apply()
    var defaultAudio: String
        get() = text("default_audio", "Auto")
        set(v) = prefs.edit().putString("default_audio", v).apply()
    var defaultSubtitle: String
        get() = text("default_subtitle", "Auto")
        set(v) = prefs.edit().putString("default_subtitle", v).apply()
    var defaultSpeed: Float
        get() = (prefs.all["default_speed"] as? Number)?.toFloat()
            ?.takeIf { it in listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f) } ?: 1f
        set(v) = prefs.edit().putFloat("default_speed", v).apply()
    var aspectMode: String
        get() = text("aspect_mode", "Fit", setOf("Fit", "Fill", "Zoom"))
        set(v) = prefs.edit().putString("aspect_mode", v).apply()
    var subtitleSize: String
        get() = text("subtitle_size", "Medium", setOf("Small", "Medium", "Large", "Extra Large"))
        set(v) = prefs.edit().putString("subtitle_size", v).apply()
    var subtitlePosition: String
        get() = text("subtitle_position", "Bottom", setOf("Bottom", "Raised", "Center", "Top"))
        set(v) = prefs.edit().putString("subtitle_position", v).apply()
    var dataSaver: Boolean
        get() = bool("data_saver", false)
        set(v) = prefs.edit().putBoolean("data_saver", v).apply()

    fun watchlist(): List<ContentSummary> {
        watchlistCache?.let { return it }
        val arr = storedArray("watchlist")
        val list = (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            ContentSummary(
                title = o.optString("title"),
                // Old entries stored only "id" (slug or token mixed);
                // treat it as the slug for back-compat.
                slug = o.optString("slug").ifBlank { o.optString("id") }
                    .takeIf { it.isNotBlank() && it != "null" },
                token = o.optString("token").takeIf { it.isNotBlank() && it != "null" },
                type = o.optString("type", "movies"),
                poster = o.optString("poster"), backdrop = o.optString("backdrop"),
                rating = o.optDouble("rating", 0.0), quality = o.optString("quality"),
                releaseDate = o.optString("releaseDate"),
                genres = o.optJSONArray("genres").strings(),
                status = o.optString("status"),
                languages = o.optJSONArray("languages").strings(),
                views = o.optLong("views", 0),
                subtitleKey = o.optString("subtitleKey").takeIf { it != "null" }.orEmpty(),
                subtitles = o.optJSONArray("subtitles").strings(),
                tags = o.optJSONArray("tags").strings(),
                country = o.optString("country"),
                runtime = o.optString("runtime").takeIf { it != "null" }.orEmpty(),
            )
        }
        // Blank ids / duplicates from old data would crash lazy
        // lists with duplicate keys; drop them, keep the rest.
        val cleaned = list.filter { it.id.isNotBlank() && it.id != "null" }
            .distinctBy { "${it.type}:${it.id}" }
        watchlistCache = cleaned
        return cleaned
    }

    fun isWatchlisted(item: ContentSummary): Boolean =
        watchlist().any { it.id == item.id && it.type == item.type }

    fun toggleWatchlist(item: ContentSummary): Boolean {
        val list = watchlist().toMutableList()
        val exists = list.removeAll { it.id == item.id && it.type == item.type }
        if (!exists) list.add(0, item)
        val arr = JSONArray()
        list.take(100).forEach { s ->
            arr.put(JSONObject().apply {
                put("title", s.title); put("id", s.id); put("type", s.type)
                put("slug", s.slug.orEmpty()); put("token", s.token.orEmpty())
                put("subtitleKey", s.subtitleKey); put("runtime", s.runtime)
                put("poster", s.poster); put("backdrop", s.backdrop)
                put("rating", s.rating); put("quality", s.quality)
                put("releaseDate", s.releaseDate); put("status", s.status)
                put("views", s.views); put("country", s.country)
                put("genres", JSONArray(s.genres)); put("languages", JSONArray(s.languages))
                put("subtitles", JSONArray(s.subtitles)); put("tags", JSONArray(s.tags))
            })
        }
        prefs.edit().putString("watchlist", arr.toString()).apply()
        watchlistCache = list.take(100)
        return !exists
    }

    fun progress(): List<ProgressItem> {
        progressCache?.let { return it }
        val arr = storedArray("progress")
        val list = (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            ProgressItem(
                o.optString("type"), o.optString("id"), o.optString("title"),
                o.optString("poster"), o.optString("backdrop"),
                o.optInt("season", 1), o.optInt("episode", 0),
                o.optLong("positionMs"), o.optLong("durationMs"), o.optLong("updatedAt"),
            )
        }.filter {
            it.id.isNotBlank() && it.id != "null" && it.season in 0..100 &&
                it.episode in 0..10000 && it.positionMs >= 0 &&
                it.durationMs > 0 && it.positionMs <= it.durationMs
        }.distinctBy { "${it.type}:${it.id}:${it.season}:${it.episode}" }
            .sortedByDescending { it.updatedAt }
        progressCache = list
        return list
    }

    /**
     * Continue Watching cards: ONE per title, latest episode first.
     * progress() keeps every episode for per-episode resume, but the
     * Home row keys cards by title -- feeding it several episodes of
     * the same show gave duplicate LazyRow keys and crashed Home
     * behind the splash on every open until app data was cleared
     * (Md., 2026-12-31). Display dedupes; stored history is kept.
     */
    fun continueWatching(): List<ProgressItem> =
        progress().distinctBy { "${it.type}:${it.id}" }

    fun progressFor(type: String, id: String, season: Int, episode: Int): ProgressItem? =
        progress().firstOrNull { it.type == type && it.id == id && it.season == season && it.episode == episode }

    fun saveProgress(item: ProgressItem) {
        // Throttle the per-second playback tick: same title/episode
        // within 8s of the last write needs no disk write (resume
        // lands within a few seconds either way). Finishing always
        // writes so Continue Watching clears promptly.
        val saveKey = "${item.type}:${item.id}:${item.season}:${item.episode}"
        if (saveKey == lastSaveKey && item.fraction < 0.95f &&
            kotlin.math.abs(item.positionMs - lastSavePositionMs) < 8_000
        ) return
        lastSaveKey = saveKey
        lastSavePositionMs = item.positionMs
        val list = progress().filterNot {
            it.type == item.type && it.id == item.id && it.season == item.season && it.episode == item.episode
        }.toMutableList()
        // Finished / restarted-from-zero items leave Continue
        // Watching: removal above runs even when the new position
        // is too small to store.
        if (item.durationMs > 0 && item.positionMs >= 5_000 && item.fraction < 0.95f) {
            list.add(0, item)
        }
        val arr = JSONArray()
        list.take(50).forEach { p ->
            arr.put(JSONObject().apply {
                put("type", p.type); put("id", p.id); put("title", p.title)
                put("poster", p.poster); put("backdrop", p.backdrop)
                put("season", p.season); put("episode", p.episode)
                put("positionMs", p.positionMs); put("durationMs", p.durationMs)
                put("updatedAt", p.updatedAt)
            })
        }
        prefs.edit().putString("progress", arr.toString()).apply()
        progressCache = list.take(50)
    }

    fun clearHistory() {
        progressCache = emptyList()
        prefs.edit().remove("progress").apply()
    }
    fun clearWatchlist() {
        watchlistCache = emptyList()
        prefs.edit().remove("watchlist").apply()
    }

    private fun JSONArray?.strings(): List<String> =
        if (this == null) emptyList() else (0 until length()).mapNotNull {
            optString(it).takeIf { value -> value.isNotBlank() && value != "null" }
        }
}
