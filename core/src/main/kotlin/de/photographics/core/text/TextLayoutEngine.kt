package de.photographics.core.text

import kotlin.math.max
import kotlin.math.min

/** Eine gesetzte Glyphe in Textkoordinaten (Pixel, y nach unten; [y] = Grundlinie). */
class PlacedGlyph(
    val font: OpenTypeFont, val gid: Int, val x: Double, val y: Double,
    /** Pixel je Schrifteinheit waagerecht/senkrecht. */
    val sx: Double, val sy: Double,
    /** Neigung für Faux-Kursiv (x += shear · Höhe). */
    val shear: Double,
    val color: Int,
    /** Faux-Fett: Verbreiterung in Pixeln. */
    val embolden: Double,
    val strokeWidth: Float, val strokeColor: Int,
    /** Zeichenindex, zu dem die Glyphe gehört. */
    val charIndex: Int,
)

/** Unter- oder Durchstreichung: Strecke auf Höhe [y] (Mitte) mit Dicke [thickness]. */
class Decoration(val x0: Double, val x1: Double, val y: Double, val thickness: Double, val color: Int)

/** Gesetzte Zeile: Zeichen [start, end), Grundlinie, Höhen und Cursor-x für jede Stelle start..end. */
class LayoutLine(
    val start: Int, val end: Int, val baseline: Double, val ascent: Double, val descent: Double,
    val left: Double, val width: Double, val caretX: DoubleArray, val paragraph: Int,
    /** Ober-/Unterlänge wie Photoshops Textgrenzen (0,858 / 0,3247 × Größe, mit Grundlinienversatz). */
    val psAscent: Double = ascent, val psDescent: Double = descent,
)

/** Ergebnis des Satzes. */
class TextLayout(
    val glyphs: List<PlacedGlyph>,
    val decorations: List<Decoration>,
    val lines: List<LayoutLine>,
    /** Grenzen der Zeilenkästen (x0, y0, x1, y1) in Textkoordinaten. */
    val bounds: DoubleArray,
    /** Fehlende Schriften (PostScript-Namen), für die ein Ersatz genommen wurde. */
    val missingFonts: Set<String>,
    /** Absatztext: Zeichen ab hier passen nicht mehr in den Rahmen (Photoshop: Übersatz). */
    val overflowFrom: Int?,
    /**
     * Grenzen wie Photoshops „bounds“ (Bezug der Verkrümmung): Breite = Vorschübe, Höhe je Zeile
     * −0,858 … +0,3247 × Schriftgröße (gemessen an Arial), Absatztext = Rahmen.
     */
    val psBounds: DoubleArray = bounds,
) {
    /** Cursorposition (x, Grundlinie, Oberkante, Unterkante) vor Zeichen [i]. */
    fun caret(i: Int): DoubleArray {
        val l = lineOf(i)
        val k = (i - l.start).coerceIn(0, l.caretX.size - 1)
        return doubleArrayOf(l.caretX[k], l.baseline, l.baseline - l.ascent, l.baseline + l.descent)
    }

    fun lineOf(i: Int): LayoutLine {
        for ((n, l) in lines.withIndex()) {
            val next = lines.getOrNull(n + 1)
            if (i < l.end || (i == l.end && (next == null || next.start > i))) return l
        }
        return lines.last()
    }

    /** Nächste Zeichenstelle zum Punkt (x, y) in Textkoordinaten. */
    fun hit(x: Double, y: Double): Int {
        val l = lines.minByOrNull { if (y < it.baseline - it.ascent) it.baseline - it.ascent - y else if (y > it.baseline + it.descent) y - it.baseline - it.descent else 0.0 } ?: return 0
        var best = l.start; var bd = Double.MAX_VALUE
        for (k in l.caretX.indices) { val d = kotlin.math.abs(l.caretX[k] - x); if (d < bd) { bd = d; best = l.start + k } }
        return best
    }
}

/**
 * Setzt [TextContent] in Zeilen und Glyphen – plattformunabhängig, damit Linux, Android und die
 * PSD-Ausgabe dieselben Umbrüche haben. Nachgebildet ist Photoshops Verhalten: automatischer
 * Zeilenabstand 120 % der größten Schrift einer Zeile, Laufweite nach jedem Zeichen, Punkttext
 * mit Grundlinie der ersten Zeile im Ursprung, Absatztext ab der Oberkante des Rahmens.
 */
class TextLayoutEngine(private val catalog: FontCatalog) {
    private val resolved = HashMap<String, FontCatalog.Resolved?>()

    private fun resolve(cs: CharStyle): FontCatalog.Resolved? = resolved.getOrPut(cs.font + "\u0000" + cs.family + "\u0000" + cs.fontStyle) {
        catalog.resolve(cs.font, cs.family.ifEmpty { null }, cs.fontStyle.ifEmpty { null })
    }

