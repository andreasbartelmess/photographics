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
import de.photographics.core.text.TextAntiAlias
import de.photographics.core.text.TextContent
import de.photographics.core.text.TextLayout
import de.photographics.core.text.TextShape
import de.photographics.core.text.TextSystem
import de.photographics.core.text.TextWarp
import java.io.ByteArrayOutputStream

/**
 * Schreibt eine Textebene als Photoshop-Textebene (TySh): EngineData im selben Aufbau wie Photoshop
 * 2026 (Editor, Absatz- und Zeichenläufe mit vollständigen Formaten, Rendered-Form, Ressourcen),
 * dazu der Text-Deskriptor (Grenzen, Glättung, Ausrichtung) und die Verkrümmung. So bleibt der Text
 * in Photoshop bearbeitbar.
 */
object EngineDataWriter {
    /** Ganzzahl in EngineData (ohne Nachkommastellen geschrieben). */
    private class I(val v: Int)

    // ---------------------------------------------------------------- Syntax

    private fun ser(sb: ByteArrayOutputStream, v: Any?, depth: Int) {
        fun tabs(n: Int) { repeat(n) { sb.write('\t'.code) } }
        fun ascii(s: String) { for (ch in s) sb.write(ch.code) }
        when (v) {
            is Map<*, *> -> {
                ascii("<<\n")
                for ((k, x) in v) {
                    tabs(depth + 1); ascii("/$k")
                    if (x is Map<*, *> || (x is List<*> && x.firstOrNull() is Map<*, *>)) { ascii("\n"); tabs(depth + 1) } else ascii(" ")
                    ser(sb, x, depth + 1)
                    ascii("\n")
                }
                tabs(depth); ascii(">>")
            }
            is List<*> -> {
                if (v.firstOrNull() is Map<*, *>) {
                    ascii("[\n")
                    for (x in v) { tabs(depth + 1); ser(sb, x, depth + 1); ascii("\n") }
                    tabs(depth); ascii("]")
                } else {
                    ascii("[ ")
                    for (x in v) { ser(sb, x, depth); ascii(" ") }
                    ascii("]")
                }
            }
            is String -> {
                sb.write('('.code); sb.write(0xFE); sb.write(0xFF)
                for (b in v.toByteArray(Charsets.UTF_16BE)) {
                    val c = b.toInt() and 0xFF
                    if (c == '('.code || c == ')'.code || c == '\\'.code) sb.write('\\'.code)
                    sb.write(c)
                }
                sb.write(')'.code)
            }
            is I -> ascii(v.v.toString())
            is Int -> ascii(v.toString())
            is Boolean -> ascii(if (v) "true" else "false")
            is Double -> ascii(num(v))
            is Float -> ascii(num(v.toDouble()))
            else -> ascii(v.toString())
        }
    }

    /** Zahl wie Photoshop: immer mit Nachkommastelle, ohne führende 0 bei Beträgen unter 1. */
    private fun num(d: Double): String {
        if (d == Math.rint(d) && kotlin.math.abs(d) < 1e15) return "${d.toLong()}.0"
        var s = java.math.BigDecimal(d).round(java.math.MathContext(9)).stripTrailingZeros().toPlainString()
        if (s.startsWith("0.")) s = s.substring(1) else if (s.startsWith("-0.")) s = "-" + s.substring(2)
        return s
    }

    fun serialize(root: Map<String, Any?>): ByteArray {
        val sb = ByteArrayOutputStream()
        sb.write('\n'.code); sb.write('\n'.code)
        ser(sb, root, 0)
        return sb.toByteArray()
    }

    // ---------------------------------------------------------------- Formate

    private fun color(argb: Int) = mapOf("Type" to I(1), "Values" to listOf(
        ((argb ushr 24) and 255) / 255.0, ((argb shr 16) and 255) / 255.0, ((argb shr 8) and 255) / 255.0, (argb and 255) / 255.0))

