package de.photographics.core.text

import de.photographics.core.tr

/** Unterschneidung wie in Photoshop: metrisch (aus der Schrift), optisch oder aus. */
enum class Kerning(val label: String) { METRICS(tr("Metrisch")), OPTICAL(tr("Optisch")), NONE(tr("Keine")) }

/** Groß-/Kleinschreibung (Photoshop: Großbuchstaben, Kapitälchen). */
enum class Caps(val label: String) { NORMAL(tr("Normal")), ALL(tr("Großbuchstaben")), SMALL(tr("Kapitälchen")) }

/** Hoch-/Tiefstellung. */
enum class BaselinePosition(val label: String) { NORMAL(tr("Normal")), SUPER(tr("Hochgestellt")), SUB(tr("Tiefgestellt")) }

/** Ausrichtung eines Absatzes (Photoshop: Absatzbedienfeld). */
enum class ParaAlign(val label: String) {
    LEFT(tr("Linksbündig")), CENTER(tr("Zentriert")), RIGHT(tr("Rechtsbündig")),
    JUSTIFY_LEFT(tr("Blocksatz, letzte Zeile links")), JUSTIFY_CENTER(tr("Blocksatz, letzte Zeile zentriert")),
    JUSTIFY_RIGHT(tr("Blocksatz, letzte Zeile rechts")), JUSTIFY_ALL(tr("Blocksatz, alle Zeilen"));

    val justified get() = this != LEFT && this != CENTER && this != RIGHT
}

/** Absatzsetzer: Alle-Zeilen-Setzer (Standard in Photoshop) oder Ein-Zeilen-Setzer. */
enum class Composer(val label: String) { EVERY_LINE(tr("Adobe-Alle-Zeilen-Setzer")), SINGLE_LINE(tr("Adobe-Ein-Zeilen-Setzer")) }

/** Kantenglättung wie in Photoshop. */
enum class TextAntiAlias(val label: String) { NONE(tr("Ohne")), SHARP(tr("Scharf")), CRISP(tr("Schärfer")), STRONG(tr("Stark")), SMOOTH(tr("Abrunden")) }

/**
 * Zeichenformat (Photoshop: Zeichenbedienfeld). Größen in Dokumentpixeln, Laufweite und
 * manuelle Unterschneidung in 1/1000 Geviert.
 */
data class CharStyle(
    /** PostScript-Name der Schrift (wie in PSD-Dateien), z. B. „MyriadPro-Regular“. */
    val font: String = "",
    /** Familie und Schnitt (Anzeige; Ersatzsuche, wenn der PostScript-Name fehlt). */
    val family: String = "",
    val fontStyle: String = "Regular",
    val size: Float = 48f,
    /** Zeilenabstand in Pixeln; null = automatisch ([ParaStyle.autoLeading] × größte Schrift der Zeile). */
    val leading: Float? = null,
    val tracking: Int = 0,
    val kerning: Kerning = Kerning.METRICS,
    /** Manuelle Unterschneidung nach diesem Zeichen (1/1000 Geviert). */
    val manualKern: Int = 0,
    val horizontalScale: Float = 1f,
    val verticalScale: Float = 1f,
    val baselineShift: Float = 0f,
    val color: Int = 0xFF000000.toInt(),
    val fauxBold: Boolean = false,
    val fauxItalic: Boolean = false,
    val caps: Caps = Caps.NORMAL,
    val position: BaselinePosition = BaselinePosition.NORMAL,
    val underline: Boolean = false,
    val strikethrough: Boolean = false,
    val ligatures: Boolean = true,
    val discretionaryLigatures: Boolean = false,
    val contextualAlternates: Boolean = true,
    val swash: Boolean = false,
    val stylisticAlternates: Boolean = false,
    val oldstyleFigures: Boolean = false,
    val fractions: Boolean = false,
    val ordinals: Boolean = false,
    val titling: Boolean = false,
    val noBreak: Boolean = false,
    /** Sprache für Silbentrennung und Rechtschreibung (BCP-47, z. B. „de“). */
    val language: String = "de",
    /** Kontur der Zeichen (Photoshop „Faux-Kontur“ in Zeichenformaten), Breite 0 = aus. */
    val strokeWidth: Float = 0f,
    val strokeColor: Int = 0xFF000000.toInt(),
) {
    /** OpenType-Funktionen für GSUB. */
    fun gsubFeatures(fontHasSmcp: Boolean): Set<String> = buildSet {
        add("ccmp"); add("locl"); add("rlig")
        if (ligatures) { add("liga"); add("clig") }
        if (discretionaryLigatures) add("dlig")
        if (contextualAlternates) add("calt")
        if (swash) add("swsh")
        if (stylisticAlternates) add("salt")
        if (oldstyleFigures) add("onum")
        if (fractions) add("frac")
        if (ordinals) add("ordn")
        if (titling) add("titl")
        if (caps == Caps.SMALL && fontHasSmcp) add("smcp")
    }
}

