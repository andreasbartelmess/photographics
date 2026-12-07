package de.photographics.gnome

import de.photographics.core.actions.ActionSet
import de.photographics.core.actions.Atn
import de.photographics.core.actions.PgAction
import de.photographics.core.tr
import org.gnome.gtk.Align
import org.gnome.gtk.Box
import org.gnome.gtk.Button
import org.gnome.gtk.Label
import org.gnome.gtk.ListBox
import org.gnome.gtk.ListBoxRow
import org.gnome.gtk.Orientation
import org.gnome.gtk.PolicyType
import org.gnome.gtk.Popover
import org.gnome.gtk.ScrolledWindow
import org.gnome.gtk.SelectionMode
import org.gnome.gtk.ToggleButton
import org.gnome.gtk.Widget
import java.io.File

/**
 * Aktionen-Bedienfeld wie in Photoshop: Sätze mit Aktionen, Aufnahme (roter Punkt), Abspielen,
 * Bearbeiten im Knoteneditor, Photoshop-Aktionen (.atn) laden und sichern, Stapelverarbeitung.
 */
class ActionsPanel(private val c: Controller, private val window: () -> org.gnome.gtk.Window, private val toast: (String) -> Unit,
                   private val openImages: () -> List<ExportDialog.BatchItem>) {
    private val list = ListBox().apply { selectionMode = SelectionMode.SINGLE; addCssClass("navigation-sidebar") }
    private val recordBtn = ToggleButton().apply { iconName = "media-record-symbolic"; addCssClass("flat"); tooltipText = tr("Aufnahme starten") }
    private val playBtn = Button.fromIconName("media-playback-start-symbolic").apply { addCssClass("flat"); tooltipText = tr("Auswahl abspielen") }
    private val editBtn = Button.fromIconName("document-edit-symbolic").apply { addCssClass("flat"); tooltipText = tr("Im Knoteneditor bearbeiten") }
    private val status = Label("").apply { xalign = 0f; addCssClass("caption"); addCssClass("error"); visible = false; marginStart = 12; marginBottom = 4 }
    val widget: Widget

    /** Zeile → (Satz, Aktion); Satzüberschriften haben Aktion -1. */
    private val rows = ArrayList<Pair<Int, Int>>()
    private var selected: Pair<Int, Int>? = null
    /** Aktion, in die gerade aufgenommen wird. */
    private var recordTarget: Pair<Int, Int>? = null
    private var updating = false

    init {
        val bar = Box(Orientation.HORIZONTAL, 0).apply { marginStart = 6; marginEnd = 6; marginTop = 4 }
        bar.append(recordBtn); bar.append(playBtn)
        bar.append(Button.fromIconName("list-add-symbolic").apply { addCssClass("flat"); tooltipText = tr("Neue Aktion"); onClicked { newAction() } })
        bar.append(editBtn)
        bar.append(Box(Orientation.HORIZONTAL, 0).apply { hexpand = true })
        bar.append(menuButton())

        list.onRowSelected { row -> if (!updating) selected = row?.let { r -> rows.getOrNull(r.index) }?.takeIf { it.second >= 0 }; updateButtons() }
        list.onRowActivated { row -> row?.let { r -> rows.getOrNull(r.index) }?.takeIf { it.second >= 0 }?.let { play(it) } }
        playBtn.onClicked { selected?.let { play(it) } }
        editBtn.onClicked { selected?.let { edit(it) } }
        recordBtn.onToggled { if (!updating) { if (recordBtn.active) startRecording() else stopRecording() } }

        val box = Box(Orientation.VERTICAL, 0)
        box.append(bar)
        box.append(status)
        box.append(ScrolledWindow().apply { setPolicy(PolicyType.NEVER, PolicyType.AUTOMATIC); vexpand = true; marginStart = 6; marginEnd = 6; child = list })
        widget = box
        val l = { refresh() }
        ActionStore.listen(l)
        widget.onDestroy { ActionStore.unlisten(l) }
        refresh()
    }

    private fun current(): PgAction? = selected?.let { (s, a) -> ActionStore.sets.getOrNull(s)?.actions?.getOrNull(a) }

    private fun refresh() {
        updating = true
        try {
            list.removeAll(); rows.clear()
            for ((si, set) in ActionStore.sets.withIndex()) {
                rows += si to -1
                list.append(ListBoxRow().apply {
                    selectable = false; activatable = false
                    child = Label(set.name).apply { xalign = 0f; addCssClass("heading"); marginStart = 4; marginTop = 8; marginBottom = 2; ellipsize = org.gnome.pango.EllipsizeMode.END }
                })
                for ((ai, a) in set.actions.withIndex()) {
                    rows += si to ai
                    list.append(actionRow(a, si to ai == recordTarget))
                }
            }
            selected?.let { sel -> rows.indexOf(sel).takeIf { it >= 0 }?.let { i -> list.getRowAtIndex(i)?.let { list.selectRow(it) } } ?: run { selected = null } }
        } finally { updating = false }
        updateButtons()
    }

    private fun actionRow(a: PgAction, recordingHere: Boolean) = ListBoxRow().apply {
        val b = Box(Orientation.HORIZONTAL, 8).apply { marginStart = 6; marginTop = 4; marginBottom = 4 }
        // Farbpunkt wie Photoshops Schalterfarbe
        val color = PgAction.COLORS.getOrElse(a.color) { 0 }
        b.append(org.gnome.gtk.DrawingArea().apply {
            setSizeRequest(10, 10); valign = Align.CENTER
            setDrawFunc { _, cr, w, h ->
                if (color != 0) {
                    cr.setSourceRGB(((color shr 16) and 255) / 255.0, ((color shr 8) and 255) / 255.0, (color and 255) / 255.0)
                    cr.arc(w / 2.0, h / 2.0, minOf(w, h) / 2.0, 0.0, Math.PI * 2); cr.fill()
                }
            }
        })
        val texts = Box(Orientation.VERTICAL, 0).apply { hexpand = true }
        texts.append(Label(a.name).apply { xalign = 0f; ellipsize = org.gnome.pango.EllipsizeMode.END })
        val chain = a.chain()
        val sub = when {
            recordingHere -> tr("Aufnahme läuft …")
            chain != null -> chain.filter { it.step.command != de.photographics.core.actions.ActionCommands.RESULT }
                .let { c -> if (c.isEmpty()) tr("Leer") else c.joinToString(" › ") { de.photographics.core.actions.ActionCommands.brief(it.step) } }
            else -> tr("Graph · {0} Knoten", a.nodes.size - 1)
        }
        texts.append(Label(sub).apply { xalign = 0f; addCssClass("caption"); addCssClass("dim-label"); ellipsize = org.gnome.pango.EllipsizeMode.END; if (recordingHere) addCssClass("error") })
        b.append(texts)
        child = b
    }

    private fun updateButtons() {
        val has = current() != null
        playBtn.sensitive = has && c.session != null && !c.recording
        editBtn.sensitive = has
    }

    // ------------------------------------------------------------ Abspielen

    /** Abspielen auf dem offenen Bild; fehlt ein Zielordner für Exporte, erst danach fragen. */
    fun play(at: Pair<Int, Int>) {
        val a = ActionStore.sets.getOrNull(at.first)?.actions?.getOrNull(at.second) ?: return
        val s = c.session ?: run { toast(tr("Zuerst ein Bild öffnen.")); return }
        if (c.recording) { toast(tr("Während einer Aufnahme lässt sich keine Aktion abspielen.")); return }
        val dir = s.file?.parentFile
        if (ActionFiles.needsFolder(a) && dir == null) {
            chooseFolder { f -> run(a, f) }
        } else run(a, dir)
    }

    private fun run(a: PgAction, folder: File?) {
        c.playAction(a, folder) { exports, warnings ->
            val msg = buildList {
                if (exports > 0) add(if (exports == 1) tr("1 Datei exportiert") else tr("{0} Dateien exportiert", exports))
                addAll(warnings.take(2))
            }
            toast(msg.joinToString(" · ").ifBlank { tr("Aktion „{0}“ ausgeführt", a.name) })
        }
    }

    private fun chooseFolder(then: (File) -> Unit) {
        val fd = org.gnome.gtk.FileDialog()
        fd.title = tr("Zielordner für die Exporte")
        fd.selectFolder(window(), null) { res -> runCatching { fd.selectFolderFinish(res) }.getOrNull()?.local()?.let(then) }
    }

    // ------------------------------------------------------------ Aufnahme

    private fun startRecording() {
        if (c.session == null) { setRecordButton(false); toast(tr("Zuerst ein Bild öffnen.")); return }
        // In die gewählte Aktion aufnehmen (wie Photoshop) oder in eine neue
        val target = selected?.takeIf { current() != null } ?: run {
            val set = selected?.first ?: 0
            ActionStore.add(set, PgAction.empty(ActionStore.freeName(tr("Aktion"))))
            val si = set.coerceIn(0, ActionStore.sets.size - 1)
            si to ActionStore.sets[si].actions.size - 1
        }
        recordTarget = target; selected = target
        c.startRecording()
        recordBtn.tooltipText = tr("Aufnahme beenden")
        recordBtn.addCssClass("destructive-action")
        status.label = tr("● Aufnahme: jede Bearbeitung wird zum Schritt"); status.visible = true
        refresh()
        // Zur aufnehmenden Aktion scrollen, Schrittzahl laufend zeigen
        rows.indexOf(target).takeIf { it >= 0 }?.let { list.getRowAtIndex(it)?.grabFocus() }
        org.gnome.glib.GLib.timeoutAdd(0, 500) {
            if (recordTarget == null) return@timeoutAdd false
            c.recordedCount { n -> if (recordTarget != null) status.label = if (n == 0) tr("● Aufnahme: jede Bearbeitung wird zum Schritt") else if (n == 1) tr("● Aufnahme: 1 Schritt") else tr("● Aufnahme: {0} Schritte", n) }
            true
        }
    }

    private fun stopRecording() {
        val target = recordTarget ?: return
        recordTarget = null
        recordBtn.tooltipText = tr("Aufnahme starten"); recordBtn.removeCssClass("destructive-action")
        status.visible = false
        c.stopRecording { steps ->
            val a = ActionStore.sets.getOrNull(target.first)?.actions?.getOrNull(target.second)
            if (a != null && steps.isNotEmpty()) ActionStore.replace(target.first, target.second, steps.fold(a) { acc, s -> acc.append(s) })
            toast(if (steps.isEmpty()) tr("Keine Schritte aufgenommen") else tr("{0} Schritte aufgenommen", steps.size))
            refresh()
        }
    }

    private fun setRecordButton(on: Boolean) { updating = true; recordBtn.active = on; updating = false }

    // ------------------------------------------------------------ Verwalten

    private fun newAction() {
        val set = selected?.first ?: 0
        ActionStore.add(set, PgAction.empty(ActionStore.freeName(tr("Aktion"))))
        val si = set.coerceIn(0, ActionStore.sets.size - 1)
        selected = si to ActionStore.sets[si].actions.size - 1
        refresh()
        selected?.let { edit(it) }
    }

    fun edit(at: Pair<Int, Int>) {
        val a = ActionStore.sets.getOrNull(at.first)?.actions?.getOrNull(at.second) ?: return
        NodeEditor.show(window(), c, a) { changed -> ActionStore.replace(at.first, at.second, changed) }
    }

    private fun menuButton(): Widget {
        val pop = Popover()
        val items = Box(Orientation.VERTICAL, 0)
        fun item(label: String, act: () -> Unit) = items.append(Button.withLabel(label).apply {
            addCssClass("flat"); (child as? Label)?.xalign = 0f
            onClicked { pop.popdown(); act() }
        })
        fun sep() = items.append(org.gnome.gtk.Separator(Orientation.HORIZONTAL).apply { marginTop = 4; marginBottom = 4 })
        item(tr("Aktion aus Protokoll")) { fromHistory() }
        item(tr("Duplizieren")) { current()?.let { a -> ActionStore.add(selected!!.first, a.copy(name = ActionStore.freeName(tr("{0} Kopie", a.name)))) } }
        item(tr("Umbenennen …")) { current()?.let { a -> askName(tr("Aktion umbenennen"), a.name) { n -> ActionStore.replace(selected!!.first, selected!!.second, a.copy(name = n)) } } }
        item(tr("Farbe ändern")) { current()?.let { a -> ActionStore.replace(selected!!.first, selected!!.second, a.copy(color = (a.color + 1) % PgAction.COLORS.size)) } }
        item(tr("Löschen")) { selected?.let { (s, i) -> ActionStore.remove(s, i); selected = null } }
        sep()
        item(tr("Neuer Satz …")) { askName(tr("Neuer Satz"), tr("Eigene Aktionen")) { n -> ActionStore.update { it + ActionSet(n) } } }
        item(tr("Standardaktionen wiederherstellen")) {
            ActionStore.update { sets -> sets + de.photographics.core.actions.ActionDefaults.sets().map { it.copy(name = ActionStore.freeSetName(it.name)) } }
        }
        sep()
        item(tr("Photoshop-Aktionen laden (.atn) …")) { importAtn() }
        item(tr("Satz als Photoshop-Aktionen sichern (.atn) …")) { exportAtn() }
        sep()
        item(tr("Stapelverarbeitung …")) { BatchActionDialog.show(window(), current(), openImages(), toast) }
        pop.child = items
        return org.gnome.gtk.MenuButton().apply { iconName = "view-more-symbolic"; addCssClass("flat"); popover = pop; tooltipText = tr("Weitere Optionen") }
    }

    private fun fromHistory() {
        if (c.session == null) return
        c.historySteps { steps ->
            if (steps.isEmpty()) { toast(tr("Im Protokoll stehen keine Schritte, die sich als Aktion speichern lassen.")); return@historySteps }
            val set = selected?.first ?: 0
            ActionStore.add(set, steps.fold(PgAction.empty(ActionStore.freeName(tr("Aus Protokoll")))) { a, s -> a.append(s) })
            toast(tr("Aktion mit {0} Schritten angelegt", steps.size))
        }
    }

    private fun importAtn() {
        val fd = org.gnome.gtk.FileDialog()
        fd.title = tr("Photoshop-Aktionen laden")
        fd.filters = org.gnome.gio.ListStore<org.gnome.gtk.FileFilter>(org.gnome.gtk.FileFilter.getType()).apply {
            append(org.gnome.gtk.FileFilter().apply { name = tr("Photoshop-Aktionen"); addSuffix("atn") })
        }
        fd.open(window(), null) { res ->
            val f = runCatching { fd.openFinish(res) }.getOrNull()?.local() ?: return@open
            Engine.call({ Atn.import(Atn.read(f.readBytes())) }) { r ->
                r.onSuccess { imp ->
                    ActionStore.update { it + imp.set.copy(name = ActionStore.freeSetName(imp.set.name)) }
                    toast(if (imp.unsupported.isEmpty()) tr("„{0}“ geladen: {1} Aktionen", imp.set.name, imp.set.actions.size)
                        else tr("„{0}“ geladen – {1} Photoshop-Schritte bleiben erhalten, tun hier aber nichts", imp.set.name, imp.unsupported.size))
                }.onFailure { e -> toast(tr("Aktionsdatei nicht lesbar: {0}", e.message ?: "")) }
            }
        }
    }

    private fun exportAtn() {
        val si = selected?.first ?: 0
        val set = ActionStore.sets.getOrNull(si) ?: return
        val fd = org.gnome.gtk.FileDialog()
        fd.title = tr("Als Photoshop-Aktionen sichern")
        fd.initialName = set.name.replace('/', '_') + ".atn"
        fd.save(window(), null) { res ->
            val g = runCatching { fd.saveFinish(res) }.getOrNull()?.local() ?: return@save
            val f = if (g.extension.lowercase() == "atn") g else File(g.path + ".atn")
            Engine.call({ Atn.export(set).also { f.writeBytes(it.bytes) } }) { r ->
                r.onSuccess { ex ->
                    toast(if (ex.skipped.isEmpty()) tr("Gesichert: {0}", f.name) else tr("Gesichert – ohne Entsprechung in Photoshop ausgelassen: {0}", ex.skipped.take(3).joinToString()))
                }.onFailure { e -> toast(tr("Sichern fehlgeschlagen: {0}", e.message ?: "")) }
            }
        }
    }

    private fun askName(title: String, start: String, then: (String) -> Unit) {
        val d = org.gnome.adw.AlertDialog(title, null)
        val e = org.gnome.gtk.Entry().apply { text = start; activatesDefault = true }
        d.extraChild = e
        d.addResponse("cancel", tr("Abbrechen")); d.addResponse("ok", tr("OK"))
        d.setResponseAppearance("ok", org.gnome.adw.ResponseAppearance.SUGGESTED)
        d.defaultResponse = "ok"; d.closeResponse = "cancel"
        d.onResponse(null) { id -> val n = e.text.toString().trim(); if (id == "ok" && n.isNotEmpty()) then(n) }
        d.present(window())
    }

    /** Für Tests: Aktion [name] abspielen. */
    fun debugPlay(name: String) {
        for ((si, s) in ActionStore.sets.withIndex()) for ((ai, a) in s.actions.withIndex()) if (a.name == name) { selected = si to ai; play(si to ai); return }
    }

    fun debugEdit(name: String) {
        for ((si, s) in ActionStore.sets.withIndex()) for ((ai, a) in s.actions.withIndex()) if (a.name == name) { selected = si to ai; refresh(); edit(si to ai); return }
    }

    fun debugRecord(on: Boolean) { setRecordButton(on); if (on) startRecording() else stopRecording() }
}