    private fun charData(c: CharStyle, font: Int): Map<String, Any?> = linkedMapOf(
        "Font" to I(font), "FontSize" to c.size.toDouble(), "FauxBold" to c.fauxBold, "FauxItalic" to c.fauxItalic,
        "AutoLeading" to (c.leading == null), "Leading" to (c.leading ?: 0f).toDouble(),
        "HorizontalScale" to c.horizontalScale.toDouble(), "VerticalScale" to c.verticalScale.toDouble(),
        "Tracking" to I(c.tracking), "AutoKerning" to (c.kerning != Kerning.NONE), "Kerning" to I(c.manualKern),
        "BaselineShift" to c.baselineShift.toDouble(),
        "FontCaps" to I(when (c.caps) { Caps.SMALL -> 1; Caps.ALL -> 2; else -> 0 }),
        "FontBaseline" to I(when (c.position) { BaselinePosition.SUPER -> 1; BaselinePosition.SUB -> 2; else -> 0 }),
        "Underline" to c.underline, "Strikethrough" to c.strikethrough, "Ligatures" to c.ligatures, "DLigatures" to c.discretionaryLigatures,
        "BaselineDirection" to I(2), "Tsume" to 0.0, "StyleRunAlignment" to I(2), "Language" to I(EngineData.languageIndex(c.language)),
        "NoBreak" to c.noBreak, "FillColor" to color(c.color), "StrokeColor" to color(c.strokeColor),
        "FillFlag" to true, "StrokeFlag" to (c.strokeWidth > 0f), "FillFirst" to true, "YUnderline" to I(1),
        "OutlineWidth" to (if (c.strokeWidth > 0f) c.strokeWidth else 1f).toDouble(), "CharacterDirection" to I(0), "HindiNumbers" to false,
        "Kashida" to I(1), "DiacriticPos" to I(2),
    ).apply {
        // OpenType-Funktionen nur, wenn gesetzt (wie Photoshop)
        if (c.oldstyleFigures) put("OldStyle", true)
        if (c.fractions) put("Fractions", true)
        if (c.ordinals) put("Ordinals", true)
        if (c.swash) put("Swash", true)
        if (c.titling) put("Titling", true)
        if (c.stylisticAlternates) put("StylisticAlternates", true)
        if (!c.contextualAlternates) put("ContextualLigatures", false)
    }

    private fun paraData(p: ParaStyle): Map<String, Any?> = linkedMapOf(
        "Justification" to I(when (p.align) { ParaAlign.RIGHT -> 1; ParaAlign.CENTER -> 2; ParaAlign.JUSTIFY_LEFT -> 3; ParaAlign.JUSTIFY_RIGHT -> 4; ParaAlign.JUSTIFY_CENTER -> 5; ParaAlign.JUSTIFY_ALL -> 6; else -> 0 }),
        "FirstLineIndent" to p.firstLineIndent.toDouble(), "StartIndent" to p.startIndent.toDouble(), "EndIndent" to p.endIndent.toDouble(),
        "SpaceBefore" to p.spaceBefore.toDouble(), "SpaceAfter" to p.spaceAfter.toDouble(), "AutoHyphenate" to p.hyphenate,
        "HyphenatedWordSize" to I(6), "PreHyphen" to I(2), "PostHyphen" to I(2), "ConsecutiveHyphens" to I(8), "Zone" to 36.0,
        "WordSpacing" to p.wordSpacing.map { it.toDouble() }, "LetterSpacing" to p.letterSpacing.map { it.toDouble() },
        "GlyphSpacing" to p.glyphScaling.map { it.toDouble() }, "AutoLeading" to p.autoLeading.toDouble(), "LeadingType" to I(0),
        "Hanging" to p.hangingPunctuation, "Burasagari" to false, "KinsokuOrder" to I(0), "EveryLineComposer" to (p.composer == Composer.EVERY_LINE),
    )

    private val KINSOKU = listOf(
        linkedMapOf("Name" to "PhotoshopKinsokuHard",
            "NoStart" to "、。，．・：；？！ー―’”）〕］｝〉》」』】ヽヾゝゞ々ぁぃぅぇぉっゃゅょゎァィゥェォッャュョヮヵヶ゛゜?!)]},.:;℃℉¢％‰",
            "NoEnd" to "‘“（〔［｛〈《「『【([{￥＄£＠§〒＃",
            "Keep" to "―‥", "Hanging" to "、。.,"),
        linkedMapOf("Name" to "PhotoshopKinsokuSoft",
            "NoStart" to "、。，．・：；？！’”）〕］｝〉》」』】ヽヾゝゞ々",
            "NoEnd" to "‘“（〔［｛〈《「『【",
            "Keep" to "―‥", "Hanging" to "、。.,"),
    )

    private fun resources(fonts: List<String>, normalFont: Int): Map<String, Any?> = linkedMapOf(
        "KinsokuSet" to KINSOKU,
        "MojiKumiSet" to (1..4).map { mapOf("InternalName" to "Photoshop6MojiKumiSet$it") },
        "TheNormalStyleSheet" to I(0), "TheNormalParagraphSheet" to I(0),
        "ParagraphSheetSet" to listOf(linkedMapOf("Name" to "Normal RGB", "DefaultStyleSheet" to I(0), "Properties" to paraData(ParaStyle(hyphenate = true, composer = Composer.SINGLE_LINE)))),
        "StyleSheetSet" to listOf(linkedMapOf("Name" to "Normal RGB", "StyleSheetData" to charData(CharStyle(size = 12f, language = "en"), normalFont).toMutableMap().apply { put("Leading", 0.0) })),
        "FontSet" to fonts.map { linkedMapOf("Name" to it, "Script" to I(0), "FontType" to I(if (it == "AdobeInvisFont") 0 else 1), "Synthetic" to I(0)) },
        "SuperscriptSize" to 0.583, "SuperscriptPosition" to 0.333, "SubscriptSize" to 0.583, "SubscriptPosition" to 0.333, "SmallCapSize" to 0.7,
    )