/** Absatzformat (Photoshop: Absatzbedienfeld). Einzüge und Abstände in Pixeln. */
data class ParaStyle(
    val align: ParaAlign = ParaAlign.LEFT,
    val firstLineIndent: Float = 0f,
    val startIndent: Float = 0f,
    val endIndent: Float = 0f,
    val spaceBefore: Float = 0f,
    val spaceAfter: Float = 0f,
    val hyphenate: Boolean = true,
    val composer: Composer = Composer.EVERY_LINE,
    /** Automatischer Zeilenabstand als Faktor der Schriftgröße (Photoshop 120 %). */
    val autoLeading: Float = 1.2f,
    /** Wortabstand Minimum/Optimum/Maximum (Faktor des Leerzeichens; Photoshop 80/100/133 %). */
    val wordSpacing: FloatArray = floatArrayOf(0.8f, 1f, 1.33f),
    /** Zeichenabstand Minimum/Optimum/Maximum (Anteil Geviert; Photoshop 0/0/0). */
    val letterSpacing: FloatArray = floatArrayOf(0f, 0f, 0f),
    /** Glyphenskalierung Minimum/Optimum/Maximum (Photoshop 100/100/100 %). */
    val glyphScaling: FloatArray = floatArrayOf(1f, 1f, 1f),
    val hangingPunctuation: Boolean = false,
) {
    override fun equals(other: Any?): Boolean = other is ParaStyle && align == other.align && firstLineIndent == other.firstLineIndent &&
        startIndent == other.startIndent && endIndent == other.endIndent && spaceBefore == other.spaceBefore && spaceAfter == other.spaceAfter &&
        hyphenate == other.hyphenate && composer == other.composer && autoLeading == other.autoLeading && wordSpacing.contentEquals(other.wordSpacing) &&
        letterSpacing.contentEquals(other.letterSpacing) && glyphScaling.contentEquals(other.glyphScaling) && hangingPunctuation == other.hangingPunctuation

    override fun hashCode(): Int = listOf(align, firstLineIndent, startIndent, endIndent, spaceBefore, spaceAfter, hyphenate, composer, autoLeading,
        wordSpacing.contentHashCode(), letterSpacing.contentHashCode(), glyphScaling.contentHashCode(), hangingPunctuation).hashCode()
}

/** Ein Lauf: [length] Zeichen mit demselben Format. */
data class Run<T>(val length: Int, val style: T)

/**
 * Formatierter Text: Zeichen mit Läufen von Zeichen- und Absatzformaten (wie Photoshops EngineData).
 * Absätze enden mit '\n'; ein erzwungener Zeilenumbruch im Absatz ist [LINE_BREAK] (Umschalt+Eingabe).
 * Die Läufe decken den Text lückenlos ab (für leeren Text ein Lauf der Länge 0).
 */
class RichText(val text: String, chars: List<Run<CharStyle>>, paras: List<Run<ParaStyle>>) {
    val chars: List<Run<CharStyle>> = normalize(chars, text.length)
    val paras: List<Run<ParaStyle>> = normalizeParas(paras)

    /** Zeichenformat an Stelle [i] (am Ende: das letzte). */
    fun charStyleAt(i: Int): CharStyle {
        var p = 0
        for (r in chars) { if (i < p + r.length) return r.style; p += r.length }
        return chars.last().style
    }

    /** Absatzformat des Absatzes, der Zeichen [i] enthält. */
    fun paraStyleAt(i: Int): ParaStyle {
        var p = 0
        for (r in paras) { if (i < p + r.length) return r.style; p += r.length }
        return paras.last().style
    }

