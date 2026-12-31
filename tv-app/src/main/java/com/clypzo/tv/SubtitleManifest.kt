package com.clypzo.tv

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import java.util.concurrent.TimeUnit

/** One external subtitle track from the subtitles-db manifest. */
data class ExternalSubtitle(
    val lang: String,
    val url: String,
)

/**
 * Port of the website's auto-subtitle manifest matching
 * (`frontend/src/components/CustomPlayer.jsx`: normalizeShowKey /
 * buildCandidateKeys / fetchSubtitlesManifest / baseSubtitlesList).
 *
 * Manifest shape (subtitles.json): a JSON object keyed by normalized show
 * key. Each entry is either:
 *  - an array of tracks: `[{ "lang": "...", "url": "..." }, ...]`, or
 *  - an object: `{ "movie": [tracks], "s1e1": [tracks], "s{season}e{episode}": [tracks] }`
 *
 * The manifest is fetched once (cache-busted with `?t=`) and kept in an
 * in-memory cache for the lifetime of the process. A failed fetch is not
 * cached, so a later lookup can retry.
 */
object SubtitleManifest {

    private const val MANIFEST_URL =
        "https://raw.githubusercontent.com/piyashltd/subtitles-db/main/subtitles.json"

    private val http: OkHttpClient = TvTrust.builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    @Volatile
    private var cachedManifest: JSONObject? = null
    @Volatile
    private var cachedAtMs: Long = 0

    private val fetchMutex = Mutex()

    /**
     * Look up external subtitle tracks for [title].
     *
     * When the admin bound this title to a manifest entry, [subtitleKey]
     * (the API's `subtitle_key`) is tried first; if it is unset — or yields
     * no tracks for this movie/episode — the old title-derived keys are the
     * fallback, so unbound titles behave exactly as before.
     *
     * Movies use `entry.movie`, falling back to `entry.s1e1`; episodes use
     * `entry["s{season}e{episode}"]`. An entry that is a plain array is used
     * as the track list directly. The first candidate key that yields a
     * non-empty track list wins (same as the website). Returns an empty list
     * when nothing matches or the manifest cannot be fetched.
     */
    suspend fun lookup(
        title: String,
        isMovie: Boolean,
        season: Int,
        episode: Int,
        subtitleKey: String? = null,
    ): List<ExternalSubtitle> {
        val manifest = fetchManifest() ?: return emptyList()
        val seasonNum = if (season > 0) season else 1

        for (key in candidateKeys(title, subtitleKey)) {
            val entry = manifest.opt(key) ?: continue

            val matchedTracks: JSONArray? = when (entry) {
                is JSONArray -> entry
                is JSONObject -> when {
                    isMovie -> entry.optJSONArray("movie") ?: entry.optJSONArray("s1e1")
                    episode > 0 -> entry.optJSONArray("s${seasonNum}e$episode")
                    else -> null
                }
                else -> null
            }

            if (matchedTracks != null && matchedTracks.length() > 0) {
                val tracks = parseTracks(matchedTracks)
                if (tracks.isNotEmpty()) return tracks
                // Matched but unusable (e.g. no urls): try the next candidate.
            }
        }
        return emptyList()
    }

    /** Lowercase, collapse every run of non [a-z0-9] to '-', trim '-'. */
    fun normalizeShowKey(s: String): String =
        s.trim()
            .lowercase(Locale.ROOT)
            .replace(Regex("[^a-z0-9]+"), "-")
            .trim('-')

    /**
     * Candidate manifest keys, in lookup order: the admin-bound
     * [subtitleKey] first (exact, then normalized, in case it was stored
     * with spaces/case), then the title-derived keys — the full normalized
     * key, then the key with any year removed (`(2024)` and bare
     * `19xx`/`20xx`). De-duplicated, blanks dropped. With no bound key
     * this is exactly the old title rule.
     */
    fun candidateKeys(title: String, subtitleKey: String? = null): List<String> {
        val keys = mutableListOf<String>()

        val bound = subtitleKey?.trim().orEmpty()
        if (bound.isNotEmpty()) {
            keys += bound
            val normalizedBound = normalizeShowKey(bound)
            if (normalizedBound.isNotEmpty() && normalizedBound !in keys) {
                keys += normalizedBound
            }
        }

        val raw = title.trim()
        if (raw.isNotEmpty()) {
            val fullKey = normalizeShowKey(raw)
            if (fullKey.isNotEmpty() && fullKey !in keys) keys += fullKey

            val strippedYear = normalizeShowKey(
                raw.replace(Regex("""\(\d{4}\)"""), "")
                    .replace(Regex("""\b(19|20)\d{2}\b"""), "")
            )
            if (strippedYear.isNotEmpty() && strippedYear !in keys) keys += strippedYear
        }

        return keys
    }

    private fun parseTracks(array: JSONArray): List<ExternalSubtitle> {
        val tracks = mutableListOf<ExternalSubtitle>()
        val seenUrls = mutableSetOf<String>()
        for (i in 0 until array.length()) {
            val track = array.optJSONObject(i) ?: continue
            val url = track.optString("url").trim()
            if (url.isEmpty() || !seenUrls.add(url)) continue
            val lang = track.optString("lang").trim().ifEmpty { "Subtitle" }
            tracks += ExternalSubtitle(lang = lang, url = url)
        }
        return tracks
    }

    private suspend fun fetchManifest(): JSONObject? {
        // 20-minute TTL: subtitles added while the app stays alive
        // must appear without a restart.
        val fresh = System.currentTimeMillis() - cachedAtMs < 20 * 60 * 1000L
        if (fresh) cachedManifest?.let { return it }
        return fetchMutex.withLock {
            val stillFresh = System.currentTimeMillis() - cachedAtMs < 20 * 60 * 1000L
            if (stillFresh) cachedManifest?.let { return@withLock it }
            val fetched = withContext(Dispatchers.IO) {
                runCatching {
                    val request = Request.Builder()
                        .url("$MANIFEST_URL?t=${System.currentTimeMillis()}")
                        .header("Accept", "application/json")
                        .header("Cache-Control", "no-cache")
                        .header("User-Agent", "NetCutTV/${TvVersion.NAME}")
                        .build()
                    http.newCall(request).execute().use { response ->
                        if (!response.isSuccessful) return@use null
                        val body = response.body?.string() ?: return@use null
                        JSONObject(body)
                    }
                }.getOrNull()
            }
            if (fetched != null) {
                cachedManifest = fetched
                cachedAtMs = System.currentTimeMillis()
            }
            fetched ?: cachedManifest
        }
    }
}