    private val fallbackFonts by lazy { FontCatalog.DEFAULT_FALLBACK.mapNotNull { f -> catalog.styles(f).firstOrNull()?.let { catalog.load(it) } } }

    private fun fontFor(cp: Int, primary: OpenTypeFont): OpenTypeFont {
        if (primary.hasGlyph(cp) || cp < 32) return primary
        for (f in fallbackFonts) if (f.hasGlyph(cp)) return f
        // Breite Abdeckung: irgendeine Schrift des Katalogs mit dieser Glyphe
        for (face in catalog.faces()) { val f = catalog.load(face) ?: continue; if (f.hasGlyph(cp)) return f }
        return primary
    }

    /** Eine Glyphe vor dem Zeilenumbruch: Vorschub in Pixeln, Umbruchmöglichkeit danach. */
    private class Item(
        val font: OpenTypeFont, val gid: Int, val char: Int, val style: CharStyle,
        val size: Double, val sx: Double, val sy: Double, val rise: Double,
        var advance: Double, val isSpace: Boolean, val breakAfter: Boolean, val forcedBreak: Boolean,
        /** Zeichen, die diese Glyphe darstellt (Ligaturen: mehrere). */
        val chars: Int,
    )

    fun layout(content: TextContent): TextLayout {
        val rich = content.rich
        val text = rich.text
        val styles = rich.charStyles()
        val missing = LinkedHashSet<String>()
        val glyphs = ArrayList<PlacedGlyph>(); val decos = ArrayList<Decoration>(); val lines = ArrayList<LayoutLine>()
        val box = content.shape as? TextShape.Box
        var y = 0.0
        var firstLine = true
        var overflow: Int? = null
        val paras = rich.paragraphRanges()

        for ((pi, range) in paras.withIndex()) {
            val ps = rich.paraStyleAt(range.first.coerceAtMost(maxOf(0, text.length - 1)))
            val items = shapeParagraph(text, styles, range, missing)
            val paraStartStyle = styles.getOrNull(range.first) ?: styles.getOrNull(range.first - 1) ?: rich.charStyleAt(0)
            if (pi > 0 || box != null) y += if (pi > 0) ps.spaceBefore.toDouble() else 0.0

            // Zeilen umbrechen
            val hyphenEnds = HashSet<Int>()
            val hyph = if (ps.hyphenate && box != null) hyphenPoints(text, range.first, items) else null
            val breaks = breakLines(items, ps, box, hyph, hyphenEnds)
            var itemStart = 0
            var charPos = range.first
            for ((li, end) in breaks.withIndex()) {
                val lineItems = items.subList(itemStart, end)
                val lastOfPara = li == breaks.size - 1
                val forced = lineItems.lastOrNull()?.forcedBreak == true
                // Höhen und Zeilenabstand; erste Grundlinie im Rahmen wie Photoshop („Oberlänge“): typografische
                // Oberlänge aus OS/2 (Arial 0,728 Geviert), nicht die größere hhea-Oberlänge
                var asc = 0.0; var desc = 0.0; var lead = 0.0; var firstAsc = 0.0; var psAsc = 0.0; var psDesc = 0.0
                if (lineItems.isEmpty()) {
                    val r = resolve(paraStartStyle)?.font
                    val s = paraStartStyle.size.toDouble()
                    if (r != null) { asc = r.ascender * s / r.unitsPerEm; desc = -r.descender * s / r.unitsPerEm; firstAsc = r.typoAscender * s / r.unitsPerEm }
                    lead = paraStartStyle.leading?.toDouble() ?: (ps.autoLeading * s)
                } else for (it in lineItems) {
                    val upm = it.font.unitsPerEm.toDouble()
                    asc = max(asc, it.font.ascender * it.size / upm - it.rise)
                    firstAsc = max(firstAsc, it.font.typoAscender * it.size / upm + it.rise)
                    psAsc = max(psAsc, PS_ASCENT * it.size + it.rise); psDesc = max(psDesc, PS_DESCENT * it.size - it.rise)
                    desc = max(desc, -it.font.descender * it.size / upm + it.rise)
                    lead = max(lead, it.style.leading?.toDouble() ?: (ps.autoLeading * it.style.size).toDouble())
                }
                val baseline = if (firstLine) { if (box != null) y + (if (firstAsc > 0) firstAsc else asc) else 0.0 } else y + lead
                firstLine = false
                y = baseline

                if (box != null && baseline + desc > box.height + 0.5 && overflow == null && lines.isNotEmpty()) overflow = charPos

                // Breite ohne abschließende Leerzeichen
                var trail = lineItems.size
                while (trail > 0 && (lineItems[trail - 1].isSpace || lineItems[trail - 1].forcedBreak)) trail--
                val indent = ps.startIndent + if (li == 0) ps.firstLineIndent else 0f
                val avail = (box?.width?.toDouble() ?: 0.0) - ps.startIndent - ps.endIndent - (if (li == 0) ps.firstLineIndent else 0f)
                var natural = 0.0
                for (k in 0 until trail) natural += lineItems[k].advance
                // Getrennt: Trennstrich am Zeilenende
                val hyphenItem = if (end in hyphenEnds && trail > 0) lineItems[trail - 1] else null
                val hyphenW = hyphenItem?.let { hyphenWidth(it) } ?: 0.0
                natural += hyphenW
                // Blocksatz: Leerräume dehnen
                val justify = box != null && ps.align.justified && (!(lastOfPara || forced) || ps.align == ParaAlign.JUSTIFY_ALL)
                var spaceExtra = 0.0; var letterExtra = 0.0
                val squeeze = box != null && !justify && natural > avail + 1e-6 && trail > 1
                if ((justify || squeeze) && trail > 0) {
                    val spaces = (0 until trail).count { lineItems[it].isSpace }
                    val diff = avail - natural
                    if (diff < 0) {
                        // Zu lange Zeile (Alle-Zeilen-Setzer): Wortabstände bis zum Mindestwert, Rest über die Zeichen
                        var spaceWidth = 0.0
                        for (q in 0 until trail) if (lineItems[q].isSpace) spaceWidth += lineItems[q].advance
                        val take = maxOf(diff, -spaceWidth * (1 - ps.wordSpacing[0]))
                        if (spaces > 0) spaceExtra = take / spaces
                        if (trail > 1) letterExtra = (diff - take) / (trail - 1)
                    } else if (spaces > 0) spaceExtra = diff / spaces
                    else if (trail > 1) letterExtra = diff / (trail - 1)
                }
                val width = natural + if (justify || squeeze) (avail - natural) else 0.0
                val align = if (justify) ParaAlign.LEFT else when (ps.align) {
                    ParaAlign.JUSTIFY_LEFT -> ParaAlign.LEFT; ParaAlign.JUSTIFY_CENTER, ParaAlign.JUSTIFY_ALL -> if (ps.align == ParaAlign.JUSTIFY_ALL) ParaAlign.LEFT else ParaAlign.CENTER
                    ParaAlign.JUSTIFY_RIGHT -> ParaAlign.RIGHT; else -> ps.align
                }
                val x0 = if (box != null) when (align) {
                    ParaAlign.CENTER -> indent + (avail - width) / 2
                    ParaAlign.RIGHT -> indent + avail - width
                    else -> indent.toDouble()
                } else when (align) {
                    ParaAlign.CENTER -> indent - width / 2
                    ParaAlign.RIGHT -> -width - ps.endIndent
                    else -> indent.toDouble()
                }

                // Glyphen setzen, Cursorstellen sammeln
                val nChars = lineItems.sumOf { it.chars }
                val caret = DoubleArray(nChars + 1)
                var x = x0
                var ci = 0
                var decoStart = -1.0; var decoStyle: CharStyle? = null; var decoFont: OpenTypeFont? = null; var decoSize = 0.0
                fun flushDeco(xEnd: Double) {
                    val st = decoStyle ?: return
                    val f = decoFont ?: return
                    val upm = f.unitsPerEm.toDouble()
                    // Wie Photoshop (gemessen mit Arial 100 pt): Unterstrich mittig auf Unterlängentiefe,
                    // Durchstreichung mittig auf der OS/2-Position, beide in der Stärke des Unterstrichs
                    val thick = f.underlineThickness * decoSize / upm
                    if (st.underline) decos += Decoration(decoStart, xEnd, baseline - f.descender * decoSize / upm, thick, st.color)
                    if (st.strikethrough) decos += Decoration(decoStart, xEnd, baseline - f.strikeoutPosition * decoSize / upm, thick, st.color)
                    decoStyle = null
                }
                for ((k, it) in lineItems.withIndex()) {
                    val st = it.style
                    val adv = it.advance + (if (it.isSpace) spaceExtra else 0.0) + (if (k < trail - 1) letterExtra else 0.0)
                    // Teilstellen innerhalb einer Ligatur gleichmäßig
                    for (c in 0 until it.chars) caret[ci + c] = x + adv * c / it.chars
                    val charIndex = charPos + ci
                    if (!it.forcedBreak && it.gid >= 0) {
                        val decoWanted = (st.underline || st.strikethrough) && k < trail
                        if (decoStyle != null && (!decoWanted || decoStyle != st)) flushDeco(x)
                        if (decoWanted && decoStyle == null) { decoStart = x; decoStyle = st; decoFont = it.font; decoSize = it.size }
                        // Faux-Fett verbreitert nach rechts (linke Kante bleibt, wie Photoshop)
                        val bold = if (st.fauxBold) it.size * FAUX_BOLD else 0.0
                        if (!it.isSpace) glyphs += PlacedGlyph(
                            it.font, it.gid, x + bold / 2, baseline - it.rise, it.sx, it.sy,
                            if (st.fauxItalic) FAUX_ITALIC_SHEAR else 0.0, st.color,
                            bold, st.strokeWidth, st.strokeColor, charIndex,
                        )
                    }
                    x += adv
                    ci += it.chars
                }
                if (hyphenItem != null) {
                    val st = hyphenItem.style
                    val g = hyphenItem.font.glyph('-'.code)
                    if (g > 0) {
                        val hx = x - (if (trail < lineItems.size) lineItems.subList(trail, lineItems.size).sumOf { it.advance + (if (it.isSpace) spaceExtra else 0.0) } else 0.0)
                        val bold = if (st.fauxBold) hyphenItem.size * FAUX_BOLD else 0.0
                        glyphs += PlacedGlyph(hyphenItem.font, g, hx + bold / 2, baseline - hyphenItem.rise, hyphenItem.sx, hyphenItem.sy,
                            if (st.fauxItalic) FAUX_ITALIC_SHEAR else 0.0, st.color, bold, st.strokeWidth, st.strokeColor, charPos + nChars - 1)
                    }
                }
                flushDeco(x)
                caret[nChars] = if (lineItems.lastOrNull()?.forcedBreak == true) caret[nChars - 1] else x
                lines += LayoutLine(charPos, charPos + nChars, baseline, asc, desc, x0, width, caret, pi,
                    if (psAsc > 0) psAsc else asc, if (psDesc > 0) psDesc else desc)
                charPos += nChars
                itemStart = end
            }
            if (breaks.isEmpty()) {
                // Leerer Absatz: Zeile mit Höhe der aktuellen Schrift
                val r = resolve(paraStartStyle)?.font
                val s = paraStartStyle.size.toDouble()
                val asc = r?.let { it.ascender * s / it.unitsPerEm } ?: s * 0.8
                val desc = r?.let { -it.descender * s / it.unitsPerEm } ?: s * 0.2
                val lead = paraStartStyle.leading?.toDouble() ?: (ps.autoLeading * s)
                val baseline = if (firstLine) { if (box != null) y + asc else 0.0 } else y + lead
                firstLine = false
                y = baseline
                val x0 = if (box != null) when (ps.align) {
                    ParaAlign.CENTER, ParaAlign.JUSTIFY_CENTER -> ps.startIndent + ((box.width - ps.startIndent - ps.endIndent) / 2.0)
                    ParaAlign.RIGHT, ParaAlign.JUSTIFY_RIGHT -> (box.width - ps.endIndent).toDouble()
                    else -> (ps.startIndent + ps.firstLineIndent).toDouble()
                } else 0.0
                lines += LayoutLine(range.first, range.first, baseline, asc, desc, x0, 0.0, doubleArrayOf(x0), pi)
            }
            y += ps.spaceAfter
        }
        // Grenzen der Zeilen
        var bx0 = Double.MAX_VALUE; var by0 = Double.MAX_VALUE; var bx1 = -Double.MAX_VALUE; var by1 = -Double.MAX_VALUE
        for (l in lines) {
            bx0 = min(bx0, l.left); bx1 = max(bx1, l.left + l.width)
            by0 = min(by0, l.baseline - l.ascent); by1 = max(by1, l.baseline + l.descent)
        }
        if (lines.isEmpty()) { bx0 = 0.0; by0 = 0.0; bx1 = 0.0; by1 = 0.0 }
        if (box != null) { bx0 = 0.0; by0 = 0.0; bx1 = box.width.toDouble(); by1 = box.height.toDouble() }
        // Photoshop-Grenzen: über die Zeilenkästen mit Photoshops Ober-/Unterlänge
        val ps = if (box != null || lines.isEmpty()) doubleArrayOf(bx0, by0, bx1, by1) else {
            var top = Double.MAX_VALUE; var bottom = -Double.MAX_VALUE
            for (l in lines) { top = min(top, l.baseline - l.psAscent); bottom = max(bottom, l.baseline + l.psDescent) }
            doubleArrayOf(bx0, top, bx1, bottom)
        }
        return TextLayout(glyphs, decos, lines, doubleArrayOf(bx0, by0, bx1, by1), missing, overflow, ps)
    }

