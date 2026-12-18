package com.clypzo.app.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * One locally saved "Continue Watching" entry: enough of the catalog
 * summary to render the Home row offline, plus where playback stopped.
 * Stored as a small JSON array in SharedPreferences (no extra
 * dependency), newest first, capped at [MAX_ENTRIES].
 */
data class ContinueEntry(
    val summary: ContentSummary,
    val season: Int?,
    val episode: Int?,
    val positionMs: Long,
    val durationMs: Long,
    val updatedAtMs: Long,
) {
    val fraction: Float
        get() = if (durationMs > 0L) {
            (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
        } else {
            0f
        }

    val remainingMs: Long
        get() = (durationMs - positionMs).coerceAtLeast(0L)
}

object ContinueWatchingStore {
    private const val PREFS_NAME = "clypzo_continue_watching"
    private const val KEY_ENTRIES = "entries_json"
    private const val MAX_ENTRIES = 20

    /** Below this the viewer barely started; do not clutter Home. */
    private const val MIN_POSITION_MS = 10_000L

    /** Finished (or effectively finished) titles leave the row. */
    private const val FINISHED_FRACTION = 0.95f
    private const val FINISHED_REMAINING_MS = 30_000L

    fun load(context: Context): List<ContinueEntry> {
        val raw = prefs(context).getString(KEY_ENTRIES, null) ?: return emptyList()
        val array = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        return (0 until array.length())
            .mapNotNull { index -> array.optJSONObject(index)?.let(::parse) }
            .sortedByDescending { it.updatedAtMs }
            .take(MAX_ENTRIES)
    }

    /**
     * Records (or refreshes) the stop point for [summary]. One entry per
     * title: a newer episode replaces the older one. Barely-started and
     * finished playbacks remove the entry instead of saving it.
     */
    fun save(
        context: Context,
        summary: ContentSummary,
        season: Int?,
        episode: Int?,
        positionMs: Long,
        durationMs: Long,
    ) {
        if (summary.id.isBlank() || summary.title.isBlank()) return
        val finished = durationMs > 0L && (
            positionMs.toFloat() / durationMs.toFloat() >= FINISHED_FRACTION ||
                durationMs - positionMs <= FINISHED_REMAINING_MS
            )
        val existing = load(context).filterNot {
            it.summary.type == summary.type && it.summary.id == summary.id
        }
        val updated = if (positionMs < MIN_POSITION_MS || finished) {
            existing
        } else {
            listOf(
                ContinueEntry(
                    summary = summary,
                    season = season,
                    episode = episode,
                    positionMs = positionMs,
                    durationMs = durationMs.coerceAtLeast(0L),
                    updatedAtMs = System.currentTimeMillis(),
                )
            ) + existing
        }
        persist(context, updated.take(MAX_ENTRIES))
    }

    fun remove(context: Context, type: String, id: String) {
        persist(
            context,
            load(context).filterNot { it.summary.type == type && it.summary.id == id },
        )
    }

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private fun persist(context: Context, entries: List<ContinueEntry>) {
        val array = JSONArray()
        entries.forEach { array.put(it.toJson()) }
        prefs(context).edit().putString(KEY_ENTRIES, array.toString()).apply()
    }

    private fun ContinueEntry.toJson(): JSONObject = JSONObject().apply {
        put("title", summary.title)
        put("slug", summary.slug ?: "")
        put("token", summary.token ?: "")
        put("type", summary.type)
        put("poster", summary.poster)
        put("backdrop", summary.backdrop)
        put("rating", summary.rating)
        put("quality", summary.quality)
        put("releaseDate", summary.releaseDate)
        put("genres", JSONArray(summary.genres))
        put("status", summary.status)
        put("languages", JSONArray(summary.languages))
        put("views", summary.views)
        put("subtitleKey", summary.subtitleKey)
        put("season", season ?: JSONObject.NULL)
        put("episode", episode ?: JSONObject.NULL)
        put("positionMs", positionMs)
        put("durationMs", durationMs)
        put("updatedAtMs", updatedAtMs)
    }

    private fun parse(obj: JSONObject): ContinueEntry? {
        fun strings(key: String): List<String> {
            val array = obj.optJSONArray(key) ?: return emptyList()
            return (0 until array.length()).mapNotNull {
                array.optString(it).takeIf { value -> value.isNotBlank() }
            }
        }
        val summary = ContentSummary(
            title = obj.optString("title"),
            slug = obj.optString("slug").takeIf { it.isNotBlank() },
            token = obj.optString("token").takeIf { it.isNotBlank() },
            type = obj.optString("type").ifBlank { "movies" },
            poster = obj.optString("poster"),
            backdrop = obj.optString("backdrop"),
            rating = obj.optDouble("rating", 0.0),
            quality = obj.optString("quality"),
            releaseDate = obj.optString("releaseDate"),
            genres = strings("genres"),
            status = obj.optString("status"),
            languages = strings("languages"),
            views = obj.optLong("views", 0L),
            subtitleKey = obj.optString("subtitleKey"),
        )
        if (summary.title.isBlank() || summary.id.isBlank()) return null
        return ContinueEntry(
            summary = summary,
            season = if (obj.isNull("season")) null else obj.optInt("season").takeIf { it > 0 },
            episode = if (obj.isNull("episode")) null else obj.optInt("episode").takeIf { it > 0 },
            positionMs = obj.optLong("positionMs", 0L),
            durationMs = obj.optLong("durationMs", 0L),
            updatedAtMs = obj.optLong("updatedAtMs", 0L),
        )
    }
}
