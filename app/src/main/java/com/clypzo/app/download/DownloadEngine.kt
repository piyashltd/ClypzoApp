@file:OptIn(androidx.media3.common.util.UnstableApi::class)

package com.clypzo.app.download

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.TrackGroup
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.cache.NoOpCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.offline.DownloadHelper
import androidx.media3.exoplayer.offline.DownloadManager
import androidx.media3.exoplayer.offline.DownloadRequest
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.exoplayer.trackselection.MappingTrackSelector.MappedTrackInfo
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs

/** User-Agent sent for playlist/segment requests (player, downloads, quality probe). */
internal const val CLYPZO_USER_AGENT = "Clypzo/1.0 (Android)"

/**
 * A master-playlist download ready to enqueue: [downloadRequest] points at
 * the master playlist and its stream keys select the chosen video quality
 * plus every audio and subtitle rendition, so all of them land in the
 * download cache. [audioLanguages] / [subtitleLanguages] are the display
 * names of the included renditions, for metadata/UI.
 */
internal data class MasterDownloadPlan(
    val downloadRequest: DownloadRequest,
    val audioLanguages: List<String>,
    val subtitleLanguages: List<String>,
)

/**
 * Process-wide singletons for offline downloads.
 *
 * There must be exactly ONE [SimpleCache] per directory per process (a second
 * instance on the same folder throws), and the [DownloadManager] used by
 * [ClypzoDownloadService], [DownloadRepository] and offline playback in the
 * player must all share that cache — so everything goes through here.
 *
 * Downloads are prepared from the MASTER playlist (see
 * [prepareMasterDownload]): the resulting request carries stream keys for
 * the chosen video variant and for ALL `EXT-X-MEDIA` audio/subtitle
 * renditions, so offline playback can switch audio/subtitles. Downloading
 * a variant playlist directly (the old behaviour) lost those renditions;
 * it remains only as a fallback when master preparation fails.
 */
internal object DownloadEngine {

    private var cache: SimpleCache? = null
    private var manager: DownloadManager? = null

    @Synchronized
    fun downloadCache(context: Context): SimpleCache {
        ensure(context)
        return cache!!
    }

    @Synchronized
    fun downloadManager(context: Context): DownloadManager {
        ensure(context)
        return manager!!
    }

    private fun ensure(context: Context) {
        if (manager != null) return
        val appContext = context.applicationContext
        val databaseProvider = StandaloneDatabaseProvider(appContext)
        val downloadDir = File(appContext.filesDir, "downloads")
        if (!downloadDir.exists()) downloadDir.mkdirs()
        val simpleCache = SimpleCache(downloadDir, NoOpCacheEvictor(), databaseProvider)
        cache = simpleCache
        val downloadManager = DownloadManager(
            appContext,
            databaseProvider,
            simpleCache,
            httpDataSourceFactory(),
            Executors.newFixedThreadPool(4),
        )
        downloadManager.maxParallelDownloads = 2
        manager = downloadManager
    }

    /** Shared HTTP factory (cross-protocol redirects on: CDNs often 302 http<->https). */
    fun httpDataSourceFactory(): DefaultHttpDataSource.Factory =
        DefaultHttpDataSource.Factory()
            .setUserAgent(CLYPZO_USER_AGENT)
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(15_000)
            .setReadTimeoutMs(30_000)

    /**
     * Stable download id for one piece of content at one quality, so enqueueing
     * the same episode+quality twice maps to the same Media3 download instead
     * of creating a duplicate. Unchanged by the master-playlist switch, so
     * existing downloads keep their identity.
     */
    fun stableId(request: DownloadRequestData): String {
        val raw = buildString {
            append(request.contentSlug)
            append('|')
            append(request.season?.toString() ?: "")
            append('|')
            append(request.episode?.toString() ?: "")
            append('|')
            append(request.qualityLabel)
        }
        val digest = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { byte -> "%02x".format(byte.toInt() and 0xFF) }.take(32)
    }