    /** Glyphen eines Absatzes mit Vorschüben (vor dem Umbruch). */
    private fun shapeParagraph(text: String, styles: Array<CharStyle>, range: IntRange, missing: MutableSet<String>): List<Item> {
        val items = ArrayList<Item>()
        var i = range.first
        while (i <= range.last) {
            // Lauf: gleiche Formatierung
            val st = styles[i]
            var j = i
            while (j <= range.last && styles[j] == st) j++
            val res = resolve(st)
            if (res == null) { i = j; continue }
            if (res.substituted && st.font.isNotEmpty()) missing += st.font
            items += shapeRun(text, i, j, st, res.font)
            i = j
        }
        return items
    }

    /** Lauf [from, to) in einem Format: Schriftwechsel für fehlende Glyphen, GSUB, Vorschübe. */
    private fun shapeRun(text: String, from: Int, to: Int, st: CharStyle, primary: OpenTypeFont): List<Item> {
        val out = ArrayList<Item>()
        // Teilläufe nach Schrift (Ersatz für fehlende Zeichen)
        var i = from
        while (i < to) {
            val cp0 = text.codePointAt(i)
            val f = fontFor(caseMap(cp0, st).first(), primary)
            var j = i
            while (j < to) {
                val cp = text.codePointAt(j)
                if (fontFor(caseMap(cp, st).first(), primary) !== f) break
                j += Character.charCount(cp)
            }
            out += shapeSegment(text, i, j, st, f)
            i = j
        }
        return out
    }