    /** Zeichenformat je Zeichen (für den Satz). */
    fun charStyles(): Array<CharStyle> {
        val out = arrayOfNulls<CharStyle>(text.length)
        var p = 0
        for (r in chars) { for (k in 0 until r.length) if (p + k < out.size) out[p + k] = r.style; p += r.length }
        val last = chars.last().style
        return Array(text.length) { out[it] ?: last }
    }

    /** Absätze als Bereiche [start, end) ohne das abschließende '\n'. */
    fun paragraphRanges(): List<IntRange> {
        val out = ArrayList<IntRange>()
        var s = 0
        for (i in text.indices) if (text[i] == '\n') { out += s until i; s = i + 1 }
        out += s until text.length
        return out
    }

    // ---------------------------------------------------------------- Bearbeiten

    /** [s] an Stelle [at] einfügen; neue Zeichen erhalten [style] (sonst das Format davor). */
    fun insert(at: Int, s: String, style: CharStyle? = null): RichText {
        val st = style ?: charStyleAt((at - 1).coerceAtLeast(0))
        val list = charStyles().toMutableList()
        list.addAll(at, List(s.length) { st })
        // Neue '\n' teilen den Absatz; alle Teile behalten sein Format
        val idx = paragraphIndex(at)
        val ps = paras.map { it.style }.toMutableList()
        repeat(s.count { it == '\n' }) { ps.add(idx + 1, ps[idx]) }
        return RichText(text.substring(0, at) + s + text.substring(at), compress(list, st), ps.map { Run(0, it) })
    }

    /** Zeichen [from, to) löschen (das Format am Anfang bleibt für weitere Eingaben erhalten). */
    fun delete(from: Int, to: Int): RichText {
        if (to <= from) return this
        val keep = charStyleAt(from)
        val list = charStyles().toMutableList()
        list.subList(from, to).clear()
        val idx = paragraphIndex(from)
        val ps = paras.map { it.style }.toMutableList()
        repeat(text.substring(from, to).count { it == '\n' }) { if (idx + 1 < ps.size) ps.removeAt(idx + 1) }
        return RichText(text.substring(0, from) + text.substring(to), compress(list, keep), ps.map { Run(0, it) })
    }

    fun replace(from: Int, to: Int, s: String, style: CharStyle? = null): RichText {
        val st = style ?: charStyleAt(if (to > from) from else (from - 1).coerceAtLeast(0))
        return delete(from, to).insert(from, s, st)
    }

    /** Zeichenformat für [from, to) ändern (bei leerem Text das Eingabeformat). */
    fun mapChars(from: Int, to: Int, f: (CharStyle) -> CharStyle): RichText {
        if (text.isEmpty()) return RichText(text, listOf(Run(0, f(chars.last().style))), paras)
        val list = charStyles()
        for (i in from.coerceAtLeast(0) until to.coerceAtMost(list.size)) list[i] = f(list[i])
        return RichText(text, compress(list.toList(), list.last()), paras)
    }

    /** Index des Absatzes, der Stelle [i] enthält (am Absatzende: dieser Absatz). */
    fun paragraphIndex(i: Int): Int {
        var n = 0
        for (k in 0 until i.coerceAtMost(text.length)) if (text[k] == '\n') n++
        return n
    }

    /** Absatzformat aller Absätze ändern, die [from, to] berühren. */
    fun mapParas(from: Int, to: Int, f: (ParaStyle) -> ParaStyle): RichText {
        val ranges = paragraphRanges()
        val pr = paras.mapIndexed { i, r ->
            val rg = ranges.getOrNull(i)
            if (rg != null && rg.first <= to && rg.last + 1 >= from) Run(r.length, f(r.style)) else r
        }
        return RichText(text, chars, pr)
    }

    fun withAllChars(f: (CharStyle) -> CharStyle) = mapChars(0, maxOf(1, text.length), f)

    override fun equals(other: Any?) = other is RichText && text == other.text && chars == other.chars && paras == other.paras
    override fun hashCode() = text.hashCode() * 31 + chars.hashCode()

