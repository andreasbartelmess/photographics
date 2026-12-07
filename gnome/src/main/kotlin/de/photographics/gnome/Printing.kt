package de.photographics.gnome

import de.photographics.core.color.ColorTransform
import de.photographics.core.color.IccProfile
import de.photographics.core.doc.Document
import de.photographics.core.print.MmRect
import de.photographics.core.print.PaperSize
import de.photographics.core.print.PrintGeometry
import de.photographics.core.print.PrintOptions
import de.photographics.core.print.PrintPlacement
import de.photographics.core.print.PrintSource
import de.photographics.core.tr
import org.freedesktop.cairo.Context
import org.freedesktop.cairo.Format
import org.freedesktop.cairo.ImageSurface
import org.gnome.gtk.PrintOperation
import org.gnome.gtk.PrintOperationAction
import java.io.File
import java.lang.foreign.Arena
import java.lang.foreign.ValueLayout
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Drucken wie auf Android: Seite nach [PrintOptions] (Papier, Ränder, Druckgröße, Schnittmarken,
 * Beschriftung, Kontaktabzug), gezeichnet mit Cairo in Millimetern – dieselbe Zeichnung für die
 * Vorschau und den GTK-Druck. Druckerprofile kommen aus den colord-Ordnern oder einer Datei.
 */
object Printing {
    private const val MARK_GAP_MM = 2.0
    private const val MARK_LEN_MM = 5.0

    /** Gerendertes Bild (ARGB, auf Weiß, sRGB oder Druckerfarben). */
    class Image(val px: IntArray, val w: Int, val h: Int) {
        /** Cairo-Fläche dazu (einmal erzeugt; für Vorschau und Druck). */
        val surface: ImageSurface by lazy {
            val s = ImageSurface.create(Format.ARGB32, w, h)
            val stride = s.stride
            val data = s.data.reinterpret(stride.toLong() * h)
            for (y in 0 until h) for (x in 0 until w) data.set(ValueLayout.JAVA_INT, y.toLong() * stride + x * 4L, px[y * w + x])
            s.markDirty()
            s
        }
    }

    /** Ein zu druckendes Dokument mit Anzeigenamen. */
    class Item(val doc: Document, val name: String)

    // ------------------------------------------------------------ Druckerprofile

    /** Ordner, in denen Linux (colord) ICC-Profile ablegt. */
    private val iccDirs get() = listOf(
        File("/usr/share/color/icc"), File("/usr/local/share/color/icc"),
        File(System.getProperty("user.home"), ".local/share/icc"), File(System.getProperty("user.home"), ".color/icc"),
    )

    /** RGB-Druckerprofile (Geräteklasse „prtr“) aus den colord-Ordnern; Pfad und Beschreibung. */
    fun printerProfiles(): List<Pair<String, String>> = iccDirs.filter { it.isDirectory }
        .flatMap { d -> d.walkTopDown().maxDepth(3).filter { it.isFile && it.extension.lowercase() in setOf("icc", "icm") }.toList() }
        .mapNotNull { f -> profile(f.path)?.takeIf { it.deviceClass.trim() == "prtr" && it.colorSpace.trim() == "RGB" }?.let { f.path to it.description.ifBlank { f.name } } }
        .distinctBy { it.first }.sortedBy { it.second.lowercase() }

    private val loaded = HashMap<String, IccProfile?>()

    /** Profil aus einer Datei (zwischengespeichert; null, wenn es sich nicht lesen lässt). */
    fun profile(path: String): IccProfile? = synchronized(loaded) {
        loaded.getOrPut(path) { runCatching { IccProfile(File(path).readBytes()) }.getOrNull() }
    }

    // ------------------------------------------------------------ Rechnen