    /** Groß-/Kapitälchen: Codepunkte, die tatsächlich gesetzt werden. */
    private fun caseMap(cp: Int, st: CharStyle): IntArray {
        if (st.caps == Caps.NORMAL) return intArrayOf(cp)
        val s = String(Character.toChars(cp))
        if (st.caps == Caps.SMALL) return intArrayOf(cp)
        return s.uppercase().codePoints().toArray()
    }

    private fun shapeSegment(text: String, from: Int, to: Int, st: CharStyle, font: OpenTypeFont): List<Item> {
        val upm = font.unitsPerEm.toDouble()
        val hasSmcp = "smcp" in font.gsubFeatures
        val fauxSmall = st.caps == Caps.SMALL && !hasSmcp
        // Hoch-/Tiefstellung wie Photoshop (synthetisch): 58,3 % Größe, um 33,3 % versetzt
        val posScale = if (st.position == BaselinePosition.NORMAL) 1.0 else SUPER_SIZE
        val rise = when (st.position) { BaselinePosition.SUPER -> st.size * SUPER_RISE; BaselinePosition.SUB -> -st.size * SUB_DROP; else -> 0.0 } + st.baselineShift
        // Codepunkte mit Zeichenzuordnung
        val cps = ArrayList<Int>(); val owner = ArrayList<Int>(); val small = ArrayList<Boolean>()
        var i = from
        while (i < to) {
            val cp = text.codePointAt(i)
            val isLower = Character.isLowerCase(cp)
            val mapped = when {
                st.caps == Caps.ALL -> String(Character.toChars(cp)).uppercase().codePoints().toArray()
                fauxSmall && isLower -> String(Character.toChars(cp)).uppercase().codePoints().toArray()
                else -> intArrayOf(cp)
            }
            for (m in mapped) { cps += m; owner += i; small += fauxSmall && isLower }
            i += Character.charCount(cp)
        }
        val gl = IntArray(cps.size) { if (cps[it] == RichText.LINE_BREAK.code || cps[it] == '\t'.code) -1 else font.glyph(cps[it]) }
        val clusters = IntArray(cps.size) { it }
        val shaped = if (gl.any { it < 0 }) GlyphRun(gl, clusters) else font.substitute(GlyphRun(gl, clusters), st.gsubFeatures(hasSmcp))
        val out = ArrayList<Item>(shaped.size)
        for (k in 0 until shaped.size) {
            val g = shaped.glyphs[k]; val c = shaped.clusters[k]
            val cp = cps[c]
            // Zeichen der Quelle, die diese Glyphe abdeckt: bis zur Quelle der nächsten Glyphe (Ligaturen:
            // mehrere); erzeugt ein Zeichen mehrere Glyphen (ß → SS), zählt es nur bei der ersten
            val startChar = owner[c]
            var nk = k + 1
            while (nk < shaped.size && owner[shaped.clusters[nk]] == startChar) nk++
            val endChar = if (nk < shaped.size) owner[shaped.clusters[nk]] else to
            val firstOfChar = k == 0 || owner[shaped.clusters[k - 1]] != startChar
            val chars = if (firstOfChar) (endChar - startChar).coerceAtLeast(0) else 0
            val size = st.size * posScale * (if (small[c]) SMALL_CAPS else 1.0)
            val sx = size / upm * st.horizontalScale
            val sy = size / upm * st.verticalScale
            val isSpace = cp == ' '.code || cp == 0x3000 || cp == '\t'.code || cp == 0xA0
            val forced = cp == RichText.LINE_BREAK.code
            var adv = if (g < 0) (if (cp == '\t'.code) st.size * 2.0 else 0.0) else font.advance(g) * sx
            if (k + 1 < shaped.size && st.kerning == Kerning.METRICS && g >= 0 && shaped.glyphs[k + 1] >= 0) adv += font.kerning(g, shaped.glyphs[k + 1]) * sx
            // Laufweite und manuelle Unterschneidung nach jedem Zeichen
            if (chars > 0) adv += (st.tracking + st.manualKern) / 1000.0 * st.size
            // Faux-Fett macht jede Glyphe um die Verbreiterung breiter (Photoshop)
            if (st.fauxBold && g >= 0 && !isSpace) adv += size * FAUX_BOLD
            val breakAfter = isSpace && cp != 0xA0 && !st.noBreak || (cp == '-'.code || cp == 0x2013 || cp == 0x2014 || cp == '/'.code) && !st.noBreak || isCjk(cp)
            out += Item(font, if (forced) -1 else g, cp, st, size, sx, sy, rise, adv, isSpace, breakAfter, forced, chars)
        }
        return out
    }

