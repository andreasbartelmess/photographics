package de.photographics.core.text

import de.photographics.core.doc.TextAlign
import de.photographics.core.doc.TextStyle
import de.photographics.core.image.Affine

/**
 * Textsatz der Plattform: Schriftkatalog und Satz-Engine. Die Plattform setzt [catalog] beim Start
 * (Linux: Systemschriften + Flatpak-Hostordner, Android: /system/fonts); ohne Katalog fallen
 * Textebenen auf den alten [de.photographics.core.doc.TextRasterizer] zurück.
 */
object TextSystem {
    @Volatile var catalog: FontCatalog? = null
        set(v) { field = v; engineInstance = null }

    @Volatile private var engineInstance: TextLayoutEngine? = null

    val engine: TextLayoutEngine?
        get() = engineInstance ?: catalog?.let { c -> TextLayoutEngine(c).also { engineInstance = it } }

    /** Satz unter Sperre (die Engine hält Zwischenspeicher). */
    fun layout(content: TextContent): TextLayout? { val e = engine ?: return null; return synchronized(e) { e.layout(content) } }

    private val GENERIC = mapOf(
        "sans-serif" to listOf("Noto Sans", "Roboto", "Cantarell", "Adwaita Sans", "Open Sans", "Liberation Sans", "DejaVu Sans", "Arial"),
        "serif" to listOf("Noto Serif", "Liberation Serif", "DejaVu Serif", "Times New Roman", "STIX Two Text"),
        "monospace" to listOf("Noto Sans Mono", "Source Code Pro", "Liberation Mono", "DejaVu Sans Mono", "Adwaita Mono"),
    )

    /** Familie für einen allgemeinen Namen („sans-serif“) oder den Namen selbst. */
    fun family(name: String): String {
        val c = catalog ?: return name
        val generic = GENERIC[name.lowercase()] ?: return name
        val have = c.families().toSet()
        return generic.firstOrNull { it in have } ?: c.families().firstOrNull() ?: name
    }

    /** Schnittname für fett/kursiv. */
    fun styleName(bold: Boolean, italic: Boolean) = when {
        bold && italic -> "Bold Italic"; bold -> "Bold"; italic -> "Italic"; else -> "Regular"
    }

    /** PostScript-Name zu Familie + Schnitt (leer, wenn unbekannt). */
    fun postScript(family: String, style: String): String = catalog?.face(family, style)?.postScript ?: ""

    // ---------------------------------------------------------------- Brücke zum einfachen TextStyle

    fun fromStyle(s: TextStyle): TextContent {
        val fam = family(s.fontFamily)
        val st = styleName(s.bold, s.italic)
        val cs = CharStyle(font = postScript(fam, st), family = fam, fontStyle = st, size = s.sizePx, color = s.color,
            tracking = (s.letterSpacing * 1000).toInt(), leading = if (s.lineHeight == 1.2f) null else s.lineHeight * s.sizePx)
        val ps = ParaStyle(align = when (s.align) { TextAlign.CENTER -> ParaAlign.CENTER; TextAlign.RIGHT -> ParaAlign.RIGHT; else -> ParaAlign.LEFT })
        return TextContent(RichText.plain(s.text, cs, ps))
    }

    fun toStyle(c: TextContent): TextStyle {
        val cs = c.rich.charStyleAt(0); val ps = c.rich.paraStyleAt(0)
        val st = cs.fontStyle.lowercase()
        return TextStyle(
            text = c.rich.text.replace(RichText.LINE_BREAK, '\n'), fontFamily = cs.family.ifEmpty { "sans-serif" }, sizePx = cs.size, color = cs.color,
            bold = "bold" in st || "black" in st || "heavy" in st, italic = "italic" in st || "oblique" in st,
            align = when (ps.align) { ParaAlign.CENTER, ParaAlign.JUSTIFY_CENTER -> TextAlign.CENTER; ParaAlign.RIGHT, ParaAlign.JUSTIFY_RIGHT -> TextAlign.RIGHT; else -> TextAlign.LEFT },
            lineHeight = cs.leading?.let { it / cs.size } ?: ps.autoLeading, letterSpacing = cs.tracking / 1000f,
        )
    }

    /** Einfachen Stil auf den ganzen Text anwenden, übrige Formatierung (Form, Verkrümmung) behalten. */
    fun applyStyle(c: TextContent, s: TextStyle): TextContent {
        val n = fromStyle(s)
        return c.copy(rich = n.rich)
    }

    /**
     * Alte Lage (Ursprung = linke obere Ecke des Textblocks) in die neue (Punkttext: Anker auf der
     * Grundlinie der ersten Zeile, links/Mitte/rechts je nach Ausrichtung) umrechnen.
     */
    fun legacyToAnchor(layout: TextLayout, align: ParaAlign, t: Affine): Affine {
        val first = layout.lines.firstOrNull() ?: return t
        val w = layout.lines.maxOf { it.width }
        val ax = when (align) { ParaAlign.CENTER, ParaAlign.JUSTIFY_CENTER -> w / 2; ParaAlign.RIGHT, ParaAlign.JUSTIFY_RIGHT -> w; else -> 0.0 }
        return Affine.translate(ax, first.ascent).then(t)
    }
}
