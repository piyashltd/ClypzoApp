package com.clypzo.tv

import androidx.media3.common.C
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import java.util.Locale

data class PlayerDefaults(
    val quality: String,
    val audio: String,
    val subtitle: String,
    val speed: Float,
    val aspectMode: String,
    val subtitleSize: String,
    val dataSaver: Boolean,
    val lowRam: Boolean,
) {
    companion object {
        fun from(store: Store): PlayerDefaults = PlayerDefaults(
            quality = store.defaultQuality,
            audio = store.defaultAudio,
            subtitle = store.defaultSubtitle,
            speed = store.defaultSpeed,
            aspectMode = store.aspectMode,
            subtitleSize = store.subtitleSize,
            dataSaver = store.dataSaver,
            lowRam = store.lowRam,
        )
    }
}

object PlayerOptions {
    private val languageCodes = mapOf(
        "Bengali" to "ben",
        "Hindi" to "hin",
        "English" to "eng",
        "Korean" to "kor",
        "Telugu" to "tel",
    )

    /** Aspect choices shown in the player settings panel. */
    val aspectModes = listOf("Fit", "Fill", "Zoom")

    /** Playback speeds shown in the player settings panel. */
    val speedOptions = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f)

    fun apply(player: ExoPlayer, defaults: PlayerDefaults) {
        setSpeed(player, defaults.speed)
        val builder = player.trackSelectionParameters.buildUpon()
            .setMaxVideoSize(Int.MAX_VALUE, maxHeight(defaults))
        languageCodes[defaults.audio]?.let { builder.setPreferredAudioLanguage(it) }
        when (defaults.subtitle) {
            "Off" -> builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
            "Auto" -> builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
            else -> {
                builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                languageCodes[defaults.subtitle]?.let { builder.setPreferredTextLanguage(it) }
            }
        }
        player.trackSelectionParameters = builder.build()
    }

    fun configureView(view: PlayerView, defaults: PlayerDefaults) {
        view.resizeMode = resizeMode(defaults.aspectMode)
        // The Compose overlay draws its own buffering spinner.
        view.setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER)
        view.subtitleView?.setFixedTextSize(
            android.util.TypedValue.COMPLEX_UNIT_SP,
            when (defaults.subtitleSize) {
                "Small" -> 18f
                "Large" -> 30f
                else -> 24f
            },
        )
        view.subtitleView?.setApplyEmbeddedStyles(true)
        view.subtitleView?.setApplyEmbeddedFontSizes(false)
    }

    fun resizeMode(mode: String): Int = when (mode) {
        "Fill" -> AspectRatioFrameLayout.RESIZE_MODE_FILL
        "Zoom" -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
        else -> AspectRatioFrameLayout.RESIZE_MODE_FIT
    }

    // ---- In-player selections (settings panel) ----

    /**
     * Picks a video track, or Auto when [group] is null. An explicit pick
     * lifts the default-quality/data-saver height cap so the chosen quality
     * can actually play; Auto restores the cap from [defaults].
     */
    fun selectQuality(player: ExoPlayer, defaults: PlayerDefaults, group: Tracks.Group?, index: Int) {
        val builder = player.trackSelectionParameters.buildUpon()
        if (group == null) {
            builder.clearOverridesOfType(C.TRACK_TYPE_VIDEO)
            builder.setMaxVideoSize(Int.MAX_VALUE, maxHeight(defaults))
        } else {
            builder.setMaxVideoSize(Int.MAX_VALUE, Int.MAX_VALUE)
            builder.setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, listOf(index)))
        }
        player.trackSelectionParameters = builder.build()
    }

    fun selectAudio(player: ExoPlayer, group: Tracks.Group, index: Int) {
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, listOf(index)))
            .build()
    }

    /** Picks a subtitle track, or turns subtitles off when [group] is null. */
    fun selectSubtitle(player: ExoPlayer, group: Tracks.Group?, index: Int) {
        val builder = player.trackSelectionParameters.buildUpon()
        if (group == null) {
            builder.clearOverridesOfType(C.TRACK_TYPE_TEXT)
            builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
        } else {
            builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
            builder.setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, listOf(index)))
        }
        player.trackSelectionParameters = builder.build()
    }

    /** CC-button toggle: disabling keeps the preferred language for re-enable. */
    fun setSubtitlesEnabled(player: ExoPlayer, enabled: Boolean) {
        val builder = player.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, !enabled)
        if (enabled) builder.clearOverridesOfType(C.TRACK_TYPE_TEXT)
        player.trackSelectionParameters = builder.build()
    }

    fun setSpeed(player: ExoPlayer, speed: Float) {
        player.playbackParameters = PlaybackParameters(speed)
    }

    // ---- Labels ----

    fun speedLabel(speed: Float): String = when {
        speed == 1f -> "Normal"
        speed % 1f == 0f -> "${speed.toInt()}x"
        else -> "${speed.toString().trimEnd('0')}x"
    }

    /** Standard quality bucket (270/360/480/540/720/1080/1440/2160) for a size. */
    fun qualityLabel(width: Int, height: Int): String {
        val bucket = when {
            width >= 3200 || height >= 1600 -> 2160
            width >= 2200 || height >= 1200 -> 1440
            width >= 1700 || height >= 900 -> 1080
            width >= 1100 || height >= 620 -> 720
            width >= 850 || height >= 500 -> 540
            width >= 640 || height >= 400 -> 480
            width >= 480 || height >= 320 -> 360
            width > 0 || height > 0 -> 270
            else -> 0
        }
        return if (bucket > 0) "${bucket}p" else "Video"
    }

    /** Track display name: stream label first, then language name, then [fallback]. */
    fun languageLabel(label: String?, language: String?, fallback: String): String {
        if (!label.isNullOrBlank()) return label
        val code = language?.takeIf { it.isNotBlank() && !it.equals("und", ignoreCase = true) }
            ?: return fallback
        val name = runCatching { Locale(code).getDisplayLanguage(Locale.ENGLISH) }.getOrNull()
        return if (name.isNullOrBlank() || name.equals(code, ignoreCase = true)) {
            code.uppercase(Locale.ENGLISH)
        } else {
            name.replaceFirstChar { it.titlecase(Locale.ENGLISH) }
        }
    }

    fun channelLabel(channelCount: Int): String? = when (channelCount) {
        1 -> "Mono"
        2 -> "Stereo"
        6 -> "5.1"
        8 -> "7.1"
        in 3..16 -> "$channelCount channels"
        else -> null
    }

    private fun maxHeight(defaults: PlayerDefaults): Int = when {
        defaults.dataSaver -> 480
        defaults.quality == "480p" -> 480
        defaults.quality == "720p" -> 720
        defaults.quality == "1080p" -> 1080
        else -> Int.MAX_VALUE
    }
}
