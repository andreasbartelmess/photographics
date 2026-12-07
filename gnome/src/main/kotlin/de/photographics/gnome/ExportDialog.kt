package de.photographics.gnome

import de.photographics.core.export.ExportFormat
import de.photographics.core.export.ExportPreset
import de.photographics.core.export.fileName
import de.photographics.core.tr
import org.gnome.adw.ActionRow
import org.gnome.adw.ButtonRow
import org.gnome.adw.ComboRow
import org.gnome.adw.EntryRow
import org.gnome.adw.PreferencesGroup
import org.gnome.adw.SpinRow
import org.gnome.adw.SwitchRow
import org.gnome.gtk.Box
import org.gnome.gtk.Button
import org.gnome.gtk.Orientation
import org.gnome.gtk.StringList
import org.gnome.gtk.Widget
import java.io.File

/**
 * Exportieren wie auf Android: Vorgaben (mitgelieferte und eigene), Format, Qualität, Größe über
 * die lange Kante oder Prozent, sRGB und ein Zusatz am Dateinamen. Dieselben Vorgaben nutzt der
 * Stapelexport.
 */
object ExportDialog {
    private fun markup(t: String) = org.gnome.glib.GLib.markupEscapeText(t, -1)

    /** Alle Vorgaben: mitgelieferte (mit schreibbarem Format) und eigene. */
    fun presets(): List<ExportPreset> = ExportPreset.builtIns.filter { FileIO.canWrite(it.format) } + Settings.exportPresets

    private fun formats() = ExportFormat.entries.filter { FileIO.canWrite(it) }

    /**
     * Einstellungen für ein Bild [docW]×[docH]; „Exportieren …“ gibt die gewählte Vorgabe an [onOk]
     * (danach fragt das Fenster nach dem Speicherort).
     */
    fun show(parent: Widget, docW: Int, docH: Int, onOk: (ExportPreset) -> Unit) {
        val d = org.gnome.adw.Dialog()
        d.title = tr("Exportieren als")
        d.contentWidth = 480
        val header = org.gnome.adw.HeaderBar().apply { showEndTitleButtons = false; showStartTitleButtons = false }
        header.packStart(Button.withLabel(tr("Abbrechen")).apply { onClicked { d.close() } })
        val ok = Button.withLabel(tr("Exportieren …")).apply { addCssClass("suggested-action") }
        header.packEnd(ok)
        val ed = Editor(docW, docH, Settings.exportSpec, onPresetsChanged = null)
        ok.onClicked {
            val spec = ed.spec()
            Settings.exportSpec = spec
            d.close()
            onOk(spec)
        }
        val body = Box(Orientation.VERTICAL, 18).apply { marginStart = 18; marginEnd = 18; marginTop = 6; marginBottom = 18 }
        for (g in ed.groups) body.append(g)
        d.child = org.gnome.adw.ToolbarView().apply {
            addTopBar(header)
            content = org.gnome.gtk.ScrolledWindow().apply {
                setPolicy(org.gnome.gtk.PolicyType.NEVER, org.gnome.gtk.PolicyType.AUTOMATIC)
                propagateNaturalHeight = true
                child = body
            }
        }
        d.present(parent)
    }

    /**
     * Regler für eine Vorgabe. Wählt man eine Vorgabe, übernehmen die Regler ihre Werte; ändert man
     * einen Regler, springt die Auswahl auf die passende Vorgabe oder „Eigene Einstellungen“.
     * [docW]/[docH] = 0: ohne Ergebniszeile (Stapelexport, Bilder unterschiedlich groß).
     */
    class Editor(private val docW: Int, private val docH: Int, start: ExportPreset, onPresetsChanged: (() -> Unit)?) {
        private var all = presets()
        private val presetRow = ComboRow().apply { title = tr("Vorgabe") }
        private val formatList = formats()
        private val format = ComboRow().apply { title = tr("Format"); model = StringList(formatList.map { it.label }.toTypedArray()) }
        private val quality = SpinRow.withRange(1.0, 100.0, 1.0).apply { title = tr("Qualität") }
        private val srgb = SwitchRow().apply {
            title = tr("In sRGB umwandeln")
            subtitle = tr("Für Web und Geräte ohne Farbmanagement")
        }
        private val sizeMode = ComboRow().apply { title = tr("Skalieren nach"); model = StringList(arrayOf(tr("Lange Kante (px)"), tr("Prozent"))) }
        private val sizeValue = SpinRow.withRange(1.0, 60000.0, 1.0).apply { title = tr("Lange Kante (px)") }
        private val result = ActionRow().apply { title = tr("Ergebnis"); addCssClass("property"); visible = docW > 0 }
        private val suffix = EntryRow().apply { title = tr("Zusatz am Dateinamen") }
        private val note = ActionRow().apply {
            useMarkup = false
            title = tr("JPEG kennt keine Transparenz – sie wird auf Weiß reduziert.")
            addCssClass("dim-label")
            activatable = false
        }
        private val deleteBtn = Button.fromIconName("user-trash-symbolic").apply { addCssClass("flat"); tooltipText = tr("Vorgabe löschen"); valign = org.gnome.gtk.Align.CENTER }
        private var loading = false
        /** Index in [all] oder -1 = „Eigene Einstellungen“ (dann ist es der letzte Eintrag der Liste). */
        private var current = -1

