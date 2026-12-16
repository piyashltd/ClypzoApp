package com.clypzo.app.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/**
 * Local replacements for the Material icons this app uses, so the huge
 * material-icons-extended dependency is not needed (smaller APK/AAB).
 * Each icon is a 24dp vector built lazily on first use and then cached,
 * mirroring how the Material icon library exposes its icons.
 * Path data follows the Material Symbols/Icons shapes (Apache-2.0);
 * a few (Animation, Speed, Replay10/Forward10, ClosedCaption,
 * HighQuality, SettingsBrightness) are simplified equivalents.
 */
object AppIcons {

    private fun icon(
        name: String,
        evenOdd: Boolean = false,
        block: PathBuilder.() -> Unit,
    ): ImageVector = ImageVector.Builder(
        name = name,
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).apply {
        path(
            fill = SolidColor(Color.Black),
            pathFillType = if (evenOdd) PathFillType.EvenOdd else PathFillType.NonZero,
            // Compose UI 1.7.x names this parameter pathBuilder, not block.
            pathBuilder = block,
        )
    }.build()

    private var _PlayArrow: ImageVector? = null
    val PlayArrow: ImageVector
        get() = _PlayArrow ?: icon("PlayArrow") {
            moveTo(8.0f, 5.0f)
            verticalLineToRelative(14.0f)
            lineToRelative(11.0f, -7.0f)
            close()
        }.also { _PlayArrow = it }

    private var _Download: ImageVector? = null
    val Download: ImageVector
        get() = _Download ?: icon("Download") {
            moveTo(19.0f, 9.0f)
            horizontalLineToRelative(-4.0f)
            verticalLineTo(3.0f)
            horizontalLineTo(9.0f)
            verticalLineToRelative(6.0f)
            horizontalLineTo(5.0f)
            lineToRelative(7.0f, 7.0f)
            lineToRelative(7.0f, -7.0f)
            close()
            moveTo(5.0f, 18.0f)
            verticalLineToRelative(2.0f)
            horizontalLineToRelative(14.0f)
            verticalLineToRelative(-2.0f)
            horizontalLineTo(5.0f)
            close()
        }.also { _Download = it }

    private var _Close: ImageVector? = null
    val Close: ImageVector
        get() = _Close ?: icon("Close") {
            moveTo(19.0f, 6.41f)
            lineTo(17.59f, 5.0f)
            lineTo(12.0f, 10.59f)
            lineTo(6.41f, 5.0f)
            lineTo(5.0f, 6.41f)
            lineTo(10.59f, 12.0f)
            lineTo(5.0f, 17.59f)
            lineTo(6.41f, 19.0f)
            lineTo(12.0f, 13.41f)
            lineTo(17.59f, 19.0f)
            lineTo(19.0f, 17.59f)
            lineTo(13.41f, 12.0f)
            close()
        }.also { _Close = it }

    private var _Check: ImageVector? = null
    val Check: ImageVector
        get() = _Check ?: icon("Check") {
            moveTo(9.0f, 16.17f)
            lineTo(4.83f, 12.0f)
            lineToRelative(-1.42f, 1.41f)
            lineTo(9.0f, 19.0f)
            lineTo(21.0f, 7.0f)
            lineToRelative(-1.41f, -1.41f)
            close()
        }.also { _Check = it }

    private var _ArrowBack: ImageVector? = null
    val ArrowBack: ImageVector
        get() = _ArrowBack ?: icon("ArrowBack") {
            moveTo(20.0f, 11.0f)
            horizontalLineTo(7.83f)
            lineToRelative(5.59f, -5.59f)
            lineTo(12.0f, 4.0f)
            lineToRelative(-8.0f, 8.0f)
            lineToRelative(8.0f, 8.0f)
            lineToRelative(1.41f, -1.41f)
            lineTo(7.83f, 13.0f)
            horizontalLineTo(20.0f)
            verticalLineToRelative(-2.0f)
            close()
        }.also { _ArrowBack = it }

    private var _Tv: ImageVector? = null
    val Tv: ImageVector
        get() = _Tv ?: icon("Tv", evenOdd = true) {
            moveTo(21.0f, 3.0f)
            horizontalLineTo(3.0f)
            curveToRelative(-1.1f, 0.0f, -2.0f, 0.9f, -2.0f, 2.0f)
            verticalLineToRelative(12.0f)
            curveToRelative(0.0f, 1.1f, 0.9f, 2.0f, 2.0f, 2.0f)
            horizontalLineToRelative(5.0f)
            verticalLineToRelative(2.0f)
            horizontalLineToRelative(8.0f)
            verticalLineToRelative(-2.0f)
            horizontalLineToRelative(5.0f)
            curveToRelative(1.1f, 0.0f, 2.0f, -0.9f, 2.0f, -2.0f)
            verticalLineTo(5.0f)
            curveToRelative(0.0f, -1.1f, -0.9f, -2.0f, -2.0f, -2.0f)
            close()
            moveTo(3.0f, 17.0f)
            verticalLineTo(5.0f)
            horizontalLineToRelative(18.0f)
            verticalLineToRelative(12.0f)
            horizontalLineTo(3.0f)
            close()
        }.also { _Tv = it }

    private var _Star: ImageVector? = null
    val Star: ImageVector
        get() = _Star ?: icon("Star") {
            moveTo(12.0f, 17.27f)
            lineTo(18.18f, 21.0f)
            lineToRelative(-1.64f, -7.03f)
            lineTo(22.0f, 9.24f)
            lineToRelative(-7.19f, -0.61f)
            lineTo(12.0f, 2.0f)
            lineTo(9.19f, 8.63f)
            lineTo(2.0f, 9.24f)
            lineToRelative(5.46f, 4.73f)
            lineTo(5.82f, 21.0f)
            close()
        }.also { _Star = it }

    private var _Search: ImageVector? = null
    val Search: ImageVector
        get() = _Search ?: icon("Search", evenOdd = true) {
            moveTo(15.5f, 14.0f)
            horizontalLineToRelative(-0.79f)
            lineToRelative(-0.28f, -0.27f)
            curveTo(15.41f, 12.59f, 16.0f, 11.11f, 16.0f, 9.5f)
            curveTo(16.0f, 5.91f, 13.09f, 3.0f, 9.5f, 3.0f)
            reflectiveCurveTo(3.0f, 5.91f, 3.0f, 9.5f)
            reflectiveCurveTo(5.91f, 16.0f, 9.5f, 16.0f)
            curveToRelative(1.61f, 0.0f, 3.09f, -0.59f, 4.23f, -1.57f)
            lineToRelative(0.27f, 0.28f)
            verticalLineToRelative(0.79f)
            lineToRelative(5.0f, 4.99f)
            lineTo(20.49f, 19.0f)
            lineToRelative(-4.99f, -5.0f)
            close()
            moveTo(9.5f, 14.0f)
            curveTo(7.01f, 14.0f, 5.0f, 11.99f, 5.0f, 9.5f)
            reflectiveCurveTo(7.01f, 5.0f, 9.5f, 5.0f)
            reflectiveCurveTo(14.0f, 7.01f, 14.0f, 9.5f)
            reflectiveCurveTo(11.99f, 14.0f, 9.5f, 14.0f)
            close()
        }.also { _Search = it }