    /** PostScript-Name eines Formats (leere Angaben über den Katalog auflösen). */
    private fun psName(c: CharStyle): String = c.font.ifEmpty { TextSystem.postScript(c.family, c.fontStyle) }.ifEmpty { "MyriadPro-Regular" }

    /** EngineData für [c]. */
    fun engineData(c: TextContent): ByteArray {
        val rich = c.rich
        // Photoshop: Absätze mit '\r', erzwungener Umbruch ETX, abschließendes '\r'
        val text = rich.text.replace('\n', '\r').replace(RichText.LINE_BREAK, '\u0003') + "\r"
        val fonts = ArrayList<String>()
        fun fontIndex(cs: CharStyle): Int { val n = psName(cs); val i = fonts.indexOf(n); return if (i >= 0) i else { fonts += n; fonts.size - 1 } }
        // Zeichenläufe (der letzte deckt das abschließende '\r' mit ab)
        val runs = rich.chars.filter { it.length > 0 }.ifEmpty { listOf(de.photographics.core.text.Run(0, rich.chars.last().style)) }
        val styleRuns = runs.map { r -> mapOf("StyleSheet" to mapOf("StyleSheetData" to charData(r.style, fontIndex(r.style)))) }
        val styleLens = runs.mapIndexed { i, r -> I(r.length + if (i == runs.size - 1) 1 else 0) }
        // Absatzläufe: einer je Absatz, mit seinem '\r'
        val ranges = rich.paragraphRanges()
        val paraRuns = ranges.indices.map { i -> mapOf("ParagraphSheet" to linkedMapOf("DefaultStyleSheet" to I(0), "Properties" to paraData(rich.paras[i].style)),
            "Adjustments" to mapOf("Axis" to listOf(1.0, 0.0, 1.0), "XY" to listOf(0.0, 0.0))) }
        val paraLens = ranges.map { I(it.last + 1 - it.first + 1) }
        if (!fonts.contains("MyriadPro-Regular")) fonts += "MyriadPro-Regular"
        val normal = fonts.indexOf("MyriadPro-Regular")
        fonts += "AdobeInvisFont"
        val box = c.shape as? TextShape.Box
        val shapeType = if (box != null) 1 else 0
        val cookie = linkedMapOf<String, Any?>("ShapeType" to I(shapeType))
        if (box != null) cookie["BoxBounds"] = listOf(0.0, 0.0, box.width.toDouble(), box.height.toDouble()) else cookie["PointBase"] = listOf(0.0, 0.0)
        cookie["Base"] = linkedMapOf("ShapeType" to I(shapeType), "TransformPoint0" to listOf(1.0, 0.0), "TransformPoint1" to listOf(0.0, 1.0), "TransformPoint2" to listOf(0.0, 0.0))
        val engine = linkedMapOf<String, Any?>(
            "Editor" to mapOf("Text" to text),
            "ParagraphRun" to linkedMapOf(
                "DefaultRunData" to mapOf("ParagraphSheet" to linkedMapOf("DefaultStyleSheet" to I(0), "Properties" to emptyMap<String, Any?>()),
                    "Adjustments" to mapOf("Axis" to listOf(1.0, 0.0, 1.0), "XY" to listOf(0.0, 0.0))),
                "RunArray" to paraRuns, "RunLengthArray" to paraLens, "IsJoinable" to I(1)),
            "StyleRun" to linkedMapOf(
                "DefaultRunData" to mapOf("StyleSheet" to mapOf("StyleSheetData" to emptyMap<String, Any?>())),
                "RunArray" to styleRuns, "RunLengthArray" to styleLens, "IsJoinable" to I(2)),
            "GridInfo" to linkedMapOf("GridIsOn" to false, "ShowGrid" to false, "GridSize" to 18.0, "GridLeading" to 22.0,
                "GridColor" to color(0xFF0000FF.toInt()).let { mapOf("Type" to I(1), "Values" to listOf(0.0, 0.0, 0.0, 1.0)) },
                "GridLeadingFillColor" to mapOf("Type" to I(1), "Values" to listOf(0.0, 0.0, 0.0, 1.0)), "AlignLineHeightToGridFlags" to false),
            "AntiAlias" to I(antiAliasIndex(c.antiAlias)),
            "UseFractionalGlyphWidths" to true,
            "Rendered" to linkedMapOf("Version" to I(1), "Shapes" to linkedMapOf("WritingDirection" to I(0), "Children" to listOf(linkedMapOf(
                "ShapeType" to I(shapeType), "Procession" to I(0), "Lines" to linkedMapOf("WritingDirection" to I(0), "Children" to emptyList<Any>()),
                "Cookie" to mapOf("Photoshop" to cookie))))),
        )
        val res = resources(fonts, normal)
        return serialize(linkedMapOf("EngineDict" to engine, "ResourceDict" to res, "DocumentResources" to res))
    }

