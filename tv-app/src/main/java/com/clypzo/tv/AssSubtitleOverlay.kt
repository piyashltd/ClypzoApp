package com.clypzo.tv

import android.content.Context
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.math.max
import kotlin.math.min

private const val BTS_FONT_ASSET = "fonts/BTSPro-Sub.ttf"
private const val BTS_FONT_URL = "https://clypzo.pages.dev/fonts/BTSPro-Sub.ttf"
private const val BTS_FONT_CACHE = "fonts/BTSPro-Sub.ttf"

/**
 * The BTSPro-Sub typeface, resolved exactly like the overlay resolves it:
 * bundled asset if present, else the cacheDir copy, else downloaded once
 * from https://clypzo.pages.dev/fonts/BTSPro-Sub.ttf into the cache.
 * Null until ready (callers fall back to the platform default). Downloads
 * are single-flight, so the overlay and this can resolve concurrently.
 */
@Composable
fun rememberBtsSubtitleTypeface(): Typeface? {
    val context = LocalContext.current
    var typeface by remember(context) {
        mutableStateOf(loadBundledOrCachedTypeface(context))
    }
    LaunchedEffect(context) {
        if (typeface == null) {
            downloadTypeface(context)?.let { typeface = it }
        }
    }
    return typeface
}

/**
 * Renders the active ASS events of [document] at [positionMs] over its
 * container (place it on top of the player surface, sized to the video area).
 *
 * Drawing is done on a [Canvas] with a native [Paint] so outline, shadow,
 * opaque-box (borderStyle 3) and the BTS subtitle font are all honored.
 * Style font size, margins and `\pos` are in PlayRes coordinates and scaled
 * to the container (font/vertical by height, horizontal by width).
 * [sizeMultiplier] scales the font on top of the style size,
 * [colorOverride] replaces the primary color, and [backgroundEnabled] draws
 * a translucent box behind the text.
 *
 * Font resolution: `assets/fonts/BTSPro-Sub.ttf` if bundled, else a cached
 * copy in `cacheDir/fonts/`, else downloaded once from
 * https://clypzo.pages.dev/fonts/BTSPro-Sub.ttf into the cache and applied
 * when ready; the platform default typeface is used until then. The TV app
 * does not bundle the font binary, so the runtime download + cache is its
 * normal path. [bottomLiftFraction] raises bottom-aligned (non-positioned)
 * events by that fraction of the height, e.g. above visible controls.
 *
 * Ported from the phone app (`com.clypzo.app.subtitle`) into
 * `com.clypzo.tv`; [rememberBtsSubtitleTypeface] additionally exposes the
 * resolved font so embedded subtitles can use it via CaptionStyleCompat.
 */
@Composable
fun AssSubtitleOverlay(
    document: AssDocument?,
    positionMs: Long,
    sizeMultiplier: Float = 1f,
    colorOverride: Color? = null,
    backgroundEnabled: Boolean = false,
    bottomLiftFraction: Float = 0f,
    modifier: Modifier = Modifier,
) {
    val baseTypeface = rememberBtsSubtitleTypeface()

    val typefaces = remember(baseTypeface) { StyledTypefaces(baseTypeface) }
    val fillOverrideArgb = colorOverride?.toArgb()
    val multiplier = sizeMultiplier.coerceIn(0.1f, 4f)

    BoxWithConstraints(modifier = modifier) {
        val doc = document ?: return@BoxWithConstraints
        val active = doc.activeAt(positionMs)
        if (active.isEmpty()) return@BoxWithConstraints

        Canvas(modifier = Modifier.fillMaxSize()) {
            drawSubtitles(
                document = doc,
                events = active,
                typefaces = typefaces,
                sizeMultiplier = multiplier,
                colorOverrideArgb = fillOverrideArgb,
                backgroundEnabled = backgroundEnabled,
                bottomLiftFraction = bottomLiftFraction.coerceIn(0f, 0.9f),
            )
        }
    }
}

/** Normal/bold/italic variants derived once from the resolved base typeface. */
private class StyledTypefaces(base: Typeface?) {
    private val root: Typeface = base ?: Typeface.DEFAULT
    private val normal: Typeface = Typeface.create(root, Typeface.NORMAL)
    private val bold: Typeface = Typeface.create(root, Typeface.BOLD)
    private val italic: Typeface = Typeface.create(root, Typeface.ITALIC)
    private val boldItalic: Typeface = Typeface.create(root, Typeface.BOLD_ITALIC)

