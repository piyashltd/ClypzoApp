package com.clypzo.tv

import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import coil.ImageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import coil.size.Precision
import coil.size.Size
import java.net.URI
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

/** One WebVTT thumbnail cue: a time range mapped to a sprite rectangle. */
internal data class SpriteCue(
    val startSeconds: Double,
    val endSeconds: Double,
    val imageUrl: String,
    val x: Int? = null,
    val y: Int? = null,
    val width: Int? = null,
    val height: Int? = null,
)

private val spriteTimingRegex = Regex(
    """(\d+(?::\d{1,2}){1,2}(?:[.,]\d{1,3})?)\s*-->\s*(\d+(?::\d{1,2}){1,2}(?:[.,]\d{1,3})?)"""
)
private val spriteXywhRegex = Regex("""[#&]xywh=([^&#\s]+)""", RegexOption.IGNORE_CASE)

private fun parseSpriteTimestamp(raw: String): Double? {
    val parts = raw.trim().replace(',', '.').split(':')
    if (parts.size !in 2..3) return null
    var total = 0.0
    for (part in parts) {
        val value = part.toDoubleOrNull() ?: return null
        if (value < 0 || !value.isFinite()) return null
        total = total * 60 + value
    }
    return total
}

private fun resolveSpriteImageUrl(rawUrl: String, baseUrl: String): String {
    val withoutFragment = rawUrl.substringBefore('#').trim()
    if (withoutFragment.isBlank()) return ""
    return runCatching { URI(baseUrl).resolve(withoutFragment).toString() }
        .getOrDefault(withoutFragment)
}

/**
 * Parses a sprite.vtt exactly like the website player: NOTE/STYLE/REGION
 * and cue identifiers are ignored, relative image URLs resolve against
 * the VTT URL, and #xywh=x,y,w,h becomes the crop rectangle. Malformed
 * cues are skipped rather than failing the whole preview.
 */
internal fun parseSpriteVtt(text: String, baseUrl: String): List<SpriteCue> {
    if (text.isBlank()) return emptyList()
    val normalized = text.removePrefix("\uFEFF").replace("\r\n", "\n").replace('\r', '\n')
    val cues = mutableListOf<SpriteCue>()
    for (block in normalized.split(Regex("""\n[ \t]*\n"""))) {
        val lines = block.lines().map { it.trim() }.filter { it.isNotBlank() }
        if (lines.isEmpty()) continue
        if (lines[0].startsWith("WEBVTT", ignoreCase = true)) continue
        if (Regex("""^(NOTE|STYLE|REGION)\b""", RegexOption.IGNORE_CASE).containsMatchIn(lines[0])) {
            continue
        }
        val timingIndex = lines.indexOfFirst { spriteTimingRegex.containsMatchIn(it) }
        if (timingIndex < 0) continue
        val timing = spriteTimingRegex.find(lines[timingIndex]) ?: continue
        val start = parseSpriteTimestamp(timing.groupValues[1]) ?: continue
        val end = parseSpriteTimestamp(timing.groupValues[2]) ?: continue
        if (end <= start) continue
        val payload = lines.drop(timingIndex + 1).firstOrNull() ?: continue
        val imageUrl = resolveSpriteImageUrl(payload, baseUrl)
        if (imageUrl.isBlank()) continue
        val xywh = spriteXywhRegex.find(payload)?.groupValues?.getOrNull(1)
            ?.let { raw ->
                runCatching { java.net.URLDecoder.decode(raw, "UTF-8") }.getOrDefault(raw)
            }
            ?.split(',')
            ?.map { it.trim().toDoubleOrNull() }
            ?.takeIf { values ->
                values.size == 4 && values.all { it != null && it >= 0 && it.isFinite() } &&
                    (values[2] ?: 0.0) > 0 && (values[3] ?: 0.0) > 0
            }
        cues += SpriteCue(
            startSeconds = start,
            endSeconds = end,
            imageUrl = imageUrl,
            x = xywh?.get(0)?.toInt(),
            y = xywh?.get(1)?.toInt(),
            width = xywh?.get(2)?.toInt(),
            height = xywh?.get(3)?.toInt(),
        )
    }
    return cues.sortedWith(compareBy({ it.startSeconds }, { it.endSeconds }))
}

/** Cue covering [timeSeconds]; the final cue also matches its exact end. */
internal fun findSpriteCue(cues: List<SpriteCue>, timeSeconds: Double): SpriteCue? {
    if (cues.isEmpty() || !timeSeconds.isFinite() || timeSeconds < 0) return null
    var lo = 0
    var hi = cues.lastIndex
    var candidate = -1
    while (lo <= hi) {
        val mid = (lo + hi) ushr 1
        if (cues[mid].startSeconds <= timeSeconds) {
            candidate = mid
            lo = mid + 1
        } else {
            hi = mid - 1
        }
    }
    if (candidate < 0) return null
    val cue = cues[candidate]
    return when {
        timeSeconds < cue.endSeconds -> cue
        candidate == cues.lastIndex && timeSeconds == cue.endSeconds -> cue
        else -> null
    }
}