    private var _Refresh: ImageVector? = null
    val Refresh: ImageVector
        get() = _Refresh ?: icon("Refresh") {
            moveTo(17.65f, 6.35f)
            curveTo(16.2f, 4.9f, 14.21f, 4.0f, 12.0f, 4.0f)
            curveToRelative(-4.42f, 0.0f, -7.99f, 3.58f, -7.99f, 8.0f)
            reflectiveCurveToRelative(3.57f, 8.0f, 7.99f, 8.0f)
            curveToRelative(3.73f, 0.0f, 6.84f, -2.55f, 7.73f, -6.0f)
            horizontalLineToRelative(-2.08f)
            curveToRelative(-0.82f, 2.33f, -3.04f, 4.0f, -5.65f, 4.0f)
            curveToRelative(-3.31f, 0.0f, -6.0f, -2.69f, -6.0f, -6.0f)
            reflectiveCurveToRelative(2.69f, -6.0f, 6.0f, -6.0f)
            curveToRelative(1.66f, 0.0f, 3.14f, 0.69f, 4.22f, 1.78f)
            lineTo(13.0f, 11.0f)
            horizontalLineToRelative(7.0f)
            verticalLineTo(4.0f)
            lineToRelative(-2.35f, 2.35f)
            close()
        }.also { _Refresh = it }

    private var _Pause: ImageVector? = null
    val Pause: ImageVector
        get() = _Pause ?: icon("Pause") {
            moveTo(6.0f, 19.0f)
            horizontalLineToRelative(4.0f)
            verticalLineTo(5.0f)
            horizontalLineTo(6.0f)
            verticalLineToRelative(14.0f)
            close()
            moveTo(14.0f, 5.0f)
            verticalLineToRelative(14.0f)
            horizontalLineToRelative(4.0f)
            verticalLineTo(5.0f)
            horizontalLineToRelative(-4.0f)
            close()
        }.also { _Pause = it }

    private var _Movie: ImageVector? = null
    val Movie: ImageVector
        get() = _Movie ?: icon("Movie", evenOdd = true) {
            moveTo(18.0f, 4.0f)
            lineToRelative(2.0f, 4.0f)
            horizontalLineToRelative(-3.0f)
            lineToRelative(-2.0f, -4.0f)
            horizontalLineToRelative(-2.0f)
            lineToRelative(2.0f, 4.0f)
            horizontalLineToRelative(-3.0f)
            lineToRelative(-2.0f, -4.0f)
            horizontalLineTo(8.0f)
            lineToRelative(2.0f, 4.0f)
            horizontalLineTo(7.0f)
            lineTo(5.0f, 4.0f)
            horizontalLineTo(4.0f)
            curveToRelative(-1.1f, 0.0f, -1.99f, 0.9f, -1.99f, 2.0f)
            lineTo(2.0f, 18.0f)
            curveToRelative(0.0f, 1.1f, 0.9f, 2.0f, 2.0f, 2.0f)
            horizontalLineToRelative(16.0f)
            curveToRelative(1.1f, 0.0f, 2.0f, -0.9f, 2.0f, -2.0f)
            verticalLineTo(4.0f)
            horizontalLineToRelative(-4.0f)
            close()
            moveTo(4.0f, 10.0f)
            horizontalLineToRelative(2.0f)
            verticalLineToRelative(4.0f)
            horizontalLineTo(4.0f)
            verticalLineToRelative(-4.0f)
            close()
            moveTo(4.0f, 16.0f)
            horizontalLineToRelative(2.0f)
            verticalLineToRelative(2.0f)
            horizontalLineTo(4.0f)
            verticalLineToRelative(-2.0f)
            close()
            moveTo(18.0f, 10.0f)
            horizontalLineToRelative(2.0f)
            verticalLineToRelative(4.0f)
            horizontalLineToRelative(-2.0f)
            verticalLineToRelative(-4.0f)
            close()
            moveTo(18.0f, 16.0f)
            horizontalLineToRelative(2.0f)
            verticalLineToRelative(2.0f)
            horizontalLineToRelative(-2.0f)
            verticalLineToRelative(-2.0f)
            close()
        }.also { _Movie = it }

    private var _ArrowDropDown: ImageVector? = null
    val ArrowDropDown: ImageVector
        get() = _ArrowDropDown ?: icon("ArrowDropDown") {
            moveTo(7.0f, 10.0f)
            lineToRelative(5.0f, 5.0f)
            lineToRelative(5.0f, -5.0f)
            close()
        }.also { _ArrowDropDown = it }

    private var _Animation: ImageVector? = null
    val Animation: ImageVector
        get() = _Animation ?: icon("Animation", evenOdd = true) {
            moveTo(3.0f, 5.0f)
            horizontalLineToRelative(15.0f)
            verticalLineToRelative(14.0f)
            horizontalLineTo(3.0f)
            close()
            moveTo(5.0f, 7.0f)
            verticalLineToRelative(10.0f)
            horizontalLineToRelative(11.0f)
            verticalLineTo(7.0f)
            horizontalLineTo(5.0f)
            close()
            moveTo(8.5f, 9.3f)
            verticalLineToRelative(5.4f)
            lineToRelative(4.8f, -2.7f)
            close()
            moveTo(20.0f, 7.0f)
            horizontalLineToRelative(1.8f)
            verticalLineToRelative(2.0f)
            horizontalLineTo(20.0f)
            close()
            moveTo(20.0f, 11.0f)
            horizontalLineToRelative(1.8f)
            verticalLineToRelative(2.0f)
            horizontalLineTo(20.0f)
            close()
            moveTo(20.0f, 15.0f)
            horizontalLineToRelative(1.8f)
            verticalLineToRelative(2.0f)
            horizontalLineTo(20.0f)
            close()
        }.also { _Animation = it }

