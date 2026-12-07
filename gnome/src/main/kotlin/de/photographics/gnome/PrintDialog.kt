package de.photographics.gnome

import de.photographics.core.color.RenderingIntent
import de.photographics.core.print.PaperSize
import de.photographics.core.print.PrintGeometry
import de.photographics.core.print.PrintOptions
import de.photographics.core.print.PrintOrientation
import de.photographics.core.print.PrintSizing
import de.photographics.core.print.PrintSource
import de.photographics.core.tr
import org.gnome.adw.ActionRow
import org.gnome.adw.ButtonRow
import org.gnome.adw.ComboRow
import org.gnome.adw.PreferencesGroup
import org.gnome.adw.SpinRow
import org.gnome.adw.SwitchRow
import org.gnome.gtk.Box
import org.gnome.gtk.Button
import org.gnome.gtk.DrawingArea
import org.gnome.gtk.Orientation
import org.gnome.gtk.StringList
import org.gnome.gtk.Widget
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Druckeinstellungen mit Seitenvorschau wie auf Android: Papier, Ausrichtung, Rand, Druckgröße,
 * Druckerprofil, Schnittmarken, Beschriftung, Kontaktabzug aller offenen Bilder. „Drucken …“
 * öffnet danach den GTK-Druckdialog (Drucker wählen) mit diesem Papier.
 */
object PrintDialog {
    private fun markup(t: String) = org.gnome.glib.GLib.markupEscapeText(t, -1)

