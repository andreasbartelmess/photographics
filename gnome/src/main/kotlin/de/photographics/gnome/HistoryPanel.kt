package de.photographics.gnome

import de.photographics.core.tr
import org.gnome.gtk.Align
import org.gnome.gtk.Box
import org.gnome.gtk.Button
import org.gnome.gtk.Image
import org.gnome.gtk.Label
import org.gnome.gtk.ListBox
import org.gnome.gtk.ListBoxRow
import org.gnome.gtk.MenuButton
import org.gnome.gtk.Orientation
import org.gnome.gtk.PolicyType
import org.gnome.gtk.Popover
import org.gnome.gtk.ScrolledWindow
import org.gnome.gtk.SelectionMode
import org.gnome.gtk.Separator
import org.gnome.gtk.Widget

/**
 * Protokoll wie auf Android: oben Schnappschüsse (gedrückt halten = Vorher, Menü: als neues Dokument,
 * umbenennen, löschen), darunter alle Schritte. Klick springt zu einem Schritt; spätere bleiben
 * abgeblendet wiederherstellbar, bis etwas Neues bearbeitet wird.
 */
class HistoryPanel(
    private val c: Controller,
    private val parent: () -> Widget,
    private val openDocument: (de.photographics.core.doc.Document, String) -> Unit,
) {
    private val snapList = ListBox().apply { selectionMode = SelectionMode.NONE; addCssClass("navigation-sidebar") }
    private val snapHint = Label(tr("Ein Schnappschuss hält den jetzigen Stand fest – zum Vergleichen oder als neues Dokument.")).apply {
        xalign = 0f; wrap = true; addCssClass("dim-label"); addCssClass("caption"); marginStart = 12; marginEnd = 12; marginBottom = 6
    }
    private val list = ListBox()
    val widget: Widget

    private var steps: List<String> = emptyList()
    private var redo: List<String> = emptyList()
    private var snaps: List<String> = emptyList()
    private var updating = false

    init {
        val head = Box(Orientation.HORIZONTAL, 6).apply { marginStart = 12; marginEnd = 6; marginTop = 6 }
        head.append(Label(tr("Schnappschüsse")).apply { xalign = 0f; hexpand = true; addCssClass("heading") })
        head.append(Button.fromIconName("camera-photo-symbolic").apply {
            addCssClass("flat"); tooltipText = tr("Schnappschuss anlegen"); onClicked { c.takeSnapshot() }
        })
        list.selectionMode = SelectionMode.BROWSE
        list.addCssClass("navigation-sidebar")
        list.onRowSelected { row ->
            if (updating || row == null) return@onRowSelected
            // Zeile 0 = Ausgangszustand, Zeile i = nach Schritt i
            val target = row.index - 1
            if (target != steps.size - 1) c.jumpHistory(target)
        }
        val box = Box(Orientation.VERTICAL, 0)
        box.append(head); box.append(snapHint); box.append(snapList)
        box.append(Separator(Orientation.HORIZONTAL).apply { marginTop = 6 })
        box.append(Label(tr("Schritte")).apply { xalign = 0f; addCssClass("heading"); marginStart = 12; marginTop = 10; marginBottom = 2 })
        box.append(ScrolledWindow().apply {
            setPolicy(PolicyType.NEVER, PolicyType.AUTOMATIC)
            vexpand = true
            // Mindestens ein paar Schritte sichtbar, auch wenn die Ebenen darunter viel Platz wollen
            minContentHeight = 150
            marginStart = 6; marginEnd = 6
            child = list
        })
        widget = box
    }

    fun update(st: DocState) {
        if (st.snapshots != snaps) {
            snaps = st.snapshots
            snapList.removeAll()
            for ((i, n) in snaps.withIndex()) snapList.append(snapRow(i, n))
            snapHint.visible = snaps.isEmpty()
            snapList.visible = snaps.isNotEmpty()
        }
        if (st.history == steps && st.redoHistory == redo) return
        steps = st.history; redo = st.redoHistory
        updating = true
        try {
            list.removeAll()
            list.append(row(tr("Ausgangszustand"), future = false))
            for (e in steps) list.append(row(e, future = false))
            for (e in redo) list.append(row(e, future = true))
            val cur = list.getRowAtIndex(steps.size)
            list.selectRow(cur)
        } finally { updating = false }
    }

    private fun row(text: String, future: Boolean) = ListBoxRow().apply {
        child = Label(text).apply { xalign = 0f; marginStart = 8; marginTop = 4; marginBottom = 4; ellipsize = org.gnome.pango.EllipsizeMode.END }
        if (future) opacity = 0.45
    }

    private fun snapRow(i: Int, name: String) = ListBoxRow().apply {
        activatable = false
        val b = Box(Orientation.HORIZONTAL, 8).apply { marginStart = 6 }
        b.append(Image.fromIconName("camera-photo-symbolic").apply { addCssClass("dim-label") })
        b.append(Label(name).apply { xalign = 0f; hexpand = true; ellipsize = org.gnome.pango.EllipsizeMode.END })
        // Gedrückt halten = dieser Stand statt des aktuellen
        b.append(Button.fromIconName("object-flip-horizontal-symbolic").apply {
            addCssClass("flat"); tooltipText = tr("Vergleichen (gedrückt halten)")
            addController(org.gnome.gtk.GestureClick().apply {
                onPressed { _, _, _ -> c.beginSnapshotCompare(i) }
                onReleased { _, _, _ -> c.endSnapshotCompare() }
                onStopped { c.endSnapshotCompare() }
            })
        })
        val pop = Popover()
        val items = Box(Orientation.VERTICAL, 0)
        fun item(label: String, act: () -> Unit) = items.append(Button.withLabel(label).apply {
            addCssClass("flat"); (child as? Label)?.xalign = 0f
            onClicked { pop.popdown(); act() }
        })
        item(tr("Als neues Dokument öffnen")) { c.snapshotDocument(i, openDocument) }
        item(tr("Umbenennen …")) { rename(i, name) }
        item(tr("Löschen")) { c.deleteSnapshot(i) }
        pop.child = items
        b.append(MenuButton().apply { iconName = "view-more-symbolic"; addCssClass("flat"); popover = pop; tooltipText = tr("Weitere Optionen"); valign = Align.CENTER })
        child = b
    }

    private fun rename(i: Int, old: String) {
        val d = org.gnome.adw.AlertDialog(tr("Schnappschuss umbenennen"), null)
        val e = org.gnome.gtk.Entry().apply { text = old; activatesDefault = true }
        d.extraChild = e
        d.addResponse("cancel", tr("Abbrechen")); d.addResponse("ok", tr("OK"))
        d.setResponseAppearance("ok", org.gnome.adw.ResponseAppearance.SUGGESTED)
        d.defaultResponse = "ok"; d.closeResponse = "cancel"
        d.onResponse(null) { id -> if (id == "ok") c.renameSnapshot(i, e.text.trim()) }
        d.present(parent())
    }
}
