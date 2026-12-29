package com.clypzo.tv

import androidx.media3.common.C
import androidx.media3.common.PlaybackParameters
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import androidx.media3.ui.SubtitleView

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

    fun apply(player: ExoPlayer, defaults: PlayerDefaults) {
        player.playbackParameters = PlaybackParameters(defaults.speed)
        val maxHeight = when {
            defaults.dataSaver -> 480
            defaults.quality == "480p" -> 480
            defaults.quality == "720p" -> 720
            defaults.quality == "1080p" -> 1080
            else -> Int.MAX_VALUE
        }
        val builder = player.trackSelectionParameters.buildUpon()
            .setMaxVideoSize(Int.MAX_VALUE, maxHeight)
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
        view.resizeMode = when (defaults.aspectMode) {
            "Fill" -> AspectRatioFrameLayout.RESIZE_MODE_FILL
            "Zoom" -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
            else -> AspectRatioFrameLayout.RESIZE_MODE_FIT
        }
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

    /** Aspect choices shown in the player panel. */
    val aspectModes = listOf("Fit", "Fill", "Zoom")

    fun resizeMode(mode: String): Int = when (mode) {
        "Fill" -> AspectRatioFrameLayout.RESIZE_MODE_FILL
        "Zoom" -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
        else -> AspectRatioFrameLayout.RESIZE_MODE_FIT
    }
}
