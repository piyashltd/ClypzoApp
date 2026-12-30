package com.clypzo.tv

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/**
 * Real vector icons for the TV player, copied from the phone app's
 * `AppIcons.kt` (Material Icons filled/baseline 24dp path data,
 * Apache-2.0) so the TV app needs no material-icons dependency and no
 * canvas-drawn approximations. Each icon is built lazily and cached.
 */
object TvIcons {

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

    private var _Replay10: ImageVector? = null
    val Replay10: ImageVector
        get() = _Replay10 ?: icon("Replay10") {
            moveTo(11.99f, 5.0f)
            verticalLineTo(1.0f)
            lineToRelative(-5.0f, 5.0f)
            lineToRelative(5.0f, 5.0f)
            verticalLineTo(7.0f)
            curveToRelative(3.31f, 0.0f, 6.0f, 2.69f, 6.0f, 6.0f)
            reflectiveCurveToRelative(-2.69f, 6.0f, -6.0f, 6.0f)
            reflectiveCurveToRelative(-6.0f, -2.69f, -6.0f, -6.0f)
            horizontalLineToRelative(-2.0f)
            curveToRelative(0.0f, 4.42f, 3.58f, 8.0f, 8.0f, 8.0f)
            reflectiveCurveToRelative(8.0f, -3.58f, 8.0f, -8.0f)
            reflectiveCurveToRelative(-3.58f, -8.0f, -8.0f, -8.0f)
            moveTo(10.89f, 16.0f)
            horizontalLineToRelative(-0.85f)
            verticalLineToRelative(-3.26f)
            lineToRelative(-1.01f, 0.31f)
            verticalLineToRelative(-0.69f)
            lineToRelative(1.77f, -0.63f)
            horizontalLineToRelative(0.09f)
            close()
            moveTo(15.17f, 14.24f)
            curveToRelative(0.0f, 0.32f, -0.03f, 0.6f, -0.1f, 0.82f)
            reflectiveCurveToRelative(-0.17f, 0.42f, -0.29f, 0.57f)
            reflectiveCurveToRelative(-0.28f, 0.26f, -0.45f, 0.33f)
            reflectiveCurveToRelative(-0.37f, 0.1f, -0.59f, 0.1f)
            reflectiveCurveToRelative(-0.41f, -0.03f, -0.59f, -0.1f)
            reflectiveCurveToRelative(-0.33f, -0.18f, -0.46f, -0.33f)
            reflectiveCurveToRelative(-0.23f, -0.34f, -0.3f, -0.57f)
            reflectiveCurveToRelative(-0.11f, -0.5f, -0.11f, -0.82f)
            verticalLineToRelative(-0.74f)
            curveToRelative(0.0f, -0.32f, 0.03f, -0.6f, 0.1f, -0.82f)
            reflectiveCurveToRelative(0.17f, -0.42f, 0.29f, -0.57f)
            reflectiveCurveToRelative(0.28f, -0.26f, 0.45f, -0.33f)
            reflectiveCurveToRelative(0.37f, -0.1f, 0.59f, -0.1f)
            reflectiveCurveToRelative(0.41f, 0.03f, 0.59f, 0.1f)
            reflectiveCurveToRelative(0.33f, 0.18f, 0.46f, 0.33f)
            reflectiveCurveToRelative(0.23f, 0.34f, 0.3f, 0.57f)
            reflectiveCurveToRelative(0.11f, 0.5f, 0.11f, 0.82f)
            close()
            moveTo(14.32f, 13.38f)
            curveToRelative(0.0f, -0.19f, -0.01f, -0.35f, -0.04f, -0.48f)
            reflectiveCurveToRelative(-0.07f, -0.23f, -0.12f, -0.31f)
            reflectiveCurveToRelative(-0.11f, -0.14f, -0.19f, -0.17f)
            reflectiveCurveToRelative(-0.16f, -0.05f, -0.25f, -0.05f)
            reflectiveCurveToRelative(-0.18f, 0.02f, -0.25f, 0.05f)
            reflectiveCurveToRelative(-0.14f, 0.09f, -0.19f, 0.17f)
            reflectiveCurveToRelative(-0.09f, 0.18f, -0.12f, 0.31f)
            reflectiveCurveToRelative(-0.04f, 0.29f, -0.04f, 0.48f)
            verticalLineToRelative(0.97f)
            curveToRelative(0.0f, 0.19f, 0.01f, 0.35f, 0.04f, 0.48f)
            reflectiveCurveToRelative(0.07f, 0.24f, 0.12f, 0.32f)
            reflectiveCurveToRelative(0.11f, 0.14f, 0.19f, 0.17f)
            reflectiveCurveToRelative(0.16f, 0.05f, 0.25f, 0.05f)
            reflectiveCurveToRelative(0.18f, -0.02f, 0.25f, -0.05f)
            reflectiveCurveToRelative(0.14f, -0.09f, 0.19f, -0.17f)
            reflectiveCurveToRelative(0.09f, -0.19f, 0.11f, -0.32f)
            reflectiveCurveToRelative(0.04f, -0.29f, 0.04f, -0.48f)
            verticalLineToRelative(-0.97f)
            close()
        }.also { _Replay10 = it }

