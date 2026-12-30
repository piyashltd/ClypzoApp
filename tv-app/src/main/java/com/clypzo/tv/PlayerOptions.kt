package com.clypzo.tv

import android.graphics.Typeface
import android.view.View
import androidx.media3.common.C
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.PlayerView
import java.util.Locale

data class PlayerDefaults(
    val quality: String,
    val audio: String,
    val subtitle: String,
    val speed: Float,
    val aspectMode: String,
    val subtitleSize: String,
    val subtitlePosition: String,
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
            subtitlePosition = store.subtitlePosition,
            dataSaver = store.dataSaver,
            lowRam = store.lowRam,
        )
    }
}

object PlayerOptions {
    /**
     * Settings language name -> 2-letter code. Preferred-language matching
     * must use 2-letter codes ("bn"/"en", like the phone app): HLS subtitle
     * renditions carry LANGUAGE="bn"/"en", and a 3-letter preference
     * ("ben"/"eng") can fail to match, leaving no text track selected and
     * no subtitles on screen at all.
     */
    private val languageCodes = mapOf(
        "Bangla" to "bn",
        "Bengali" to "bn",
        "Hindi" to "hi",
        "English" to "en",
        "Korean" to "ko",
        "Telugu" to "te",
    )

    /** "ben"/"bn"/"bn-BD" -> "bn"; null for missing/undetermined codes. */
    fun normalizedLanguage(code: String?): String? {
        val cleaned = code?.trim()?.lowercase(Locale.US)
            ?.substringBefore('-')?.substringBefore('_')
        if (cleaned.isNullOrBlank() || cleaned == "und" || cleaned == "unknown") {
            return null
        }
        return when (cleaned) {
            "ben" -> "bn"
            "eng" -> "en"
            "hin" -> "hi"
            "tam" -> "ta"
            "tel" -> "te"
            "mal" -> "ml"
            "kan" -> "kn"
            "mar" -> "mr"
            "urd" -> "ur"
            "ara" -> "ar"
            "spa" -> "es"
            "fra", "fre" -> "fr"
            "deu", "ger" -> "de"
            "jpn" -> "ja"
            "kor" -> "ko"
            "zho", "chi" -> "zh"
            "ind" -> "id"
            "msa", "may" -> "ms"
            "tha" -> "th"
            "vie" -> "vi"
            "por" -> "pt"
            "rus" -> "ru"
            else -> cleaned
        }
    }

    /** Preferred text languages: [first] (if any), then Bangla, then English. */
    fun preferredTextLanguages(first: String? = null): Array<String> =
        listOfNotNull(normalizedLanguage(first), "bn", "en").distinct().toTypedArray()

    /** 2-letter code for a settings language name ("Bangla" -> "bn"), or null. */
    fun languageCode(name: String?): String? = name?.let {
        // "Auto"/"Off" are not languages; only names and short codes map.
        languageCodes[it] ?: it.takeIf { code -> code.length <= 3 }
            ?.let { code -> normalizedLanguage(code) }
    }

    /** Aspect choices shown in the player settings panel. */
    val aspectModes = listOf("Fit", "Fill", "Zoom")

    /** Subtitle sizes shown in Settings and the player panel. */
    val subtitleSizes = listOf("Small", "Medium", "Large", "Extra Large")

    /** Subtitle vertical positions, lowest to highest on screen. */
    val subtitlePositions = listOf("Bottom", "Raised", "Center", "Top")

    /** ASS overlay font multiplier for a subtitle size choice. */
    fun subtitleSizeMultiplier(size: String): Float = when (size) {
        "Small" -> 0.75f
        "Large" -> 1.31f
        "Extra Large" -> 1.55f
        else -> 1f
    }

    /**
     * Extra upward lift (fraction of screen height) for a subtitle
     * position choice, on top of the controls-avoidance lift.
     */
    fun subtitlePositionLift(position: String): Float = when (position) {
        "Raised" -> 0.10f
        "Center" -> 0.34f
        "Top" -> 0.72f
        else -> 0f
    }