    /**
     * Bilder für Vorschau und Druck (Engine-Thread): auf Weiß, in Druckerfarben, wenn ein RGB-
     * Druckerprofil gewählt ist (sonst sRGB). Kontaktabzug kleiner, damit viele Bilder Platz haben.
     */
    fun render(items: List<Item>, o: PrintOptions): List<Pair<PrintSource, Image>> {
        val printer = o.printerIcc?.let { profile(it) }?.takeIf { it.colorSpace.trim() == "RGB" }
        val maxPx = if (o.contactSheet && items.size > 1) 1600 else 5000
        return items.map { it ->
            val d = it.doc
            val k = minOf(1.0, maxPx.toDouble() / maxOf(d.width, d.height))
            val w = maxOf(1, (d.width * k).roundToInt()); val h = maxOf(1, (d.height * k).roundToInt())
            val conv = printer?.let { p -> ColorTransform.rgb(d.colorProfile, p, o.intent, o.bpc) }
            val px = IntArray(w * h)
            de.photographics.core.render.ExportRender.bands(d, w, h, toSrgb = conv == null, onWhite = true) { r, band ->
                if (conv != null) for (i in band.indices) band[i] = (band[i] and 0xFF000000.toInt()) or conv.map(band[i] and 0xFFFFFF)
                System.arraycopy(band, 0, px, r.top * w, band.size)
            }
            PrintSource(d.width, d.height, d.dpi, it.name) to Image(px, w, h)
        }
    }

    /** Nicht gefundenes Druckerprofil: Hinweis für den Nutzer (null = alles gut). */
    fun profileProblem(o: PrintOptions): String? {
        val path = o.printerIcc ?: return null
        val p = profile(path) ?: return tr("Druckerprofil „{0}“ ließ sich nicht laden – es wird sRGB gedruckt.", File(path).name)
        return if (p.colorSpace.trim() != "RGB") tr("Nur RGB-Druckerprofile – „{0}“ ist {1}. Es wird sRGB gedruckt.", p.description, p.colorSpace.trim()) else null
    }

    // ------------------------------------------------------------ Zeichnen

    /**
     * Seite zeichnen; [cr] ist in Millimetern (Ursprung links oben auf dem Papier). Fehlende Bilder
     * erscheinen grau (Vorschau, solange sie noch gerechnet werden).
     */
    fun drawPage(cr: Context, pageW: Float, pageH: Float, o: PrintOptions, sources: List<PrintSource>, images: List<Image?>) {
        val placed = PrintGeometry.place(o, pageW, pageH, sources)
        val contact = o.contactSheet && sources.size > 1
        Arena.ofConfined().use { arena ->
            val ext = org.freedesktop.cairo.TextExtents.create(arena)
            fun width(s: String): Double { cr.textExtents(s, ext); return ext.xAdvance() }
            fun ellipsize(s: String, maxW: Double): String {
                if (width(s) <= maxW) return s
                var t = s
                while (t.length > 1 && width("$t…") > maxW) t = t.dropLast(1)
                return "$t…"
            }
            cr.selectFontFace("Sans", org.freedesktop.cairo.FontSlant.NORMAL, org.freedesktop.cairo.FontWeight.NORMAL)
            placed.forEachIndexed { i, p ->
                val r = p.rect
                val img = images.getOrNull(i)
                cr.save()
                cr.rectangle(r.x.toDouble(), r.y.toDouble(), r.w.toDouble(), r.h.toDouble())
                if (img != null) {
                    cr.clip()
                    cr.translate(r.x.toDouble(), r.y.toDouble())
                    cr.scale(r.w.toDouble() / img.w, r.h.toDouble() / img.h)
                    cr.setSource(img.surface, 0.0, 0.0)
                    cr.paint()
                } else { cr.setSourceRGB(0.85, 0.85, 0.85); cr.fill() }
                cr.restore()
                if (o.cropMarks) cropMarks(cr, r)
                val lbl = p.label
                if (contact && lbl != null) {
                    cr.setFontSize(2.6); cr.setSourceRGB(0.27, 0.27, 0.27)
                    val t = ellipsize(lbl, (r.w + PrintGeometry.GAP_MM).toDouble())
                    cr.moveTo(r.x + r.w / 2.0 - width(t) / 2, (r.y + r.h + 3.6f).toDouble()); cr.showText(t)
                }
            }
            if (o.caption && placed.isNotEmpty()) {
                cr.setFontSize(3.0); cr.setSourceRGB(0.27, 0.27, 0.27)
                val first = placed.first()
                val s = if (contact) tr("{0} Bilder", sources.size) else captionFor(sources.first(), first)
                val y = if (contact) pageH - o.marginMm - 1.5 else (first.rect.y + first.rect.h + 5f).toDouble()
                // Mittig unter dem Bild, schmaler als das Bild – frei von den Schnittmarken an den Ecken
                val maxW = if (contact) (pageW - 2 * o.marginMm).toDouble() else maxOf(20f, first.rect.w - 4f).toDouble()
                val t = ellipsize(s, maxW)
                val cx = if (contact) pageW / 2.0 else (first.rect.x + first.rect.w / 2f).toDouble()
                cr.moveTo(cx - width(t) / 2, y); cr.showText(t)
            }
        }
    }

