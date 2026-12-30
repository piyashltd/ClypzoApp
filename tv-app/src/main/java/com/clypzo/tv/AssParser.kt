package com.clypzo.tv

/**
 * One ASS style from `[V4+ Styles]`. Colors are packed ARGB ints
 * (0xAARRGGBB, alpha 0xFF = opaque), converted from ASS `&HAABBGGRR`
 * (where the AA byte is inverted: 00 = opaque, FF = transparent).
 * [alignment] uses the numpad layout: 1-3 bottom, 4-6 middle, 7-9 top;
 * within a row 1/4/7 = left, 2/5/8 = center, 3/6/9 = right.
 * Margins and [fontSize] are in PlayRes coordinates.
 */
data class AssStyle(
    val name: String = "Default",
    val fontName: String = "",
    val fontSize: Float = 48f,
    val primaryColor: Int = 0xFFFFFFFF.toInt(),
    val secondaryColor: Int = 0xFF0000FF.toInt(),
    val outlineColor: Int = 0xFF000000.toInt(),
    val backColor: Int = 0xFF000000.toInt(),
    val bold: Boolean = false,
    val italic: Boolean = false,
    val underline: Boolean = false,
    val strikeOut: Boolean = false,
    val scaleX: Float = 100f,
    val scaleY: Float = 100f,
    val spacing: Float = 0f,
    val angle: Float = 0f,
    /** 1 = outline + shadow, 3 = opaque box. */
    val borderStyle: Int = 1,
    val outline: Float = 2f,
    val shadow: Float = 1f,
    val alignment: Int = 2,
    val marginL: Int = 20,
    val marginR: Int = 20,
    val marginV: Int = 30,
)

/**
 * One dialogue event. [text] is cleaned: override blocks stripped,
 * `\N`/`\n` become '\n', `\h` becomes a hard space. Basic override tags
 * are lifted into the `*Override` fields / [posX] / [posY] (null = use the
 * style value). Event margins of 0 mean "use the style margin" (ASS rule).
 * [posX]/[posY] are in PlayRes coordinates.
 */
data class AssEvent(
    val startMs: Long,
    val endMs: Long,
    val styleName: String = "Default",
    val text: String,
    val layer: Int = 0,
    val name: String = "",
    val marginL: Int = 0,
    val marginR: Int = 0,
    val marginV: Int = 0,
    val alignmentOverride: Int? = null,
    val posX: Float? = null,
    val posY: Float? = null,
    val colorOverride: Int? = null,
    val boldOverride: Boolean? = null,
    val italicOverride: Boolean? = null,
    val fontSizeOverride: Float? = null,
    val scaleXOverride: Float? = null,
    val scaleYOverride: Float? = null,
)

/** A parsed subtitle document (ASS, or SRT/VTT mapped onto a default style). */
data class AssDocument(
    val styles: Map<String, AssStyle>,
    val events: List<AssEvent>,
    val playResX: Int = 1280,
    val playResY: Int = 720,
) {
    /** Events visible at [positionMs], in file order. */
    fun activeAt(positionMs: Long): List<AssEvent> =
        events.filter { positionMs >= it.startMs && positionMs < it.endMs }

    /** Style for [event], falling back to "Default", then any style, then built-in. */
    fun styleFor(event: AssEvent): AssStyle =
        styles[event.styleName]
            ?: styles.entries.firstOrNull { it.key.equals(event.styleName, ignoreCase = true) }?.value
            ?: styles["Default"]
            ?: styles.values.firstOrNull()
            ?: AssStyle()
}

/**
 * ASS parser with SRT/WebVTT fallback.
 *
 * ASS support: `[Script Info]` PlayResX/PlayResY, `[V4+ Styles]` (and
 * `[V4 Styles]`) and `[Events]` honoring each section's `Format:` field
 * order, dialogue timing (`H:MM:SS.cc`), `&HAABBGGRR` colors, and the basic
 * override tags `\c`/`\1c`, `\pos(x,y)` (and `\move` start point), `\an`
 * (and legacy `\a`), `\b`, `\i`, `\fs`, `\fscx`, `\fscy`, `\N`/`\n`
 * newlines, `\h` hard space. All other override tags are stripped.
 * Drawing-mode events (`\p1`+) are dropped.
 *
 * If the text is not ASS but contains `-->` cues it is parsed as SRT/VTT
 * onto a single default style (PlayRes 1280x720).
 */
