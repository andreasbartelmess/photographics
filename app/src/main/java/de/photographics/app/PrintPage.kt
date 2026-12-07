package de.photographics.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.pdf.PrintedPdfDocument
import de.photographics.core.print.MmRect
import de.photographics.core.print.PaperSize
import de.photographics.core.print.PrintGeometry
import de.photographics.core.print.PrintOptions
import de.photographics.core.print.PrintPlacement
import de.photographics.core.print.PrintSource
import de.photographics.core.tr
import java.io.FileOutputStream
import java.util.Locale
import kotlin.math.roundToInt

/** Android-Medienformat zum Papierformat. */
val PaperSize.media: PrintAttributes.MediaSize get() = when (this) {
    PaperSize.A4 -> PrintAttributes.MediaSize.ISO_A4
    PaperSize.A3 -> PrintAttributes.MediaSize.ISO_A3
    PaperSize.LETTER -> PrintAttributes.MediaSize.NA_LETTER
    PaperSize.P10X15 -> PrintAttributes.MediaSize.NA_INDEX_4X6
    PaperSize.P13X18 -> PrintAttributes.MediaSize("photographics_5x7", label, 5000, 7000)
    PaperSize.P20X30 -> PrintAttributes.MediaSize("photographics_8x12", label, 8000, 12000)
}

/** Zeichnet eine Druckseite – für die Vorschau im Dialog und für das PDF an den Druckdienst. */
object PrintPage {
    private const val MARK_GAP_MM = 2f
    private const val MARK_LEN_MM = 5f

    /**
     * [pxPerMm]: Maßstab der Zeichenfläche. [images] müssen zu den Platzierungen passen (gleiche Reihenfolge);
     * ein fehlendes Bild wird als graue Fläche gezeichnet (Vorschau, solange die Bilder noch berechnet werden).
     */
    fun draw(c: Canvas, pageW: Float, pageH: Float, pxPerMm: Float, o: PrintOptions, sources: List<PrintSource>, images: List<Bitmap?>) {
        val placed = PrintGeometry.place(o, pageW, pageH, sources)
        val bmpPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
        val fill = Paint().apply { color = 0xFFD8D8D8.toInt() }
        val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF000000.toInt(); strokeWidth = maxOf(0.5f, 0.1f * pxPerMm); style = Paint.Style.STROKE }
        val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF444444.toInt() }
        fun r(m: MmRect) = RectF(m.x * pxPerMm, m.y * pxPerMm, (m.x + m.w) * pxPerMm, (m.y + m.h) * pxPerMm)
        val contact = o.contactSheet && sources.size > 1
        placed.forEachIndexed { i, p ->
            val dst = r(p.rect)
            val b = images.getOrNull(i)
            if (b != null && !b.isRecycled) c.drawBitmap(b, null, dst, bmpPaint) else c.drawRect(dst, fill)
            if (o.cropMarks) cropMarks(c, dst, MARK_GAP_MM * pxPerMm, MARK_LEN_MM * pxPerMm, line)
            val lbl = p.label
            if (contact && lbl != null) {
                text.textSize = 2.6f * pxPerMm
                val label = ellipsize(lbl, text, (p.rect.w + PrintGeometry.GAP_MM) * pxPerMm)
                c.drawText(label, dst.centerX() - text.measureText(label) / 2f, dst.bottom + 3.6f * pxPerMm, text)
            }
        }
        if (o.caption && placed.isNotEmpty()) {
            text.textSize = 3f * pxPerMm
            val first = placed.first()
            val s = if (contact) tr("{0} Bilder", sources.size)
                else captionFor(sources.first(), first)
            val y = if (contact) (pageH - o.marginMm - 1.5f) * pxPerMm else (first.rect.y + first.rect.h + 5f) * pxPerMm
            // Mittig unter dem Bild, schmaler als das Bild – so bleibt sie frei von den Schnittmarken an den Ecken
            val maxW = if (contact) (pageW - 2 * o.marginMm) * pxPerMm else maxOf(20f, first.rect.w - 4f) * pxPerMm
            val t = ellipsize(s, text, maxW)
            val cx = if (contact) pageW / 2f * pxPerMm else (first.rect.x + first.rect.w / 2f) * pxPerMm
            c.drawText(t, cx - text.measureText(t) / 2f, y, text)
        }
    }

    /** „name · 19,0 × 12,7 cm · 300 ppi“ */
    fun captionFor(src: PrintSource, p: PrintPlacement): String =
        "${src.name} · ${sizeText(p)} · ${p.ppi.roundToInt()} ppi"

    fun sizeText(p: PrintPlacement): String =
        String.format(Locale.getDefault(), "%.1f × %.1f cm", p.rect.w / 10f, p.rect.h / 10f)

    private fun ellipsize(s: String, p: Paint, maxW: Float): String {
        if (p.measureText(s) <= maxW) return s
        var t = s
        while (t.length > 1 && p.measureText("$t…") > maxW) t = t.dropLast(1)
        return "$t…"
    }

    /** Schnittmarken an den vier Ecken, mit Abstand zum Bild (wie Photoshops „Eckenschnittmarken“). */
    private fun cropMarks(c: Canvas, r: RectF, gap: Float, len: Float, p: Paint) {
        for (x in floatArrayOf(r.left, r.right)) for (y in floatArrayOf(r.top, r.bottom)) {
            val dx = if (x == r.left) -1f else 1f; val dy = if (y == r.top) -1f else 1f
            c.drawLine(x + dx * gap, y, x + dx * (gap + len), y, p)
            c.drawLine(x, y + dy * gap, x, y + dy * (gap + len), p)
        }
    }
}