    private fun isCjk(cp: Int) = cp in 0x3040..0x30FF || cp in 0x3400..0x4DBF || cp in 0x4E00..0x9FFF || cp in 0xAC00..0xD7AF || cp in 0xF900..0xFAFF

    /** Umbruch: Ende (exklusiv) jeder Zeile als Index in [items]. Punkttext bricht nur bei erzwungenen Umbrüchen. */
    private fun breakLines(items: List<Item>, ps: ParaStyle, box: TextShape.Box?, hyph: BooleanArray? = null, hyphenEnds: MutableSet<Int> = HashSet()): List<Int> {
        val ends = ArrayList<Int>()
        if (items.isEmpty()) return ends
        if (box == null) {
            for ((k, it) in items.withIndex()) if (it.forcedBreak) ends += k + 1
            if (ends.lastOrNull() != items.size) ends += items.size
            return ends
        }
        // Abschnitte zwischen erzwungenen Umbrüchen getrennt setzen; das Umbruchzeichen gehört zur letzten Zeile
        var seg = 0
        while (seg < items.size) {
            var e = seg
            while (e < items.size && !items[e].forcedBreak) e++
            val limit = if (e < items.size) e + 1 else items.size
            if (e > seg) {
                val part = if (ps.composer == Composer.EVERY_LINE) composeEveryLine(items, seg, e, ps, box, seg == 0, hyph, hyphenEnds)
                    else composeSingleLine(items, seg, e, ps, box, seg == 0, hyph, hyphenEnds)
                ends += part
                ends[ends.size - 1] = limit
            } else ends += limit
            seg = limit
        }
        return ends
    }

