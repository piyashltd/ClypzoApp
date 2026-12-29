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

    var autoNext: Boolean
        get() = prefs.getBoolean("auto_next", true)
        set(v) = prefs.edit().putBoolean("auto_next", v).apply()
    var lowRam: Boolean
        get() = prefs.getBoolean("low_ram", false)
        set(v) = prefs.edit().putBoolean("low_ram", v).apply()
    var accentAmber: Boolean
        get() = prefs.getBoolean("accent_amber", true)
        set(v) = prefs.edit().putBoolean("accent_amber", v).apply()

    fun watchlist(): List<ContentSummary> {
        val arr = JSONArray(prefs.getString("watchlist", "[]") ?: "[]")
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            ContentSummary(
                title = o.optString("title"), slug = o.optString("id").ifBlank { null },
                token = null, type = o.optString("type", "movies"),
                poster = o.optString("poster"), backdrop = o.optString("backdrop"),
                rating = o.optDouble("rating", 0.0), quality = o.optString("quality"),
                releaseDate = o.optString("releaseDate"), genres = emptyList(),
                status = "", languages = emptyList(),
            )
        }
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
                put("poster", s.poster); put("backdrop", s.backdrop)
                put("rating", s.rating); put("quality", s.quality)
                put("releaseDate", s.releaseDate)
            })
        }
        prefs.edit().putString("watchlist", arr.toString()).apply()
        return !exists
    }

    fun progress(): List<ProgressItem> {
        val arr = JSONArray(prefs.getString("progress", "[]") ?: "[]")
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            ProgressItem(
                o.optString("type"), o.optString("id"), o.optString("title"),
                o.optString("poster"), o.optString("backdrop"),
                o.optInt("season", 1), o.optInt("episode", 0),
                o.optLong("positionMs"), o.optLong("durationMs"), o.optLong("updatedAt"),
            )
        }.sortedByDescending { it.updatedAt }
    }

    fun progressFor(type: String, id: String, season: Int, episode: Int): ProgressItem? =
        progress().firstOrNull { it.type == type && it.id == id && it.season == season && it.episode == episode }

    fun saveProgress(item: ProgressItem) {
        if (item.durationMs <= 0 || item.positionMs < 5_000) return
        val list = progress().filterNot {
            it.type == item.type && it.id == item.id && it.season == item.season && it.episode == item.episode
        }.toMutableList()
        // Finished items leave Continue Watching.
        if (item.fraction < 0.95f) list.add(0, item)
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
    }

    fun clearHistory() = prefs.edit().remove("progress").apply()
}
