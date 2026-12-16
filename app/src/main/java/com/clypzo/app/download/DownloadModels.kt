package com.clypzo.app.download

/**
 * One row shown on the Downloads screen.
 *
 * [state] is a Media3 `Download.STATE_*` value:
 * 0 = QUEUED, 1 = STOPPED (paused), 2 = DOWNLOADING, 3 = COMPLETED,
 * 4 = FAILED, 5 = REMOVING, 7 = RESTARTING.
 * [percent] is 0..100 (0 when unknown). [contentLength] is -1 when unknown.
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
)

/**
 * Everything needed to enqueue one download.
 *
 * [variantUrl] is the single-quality variant playlist chosen in
 * [DownloadSheet]; when null the [m3u8Url] itself is downloaded.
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
)