    /** „name · 19,0 × 12,7 cm · 300 ppi“ */
    fun captionFor(src: PrintSource, p: PrintPlacement): String = "${src.name} · ${sizeText(p)} · ${p.ppi.roundToInt()} ppi"

    fun sizeText(p: PrintPlacement): String = String.format(Locale.getDefault(), "%.1f × %.1f cm", p.rect.w / 10f, p.rect.h / 10f)

    /** Schnittmarken an den vier Ecken, mit Abstand zum Bild (wie Photoshops „Eckenschnittmarken“). */
    private fun cropMarks(cr: Context, r: MmRect) {
        cr.setSourceRGB(0.0, 0.0, 0.0); cr.setLineWidth(0.1)
        for (x in doubleArrayOf(r.x.toDouble(), (r.x + r.w).toDouble())) for (y in doubleArrayOf(r.y.toDouble(), (r.y + r.h).toDouble())) {
            val dx = if (x == r.x.toDouble()) -1.0 else 1.0; val dy = if (y == r.y.toDouble()) -1.0 else 1.0
            cr.moveTo(x + dx * MARK_GAP_MM, y); cr.lineTo(x + dx * (MARK_GAP_MM + MARK_LEN_MM), y)
            cr.moveTo(x, y + dy * MARK_GAP_MM); cr.lineTo(x, y + dy * (MARK_GAP_MM + MARK_LEN_MM))
        }
        cr.stroke()
    }

    // ------------------------------------------------------------ Drucken

    /** GTK-Papierformat zu unserem (Normnamen, damit der Drucker das richtige Fach wählt). */
    private fun gtkPaper(p: PaperSize): org.gnome.gtk.PaperSize = when (p) {
        PaperSize.A4 -> org.gnome.gtk.PaperSize("iso_a4")
        PaperSize.A3 -> org.gnome.gtk.PaperSize("iso_a3")
        PaperSize.LETTER -> org.gnome.gtk.PaperSize("na_letter")
        PaperSize.P10X15 -> org.gnome.gtk.PaperSize("na_index-4x6")
        PaperSize.P13X18 -> org.gnome.gtk.PaperSize("na_5x7")
        PaperSize.P20X30 -> org.gnome.gtk.PaperSize.custom("photographics_8x12", p.label, p.wMm.toDouble(), p.hMm.toDouble(), org.gnome.gtk.Unit.MM)
    }

    /**
     * GTK-Druckdialog mit vorbelegtem Papier und Ausrichtung; die Seite wird für das dort gewählte
     * Papier neu aufgebaut. [pdf]: statt des Dialogs direkt in diese PDF-Datei (Tests).
     */
    fun print(window: org.gnome.gtk.Window, jobName: String, o: PrintOptions, pages: List<Pair<PrintSource, Image>>, pdf: File? = null) {
        if (pages.isEmpty()) return
        val first = pages.first().first
        val (pw, ph) = PrintGeometry.page(o, first.w, first.h)
        val setup = org.gnome.gtk.PageSetup()
        setup.paperSize = gtkPaper(o.paper)
        setup.orientation = if (pw > ph) org.gnome.gtk.PageOrientation.LANDSCAPE else org.gnome.gtk.PageOrientation.PORTRAIT
        val op = PrintOperation()
        op.setJobName(jobName)
        op.setNPages(1)
        op.defaultPageSetup = setup
        op.setUseFullPage(true)
        op.setUnit(org.gnome.gtk.Unit.MM)
        op.embedPageSetup = true
        val sources = pages.map { it.first }; val images = pages.map { it.second }
        op.onDrawPage { ctx0, _ ->
            guarded {
                val ctx = ctx0 ?: return@guarded
                drawPage(ctx.cairoContext, ctx.width.toFloat(), ctx.height.toFloat(), o, sources, images)
            }
        }
        if (pdf != null) op.setExportFilename(pdf.path)
        runCatching { op.run(if (pdf != null) PrintOperationAction.EXPORT else PrintOperationAction.PRINT_DIALOG, window) }
            .onFailure { e -> System.err.println(tr("Drucken fehlgeschlagen") + ": " + e.message) }
    }
}
