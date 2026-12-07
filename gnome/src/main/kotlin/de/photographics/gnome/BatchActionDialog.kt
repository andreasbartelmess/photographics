package de.photographics.gnome

import de.photographics.core.actions.ActionCommands
import de.photographics.core.actions.ActionException
import de.photographics.core.actions.ActionRunner
import de.photographics.core.actions.PgAction
import de.photographics.core.export.ExportFormat
import de.photographics.core.export.ExportPreset
import de.photographics.core.tr
import org.gnome.adw.ActionRow
import org.gnome.adw.ButtonRow
import org.gnome.adw.ComboRow
import org.gnome.adw.PreferencesGroup
import org.gnome.adw.SwitchRow
import org.gnome.gtk.Box
import org.gnome.gtk.Button
import org.gnome.gtk.Orientation
import org.gnome.gtk.Widget
import java.io.File
import de.photographics.core.editor.Editor as CoreEditor

/**
 * Stapelverarbeitung mit einer Aktion (Photoshop: Datei ▸ Automatisieren ▸ Stapelverarbeitung):
 * Bilder oder ganze Ordner, Aktion, Ziel. Jedes Bild wird einzeln geöffnet, bearbeitet und wieder
 * verworfen; offene Bilder bleiben unverändert (es wird eine Kopie bearbeitet).
 */
object BatchActionDialog {
    private fun markup(t: String) = org.gnome.glib.GLib.markupEscapeText(t, -1)
    private val imageExt = setOf("psd", "psb", "jpg", "jpeg", "png", "webp", "tif", "tiff", "heic", "heif", "avif", "gif", "bmp", "dng", "cr2", "cr3", "nef", "arw", "raf", "orf", "rw2")