    private var _Wifi: ImageVector? = null
    val Wifi: ImageVector
        get() = _Wifi ?: icon("Wifi") {
            moveTo(1.0f, 9.0f)
            lineToRelative(2.0f, 2.0f)
            curveToRelative(4.97f, -4.97f, 13.03f, -4.97f, 18.0f, 0.0f)
            lineToRelative(2.0f, -2.0f)
            curveTo(16.93f, 2.93f, 7.08f, 2.93f, 1.0f, 9.0f)
            close()
            moveTo(8.0f, 17.0f)
            lineToRelative(3.0f, 3.0f)
            lineToRelative(3.0f, -3.0f)
            curveToRelative(-1.65f, -1.66f, -4.34f, -1.66f, -6.0f, 0.0f)
            close()
            moveTo(5.0f, 13.0f)
            lineToRelative(2.0f, 2.0f)
            curveToRelative(2.76f, -2.76f, 7.24f, -2.76f, 10.0f, 0.0f)
            lineToRelative(2.0f, -2.0f)
            curveTo(15.14f, 9.14f, 8.87f, 9.14f, 5.0f, 13.0f)
            close()
        }.also { _Wifi = it }

    private var _Warning: ImageVector? = null
    val Warning: ImageVector
        get() = _Warning ?: icon("Warning", evenOdd = true) {
            moveTo(1.0f, 21.0f)
            horizontalLineToRelative(22.0f)
            lineTo(12.0f, 2.0f)
            lineTo(1.0f, 21.0f)
            close()
            moveTo(13.0f, 18.0f)
            horizontalLineToRelative(-2.0f)
            verticalLineToRelative(-2.0f)
            horizontalLineToRelative(2.0f)
            verticalLineToRelative(2.0f)
            close()
            moveTo(13.0f, 14.0f)
            horizontalLineToRelative(-2.0f)
            verticalLineToRelative(-4.0f)
            horizontalLineToRelative(2.0f)
            verticalLineToRelative(4.0f)
            close()
        }.also { _Warning = it }

    private var _VolumeUp: ImageVector? = null
    val VolumeUp: ImageVector
        get() = _VolumeUp ?: icon("VolumeUp") {
            moveTo(3.0f, 9.0f)
            verticalLineToRelative(6.0f)
            horizontalLineToRelative(4.0f)
            lineToRelative(5.0f, 5.0f)
            verticalLineTo(4.0f)
            lineTo(7.0f, 9.0f)
            horizontalLineTo(3.0f)
            close()
            moveTo(16.5f, 12.0f)
            curveToRelative(0.0f, -1.77f, -1.02f, -3.29f, -2.5f, -4.03f)
            verticalLineToRelative(8.05f)
            curveToRelative(1.48f, -0.73f, 2.5f, -2.25f, 2.5f, -4.02f)
            close()
            moveTo(14.0f, 3.23f)
            verticalLineToRelative(2.06f)
            curveToRelative(2.89f, 0.86f, 5.0f, 3.54f, 5.0f, 6.71f)
            reflectiveCurveToRelative(-2.11f, 5.85f, -5.0f, 6.71f)
            verticalLineToRelative(2.06f)
            curveToRelative(4.01f, -0.91f, 7.0f, -4.49f, 7.0f, -8.77f)
            reflectiveCurveToRelative(-2.99f, -7.86f, -7.0f, -8.77f)
            close()
        }.also { _VolumeUp = it }

    private var _Tune: ImageVector? = null
    val Tune: ImageVector
        get() = _Tune ?: icon("Tune") {
            moveTo(3.0f, 17.0f)
            verticalLineToRelative(2.0f)
            horizontalLineToRelative(6.0f)
            verticalLineToRelative(-2.0f)
            horizontalLineTo(3.0f)
            close()
            moveTo(3.0f, 5.0f)
            verticalLineToRelative(2.0f)
            horizontalLineToRelative(10.0f)
            verticalLineTo(5.0f)
            horizontalLineTo(3.0f)
            close()
            moveTo(13.0f, 21.0f)
            verticalLineToRelative(-2.0f)
            horizontalLineToRelative(8.0f)
            verticalLineToRelative(-2.0f)
            horizontalLineToRelative(-8.0f)
            verticalLineToRelative(-2.0f)
            horizontalLineToRelative(-2.0f)
            verticalLineToRelative(6.0f)
            horizontalLineToRelative(2.0f)
            close()
            moveTo(7.0f, 9.0f)
            verticalLineToRelative(2.0f)
            horizontalLineTo(3.0f)
            verticalLineToRelative(2.0f)
            horizontalLineToRelative(4.0f)
            verticalLineToRelative(2.0f)
            horizontalLineToRelative(2.0f)
            verticalLineTo(9.0f)
            horizontalLineTo(7.0f)
            close()
            moveTo(21.0f, 13.0f)
            verticalLineToRelative(-2.0f)
            horizontalLineTo(11.0f)
            verticalLineToRelative(2.0f)
            horizontalLineToRelative(10.0f)
            close()
            moveTo(15.0f, 9.0f)
            horizontalLineToRelative(2.0f)
            verticalLineTo(7.0f)
            horizontalLineToRelative(4.0f)
            verticalLineTo(5.0f)
            horizontalLineToRelative(-4.0f)
            verticalLineTo(3.0f)
            horizontalLineToRelative(-2.0f)
            verticalLineToRelative(6.0f)
            close()
        }.also { _Tune = it }

    private var _Speed: ImageVector? = null
    val Speed: ImageVector
        get() = _Speed ?: icon("Speed") {
            moveTo(4.0f, 16.0f)
            arcToRelative(8.0f, 8.0f, 0.0f, true, true, 16.0f, 0.0f)
            horizontalLineToRelative(-2.2f)
            arcToRelative(5.8f, 5.8f, 0.0f, true, false, -11.6f, 0.0f)
            close()
            moveTo(12.0f, 15.6f)
            lineTo(16.6f, 8.8f)
            lineToRelative(1.3f, 0.9f)
            lineTo(13.3f, 16.4f)
            close()
            moveTo(10.4f, 16.0f)
            arcToRelative(1.6f, 1.6f, 0.0f, true, false, 3.2f, 0.0f)
            arcToRelative(1.6f, 1.6f, 0.0f, true, false, -3.2f, 0.0f)
            close()
            moveTo(5.0f, 19.0f)
            horizontalLineToRelative(14.0f)
            verticalLineToRelative(2.0f)
            horizontalLineTo(5.0f)
            close()
        }.also { _Speed = it }

    private var _SkipNext: ImageVector? = null
    val SkipNext: ImageVector
        get() = _SkipNext ?: icon("SkipNext") {
            moveTo(6.0f, 18.0f)
            lineToRelative(8.5f, -6.0f)
            lineTo(6.0f, 6.0f)
            verticalLineToRelative(12.0f)
            close()
            moveTo(16.0f, 6.0f)
            horizontalLineToRelative(2.0f)
            verticalLineToRelative(12.0f)
            horizontalLineToRelative(-2.0f)
            close()
        }.also { _SkipNext = it }