        val groups: List<PreferencesGroup>

        init {
            val save = Button.fromIconName("document-save-symbolic").apply {
                addCssClass("flat"); tooltipText = tr("Als Vorgabe sichern …"); valign = org.gnome.gtk.Align.CENTER
            }
            presetRow.addSuffix(save); presetRow.addSuffix(deleteBtn)
            save.onClicked { askName(save) { name -> addPreset(name); onPresetsChanged?.invoke() } }
            deleteBtn.onClicked {
                val p = all.getOrNull(current) ?: return@onClicked
                if (p.builtIn) return@onClicked
                Settings.exportPresets = Settings.exportPresets.filterNot { it.name == p.name && it.sameSettings(p) }
                all = presets(); fillPresets(); select(); onPresetsChanged?.invoke()
            }
            groups = listOf(
                PreferencesGroup().apply { add(presetRow) },
                PreferencesGroup().apply { title = tr("Datei"); add(format); add(quality); add(note); add(srgb); add(suffix) },
                PreferencesGroup().apply { title = tr("Größe"); add(sizeMode); add(sizeValue); add(result) },
            )
            load(start)
            fillPresets(); select()
            presetRow.onNotify("selected") { _ ->
                if (loading) return@onNotify
                all.getOrNull(presetRow.selected)?.let { load(it); current = presetRow.selected; updateDelete() }
            }
            for (w in listOf<org.gnome.gobject.GObject>(format, sizeMode)) w.onNotify("selected") { _ -> changed() }
            quality.onNotify("value") { _ -> changed() }
            sizeValue.onNotify("value") { _ -> changed() }
            srgb.onNotify("active") { _ -> changed() }
            suffix.onChanged { changed() }
        }

        /** Werte von [p] in die Regler. */
        private fun load(p: ExportPreset) {
            loading = true
            try {
                format.selected = formatList.indexOf(p.format).coerceAtLeast(0)
                quality.value = p.quality.toDouble()
                srgb.active = p.srgb
                sizeMode.selected = if (p.longEdge > 0) 0 else 1
                applySizeMode()
                sizeValue.value = (if (p.longEdge > 0) p.longEdge else p.percent).toDouble()
                suffix.text = p.suffix
            } finally { loading = false }
            updateDependent()
        }

        private fun applySizeMode() {
            val px = sizeMode.selected == 0
            sizeValue.title = if (px) tr("Lange Kante (px)") else tr("Prozent")
            sizeValue.adjustment.upper = if (px) 60000.0 else 100.0
            if (px && sizeValue.value < 16 && docW > 0) sizeValue.value = maxOf(docW, docH).toDouble()
        }

        fun spec(): ExportPreset {
            val px = sizeMode.selected == 0
            val v = sizeValue.value.toInt()
            return ExportPreset("", formatList.getOrElse(format.selected) { ExportFormat.JPEG }, quality.value.toInt(),
                if (px) v else 0, if (px) 100 else v.coerceIn(1, 100), srgb.active, suffix.text.toString().trim())
        }

        private fun changed() {
            if (loading) return
            loading = true
            try { applySizeMode() } finally { loading = false }
            updateDependent()
            select()
        }

