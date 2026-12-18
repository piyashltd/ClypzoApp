package com.clypzo.app.download

import android.content.Context
import com.clypzo.app.subtitle.SubtitleManifest
import kotlinx.coroutines.CancellationException
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * External `.ass` subtitles bundled with a download (v2).
 *
 * Some titles have subtitles that are not HLS renditions in the master
 * playlist; they live in [SubtitleManifest] instead. When an episode/movie
 * is enqueued, [DownloadRepository] calls [downloadFor] on a background
 * scope (never blocking or failing the video download) and the files land
 * in `filesDir/subtitles/{downloadId}/{lang}.ass`, where `{downloadId}` is
 * the same stable Media3 download id ([DownloadEngine.stableId]) and
 * `{lang}` is the sanitized manifest language name (e.g. `English.ass`).
 * Offline playback discovers them by listing [subtitleDir] for the
 * download id; the language label is the file name without `.ass`.
 *
 * The folder is deleted together with the download (see
 * [DownloadRepository.remove], which folder-delete also routes through).
 */
internal object DownloadSubtitles {

    /** Subtitle text is tiny; anything bigger than this is not a subtitle. */
    private const val MAX_SUBTITLE_BYTES = 10L * 1024 * 1024

    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    /** `filesDir/subtitles/{downloadId}` — may not exist yet. */
    fun subtitleDir(context: Context, downloadId: String): File =
        File(File(context.applicationContext.filesDir, "subtitles"), sanitizePathSegment(downloadId))

    /** Downloaded `.ass` files for [downloadId], sorted by language name. */
    fun localSubtitleFiles(context: Context, downloadId: String): List<File> =
        subtitleDir(context, downloadId)
            .listFiles { file -> file.isFile && file.name.endsWith(".ass", ignoreCase = true) }
            ?.sortedBy { it.name.lowercase(Locale.US) }
            ?: emptyList()

    /** Delete every bundled subtitle for [downloadId]. Safe when absent. */
    fun deleteFor(context: Context, downloadId: String) {
        try {
            subtitleDir(context, downloadId).deleteRecursively()
        } catch (ignored: Exception) {
        }
    }

    /**
     * Look up [request] in the subtitle manifest and download every `.ass`
     * file into [subtitleDir]. Idempotent: a non-empty file already on disk
     * is kept, so re-enqueueing only fetches what is missing. Every failure
     * (manifest lookup, network, bad payload) is swallowed per file — a
     * subtitle problem must never break the video download.
     *
     * [shouldContinue] is checked before each file is written and once at
     * the end; when it turns false (the user removed the download while
     * subtitles were fetching) the folder is deleted again so a removed
     * download never leaves orphan subtitle files behind.
     *
     * Call from a background dispatcher; does blocking network + disk IO.
     */
    suspend fun downloadFor(
        context: Context,
        downloadId: String,
        request: DownloadRequestData,
        shouldContinue: () -> Boolean,
    ) {
        val subtitles = try {
            // season/episode are 0 for movies (isMovie tells the manifest
            // to ignore them); passing Int also satisfies an Int? parameter.
            SubtitleManifest.lookup(
                request.title,
                isMovie(request),
                request.season ?: 0,
                request.episode ?: 0,
                subtitleKey = request.subtitleKey,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            emptyList()
        }
        val chosen = when (val choice = request.subtitleChoice) {
            null -> subtitles
            "" -> emptyList()
            else -> subtitles.filter { it.lang.trim().equals(choice, ignoreCase = true) }
        }
        if (chosen.isEmpty()) return

        val dir = subtitleDir(context, downloadId)
        val usedNames = mutableSetOf<String>()
        for (subtitle in chosen) {
            if (!shouldContinue()) {
                deleteFor(context, downloadId)
                return
            }
            val lang = subtitle.lang.trim()
            val url = subtitle.url.trim()
            if (lang.isEmpty() || url.isEmpty()) continue
            if (!url.startsWith("http://", ignoreCase = true) &&
                !url.startsWith("https://", ignoreCase = true)
            ) {
                continue
            }
            // First entry wins when two manifest rows sanitize to the
            // same file name (e.g. duplicate language rows).
            val fileName = sanitizeLangFileName(lang) + ".ass"
            if (!usedNames.add(fileName.lowercase(Locale.US))) continue
            val target = File(dir, fileName)
            if (target.isFile && target.length() > 0) continue
            try {
                fetchToFile(url, target)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Skip this language; the video download is unaffected
                // and a later re-enqueue retries the missing file.
            }
        }
        if (!shouldContinue()) deleteFor(context, downloadId)
    }

    /** Download [url] to [target] via a temp file + rename (no partial .ass). */
    private fun fetchToFile(url: String, target: File) {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", CLYPZO_USER_AGENT)
            .build()
        httpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return
            val body = response.body ?: return
            if (body.contentLength() > MAX_SUBTITLE_BYTES) return
            val bytes = body.bytes()
            if (bytes.isEmpty() || bytes.size > MAX_SUBTITLE_BYTES) return
            // A 200 HTML error page is not a subtitle; never save it as .ass.
            val head = String(bytes, 0, minOf(bytes.size, 512), Charsets.UTF_8)
                .trimStart('\uFEFF', ' ', '\t', '\r', '\n')
                .lowercase(Locale.US)
            if (head.startsWith("<!doctype") || head.startsWith("<html")) return
            val dir = target.parentFile ?: return
            if (!dir.exists()) dir.mkdirs()
            val temp = File(dir, target.name + ".tmp")
            try {
                temp.writeBytes(bytes)
                if (!temp.renameTo(target)) {
                    // Rename can fail across filesystems / if target raced
                    // in; fall back to a direct write of the same bytes.
                    target.writeBytes(bytes)
                    temp.delete()
                }
            } catch (e: Exception) {
                temp.delete()
                throw e
            }
        }
    }

    private fun isMovie(request: DownloadRequestData): Boolean =
        request.type.equals("movies", ignoreCase = true) ||
            request.type.equals("movie", ignoreCase = true) ||
            (request.season == null && request.episode == null)

    /**
     * Language name -> safe file-name stem: keeps letters/digits/space/
     * dot/dash/underscore/parentheses ("English", "Bangla (BD)"), replaces
     * path separators and anything else with `_`, and never returns "",
     * "." or ".." (falls back to "subtitle").
     */
    internal fun sanitizeLangFileName(lang: String): String {
        val cleaned = lang.trim()
            .replace(Regex("""[^A-Za-z0-9 ._\-()]"""), "_")
            .replace(Regex("""\s+"""), " ")
            .trim(' ', '.')
        return cleaned.ifEmpty { "subtitle" }
    }

    /** Download ids are hex already; sanitize anyway before using as a path. */
    private fun sanitizePathSegment(value: String): String =
        value.replace(Regex("""[^A-Za-z0-9._-]"""), "_").trim('.').ifEmpty { "unknown" }
}