    private fun antiAliasIndex(a: TextAntiAlias) = when (a) { TextAntiAlias.NONE -> 0; TextAntiAlias.CRISP -> 1; TextAntiAlias.STRONG -> 2; TextAntiAlias.SMOOTH -> 3; TextAntiAlias.SHARP -> 4 }

    private fun antiAliasId(a: TextAntiAlias) = when (a) {
        TextAntiAlias.NONE -> "Anno"; TextAntiAlias.CRISP -> "AnCr"; TextAntiAlias.STRONG -> "AnSt"; TextAntiAlias.SMOOTH -> "AnSm"; TextAntiAlias.SHARP -> "antiAliasSharp"
    }

    private fun rect(classId: String, b: DoubleArray) = PsdDescriptor(classId, "", linkedMapOf(
        "Left" to PsdDescriptor.UnitFloat("#Pnt", b[0]), "Top " to PsdDescriptor.UnitFloat("#Pnt", b[1]),
        "Rght" to PsdDescriptor.UnitFloat("#Pnt", b[2]), "Btom" to PsdDescriptor.UnitFloat("#Pnt", b[3])))

    /**
     * TySh-Block: [transform] bildet Textkoordinaten ab (Punkttext: Anker auf der Grundlinie,
     * Absatztext: linke obere Rahmenecke = Ursprung, Rahmen ab (0, 0)).
     */
    fun writeTySh(c: TextContent, transform: Affine, layout: TextLayout?, textIndex: Int = 0): ByteArray {
        val w = BinaryWriter()
        w.u16(1)
        for (v in transform.toArray()) w.f64(v)
        w.u16(50); w.i32(16)
        val lb = layout?.psBounds ?: doubleArrayOf(0.0, 0.0, 0.0, 0.0)
        val ink = inkBounds(layout) ?: lb
        val desc = PsdDescriptor("TxLr", "", linkedMapOf(
            "Txt " to c.rich.text.replace('\n', '\r').replace(RichText.LINE_BREAK, '\u0003'),
            "textGridding" to PsdDescriptor.EnumValue("textGridding", "None"),
            "Ornt" to PsdDescriptor.EnumValue("Ornt", if (c.vertical) "Vrtc" else "Hrzn"),
            "AntA" to PsdDescriptor.EnumValue("Annt", antiAliasId(c.antiAlias)),
            "TxMP" to false,
            "bounds" to rect("bounds", lb),
            "boundingBox" to rect("boundingBox", ink),
            "TextIndex" to textIndex,
            "EngineData" to PsdDescriptor.RawData(engineData(c)),
        ))
        PsdDescriptor.write(w, desc, terminatedName = true)
        w.u16(1); w.i32(16)
        val wp = c.warp
        PsdDescriptor.write(w, PsdDescriptor("warp", "", linkedMapOf(
            "warpStyle" to PsdDescriptor.EnumValue("warpStyle", wp.style.psId),
            "warpValue" to (if (wp.style == TextWarp.Style.NONE) 0.0 else wp.bend * 100.0),
            "warpPerspective" to wp.horizontalDistortion * 100.0,
            "warpPerspectiveOther" to wp.verticalDistortion * 100.0,
            "warpRotate" to PsdDescriptor.EnumValue("Ornt", if (wp.vertical) "Vrtc" else "Hrzn"),
        )), terminatedName = true)
        // Grenzen der Verkrümmung (float32), ohne Verkrümmung 0
        val wb = if (wp.style == TextWarp.Style.NONE) DoubleArray(4) else lb
        for (v in wb) w.i32(java.lang.Float.floatToIntBits(v.toFloat()))
        return w.toByteArray()
    }

    /** Grenzen der gesetzten Glyphen (ungefähr: Zeilenhöhe × Zeilenbreite ohne Leerraum). */
    private fun inkBounds(l: TextLayout?): DoubleArray? {
        l ?: return null
        if (l.lines.isEmpty()) return null
        var x0 = Double.MAX_VALUE; var y0 = Double.MAX_VALUE; var x1 = -Double.MAX_VALUE; var y1 = -Double.MAX_VALUE
        for (ln in l.lines) { x0 = minOf(x0, ln.left); x1 = maxOf(x1, ln.left + ln.width); y0 = minOf(y0, ln.baseline - ln.ascent); y1 = maxOf(y1, ln.baseline + ln.descent) }
        return doubleArrayOf(x0, y0, x1, y1)
    }
}