    private var _SettingsBrightness: ImageVector? = null
    val SettingsBrightness: ImageVector
        get() = _SettingsBrightness ?: icon("SettingsBrightness", evenOdd = true) {
            moveTo(12.0f, 3.0f)
            arcToRelative(9.0f, 9.0f, 0.0f, true, false, 0.0f, 18.0f)
            arcToRelative(9.0f, 9.0f, 0.0f, true, false, 0.0f, -18.0f)
            close()
            moveTo(12.0f, 5.0f)
            arcToRelative(7.0f, 7.0f, 0.0f, true, false, 0.0f, 14.0f)
            arcToRelative(7.0f, 7.0f, 0.0f, true, false, 0.0f, -14.0f)
            close()
            moveTo(12.0f, 5.0f)
            arcToRelative(7.0f, 7.0f, 0.0f, false, true, 0.0f, 14.0f)
            close()
        }.also { _SettingsBrightness = it }

    private var _Settings: ImageVector? = null
    val Settings: ImageVector
        get() = _Settings ?: icon("Settings", evenOdd = true) {
            moveTo(19.14f, 12.94f)
            curveToRelative(0.04f, -0.3f, 0.06f, -0.61f, 0.06f, -0.94f)
            reflectiveCurveToRelative(-0.02f, -0.64f, -0.07f, -0.94f)
            lineToRelative(2.03f, -1.58f)
            curveToRelative(0.18f, -0.14f, 0.23f, -0.41f, 0.12f, -0.61f)
            lineToRelative(-1.92f, -3.32f)
            curveToRelative(-0.12f, -0.22f, -0.37f, -0.29f, -0.59f, -0.22f)
            lineToRelative(-2.39f, 0.96f)
            curveToRelative(-0.5f, -0.38f, -1.03f, -0.7f, -1.62f, -0.94f)
            lineTo(14.4f, 2.81f)
            curveToRelative(-0.04f, -0.24f, -0.24f, -0.41f, -0.48f, -0.41f)
            horizontalLineToRelative(-3.84f)
            curveToRelative(-0.24f, 0.0f, -0.43f, 0.17f, -0.47f, 0.41f)
            lineToRelative(-0.36f, 2.54f)
            curveToRelative(-0.59f, 0.24f, -1.13f, 0.57f, -1.62f, 0.94f)
            lineToRelative(-2.39f, -0.96f)
            curveToRelative(-0.22f, -0.08f, -0.47f, 0.0f, -0.59f, 0.22f)
            lineTo(2.74f, 8.87f)
            curveToRelative(-0.12f, 0.21f, -0.08f, 0.47f, 0.12f, 0.61f)
            lineToRelative(2.03f, 1.58f)
            curveToRelative(-0.05f, 0.3f, -0.09f, 0.63f, -0.09f, 0.94f)
            reflectiveCurveToRelative(0.02f, 0.64f, 0.07f, 0.94f)
            lineToRelative(-2.03f, 1.58f)
            curveToRelative(-0.18f, 0.14f, -0.23f, 0.41f, -0.12f, 0.61f)
            lineToRelative(1.92f, 3.32f)
            curveToRelative(0.12f, 0.22f, 0.37f, 0.29f, 0.59f, 0.22f)
            lineToRelative(2.39f, -0.96f)
            curveToRelative(0.5f, 0.38f, 1.03f, 0.7f, 1.62f, 0.94f)
            lineToRelative(0.36f, 2.54f)
            curveToRelative(0.05f, 0.24f, 0.24f, 0.41f, 0.48f, 0.41f)
            horizontalLineToRelative(3.84f)
            curveToRelative(0.24f, 0.0f, 0.44f, -0.17f, 0.47f, -0.41f)
            lineToRelative(0.36f, -2.54f)
            curveToRelative(0.59f, -0.24f, 1.13f, -0.56f, 1.62f, -0.94f)
            lineToRelative(2.39f, 0.96f)
            curveToRelative(0.22f, 0.08f, 0.47f, 0.0f, 0.59f, -0.22f)
            lineToRelative(1.92f, -3.32f)
            curveToRelative(0.12f, -0.22f, 0.07f, -0.47f, -0.12f, -0.61f)
            lineToRelative(-2.01f, -1.58f)
            close()
            moveTo(12.0f, 15.6f)
            curveToRelative(-1.98f, 0.0f, -3.6f, -1.62f, -3.6f, -3.6f)
            reflectiveCurveToRelative(1.62f, -3.6f, 3.6f, -3.6f)
            reflectiveCurveToRelative(3.6f, 1.62f, 3.6f, 3.6f)
            reflectiveCurveToRelative(-1.62f, 3.6f, -3.6f, 3.6f)
            close()
        }.also { _Settings = it }

    private var _Replay10: ImageVector? = null
    val Replay10: ImageVector
        get() = _Replay10 ?: icon("Replay10", evenOdd = true) {
            moveTo(12.0f, 4.5f)
            verticalLineTo(1.8f)
            lineTo(7.6f, 6.0f)
            lineTo(12.0f, 10.2f)
            verticalLineTo(7.5f)
            curveToRelative(3.0f, 0.0f, 5.5f, 2.5f, 5.5f, 5.5f)
            reflectiveCurveTo(15.0f, 18.5f, 12.0f, 18.5f)
            reflectiveCurveTo(6.5f, 16.0f, 6.5f, 13.0f)
            horizontalLineTo(4.0f)
            curveToRelative(0.0f, 4.4f, 3.6f, 8.0f, 8.0f, 8.0f)
            reflectiveCurveToRelative(8.0f, -3.6f, 8.0f, -8.0f)
            reflectiveCurveToRelative(-3.6f, -8.0f, -8.0f, -8.0f)
            close()
            moveTo(8.7f, 11.4f)
            lineToRelative(1.3f, -1.2f)
            horizontalLineToRelative(1.0f)
            verticalLineToRelative(5.6f)
            horizontalLineTo(9.6f)
            verticalLineToRelative(-4.0f)
            lineToRelative(-0.9f, 0.7f)
            close()
            moveTo(12.4f, 10.2f)
            horizontalLineToRelative(2.8f)
            verticalLineToRelative(5.6f)
            horizontalLineToRelative(-2.8f)
            close()
            moveTo(13.4f, 11.2f)
            horizontalLineToRelative(0.8f)
            verticalLineToRelative(3.6f)
            horizontalLineToRelative(-0.8f)
            close()
        }.also { _Replay10 = it }