    /** [current]: Bild des Fensters; [others]: Bilder der übrigen Fenster (für den Kontaktabzug). */
    fun show(window: org.gnome.gtk.Window, current: Printing.Item, others: List<Printing.Item>, pdf: java.io.File? = null) {
        var o = Settings.printOptions
        if (others.isEmpty()) o = o.copy(contactSheet = false)
        val d = org.gnome.adw.Dialog()
        val toasts = org.gnome.adw.ToastOverlay()
        fun toast(msg: String) = toasts.addToast(org.gnome.adw.Toast(msg))
        d.title = tr("Drucken")
        d.contentWidth = 1040; d.contentHeight = 720
        val header = org.gnome.adw.HeaderBar().apply { showEndTitleButtons = false; showStartTitleButtons = false }
        header.packStart(Button.withLabel(tr("Abbrechen")).apply { onClicked { d.close() } })
        val printBtn = Button.withLabel(tr("Drucken …")).apply { addCssClass("suggested-action") }
        header.packEnd(printBtn)
        val spinner = org.gnome.adw.Spinner().apply { setSizeRequest(16, 16); visible = false }
        header.packEnd(spinner)

        // Gerechnete Bilder (für den Stand von Profil und Kontaktabzug) und deren Quellen
        var pages: List<Pair<PrintSource, Printing.Image>> = emptyList()
        var renderedFor: Triple<String?, RenderingIntent, Boolean>? = null
        var renderedContact = false
        fun items() = if (o.contactSheet) listOf(current) + others else listOf(current)
        fun sources() = items().map { PrintSource(it.doc.width, it.doc.height, it.doc.dpi, it.name) }

        // ---- Vorschau: Papier mit Schatten, darauf dieselbe Zeichnung wie im Druck
        val preview = DrawingArea().apply { hexpand = true; vexpand = true; setSizeRequest(480, 480) }
        preview.setDrawFunc { _, cr, w, h ->
            val src = sources()
            val (pw, ph) = PrintGeometry.page(o, src.first().w, src.first().h)
            val k = min((w - 48.0) / pw, (h - 48.0) / ph)
            val x0 = (w - pw * k) / 2; val y0 = (h - ph * k) / 2
            cr.setSourceRGB(0.0, 0.0, 0.0)
            for (i in 1..4) { cr.rectangle(x0 + i * 0.5, y0 + i, pw * k, ph * k); }
            cr.setSourceRGB(0.08, 0.08, 0.08); cr.fill()
            cr.rectangle(x0, y0, pw * k, ph * k); cr.setSourceRGB(1.0, 1.0, 1.0); cr.fill()
            cr.save(); cr.translate(x0, y0); cr.scale(k, k)
            val imgs = if (renderedContact == o.contactSheet) pages.map { it.second } else emptyList()
            Printing.drawPage(cr, pw, ph, o, src, imgs)
            cr.restore()
        }

        // ---- Einstellungen
        val body = Box(Orientation.VERTICAL, 18).apply { marginStart = 18; marginEnd = 18; marginTop = 12; marginBottom = 18 }
        var loading = false
        lateinit var update: () -> Unit
        fun set(n: PrintOptions) { if (loading || n == o) return; o = n; update() }

        // Bilder (nur mit mehreren offenen Bildern)
        val contact = SwitchRow().apply { title = tr("Kontaktabzug ({0})", others.size + 1); subtitle = tr("Alle geöffneten Bilder auf einer Seite") }
        val columns = SpinRow.withRange(2.0, 6.0, 1.0).apply { title = tr("Spalten") }
        if (others.isNotEmpty()) body.append(PreferencesGroup().apply { title = tr("Bilder"); add(contact); add(columns) })
        contact.onNotify("active") { _ -> set(o.copy(contactSheet = contact.active)) }
        columns.onNotify("value") { _ -> set(o.copy(columns = columns.value.roundToInt())) }

        // Papier
        val paper = ComboRow().apply { title = tr("Papierformat"); model = StringList(PaperSize.entries.map { it.label }.toTypedArray()) }
        val orient = ComboRow().apply { title = tr("Ausrichtung"); model = StringList(arrayOf(tr("Automatisch"), tr("Hochformat"), tr("Querformat"))) }
        val margin = SpinRow.withRange(0.0, 30.0, 1.0).apply { title = tr("Rand (mm)") }
        body.append(PreferencesGroup().apply { title = tr("Papier"); add(paper); add(orient); add(margin) })
        paper.onNotify("selected") { _ -> set(o.copy(paper = PaperSize.entries[paper.selected])) }
        orient.onNotify("selected") { _ -> set(o.copy(orientation = PrintOrientation.entries[orient.selected])) }
        margin.onNotify("value") { _ -> set(o.copy(marginMm = margin.value.roundToInt().toFloat())) }

        // Größe
        val sizing = ComboRow().apply {
            title = tr("Druckgröße")
            model = StringList(arrayOf(tr("Auf Seite einpassen"), tr("Dokumentauflösung ({0} dpi)", current.doc.dpi.roundToInt())))
        }
        val sizeInfo = ActionRow().apply { title = tr("Im Druck"); addCssClass("property"); useMarkup = false }
        val sizeWarn = ActionRow().apply { useMarkup = false; addCssClass("warning"); activatable = false }
        val sizeGroup = PreferencesGroup().apply { title = tr("Größe"); add(sizing); add(sizeInfo); add(sizeWarn) }
        body.append(sizeGroup)
        sizing.onNotify("selected") { _ -> set(o.copy(sizing = PrintSizing.entries[sizing.selected])) }

        // Farbmanagement
        val found = Printing.printerProfiles().toMutableList()
        val profile = ComboRow().apply { title = tr("Druckerprofil"); useSubtitle = true }
        fun fillProfiles() {
            // Ein gemerktes Profil außerhalb der colord-Ordner (aus einer Datei gewählt) bleibt wählbar
            o.printerIcc?.takeIf { p -> found.none { it.first == p } }?.let { p -> Printing.profile(p)?.let { found += p to it.description.ifBlank { java.io.File(p).name } } }
            loading = true
            try {
                profile.model = StringList((listOf(tr("Drucker verwaltet die Farben (sRGB)")) + found.map { it.second }).toTypedArray())
                profile.selected = found.indexOfFirst { it.first == o.printerIcc } + 1
            } finally { loading = false }
        }
        val intent = ComboRow().apply { title = tr("Rendering Intent"); model = StringList(RenderingIntent.entries.map { it.label }.toTypedArray()) }
        val bpc = SwitchRow().apply { title = tr("Tiefenkompensierung") }
        val colorHint = ActionRow().apply {
            useMarkup = false; activatable = false; addCssClass("dim-label")
            title = tr("Im Druckertreiber das Farbmanagement ausschalten, sonst werden die Farben doppelt umgerechnet.")
        }
        val addIcc = ButtonRow().apply { title = tr("ICC-Profil aus Datei …"); startIconName = "document-open-symbolic" }
        body.append(PreferencesGroup().apply { title = tr("Farbmanagement"); add(profile); add(intent); add(bpc); add(colorHint); add(addIcc) })
        profile.onNotify("selected") { _ -> set(o.copy(printerIcc = found.getOrNull(profile.selected - 1)?.first)) }
        intent.onNotify("selected") { _ -> set(o.copy(intent = RenderingIntent.entries[intent.selected])) }
        bpc.onNotify("active") { _ -> set(o.copy(bpc = bpc.active)) }
        addIcc.onActivated {
            val fd = org.gnome.gtk.FileDialog()
            fd.title = tr("Druckerprofil")
            fd.filters = org.gnome.gio.ListStore<org.gnome.gtk.FileFilter>(org.gnome.gtk.FileFilter.getType()).apply {
                append(org.gnome.gtk.FileFilter().apply { name = tr("ICC-Profile"); addSuffix("icc"); addSuffix("icm") })
            }
            fd.open(window, null) { res ->
                val f = runCatching { fd.openFinish(res) }.getOrNull()?.local() ?: return@open
                val p = Printing.profile(f.path)
                if (p == null || p.colorSpace.trim() != "RGB") {
                    toast(tr("Nur RGB-Druckerprofile lassen sich verwenden."))
                    return@open
                }
                if (found.none { it.first == f.path }) found += f.path to p.description.ifBlank { f.name }
                o = o.copy(printerIcc = f.path)
                fillProfiles(); update()
            }
        }

        // Marken
        val marks = SwitchRow().apply { title = tr("Schnittmarken") }
        val caption = SwitchRow().apply { title = tr("Name, Größe und Auflösung") }
        body.append(PreferencesGroup().apply { title = tr("Marken und Beschriftung"); add(marks); add(caption) })
        marks.onNotify("active") { _ -> set(o.copy(cropMarks = marks.active)) }
        caption.onNotify("active") { _ -> set(o.copy(caption = caption.active)) }

        fun rerender() {
            val key = Triple(o.printerIcc, o.intent, o.bpc)
            if (key == renderedFor && renderedContact == o.contactSheet) return
            renderedFor = key; renderedContact = o.contactSheet
            spinner.visible = true; printBtn.sensitive = false
            val opts = o; val its = items()
            Engine.call({ Printing.render(its, opts) }) { r ->
                // Nur übernehmen, wenn inzwischen nichts anderes angefordert wurde
                if (renderedFor == Triple(opts.printerIcc, opts.intent, opts.bpc) && renderedContact == opts.contactSheet) {
                    r.onSuccess { pages = it }.onFailure { toast(tr("Zu wenig Speicher für den Druck.")) }
                    spinner.visible = false; printBtn.sensitive = r.isSuccess
                    preview.queueDraw()
                }
            }
        }

        update = {
            loading = true
            try {
                contact.active = o.contactSheet
                columns.value = o.columns.toDouble(); columns.visible = o.contactSheet
                paper.selected = o.paper.ordinal; orient.selected = o.orientation.ordinal; margin.value = o.marginMm.toDouble()
                sizing.selected = o.sizing.ordinal
                intent.selected = o.intent.ordinal; bpc.active = o.bpc
                val icc = o.printerIcc != null
                intent.visible = icc; bpc.visible = icc; colorHint.visible = icc
                marks.active = o.cropMarks; caption.active = o.caption
                caption.title = if (o.contactSheet && others.isNotEmpty()) tr("Bildanzahl unten") else tr("Name, Größe und Auflösung")
            } finally { loading = false }
            sizeGroup.visible = !o.contactSheet
            val src = sources()
            val (pw, ph) = PrintGeometry.page(o, src.first().w, src.first().h)
            PrintGeometry.place(o, pw, ph, src).firstOrNull()?.let { p ->
                sizeInfo.subtitle = Printing.sizeText(p) + " · " + p.ppi.roundToInt() + " ppi"
                val warn = when {
                    p.shrunk -> tr("Passt bei dieser Auflösung nicht aufs Papier – wird verkleinert.")
                    p.ppi < 150f -> tr("Nur {0} ppi im Druck – das Bild kann unscharf wirken.", p.ppi.roundToInt())
                    else -> null
                }
                sizeWarn.visible = warn != null; sizeWarn.title = warn ?: ""
            }
            Printing.profileProblem(o)?.let { toast(it) }
            Settings.printOptions = o
            preview.queueDraw()
            rerender()
        }

        fillProfiles()
        update()

        printBtn.onClicked {
            val opts = o; val ps = pages
            d.close()
            Printing.print(window, current.name.substringBeforeLast('.'), opts, ps, pdf)
        }

        val side = org.gnome.gtk.ScrolledWindow().apply {
            setPolicy(org.gnome.gtk.PolicyType.NEVER, org.gnome.gtk.PolicyType.AUTOMATIC)
            setSizeRequest(400, -1)
            child = body
        }
        val content = Box(Orientation.HORIZONTAL, 0).apply {
            append(Box(Orientation.VERTICAL, 0).apply { addCssClass("gallery-preview"); hexpand = true; append(preview) })
            append(org.gnome.gtk.Separator(Orientation.VERTICAL))
            append(side)
        }
        toasts.child = org.gnome.adw.ToolbarView().apply { addTopBar(header); this.content = content }
        d.child = toasts
        d.present(window)
        // Tests: gleich „drucken“ (in die PDF-Datei), sobald die Bilder gerechnet sind
        if (pdf != null) {
            fun tryPrint(n: Int) { org.gnome.glib.GLib.timeoutAddOnce(300) { if (printBtn.sensitive || n > 40) printBtn.emitClicked() else tryPrint(n + 1) } }
            tryPrint(0)
        }
    }
}