    fun get(bold: Boolean, italic: Boolean): Typeface = when {
        bold && italic -> boldItalic
        bold -> this.bold
        italic -> this.italic
        else -> normal
    }
}

private class EventLayout(
    val event: AssEvent,
    val style: AssStyle,
    val paint: Paint,
    val lines: List<String>,
    val lineWidths: List<Float>,
    val blockWidth: Float,
    val blockHeight: Float,
    val lineHeight: Float,
    val alignment: Int,
    val hasPos: Boolean,
    val fillColor: Int,
    var left: Float,
    var top: Float,
)

private fun DrawScope.drawSubtitles(
    document: AssDocument,
    events: List<AssEvent>,
    typefaces: StyledTypefaces,
    sizeMultiplier: Float,
    colorOverrideArgb: Int?,
    backgroundEnabled: Boolean,
    bottomLiftFraction: Float = 0f,
) {
    if (size.width <= 0f || size.height <= 0f) return
    val scaleX = size.width / document.playResX.coerceAtLeast(1)
    val scaleY = size.height / document.playResY.coerceAtLeast(1)

    val layouts = events.mapNotNull { event ->
        layoutEvent(
            document = document,
            event = event,
            typefaces = typefaces,
            scaleX = scaleX,
            scaleY = scaleY,
            sizeMultiplier = sizeMultiplier,
            colorOverrideArgb = colorOverrideArgb,
        )
    }
    if (layouts.isEmpty()) return

    // Lift bottom-aligned dialogue above the player controls when asked;
    // positioned (\pos) signs and top/middle events stay where authored.
    if (bottomLiftFraction > 0f) {
        val lift = size.height * bottomLiftFraction
        for (layout in layouts) {
            if (!layout.hasPos && (layout.alignment - 1) / 3 == 0) {
                layout.top -= lift
            }
        }
    }

    // Stack simultaneous non-positioned events sharing an alignment so they
    // do not draw on top of each other (bottom stacks up, top/middle down).
    val stackedHeight = HashMap<Int, Float>()
    val gap = 4f * scaleY
    for (layout in layouts) {
        if (layout.hasPos) continue
        val already = stackedHeight[layout.alignment] ?: 0f
        if (already > 0f) {
            val row = (layout.alignment - 1) / 3 // 0 bottom, 1 middle, 2 top
            layout.top += if (row == 0) -already else already
        }
        stackedHeight[layout.alignment] = already + layout.blockHeight + gap
    }

    val canvas = drawContext.canvas.nativeCanvas
    for (layout in layouts) {
        drawEvent(canvas, layout, scaleX, scaleY, backgroundEnabled)
    }
}