    private var _Replay: ImageVector? = null
    val Replay: ImageVector
        get() = _Replay ?: icon("Replay") {
            moveTo(12.0f, 5.0f)
            verticalLineTo(1.0f)
            lineTo(7.0f, 6.0f)
            lineToRelative(5.0f, 5.0f)
            verticalLineTo(7.0f)
            curveToRelative(3.31f, 0.0f, 6.0f, 2.69f, 6.0f, 6.0f)
            reflectiveCurveToRelative(-2.69f, 6.0f, -6.0f, 6.0f)
            reflectiveCurveToRelative(-6.0f, -2.69f, -6.0f, -6.0f)
            horizontalLineTo(4.0f)
            curveToRelative(0.0f, 4.42f, 3.58f, 8.0f, 8.0f, 8.0f)
            reflectiveCurveToRelative(8.0f, -3.58f, 8.0f, -8.0f)
            reflectiveCurveToRelative(-3.58f, -8.0f, -8.0f, -8.0f)
            close()
        }.also { _Replay = it }

    private var _LockOpen: ImageVector? = null
    val LockOpen: ImageVector
        get() = _LockOpen ?: icon("LockOpen", evenOdd = true) {
            moveTo(18.0f, 8.0f)
            horizontalLineToRelative(-1.0f)
            verticalLineTo(6.0f)
            curveToRelative(0.0f, -2.76f, -2.24f, -5.0f, -5.0f, -5.0f)
            reflectiveCurveTo(7.0f, 3.24f, 7.0f, 6.0f)
            horizontalLineToRelative(2.0f)
            curveToRelative(0.0f, -1.66f, 1.34f, -3.0f, 3.0f, -3.0f)
            reflectiveCurveToRelative(3.0f, 1.34f, 3.0f, 3.0f)
            verticalLineToRelative(2.0f)
            horizontalLineTo(6.0f)
            curveToRelative(-1.11f, 0.0f, -2.0f, 0.9f, -2.0f, 2.0f)
            verticalLineToRelative(10.0f)
            curveToRelative(0.0f, 1.1f, 0.89f, 2.0f, 2.0f, 2.0f)
            horizontalLineToRelative(12.0f)
            curveToRelative(1.1f, 0.0f, 2.0f, -0.9f, 2.0f, -2.0f)
            verticalLineTo(10.0f)
            curveToRelative(0.0f, -1.1f, -0.9f, -2.0f, -2.0f, -2.0f)
            close()
            moveTo(12.0f, 17.0f)
            curveToRelative(-1.1f, 0.0f, -2.0f, -0.9f, -2.0f, -2.0f)
            reflectiveCurveToRelative(0.9f, -2.0f, 2.0f, -2.0f)
            reflectiveCurveToRelative(2.0f, 0.9f, 2.0f, 2.0f)
            reflectiveCurveToRelative(-0.9f, 2.0f, -2.0f, 2.0f)
            close()
        }.also { _LockOpen = it }

    private var _Lock: ImageVector? = null
    val Lock: ImageVector
        get() = _Lock ?: icon("Lock", evenOdd = true) {
            moveTo(18.0f, 8.0f)
            horizontalLineToRelative(-1.0f)
            verticalLineTo(6.0f)
            curveToRelative(0.0f, -2.76f, -2.24f, -5.0f, -5.0f, -5.0f)
            reflectiveCurveTo(7.0f, 3.24f, 7.0f, 6.0f)
            verticalLineToRelative(2.0f)
            horizontalLineTo(6.0f)
            curveToRelative(-1.1f, 0.0f, -2.0f, 0.9f, -2.0f, 2.0f)
            verticalLineToRelative(10.0f)
            curveToRelative(0.0f, 1.1f, 0.89f, 2.0f, 2.0f, 2.0f)
            horizontalLineToRelative(12.0f)
            curveToRelative(1.1f, 0.0f, 2.0f, -0.9f, 2.0f, -2.0f)
            verticalLineTo(10.0f)
            curveToRelative(0.0f, -1.1f, -0.9f, -2.0f, -2.0f, -2.0f)
            close()
            moveTo(12.0f, 17.0f)
            curveToRelative(-1.1f, 0.0f, -2.0f, -0.9f, -2.0f, -2.0f)
            reflectiveCurveToRelative(0.9f, -2.0f, 2.0f, -2.0f)
            reflectiveCurveToRelative(2.0f, 0.9f, 2.0f, 2.0f)
            reflectiveCurveToRelative(-0.9f, 2.0f, -2.0f, 2.0f)
            close()
            moveTo(15.1f, 8.0f)
            horizontalLineTo(8.9f)
            verticalLineTo(6.0f)
            curveToRelative(0.0f, -1.71f, 1.39f, -3.1f, 3.1f, -3.1f)
            curveToRelative(1.71f, 0.0f, 3.1f, 1.39f, 3.1f, 3.1f)
            verticalLineToRelative(2.0f)
            close()
        }.also { _Lock = it }

    private var _LightMode: ImageVector? = null
    val LightMode: ImageVector
        get() = _LightMode ?: icon("LightMode") {
            moveTo(6.76f, 4.84f)
            lineToRelative(-1.8f, -1.79f)
            lineToRelative(-1.41f, 1.41f)
            lineToRelative(1.79f, 1.79f)
            lineToRelative(1.42f, -1.41f)
            close()
            moveTo(4.0f, 10.5f)
            horizontalLineTo(1.0f)
            verticalLineToRelative(2.0f)
            horizontalLineToRelative(3.0f)
            verticalLineToRelative(-2.0f)
            close()
            moveTo(13.0f, 0.55f)
            horizontalLineToRelative(-2.0f)
            verticalLineTo(3.5f)
            horizontalLineToRelative(2.0f)
            verticalLineTo(0.55f)
            close()
            moveTo(19.45f, 4.96f)
            lineToRelative(-1.41f, -1.41f)
            lineToRelative(-1.79f, 1.79f)
            lineToRelative(1.41f, 1.41f)
            lineToRelative(1.79f, -1.79f)
            close()
            moveTo(16.24f, 18.16f)
            lineToRelative(1.79f, 1.8f)
            lineToRelative(1.41f, -1.41f)
            lineToRelative(-1.8f, -1.79f)
            lineToRelative(-1.4f, 1.4f)
            close()
            moveTo(20.0f, 10.5f)
            verticalLineToRelative(2.0f)
            horizontalLineToRelative(3.0f)
            verticalLineToRelative(-2.0f)
            horizontalLineToRelative(-3.0f)
            close()
            moveTo(12.0f, 6.0f)
            curveToRelative(-3.31f, 0.0f, -6.0f, 2.69f, -6.0f, 6.0f)
            reflectiveCurveToRelative(2.69f, 6.0f, 6.0f, 6.0f)
            reflectiveCurveToRelative(6.0f, -2.69f, 6.0f, -6.0f)
            reflectiveCurveToRelative(-2.69f, -6.0f, -6.0f, -6.0f)
            close()
            moveTo(11.0f, 22.95f)
            horizontalLineToRelative(2.0f)
            verticalLineTo(19.5f)
            horizontalLineToRelative(-2.0f)
            verticalLineToRelative(2.95f)
            close()
            moveTo(4.55f, 19.04f)
            lineToRelative(1.41f, 1.41f)
            lineToRelative(1.79f, -1.8f)
            lineToRelative(-1.41f, -1.41f)
            lineToRelative(-1.79f, 1.8f)
            close()
        }.also { _LightMode = it }