private val spriteHttpClient: OkHttpClient = TvTrust.builder()
    .connectTimeout(15, TimeUnit.SECONDS)
    .readTimeout(20, TimeUnit.SECONDS)
    .build()

/** Downloads and parses one sprite.vtt; any failure means no preview. */
internal suspend fun loadSpriteCues(vttUrl: String): List<SpriteCue> {
    if (vttUrl.isBlank()) return emptyList()
    return withContext(Dispatchers.IO) {
        runCatching {
            val request = Request.Builder().url(vttUrl).build()
            spriteHttpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@use emptyList()
                val text = response.body?.string().orEmpty()
                if (text.isBlank()) emptyList() else parseSpriteVtt(text, vttUrl)
            }
        }.getOrDefault(emptyList())
    }
}

internal data class SpriteRect(val x: Int, val y: Int, val width: Int, val height: Int)

/**
 * Maps a cue's #xywh rectangle (original sheet pixels) onto the decoded
 * bitmap. Coil may downsample a large sheet (e.g. 1600x2430) even when
 * original size is requested on low-memory TVs; applying the raw xywh
 * to that smaller bitmap crops several tiles at once, which is exactly
 * the multi-tile preview seen on device. Scaling by
 * bitmap/sheet keeps the crop on the single intended tile either way.
 */
internal fun scaledSpriteRect(
    cue: SpriteCue,
    bitmapWidth: Int,
    bitmapHeight: Int,
    sheetWidth: Int,
    sheetHeight: Int,
): SpriteRect {
    val scaleX = if (sheetWidth > 0) bitmapWidth.toDouble() / sheetWidth else 1.0
    val scaleY = if (sheetHeight > 0) bitmapHeight.toDouble() / sheetHeight else 1.0
    val srcX = ((cue.x ?: 0) * scaleX).toInt()
        .coerceIn(0, (bitmapWidth - 1).coerceAtLeast(0))
    val srcY = ((cue.y ?: 0) * scaleY).toInt()
        .coerceIn(0, (bitmapHeight - 1).coerceAtLeast(0))
    val srcWidth = ((cue.width ?: sheetWidth) * scaleX).toInt()
        .coerceIn(1, (bitmapWidth - srcX).coerceAtLeast(1))
    val srcHeight = ((cue.height ?: sheetHeight) * scaleY).toInt()
        .coerceIn(1, (bitmapHeight - srcY).coerceAtLeast(1))
    // Inset one bitmap pixel so bilinear filtering at the tile edge
    // cannot bleed a sliver of the neighbouring frame into the preview.
    val inset = if (cue.width != null && srcWidth > 4 && srcHeight > 4) 1 else 0
    return SpriteRect(
        x = srcX + inset,
        y = srcY + inset,
        width = (srcWidth - inset * 2).coerceAtLeast(1),
        height = (srcHeight - inset * 2).coerceAtLeast(1),
    )
}

/**
 * Draws only the cue rectangle from the sprite sheet. Coil loads/caches
 * the sheet once; scrubbing then just changes the source rectangle.
 * [sheetWidth]/[sheetHeight] are the original sheet size inferred from
 * the cues' max xywh extent, used to scale the crop if the decoded
 * bitmap was downsampled.
 */
@Composable
internal fun SpriteCueImage(
    cue: SpriteCue,
    fallbackImageUrl: String,
    modifier: Modifier = Modifier,
    sheetWidth: Int = 0,
    sheetHeight: Int = 0,
) {
    val context = LocalContext.current
    val imageUrl = cue.imageUrl.ifBlank { fallbackImageUrl }
    var bitmap by remember(imageUrl) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(imageUrl) {
        bitmap = null
        if (imageUrl.isBlank()) return@LaunchedEffect
        val loader = ImageLoader.Builder(context)
            .okHttpClient { TvTrust.builder().build() }
            .build()
        val result = runCatching {
            loader.execute(
                ImageRequest.Builder(context)
                    .data(imageUrl)
                    // xywh coordinates are original sheet pixels; a
                    // downsampled decode would crop the wrong tiles.
                    .size(Size.ORIGINAL)
                    .precision(Precision.EXACT)
                    .allowHardware(false)
                    .build()
            )
        }.getOrNull()
        bitmap = (result as? SuccessResult)?.drawable
            ?.let { drawable -> (drawable as? BitmapDrawable)?.bitmap }
    }
    Box(modifier.background(Color.White.copy(alpha = 0.08f))) {
        val sheet = bitmap ?: return@Box
        Canvas(Modifier.matchParentSize()) {
            val rect = scaledSpriteRect(
                cue = cue,
                bitmapWidth = sheet.width,
                bitmapHeight = sheet.height,
                sheetWidth = sheetWidth,
                sheetHeight = sheetHeight,
            )
            drawImage(
                image = sheet.asImageBitmap(),
                srcOffset = IntOffset(rect.x, rect.y),
                srcSize = IntSize(rect.width, rect.height),
                dstSize = IntSize(size.width.toInt(), size.height.toInt()),
            )
        }
    }
}
