@file:OptIn(androidx.media3.common.util.UnstableApi::class)

package com.clypzo.app.download

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.cache.CacheDataSource
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStream
import java.net.URI
import java.nio.ByteBuffer
import java.util.Locale
import java.util.concurrent.TimeUnit

/** Progress of one export: [label] for the UI, [fraction] 0..1 overall. */
internal data class ExportProgress(val label: String, val fraction: Float)

/**
 * Exports a completed download from the app-private Media3 cache to a
 * user-chosen SAF destination as a single MP4 file ("Save to Gallery").
 * The download itself stays in app-private storage; this writes a copy.
 *
 * How: the downloaded variant (and chosen separate audio rendition, when
 * the download has one) playlists are read back, their segments are
 * concatenated from the download cache into temp files, then the samples
 * are copied (no re-encode) into an MP4 with [MediaMuxer]. Segment bytes
 * come only from the cache — export works offline for a completed
 * download; only a playlist missing from the cache falls back to a
 * network fetch of that small text file.
 *
 * Limits: encrypted HLS (EXT-X-KEY) cannot be exported, and a codec the
 * MP4 muxer rejects (rare) fails with a clear message instead of writing
 * a broken file.
 */
internal object ExportEngine {

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    /**
     * Suggested file name for [entry], with the downloaded quality:
     * series "Showname S01 E01 720p — Clypzo.mp4",
     * movie "MovieName (yyyy) 720p — Clypzo.mp4" (year already in title).
     */
    fun fileNameFor(entry: DownloadEntry): String {
        val clean = entry.title.replace(Regex("""[\\/:*?"<>|]"""), " ")
            .replace(Regex("""\s+"""), " ").trim().ifBlank { "Clypzo" }
        val episodePart = if (entry.season != null && entry.episode != null) {
            String.format(Locale.US, " S%02d E%02d", entry.season, entry.episode)
        } else {
            ""
        }
        val quality = Regex("""(\d{3,4}p)""").find(entry.qualityLabel)
            ?.groupValues?.get(1)
            ?: entry.qualityLabel.trim().takeIf { it.isNotBlank() }
        val qualityPart = if (quality != null) " $quality" else ""
        return "$clean$episodePart$qualityPart — Clypzo.mp4"
    }

    /** Sidecar subtitle name: same base name, .ass extension. */
    fun subtitleFileNameFor(entry: DownloadEntry): String =
        fileNameFor(entry).removeSuffix(".mp4") + ".ass"

    /** True when this download has a subtitle to embed + save as .ass. */
    fun hasSubtitle(
        context: Context,
        repository: DownloadRepository,
        entry: DownloadEntry,
    ): Boolean {
        if (DownloadSubtitles.localSubtitleFiles(context, entry.id).isNotEmpty()) {
            return true
        }
        val request = repository.requestFor(entry.id) ?: return false
        return request.downloadedViaMaster &&
            request.subtitleChoice != "" &&
            entry.subtitleLanguages.isNotEmpty()
    }