    /** Breite eines Trennstrichs in der Schrift von [it]. */
    private fun hyphenWidth(it: Item): Double {
        val g = it.font.glyph('-'.code)
        return (if (g > 0) it.font.advance(g) * it.sx else it.size / 3) + it.style.tracking / 1000.0 * it.style.size
    }

    /**
     * Mögliche Trennstellen (true = Umbruch mit Trennstrich vor diesem Item) wie Photoshops Vorgaben: Wörter mit
     * mindestens 7 Buchstaben („länger als 6“), mindestens 2 Zeichen vor und nach dem Trennstrich.
     */
    private fun hyphenPoints(text: String, start: Int, items: List<Item>): BooleanArray? {
        val out = BooleanArray(items.size + 1)
        val charAt = IntArray(items.size + 1)
        var c = start
        for ((k, it) in items.withIndex()) { charAt[k] = c; c += it.chars }
        charAt[items.size] = c
        val itemAtChar = HashMap<Int, Int>()
        for (k in items.indices) itemAtChar[charAt[k]] = k
        var any = false
        var k = 0
        while (k < items.size) {
            if (items[k].isSpace || items[k].forcedBreak || items[k].style.noBreak) { k++; continue }
            var e = k
            while (e < items.size && !items[e].isSpace && !items[e].forcedBreak && !items[e].breakAfter) e++
            val wordEnd = if (e < items.size && items[e].breakAfter && !items[e].isSpace) e + 1 else e
            val a = charAt[k]; val b = charAt[wordEnd].coerceAtMost(text.length)
            val word = text.substring(a, b)
            if (word.count { it.isLetter() } >= HYPHEN_MIN_WORD) {
                val h = Hyphenator.forLanguage(items[k].style.language)
                if (h != null) for (q in h.points(word, HYPHEN_PRE, HYPHEN_POST)) {
                    val item = itemAtChar[a + q] ?: continue
                    if (item > k && item < wordEnd) { out[item] = true; any = true }
                }
            }
            k = maxOf(wordEnd, k + 1)
        }
        return if (any) out else null
    }