object AssParser {

    fun parse(text: String): AssDocument {
        val clean = text.removePrefix("\uFEFF")
        val looksAss = clean.contains("[Events]", ignoreCase = true) ||
            clean.contains("[V4+ Styles]", ignoreCase = true) ||
            clean.lineSequence().any { it.trimStart().startsWith("Dialogue:", ignoreCase = true) }
        return when {
            looksAss -> parseAss(clean)
            clean.contains("-->") -> parseSrtVtt(clean)
            else -> AssDocument(
                styles = mapOf("Default" to AssStyle()),
                events = emptyList(),
            )
        }
    }

    // ------------------------------------------------------------------ ASS

    private fun parseAss(text: String): AssDocument {
        var playResX = 1280
        var playResY = 720
        val styles = LinkedHashMap<String, AssStyle>()
        val events = mutableListOf<AssEvent>()

        var section = ""
        var styleFormat: List<String> = DEFAULT_STYLE_FORMAT
        var eventFormat: List<String> = DEFAULT_EVENT_FORMAT

        for (rawLine in text.lineSequence()) {
            val line = rawLine.trim()
            if (line.isEmpty() || line.startsWith(";")) continue

            if (line.startsWith("[") && line.endsWith("]")) {
                section = line.substring(1, line.length - 1).trim().lowercase()
                continue
            }

            when (section) {
                "script info" -> {
                    val idx = line.indexOf(':')
                    if (idx > 0) {
                        val key = line.substring(0, idx).trim().lowercase()
                        val value = line.substring(idx + 1).trim()
                        when (key) {
                            "playresx" -> value.toIntOrNull()?.takeIf { it in 160..7680 }?.let { playResX = it }
                            "playresy" -> value.toIntOrNull()?.takeIf { it in 120..4320 }?.let { playResY = it }
                        }
                    }
                }

                "v4+ styles", "v4 styles" -> when {
                    line.startsWith("Format:", ignoreCase = true) ->
                        styleFormat = splitFormat(line.substringAfter(':'))

                    line.startsWith("Style:", ignoreCase = true) ->
                        parseStyle(line.substringAfter(':'), styleFormat)?.let { styles[it.name] = it }
                }

                "events" -> when {
                    line.startsWith("Format:", ignoreCase = true) ->
                        eventFormat = splitFormat(line.substringAfter(':'))

                    line.startsWith("Dialogue:", ignoreCase = true) ->
                        parseEvent(line.substringAfter(':'), eventFormat)?.let { events += it }
                    // Comment: lines are ignored.
                }
            }
        }

        if (styles.isEmpty()) styles["Default"] = AssStyle()
        events.sortWith(compareBy({ it.startMs }, { it.layer }))
        return AssDocument(styles = styles, events = events, playResX = playResX, playResY = playResY)
    }

    private fun splitFormat(value: String): List<String> =
        value.split(',').map { it.trim().lowercase() }.filter { it.isNotEmpty() }

    /** Split [value] into at most [count] comma-separated fields (last field keeps commas). */
    private fun splitFields(value: String, count: Int): List<String> {
        if (count <= 1) return listOf(value.trim())
        val parts = value.split(',', limit = count)
        return parts.map { it.trim() }
    }

    private fun parseStyle(value: String, format: List<String>): AssStyle? {
        val fields = splitFields(value, format.size)
        if (fields.isEmpty()) return null
        val byName = HashMap<String, String>()
        format.forEachIndexed { i, field -> if (i < fields.size) byName[field] = fields[i] }

        fun str(key: String, default: String = ""): String = byName[key]?.trim() ?: default
        fun float(key: String, default: Float): Float = byName[key]?.trim()?.toFloatOrNull() ?: default
        fun int(key: String, default: Int): Int =
            byName[key]?.trim()?.let { it.toIntOrNull() ?: it.toFloatOrNull()?.toInt() } ?: default
        fun bool(key: String): Boolean {
            val v = byName[key]?.trim()?.toIntOrNull() ?: return false
            return v != 0 // ASS uses -1 for true, 0 for false.
        }
        fun color(key: String, default: Int): Int =
            byName[key]?.let { parseAssColor(it) } ?: default

        val name = str("name", "Default").ifEmpty { "Default" }
        return AssStyle(
            name = name,
            fontName = str("fontname"),
            fontSize = float("fontsize", 48f).takeIf { it > 0f } ?: 48f,
            primaryColor = color("primarycolour", 0xFFFFFFFF.toInt()),
            secondaryColor = color("secondarycolour", 0xFF0000FF.toInt()),
            outlineColor = color("outlinecolour", 0xFF000000.toInt()),
            backColor = color("backcolour", 0xFF000000.toInt()),
            bold = bool("bold"),
            italic = bool("italic"),
            underline = bool("underline"),
            strikeOut = bool("strikeout"),
            scaleX = float("scalex", 100f),
            scaleY = float("scaley", 100f),
            spacing = float("spacing", 0f),
            angle = float("angle", 0f),
            borderStyle = int("borderstyle", 1),
            outline = float("outline", 2f).coerceAtLeast(0f),
            shadow = float("shadow", 1f).coerceAtLeast(0f),
            alignment = int("alignment", 2).let { if (it in 1..9) it else 2 },
            marginL = int("marginl", 20),
            marginR = int("marginr", 20),
            marginV = int("marginv", 30),
        )
    }