private fun DrawScope.layoutEvent(
    document: AssDocument,
    event: AssEvent,
    typefaces: StyledTypefaces,
    scaleX: Float,
    scaleY: Float,
    sizeMultiplier: Float,
    colorOverrideArgb: Int?,
): EventLayout? {
    val style = document.styleFor(event)
    val alignment = (event.alignmentOverride ?: style.alignment).let {
        if (it in 1..9) it else 2
    }
    val column = (alignment - 1) % 3 // 0 left, 1 center, 2 right
    val row = (alignment - 1) / 3 // 0 bottom, 1 middle, 2 top

    val bold = event.boldOverride ?: style.bold
    val italic = event.italicOverride ?: style.italic
    val styleScaleX = (event.scaleXOverride ?: style.scaleX).coerceIn(10f, 400f)
    val styleScaleY = (event.scaleYOverride ?: style.scaleY).coerceIn(10f, 400f)
    // Clamp both ends: a malformed ASS (tiny PlayRes, huge font)
    // must not create unbounded paint work on a low-end TV.
    val fontSizePx = ((event.fontSizeOverride ?: style.fontSize) *
        scaleY * sizeMultiplier * (styleScaleY / 100f))
        .coerceIn(6f, size.height * 0.25f)

    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = typefaces.get(bold, italic)
        textSize = fontSizePx
        textScaleX = styleScaleX / 100f
        if (style.spacing != 0f) {
            letterSpacing = (style.spacing * scaleX) / fontSizePx
        }
        isUnderlineText = style.underline
        isStrikeThruText = style.strikeOut
        // Synthetic bold if the resolved face has no real bold variant.
        isFakeBoldText = bold && typeface?.isBold != true
    }

    val marginL = (if (event.marginL > 0) event.marginL else style.marginL) * scaleX
    val marginR = (if (event.marginR > 0) event.marginR else style.marginR) * scaleX
    val marginV = (if (event.marginV > 0) event.marginV else style.marginV) * scaleY

    val hasPos = event.posX != null && event.posY != null
    val anchorX = if (hasPos) event.posX!! * scaleX else 0f
    val anchorY = if (hasPos) event.posY!! * scaleY else 0f

    val maxTextWidth = if (hasPos) {
        when (column) {
            0 -> size.width - anchorX - marginR
            2 -> anchorX - marginL
            else -> 2f * min(anchorX, size.width - anchorX)
        }
    } else {
        size.width - marginL - marginR
    }.coerceAtLeast(40f)

    val lines = wrapText(paint, event.text, maxTextWidth)
    if (lines.isEmpty()) return null
    val lineWidths = lines.map { paint.measureText(it) }
    val blockWidth = lineWidths.maxOrNull() ?: 0f

    val metrics = paint.fontMetrics
    val lineHeight = paint.fontSpacing
    val blockHeight = (metrics.descent - metrics.ascent) +
        lineHeight * (lines.size - 1).coerceAtLeast(0)

    val left: Float
    val top: Float
    if (hasPos) {
        left = when (column) {
            0 -> anchorX
            2 -> anchorX - blockWidth
            else -> anchorX - blockWidth / 2f
        }
        top = when (row) {
            0 -> anchorY - blockHeight
            2 -> anchorY
            else -> anchorY - blockHeight / 2f
        }
    } else {
        left = when (column) {
            0 -> marginL
            2 -> size.width - marginR - blockWidth
            else -> (size.width - blockWidth) / 2f
        }
        top = when (row) {
            0 -> size.height - marginV - blockHeight
            2 -> marginV
            else -> (size.height - blockHeight) / 2f
        }
    }

    return EventLayout(
        event = event,
        style = style,
        paint = paint,
        lines = lines,
        lineWidths = lineWidths,
        blockWidth = blockWidth,
        blockHeight = blockHeight,
        lineHeight = lineHeight,
        alignment = alignment,
        hasPos = hasPos,
        fillColor = colorOverrideArgb ?: event.colorOverride ?: style.primaryColor,
        left = left,
        top = top,
    )
}

private fun drawEvent(
    canvas: android.graphics.Canvas,
    layout: EventLayout,
    scaleX: Float,
    scaleY: Float,
    backgroundEnabled: Boolean,
) {
    val style = layout.style
    val paint = layout.paint
    val column = (layout.alignment - 1) % 3
    val opaqueBox = style.borderStyle == 3

    if (backgroundEnabled || opaqueBox) {
        val padX = 10f * scaleX
        val padY = 6f * scaleY
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.style = Paint.Style.FILL
            color = if (opaqueBox) style.backColor else 0x8C000000.toInt()
        }
        val rect = RectF(
            layout.left - padX,
            layout.top - padY,
            layout.left + layout.blockWidth + padX,
            layout.top + layout.blockHeight + padY,
        )
        val radius = 6f * scaleY
        canvas.drawRoundRect(rect, radius, radius, bgPaint)
    }

    fun drawLines(dx: Float, dy: Float) {
        val firstBaseline = layout.top - paint.fontMetrics.ascent + dy
        layout.lines.forEachIndexed { index, line ->
            val lineWidth = layout.lineWidths[index]
            val x = layout.left + dx + when (column) {
                0 -> 0f
                2 -> layout.blockWidth - lineWidth
                else -> (layout.blockWidth - lineWidth) / 2f
            }
            canvas.drawText(line, x, firstBaseline + index * layout.lineHeight, paint)
        }
    }

    if (!opaqueBox && style.shadow > 0f) {
        paint.style = Paint.Style.FILL
        paint.color = style.backColor
        val offset = style.shadow * scaleY
        drawLines(offset, offset)
    }

    if (!opaqueBox && style.outline > 0f) {
        paint.style = Paint.Style.STROKE
        paint.strokeJoin = Paint.Join.ROUND
        paint.strokeCap = Paint.Cap.ROUND
        // Stroke is centered on the glyph edge; double it so the visible
        // outline outside the glyph matches the ASS outline width.
        paint.strokeWidth = max(1f, style.outline * 2f * scaleY)
        paint.color = style.outlineColor
        drawLines(0f, 0f)
    }

    paint.style = Paint.Style.FILL
    paint.color = layout.fillColor
    drawLines(0f, 0f)
}

