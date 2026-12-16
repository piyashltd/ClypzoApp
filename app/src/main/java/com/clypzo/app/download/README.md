# Player + download packages

Owned packages: `com.clypzo.app.player`, `com.clypzo.app.download`.
No Gradle/manifest/UI screens here — those belong to the app team.

## Contract

- `player.PlayerScreen(title, m3u8Url, downloadId, onBack)` — Media3 HLS
  player; pass a non-null `downloadId` for offline playback from the download
  cache.
- `download.DownloadRepository.get(context)` — `enqueue`, `enqueueSeason`,
  `entries: StateFlow<List<DownloadEntry>>`, `pause`, `resume`, `remove`.
  `DownloadEntry` also carries `audioLanguages` / `subtitleLanguages`
  display names of the renditions included in the download.
- `download.DownloadsScreen(onPlay)` — tap a completed item to play it
  (caller opens `PlayerScreen` with `downloadId = entry.id`).
- `download.DownloadSheet(...)` — caller owns visibility; `onDownload`
  signature unchanged by the rendition work.
- `download.ClypzoDownloadService` — declare in the manifest as
  `exported=false`, `foregroundServiceType="dataSync"`.

## How downloads include audio/subtitle renditions

Downloads are prepared from the MASTER playlist, not the variant playlist:
`DownloadEngine.prepareMasterDownload` runs Media3 `DownloadHelper.prepare`
on `m3u8Url`, clears the default selection, then adds one track selection
for the chosen video quality (closest height/bitrate to the quality label;
"Original" = highest variant) and one for EVERY audio rendition track and
EVERY subtitle rendition track. `getDownloadRequest(stableId, null)` turns
those into stream keys on a request whose URI is the master playlist, so
the cache contains the master, the chosen variant, and all rendition
playlists/segments. In-band closed captions (CEA-608/708) are not selected
separately — they travel inside the video segments. Audio muxed into the
variant is likewise already included and is not selected per-variant.

Preparation is asynchronous and sequential (one master fetch at a time,
30s timeout). If it fails for any reason, the repository falls back to the
old variant-playlist download, so downloads never break because of
rendition selection; such a download may lack separate renditions.

Offline playback (player team): for a download id, open
`DownloadRepository.downloadedUriFor(id)` (master URI for rendition-aware
downloads, variant URI for fallback/legacy ones) AND apply
`DownloadRepository.downloadedStreamKeysFor(id)` via
`MediaItem.Builder.setStreamKeys(...)`. Without the stream keys the
player's track selector may pick a variant/rendition that was not
downloaded. With them, audio/subtitle switching works offline from cache.

## Known limits

- Downloads completed before this change are variant-only (possibly silent
  offline for separate-rendition streams) and are NOT re-downloaded
  automatically; delete and re-download to get all renditions. Their
  offline playback still uses the variant URI.
- The quality sheet's size estimate covers the video variant only;
  separate audio renditions add a little on top.
- Downloads live in `filesDir/downloads` (Media3 `SimpleCache`,
  `NoOpCacheEvictor`) and are removed with the app.
- No download scheduler: downloads run whenever queued (max 2 parallel).