    private fun parseEvent(value: String, format: List<String>): AssEvent? {
        val fields = splitFields(value, format.size)
        val byName = HashMap<String, String>()
        format.forEachIndexed { i, field -> if (i < fields.size) byName[field] = fields[i] }

        val startMs = byName["start"]?.let { parseAssTime(it) } ?: return null
        val endMs = byName["end"]?.let { parseAssTime(it) } ?: return null
        if (endMs <= startMs) return null

        val rawText = byName["text"] ?: return null
        val parsed = parseOverrideTags(rawText) ?: return null // drawing mode
        if (parsed.text.isBlank()) return null

        fun int(key: String): Int =
            byName[key]?.trim()?.let { it.toIntOrNull() ?: it.toFloatOrNull()?.toInt() } ?: 0

        return AssEvent(
            startMs = startMs,
            endMs = endMs,
            styleName = byName["style"]?.trim()?.removePrefix("*")?.ifEmpty { "Default" } ?: "Default",
            text = parsed.text,
            layer = int("layer"),
            name = byName["name"]?.trim() ?: "",
            marginL = int("marginl"),
            marginR = int("marginr"),
            marginV = int("marginv"),
            alignmentOverride = parsed.alignment,
            posX = parsed.posX,
            posY = parsed.posY,
            colorOverride = parsed.color,
            boldOverride = parsed.bold,
            italicOverride = parsed.italic,
            fontSizeOverride = parsed.fontSize,
            scaleXOverride = parsed.scaleX,
            scaleYOverride = parsed.scaleY,
        )
    }

    /** `H:MM:SS.cc` (centiseconds); also tolerates `.mmm` and missing fraction. */
    private fun parseAssTime(value: String): Long? {
        val parts = value.trim().split(':')
        if (parts.size != 3) return null
        val hours = parts[0].trim().toLongOrNull() ?: return null
        val minutes = parts[1].trim().toLongOrNull() ?: return null
        val secParts = parts[2].trim().split('.')
        val seconds = secParts[0].toLongOrNull() ?: return null
        val fraction = if (secParts.size > 1) secParts[1].filter { it.isDigit() } else ""
        val millis = when (fraction.length) {
            0 -> 0L
            1 -> fraction.toLong() * 100
            2 -> fraction.toLong() * 10 // centiseconds, the ASS norm
            else -> fraction.take(3).padEnd(3, '0').toLong()
        }
        return ((hours * 60 + minutes) * 60 + seconds) * 1000 + millis
    }

    /**
     * ASS color to packed ARGB. Handles `&HAABBGGRR`, `&HBBGGRR` (alpha
     * byte inverted in ASS), `0x...` variants, and old SSA decimal BGR ints.
     */
    private fun parseAssColor(value: String): Int? {
        var v = value.trim().trimEnd('&').trim()
        if (v.isEmpty()) return null

        val isHex = v.startsWith("&H", ignoreCase = true) || v.startsWith("0x", ignoreCase = true)
        if (isHex) {
            v = v.substring(2).filter { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }
            if (v.isEmpty()) return null
            val hex = v.padStart(8, '0').takeLast(8)
            val num = hex.toLongOrNull(16) ?: return null
            val assAlpha = ((num shr 24) and 0xFF).toInt()
            val blue = ((num shr 16) and 0xFF).toInt()
            val green = ((num shr 8) and 0xFF).toInt()
            val red = (num and 0xFF).toInt()
            val alpha = 255 - assAlpha
            return (alpha shl 24) or (red shl 16) or (green shl 8) or blue
        }

        // Old SSA decimal color: signed int holding 0xBBGGRR.
        val num = v.toLongOrNull() ?: return null
        val bgr = (num and 0xFFFFFF).toInt()
        val blue = (bgr shr 16) and 0xFF
        val green = (bgr shr 8) and 0xFF
        val red = bgr and 0xFF
        return (0xFF shl 24) or (red shl 16) or (green shl 8) or blue
    }