    /**
     * Export download [entry] to [destination] (an already-open SAF output
     * stream; closed by the caller). Blocking — call on IO. Throws
     * [IOException] with a user-readable message on failure.
     */
    fun export(
        context: Context,
        repository: DownloadRepository,
        entry: DownloadEntry,
        destination: OutputStream,
        subtitleDestination: OutputStream? = null,
        onProgress: (ExportProgress) -> Unit,
    ) {
        val request = repository.requestFor(entry.id)
            ?: throw IOException("Download info not found. Re-download and try again.")
        val cache = DownloadEngine.downloadCache(context)
        val workDir = File(context.cacheDir, "export-${entry.id.take(8)}")
        workDir.mkdirs()
        val tempFiles = mutableListOf<File>()
        try {
            onProgress(ExportProgress("Preparing ${fileNameFor(entry)}", 0.02f))
            val playlists = resolvePlaylists(cache, request)
            val subtitle = loadSubtitle(context, cache, entry, request)
            if (subtitle != null && subtitleDestination != null) {
                subtitleDestination.write(subtitle.assText.toByteArray(Charsets.UTF_8))
                subtitleDestination.flush()
            }
            val videoFile = File(workDir, "video.ts").also { tempFiles.add(it) }
            writeSegments(cache, playlists.videoUrl, videoFile) { fraction ->
                onProgress(
                    ExportProgress(
                        "Reading downloaded video",
                        0.05f + fraction * 0.35f,
                    )
                )
            }
            val audioFile = playlists.audioUrl?.let { audioUrl ->
                File(workDir, "audio.ts").also { tempFiles.add(it) }.also { file ->
                    writeSegments(cache, audioUrl, file) { fraction ->
                        onProgress(
                            ExportProgress(
                                "Reading downloaded audio",
                                0.40f + fraction * 0.15f,
                            )
                        )
                    }
                }
            }
            val mp4File = File(workDir, "out.mp4").also { tempFiles.add(it) }
            transmux(videoFile, audioFile, mp4File, subtitle?.cues ?: emptyList()) { fraction ->
                onProgress(
                    ExportProgress(
                        "Converting to MP4",
                        0.55f + fraction * 0.35f,
                    )
                )
            }
            onProgress(ExportProgress("Saving to folder", 0.92f))
            mp4File.inputStream().use { input ->
                val buffer = ByteArray(256 * 1024)
                var copied = 0L
                val total = mp4File.length().coerceAtLeast(1L)
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    destination.write(buffer, 0, read)
                    copied += read
                    onProgress(
                        ExportProgress(
                            "Saving to folder",
                            0.92f + (copied.toFloat() / total) * 0.08f,
                        )
                    )
                }
            }
            destination.flush()
            onProgress(ExportProgress("Saved", 1f))
        } finally {
            tempFiles.forEach { runCatching { it.delete() } }
            runCatching { workDir.delete() }
        }
    }

    private data class Playlists(val videoUrl: String, val audioUrl: String?)

    /**
     * Work out which variant playlist (and separate audio rendition
     * playlist) this download actually contains, mirroring what
     * [DownloadEngine.prepareMasterDownload] selected: quality label ->
     * nearest-height variant, audio choice -> matching EXT-X-MEDIA audio.
     */
    private fun resolvePlaylists(
        cache: androidx.media3.datasource.cache.SimpleCache,
        request: DownloadRequestData,
    ): Playlists {
        if (!request.downloadedViaMaster) {
            // Variant/legacy download: audio is muxed into the segments.
            return Playlists(request.variantUrl ?: request.m3u8Url, null)
        }
        val masterText = readPlaylistText(cache, request.m3u8Url)
        if (!masterText.contains("#EXT-X-STREAM-INF")) {
            return Playlists(request.m3u8Url, null)
        }
        val variants = parseVariants(masterText, request.m3u8Url)
        if (variants.isEmpty()) throw IOException("Could not read the downloaded playlist.")
        val targetHeight = Regex("""(\d{3,4})\s*p\b""")
            .find(request.qualityLabel)?.groupValues?.get(1)?.toIntOrNull()
        val variant = if (targetHeight != null) {
            variants.minByOrNull { kotlin.math.abs((it.height ?: 0) - targetHeight) }
        } else {
            variants.maxByOrNull { it.height ?: 0 }
        } ?: variants.first()

        val audioUrl = when (val choice = request.audioChoice) {
            "" -> null
            else -> {
                val audios = parseAudioRenditions(masterText, request.m3u8Url)
                    .filter { rendition ->
                        variant.audioGroup == null || rendition.groupId == variant.audioGroup
                    }
                val picked = if (choice == null) {
                    // Legacy download kept every rendition; export the
                    // first (default) one.
                    audios.firstOrNull { it.isDefault } ?: audios.firstOrNull()
                } else {
                    audios.firstOrNull {
                        renditionDisplayName(it.name, it.language)
                            .equals(choice, ignoreCase = true)
                    } ?: audios.firstOrNull { it.isDefault } ?: audios.firstOrNull()
                }
                picked?.url
            }
        }
        return Playlists(variant.url, audioUrl)
    }

    private data class Variant(val url: String, val height: Int?, val audioGroup: String?)

    private fun parseVariants(masterText: String, masterUrl: String): List<Variant> {
        val result = mutableListOf<Variant>()
        var pending: Pair<Int?, String?>? = null
        for (rawLine in masterText.lineSequence()) {
            val line = rawLine.trim()
            if (line.startsWith("#EXT-X-STREAM-INF")) {
                val height = Regex("""RESOLUTION=\d+x(\d+)""")
                    .find(line)?.groupValues?.get(1)?.toIntOrNull()
                val audioGroup = Regex("""AUDIO="([^"]+)"""")
                    .find(line)?.groupValues?.get(1)
                pending = height to audioGroup
            } else if (line.isNotEmpty() && !line.startsWith("#")) {
                val (height, audioGroup) = pending ?: (null to null)
                result.add(Variant(resolve(masterUrl, line), height, audioGroup))
                pending = null
            }
        }
        return result
    }

    private data class AudioRendition(
        val url: String,
        val name: String?,
        val language: String?,
        val groupId: String?,
        val isDefault: Boolean,
    )

    private fun parseAudioRenditions(masterText: String, masterUrl: String): List<AudioRendition> {
        val result = mutableListOf<AudioRendition>()
        for (rawLine in masterText.lineSequence()) {
            val line = rawLine.trim()
            if (!line.startsWith("#EXT-X-MEDIA:") || !line.contains("TYPE=AUDIO")) continue
            val uri = Regex("""URI="([^"]+)"""").find(line)?.groupValues?.get(1) ?: continue
            result.add(
                AudioRendition(
                    url = resolve(masterUrl, uri),
                    name = Regex("""NAME="([^"]+)"""").find(line)?.groupValues?.get(1),
                    language = Regex("""LANGUAGE="([^"]+)"""").find(line)?.groupValues?.get(1),
                    groupId = Regex("""GROUP-ID="([^"]+)"""").find(line)?.groupValues?.get(1),
                    isDefault = line.contains("DEFAULT=YES"),
                )
            )
        }
        return result
    }

    private fun resolve(baseUrl: String, relative: String): String =
        try {
            URI(baseUrl).resolve(relative).toString()
        } catch (e: Exception) {
            relative
        }

    /** Playlist text from the download cache, network only as fallback. */
    private fun readPlaylistText(
        cache: androidx.media3.datasource.cache.SimpleCache,
        url: String,
    ): String {
        readCachedBytes(cache, url)?.let { return String(it, Charsets.UTF_8) }
        val request = Request.Builder().url(url)
            .header("User-Agent", CLYPZO_USER_AGENT)
            .build()
        httpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IOException("Could not read the playlist (HTTP ${response.code}).")
            }
            return response.body?.string()
                ?: throw IOException("Could not read the playlist.")
        }
    }

    private data class Segment(val url: String, val position: Long, val length: Long)

    /**
     * Concatenate every segment of the media playlist at [playlistUrl]
     * (from cache only) into [outFile], in playlist order. The init
     * segment (EXT-X-MAP, fMP4) is written first when present.
     */
    private fun writeSegments(
        cache: androidx.media3.datasource.cache.SimpleCache,
        playlistUrl: String,
        outFile: File,
        onFraction: (Float) -> Unit,
    ) {
        val text = readPlaylistText(cache, playlistUrl)
        if (text.contains("#EXT-X-KEY") && !text.contains("METHOD=NONE")) {
            throw IOException("This download is encrypted and cannot be saved as MP4.")
        }
        val segments = mutableListOf<Segment>()
        var pendingRange: Pair<Long, Long>? = null // length to offset (-1 = continue)
        var lastRangeEnd = 0L
        for (rawLine in text.lineSequence()) {
            val line = rawLine.trim()
            when {
                line.startsWith("#EXT-X-MAP:") -> {
                    val uri = Regex("""URI="([^"]+)"""").find(line)?.groupValues?.get(1)
                    if (uri != null) {
                        val range = Regex("""BYTERANGE="(\d+)(?:@(\d+))?"""").find(line)
                        val length = range?.groupValues?.get(1)?.toLongOrNull() ?: -1L
                        val offset = range?.groupValues?.get(2)?.toLongOrNull() ?: 0L
                        segments.add(Segment(resolve(playlistUrl, uri), offset, length))
                    }
                }
                line.startsWith("#EXT-X-BYTERANGE:") -> {
                    val value = line.removePrefix("#EXT-X-BYTERANGE:")
                    val length = value.substringBefore('@').toLongOrNull() ?: -1L
                    val offset = value.substringAfter('@', "").toLongOrNull() ?: -1L
                    pendingRange = length to offset
                }
                line.isNotEmpty() && !line.startsWith("#") -> {
                    val range = pendingRange
                    pendingRange = null
                    if (range != null) {
                        val offset = if (range.second >= 0) range.second else lastRangeEnd
                        segments.add(Segment(resolve(playlistUrl, line), offset, range.first))
                        lastRangeEnd = offset + range.first
                    } else {
                        segments.add(Segment(resolve(playlistUrl, line), 0L, -1L))
                        lastRangeEnd = 0L
                    }
                }
            }
        }
        if (segments.isEmpty()) throw IOException("No segments found in the downloaded playlist.")
        FileOutputStream(outFile).use { out ->
            segments.forEachIndexed { index, segment ->
                copyCachedSegment(cache, segment, out)
                onFraction((index + 1).toFloat() / segments.size)
            }
        }
        if (outFile.length() == 0L) throw IOException("Downloaded data is empty.")
    }

    /** Copy one cached segment to [out]; fails clearly when not fully cached. */
    private fun copyCachedSegment(
        cache: androidx.media3.datasource.cache.SimpleCache,
        segment: Segment,
        out: OutputStream,
    ) {
        val key = segment.url
        val cached = cache.getCachedBytes(key, segment.position, segment.length)
        if (segment.length > 0 && cached < segment.length) {
            throw IOException("This episode is not fully downloaded yet.")
        }
        if (segment.length < 0 && cached <= 0) {
            throw IOException("This episode is not fully downloaded yet.")
        }
        val dataSource = CacheDataSource.Factory()
            .setCache(cache)
            .createDataSource()
        val spec = DataSpec.Builder()
            .setUri(Uri.parse(segment.url))
            .setPosition(segment.position)
            .apply { if (segment.length > 0) setLength(segment.length) }
            .build()
        try {
            dataSource.open(spec)
            val buffer = ByteArray(256 * 1024)
            while (true) {
                val read = dataSource.read(buffer, 0, buffer.size)
                if (read < 0) break
                out.write(buffer, 0, read)
            }
        } catch (e: IOException) {
            throw IOException("Could not read downloaded data: ${e.message}")
        } finally {
            runCatching { dataSource.close() }
        }
    }

    /** Whole cached resource bytes, or null when not (fully) cached. */
    private fun readCachedBytes(
        cache: androidx.media3.datasource.cache.SimpleCache,
        url: String,
    ): ByteArray? {
        val cached = cache.getCachedBytes(url, 0L, -1L)
        if (cached <= 0) return null
        return try {
            val dataSource = CacheDataSource.Factory().setCache(cache).createDataSource()
            try {
                dataSource.open(DataSpec.Builder().setUri(Uri.parse(url)).build())
                val out = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val read = dataSource.read(buffer, 0, buffer.size)
                    if (read < 0) break
                    out.write(buffer, 0, read)
                }
                out.toByteArray().takeIf { it.isNotEmpty() }
            } finally {
                runCatching { dataSource.close() }
            }
        } catch (e: Exception) {
            null
        }
    }


    private data class Cue(val startUs: Long, val endUs: Long, val text: String)

    private class SubtitleData(val assText: String, val cues: List<Cue>)

    /**
     * Subtitle for this download: the bundled external .ass file when
     * present (chosen language first), else the HLS subtitle rendition
     * segments from the cache converted to .ass. Null when none.
     */
    private fun loadSubtitle(
        context: Context,
        cache: androidx.media3.datasource.cache.SimpleCache,
        entry: DownloadEntry,
        request: DownloadRequestData,
    ): SubtitleData? {
        val localFiles = DownloadSubtitles.localSubtitleFiles(context, entry.id)
        val chosenFile = localFiles.firstOrNull { file ->
            request.subtitleChoice.isNullOrBlank() ||
                file.nameWithoutExtension.equals(request.subtitleChoice, ignoreCase = true)
        } ?: localFiles.firstOrNull()
        if (chosenFile != null) {
            val text = runCatching { chosenFile.readText(Charsets.UTF_8) }.getOrNull()
            if (!text.isNullOrBlank()) {
                return SubtitleData(text, parseAssCues(text))
            }
        }
        if (!request.downloadedViaMaster || request.subtitleChoice == "") return null
        return try {
            val masterText = readPlaylistText(cache, request.m3u8Url)
            val renditions = parseSubtitleRenditions(masterText, request.m3u8Url)
            val picked = renditions.firstOrNull {
                request.subtitleChoice.isNullOrBlank() ||
                    renditionDisplayName(it.name, it.language)
                        .equals(request.subtitleChoice, ignoreCase = true)
            } ?: renditions.firstOrNull() ?: return null
            val segmentText = readSegmentText(cache, picked.url) ?: return null
            val cues = when {
                segmentText.contains("[Events]") -> parseAssCues(segmentText)
                else -> parseTimedTextCues(segmentText)
            }
            if (cues.isEmpty()) return null
            val assText = if (segmentText.contains("[Events]")) {
                segmentText
            } else {
                cuesToAss(cues, entry.title)
            }
            SubtitleData(assText, cues)
        } catch (e: Exception) {
            null
        }
    }

    private data class SubtitleRendition(
        val url: String,
        val name: String?,
        val language: String?,
    )

    private fun parseSubtitleRenditions(
        masterText: String,
        masterUrl: String,
    ): List<SubtitleRendition> {
        val result = mutableListOf<SubtitleRendition>()
        for (rawLine in masterText.lineSequence()) {
            val line = rawLine.trim()
            if (!line.startsWith("#EXT-X-MEDIA:") || !line.contains("TYPE=SUBTITLES")) continue
            val uri = Regex("URI=\"([^\"]+)\"").find(line)?.groupValues?.get(1) ?: continue
            result.add(
                SubtitleRendition(
                    url = resolve(masterUrl, uri),
                    name = Regex("NAME=\"([^\"]+)\"").find(line)?.groupValues?.get(1),
                    language = Regex("LANGUAGE=\"([^\"]+)\"").find(line)?.groupValues?.get(1),
                )
            )
        }
        return result
    }

    /** Concatenated text of a subtitle rendition's cached segments. */
    private fun readSegmentText(
        cache: androidx.media3.datasource.cache.SimpleCache,
        playlistUrl: String,
    ): String? {
        val text = readPlaylistText(cache, playlistUrl)
        val builder = StringBuilder()
        for (rawLine in text.lineSequence()) {
            val line = rawLine.trim()
            if (line.isEmpty() || line.startsWith("#")) continue
            val bytes = readCachedBytes(cache, resolve(playlistUrl, line)) ?: continue
            builder.append(String(bytes, Charsets.UTF_8)).append('\n')
        }
        return builder.toString().takeIf { it.isNotBlank() }
    }

    private fun parseAssTime(value: String): Long? {
        val parts = value.trim().split(":")
        if (parts.size != 3) return null
        val hours = parts[0].toLongOrNull() ?: return null
        val minutes = parts[1].toLongOrNull() ?: return null
        val seconds = parts[2].toDoubleOrNull() ?: return null
        return ((hours * 3600 + minutes * 60) * 1_000_000L) +
            (seconds * 1_000_000).toLong()
    }

    private fun parseAssCues(assText: String): List<Cue> {
        val cues = mutableListOf<Cue>()
        var format: List<String>? = null
        for (rawLine in assText.lineSequence()) {
            val line = rawLine.trim()
            if (line.startsWith("Format:", ignoreCase = true) && format == null) {
                format = line.substringAfter(':').split(',')
                    .map { it.trim().lowercase(Locale.US) }
                continue
            }
            if (!line.startsWith("Dialogue:", ignoreCase = true)) continue
            val fields = format ?: listOf(
                "layer", "start", "end", "style", "name",
                "marginl", "marginr", "marginv", "effect", "text",
            )
            val body = line.substringAfter(':').trimStart()
            val parts = body.split(",", limit = fields.size)
            if (parts.size < fields.size) continue
            val startIndex = fields.indexOf("start")
            val endIndex = fields.indexOf("end")
            val textIndex = fields.indexOf("text")
            if (startIndex < 0 || endIndex < 0 || textIndex < 0) continue
            val startUs = parseAssTime(parts[startIndex]) ?: continue
            val endUs = parseAssTime(parts[endIndex]) ?: continue
            val text = cleanCueText(parts[textIndex])
            if (text.isNotBlank() && endUs > startUs) {
                cues.add(Cue(startUs, endUs, text))
            }
        }
        return cues.sortedBy { it.startUs }
    }

    /** WebVTT / SRT cues from concatenated segment text. */
    private fun parseTimedTextCues(text: String): List<Cue> {
        val cues = mutableListOf<Cue>()
        val timing = Regex(
            """(?:(\d+):)?(\d{1,2}):(\d{2})[.,](\d{3})\s*-->\s*(?:(\d+):)?(\d{1,2}):(\d{2})[.,](\d{3})"""
        )
        var pending: Pair<Long, Long>? = null
        val textLines = mutableListOf<String>()
        fun flush() {
            val range = pending
            if (range != null) {
                val cueText = cleanCueText(textLines.joinToString("\n"))
                if (cueText.isNotBlank() && range.second > range.first) {
                    cues.add(Cue(range.first, range.second, cueText))
                }
            }
            pending = null
            textLines.clear()
        }
        for (rawLine in text.lineSequence()) {
            val line = rawLine.trim()
            val match = timing.find(line)
            when {
                match != null -> {
                    flush()
                    val g = match.groupValues
                    fun toUs(h: String, m: String, sec: String, ms: String): Long =
                        (((h.toLongOrNull() ?: 0L) * 3600 +
                            (m.toLongOrNull() ?: 0L) * 60 +
                            (sec.toLongOrNull() ?: 0L)) * 1_000_000L) +
                            (ms.toLongOrNull() ?: 0L) * 1_000L
                    pending = toUs(g[1], g[2], g[3], g[4]) to toUs(g[5], g[6], g[7], g[8])
                }
                line.isEmpty() -> flush()
                line == "WEBVTT" || line.startsWith("NOTE") ||
                    line.all { it.isDigit() } -> Unit
                pending != null -> textLines.add(line)
            }
        }
        flush()
        return cues.sortedBy { it.startUs }
    }

    private fun cleanCueText(raw: String): String = raw
        .replace(Regex("""\{[^}]*\}"""), "")
        .replace(Regex("""<[^>]+>"""), "")
        .replace("\\N", "\n")
        .replace("\\n", "\n")
        .replace("\\h", " ")
        .trim()

    private fun assTime(us: Long): String {
        val totalSeconds = us / 1_000_000.0
        val hours = (totalSeconds / 3600).toInt()
        val minutes = ((totalSeconds % 3600) / 60).toInt()
        val seconds = totalSeconds % 60
        return String.format(Locale.US, "%d:%02d:%05.2f", hours, minutes, seconds)
    }

    private fun cuesToAss(cues: List<Cue>, title: String): String = buildString {
        appendLine("[Script Info]")
        appendLine("Title: $title")
        appendLine("ScriptType: v4.00+")
        appendLine()
        appendLine("[V4+ Styles]")
        appendLine(
            "Format: Name, Fontname, Fontsize, PrimaryColour, SecondaryColour, " +
                "OutlineColour, BackColour, Bold, Italic, Underline, StrikeOut, " +
                "ScaleX, ScaleY, Spacing, Angle, BorderStyle, Outline, Shadow, " +
                "Alignment, MarginL, MarginR, MarginV, Encoding"
        )
        appendLine(
            "Style: Default,Arial,20,&H00FFFFFF,&H0000FFFF,&H00000000,&H00000000," +
                "0,0,0,0,100,100,0,0,1,2,0,2,10,10,10,1"
        )
        appendLine()
        appendLine("[Events]")
        appendLine(
            "Format: Layer, Start, End, Style, Name, MarginL, MarginR, MarginV, Effect, Text"
        )
        for (cue in cues) {
            val text = cue.text.replace("\n", "\\N")
            appendLine(
                "Dialogue: 0,${assTime(cue.startUs)},${assTime(cue.endUs)}," +
                    "Default,,0,0,0,,$text"
            )
        }
    }

    private class TrackSource(
        val extractor: MediaExtractor,
        val extractorTrack: Int,
        var muxerTrack: Int = -1,
        var nextPtsUs: Long = Long.MAX_VALUE,
        var finished: Boolean = false,
    )

    /**
     * Copy samples from [videoFile] (video + any muxed audio) and the
     * optional separate [audioFile] into an MP4 at [outFile], interleaved
     * by presentation time. No re-encode. When a separate audio file is
     * given, muxed audio in the video file (if any) is dropped so the
     * chosen audio wins.
     */
    private fun transmux(
        videoFile: File,
        audioFile: File?,
        outFile: File,
        cues: List<Cue> = emptyList(),
        onFraction: (Float) -> Unit,
    ) {
        val sources = mutableListOf<TrackSource>()
        val extractors = mutableListOf<MediaExtractor>()
        var muxer: MediaMuxer? = null
        try {
            val videoExtractor = MediaExtractor().also { extractors.add(it) }
            videoExtractor.setDataSource(videoFile.absolutePath)
            var hasVideo = false
            for (index in 0 until videoExtractor.trackCount) {
                val format = videoExtractor.getTrackFormat(index)
                val mime = format.getString(MediaFormat.KEY_MIME).orEmpty()
                val keep = mime.startsWith("video/") ||
                    (mime.startsWith("audio/") && audioFile == null)
                if (!keep) continue
                if (mime.startsWith("video/")) hasVideo = true
                videoExtractor.selectTrack(index)
                sources.add(TrackSource(videoExtractor, index))
            }
            if (!hasVideo) throw IOException("No video track found in this download.")

            if (audioFile != null) {
                val audioExtractor = MediaExtractor().also { extractors.add(it) }
                audioExtractor.setDataSource(audioFile.absolutePath)
                var addedAudio = false
                for (index in 0 until audioExtractor.trackCount) {
                    val format = audioExtractor.getTrackFormat(index)
                    val mime = format.getString(MediaFormat.KEY_MIME).orEmpty()
                    if (!mime.startsWith("audio/") || addedAudio) continue
                    audioExtractor.selectTrack(index)
                    sources.add(TrackSource(audioExtractor, index))
                    addedAudio = true
                }
                if (!addedAudio) throw IOException("No audio track found in this download.")
            }

            muxer = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            for (source in sources) {
                val format = source.extractor.getTrackFormat(source.extractorTrack)
                source.muxerTrack = try {
                    muxer.addTrack(format)
                } catch (e: Exception) {
                    throw IOException(
                        "This video format cannot be saved as MP4 on this device."
                    )
                }
                source.nextPtsUs = source.extractor.sampleTime
            }
            // Embedded subtitle track (tx3g). If this device's muxer
            // rejects it, export continues without embed — the .ass
            // sidecar is still saved next to the MP4.
            var subtitleTrack = -1
            if (cues.isNotEmpty()) {
                subtitleTrack = try {
                    val format = MediaFormat.createSubtitleFormat("text/3gpp", "und")
                    muxer.addTrack(format)
                } catch (e: Exception) {
                    -1
                }
            }
            // tx3g samples: cue text at start, empty sample at end.
            val subtitleSamples = if (subtitleTrack >= 0) {
                buildList {
                    for (cue in cues) {
                        add(cue.startUs to cue.text)
                        add(cue.endUs to "")
                    }
                }.sortedBy { it.first }
            } else {
                emptyList()
            }
            var subtitleIndex = 0

            muxer.start()

            val durationUs = sources.maxOfOrNull { source ->
                val format = source.extractor.getTrackFormat(source.extractorTrack)
                if (format.containsKey(MediaFormat.KEY_DURATION)) {
                    format.getLong(MediaFormat.KEY_DURATION)
                } else {
                    0L
                }
            } ?: 0L

            val buffer = ByteBuffer.allocate(4 * 1024 * 1024)
            val info = MediaCodec.BufferInfo()
            // Each extractor is advanced only when its current sample has
            // been written, but an extractor with several selected tracks
            // (muxed video+audio) serves them in file order — so track the
            // sample's owning source by extractor + track index.
            while (true) {
                // Embedded subtitle sample due before the next A/V sample?
                if (subtitleIndex < subtitleSamples.size) {
                    val nextAvPts = sources
                        .filter {
                            !it.finished &&
                                it.extractor.sampleTrackIndex == it.extractorTrack
                        }
                        .minOfOrNull { it.extractor.sampleTime }
                    val (cuePts, cueText) = subtitleSamples[subtitleIndex]
                    if (nextAvPts == null || cuePts <= nextAvPts) {
                        val textBytes = cueText.toByteArray(Charsets.UTF_8)
                        val sample = ByteBuffer.allocate(2 + textBytes.size)
                        sample.putShort(textBytes.size.toShort())
                        sample.put(textBytes)
                        sample.flip()
                        info.offset = 0
                        info.size = sample.remaining()
                        info.presentationTimeUs = cuePts.coerceAtLeast(0L)
                        info.flags = 0
                        runCatching {
                            muxer.writeSampleData(subtitleTrack, sample, info)
                        }
                        subtitleIndex++
                        continue
                    }
                }
                // Pick the source whose next sample is earliest. Sources
                // sharing one extractor share its next sample, so only
                // the one matching the extractor's current track can go.
                var best: TrackSource? = null
                for (source in sources) {
                    if (source.finished) continue
                    if (source.extractor.sampleTrackIndex != source.extractorTrack) continue
                    if (best == null || source.extractor.sampleTime < best.extractor.sampleTime) {
                        best = source
                    }
                }
                if (best == null) {
                    // Remaining sources belong to extractors whose current
                    // sample is an unselected track: advance those.
                    var advanced = false
                    for (extractor in extractors) {
                        val trackIndex = extractor.sampleTrackIndex
                        if (trackIndex >= 0 &&
                            sources.none {
                                it.extractor === extractor && it.extractorTrack == trackIndex
                            }
                        ) {
                            extractor.advance()
                            advanced = true
                        }
                    }
                    if (!advanced) break
                    continue
                }
                val extractor = best.extractor
                buffer.clear()
                val size = extractor.readSampleData(buffer, 0)
                if (size < 0) {
                    best.finished = true
                    extractor.advance()
                    continue
                }
                info.offset = 0
                info.size = size
                info.presentationTimeUs = extractor.sampleTime.coerceAtLeast(0L)
                info.flags = if (extractor.sampleFlags and
                    MediaExtractor.SAMPLE_FLAG_SYNC != 0
                ) {
                    MediaCodec.BUFFER_FLAG_KEY_FRAME
                } else {
                    0
                }
                muxer.writeSampleData(best.muxerTrack, buffer, info)
                if (durationUs > 0) {
                    onFraction(
                        (info.presentationTimeUs.toFloat() / durationUs)
                            .coerceIn(0f, 1f)
                    )
                }
                if (!extractor.advance()) {
                    // This extractor is done; mark all its sources finished.
                    sources.filter { it.extractor === extractor }
                        .forEach { it.finished = true }
                }
            }
            muxer.stop()
            if (outFile.length() == 0L) throw IOException("MP4 conversion produced an empty file.")
        } finally {
            runCatching { muxer?.release() }
            extractors.forEach { runCatching { it.release() } }
        }
    }
}