    private var _Home: ImageVector? = null
    val Home: ImageVector
        get() = _Home ?: icon("Home") {
            moveTo(10.0f, 20.0f)
            verticalLineToRelative(-6.0f)
            horizontalLineToRelative(4.0f)
            verticalLineToRelative(6.0f)
            horizontalLineToRelative(5.0f)
            verticalLineToRelative(-8.0f)
            horizontalLineToRelative(3.0f)
            lineTo(12.0f, 3.0f)
            lineTo(2.0f, 12.0f)
            horizontalLineToRelative(3.0f)
            verticalLineToRelative(8.0f)
            close()
        }.also { _Home = it }

    private var _HighQuality: ImageVector? = null
    val HighQuality: ImageVector
        get() = _HighQuality ?: icon("HighQuality", evenOdd = true) {
            moveTo(3.0f, 5.0f)
            horizontalLineToRelative(18.0f)
            verticalLineToRelative(14.0f)
            horizontalLineTo(3.0f)
            close()
            moveTo(5.0f, 7.0f)
            verticalLineToRelative(10.0f)
            horizontalLineToRelative(14.0f)
            verticalLineTo(7.0f)
            horizontalLineTo(5.0f)
            close()
            moveTo(6.5f, 9.0f)
            horizontalLineToRelative(1.7f)
            verticalLineToRelative(2.2f)
            horizontalLineToRelative(2.3f)
            verticalLineTo(9.0f)
            horizontalLineToRelative(1.7f)
            verticalLineToRelative(6.0f)
            horizontalLineToRelative(-1.7f)
            verticalLineToRelative(-2.3f)
            horizontalLineTo(8.2f)
            verticalLineTo(15.0f)
            horizontalLineTo(6.5f)
            close()
            moveTo(13.5f, 9.0f)
            horizontalLineToRelative(4.0f)
            verticalLineToRelative(6.0f)
            horizontalLineToRelative(-4.0f)
            close()
            moveTo(15.2f, 10.7f)
            horizontalLineToRelative(0.6f)
            verticalLineToRelative(2.6f)
            horizontalLineToRelative(-0.6f)
            close()
            moveTo(17.5f, 14.2f)
            lineToRelative(1.8f, 1.8f)
            lineToRelative(-1.1f, 1.1f)
            lineToRelative(-1.8f, -1.8f)
            close()
        }.also { _HighQuality = it }

    private var _Fullscreen: ImageVector? = null
    val Fullscreen: ImageVector
        get() = _Fullscreen ?: icon("Fullscreen") {
            moveTo(7.0f, 14.0f)
            horizontalLineTo(5.0f)
            verticalLineToRelative(5.0f)
            horizontalLineToRelative(5.0f)
            verticalLineToRelative(-2.0f)
            horizontalLineTo(7.0f)
            verticalLineToRelative(-3.0f)
            close()
            moveTo(5.0f, 10.0f)
            horizontalLineToRelative(2.0f)
            verticalLineTo(7.0f)
            horizontalLineToRelative(3.0f)
            verticalLineTo(5.0f)
            horizontalLineTo(5.0f)
            verticalLineToRelative(5.0f)
            close()
            moveTo(14.0f, 17.0f)
            horizontalLineToRelative(3.0f)
            verticalLineToRelative(-3.0f)
            horizontalLineToRelative(2.0f)
            verticalLineToRelative(5.0f)
            horizontalLineToRelative(-5.0f)
            verticalLineToRelative(-2.0f)
            close()
            moveTo(14.0f, 5.0f)
            verticalLineToRelative(2.0f)
            horizontalLineToRelative(3.0f)
            verticalLineToRelative(3.0f)
            horizontalLineToRelative(2.0f)
            verticalLineTo(5.0f)
            horizontalLineToRelative(-5.0f)
            close()
        }.also { _Fullscreen = it }

    private var _Forward10: ImageVector? = null
    val Forward10: ImageVector
        get() = _Forward10 ?: icon("Forward10", evenOdd = true) {
            moveTo(12.0f, 4.5f)
            verticalLineTo(1.8f)
            lineTo(16.4f, 6.0f)
            lineTo(12.0f, 10.2f)
            verticalLineTo(7.5f)
            curveToRelative(-3.0f, 0.0f, -5.5f, 2.5f, -5.5f, 5.5f)
            reflectiveCurveTo(9.0f, 18.5f, 12.0f, 18.5f)
            reflectiveCurveToRelative(5.5f, -2.5f, 5.5f, -5.5f)
            horizontalLineTo(20.0f)
            curveToRelative(0.0f, 4.4f, -3.6f, 8.0f, -8.0f, 8.0f)
            reflectiveCurveToRelative(-8.0f, -3.6f, -8.0f, -8.0f)
            reflectiveCurveToRelative(3.6f, -8.0f, 8.0f, -8.0f)
            close()
            moveTo(8.7f, 11.4f)
            lineToRelative(1.3f, -1.2f)
            horizontalLineToRelative(1.0f)
            verticalLineToRelative(5.6f)
            horizontalLineTo(9.6f)
            verticalLineToRelative(-4.0f)
            lineToRelative(-0.9f, 0.7f)
            close()
            moveTo(12.4f, 10.2f)
            horizontalLineToRelative(2.8f)
            verticalLineToRelative(5.6f)
            horizontalLineToRelative(-2.8f)
            close()
            moveTo(13.4f, 11.2f)
            horizontalLineToRelative(0.8f)
            verticalLineToRelative(3.6f)
            horizontalLineToRelative(-0.8f)
            close()
        }.also { _Forward10 = it }

    private var _Folder: ImageVector? = null
    val Folder: ImageVector
        get() = _Folder ?: icon("Folder") {
            moveTo(10.0f, 4.0f)
            horizontalLineTo(4.0f)
            curveToRelative(-1.1f, 0.0f, -1.99f, 0.9f, -1.99f, 2.0f)
            lineTo(2.0f, 18.0f)
            curveToRelative(0.0f, 1.1f, 0.9f, 2.0f, 2.0f, 2.0f)
            horizontalLineToRelative(16.0f)
            curveToRelative(1.1f, 0.0f, 2.0f, -0.9f, 2.0f, -2.0f)
            verticalLineTo(8.0f)
            curveToRelative(0.0f, -1.1f, -0.9f, -2.0f, -2.0f, -2.0f)
            horizontalLineToRelative(-8.0f)
            lineToRelative(-2.0f, -2.0f)
            close()
        }.also { _Folder = it }