    private fun avail(ps: ParaStyle, box: TextShape.Box, first: Boolean) =
        box.width - ps.startIndent - ps.endIndent - (if (first) ps.firstLineIndent else 0f).toDouble()

    /**
     * Adobe-Ein-Zeilen-Setzer: gierig Zeile für Zeile; im Blocksatz dürfen die Wortabstände bis auf den
     * Mindestwert (Absatz „Wortabstand“, Vorgabe 80 %) gestaucht werden (Photoshop 2026 gemessen).
     */
    private fun composeSingleLine(items: List<Item>, from: Int, to: Int, ps: ParaStyle, box: TextShape.Box, paraStart: Boolean,
                                  hyph: BooleanArray? = null, hyphenEnds: MutableSet<Int> = HashSet()): List<Int> {
        val ends = ArrayList<Int>()
        val spaceFactor = if (ps.align.justified) ps.wordSpacing[0].toDouble() else 1.0
        var start = from
        var first = paraStart
        while (start < to) {
            val avail = avail(ps, box, first)
            var w = 0.0
            var lastBreak = -1
            var wordEnd = 0.0           // Breite bis zum Ende des Worts vor dem letzten Leerraum
            var lastHyph = -1
            var k = start
            var end = -1
            var hyphenated = false
            while (k < to) {
                val it = items[k]
                if (hyph != null && k > start && hyph[k] && w + hyphenWidth(items[k - 1]) <= avail + 1e-6) lastHyph = k
                // Leerzeichen am Zeilenende zählen nicht
                if (!it.isSpace && w + it.advance > avail + 1e-6 && k > start) {
                    if (lastHyph > lastBreak && lastHyph > start) {
                        // Trennzone (nur Flattersatz): bleibt ohne das Wort weniger als die Zone frei, ganzes Wort umbrechen
                        val inZone = !ps.align.justified && lastBreak >= start && avail - wordEnd <= HYPHEN_ZONE
                        if (inZone) end = lastBreak + 1 else { end = lastHyph; hyphenated = true }
                    } else end = if (lastBreak >= start) lastBreak + 1 else k
                    break
                }
                if (it.isSpace && k > start && !items[k - 1].isSpace) wordEnd = w
                w += if (it.isSpace) it.advance * spaceFactor else it.advance
                if (it.breakAfter) lastBreak = k
                k++
            }
            if (end < 0) end = to
            // Leerzeichen nach dem Umbruch an diese Zeile hängen
            if (!hyphenated) while (end < to && items[end].isSpace) end++
            else hyphenEnds += end
            ends += end
            start = end
            first = false
        }
        return ends
    }

