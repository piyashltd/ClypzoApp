# Clypzo TV

Android TV / Google TV app for Clypzo. English UI, Android 7.0+ (minSdk 24),
package `com.clypzo.tv` so it installs beside the phone app.

Features: cinematic home with focus backdrop preview, Continue Watching,
Trending / Latest / Bangla Dubbed / Drama / Movies rows, details with
seasons and episodes, watchlist, TV keyboard search, settings, and a
remote-first Media3 player (quality, audio, subtitles, speed, next episode,
resume, auto-next).

The existing GitHub Actions workflow builds `assembleRelease` for every
module, so this app builds automatically. Its APK is copied next to the
phone APK as `clypzo-tv-release.apk` in the same Actions artifact.
