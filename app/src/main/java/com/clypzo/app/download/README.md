# Player + download packages (v1)

Owned packages: `com.clypzo.app.player`, `com.clypzo.app.download`.
No Gradle/manifest/UI screens here — those belong to the app team.

## Contract

- `player.PlayerScreen(title, m3u8Url, downloadId, onBack)` — Media3 HLS
  player; pass a non-null `downloadId` for offline playback from the download
  cache.
- `download.DownloadRepository.get(context)` — `enqueue`, `enqueueSeason`,
  `entries: StateFlow<List<DownloadEntry>>`, `pause`, `resume`, `remove`.
- `download.DownloadsScreen(onPlay)` — tap a completed item to play it
  (caller opens `PlayerScreen` with `downloadId = entry.id`).
- `download.QualityPickerSheet(m3u8Url, onPick, onDismiss)` — caller owns
  visibility and must hide the sheet inside `onPick`/`onDismiss`.
- `download.ClypzoDownloadService` — declare in the manifest as
  `exported=false`, `foregroundServiceType="dataSync"`.

## Known v1 limits

- A downloaded variant playlist includes the audio/subtitles muxed into its
  segments. Separate-rendition audio/subtitles (`EXT-X-MEDIA`) may NOT be
  included in the download, so such streams can be silent offline.
- Downloading a master playlist (`variantUrl == null`, "Original") may pull
  more than one quality; prefer a picked variant.
- Downloads live in `filesDir/downloads` (Media3 `SimpleCache`,
  `NoOpCacheEvictor`) and are removed with the app.
- No download scheduler: downloads run whenever queued (max 2 parallel).
