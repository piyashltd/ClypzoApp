package com.clypzo.app.download

import java.util.Locale

/**
 * One row shown on the Downloads screen.
 *
 * [state] is a Media3 `Download.STATE_*` value:
 * 0 = QUEUED, 1 = STOPPED (paused), 2 = DOWNLOADING, 3 = COMPLETED,
 * 4 = FAILED, 5 = REMOVING, 7 = RESTARTING.
 * [percent] is 0..100 (0 when unknown). [contentLength] is -1 when unknown.
 * [audioLanguages] / [subtitleLanguages] are display names (e.g. "Hindi",
 * "English") of every audio/subtitle rendition included in the download;
 * empty for legacy downloads made before rendition metadata existed.
 */
data class DownloadEntry(
    val id: String,
    val contentSlug: String,
    val title: String,
    val poster: String,
    val type: String,
    val season: Int?,
    val episode: Int?,
    val qualityLabel: String,
    val state: Int,
    val percent: Float,
    val bytesDownloaded: Long,
    val contentLength: Long,
    val audioLanguages: List<String> = emptyList(),
    val subtitleLanguages: List<String> = emptyList(),
    /** Admin-bound subtitles.json key ("" = unbound, title rule applies). */
    val subtitleKey: String = "",
)

/**
 * Everything needed to enqueue one download.
 *
 * [m3u8Url] is the master playlist and is what gets downloaded (with stream
 * keys selecting the chosen video quality plus ALL audio and subtitle
 * renditions). [variantUrl] is the single-quality variant playlist chosen in
 * [DownloadSheet]; it is now only a fallback used if preparing the master
 * playlist fails, so a download never breaks just because rendition
 * selection did. [qualityLabel] ("720p", "720p (2.5 Mbps)", "Original")
 * tells the engine which video variant to pick from the master.
 *
 * [audioLanguages] / [subtitleLanguages] are filled in by the repository
 * after the master playlist is prepared (display names, may be empty when
 * unknown). [downloadedViaMaster] records whether the cached download was
 * made from the master playlist (true) or from the variant fallback / a
 * legacy pre-rendition download (false); offline playback must open the
 * same URI that was downloaded, so the repository branches on this.
 */
data class DownloadRequestData(
    val contentSlug: String,
    val title: String,
    val poster: String,
    val type: String,
    val season: Int?,
    val episode: Int?,
    val m3u8Url: String,
    val qualityLabel: String,
    val variantUrl: String?,
    /** Episode title for the download sheet row ("" for movies/unknown). */
    val episodeTitle: String = "",
    /** Human duration from the API, e.g. "1h 5m" ("" when unknown). */
    val duration: String = "",
    /** Display names of audio renditions included in the download. */
    val audioLanguages: List<String> = emptyList(),
    /** Display names of subtitle renditions included in the download. */
    val subtitleLanguages: List<String> = emptyList(),
    /** True when downloaded from the master playlist with stream keys. */
    val downloadedViaMaster: Boolean = false,
    /** Chosen audio language; null=legacy all, ""=no separate audio. */
    val audioChoice: String? = null,
    /** Chosen subtitle language; null=legacy all, ""=none. */
    val subtitleChoice: String? = null,
    /** Admin-bound subtitles.json key ("" = unbound, title rule applies). */
    val subtitleKey: String = "",
)

/**
 * Human display name for one audio/subtitle rendition, from its HLS
 * `NAME` / Media3 format label and its language tag. Prefers a meaningful
 * name ("Hindi Dubbed"), otherwise the English name of the language
 * ("bn" -> "Bangla"/"Bengali" depending on the device ICU data).
 * Returns "" when neither is usable.
 */
internal fun renditionDisplayName(name: String?, language: String?): String {
    val cleanName = name?.trim().orEmpty()
    val cleanLanguage = language?.trim().orEmpty()
    if (cleanName.isNotEmpty() && !cleanName.equals(cleanLanguage, ignoreCase = true)) {
        return cleanName
    }
    if (cleanLanguage.isEmpty() || cleanLanguage.equals("und", ignoreCase = true)) {
        return cleanName
    }
    val display = try {
        Locale.forLanguageTag(cleanLanguage).getDisplayLanguage(Locale.ENGLISH)
    } catch (e: Exception) {
        ""
    }
    if (display.isBlank() || display.equals(cleanLanguage, ignoreCase = true)) {
        return cleanName.ifEmpty { cleanLanguage.uppercase(Locale.US) }
    }
    return display.replaceFirstChar { char ->
        if (char.isLowerCase()) char.titlecase(Locale.ENGLISH) else char.toString()
    }
}