    private var _Forward10: ImageVector? = null
    val Forward10: ImageVector
        get() = _Forward10 ?: icon("Forward10") {
            moveTo(18.0f, 13.0f)
            curveToRelative(0.0f, 3.31f, -2.69f, 6.0f, -6.0f, 6.0f)
            reflectiveCurveToRelative(-6.0f, -2.69f, -6.0f, -6.0f)
            reflectiveCurveToRelative(2.69f, -6.0f, 6.0f, -6.0f)
            verticalLineToRelative(4.0f)
            lineToRelative(5.0f, -5.0f)
            lineToRelative(-5.0f, -5.0f)
            verticalLineToRelative(4.0f)
            curveToRelative(-4.42f, 0.0f, -8.0f, 3.58f, -8.0f, 8.0f)
            reflectiveCurveToRelative(3.58f, 8.0f, 8.0f, 8.0f)
            reflectiveCurveToRelative(8.0f, -3.58f, 8.0f, -8.0f)
            close()
            moveTo(10.86f, 15.94f)
            verticalLineToRelative(-4.27f)
            horizontalLineToRelative(-0.09f)
            lineTo(9.0f, 12.3f)
            verticalLineToRelative(0.69f)
            lineToRelative(1.01f, -0.31f)
            verticalLineToRelative(3.26f)
            close()
            moveTo(12.25f, 13.44f)
            verticalLineToRelative(0.74f)
            curveToRelative(0.0f, 1.9f, 1.31f, 1.82f, 1.44f, 1.82f)
            curveToRelative(0.14f, 0.0f, 1.44f, 0.09f, 1.44f, -1.82f)
            verticalLineToRelative(-0.74f)
            curveToRelative(0.0f, -1.9f, -1.31f, -1.82f, -1.44f, -1.82f)
            curveToRelative(-0.14f, 0.0f, -1.44f, -0.09f, -1.44f, 1.82f)
            moveTo(14.29f, 13.32f)
            verticalLineToRelative(0.97f)
            curveToRelative(0.0f, 0.77f, -0.21f, 1.03f, -0.59f, 1.03f)
            reflectiveCurveToRelative(-0.6f, -0.26f, -0.6f, -1.03f)
            verticalLineToRelative(-0.97f)
            curveToRelative(0.0f, -0.75f, 0.22f, -1.01f, 0.59f, -1.01f)
            curveToRelative(0.38f, -0.01f, 0.6f, 0.26f, 0.6f, 1.01f)
        }.also { _Forward10 = it }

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