        private fun updateDependent() {
            val s = spec()
            quality.sensitive = s.format.lossy
            note.visible = s.format == ExportFormat.JPEG
            if (docW > 0) {
                val (w, h) = s.size(docW, docH)
                result.subtitle = "$w × $h px" + if (s.longEdge > 0 && maxOf(docW, docH) <= s.longEdge) "  ·  " + tr("nicht vergrößert") else ""
            }
        }

        private fun fillPresets() {
            loading = true
            try {
                presetRow.model = StringList((all.map { it.name } + tr("Eigene Einstellungen")).toTypedArray())
            } finally { loading = false }
        }

        /** Passende Vorgabe auswählen (oder „Eigene Einstellungen“). */
        private fun select() {
            val s = spec()
            current = all.indexOfFirst { it.sameSettings(s) }
            loading = true
            try { presetRow.selected = if (current >= 0) current else all.size } finally { loading = false }
            updateDelete()
        }

        private fun updateDelete() { deleteBtn.sensitive = all.getOrNull(current)?.builtIn == false }

        private fun addPreset(name: String) {
            val p = spec().copy(name = name)
            Settings.exportPresets = Settings.exportPresets.filterNot { it.name == name } + p
            all = presets(); fillPresets(); select()
        }

        private fun askName(anchor: Widget, then: (String) -> Unit) {
            val d = org.gnome.adw.AlertDialog(tr("Als Vorgabe sichern"), null)
            val e = org.gnome.gtk.Entry().apply { placeholderText = tr("Name"); activatesDefault = true }
            d.extraChild = e
            d.addResponse("cancel", tr("Abbrechen")); d.addResponse("ok", tr("Sichern"))
            d.setResponseAppearance("ok", org.gnome.adw.ResponseAppearance.SUGGESTED)
            d.defaultResponse = "ok"; d.closeResponse = "cancel"
            d.onResponse(null) { id -> val n = e.text.toString().trim(); if (id == "ok" && n.isNotEmpty()) then(n) }
            d.present(anchor)
        }
    }

    // ------------------------------------------------------------ Stapelexport

    /** Ein Bild im Stapel: offene Datei eines Fensters oder Datei auf der Platte. */
    class BatchItem(val name: String, val session: Session?, val file: File?)