    private var _FastForward: ImageVector? = null
    val FastForward: ImageVector
        get() = _FastForward ?: icon("FastForward") {
            moveTo(4.0f, 18.0f)
            lineToRelative(8.5f, -6.0f)
            lineTo(4.0f, 6.0f)
            verticalLineToRelative(12.0f)
            close()
            moveTo(13.0f, 6.0f)
            verticalLineToRelative(12.0f)
            lineToRelative(8.5f, -6.0f)
            lineTo(13.0f, 6.0f)
            close()
        }.also { _FastForward = it }

    private var _ErrorOutline: ImageVector? = null
    val ErrorOutline: ImageVector
        get() = _ErrorOutline ?: icon("ErrorOutline", evenOdd = true) {
            moveTo(11.0f, 15.0f)
            horizontalLineToRelative(2.0f)
            verticalLineToRelative(2.0f)
            horizontalLineToRelative(-2.0f)
            close()
            moveTo(11.0f, 7.0f)
            horizontalLineToRelative(2.0f)
            verticalLineToRelative(6.0f)
            horizontalLineToRelative(-2.0f)
            close()
            moveTo(12.0f, 3.0f)
            curveTo(6.48f, 3.0f, 2.0f, 7.48f, 2.0f, 12.0f)
            reflectiveCurveToRelative(4.48f, 9.0f, 10.0f, 9.0f)
            reflectiveCurveToRelative(10.0f, -4.48f, 10.0f, -9.0f)
            reflectiveCurveTo(17.52f, 3.0f, 12.0f, 3.0f)
            close()
            moveTo(12.0f, 19.0f)
            curveToRelative(-3.87f, 0.0f, -7.0f, -3.13f, -7.0f, -7.0f)
            reflectiveCurveToRelative(3.13f, -7.0f, 7.0f, -7.0f)
            reflectiveCurveToRelative(7.0f, 3.13f, 7.0f, 7.0f)
            reflectiveCurveToRelative(-3.13f, 7.0f, -7.0f, 7.0f)
            close()
        }.also { _ErrorOutline = it }

    private var _Delete: ImageVector? = null
    val Delete: ImageVector
        get() = _Delete ?: icon("Delete") {
            moveTo(6.0f, 19.0f)
            curveToRelative(0.0f, 1.1f, 0.9f, 2.0f, 2.0f, 2.0f)
            horizontalLineToRelative(8.0f)
            curveToRelative(1.1f, 0.0f, 2.0f, -0.9f, 2.0f, -2.0f)
            verticalLineTo(7.0f)
            horizontalLineTo(6.0f)
            verticalLineToRelative(12.0f)
            close()
            moveTo(19.0f, 4.0f)
            horizontalLineToRelative(-3.5f)
            lineToRelative(-1.0f, -1.0f)
            horizontalLineToRelative(-5.0f)
            lineToRelative(-1.0f, 1.0f)
            horizontalLineTo(5.0f)
            verticalLineToRelative(2.0f)
            horizontalLineToRelative(14.0f)
            verticalLineTo(4.0f)
            close()
        }.also { _Delete = it }

    private var _DarkMode: ImageVector? = null
    val DarkMode: ImageVector
        get() = _DarkMode ?: icon("DarkMode") {
            moveTo(16.5f, 4.21f)
            arcTo(9.0f, 9.0f, 0.0f, true, false, 18.89f, 17.79f)
            arcTo(7.5f, 7.5f, 0.0f, true, true, 16.5f, 4.21f)
            close()
        }.also { _DarkMode = it }

    private var _ClosedCaption: ImageVector? = null
    val ClosedCaption: ImageVector
        get() = _ClosedCaption ?: icon("ClosedCaption", evenOdd = true) {
            moveTo(3.0f, 5.0f)
            horizontalLineToRelative(18.0f)
            verticalLineToRelative(14.0f)
            horizontalLineTo(3.0f)
            close()
            moveTo(5.0f, 7.0f)
            verticalLineToRelative(10.0f)
            horizontalLineToRelative(14.0f)
            verticalLineTo(7.0f)
            horizontalLineTo(5.0f)
            close()
            moveTo(7.0f, 9.0f)
            horizontalLineToRelative(4.2f)
            verticalLineToRelative(1.7f)
            horizontalLineTo(8.7f)
            verticalLineToRelative(2.6f)
            horizontalLineToRelative(2.5f)
            verticalLineTo(15.0f)
            horizontalLineTo(7.0f)
            close()
            moveTo(13.0f, 9.0f)
            horizontalLineToRelative(4.2f)
            verticalLineToRelative(1.7f)
            horizontalLineToRelative(-2.5f)
            verticalLineToRelative(2.6f)
            horizontalLineToRelative(2.5f)
            verticalLineTo(15.0f)
            horizontalLineTo(13.0f)
            close()
        }.also { _ClosedCaption = it }

    private var _CheckCircle: ImageVector? = null
    val CheckCircle: ImageVector
        get() = _CheckCircle ?: icon("CheckCircle", evenOdd = true) {
            moveTo(12.0f, 2.0f)
            curveTo(6.48f, 2.0f, 2.0f, 6.48f, 2.0f, 12.0f)
            reflectiveCurveToRelative(4.48f, 10.0f, 10.0f, 10.0f)
            reflectiveCurveToRelative(10.0f, -4.48f, 10.0f, -10.0f)
            reflectiveCurveTo(17.52f, 2.0f, 12.0f, 2.0f)
            close()
            moveTo(10.0f, 17.0f)
            lineToRelative(-5.0f, -5.0f)
            lineToRelative(1.41f, -1.41f)
            lineTo(10.0f, 14.17f)
            lineToRelative(7.59f, -7.59f)
            lineTo(19.0f, 8.0f)
            lineToRelative(-9.0f, 9.0f)
            close()
        }.also { _CheckCircle = it }