    private fun normalizeParas(p: List<Run<ParaStyle>>): List<Run<ParaStyle>> {
        // Ein Lauf je Absatz, Länge = Absatz inklusive '\n'
        val ranges = paragraphRanges()
        val styles = p.map { it.style }.ifEmpty { listOf(ParaStyle()) }
        return ranges.mapIndexed { i, r ->
            val len = r.last + 1 - r.first + if (i < ranges.size - 1) 1 else 0
            Run(len, styles.getOrElse(i) { styles.last() })
        }
    }

    companion object {
        const val LINE_BREAK = ' '

        fun plain(text: String, style: CharStyle = CharStyle(), para: ParaStyle = ParaStyle()) =
            RichText(text, listOf(Run(text.length, style)), listOf(Run(text.length, para)))

        private fun normalize(r: List<Run<CharStyle>>, n: Int): List<Run<CharStyle>> {
            val out = ArrayList<Run<CharStyle>>()
            var total = 0
            for (x in r) {
                if (x.length <= 0) continue
                if (out.isNotEmpty() && out.last().style == x.style) out[out.size - 1] = Run(out.last().length + x.length, x.style)
                else out += x
                total += x.length
            }
            val fallback = r.lastOrNull()?.style ?: CharStyle()
            if (out.isEmpty()) return listOf(Run(n, fallback))
            if (total < n) out[out.size - 1] = Run(out.last().length + n - total, out.last().style)
            if (total > n) {
                var over = total - n
                while (over > 0 && out.isNotEmpty()) {
                    val l = out.last()
                    if (l.length > over) { out[out.size - 1] = Run(l.length - over, l.style); over = 0 } else { over -= l.length; out.removeAt(out.size - 1) }
                }
                if (out.isEmpty()) out += Run(0, fallback)
            }
            return out
        }

        private fun compress(list: List<CharStyle>, fallback: CharStyle): List<Run<CharStyle>> {
            if (list.isEmpty()) return listOf(Run(0, fallback))
            val out = ArrayList<Run<CharStyle>>()
            var cur = list[0]; var n = 0
            for (c in list) { if (c == cur) n++ else { out += Run(n, cur); cur = c; n = 1 } }
            out += Run(n, cur)
            return out
        }
    }
}

/** Form des Textes: Punkttext (eine Zeile je Absatz) oder Absatztext im Rahmen. */
sealed class TextShape {
    object Point : TextShape()
    /** Rahmen ab dem Ursprung, Größe in Pixeln (vor der Transformation). */
    data class Box(val width: Float, val height: Float) : TextShape()
}

/** Verkrümmen (Photoshop: Text verkrümmen). Biegung und Verzerrung −1…1. */
data class TextWarp(
    val style: Style = Style.NONE,
    val bend: Float = 0.5f,
    val horizontalDistortion: Float = 0f,
    val verticalDistortion: Float = 0f,
    val vertical: Boolean = false,
) {
    enum class Style(val label: String, val psId: String) {
        NONE(tr("Ohne"), "warpNone"), ARC(tr("Bogen"), "warpArc"), ARC_LOWER(tr("Bogen unten"), "warpArcLower"),
        ARC_UPPER(tr("Bogen oben"), "warpArcUpper"), ARCH(tr("Torbogen"), "warpArch"), BULGE(tr("Wulst"), "warpBulge"),
        SHELL_LOWER(tr("Muschel unten"), "warpShellLower"), SHELL_UPPER(tr("Muschel oben"), "warpShellUpper"),
        FLAG(tr("Flagge"), "warpFlag"), WAVE(tr("Welle"), "warpWave"), FISH(tr("Fisch"), "warpFish"), RISE(tr("Ansteigend"), "warpRise"),
        FISHEYE(tr("Fischauge"), "warpFisheye"), INFLATE(tr("Aufblasen"), "warpInflate"), SQUEEZE(tr("Stauchen"), "warpSqueeze"),
        TWIST(tr("Wirbel"), "warpTwist"),
    }
}

/** Vollständige Beschreibung einer Textebene (ohne Lage im Dokument). */
data class TextContent(
    val rich: RichText,
    val shape: TextShape = TextShape.Point,
    val vertical: Boolean = false,
    val antiAlias: TextAntiAlias = TextAntiAlias.SHARP,
    val warp: TextWarp = TextWarp(),
)
