package de.photographics.core.print

import de.photographics.core.color.RenderingIntent
import de.photographics.core.tr
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

/** Papierformate (Breite × Höhe im Hochformat, mm). */
enum class PaperSize(val wMm: Float, val hMm: Float) {
    A4(210f, 297f), A3(297f, 420f), LETTER(215.9f, 279.4f), P10X15(101.6f, 152.4f), P13X18(127f, 177.8f), P20X30(203.2f, 304.8f);

    val label: String get() = when (this) {
        A4 -> "A4"; A3 -> "A3"; LETTER -> "Letter"
        P10X15 -> tr("10 × 15 cm (Foto)"); P13X18 -> tr("13 × 18 cm (Foto)"); P20X30 -> tr("20 × 30 cm (Foto)")
    }
}

enum class PrintOrientation { AUTO, PORTRAIT, LANDSCAPE }

/** FIT: auf die Seite einpassen; DOC_DPI: Größe aus der Dokumentauflösung (wie Photoshops „Druckgröße“). */
enum class PrintSizing { FIT, DOC_DPI }

/** Einstellungen des Druckdialogs (werden gemerkt). */
data class PrintOptions(
    val paper: PaperSize = PaperSize.A4,
    val orientation: PrintOrientation = PrintOrientation.AUTO,
    val sizing: PrintSizing = PrintSizing.FIT,
    val marginMm: Float = 10f,
    val cropMarks: Boolean = false,
    val caption: Boolean = false,
    /** Druckerprofil aus der ICC-Bibliothek: photographics rechnet die Farben um (null = der Drucker verwaltet die Farben, sRGB). */
    val printerIcc: String? = null,
    val intent: RenderingIntent = RenderingIntent.PERCEPTUAL,
    val bpc: Boolean = true,
    /** Kontaktabzug: alle geöffneten Bilder auf einer Seite. */
    val contactSheet: Boolean = false,
    val columns: Int = 3,
) {
    fun encode() = listOf(paper.name, orientation.name, sizing.name, marginMm, cropMarks, caption, printerIcc ?: "", intent.name, bpc, columns).joinToString("\t")

    companion object {
        fun decode(s: String?): PrintOptions {
            val p = s?.split('\t') ?: return PrintOptions()
            return runCatching {
                PrintOptions(
                    PaperSize.valueOf(p[0]), PrintOrientation.valueOf(p[1]), PrintSizing.valueOf(p[2]), p[3].toFloat().coerceIn(0f, 40f),
                    p[4].toBoolean(), p[5].toBoolean(), p[6].ifBlank { null }, RenderingIntent.valueOf(p[7]), p[8].toBoolean(),
                    columns = p[9].toInt().coerceIn(2, 6),
                )
            }.getOrDefault(PrintOptions())
        }
    }
}

/** Rechteck in Millimetern, Ursprung links oben auf der Seite. */
data class MmRect(val x: Float, val y: Float, val w: Float, val h: Float)

/** Bild auf der Seite: Ort, Beschriftung und die tatsächliche Auflösung im Druck. */
data class PrintPlacement(val rect: MmRect, val label: String?, val ppi: Float, val shrunk: Boolean)

/** Seitenaufbau – derselbe für Vorschau und Druck. */
object PrintGeometry {
    const val CAPTION_MM = 7f
    const val LABEL_MM = 5f
    const val GAP_MM = 4f

    /** Seitengröße in mm für [o] und das (erste) Bild [imgW]×[imgH]. */
    fun page(o: PrintOptions, imgW: Int, imgH: Int, paperW: Float = o.paper.wMm, paperH: Float = o.paper.hMm): Pair<Float, Float> {
        val short = min(paperW, paperH); val long = max(paperW, paperH)
        val landscape = when (o.orientation) {
            PrintOrientation.AUTO -> !o.contactSheet && imgW > imgH
            PrintOrientation.PORTRAIT -> false
            PrintOrientation.LANDSCAPE -> true
        }
        return if (landscape) long to short else short to long
    }

    /** Bilder auf einer Seite [pageW]×[pageH] (mm); [images]: Breite, Höhe (px), Auflösung (dpi), Name. */
    fun place(o: PrintOptions, pageW: Float, pageH: Float, images: List<PrintSource>): List<PrintPlacement> {
        if (images.isEmpty()) return emptyList()
        val m = o.marginMm
        val captionH = if (o.caption) CAPTION_MM else 0f
        if (!o.contactSheet || images.size == 1) {
            val img = images.first()
            val availW = max(1f, pageW - 2 * m); val availH = max(1f, pageH - 2 * m - captionH)
            val fit = min(availW / img.w, availH / img.h)
            var k = fit
            var shrunk = false
            if (o.sizing == PrintSizing.DOC_DPI && img.dpi > 0f) {
                k = 25.4f / img.dpi
                if (k > fit) { k = fit; shrunk = true }
            }
            val w = img.w * k; val h = img.h * k
            val r = MmRect((pageW - w) / 2f, m + (availH - h) / 2f, w, h)
            return listOf(PrintPlacement(r, img.name, img.w / (w / 25.4f), shrunk))
        }
        // Kontaktabzug: Raster mit Beschriftung unter jedem Bild
        val cols = o.columns.coerceIn(1, images.size)
        val rows = ceil(images.size / cols.toFloat()).toInt()
        val cellW = (pageW - 2 * m - (cols - 1) * GAP_MM) / cols
        val cellH = (pageH - 2 * m - captionH - (rows - 1) * GAP_MM) / rows
        return images.mapIndexed { i, img ->
            val c = i % cols; val r = i / cols
            val boxH = max(1f, cellH - LABEL_MM)
            val k = min(cellW / img.w, boxH / img.h)
            val w = img.w * k; val h = img.h * k
            val x0 = m + c * (cellW + GAP_MM); val y0 = m + r * (cellH + GAP_MM)
            PrintPlacement(MmRect(x0 + (cellW - w) / 2f, y0 + (boxH - h) / 2f, w, h), img.name, img.w / (w / 25.4f), false)
        }
    }
}

/** Abmessungen eines zu druckenden Bildes. */
data class PrintSource(val w: Int, val h: Int, val dpi: Float, val name: String)