    /**
     * Adobe-Alle-Zeilen-Setzer, an Photoshop 2026 angepasst (160 gemessene Absätze, ~/vm-tools/pg/comp): beste
     * Umbruchfolge über den ganzen Absatz. Kosten je Zeile außer der letzten: (Restplatz / Schriftgröße)²; eine
     * Zeile darf etwas zu lang sein (Photoshop staucht sie), höchstens [EL_SHRINK] (Blocksatz [EJ_SHRINK]) ×
     * Größe je Zeichenabstand, zu Kosten A·(Stauchung / zulässige Stauchung)². Überlange Wörter werden wie
     * beim Ein-Zeilen-Setzer zeichenweise getrennt.
     */
    private fun composeEveryLine(items: List<Item>, from: Int, to: Int, ps: ParaStyle, box: TextShape.Box, paraStart: Boolean,
                                 hyph: BooleanArray? = null, hyphenEnds: MutableSet<Int> = HashSet()): List<Int> {
        val n = to - from
        val pre = DoubleArray(n + 1); val spaces = IntArray(n + 1)
        for (k in 0 until n) { val it = items[from + k]; pre[k + 1] = pre[k] + it.advance; spaces[k + 1] = spaces[k] + (if (it.isSpace) 1 else 0) }
        fun width(a: Int, b: Int) = pre[b] - pre[a]
        // Umbruchstellen: nach Leerzeichenfolgen bzw. Trennzeichen
        val cand = ArrayList<Int>(); cand += 0
        var k = 1
        while (k <= n) {
            if (k == n || (items[from + k - 1].breakAfter && !items[from + k].isSpace)) cand += k
            k++
        }
        // Trennstellen, dann Notumbrüche in Wortteilen, die nicht in eine Zeile passen
        val wide = avail(ps, box, false).coerceAtLeast(1.0)
        val all = ArrayList<Int>()
        val isHyph = HashSet<Int>()
        for (c in 0 until cand.size - 1) {
            var t = cand[c + 1]
            while (t > cand[c] && items[from + t - 1].isSpace) t--
            val parts = ArrayList<Int>(); parts += cand[c]
            if (hyph != null) for (q in cand[c] + 1 until t) if (hyph[from + q]) { parts += q; isHyph += q }
            parts += t
            for (pi in 0 until parts.size - 1) {
                var a = parts[pi]; val b = parts[pi + 1]
                if (pi > 0 || a == cand[c]) all += a
                while (b - a > 1 && width(a, b) > wide + 1e-6) {
                    var e = a + 1
                    while (e < b && width(a, e + 1) <= wide + 1e-6) e++
                    all += e; isHyph -= e; a = e
                }
            }
        }
        all += n
        val m = all.size - 1
        val best = DoubleArray(m + 1) { Double.POSITIVE_INFINITY }; val prev = IntArray(m + 1) { -1 }
        best[0] = 0.0
        val justified = ps.align.justified
        val kShrink = if (justified) EJ_SHRINK else EL_SHRINK
        val aShrink = if (justified) EJ_SHRINK_COST else EL_SHRINK_COST
        for (j in 1..m) {
            val end = all[j]
            var tEnd = end
            while (tEnd > 0 && items[from + tEnd - 1].isSpace) tEnd--
            for (i in j - 1 downTo 0) {
                if (best[i] == Double.POSITIVE_INFINITY) continue
                val a = all[i]
                val te = tEnd.coerceAtLeast(a)
                val hy = end in isHyph
                val natural = width(a, te) + (if (hy) hyphenWidth(items[from + te - 1]) else 0.0)
                val gaps = spaces[te] - spaces[a]
                val chars = te - a + (if (hy) 1 else 0)
                val size = items[from + a].size
                val sl = avail(ps, box, paraStart && a == 0) - natural
                val allow = kShrink * size * (chars - 1)
                val single = j - i == 1
                if (sl < -allow - 1e-6 && !single) break
                val cost = when {
                    sl < 0 -> if (single && gaps == 0) 0.0 else aShrink * (-sl / maxOf(allow, 1e-6)).let { it * it }
                    j == m -> 0.0
                    else -> (sl / size).let { it * it }
                } + (if (hy) HYPHEN_COST else 0.0)
                if (best[i] + cost < best[j]) { best[j] = best[i] + cost; prev[j] = i }
            }
        }
        if (best[m] == Double.POSITIVE_INFINITY) return composeSingleLine(items, from, to, ps, box, paraStart)
        val out = ArrayList<Int>()
        var j = m
        while (j > 0) { out += from + all[j]; if (all[j] in isHyph) hyphenEnds += from + all[j]; j = prev[j] }
        out.reverse()
        return out
    }

    companion object {
        /** Photoshop: Hoch-/Tiefstellung 58,3 % Größe, Position 33,3 % (Voreinstellungen „Text“). */
        const val SUPER_SIZE = 0.583
        const val SUPER_RISE = 0.333
        const val SUB_DROP = 0.333
        /** Photoshop: Kapitälchen 70 %. */
        const val SMALL_CAPS = 0.7
        /** Faux-Kursiv (Neigung) und Faux-Fett (Verbreiterung je Pixel Schriftgröße). */
        /** Photoshop 2026, gemessen: Neigung tan 10°, Verbreiterung 2,75 % der Schriftgröße. */
        const val FAUX_ITALIC_SHEAR = 0.17633
        const val FAUX_BOLD = 0.0275
        /** Photoshops Textgrenzen je Zeile (Arial 48–70 pt und 12 pt/300 ppi gemessen). */
        const val PS_ASCENT = 0.858
        const val PS_DESCENT = 0.3247
        /** Alle-Zeilen-Setzer: zulässige Stauchung je Zeichenabstand (× Größe) und ihr Kostengewicht. */
        const val EL_SHRINK = 0.012
        const val EL_SHRINK_COST = 30.0
        const val EJ_SHRINK = 0.04
        const val EJ_SHRINK_COST = 300.0
        /** Silbentrennung (Photoshop-Vorgaben): Trennzone 36 pt (nur Ein-Zeilen-Setzer im Flattersatz), Wortlänge, Ränder. */
        const val HYPHEN_ZONE = 36.0
        const val HYPHEN_MIN_WORD = 7
        const val HYPHEN_PRE = 2
        const val HYPHEN_POST = 2
        /** Alle-Zeilen-Setzer: Kosten einer Trennung (Einheit wie (Restplatz/Größe)²). */
        const val HYPHEN_COST = 3.0
    }
}
