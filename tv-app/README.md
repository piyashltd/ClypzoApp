# Clypzo TV

Android TV / Google TV app for Clypzo. English UI, Android 7.0+ (minSdk 24),
package `com.clypzo.tv` so it installs beside the phone app. Version 1.1.0.

Features: cinematic home with focus backdrop preview; Home rows in order
Continue Watching, Browse by OTT (Netflix, Prime Video, Hoichoi, Chorki,
Bongo, Disney+ Hotstar, Zee5, SonyLIV, Hulu, Max, Apple TV+, Crunchyroll),
Latest Movies, Latest Drama, Latest Series, Latest Anime and Bangla
Dubbed, each horizontal with See All; separate Drama, Series, Movies and
Anime tabs with type sections (Korean/Chinese/Japanese/Turkish/Bengali
Drama; Bengali Movies, Bangla Dubbed, Bollywood, South Indian, Hollywood;
etc.); one Filter button opening a panel (audio, subtitles, genre, year,
rating, sort) instead of always-visible filters; no poster quality badge;
uniform episode cards (Episode X / Show Name S0X / Duration); TV keyboard
search; My List; playback defaults; data saver and low-RAM buffering;
update check through `tv-update.json`; and a remote-first Media3 player
(quality, audio, subtitles, speed, aspect, next episode, resume,
auto-next).

Browse state (tab, section, filter, scroll position, focused card,
loaded items) is kept in a root-level cache, so Back from Detail, Player
or See All returns to exactly where you were with no reload or refetch.

## Changing sections without an app update

Edit `tv-sections.json` in the repo root on the `main` branch. The app
fetches it from GitHub on launch (bundled copy in
`tv-app/src/main/assets/tv-sections.json` plus the last good remote copy
are the fallbacks, so it also works offline):

- `tabs.drama` / `tabs.series` / `tabs.movies` / `tabs.anime`: section
  chips per tab. Each entry: `id`, `title` (label shown), `tags`
  (catalog tag ids; a title matching ANY listed tag is included),
  `filter` (special server filter instead of tags: `bangla-dubbed` =
  only titles tagged `bangla-dub`/`bangla-dubbed`, never Bangla audio
  alone; `bangla-movies` = Bangla-audio movies), `order` (lower first),
  `enabled` (`false` hides the section).
- `homeRows`: Home rows in order. `kind` is `continue` (Continue
  Watching), `ott` (Browse by OTT), `type` (latest of `type`), `tag`,
  `filter`, `latest` or `trending`; plus `title`, `order`, `enabled`,
  `limit`.
- `ott`: Browse-by-OTT platforms. Each entry: `name`, `tag` or `tags`
  (catalog tag ids for that platform), `logo` (image URL; blank shows a
  name tile), `order`, `enabled`.

A part that is missing or empty in the remote file falls back to the
bundled defaults for that part only.

The existing GitHub Actions workflow builds `assembleRelease` for every
module when Actions is enabled. Its APK is copied next to the phone APK as
`clypzo-tv-release.apk` in the same Actions artifact.
