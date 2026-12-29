# Clypzo TV

Android TV / Google TV app for Clypzo. English UI, Android 7.0+ (minSdk 24),
package `com.clypzo.tv` so it installs beside the phone app. Version 1.1.0.

Features: cinematic home with focus backdrop preview and Continue Watching;
separate Drama, Series, Movies and Anime sections; genre, audio, subtitle,
year, rating, quality and status filters; Latest, Popular, Top Rated, Year
and A-Z sorting; filtered TV keyboard search; My List filters, sorting,
remove and clear; playback defaults for quality, audio, subtitles, speed,
aspect ratio and subtitle size; data saver and low-RAM player buffering;
update check through `tv-update.json`; and a remote-first Media3 player
(quality, audio, subtitles, speed, aspect, next episode, resume, auto-next).

The existing GitHub Actions workflow builds `assembleRelease` for every
module when Actions is enabled. Its APK is copied next to the phone APK as
`clypzo-tv-release.apk` in the same Actions artifact.
