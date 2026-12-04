package de.photographics.core.text

import de.photographics.core.image.Affine

/**
 * Textebene als Text (eigener PSD-Block „v=2“): Zeilen `schlüssel=wert`, Formate als
 * `feld:wert;…`. Unbekannte Felder werden beim Lesen übergangen, fehlende bekommen Standardwerte –
 * so bleiben ältere und neuere Fassungen lesbar.
 */
object TextCodec {
    fun encode(c: TextContent, t: Affine, legacyOrigin: Boolean): String = buildString {
        append("v=2\n")
        append("transform=").append(t.toArray().joinToString(",")).append('\n')
        append("legacy=").append(if (legacyOrigin) 1 else 0).append('\n')
        append("shape=").append(when (val s = c.shape) { is TextShape.Box -> "box,${s.width},${s.height}"; else -> "point" }).append('\n')
        append("vertical=").append(if (c.vertical) 1 else 0).append('\n')
        append("aa=").append(c.antiAlias.name).append('\n')
        val w = c.warp
        append("warp=").append("${w.style.name},${w.bend},${w.horizontalDistortion},${w.verticalDistortion},${if (w.vertical) 1 else 0}").append('\n')
        append("text=").append(esc(c.rich.text)).append('\n')
        for (r in c.rich.chars) append("char=").append(r.length).append('|').append(charFields(r.style)).append('\n')
        for (r in c.rich.paras) append("para=").append(paraFields(r.style)).append('\n')
    }

    fun decode(s: String): Triple<TextContent, Affine, Boolean>? = runCatching {
        var t = Affine.IDENTITY; var legacy = false; var shape: TextShape = TextShape.Point; var vertical = false
        var aa = TextAntiAlias.SHARP; var warp = TextWarp(); var text = ""
        val chars = ArrayList<Run<CharStyle>>(); val paras = ArrayList<Run<ParaStyle>>()
        for (line in s.lineSequence()) {
            val i = line.indexOf('='); if (i <= 0) continue
            val k = line.substring(0, i); val v = line.substring(i + 1)
            when (k) {
                "v" -> if (v.toIntOrNull() ?: 0 < 2) return null
                "transform" -> t = Affine.of(v.split(',').map { it.toDouble() }.toDoubleArray())
                "legacy" -> legacy = v == "1"
                "shape" -> shape = if (v.startsWith("box")) v.split(',').let { TextShape.Box(it[1].toFloat(), it[2].toFloat()) } else TextShape.Point
                "vertical" -> vertical = v == "1"
                "aa" -> aa = runCatching { TextAntiAlias.valueOf(v) }.getOrDefault(TextAntiAlias.SHARP)
                "warp" -> v.split(',').let { p -> warp = TextWarp(runCatching { TextWarp.Style.valueOf(p[0]) }.getOrDefault(TextWarp.Style.NONE), p[1].toFloat(), p[2].toFloat(), p[3].toFloat(), p.getOrNull(4) == "1") }
                "text" -> text = unesc(v)
                "char" -> { val bar = v.indexOf('|'); chars += Run(v.substring(0, bar).toInt(), parseChar(v.substring(bar + 1))) }
                "para" -> paras += Run(0, parsePara(v))
            }
        }
        Triple(TextContent(RichText(text, chars, paras), shape, vertical, aa, warp), t, legacy)
    }.getOrNull()

    private fun esc(s: String) = s.replace("\\", "\\\\").replace("\n", "\\n").replace("\r", "\\r")
    private fun unesc(s: String): String {
        val sb = StringBuilder(); var k = 0
        while (k < s.length) {
            val ch = s[k]
            if (ch == '\\' && k + 1 < s.length) { sb.append(when (s[k + 1]) { 'n' -> '\n'; 'r' -> '\r'; else -> s[k + 1] }); k += 2 } else { sb.append(ch); k++ }
        }
        return sb.toString()
    }
    private fun fe(s: String) = s.replace("%", "%25").replace(";", "%3B").replace(":", "%3A").replace("|", "%7C").replace("\n", "%0A")
    private fun fd(s: String) = s.replace("%0A", "\n").replace("%7C", "|").replace("%3A", ":").replace("%3B", ";").replace("%25", "%")

