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