    fun show(parent: org.gnome.gtk.Window, initial: PgAction?, open: List<ExportDialog.BatchItem>, toast: (String) -> Unit, autoDir: File? = null) {
        val actions = ActionStore.sets.flatMap { s -> s.actions.map { s.name to it } }
        if (actions.isEmpty()) { toast(tr("Noch keine Aktionen.")); return }
        val items = ArrayList(open)
        val d = org.gnome.adw.Dialog()
        d.title = tr("Stapelverarbeitung")
        d.contentWidth = 560; d.contentHeight = 700
        val header = org.gnome.adw.HeaderBar().apply { showEndTitleButtons = false; showStartTitleButtons = false }
        header.packStart(Button.withLabel(tr("Abbrechen")).apply { onClicked { d.close() } })
        val go = Button.withLabel(tr("Ausführen")).apply { addCssClass("suggested-action") }
        header.packEnd(go)

        // Aktion
        val actionRow = ComboRow().apply {
            title = tr("Aktion")
            model = org.gnome.gtk.StringList(actions.map { (set, a) -> "$set › ${a.name}" }.toTypedArray())
            selected = actions.indexOfFirst { it.second == initial }.coerceAtLeast(0)
        }
        val actionInfo = ActionRow().apply { useMarkup = false; subtitleLines = 2; activatable = false }
        fun action() = actions[actionRow.selected.coerceIn(0, actions.size - 1)].second
        fun updateInfo() {
            val a = action()
            val exports = a.nodes.count { it.step.enabled && it.step.command == ActionCommands.EXPORT }
            actionInfo.title = if (exports > 0) tr("Die Aktion exportiert selbst ({0} Export-Knoten)", exports) else tr("Die Aktion exportiert nichts")
            actionInfo.subtitle = a.chain()?.joinToString(" › ") { ActionCommands.brief(it.step) } ?: tr("Graph · {0} Knoten", a.nodes.size - 1)
        }

        // Bilder
        val list = PreferencesGroup().apply { title = tr("Bilder") }
        val rows = ArrayList<Widget>()
        val addFiles = ButtonRow().apply { title = tr("Dateien hinzufügen …"); startIconName = "list-add-symbolic" }
        val addFolder = ButtonRow().apply { title = tr("Ordner hinzufügen …"); startIconName = "folder-symbolic" }
        lateinit var refresh: () -> Unit
        refresh = {
            for (r in rows) list.remove(r)
            rows.clear()
            if (addFiles.parent != null) { list.remove(addFiles); list.remove(addFolder) }
            for (it in items.take(200)) {
                val row = ActionRow().apply {
                    useMarkup = false; title = it.name; subtitle = it.file?.parent ?: tr("Geöffnetes Bild (eine Kopie wird bearbeitet)")
                    addSuffix(Button.fromIconName("list-remove-symbolic").apply {
                        addCssClass("flat"); valign = org.gnome.gtk.Align.CENTER; tooltipText = tr("Entfernen")
                        onClicked { items.remove(it); refresh() }
                    })
                }
                rows += row; list.add(row)
            }
            if (items.size > 200) ActionRow().apply { title = tr("… und {0} weitere", items.size - 200) }.also { rows += it; list.add(it) }
            list.add(addFiles); list.add(addFolder)
            list.description = markup(when (items.size) { 0 -> tr("Noch keine Bilder."); 1 -> tr("1 Bild"); else -> tr("{0} Bilder", items.size) })
            go.sensitive = items.isNotEmpty()
        }
        addFiles.onActivated {
            val fd = org.gnome.gtk.FileDialog()
            fd.title = tr("Bilder für die Stapelverarbeitung")
            fd.openMultiple(parent, null) { res ->
                val model = runCatching { fd.openMultipleFinish(res) }.getOrNull() ?: return@openMultiple
                for (i in 0 until model.nItems) {
                    val f = (model.getItem(i) as? org.gnome.gio.File)?.local() ?: continue
                    if (items.none { it.file == f }) items += ExportDialog.BatchItem(f.name, null, f)
                }
                refresh()
            }
        }
        addFolder.onActivated {
            val fd = org.gnome.gtk.FileDialog()
            fd.title = tr("Ordner mit Bildern")
            fd.selectFolder(parent, null) { res ->
                val dir = runCatching { fd.selectFolderFinish(res) }.getOrNull()?.local() ?: return@selectFolder
                dir.listFiles { f -> f.isFile && f.extension.lowercase() in imageExt }?.sortedBy { it.name.lowercase() }?.forEach { f ->
                    if (items.none { it.file == f }) items += ExportDialog.BatchItem(f.name, null, f)
                }
                refresh()
            }
        }

        // Ziel
        var folder: File? = autoDir ?: Settings.batchFolder.takeIf { it.isNotBlank() }?.let(::File)?.takeIf { it.isDirectory }
        val folderRow = ActionRow().apply { title = tr("Zielordner"); useMarkup = false; subtitle = folder?.path ?: tr("Nicht gewählt – Exporte gehen neben die Originale") }
        folderRow.addSuffix(Button.withLabel(tr("Wählen …")).apply {
            valign = org.gnome.gtk.Align.CENTER
            onClicked {
                val fd = org.gnome.gtk.FileDialog()
                fd.title = tr("Zielordner")
                fd.selectFolder(parent, null) { res ->
                    val f = runCatching { fd.selectFolderFinish(res) }.getOrNull()?.local() ?: return@selectFolder
                    folder = f; folderRow.subtitle = f.path; Settings.batchFolder = f.path
                }
            }
        })
        val saveResult = SwitchRow().apply { title = tr("Ergebnis zusätzlich sichern"); subtitle = tr("Das Bild am Ende der Aktion als Datei in den Zielordner") }
        val formats = listOf(ExportFormat.JPEG, ExportFormat.PNG, ExportFormat.WEBP)
        val formatRow = ComboRow().apply { title = tr("Format"); model = org.gnome.gtk.StringList(formats.map { it.label }.toTypedArray()) }
        val stopOnError = SwitchRow().apply { title = tr("Bei Fehlern anhalten"); subtitle = tr("Sonst wird das Bild übersprungen und im Bericht genannt") }
        saveResult.onNotify("active") { _ -> formatRow.sensitive = saveResult.active }
        actionRow.onNotify("selected") { _ -> updateInfo(); saveResult.active = action().nodes.none { it.step.enabled && it.step.command == ActionCommands.EXPORT } }

        val progress = org.gnome.gtk.ProgressBar().apply { showText = true; visible = false; marginTop = 6 }
        val body = Box(Orientation.VERTICAL, 18).apply { marginStart = 18; marginEnd = 18; marginTop = 6; marginBottom = 18 }
        body.append(PreferencesGroup().apply { title = tr("Ablauf"); add(actionRow); add(actionInfo) })
        body.append(list)
        body.append(PreferencesGroup().apply { title = tr("Ziel"); add(folderRow); add(saveResult); add(formatRow); add(stopOnError) })
        body.append(progress)
        d.child = org.gnome.adw.ToolbarView().apply {
            addTopBar(header)
            content = org.gnome.gtk.ScrolledWindow().apply { setPolicy(org.gnome.gtk.PolicyType.NEVER, org.gnome.gtk.PolicyType.AUTOMATIC); child = body }
        }
        updateInfo()
        saveResult.active = action().nodes.none { it.step.enabled && it.step.command == ActionCommands.EXPORT }
        formatRow.sensitive = saveResult.active
        refresh()

        var cancelled = false
        d.onClosed { cancelled = true }
        go.onClicked {
            val a = action()
            val dir = folder
            val result = saveResult.active
            if (result && dir == null && items.any { it.file == null }) { toast(tr("Bitte einen Zielordner wählen.")); return@onClicked }
            val resultPreset = ExportPreset("", formats[formatRow.selected.coerceIn(0, formats.size - 1)], Settings.jpegQuality, 0, 100, Settings.exportToSrgb, "")
            go.sensitive = false; progress.visible = true
            val jobs = items.toList()
            var done = 0; var files = 0
            val problems = ArrayList<String>()
            fun next(i: Int) {
                if (cancelled) return
                if (i >= jobs.size) {
                    val msg = if (problems.isEmpty()) (if (done == 1) tr("1 Bild verarbeitet") else tr("{0} Bilder verarbeitet", done)) + " · " + (if (files == 1) tr("1 Datei geschrieben") else tr("{0} Dateien geschrieben", files))
                        else tr("{0} verarbeitet, {1} mit Problemen: {2}", done, problems.size, problems.take(2).joinToString())
                    toast(msg)
                    d.close()
                    return
                }
                val it = jobs[i]
                progress.fraction = i.toDouble() / jobs.size
                progress.text = tr("{0} von {1}: {2}", i + 1, jobs.size, it.name)
                val target = dir ?: it.file?.parentFile
                // Ein Bild je Engine-Aufruf: dazwischen bleibt die Oberfläche bedienbar
                Engine.call({
                    val doc = it.session?.doc?.duplicate() ?: FileIO.open(it.file!!, Settings.workingRgb.profile).doc
                    val ed = CoreEditor(doc)
                    val host = ActionFiles.host(it.name, target, i + 1) { files++ }
                    val r = ActionRunner.run(a, ed, host, { cancelled })
                    if (result && target != null) host.export(ed.doc, resultPreset, "", it.name.substringBeforeLast('.'))
                    r.warnings
                }) { r ->
                    r.onSuccess { w -> done++; if (w.isNotEmpty()) problems += "${it.name}: ${w.first()}" }
                        .onFailure { e -> problems += "${it.name}: ${(e as? ActionException)?.message ?: e.message ?: e.toString()}" }
                    if (r.isFailure && stopOnError.active) {
                        toast(tr("Angehalten bei {0}: {1}", it.name, r.exceptionOrNull()?.message ?: ""))
                        d.close()
                    } else next(i + 1)
                }
            }
            next(0)
        }
        d.present(parent)
        if (autoDir != null) org.gnome.glib.GLib.timeoutAddOnce(800) { go.emitClicked() }
    }
}