    private var _ClosedCaption: ImageVector? = null
    val ClosedCaption: ImageVector
        get() = _ClosedCaption ?: icon("ClosedCaption") {
            moveTo(19.0f, 4.0f)
            horizontalLineTo(5.0f)
            curveToRelative(-1.11f, 0.0f, -2.0f, 0.9f, -2.0f, 2.0f)
            verticalLineToRelative(12.0f)
            curveToRelative(0.0f, 1.1f, 0.89f, 2.0f, 2.0f, 2.0f)
            horizontalLineToRelative(14.0f)
            curveToRelative(1.1f, 0.0f, 2.0f, -0.9f, 2.0f, -2.0f)
            verticalLineTo(6.0f)
            curveToRelative(0.0f, -1.1f, -0.9f, -2.0f, -2.0f, -2.0f)
            close()
            moveTo(11.0f, 11.0f)
            horizontalLineTo(9.5f)
            verticalLineToRelative(-0.5f)
            horizontalLineToRelative(-2.0f)
            verticalLineToRelative(3.0f)
            horizontalLineToRelative(2.0f)
            verticalLineTo(13.0f)
            horizontalLineTo(11.0f)
            verticalLineToRelative(1.0f)
            curveToRelative(0.0f, 0.55f, -0.45f, 1.0f, -1.0f, 1.0f)
            horizontalLineTo(7.0f)
            curveToRelative(-0.55f, 0.0f, -1.0f, -0.45f, -1.0f, -1.0f)
            verticalLineToRelative(-4.0f)
            curveToRelative(0.0f, -0.55f, 0.45f, -1.0f, 1.0f, -1.0f)
            horizontalLineToRelative(3.0f)
            curveToRelative(0.55f, 0.0f, 1.0f, 0.45f, 1.0f, 1.0f)
            verticalLineToRelative(1.0f)
            close()
            moveTo(18.0f, 11.0f)
            horizontalLineToRelative(-1.5f)
            verticalLineToRelative(-0.5f)
            horizontalLineToRelative(-2.0f)
            verticalLineToRelative(3.0f)
            horizontalLineToRelative(2.0f)
            verticalLineTo(13.0f)
            horizontalLineTo(18.0f)
            verticalLineToRelative(1.0f)
            curveToRelative(0.0f, 0.55f, -0.45f, 1.0f, -1.0f, 1.0f)
            horizontalLineToRelative(-3.0f)
            curveToRelative(-0.55f, 0.0f, -1.0f, -0.45f, -1.0f, -1.0f)
            verticalLineToRelative(-4.0f)
            curveToRelative(0.0f, -0.55f, 0.45f, -1.0f, 1.0f, -1.0f)
            horizontalLineToRelative(3.0f)
            curveToRelative(0.55f, 0.0f, 1.0f, 0.45f, 1.0f, 1.0f)
            verticalLineToRelative(1.0f)
            close()
        }.also { _ClosedCaption = it }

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

    private var _HighQuality: ImageVector? = null
    val HighQuality: ImageVector
        get() = _HighQuality ?: icon("HighQuality") {
            moveTo(19.0f, 4.0f)
            horizontalLineTo(5.0f)
            curveToRelative(-1.11f, 0.0f, -2.0f, 0.9f, -2.0f, 2.0f)
            verticalLineToRelative(12.0f)
            curveToRelative(0.0f, 1.1f, 0.89f, 2.0f, 2.0f, 2.0f)
            horizontalLineToRelative(14.0f)
            curveToRelative(1.1f, 0.0f, 2.0f, -0.9f, 2.0f, -2.0f)
            verticalLineTo(6.0f)
            curveToRelative(0.0f, -1.1f, -0.9f, -2.0f, -2.0f, -2.0f)
            close()
            moveTo(11.0f, 15.0f)
            horizontalLineTo(9.5f)
            verticalLineToRelative(-2.0f)
            horizontalLineToRelative(-2.0f)
            verticalLineToRelative(2.0f)
            horizontalLineTo(6.0f)
            verticalLineTo(9.0f)
            horizontalLineToRelative(1.5f)
            verticalLineToRelative(2.5f)
            horizontalLineToRelative(2.0f)
            verticalLineTo(9.0f)
            horizontalLineTo(11.0f)
            verticalLineToRelative(6.0f)
            close()
            moveTo(18.0f, 14.0f)
            curveToRelative(0.0f, 0.55f, -0.45f, 1.0f, -1.0f, 1.0f)
            horizontalLineToRelative(-0.75f)
            verticalLineToRelative(1.5f)
            horizontalLineToRelative(-1.5f)
            verticalLineTo(15.0f)
            horizontalLineTo(14.0f)
            curveToRelative(-0.55f, 0.0f, -1.0f, -0.45f, -1.0f, -1.0f)
            verticalLineToRelative(-4.0f)
            curveToRelative(0.0f, -0.55f, 0.45f, -1.0f, 1.0f, -1.0f)
            horizontalLineToRelative(3.0f)
            curveToRelative(0.55f, 0.0f, 1.0f, 0.45f, 1.0f, 1.0f)
            verticalLineToRelative(4.0f)
            close()
            moveTo(14.5f, 13.5f)
            horizontalLineToRelative(2.0f)
            verticalLineToRelative(-3.0f)
            horizontalLineToRelative(-2.0f)
            verticalLineToRelative(3.0f)
            close()
        }.also { _HighQuality = it }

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