    private fun charFields(c: CharStyle): String {
        val d = CharStyle()
        val f = ArrayList<String>()
        fun put(k: String, v: Any?, dv: Any?) { if (v != dv) f += "$k:${fe(v.toString())}" }
        put("font", c.font, d.font); put("family", c.family, d.family); put("style", c.fontStyle, d.fontStyle)
        f += "size:${c.size}"
        put("leading", c.leading, d.leading); put("tracking", c.tracking, d.tracking); put("kerning", c.kerning.name, d.kerning.name)
        put("kern", c.manualKern, d.manualKern); put("hscale", c.horizontalScale, d.horizontalScale); put("vscale", c.verticalScale, d.verticalScale)
        put("shift", c.baselineShift, d.baselineShift); f += "color:${Integer.toHexString(c.color)}"
        put("fbold", c.fauxBold, d.fauxBold); put("fitalic", c.fauxItalic, d.fauxItalic); put("caps", c.caps.name, d.caps.name)
        put("pos", c.position.name, d.position.name); put("under", c.underline, d.underline); put("strike", c.strikethrough, d.strikethrough)
        put("liga", c.ligatures, d.ligatures); put("dlig", c.discretionaryLigatures, d.discretionaryLigatures); put("calt", c.contextualAlternates, d.contextualAlternates)
        put("swsh", c.swash, d.swash); put("salt", c.stylisticAlternates, d.stylisticAlternates); put("onum", c.oldstyleFigures, d.oldstyleFigures)
        put("frac", c.fractions, d.fractions); put("ordn", c.ordinals, d.ordinals); put("titl", c.titling, d.titling); put("nobr", c.noBreak, d.noBreak)
        put("lang", c.language, d.language); put("strokeW", c.strokeWidth, d.strokeWidth)
        if (c.strokeColor != d.strokeColor) f += "strokeC:${Integer.toHexString(c.strokeColor)}"
        return f.joinToString(";")
    }

    private fun parseChar(s: String): CharStyle {
        val m = fields(s)
        val d = CharStyle()
        fun b(k: String, dv: Boolean) = m[k]?.toBoolean() ?: dv
        fun fl(k: String, dv: Float) = m[k]?.toFloatOrNull() ?: dv
        fun i(k: String, dv: Int) = m[k]?.toIntOrNull() ?: dv
        return CharStyle(
            font = m["font"] ?: d.font, family = m["family"] ?: d.family, fontStyle = m["style"] ?: d.fontStyle, size = fl("size", d.size),
            leading = m["leading"]?.toFloatOrNull(), tracking = i("tracking", 0),
            kerning = runCatching { Kerning.valueOf(m["kerning"]!!) }.getOrDefault(d.kerning), manualKern = i("kern", 0),
            horizontalScale = fl("hscale", 1f), verticalScale = fl("vscale", 1f), baselineShift = fl("shift", 0f),
            color = m["color"]?.toLongOrNull(16)?.toInt() ?: d.color, fauxBold = b("fbold", false), fauxItalic = b("fitalic", false),
            caps = runCatching { Caps.valueOf(m["caps"]!!) }.getOrDefault(Caps.NORMAL),
            position = runCatching { BaselinePosition.valueOf(m["pos"]!!) }.getOrDefault(BaselinePosition.NORMAL),
            underline = b("under", false), strikethrough = b("strike", false), ligatures = b("liga", true), discretionaryLigatures = b("dlig", false),
            contextualAlternates = b("calt", true), swash = b("swsh", false), stylisticAlternates = b("salt", false), oldstyleFigures = b("onum", false),
            fractions = b("frac", false), ordinals = b("ordn", false), titling = b("titl", false), noBreak = b("nobr", false),
            language = m["lang"] ?: d.language, strokeWidth = fl("strokeW", 0f), strokeColor = m["strokeC"]?.toLongOrNull(16)?.toInt() ?: d.strokeColor,
        )
    }

    private fun paraFields(p: ParaStyle): String = listOf(
        "align:${p.align.name}", "first:${p.firstLineIndent}", "start:${p.startIndent}", "end:${p.endIndent}", "before:${p.spaceBefore}", "after:${p.spaceAfter}",
        "hyph:${p.hyphenate}", "composer:${p.composer.name}", "auto:${p.autoLeading}", "word:${p.wordSpacing.joinToString(",")}",
        "letter:${p.letterSpacing.joinToString(",")}", "glyph:${p.glyphScaling.joinToString(",")}", "hang:${p.hangingPunctuation}",
    ).joinToString(";")

    private fun parsePara(s: String): ParaStyle {
        val m = fields(s); val d = ParaStyle()
        fun fl(k: String, dv: Float) = m[k]?.toFloatOrNull() ?: dv
        fun arr(k: String, dv: FloatArray) = m[k]?.split(',')?.mapNotNull { it.toFloatOrNull() }?.takeIf { it.size == 3 }?.toFloatArray() ?: dv
        return ParaStyle(
            align = runCatching { ParaAlign.valueOf(m["align"]!!) }.getOrDefault(d.align), firstLineIndent = fl("first", 0f), startIndent = fl("start", 0f),
            endIndent = fl("end", 0f), spaceBefore = fl("before", 0f), spaceAfter = fl("after", 0f), hyphenate = m["hyph"]?.toBoolean() ?: false,
            composer = runCatching { Composer.valueOf(m["composer"]!!) }.getOrDefault(d.composer), autoLeading = fl("auto", 1.2f),
            wordSpacing = arr("word", d.wordSpacing), letterSpacing = arr("letter", d.letterSpacing), glyphScaling = arr("glyph", d.glyphScaling),
            hangingPunctuation = m["hang"]?.toBoolean() ?: false,
        )
    }

    private fun fields(s: String): Map<String, String> = s.split(';').mapNotNull { f ->
        val i = f.indexOf(':'); if (i <= 0) null else f.substring(0, i) to fd(f.substring(i + 1))
    }.toMap()
}