    private class OverrideResult(
        val text: String,
        val alignment: Int?,
        val posX: Float?,
        val posY: Float?,
        val color: Int?,
        val bold: Boolean?,
        val italic: Boolean?,
        val fontSize: Float?,
        val scaleX: Float?,
        val scaleY: Float?,
    )

    /**
     * Strip `{...}` override blocks, lifting the basic tags we support.
     * Returns null for drawing-mode events (`\p1`+), whose text is vector
     * drawing commands, not readable subtitles.
     */
    private fun parseOverrideTags(raw: String): OverrideResult? {
        var alignment: Int? = null
        var posX: Float? = null
        var posY: Float? = null
        var color: Int? = null
        var bold: Boolean? = null
        var italic: Boolean? = null
        var fontSize: Float? = null
        var scaleX: Float? = null
        var scaleY: Float? = null

        val out = StringBuilder()
        var i = 0
        while (i < raw.length) {
            val c = raw[i]
            when {
                c == '{' -> {
                    val close = raw.indexOf('}', i + 1)
                    if (close < 0) {
                        i = raw.length
                    } else {
                        val block = raw.substring(i + 1, close)
                        // \p<nonzero> switches to drawing mode: drop the event.
                        val drawing = Regex("""\\p\s*(\d+)""").find(block)
                        if (drawing != null && (drawing.groupValues[1].toIntOrNull() ?: 0) > 0) {
                            return null
                        }
                        for (tag in block.split('\\')) {
                            if (tag.isEmpty()) continue
                            when {
                                tag.startsWith("an") ->
                                    tag.substring(2).trim().toIntOrNull()
                                        ?.takeIf { it in 1..9 }?.let { alignment = it }

                                tag.startsWith("a") && tag.length > 1 && tag[1].isDigit() ->
                                    tag.substring(1).trim().toIntOrNull()
                                        ?.let { alignment = legacyAlignment(it) }

                                tag.startsWith("pos(") || tag.startsWith("move(") -> {
                                    val args = tag.substringAfter('(').substringBefore(')')
                                        .split(',').mapNotNull { it.trim().toFloatOrNull() }
                                    if (args.size >= 2) {
                                        posX = args[0]
                                        posY = args[1]
                                    }
                                }

                                tag.startsWith("1c") ->
                                    parseAssColor(tag.substring(2))?.let { color = it }

                                tag.startsWith("c") && tag.length > 1 &&
                                    (tag[1] == '&' || tag[1] == '0') ->
                                    parseAssColor(tag.substring(1))?.let { color = it }

                                tag.startsWith("fscx") ->
                                    tag.substring(4).trim().toFloatOrNull()?.let { scaleX = it }

                                tag.startsWith("fscy") ->
                                    tag.substring(4).trim().toFloatOrNull()?.let { scaleY = it }

                                tag.startsWith("fs") ->
                                    tag.substring(2).trim().toFloatOrNull()
                                        ?.takeIf { it > 0f }?.let { fontSize = it }

                                tag.startsWith("b") && tag.length > 1 &&
                                    (tag[1].isDigit() || tag[1] == '-') ->
                                    tag.substring(1).trim().toIntOrNull()
                                        ?.let { bold = it != 0 }

                                tag.startsWith("i") && tag.length > 1 &&
                                    (tag[1].isDigit() || tag[1] == '-') ->
                                    tag.substring(1).trim().toIntOrNull()
                                        ?.let { italic = it != 0 }
                                // Everything else (\fad, \t, \clip, \frz, ...) is stripped.
                            }
                        }
                        i = close + 1
                    }
                }

                c == '\\' && i + 1 < raw.length && (raw[i + 1] == 'N' || raw[i + 1] == 'n') -> {
                    out.append('\n')
                    i += 2
                }

                c == '\\' && i + 1 < raw.length && raw[i + 1] == 'h' -> {
                    out.append('\u00A0')
                    i += 2
                }

                else -> {
                    out.append(c)
                    i++
                }
            }
        }

        val text = out.toString()
            .lines()
            .joinToString("\n") { it.trim() }
            .trim('\n')
            .trim()
        return OverrideResult(text, alignment, posX, posY, color, bold, italic, fontSize, scaleX, scaleY)
    }