/** De-duplicate display names case-insensitively, keeping first-seen order. */
internal fun distinctRenditionNames(names: List<String>): List<String> {
    val seen = mutableSetOf<String>()
    val result = mutableListOf<String>()
    for (name in names) {
        val clean = name.trim()
        if (clean.isEmpty()) continue
        if (seen.add(clean.lowercase(Locale.US))) result.add(clean)
    }
    return result
}

/**
 * Estimated bitrate for one audio rendition whose `EXT-X-MEDIA` entry has
 * no (non-standard) `BANDWIDTH` attribute. 128 kbps is the common AAC
 * stereo rate; 5.1 renditions are larger, plain stereo often smaller, so
 * this is a middle estimate, not a promise. At 128 kbps one audio track
 * adds ~57.6 MB per hour of content.
 */
internal const val ESTIMATED_AUDIO_BITRATE_BPS = 128_000L

/**
 * Estimated bitrate for one subtitle rendition with no `BANDWIDTH`.
 * WebVTT/SRT text is tiny next to video; 8 kbps (~3.6 MB per hour, per
 * track) is a generous upper estimate so the total never understates
 * subtitles by much even with many languages.
 */
internal const val ESTIMATED_SUBTITLE_BITRATE_BPS = 8_000L

/**
 * Audio/subtitle renditions declared in a master playlist (`EXT-X-MEDIA`),
 * with the bitrate they add to a download.
 *
 * Every rendition is included in the download (see
 * [DownloadEngine.prepareMasterDownload]), so the download size total is:
 * chosen video variant bitrate + [audioBitrateBps] + [subtitleBitrateBps],
 * all multiplied by the duration. [audioBitrateBps] / [subtitleBitrateBps]
 * sum EVERY `TYPE=AUDIO` / `TYPE=SUBTITLES` entry, using its `BANDWIDTH`
 * attribute when present and positive, otherwise
 * [ESTIMATED_AUDIO_BITRATE_BPS] / [ESTIMATED_SUBTITLE_BITRATE_BPS] per
 * track. This is deliberately conservative: if a packager already folded
 * the default audio into the variant `BANDWIDTH`, the estimate counts that
 * audio twice rather than understating the storage needed.
 *
 * [audioLanguages] / [subtitleLanguages] are display names de-duplicated
 * for chips (stereo + 5.1 Hindi shows one "Hindi" chip, while both tracks
 * still count towards [audioBitrateBps] and both are downloaded).
 * Closed captions (`TYPE=CLOSED-CAPTIONS`) are ignored: they are in-band
 * in the video segments, with no playlist of their own to download.
 */
internal data class RenditionTrack(val name: String, val bitrateBps: Long)

internal data class RenditionInfo(
    val audioTracks: List<RenditionTrack> = emptyList(),
    val subtitleTracks: List<RenditionTrack> = emptyList(),
    val audioLanguages: List<String> = emptyList(),
    val subtitleLanguages: List<String> = emptyList(),
    val audioTrackCount: Int = 0,
    val subtitleTrackCount: Int = 0,
    /** Sum of all audio rendition bitrates (declared or estimated). */
    val audioBitrateBps: Long = 0L,
    /** Sum of all subtitle rendition bitrates (declared or estimated). */
    val subtitleBitrateBps: Long = 0L,
) {
    /** Bitrate all included renditions add on top of the video variant. */
    val renditionBitrateBps: Long get() = audioBitrateBps + subtitleBitrateBps

    val hasAnyRendition: Boolean get() = audioTrackCount > 0 || subtitleTrackCount > 0
}

/**
 * Parse `EXT-X-MEDIA` audio/subtitle renditions from a master playlist,
 * e.g. `#EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="aud",NAME="Hindi",LANGUAGE="hi",URI="hi.m3u8"`.
 * Attribute order is arbitrary and quoted values may contain commas, so
 * each attribute is matched on its own; the `(?:^|,)` anchor also stops
 * `AVERAGE-BANDWIDTH` being mistaken for `BANDWIDTH`.
 */