/** Übergibt die Seite als PDF an den Android-Druckdienst; Papier kann dort noch geändert werden. */
class PhotoPrintAdapter(
    private val context: Context,
    private val jobName: String,
    private val options: PrintOptions,
    private val images: List<Pair<PrintSource, Bitmap>>,
) : PrintDocumentAdapter() {
    private var attrs: PrintAttributes? = null

    override fun onLayout(old: PrintAttributes?, new: PrintAttributes, cancel: CancellationSignal, cb: LayoutResultCallback, extras: Bundle?) {
        if (cancel.isCanceled) { cb.onLayoutCancelled(); return }
        attrs = new
        val info = PrintDocumentInfo.Builder("$jobName.pdf").setContentType(PrintDocumentInfo.CONTENT_TYPE_PHOTO).setPageCount(1).build()
        cb.onLayoutFinished(info, new != old)
    }

    override fun onWrite(pages: Array<out PageRange>, dest: ParcelFileDescriptor, cancel: CancellationSignal, cb: WriteResultCallback) {
        val a = attrs ?: run { cb.onWriteFailed(null); return }
        val pdf = PrintedPdfDocument(context, a)
        try {
            val page = pdf.startPage(0)
            // PDF-Seite in Punkt (1/72 Zoll)
            val pxPerMm = 72f / 25.4f
            val wMm = page.info.pageWidth / pxPerMm; val hMm = page.info.pageHeight / pxPerMm
            PrintPage.draw(page.canvas, wMm, hMm, pxPerMm, options, images.map { it.first }, images.map { it.second })
            pdf.finishPage(page)
            if (cancel.isCanceled) { cb.onWriteCancelled(); return }
            FileOutputStream(dest.fileDescriptor).use { pdf.writeTo(it) }
            cb.onWriteFinished(arrayOf(PageRange.ALL_PAGES))
        } catch (e: Exception) {
            cb.onWriteFailed(e.message)
        } finally {
            pdf.close()
        }
    }

    override fun onFinish() {
        images.forEach { it.second.recycle() }
    }

    companion object {
        /** Startattribute: Papier und Ausrichtung aus dem Dialog, Farbe, ohne Mindestränder (die Ränder setzt der Dialog). */
        fun attributes(o: PrintOptions, first: PrintSource?): PrintAttributes {
            val (w, h) = PrintGeometry.page(o, first?.w ?: 1, first?.h ?: 1)
            val media = o.paper.media.let { if (w > h) it.asLandscape() else it.asPortrait() }
            return PrintAttributes.Builder().setMediaSize(media).setColorMode(PrintAttributes.COLOR_MODE_COLOR)
                .setMinMargins(PrintAttributes.Margins.NO_MARGINS).build()
        }
    }
}