    private var _Headphones: ImageVector? = null
    val Headphones: ImageVector
        get() = _Headphones ?: icon("Headphones") {
            moveTo(12.0f, 1.0f)
            curveToRelative(-4.97f, 0.0f, -9.0f, 4.03f, -9.0f, 9.0f)
            verticalLineToRelative(7.0f)
            curveToRelative(0.0f, 1.66f, 1.34f, 3.0f, 3.0f, 3.0f)
            horizontalLineToRelative(3.0f)
            verticalLineToRelative(-8.0f)
            horizontalLineTo(5.0f)
            verticalLineToRelative(-2.0f)
            curveToRelative(0.0f, -3.87f, 3.13f, -7.0f, 7.0f, -7.0f)
            reflectiveCurveToRelative(7.0f, 3.13f, 7.0f, 7.0f)
            verticalLineToRelative(2.0f)
            horizontalLineToRelative(-4.0f)
            verticalLineToRelative(8.0f)
            horizontalLineToRelative(3.0f)
            curveToRelative(1.66f, 0.0f, 3.0f, -1.34f, 3.0f, -3.0f)
            verticalLineToRelative(-7.0f)
            curveToRelative(0.0f, -4.97f, -4.03f, -9.0f, -9.0f, -9.0f)
            close()
        }.also { _Headphones = it }

    private var _PlaylistPlay: ImageVector? = null
    val PlaylistPlay: ImageVector
        get() = _PlaylistPlay ?: icon("PlaylistPlay") {
            moveTo(3.0f, 10.0f)
            horizontalLineToRelative(11.0f)
            verticalLineToRelative(2.0f)
            horizontalLineTo(3.0f)
            verticalLineToRelative(-2.0f)
            close()
            moveTo(3.0f, 6.0f)
            horizontalLineToRelative(11.0f)
            verticalLineToRelative(2.0f)
            horizontalLineTo(3.0f)
            verticalLineToRelative(-2.0f)
            close()
            moveTo(3.0f, 14.0f)
            horizontalLineToRelative(7.0f)
            verticalLineToRelative(2.0f)
            horizontalLineTo(3.0f)
            verticalLineToRelative(-2.0f)
            close()
            moveTo(16.0f, 13.0f)
            verticalLineToRelative(8.0f)
            lineToRelative(6.0f, -4.0f)
            close()
        }.also { _PlaylistPlay = it }

    private var _MoreVert: ImageVector? = null
    val MoreVert: ImageVector
        get() = _MoreVert ?: icon("MoreVert") {
            moveTo(12.0f, 8.0f)
            curveToRelative(1.1f, 0.0f, 2.0f, -0.9f, 2.0f, -2.0f)
            reflectiveCurveToRelative(-0.9f, -2.0f, -2.0f, -2.0f)
            reflectiveCurveToRelative(-2.0f, 0.9f, -2.0f, 2.0f)
            reflectiveCurveToRelative(0.9f, 2.0f, 2.0f, 2.0f)
            close()
            moveTo(12.0f, 10.0f)
            curveToRelative(-1.1f, 0.0f, -2.0f, 0.9f, -2.0f, 2.0f)
            reflectiveCurveToRelative(0.9f, 2.0f, 2.0f, 2.0f)
            reflectiveCurveToRelative(2.0f, -0.9f, 2.0f, -2.0f)
            reflectiveCurveToRelative(-0.9f, -2.0f, -2.0f, -2.0f)
            close()
            moveTo(12.0f, 16.0f)
            curveToRelative(-1.1f, 0.0f, -2.0f, 0.9f, -2.0f, 2.0f)
            reflectiveCurveToRelative(0.9f, 2.0f, 2.0f, 2.0f)
            reflectiveCurveToRelative(2.0f, -0.9f, 2.0f, -2.0f)
            reflectiveCurveToRelative(-0.9f, -2.0f, -2.0f, -2.0f)
            close()
        }.also { _MoreVert = it }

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