internal fun parseMasterRenditions(playlist: String): RenditionInfo {
    val audioNames = mutableListOf<String>()
    val subtitleNames = mutableListOf<String>()
    val audioTracks = mutableListOf<RenditionTrack>()
    val subtitleTracks = mutableListOf<RenditionTrack>()
    var audioCount = 0
    var subtitleCount = 0
    var audioBitrateBps = 0L
    var subtitleBitrateBps = 0L
    for (rawLine in playlist.lines()) {
        val line = rawLine.trim()
        if (!line.startsWith("#EXT-X-MEDIA:")) continue
        val attrs = line.substringAfter(':', "")
        val type = Regex("""(?:^|,)TYPE=([^,]+)""")
            .find(attrs)?.groupValues?.get(1)?.trim()?.uppercase(Locale.US)
            ?: continue
        if (type != "AUDIO" && type != "SUBTITLES") continue
        val name = Regex("""(?:^|,)NAME="([^"]*)"""")
            .find(attrs)?.groupValues?.get(1)
        val language = Regex("""(?:^|,)LANGUAGE="([^"]*)"""")
            .find(attrs)?.groupValues?.get(1)
        // BANDWIDTH is not part of the EXT-X-MEDIA spec, but some
        // packagers emit it; use it when present, estimate otherwise.
        val declaredBitrate = Regex("""(?:^|,)BANDWIDTH=(\d+)""")
            .find(attrs)?.groupValues?.get(1)?.toLongOrNull()
            ?.takeIf { it > 0 }
        val displayName = renditionDisplayName(name, language)
        if (type == "AUDIO") {
            audioCount++
            audioBitrateBps += declaredBitrate ?: ESTIMATED_AUDIO_BITRATE_BPS
            if (displayName.isNotEmpty()) {
                audioNames.add(displayName)
                audioTracks.add(RenditionTrack(displayName, declaredBitrate ?: ESTIMATED_AUDIO_BITRATE_BPS))
            }
        } else {
            subtitleCount++
            subtitleBitrateBps += declaredBitrate ?: ESTIMATED_SUBTITLE_BITRATE_BPS
            if (displayName.isNotEmpty()) {
                subtitleNames.add(displayName)
                subtitleTracks.add(RenditionTrack(displayName, declaredBitrate ?: ESTIMATED_SUBTITLE_BITRATE_BPS))
            }
        }
    }
    return RenditionInfo(
        audioTracks = audioTracks,
        subtitleTracks = subtitleTracks,
        audioLanguages = distinctRenditionNames(audioNames),
        subtitleLanguages = distinctRenditionNames(subtitleNames),
        audioTrackCount = audioCount,
        subtitleTrackCount = subtitleCount,
        audioBitrateBps = audioBitrateBps,
        subtitleBitrateBps = subtitleBitrateBps,
    )
}

/**
 * Estimated download size for ONE episode/movie, split by component.
 * [totalBytes] is what episode rows, the sheet total, the Download button
 * and the storage check must use: video + ALL audio + ALL subtitles.
 */
internal data class DownloadSizeEstimate(
    val videoBytes: Long,
    val audioBytes: Long,
    val subtitleBytes: Long,
) {
    val totalBytes: Long get() = videoBytes + audioBytes + subtitleBytes
}

/**
 * Size estimate from bitrates and duration, or null when the video
 * bitrate or the duration is unknown (the sheet then shows no size
 * rather than inventing one).
 */
internal fun estimateDownloadSize(
    videoBitrateBps: Long?,
    audioBitrateBps: Long,
    subtitleBitrateBps: Long,
    durationSeconds: Double?,
): DownloadSizeEstimate? {
    if (videoBitrateBps == null || videoBitrateBps <= 0) return null
    if (durationSeconds == null || durationSeconds <= 0) return null
    fun bytesFor(bitrateBps: Long): Long =
        (bitrateBps.toDouble() * durationSeconds / 8.0).toLong()
    return DownloadSizeEstimate(
        videoBytes = bytesFor(videoBitrateBps),
        audioBytes = bytesFor(audioBitrateBps),
        subtitleBytes = bytesFor(subtitleBitrateBps),
    )
}