    /** Playback speeds shown in the player settings panel. */
    val speedOptions = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f)

    fun apply(player: ExoPlayer, defaults: PlayerDefaults) {
        setSpeed(player, defaults.speed)
        val builder = player.trackSelectionParameters.buildUpon()
            .setMaxVideoSize(Int.MAX_VALUE, maxHeight(defaults))
        languageCodes[defaults.audio]?.let { builder.setPreferredAudioLanguage(it) }
        // Subtitles: without a preferred text language, HLS renditions that
        // are not marked DEFAULT select no text track and nothing renders.
        // Always prefer Bangla then English (a specific default language
        // first), allow undetermined-language tracks, and only disable the
        // type when the default is Off (preferences stay set so turning
        // subtitles back on re-selects immediately).
        builder.setSelectUndeterminedTextLanguage(true)
        builder.setPreferredTextLanguages(
            *preferredTextLanguages(languageCodes[defaults.subtitle])
        )
        builder.setTrackTypeDisabled(
            C.TRACK_TYPE_TEXT, defaults.subtitle == "Off",
        )
        player.trackSelectionParameters = builder.build()
    }

    /**
     * Embedded-subtitle appearance on the [PlayerView]'s SubtitleView.
     * Embedded cue styles/sizes are ignored so subtitles are always white
     * with a black outline in the BTSPro-Sub font ([typeface], downloaded
     * at runtime; platform default until it arrives). Bottom padding lifts
     * cues above the controls while they are visible. While an external
     * ASS subtitle is active the native view is hidden entirely, so the
     * two never render on top of each other.
     *
     * Called from the AndroidView factory and update; the applied state is
     * cached in the view tag so the position tick does not restyle cues
     * several times a second.
     */
    fun configureView(
        view: PlayerView,
        defaults: PlayerDefaults,
        typeface: Typeface? = null,
        controlsVisible: Boolean = false,
        externalActive: Boolean = false,
    ) {
        view.resizeMode = resizeMode(defaults.aspectMode)
        // The Compose overlay draws its own buffering spinner.
        view.setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER)
        val subtitleView = view.subtitleView ?: return
        val styleKey = listOf(
            defaults.subtitleSize, defaults.subtitlePosition, controlsVisible, externalActive,
            typeface?.hashCode() ?: 0,
        ).joinToString("|")
        if (subtitleView.tag == styleKey) return
        subtitleView.tag = styleKey
        subtitleView.visibility = if (externalActive) View.GONE else View.VISIBLE
        subtitleView.setApplyEmbeddedStyles(false)
        subtitleView.setApplyEmbeddedFontSizes(false)
        subtitleView.setStyle(
            CaptionStyleCompat(
                android.graphics.Color.WHITE,
                android.graphics.Color.TRANSPARENT,
                android.graphics.Color.TRANSPARENT,
                CaptionStyleCompat.EDGE_TYPE_OUTLINE,
                android.graphics.Color.BLACK,
                typeface ?: Typeface.DEFAULT,
            )
        )
        subtitleView.setFixedTextSize(
            android.util.TypedValue.COMPLEX_UNIT_SP,
            when (defaults.subtitleSize) {
                "Small" -> 18f
                "Large" -> 30f
                "Extra Large" -> 36f
                else -> 24f
            },
        )
        subtitleView.setBottomPaddingFraction(
            (subtitlePositionLift(defaults.subtitlePosition) +
                if (controlsVisible) 0.18f else 0.08f).coerceAtMost(0.88f)
        )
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
            builder.setSelectUndeterminedTextLanguage(true)
            builder.setPreferredTextLanguages(
                *preferredTextLanguages(group.getTrackFormat(index).language)
            )
            builder.setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, listOf(index)))
        }
        player.trackSelectionParameters = builder.build()
    }

    /** CC-button toggle: disabling keeps the preferred language for re-enable. */
    fun setSubtitlesEnabled(player: ExoPlayer, enabled: Boolean) {
        val builder = player.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, !enabled)
        if (enabled) {
            builder.clearOverridesOfType(C.TRACK_TYPE_TEXT)
            builder.setSelectUndeterminedTextLanguage(true)
            if (player.trackSelectionParameters.preferredTextLanguages.isEmpty()) {
                builder.setPreferredTextLanguages(*preferredTextLanguages())
            }
        }
        player.trackSelectionParameters = builder.build()
    }

    /**
     * Force-selects an embedded subtitle track when one exists but none is
     * selected (preferred language, then Bangla, then English, then
     * DEFAULT/FORCED, then first) — the phone app's fix for HLS renditions
     * the selector otherwise leaves unselected. When [subtitlesOff] (user
     * Off, or an external ASS subtitle is showing) the text type is kept
     * disabled instead. Returns the key of the last forced track so a
     * track that still does not select is not re-applied in a loop; the
     * key resets once a track is selected or tracks disappear, so the
     * next episode force-selects again. Call on every tracksChanged.
     */
    fun ensureSubtitleSelected(
        player: ExoPlayer,
        subtitlesOff: Boolean,
        preferredLanguage: String?,
        lastForcedKey: String?,
    ): String? {
        return try {
            if (subtitlesOff) {
                if (!player.trackSelectionParameters.disabledTrackTypes
                        .contains(C.TRACK_TYPE_TEXT)
                ) {
                    setSubtitlesEnabled(player, false)
                }
                return null
            }
            val options = mutableListOf<Triple<Tracks.Group, Int, androidx.media3.common.Format>>()
            for (group in player.currentTracks.groups) {
                if (group.type != C.TRACK_TYPE_TEXT) continue
                for (index in 0 until group.length) {
                    if (group.isTrackSupported(index)) {
                        options += Triple(group, index, group.getTrackFormat(index))
                    }
                }
            }
            if (options.isEmpty()) return null
            // A manual pick (override) wins even before tracksChanged
            // reflects it; never force a different track over it.
            // Only honour an override whose group exists in THIS
            // episode's tracks; a stale override from the previous
            // episode must not block force-selection.
            val currentGroups = player.currentTracks.groups
                .filter { it.type == C.TRACK_TYPE_TEXT }
                .map { it.mediaTrackGroup }
            val hasTextOverride = player.trackSelectionParameters.overrides.keys
                .any { it.type == C.TRACK_TYPE_TEXT && it in currentGroups }
            if (hasTextOverride ||
                options.any { (group, index, _) -> group.isTrackSelected(index) }
            ) {
                if (player.trackSelectionParameters.disabledTrackTypes
                        .contains(C.TRACK_TYPE_TEXT)
                ) {
                    setSubtitlesEnabled(player, true)
                }
                return null
            }
            fun rank(format: androidx.media3.common.Format): Int {
                val language = normalizedLanguage(format.language)
                val label = format.label?.lowercase(Locale.US).orEmpty()
                val preferred = normalizedLanguage(preferredLanguage)
                return when {
                    preferred != null && language == preferred -> 0
                    language == "bn" || "bangla" in label || "bengali" in label -> 1
                    language == "en" || "english" in label -> 2
                    format.selectionFlags and C.SELECTION_FLAG_DEFAULT != 0 -> 3
                    format.selectionFlags and C.SELECTION_FLAG_FORCED != 0 -> 4
                    else -> 5
                }
            }
            val chosen = options.minWithOrNull(
                compareBy<Triple<Tracks.Group, Int, androidx.media3.common.Format>> {
                    rank(it.third)
                }.thenBy { it.second }
            ) ?: return null
            val key = chosen.first.mediaTrackGroup.id + ":" + chosen.second +
                ":" + (chosen.third.id ?: "")
            if (key == lastForcedKey) return key
            selectSubtitle(player, chosen.first, chosen.second)
            key
        } catch (_: Exception) {
            lastForcedKey
        }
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
        // Effective height: cropped 1920x804 is 1080p, 854x480 is
        // 480p (not 540p), 640x360 is 360p (not 480p).
        val effective = maxOf(height, width * 9 / 16)
        val bucket = when {
            effective >= 1600 -> 2160
            effective >= 1200 -> 1440
            effective >= 900 -> 1080
            effective >= 620 -> 720
            effective >= 500 -> 540
            effective >= 400 -> 480
            effective >= 320 -> 360
            effective > 0 -> 270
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