    private var _VolumeOff: ImageVector? = null
    val VolumeOff: ImageVector
        get() = _VolumeOff ?: icon("VolumeOff") {
            moveTo(16.5f, 12.0f)
            curveToRelative(0.0f, -1.77f, -1.02f, -3.29f, -2.5f, -4.03f)
            verticalLineToRelative(2.21f)
            lineToRelative(2.45f, 2.45f)
            curveToRelative(0.03f, -0.2f, 0.05f, -0.41f, 0.05f, -0.63f)
            close()
            moveTo(19.0f, 12.0f)
            curveToRelative(0.0f, 0.94f, -0.2f, 1.82f, -0.54f, 2.64f)
            lineToRelative(1.51f, 1.51f)
            curveToRelative(0.66f, -1.24f, 1.03f, -2.65f, 1.03f, -4.15f)
            curveToRelative(0.0f, -4.28f, -2.99f, -7.86f, -7.0f, -8.77f)
            verticalLineToRelative(2.06f)
            curveToRelative(2.89f, 0.86f, 5.0f, 3.54f, 5.0f, 6.71f)
            close()
            moveTo(4.27f, 3.0f)
            lineTo(3.0f, 4.27f)
            lineTo(7.73f, 9.0f)
            horizontalLineTo(3.0f)
            verticalLineToRelative(6.0f)
            horizontalLineToRelative(4.0f)
            lineToRelative(5.0f, 5.0f)
            verticalLineToRelative(-6.73f)
            lineToRelative(4.25f, 4.25f)
            curveToRelative(-0.67f, 0.52f, -1.42f, 0.93f, -2.25f, 1.18f)
            verticalLineToRelative(2.06f)
            curveToRelative(1.38f, -0.31f, 2.63f, -0.95f, 3.69f, -1.81f)
            lineTo(19.73f, 21.0f)
            lineTo(21.0f, 19.73f)
            lineToRelative(-9.0f, -9.0f)
            close()
            moveTo(12.0f, 4.0f)
            lineTo(9.91f, 6.09f)
            lineTo(12.0f, 8.18f)
            verticalLineTo(4.0f)
            close()
        }.also { _VolumeOff = it }

    private var _SkipPrevious: ImageVector? = null
    val SkipPrevious: ImageVector
        get() = _SkipPrevious ?: icon("SkipPrevious") {
            moveTo(6.0f, 6.0f)
            horizontalLineToRelative(2.0f)
            verticalLineToRelative(12.0f)
            horizontalLineTo(6.0f)
            verticalLineToRelative(-12.0f)
            close()
            moveTo(9.5f, 12.0f)
            lineToRelative(8.5f, 6.0f)
            verticalLineTo(6.0f)
            close()
        }.also { _SkipPrevious = it }

    private var _GraphicEq: ImageVector? = null
    val GraphicEq: ImageVector
        get() = _GraphicEq ?: icon("GraphicEq") {
            moveTo(3.0f, 10.0f)
            horizontalLineToRelative(2.0f)
            verticalLineToRelative(4.0f)
            horizontalLineTo(3.0f)
            verticalLineToRelative(-4.0f)
            close()
            moveTo(7.0f, 6.0f)
            horizontalLineToRelative(2.0f)
            verticalLineToRelative(12.0f)
            horizontalLineTo(7.0f)
            verticalLineToRelative(-12.0f)
            close()
            moveTo(11.0f, 2.0f)
            horizontalLineToRelative(2.0f)
            verticalLineToRelative(20.0f)
            horizontalLineTo(11.0f)
            verticalLineToRelative(-20.0f)
            close()
            moveTo(15.0f, 10.0f)
            horizontalLineToRelative(2.0f)
            verticalLineToRelative(4.0f)
            horizontalLineTo(15.0f)
            verticalLineToRelative(-4.0f)
            close()
            moveTo(19.0f, 6.0f)
            horizontalLineToRelative(2.0f)
            verticalLineToRelative(12.0f)
            horizontalLineTo(19.0f)
            verticalLineToRelative(-12.0f)
            close()
        }.also { _GraphicEq = it }