    private var _BrightnessMedium: ImageVector? = null
    val BrightnessMedium: ImageVector
        get() = _BrightnessMedium ?: icon("BrightnessMedium") {
            moveTo(12.0f, 7.0f)
            curveToRelative(-2.76f, 0.0f, -5.0f, 2.24f, -5.0f, 5.0f)
            reflectiveCurveToRelative(2.24f, 5.0f, 5.0f, 5.0f)
            reflectiveCurveToRelative(5.0f, -2.24f, 5.0f, -5.0f)
            reflectiveCurveToRelative(-2.24f, -5.0f, -5.0f, -5.0f)
            close()
            moveTo(2.0f, 13.0f)
            horizontalLineToRelative(2.0f)
            curveToRelative(0.55f, 0.0f, 1.0f, -0.45f, 1.0f, -1.0f)
            reflectiveCurveToRelative(-0.45f, -1.0f, -1.0f, -1.0f)
            horizontalLineTo(2.0f)
            curveToRelative(-0.55f, 0.0f, -1.0f, 0.45f, -1.0f, 1.0f)
            reflectiveCurveToRelative(0.45f, 1.0f, 1.0f, 1.0f)
            close()
            moveTo(20.0f, 13.0f)
            horizontalLineToRelative(2.0f)
            curveToRelative(0.55f, 0.0f, 1.0f, -0.45f, 1.0f, -1.0f)
            reflectiveCurveToRelative(-0.45f, -1.0f, -1.0f, -1.0f)
            horizontalLineToRelative(-2.0f)
            curveToRelative(-0.55f, 0.0f, -1.0f, 0.45f, -1.0f, 1.0f)
            reflectiveCurveToRelative(0.45f, 1.0f, 1.0f, 1.0f)
            close()
            moveTo(11.0f, 2.0f)
            verticalLineToRelative(2.0f)
            curveToRelative(0.0f, 0.55f, 0.45f, 1.0f, 1.0f, 1.0f)
            reflectiveCurveToRelative(1.0f, -0.45f, 1.0f, -1.0f)
            verticalLineTo(2.0f)
            curveToRelative(0.0f, -0.55f, -0.45f, -1.0f, -1.0f, -1.0f)
            reflectiveCurveToRelative(-1.0f, 0.45f, -1.0f, 1.0f)
            close()
            moveTo(11.0f, 20.0f)
            verticalLineToRelative(2.0f)
            curveToRelative(0.0f, 0.55f, 0.45f, 1.0f, 1.0f, 1.0f)
            reflectiveCurveToRelative(1.0f, -0.45f, 1.0f, -1.0f)
            verticalLineToRelative(-2.0f)
            curveToRelative(0.0f, -0.55f, -0.45f, -1.0f, -1.0f, -1.0f)
            reflectiveCurveToRelative(-1.0f, 0.45f, -1.0f, 1.0f)
            close()
            moveTo(5.99f, 4.58f)
            arcToRelative(1.0f, 1.0f, 0.0f, false, false, -1.41f, 0.0f)
            arcToRelative(1.0f, 1.0f, 0.0f, false, false, 0.0f, 1.41f)
            lineToRelative(1.06f, 1.06f)
            curveToRelative(0.39f, 0.39f, 1.03f, 0.39f, 1.41f, 0.0f)
            reflectiveCurveToRelative(0.39f, -1.03f, 0.0f, -1.41f)
            lineTo(5.99f, 4.58f)
            close()
            moveTo(18.36f, 16.95f)
            arcToRelative(1.0f, 1.0f, 0.0f, false, false, -1.41f, 0.0f)
            arcToRelative(1.0f, 1.0f, 0.0f, false, false, 0.0f, 1.41f)
            lineToRelative(1.06f, 1.06f)
            curveToRelative(0.39f, 0.39f, 1.03f, 0.39f, 1.41f, 0.0f)
            curveToRelative(0.39f, -0.39f, 0.39f, -1.03f, 0.0f, -1.41f)
            lineToRelative(-1.06f, -1.06f)
            close()
            moveTo(19.42f, 4.58f)
            arcToRelative(1.0f, 1.0f, 0.0f, false, false, 0.0f, -1.41f)
            arcToRelative(1.0f, 1.0f, 0.0f, false, false, -1.41f, 0.0f)
            lineToRelative(-1.06f, 1.06f)
            curveToRelative(-0.39f, 0.39f, -0.39f, 1.03f, 0.0f, 1.41f)
            reflectiveCurveToRelative(1.03f, 0.39f, 1.41f, 0.0f)
            lineToRelative(1.06f, -1.06f)
            close()
            moveTo(7.05f, 16.95f)
            arcToRelative(1.0f, 1.0f, 0.0f, false, false, -1.41f, 0.0f)
            lineToRelative(-1.06f, 1.06f)
            curveToRelative(-0.39f, 0.39f, -0.39f, 1.03f, 0.0f, 1.41f)
            reflectiveCurveToRelative(1.03f, 0.39f, 1.41f, 0.0f)
            lineToRelative(1.06f, -1.06f)
            curveToRelative(0.39f, -0.39f, 0.39f, -1.03f, 0.0f, -1.41f)
            close()
        }.also { _BrightnessMedium = it }

    private var _Audiotrack: ImageVector? = null
    val Audiotrack: ImageVector
        get() = _Audiotrack ?: icon("Audiotrack") {
            moveTo(12.0f, 3.0f)
            verticalLineToRelative(10.55f)
            curveToRelative(-0.59f, -0.34f, -1.27f, -0.55f, -2.0f, -0.55f)
            curveToRelative(-2.21f, 0.0f, -4.0f, 1.79f, -4.0f, 4.0f)
            reflectiveCurveToRelative(1.79f, 4.0f, 4.0f, 4.0f)
            reflectiveCurveToRelative(4.0f, -1.79f, 4.0f, -4.0f)
            verticalLineTo(7.0f)
            horizontalLineToRelative(4.0f)
            verticalLineTo(3.0f)
            horizontalLineToRelative(-6.0f)
            close()
        }.also { _Audiotrack = it }

    private var _AspectRatio: ImageVector? = null
    val AspectRatio: ImageVector
        get() = _AspectRatio ?: icon("AspectRatio", evenOdd = true) {
            moveTo(21.0f, 3.0f)
            horizontalLineTo(3.0f)
            curveToRelative(-1.1f, 0.0f, -2.0f, 0.9f, -2.0f, 2.0f)
            verticalLineToRelative(14.0f)
            curveToRelative(0.0f, 1.1f, 0.9f, 2.0f, 2.0f, 2.0f)
            horizontalLineToRelative(18.0f)
            curveToRelative(1.1f, 0.0f, 2.0f, -0.9f, 2.0f, -2.0f)
            verticalLineTo(5.0f)
            curveToRelative(0.0f, -1.1f, -0.9f, -2.0f, -2.0f, -2.0f)
            close()
            moveTo(3.0f, 19.0f)
            verticalLineTo(5.0f)
            horizontalLineToRelative(18.0f)
            verticalLineToRelative(14.0f)
            horizontalLineTo(3.0f)
            close()
            moveTo(9.0f, 9.0f)
            horizontalLineTo(5.0f)
            verticalLineToRelative(4.0f)
            horizontalLineToRelative(2.0f)
            verticalLineToRelative(-2.0f)
            horizontalLineToRelative(2.0f)
            verticalLineTo(9.0f)
            close()
            moveTo(15.0f, 15.0f)
            horizontalLineToRelative(4.0f)
            verticalLineToRelative(-4.0f)
            horizontalLineToRelative(-2.0f)
            verticalLineToRelative(2.0f)
            horizontalLineToRelative(-2.0f)
            verticalLineToRelative(2.0f)
            close()
        }.also { _AspectRatio = it }
}