    /**
     * Mehrere Bilder mit einer Vorgabe in einen Ordner exportieren. [open] = Bilder der offenen
     * Fenster (auch ungesicherte); weitere Dateien lassen sich hinzufügen.
     */
    fun batch(parent: Widget, open: List<BatchItem>, toast: (String) -> Unit, autoDir: File? = null) {
        val items = ArrayList(open)
        val d = org.gnome.adw.Dialog()
        d.title = tr("Stapelexport")
        d.contentWidth = 520; d.contentHeight = 640
        val header = org.gnome.adw.HeaderBar().apply { showEndTitleButtons = false; showStartTitleButtons = false }
        header.packStart(Button.withLabel(tr("Abbrechen")).apply { onClicked { d.close() } })
        val go = Button.withLabel(tr("Exportieren")).apply { addCssClass("suggested-action") }
        header.packEnd(go)

        val list = PreferencesGroup().apply { title = tr("Bilder") }
        val rows = ArrayList<Widget>()
        val addRow = ButtonRow().apply { title = tr("Dateien hinzufügen …"); startIconName = "list-add-symbolic" }
        lateinit var refresh: () -> Unit
        refresh = {
            for (r in rows) list.remove(r)
            rows.clear()
            if (addRow.parent != null) list.remove(addRow)
            for (it in items.toList()) {
                val row = ActionRow().apply {
                    useMarkup = false
                    title = it.name
                    subtitle = it.file?.parent ?: tr("Geöffnetes Bild")
                    addSuffix(Button.fromIconName("list-remove-symbolic").apply {
                        addCssClass("flat"); valign = org.gnome.gtk.Align.CENTER; tooltipText = tr("Entfernen")
                        onClicked { items.remove(it); refresh() }
                    })
                }
                rows += row; list.add(row)
            }
            list.add(addRow)
            list.description = if (items.isEmpty()) markup(tr("Noch keine Bilder – Dateien hinzufügen oder Bilder öffnen.")) else markup(tr("{0} Bilder", items.size))
            go.sensitive = items.isNotEmpty()
        }
        addRow.onActivated {
            val fd = org.gnome.gtk.FileDialog()
            fd.title = tr("Bilder für den Stapelexport")
            fd.openMultiple(parent.root as? org.gnome.gtk.Window, null) { res ->
                val model = runCatching { fd.openMultipleFinish(res) }.getOrNull() ?: return@openMultiple
                for (i in 0 until model.nItems) {
                    val f = (model.getItem(i) as? org.gnome.gio.File)?.local() ?: continue
                    if (items.none { it.file == f }) items += BatchItem(f.name, null, f)
                }
                refresh()
            }
        }

        val ed = Editor(0, 0, Settings.exportSpec, onPresetsChanged = null)

        var folder: File? = autoDir ?: Settings.batchFolder.takeIf { it.isNotBlank() }?.let(::File)?.takeIf { it.isDirectory }
        val folderRow = ActionRow().apply { title = tr("Zielordner"); useMarkup = false; subtitle = folder?.path ?: tr("Nicht gewählt") }
        folderRow.addSuffix(Button.withLabel(tr("Wählen …")).apply {
            valign = org.gnome.gtk.Align.CENTER
            onClicked {
                val fd = org.gnome.gtk.FileDialog()
                fd.title = tr("Zielordner")
                fd.selectFolder(parent.root as? org.gnome.gtk.Window, null) { res ->
                    val f = runCatching { fd.selectFolderFinish(res) }.getOrNull()?.local() ?: return@selectFolder
                    folder = f; folderRow.subtitle = f.path; Settings.batchFolder = f.path
                }
            }
        })
        val overwrite = SwitchRow().apply { title = tr("Vorhandene Dateien ersetzen"); subtitle = tr("Sonst wird eine Nummer angehängt") }
        val progress = org.gnome.gtk.ProgressBar().apply { showText = true; visible = false; marginTop = 6 }

        val body = Box(Orientation.VERTICAL, 18).apply { marginStart = 18; marginEnd = 18; marginTop = 6; marginBottom = 18 }
        body.append(list)
        for (g in ed.groups) body.append(g)
        body.append(PreferencesGroup().apply { title = tr("Ziel"); add(folderRow); add(overwrite) })
        body.append(progress)
        d.child = org.gnome.adw.ToolbarView().apply {
            addTopBar(header)
            content = org.gnome.gtk.ScrolledWindow().apply { setPolicy(org.gnome.gtk.PolicyType.NEVER, org.gnome.gtk.PolicyType.AUTOMATIC); child = body }
        }
        refresh()

        var cancelled = false
        d.onClosed { cancelled = true }
        go.onClicked {
            val dir = folder
            if (dir == null) { toast(tr("Bitte einen Zielordner wählen.")); return@onClicked }
            val spec = ed.spec()
            Settings.exportSpec = spec
            go.sensitive = false; body.sensitive = false; progress.visible = true; body.sensitive = true
            val jobs = items.toList()
            var done = 0; var failed = 0
            fun target(name: String): File {
                val f = File(dir, spec.fileName(name))
                if (overwrite.active || !f.exists()) return f
                var n = 2
                while (true) {
                    val g = File(dir, f.nameWithoutExtension + "_" + n + "." + f.extension)
                    if (!g.exists()) return g
                    n++
                }
            }
            fun next(i: Int) {
                if (cancelled) return
                if (i >= jobs.size) {
                    toast(if (failed == 0) tr("{0} Bilder exportiert nach {1}", done, dir.name) else tr("{0} exportiert, {1} fehlgeschlagen", done, failed))
                    d.close()
                    return
                }
                val it = jobs[i]
                progress.fraction = i.toDouble() / jobs.size
                progress.text = tr("{0} von {1}: {2}", i + 1, jobs.size, it.name)
                val out = target(it.name)
                // Ein Bild je Engine-Aufruf: dazwischen bleibt das Bearbeiten in den Fenstern möglich
                Engine.call({
                    val doc = it.session?.doc ?: FileIO.open(it.file!!, Settings.workingRgb.profile).doc
                    FileIO.export(doc, out, spec)
                }) { r -> if (r.isSuccess) done++ else failed++; next(i + 1) }
            }
            next(0)
        }
        d.present(parent)
        // Tests: gleich loslegen
        if (autoDir != null) org.gnome.glib.GLib.timeoutAddOnce(800) { go.emitClicked() }
    }
}