/** Word-wrap [text] (honoring explicit '\n') to [maxWidth] using [paint]. */
private fun wrapText(paint: Paint, text: String, maxWidth: Float): List<String> {
    val result = mutableListOf<String>()
    for (paragraph in text.split('\n')) {
        val trimmed = paragraph.trim()
        if (trimmed.isEmpty()) continue
        var current = ""
        for (word in trimmed.split(Regex("\\s+"))) {
            if (word.isEmpty()) continue
            val candidate = if (current.isEmpty()) word else "$current $word"
            when {
                paint.measureText(candidate) <= maxWidth -> current = candidate
                current.isEmpty() -> {
                    // Single word wider than the box: break it by characters.
                    var rest = word
                    while (rest.isNotEmpty() && paint.measureText(rest) > maxWidth) {
                        val count = paint.breakText(rest, true, maxWidth, null)
                            .coerceAtLeast(1)
                        result += rest.substring(0, count)
                        rest = rest.substring(count)
                    }
                    current = rest
                }
                else -> {
                    result += current
                    current = if (paint.measureText(word) <= maxWidth) {
                        word
                    } else {
                        var rest = word
                        while (rest.isNotEmpty() && paint.measureText(rest) > maxWidth) {
                            val count = paint.breakText(rest, true, maxWidth, null)
                                .coerceAtLeast(1)
                            if (paint.measureText(rest) <= maxWidth) break
                            result += rest.substring(0, count)
                            rest = rest.substring(count)
                        }
                        rest
                    }
                }
            }
        }
        if (current.isNotEmpty()) result += current
    }
    return result
}

// --------------------------------------------------------------------- font

/** Bundled asset first, then a previously downloaded cache copy. */
private fun loadBundledOrCachedTypeface(context: Context): Typeface? {
    runCatching {
        context.assets.open(BTS_FONT_ASSET).use { /* existence check */ }
        return Typeface.createFromAsset(context.assets, BTS_FONT_ASSET)
    }
    val cached = File(context.cacheDir, BTS_FONT_CACHE)
    if (cached.isFile && cached.length() > 0) {
        if (hasFontMagic(cached)) {
            runCatching { return Typeface.createFromFile(cached) }
        } else {
            cached.delete()
        }
    }
    return null
}

private val fontDownloadMutex = Mutex()

/** Download the BTS font into cacheDir once; null on any failure. */
private suspend fun downloadTypeface(context: Context): Typeface? =
    fontDownloadMutex.withLock {
        // Another resolver may have filled the cache while we waited.
        loadBundledOrCachedTypeface(context)?.let { return@withLock it }
        downloadTypefaceLocked(context)
    }

private suspend fun downloadTypefaceLocked(context: Context): Typeface? =
    withContext(Dispatchers.IO) {
        runCatching {
            val target = File(context.cacheDir, BTS_FONT_CACHE)
            if (target.isFile && hasFontMagic(target)) {
                return@runCatching Typeface.createFromFile(target)
            }
            val client = TvTrust.builder()
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(20, TimeUnit.SECONDS)
                .build()
            val request = Request.Builder()
                .url(BTS_FONT_URL)
                .header("User-Agent", "NetCutTV/${TvVersion.NAME}")
                .build()
            val bytes = client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@use null
                response.body?.bytes()
            } ?: return@runCatching null
            if (!hasFontMagic(bytes)) return@runCatching null

            target.parentFile?.mkdirs()
            val tmp = File(target.parentFile, target.name + ".tmp")
            tmp.writeBytes(bytes)
            if (!tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
            Typeface.createFromFile(target)
        }.getOrNull()
    }

/** TrueType/OpenType magic: 0x00010000, 'true', 'OTTO' or 'ttcf'. */
private fun hasFontMagic(bytes: ByteArray): Boolean {
    if (bytes.size < 4) return false
    val magic = String(bytes, 0, 4, Charsets.US_ASCII)
    return magic == "true" || magic == "OTTO" || magic == "ttcf" ||
        (bytes[0].toInt() == 0 && bytes[1].toInt() == 1 &&
            bytes[2].toInt() == 0 && bytes[3].toInt() == 0)
}

private fun hasFontMagic(file: File): Boolean = runCatching {
    file.inputStream().use { input ->
        val head = ByteArray(4)
        input.read(head) == 4 && hasFontMagic(head)
    }
}.getOrDefault(false)
