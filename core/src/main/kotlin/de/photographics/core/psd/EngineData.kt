package de.photographics.core.psd

import de.photographics.core.image.Affine
import de.photographics.core.text.BaselinePosition
import de.photographics.core.text.Caps
import de.photographics.core.text.CharStyle
import de.photographics.core.text.Composer
import de.photographics.core.text.Kerning
import de.photographics.core.text.ParaAlign
import de.photographics.core.text.ParaStyle
import de.photographics.core.text.RichText
import de.photographics.core.text.Run
import de.photographics.core.text.TextAntiAlias
import de.photographics.core.text.TextContent
import de.photographics.core.text.TextShape
import de.photographics.core.text.TextWarp
import java.io.ByteArrayOutputStream

/**
 * Photoshops „EngineData“ (Textbeschreibung in einer PostScript-ähnlichen Syntax: `<< /Schlüssel
 * Wert >>`, `[ … ]`, `(Zeichenkette)` in UTF-16BE mit BOM, Zahlen, true/false). [parse] liefert
 * Map/List/String/Double/Boolean; [toContent] bildet daraus formatierten Text.
 */
object EngineData {
    class Name(val v: String) { override fun toString() = "/$v" }

    fun parse(b: ByteArray): Any? = P(b).value()

    private class P(val b: ByteArray) {
        var i = 0
        fun ws() { while (i < b.size && (b[i].toInt().toChar().isWhitespace() || b[i].toInt() == 0)) i++ }
        fun value(): Any? {
            ws()
            if (i >= b.size) return null
            val c = b[i].toInt().toChar()
            return when {
                c == '<' && i + 1 < b.size && b[i + 1].toInt().toChar() == '<' -> { i += 2; dict() }
                c == '[' -> { i++; list() }
                c == '(' -> { i++; str() }
                c == '/' -> { i++; Name(token()) }
                else -> {
                    val t = token()
                    when (t) {
                        "true" -> true; "false" -> false
                        else -> t.toDoubleOrNull() ?: t
                    }
                }
            }
        }
        fun token(): String {
            val s = i
            while (i < b.size) {
                val c = b[i].toInt().toChar()
                if (c.isWhitespace() || c == '/' || c == '[' || c == ']' || c == '<' || c == '>' || c == '(' || c == ')') break
                i++
            }
            if (i == s) i++
            return String(b, s, i - s, Charsets.ISO_8859_1)
        }
        fun dict(): Map<String, Any?> {
            val m = LinkedHashMap<String, Any?>()
            while (true) {
                ws()
                if (i >= b.size) return m
                if (b[i].toInt().toChar() == '>' && i + 1 < b.size && b[i + 1].toInt().toChar() == '>') { i += 2; return m }
                val k = value()
                val key = (k as? Name)?.v ?: k.toString()
                m[key] = value()
            }
        }
        fun list(): List<Any?> {
            val l = ArrayList<Any?>()
            while (true) {
                ws()
                if (i >= b.size) return l
                if (b[i].toInt().toChar() == ']') { i++; return l }
                l += value()
            }
        }
        fun str(): String {
            val out = ByteArrayOutputStream()
            while (i < b.size) {
                val c = b[i].toInt() and 0xFF
                if (c == '\\'.code && i + 1 < b.size) {
                    val n = b[i + 1].toInt() and 0xFF
                    out.write(when (n.toChar()) { 'n' -> 10; 'r' -> 13; 't' -> 9; else -> n }); i += 2; continue
                }
                if (c == ')'.code) { i++; break }
                out.write(c); i++
            }
            val bytes = out.toByteArray()
            return if (bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()) String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)
            else String(bytes, Charsets.ISO_8859_1)
        }
    }

    // ---------------------------------------------------------------- Zugriff

    @Suppress("UNCHECKED_CAST")
    private fun Any?.m(vararg path: String): Map<String, Any?>? {
        var cur: Any? = this
        for (p in path) cur = (cur as? Map<String, Any?>)?.get(p) ?: return null
        return cur as? Map<String, Any?>
    }
    private fun Any?.l(): List<Any?>? = this as? List<Any?>
    private fun Map<String, Any?>.d(k: String): Double? = (this[k] as? Double)
    private fun Map<String, Any?>.b(k: String): Boolean? = (this[k] as? Boolean)
    private fun Map<String, Any?>.arr(k: String): DoubleArray? = (this[k] as? List<*>)?.mapNotNull { it as? Double }?.toDoubleArray()

    /** Sprachindex in Photoshops Liste → BCP-47 (die gängigen). */
    private val LANGS = mapOf(0 to "en", 1 to "fi", 2 to "fr", 3 to "fr-CA", 4 to "de", 5 to "de-1901", 6 to "de-CH", 7 to "it", 8 to "nl",
        9 to "pt", 10 to "pt-BR", 11 to "es", 12 to "sv", 13 to "da", 14 to "nb", 15 to "nn", 16 to "pl", 17 to "ru", 18 to "en-GB", 19 to "cs", 20 to "hu", 21 to "el", 22 to "tr")

    fun languageIndex(lang: String) = LANGS.entries.firstOrNull { it.value == lang }?.key ?: LANGS.entries.firstOrNull { it.value == lang.substringBefore('-') }?.key ?: 0

    /** Farbe `<< /Type 1 /Values [ a r g b ] >>` → ARGB. */
    private fun color(v: Any?): Int? {
        val vals = (v as? Map<*, *>)?.get("Values") as? List<*> ?: return null
        val d = vals.mapNotNull { it as? Double }
        if (d.size < 4) return null
        fun c(x: Double) = (x * 255.0 + 0.5).toInt().coerceIn(0, 255)
        return (c(d[0]) shl 24) or (c(d[1]) shl 16) or (c(d[2]) shl 8) or c(d[3])
    }

    /** Zeichenformat aus StyleSheetData (über [base] gelegt). */
    private fun charStyle(sd: Map<String, Any?>?, base: CharStyle, fonts: List<String>): CharStyle {
        sd ?: return base
        var s = base
        sd.d("Font")?.let { fonts.getOrNull(it.toInt())?.let { ps -> s = s.copy(font = ps, family = "", fontStyle = "") } }
        sd.d("FontSize")?.let { s = s.copy(size = it.toFloat()) }
        sd.b("FauxBold")?.let { s = s.copy(fauxBold = it) }
        sd.b("FauxItalic")?.let { s = s.copy(fauxItalic = it) }
        val auto = sd.b("AutoLeading")
        if (auto == true) s = s.copy(leading = null)
        else if (auto == false || sd.containsKey("Leading")) sd.d("Leading")?.let { if (auto != true) s = s.copy(leading = it.toFloat()) }
        sd.d("HorizontalScale")?.let { s = s.copy(horizontalScale = it.toFloat()) }
        sd.d("VerticalScale")?.let { s = s.copy(verticalScale = it.toFloat()) }
        sd.d("Tracking")?.let { s = s.copy(tracking = it.toInt()) }
        sd.b("AutoKerning")?.let { s = s.copy(kerning = if (it) Kerning.METRICS else if (s.kerning == Kerning.METRICS) Kerning.NONE else s.kerning) }
        sd.d("Kerning")?.let { s = s.copy(manualKern = it.toInt()) }
        sd.d("BaselineShift")?.let { s = s.copy(baselineShift = it.toFloat()) }
        sd.d("FontCaps")?.let { s = s.copy(caps = when (it.toInt()) { 1 -> Caps.SMALL; 2 -> Caps.ALL; else -> Caps.NORMAL }) }
        sd.d("FontBaseline")?.let { s = s.copy(position = when (it.toInt()) { 1 -> BaselinePosition.SUPER; 2 -> BaselinePosition.SUB; else -> BaselinePosition.NORMAL }) }
        sd.b("Underline")?.let { s = s.copy(underline = it) }
        sd.b("Strikethrough")?.let { s = s.copy(strikethrough = it) }
        sd.b("Ligatures")?.let { s = s.copy(ligatures = it) }
        sd.b("DLigatures")?.let { s = s.copy(discretionaryLigatures = it) }
        sd.b("ContextualLigatures")?.let { s = s.copy(contextualAlternates = it) }
        sd.b("Swash")?.let { s = s.copy(swash = it) }
        sd.b("StylisticAlternates")?.let { s = s.copy(stylisticAlternates = it) }
        sd.b("OldStyle")?.let { s = s.copy(oldstyleFigures = it) }
        sd.b("Fractions")?.let { s = s.copy(fractions = it) }
        sd.b("Ordinals")?.let { s = s.copy(ordinals = it) }
        sd.b("Titling")?.let { s = s.copy(titling = it) }
        sd.b("NoBreak")?.let { s = s.copy(noBreak = it) }
        sd.d("Language")?.let { s = s.copy(language = LANGS[it.toInt()] ?: s.language) }
        color(sd["FillColor"])?.let { s = s.copy(color = it) }
        val stroke = sd.b("StrokeFlag")
        if (stroke == true) s = s.copy(strokeWidth = sd.d("OutlineWidth")?.toFloat() ?: 1f, strokeColor = color(sd["StrokeColor"]) ?: s.strokeColor)
        else if (stroke == false) s = s.copy(strokeWidth = 0f)
        return s
    }

    private fun paraStyle(p: Map<String, Any?>?, base: ParaStyle): ParaStyle {
        p ?: return base
        var s = base
        p.d("Justification")?.let { s = s.copy(align = when (it.toInt()) { 1 -> ParaAlign.RIGHT; 2 -> ParaAlign.CENTER; 3 -> ParaAlign.JUSTIFY_LEFT; 4 -> ParaAlign.JUSTIFY_RIGHT; 5 -> ParaAlign.JUSTIFY_CENTER; 6 -> ParaAlign.JUSTIFY_ALL; else -> ParaAlign.LEFT }) }
        p.d("FirstLineIndent")?.let { s = s.copy(firstLineIndent = it.toFloat()) }
        p.d("StartIndent")?.let { s = s.copy(startIndent = it.toFloat()) }
        p.d("EndIndent")?.let { s = s.copy(endIndent = it.toFloat()) }
        p.d("SpaceBefore")?.let { s = s.copy(spaceBefore = it.toFloat()) }
        p.d("SpaceAfter")?.let { s = s.copy(spaceAfter = it.toFloat()) }
        p.b("AutoHyphenate")?.let { s = s.copy(hyphenate = it) }
        p.arr("WordSpacing")?.takeIf { it.size == 3 }?.let { a -> s = s.copy(wordSpacing = FloatArray(3) { a[it].toFloat() }) }
        p.arr("LetterSpacing")?.takeIf { it.size == 3 }?.let { a -> s = s.copy(letterSpacing = FloatArray(3) { a[it].toFloat() }) }
        p.arr("GlyphSpacing")?.takeIf { it.size == 3 }?.let { a -> s = s.copy(glyphScaling = FloatArray(3) { a[it].toFloat() }) }
        p.d("AutoLeading")?.let { s = s.copy(autoLeading = it.toFloat()) }
        p.b("EveryLineComposer")?.let { s = s.copy(composer = if (it) Composer.EVERY_LINE else Composer.SINGLE_LINE) }
        p.b("Hanging")?.let { s = s.copy(hangingPunctuation = it) }
        return s
    }

    /**
     * Textebene aus Photoshops TySh-Daten: [engine] (EngineData), Glättung aus dem Deskriptor,
     * Verkrümmung. Leere Läufe und das abschließende Absatzende werden bereinigt.
     */
    fun toContent(engine: Any?, antiAlias: TextAntiAlias, warp: TextWarp, boxBounds: DoubleArray?): TextContent? {
        val root = engine.m("EngineDict") ?: return null
        val res = (engine as? Map<*, *>)?.get("ResourceDict") as? Map<String, Any?>
            ?: (engine as? Map<*, *>)?.get("DocumentResources") as? Map<String, Any?>
        val fonts = (res?.get("FontSet") as? List<*>)?.map { ((it as? Map<*, *>)?.get("Name") as? String) ?: "" } ?: emptyList()
        // Grundformate: „Normal“-Stilvorlage und -Absatzvorlage
        val normalStyle = (res?.get("StyleSheetSet") as? List<*>)?.getOrNull((res["TheNormalStyleSheet"] as? Double)?.toInt() ?: 0) as? Map<String, Any?>
        val normalPara = (res?.get("ParagraphSheetSet") as? List<*>)?.getOrNull((res["TheNormalParagraphSheet"] as? Double)?.toInt() ?: 0) as? Map<String, Any?>
        val baseChar = charStyle(normalStyle.m("StyleSheetData"), CharStyle(language = "en"), fonts)
        val basePara = paraStyle(normalPara.m("Properties"), ParaStyle(composer = Composer.EVERY_LINE))

        var text = root.m("Editor")?.get("Text") as? String ?: return null
        // Zeichenläufe
        val styleRun = root.m("StyleRun")
        val defChar = charStyle(styleRun.m("DefaultRunData", "StyleSheet", "StyleSheetData"), baseChar, fonts)
        val sArr = styleRun?.get("RunArray").l() ?: emptyList()
        val sLen = styleRun?.get("RunLengthArray").l()?.map { (it as? Double)?.toInt() ?: 0 } ?: emptyList()
        val chars = sArr.mapIndexed { k, r -> Run(sLen.getOrElse(k) { 0 }, charStyle((r as? Map<String, Any?>).m("StyleSheet", "StyleSheetData"), defChar, fonts)) }.toMutableList()
        // Absatzläufe
        val paraRun = root.m("ParagraphRun")
        val defPara = paraStyle(paraRun.m("DefaultRunData", "ParagraphSheet", "Properties"), basePara)
        val pArr = paraRun?.get("RunArray").l() ?: emptyList()
        val pLen = paraRun?.get("RunLengthArray").l()?.map { (it as? Double)?.toInt() ?: 0 } ?: emptyList()
        val paraStyles = ArrayList<ParaStyle>()
        for ((k, r) in pArr.withIndex()) {
            val st = paraStyle((r as? Map<String, Any?>).m("ParagraphSheet", "Properties"), defPara)
            // Ein Lauf kann mehrere Absätze umfassen
            var p0 = pLen.take(k).sum()
            val p1 = p0 + pLen.getOrElse(k) { 0 }
            var n = 0
            while (p0 < p1 && p0 < text.length) { if (text[p0] == '\r') n++; p0++ }
            repeat(maxOf(1, n)) { paraStyles += st }
        }
        // Absatzende '\r' → '\n', erzwungener Umbruch (ETX) → Zeilentrenner; letztes '\r' entfernen
        text = text.replace('\u0003', RichText.LINE_BREAK)
        if (text.endsWith("\r")) {
            text = text.dropLast(1)
            // letzten Lauf kürzen
            var over = chars.sumOf { it.length } - text.length
            while (over > 0 && chars.isNotEmpty()) {
                val l = chars.last()
                if (l.length > over) { chars[chars.size - 1] = Run(l.length - over, l.style); over = 0 } else { over -= l.length; if (chars.size > 1) chars.removeAt(chars.size - 1) else { chars[0] = Run(0, l.style); over = 0 } }
            }
        }
        text = text.replace('\r', '\n')
        val paras = paraStyles.ifEmpty { listOf(defPara) }.map { Run(0, it) }
        val rich = RichText(text, chars.ifEmpty { listOf(Run(text.length, defChar)) }, paras)
        // Form: Punkt- oder Absatztext (Rahmen in Textkoordinaten)
        val shape0 = root.m("Rendered", "Shapes")?.get("Children").l()?.firstOrNull() as? Map<String, Any?>
        val isBox = (shape0?.d("ShapeType") ?: 0.0).toInt() == 1
        val box = (shape0.m("Cookie", "Photoshop")?.arr("BoxBounds") ?: boxBounds)?.takeIf { it.size == 4 }
        val shape = if (isBox && box != null) TextShape.Box((box[2] - box[0]).toFloat(), (box[3] - box[1]).toFloat()) else TextShape.Point
        return TextContent(rich, shape, false, antiAlias, warp)
    }

    /** Linke obere Ecke des Rahmens (Absatztext) in Textkoordinaten, sonst null. */
    fun boxOrigin(engine: Any?): Pair<Double, Double>? {
        val shape0 = engine.m("EngineDict", "Rendered", "Shapes")?.get("Children").l()?.firstOrNull() as? Map<String, Any?> ?: return null
        if ((shape0.d("ShapeType") ?: 0.0).toInt() != 1) return null
        val b = shape0.m("Cookie", "Photoshop")?.arr("BoxBounds") ?: return null
        return b[0] to b[1]
    }

    /**
     * Textebene aus einem TySh-Block: Inhalt und Lage (Textkoordinaten → Dokument; Punkttext:
     * Anker auf der Grundlinie, Absatztext: linke obere Rahmenecke).
     */
    fun readTySh(data: ByteArray): Pair<TextContent, Affine>? = runCatching {
        val r = BinaryReader(data)
        r.u16()
        val m = DoubleArray(6) { r.f64() }
        r.u16(); r.i32()
        val desc = PsdDescriptor.read(r)
        var warp = TextWarp()
        runCatching {
            r.u16(); r.i32()
            val wd = PsdDescriptor.read(r)
            val st = (wd["warpStyle"] as? PsdDescriptor.EnumValue)?.value ?: "warpNone"
            val style = TextWarp.Style.entries.firstOrNull { it.psId == st } ?: TextWarp.Style.NONE
            fun num(k: String) = (wd[k] as? Double) ?: (wd[k] as? PsdDescriptor.UnitFloat)?.value ?: 0.0
            val rot = (wd["warpRotate"] as? PsdDescriptor.EnumValue)?.value
            warp = TextWarp(style, (num("warpValue") / 100).toFloat(), (num("warpPerspective") / 100).toFloat(), (num("warpPerspectiveOther") / 100).toFloat(), rot == "Vrtc")
        }
        val aa = when ((desc["AntA"] as? PsdDescriptor.EnumValue)?.value) {
            "Anno", "antiAliasNone" -> TextAntiAlias.NONE
            "AnCr", "antiAliasCrisp" -> TextAntiAlias.CRISP
            "AnSt", "antiAliasStrong" -> TextAntiAlias.STRONG
            "AnSm", "antiAliasSmooth" -> TextAntiAlias.SMOOTH
            else -> TextAntiAlias.SHARP
        }
        val engine = (desc["EngineData"] as? PsdDescriptor.RawData)?.bytes ?: return@runCatching null
        val ed = parse(engine)
        val content = toContent(ed, aa, warp, null) ?: return@runCatching null
        var t = Affine(m[0], m[1], m[2], m[3], m[4], m[5])
        // Absatztext: Ursprung unserer Textkoordinaten = linke obere Rahmenecke
        boxOrigin(ed)?.let { (x, y) -> t = Affine.translate(x, y).then(t) }
        content to t
    }.getOrNull()
}