    /** Legacy SSA `\a` alignment (1-3 bottom, 5-7 top, 9-11 middle) to numpad. */
    private fun legacyAlignment(value: Int): Int? = when (value) {
        1, 2, 3 -> value
        5 -> 7
        6 -> 8
        7 -> 9
        9 -> 4
        10 -> 5
        11 -> 6
        else -> null
    }

    // ------------------------------------------------------------- SRT / VTT

    private fun parseSrtVtt(text: String): AssDocument {
        val events = mutableListOf<AssEvent>()
        // Cues are separated by blank lines in both SRT and WebVTT.
        val blocks = text.replace("\r\n", "\n").replace('\r', '\n').split(Regex("\n\\s*\n"))

        for (block in blocks) {
            val lines = block.lines().map { it.trim() }.filter { it.isNotEmpty() }
            if (lines.isEmpty()) continue
            if (lines[0].startsWith("WEBVTT", ignoreCase = true)) {
                // Header block; a cue could theoretically follow in the same
                // block only if the blank line is missing — fall through and
                // let the timing search below handle it.
                if (lines.none { it.contains("-->") }) continue
            }
            if (lines[0].startsWith("NOTE", ignoreCase = true) ||
                lines[0].startsWith("STYLE", ignoreCase = true) ||
                lines[0].startsWith("REGION", ignoreCase = true)
            ) continue

            val timingIndex = lines.indexOfFirst { it.contains("-->") }
            if (timingIndex < 0) continue

            val timing = lines[timingIndex].split("-->")
            if (timing.size != 2) continue
            val startMs = parseCueTime(timing[0]) ?: continue
            // VTT cue settings (position:, align:, ...) follow the end time.
            val endMs = parseCueTime(timing[1].trim().split(Regex("\\s+"))[0]) ?: continue
            if (endMs <= startMs) continue

            val cueText = lines.drop(timingIndex + 1)
                .joinToString("\n") { stripCueMarkup(it) }
                .lines().joinToString("\n") { it.trim() }
                .trim()
            if (cueText.isBlank()) continue

            events += AssEvent(startMs = startMs, endMs = endMs, text = cueText)
        }

        events.sortBy { it.startMs }
        return AssDocument(
            styles = mapOf("Default" to AssStyle()),
            events = events,
            playResX = 1280,
            playResY = 720,
        )
    }

    /** `HH:MM:SS,mmm` / `MM:SS.mmm` cue timestamps. */
    private fun parseCueTime(value: String): Long? {
        val v = value.trim().replace(',', '.')
        val parts = v.split(':')
        val (hours, minutes, secondsPart) = when (parts.size) {
            3 -> Triple(parts[0].toLongOrNull(), parts[1].toLongOrNull(), parts[2])
            2 -> Triple(0L, parts[0].toLongOrNull(), parts[1])
            else -> return null
        }
        if (hours == null || minutes == null) return null
        val secParts = secondsPart.split('.')
        val seconds = secParts[0].toLongOrNull() ?: return null
        val fraction = if (secParts.size > 1) secParts[1].filter { it.isDigit() } else ""
        val millis = if (fraction.isEmpty()) 0L else fraction.padEnd(3, '0').take(3).toLong()
        return ((hours * 60 + minutes) * 60 + seconds) * 1000 + millis
    }

    private fun stripCueMarkup(line: String): String =
        line.replace(Regex("<[^>]*>"), "")
            .replace("&nbsp;", "\u00A0")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&amp;", "&")

    private val DEFAULT_STYLE_FORMAT = listOf(
        "name", "fontname", "fontsize", "primarycolour", "secondarycolour",
        "outlinecolour", "backcolour", "bold", "italic", "underline",
        "strikeout", "scalex", "scaley", "spacing", "angle", "borderstyle",
        "outline", "shadow", "alignment", "marginl", "marginr", "marginv",
        "encoding",
    )

    private val DEFAULT_EVENT_FORMAT = listOf(
        "layer", "start", "end", "style", "name",
        "marginl", "marginr", "marginv", "effect", "text",
    )
}