    /**
     * Prepare a download of [request]'s master playlist ([DownloadRequestData.m3u8Url])
     * selecting the video quality named by [DownloadRequestData.qualityLabel]
     * plus ALL audio and subtitle renditions.
     *
     * [onResult] is invoked exactly once, on the main thread, with the plan,
     * or with null if anything fails (network, parse, no video track,
     * timeout) — the caller then falls back to the variant-playlist download
     * so downloads never break because of rendition selection.
     *
     * Media3 1.4.1 API notes: `DownloadHelper.Factory` does not exist yet in
     * 1.4.1, so the static `forMediaItem(mediaItem, trackSelectionParameters,
     * renderersFactory, dataSourceFactory)` overload is used (deprecated in
     * later versions, still present). The initial parameters only drive the
     * helper's default selection, which is cleared and replaced below.
     */
    fun prepareMasterDownload(
        context: Context,
        request: DownloadRequestData,
        id: String,
        onResult: (MasterDownloadPlan?) -> Unit,
    ) {
        val appContext = context.applicationContext
        val mainHandler = Handler(Looper.getMainLooper())
        val finished = AtomicBoolean(false)

        val helper: DownloadHelper? = try {
            val mediaItem = MediaItem.Builder()
                .setUri(request.m3u8Url)
                .setMimeType(MimeTypes.APPLICATION_M3U8)
                .build()
            val initialParameters = DefaultTrackSelector.Parameters.Builder(appContext).apply {
                setForceHighestSupportedBitrate(true)
                setExceedRendererCapabilitiesIfNecessary(true)
                setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, false)
                setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, false)
                setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
            }.build()
            DownloadHelper.forMediaItem(
                mediaItem,
                initialParameters,
                DefaultRenderersFactory(appContext),
                httpDataSourceFactory(),
            )
        } catch (e: Exception) {
            null
        }
        if (helper == null) {
            mainHandler.post { onResult(null) }
            return
        }

        fun finish(plan: MasterDownloadPlan?) {
            if (!finished.compareAndSet(false, true)) return
            mainHandler.removeCallbacksAndMessages(helper)
            try {
                helper.release()
            } catch (ignored: Exception) {
            }
            onResult(plan)
        }

        // A master playlist fetch should take seconds; if it hangs, fall
        // back to the variant download instead of stalling the queue.
        mainHandler.postAtTime(
            { finish(null) },
            helper,
            android.os.SystemClock.uptimeMillis() + PREPARE_TIMEOUT_MS,
        )

        // DownloadHelper.prepare must run on a thread with a Looper (its
        // callbacks are delivered there); the main thread is the safe one.
        mainHandler.post {
            if (finished.get()) return@post
            try {
                helper.prepare(object : DownloadHelper.Callback {
                    override fun onPrepared(downloadHelper: DownloadHelper) {
                        val plan = try {
                            buildMasterPlan(appContext, downloadHelper, request, id)
                        } catch (e: Exception) {
                            null
                        }
                        finish(plan)
                    }

                    override fun onPrepareError(
                        downloadHelper: DownloadHelper,
                        e: IOException,
                    ) {
                        finish(null)
                    }
                })
            } catch (e: Exception) {
                finish(null)
            }
        }
    }

    private const val PREPARE_TIMEOUT_MS = 30_000L

    /** One selectable track: its group, index in the group, and format. */
    private data class TrackCandidate(
        val group: TrackGroup,
        val indexInGroup: Int,
        val format: Format,
    )

    /**
     * Replace the helper's default selection with: the single chosen video
     * variant + every audio rendition track + every subtitle rendition
     * track, one `addTrackSelection` call per track (each call appends a
     * selection, and `getDownloadRequest` turns all of them into stream
     * keys). Returns null when no video track can be selected, so the
     * caller falls back instead of downloading audio-only content.
     */
    private fun buildMasterPlan(
        context: Context,
        helper: DownloadHelper,
        request: DownloadRequestData,
        id: String,
    ): MasterDownloadPlan? {
        if (helper.periodCount <= 0) return null
        val targetHeight = Regex("""(\d{3,4})\s*p\b""")
            .find(request.qualityLabel)?.groupValues?.get(1)?.toIntOrNull()
        val targetBitrate = Regex("""([0-9]+(?:\.[0-9]+)?)\s*Mbps""")
            .find(request.qualityLabel)?.groupValues?.get(1)?.toDoubleOrNull()
            ?.let { (it * 1_000_000).toLong() }

        val audioNames = mutableListOf<String>()
        val subtitleNames = mutableListOf<String>()
        var selectedVideo = false
        var selectedTrackCount = 0

        for (periodIndex in 0 until helper.periodCount) {
            val trackInfo = helper.getMappedTrackInfo(periodIndex)
            val videoCandidates = collectTracks(trackInfo, C.TRACK_TYPE_VIDEO)
                .filter { isVideoFormat(it.format) }
            if (videoCandidates.isEmpty()) return null
            val chosenVideo = chooseVideoVariant(videoCandidates, targetHeight, targetBitrate)

            // Groups the video renderer sees. An audio/text "track" that is
            // really one of these groups is muxed into the variant segments
            // (selecting every such track would download every quality);
            // its audio/subtitles already arrive with the chosen variant.
            val videoGroups = collectGroups(trackInfo, C.TRACK_TYPE_VIDEO)
            val audioTracks = collectTracks(trackInfo, C.TRACK_TYPE_AUDIO)
                .filter { candidate ->
                    videoGroups.none { isSameGroup(it, candidate.group) } &&
                        isAudioRenditionFormat(candidate.format)
                }
            val textTracks = collectTracks(trackInfo, C.TRACK_TYPE_TEXT)
                .filter { candidate ->
                    videoGroups.none { isSameGroup(it, candidate.group) } &&
                        isSubtitleRenditionFormat(candidate.format)
                }

            // Only the chosen audio (best single track of that language);
            // null = legacy download, keep every rendition as before.
            val chosenAudio = when (val choice = request.audioChoice) {
                null -> audioTracks
                "" -> emptyList()
                else -> listOfNotNull(
                    audioTracks.filter {
                        renditionDisplayName(it.format.label, it.format.language)
                            .equals(choice, ignoreCase = true)
                    }.maxByOrNull { it.format.bitrate }
                        ?: audioTracks.maxByOrNull { it.format.bitrate }
                )
            }
            val chosenText = when (val choice = request.subtitleChoice) {
                null -> textTracks
                "" -> emptyList()
                else -> listOfNotNull(
                    textTracks.firstOrNull {
                        renditionDisplayName(it.format.label, it.format.language)
                            .equals(choice, ignoreCase = true)
                    }
                )
            }
            helper.clearTrackSelections(periodIndex)
            addSingleTrackSelection(context, helper, periodIndex, C.TRACK_TYPE_VIDEO, chosenVideo)
            selectedVideo = true
            selectedTrackCount++
            for (audio in chosenAudio) {
                addSingleTrackSelection(context, helper, periodIndex, C.TRACK_TYPE_AUDIO, audio)
                audioNames.add(renditionDisplayName(audio.format.label, audio.format.language))
                selectedTrackCount++
            }
            // Subtitle guarantee: EVERY text rendition track gets its own
            // selection with TRACK_TYPE_TEXT explicitly enabled (see
            // addSingleTrackSelection), so getDownloadRequest below emits
            // a stream key for each subtitle playlist and the subtitle
            // segments land in the download cache alongside video/audio.
            for (text in chosenText) {
                addSingleTrackSelection(context, helper, periodIndex, C.TRACK_TYPE_TEXT, text)
                subtitleNames.add(renditionDisplayName(text.format.label, text.format.language))
                selectedTrackCount++
            }
        }
        if (!selectedVideo) return null

        val rawRequest = helper.getDownloadRequest(id, null)
        val streamKeys = rawRequest.streamKeys.distinct()
        if (streamKeys.isEmpty()) return null
        // Normally streamKeys.size == selectedTrackCount (one key per
        // selected video/audio/subtitle track; identical keys can only
        // collapse when two selections resolve to the same rendition).
        // Even if a key were dropped, this master request still carries
        // at least the chosen video plus the renditions that did resolve,
        // which is strictly better than the variant-playlist fallback
        // (no separate audio/subtitles at all) — so the plan is kept.
        check(selectedTrackCount > 0)
        // Rebuild to de-duplicate stream keys and pin the HLS mime type;
        // uri/id stay exactly what the helper produced (master playlist,
        // stable id), so cache keys match offline playback of the master.
        val downloadRequest = DownloadRequest.Builder(id, rawRequest.uri)
            .setMimeType(MimeTypes.APPLICATION_M3U8)
            .setStreamKeys(streamKeys)
            .build()
        return MasterDownloadPlan(
            downloadRequest = downloadRequest,
            audioLanguages = distinctRenditionNames(audioNames),
            subtitleLanguages = distinctRenditionNames(subtitleNames),
        )
    }

    /**
     * Add a selection containing exactly [candidate] for [trackType], with
     * every other track type disabled so the selector cannot pull in extra
     * tracks. `setExceedRendererCapabilitiesIfNecessary` keeps a chosen
     * quality/rendition downloadable even if this device has no decoder for
     * it (e.g. an AC-3 audio rendition), matching the old variant download
     * which fetched segments regardless of decoder support.
     */
    private fun addSingleTrackSelection(
        context: Context,
        helper: DownloadHelper,
        periodIndex: Int,
        trackType: Int,
        candidate: TrackCandidate,
    ) {
        val builder = DefaultTrackSelector.Parameters.Builder(context)
        builder.setForceHighestSupportedBitrate(true)
        builder.setExceedRendererCapabilitiesIfNecessary(true)
        // Only the requested type is enabled; in particular a subtitle
        // selection passes setTrackTypeDisabled(TRACK_TYPE_TEXT, false),
        // so text renditions are never filtered out of the download.
        builder.setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, trackType != C.TRACK_TYPE_VIDEO)
        builder.setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, trackType != C.TRACK_TYPE_AUDIO)
        builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, trackType != C.TRACK_TYPE_TEXT)
        builder.setTrackTypeDisabled(C.TRACK_TYPE_METADATA, trackType != C.TRACK_TYPE_METADATA)
        builder.setTrackTypeDisabled(C.TRACK_TYPE_IMAGE, trackType != C.TRACK_TYPE_IMAGE)
        builder.setOverrideForType(
            TrackSelectionOverride(candidate.group, candidate.indexInGroup)
        )
        helper.addTrackSelection(periodIndex, builder.build())
    }

    private fun collectGroups(trackInfo: MappedTrackInfo, trackType: Int): List<TrackGroup> {
        val groups = mutableListOf<TrackGroup>()
        for (rendererIndex in 0 until trackInfo.rendererCount) {
            if (trackInfo.getRendererType(rendererIndex) != trackType) continue
            val trackGroups = trackInfo.getTrackGroups(rendererIndex)
            for (groupIndex in 0 until trackGroups.length) {
                groups.add(trackGroups.get(groupIndex))
            }
        }
        return groups
    }

    private fun collectTracks(trackInfo: MappedTrackInfo, trackType: Int): List<TrackCandidate> {
        val candidates = mutableListOf<TrackCandidate>()
        for (group in collectGroups(trackInfo, trackType)) {
            for (index in 0 until group.length) {
                candidates.add(TrackCandidate(group, index, group.getFormat(index)))
            }
        }
        return candidates
    }

    /**
     * True when [first] and [second] describe the same underlying group
     * (e.g. the variant group surfaced to both the video and audio
     * renderers for muxed audio). Reference equality first; otherwise a
     * non-blank group id plus identical format ids.
     */
    private fun isSameGroup(first: TrackGroup, second: TrackGroup): Boolean {
        if (first === second) return true
        if (first.length != second.length) return false
        if (first.id.isNotBlank() && first.id == second.id) return true
        for (index in 0 until first.length) {
            val firstId = first.getFormat(index).id ?: return false
            val secondId = second.getFormat(index).id ?: return false
            if (firstId != secondId) return false
        }
        return first.length > 0
    }

    private fun isVideoFormat(format: Format): Boolean {
        if (format.height > 0 || format.width > 0) return true
        val mimeType = format.sampleMimeType
        if (mimeType != null) return mimeType.startsWith("video/")
        // No dimensions/mime: a variant whose master entry had neither
        // RESOLUTION nor CODECS. Treat as video unless codecs prove it is
        // audio-only; picking it is still better than no download.
        return !hasOnlyAudioCodecs(format.codecs)
    }

    /**
     * A separate audio rendition (`EXT-X-MEDIA TYPE=AUDIO` with its own
     * playlist), as opposed to audio muxed into a video variant. Muxed
     * variant formats carry video dimensions/codecs; rendition formats do
     * not (their sample mime type is often unset, only codecs/label/
     * language are known).
     */
    private fun isAudioRenditionFormat(format: Format): Boolean {
        if (format.height > 0 || format.width > 0) return false
        val mimeType = format.sampleMimeType
        if (mimeType != null && mimeType.startsWith("video/")) return false
        if (hasVideoCodec(format.codecs)) return false
        return true
    }

    /**
     * A separate subtitle rendition (`EXT-X-MEDIA TYPE=SUBTITLES`).
     * In-band closed captions (CEA-608/708) are excluded: they have no
     * playlist of their own and already travel inside the video segments.
     */
    private fun isSubtitleRenditionFormat(format: Format): Boolean {
        if (format.height > 0 || format.width > 0) return false
        val mimeType = format.sampleMimeType ?: return true
        if (mimeType.startsWith("video/") || mimeType.startsWith("audio/")) return false
        if (mimeType == MimeTypes.APPLICATION_CEA608 ||
            mimeType == MimeTypes.APPLICATION_CEA708
        ) {
            return false
        }
        return true
    }

    private fun codecTokens(codecs: String?): List<String> =
        codecs?.split(',')?.map { it.trim().lowercase() }?.filter { it.isNotEmpty() }
            ?: emptyList()

    private fun hasVideoCodec(codecs: String?): Boolean =
        codecTokens(codecs).any { token ->
            VIDEO_CODEC_PREFIXES.any { prefix -> token.startsWith(prefix) }
        }

    private fun hasOnlyAudioCodecs(codecs: String?): Boolean {
        val tokens = codecTokens(codecs)
        return tokens.isNotEmpty() && tokens.none { token ->
            VIDEO_CODEC_PREFIXES.any { prefix -> token.startsWith(prefix) }
        }
    }

    private val VIDEO_CODEC_PREFIXES = listOf(
        "avc", "hev", "hvc", "vp8", "vp9", "av01", "mp4v", "h264", "h265",
    )

    /**
     * Pick the variant closest to the quality the user chose: nearest
     * height first (ties broken by nearest bitrate when the label carried
     * one, else highest bitrate), nearest bitrate when only that is known,
     * otherwise ("Original") the highest variant.
     */
    private fun chooseVideoVariant(
        candidates: List<TrackCandidate>,
        targetHeight: Int?,
        targetBitrate: Long?,
    ): TrackCandidate {
        val comparator = when {
            targetHeight != null -> compareBy<TrackCandidate> { candidate ->
                val height = candidate.format.height
                if (height > 0) abs(height - targetHeight) else Int.MAX_VALUE
            }.thenBy { candidate ->
                val bitrate = candidate.format.bitrate
                when {
                    targetBitrate != null && bitrate > 0 -> abs(bitrate - targetBitrate)
                    targetBitrate != null -> Long.MAX_VALUE
                    else -> -(bitrate.toLong())
                }
            }
            targetBitrate != null -> compareBy<TrackCandidate> { candidate ->
                val bitrate = candidate.format.bitrate
                if (bitrate > 0) abs(bitrate - targetBitrate) else Long.MAX_VALUE
            }.thenByDescending { it.format.height }
            else -> compareByDescending<TrackCandidate> { it.format.height }
                .thenByDescending { it.format.bitrate }
        }
        return candidates.sortedWith(comparator).first()
    }
}