    /** Resizer: Fit — full frame with a smaller centred picture. */
    private var _AspectFit: ImageVector? = null
    val AspectFit: ImageVector
        get() = _AspectFit ?: icon("AspectFit", evenOdd = true) {
            moveTo(3.0f, 5.0f)
            horizontalLineToRelative(18.0f)
            verticalLineToRelative(14.0f)
            horizontalLineTo(3.0f)
            verticalLineToRelative(-14.0f)
            close()
            moveTo(5.0f, 7.0f)
            verticalLineToRelative(10.0f)
            horizontalLineToRelative(14.0f)
            verticalLineTo(7.0f)
            horizontalLineTo(5.0f)
            close()
            moveTo(8.0f, 9.0f)
            horizontalLineToRelative(8.0f)
            verticalLineToRelative(6.0f)
            horizontalLineTo(8.0f)
            verticalLineToRelative(-6.0f)
            close()
        }.also { _AspectFit = it }

    /** Resizer: Crop/Fill — picture bleeding past the frame edges. */
    private var _AspectCrop: ImageVector? = null
    val AspectCrop: ImageVector
        get() = _AspectCrop ?: icon("AspectCrop", evenOdd = true) {
            moveTo(8.0f, 3.0f)
            horizontalLineToRelative(8.0f)
            verticalLineToRelative(5.0f)
            horizontalLineToRelative(5.0f)
            verticalLineToRelative(8.0f)
            horizontalLineToRelative(-5.0f)
            verticalLineToRelative(5.0f)
            horizontalLineTo(8.0f)
            verticalLineToRelative(-5.0f)
            horizontalLineTo(3.0f)
            verticalLineTo(8.0f)
            horizontalLineToRelative(5.0f)
            verticalLineTo(3.0f)
            close()
            moveTo(10.0f, 5.0f)
            verticalLineToRelative(5.0f)
            horizontalLineTo(5.0f)
            verticalLineToRelative(4.0f)
            horizontalLineToRelative(5.0f)
            verticalLineToRelative(5.0f)
            horizontalLineToRelative(4.0f)
            verticalLineToRelative(-5.0f)
            horizontalLineToRelative(5.0f)
            verticalLineToRelative(-4.0f)
            horizontalLineToRelative(-5.0f)
            verticalLineTo(5.0f)
            horizontalLineTo(10.0f)
            close()
        }.also { _AspectCrop = it }

    /** Resizer: Zoom — expanding corner arrows. */
    private var _AspectZoom: ImageVector? = null
    val AspectZoom: ImageVector
        get() = _AspectZoom ?: icon("AspectZoom") {
            moveTo(4.0f, 4.0f)
            horizontalLineToRelative(6.0f)
            verticalLineToRelative(2.0f)
            horizontalLineTo(6.0f)
            verticalLineToRelative(4.0f)
            horizontalLineTo(4.0f)
            verticalLineToRelative(-6.0f)
            close()
            moveTo(14.0f, 4.0f)
            horizontalLineToRelative(6.0f)
            verticalLineToRelative(6.0f)
            horizontalLineToRelative(-2.0f)
            verticalLineTo(6.0f)
            horizontalLineToRelative(-4.0f)
            verticalLineTo(4.0f)
            close()
            moveTo(4.0f, 14.0f)
            horizontalLineToRelative(2.0f)
            verticalLineToRelative(4.0f)
            horizontalLineToRelative(4.0f)
            verticalLineToRelative(2.0f)
            horizontalLineTo(4.0f)
            verticalLineToRelative(-6.0f)
            close()
            moveTo(18.0f, 14.0f)
            horizontalLineToRelative(2.0f)
            verticalLineToRelative(6.0f)
            horizontalLineToRelative(-6.0f)
            verticalLineToRelative(-2.0f)
            horizontalLineToRelative(4.0f)
            verticalLineToRelative(-4.0f)
            close()
        }.also { _AspectZoom = it }

    private var _ArrowDropDown: ImageVector? = null
    val ArrowDropDown: ImageVector
        get() = _ArrowDropDown ?: icon("ArrowDropDown") {
            moveTo(7.0f, 10.0f)
            lineToRelative(5.0f, 5.0f)
            lineToRelative(5.0f, -5.0f)
            close()
        }.also { _ArrowDropDown = it }
}
