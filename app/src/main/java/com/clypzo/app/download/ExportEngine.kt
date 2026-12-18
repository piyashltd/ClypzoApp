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

    /** Suggested file name for [entry], e.g. "Show S01 E05 - Clypzo.mp4". */
    fun fileNameFor(entry: DownloadEntry): String {
        val clean = entry.title.replace(Regex("""[\\/:*?"<>|]"""), " ")
            .replace(Regex("""\s+"""), " ").trim().ifBlank { "Clypzo" }
        val episodePart = if (entry.season != null && entry.episode != null) {
            String.format(Locale.US, " S%02d E%02d", entry.season, entry.episode)
        } else {
            ""
        }
        return "$clean$episodePart - Clypzo.mp4"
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
            transmux(videoFile, audioFile, mp4File) { fraction ->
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
