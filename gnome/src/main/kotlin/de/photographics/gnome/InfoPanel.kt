package de.photographics.gnome

import de.photographics.core.color.ReadoutMode
import de.photographics.core.tr
import org.gnome.gtk.Align
import org.gnome.gtk.Box
import org.gnome.gtk.DropDown
import org.gnome.gtk.Grid
import org.gnome.gtk.Label
import org.gnome.gtk.Orientation
import org.gnome.gtk.ScrolledWindow
import org.gnome.gtk.Separator

/**
 * Info-Bedienfeld wie in Photoshop: Farbwerte unter dem Zeiger in zwei wählbaren Anzeigen, Lage des
 * Zeigers und die Farbaufnahmepunkte (#1 … #10). Während eine Einstellungsebene bearbeitet wird,
 * stehen Vorher- und Nachher-Wert nebeneinander („120/135“). Gemessen wird mit dem Aufnahmebereich
 * der Pipette.
 */
class InfoPanel(private val c: Controller, private val canvas: CanvasView) {
    private val mode1 = DropDown.fromStrings(ReadoutMode.entries.map { it.label }.toTypedArray()).apply { selected = Settings.infoMode1.ordinal; hexpand = true }
    private val mode2 = DropDown.fromStrings(ReadoutMode.entries.map { it.label }.toTypedArray()).apply { selected = Settings.infoMode2.ordinal; hexpand = true }
    private val cursorGrid = Grid().apply { columnSpacing = 8; rowSpacing = 2; columnHomogeneous = true }
    private val position = Label("").apply { xalign = 0f; addCssClass("numeric"); addCssClass("dim-label") }
    private val samplerBox = Box(Orientation.VERTICAL, 6)
    private val hint = Label(tr("Mit dem Farbaufnahme-Werkzeug (I) bis zu zehn Messpunkte setzen; Alt+Klick löscht, aus dem Bild ziehen ebenfalls.")).apply {
        wrap = true; xalign = 0f; addCssClass("dim-label"); maxWidthChars = 30; widthChars = 10
    }

    val widget: ScrolledWindow

    private var busy = false
    private var again = false

    init {
        val box = Box(Orientation.VERTICAL, 8).apply { marginStart = 12; marginEnd = 12; marginTop = 8; marginBottom = 8 }
        box.append(Box(Orientation.HORIZONTAL, 8).apply { append(mode1); append(mode2) })
        box.append(cursorGrid)
        box.append(position)
        box.append(Separator(Orientation.HORIZONTAL))
        box.append(samplerBox)
        box.append(hint)
        widget = ScrolledWindow().apply { child = box; vexpand = true; setPolicy(org.gnome.gtk.PolicyType.NEVER, org.gnome.gtk.PolicyType.AUTOMATIC) }
        mode1.onNotify("selected") { _ -> Settings.infoMode1 = ReadoutMode.entries[mode1.selected]; refresh() }
        mode2.onNotify("selected") { _ -> Settings.infoMode2 = ReadoutMode.entries[mode2.selected]; refresh() }
        c.onInfoChanged = { refresh() }
        widget.onMap { refresh() }
        show(null, emptyList())
    }

    /** Neu messen (gedrosselt: höchstens eine Messung gleichzeitig, die letzte Anforderung gewinnt). */
    fun refresh() {
        if (!widget.mapped) return
        if (busy) { again = true; return }
        val st = c.state ?: run { show(null, emptyList()); return }
        busy = true
        val cur = if (canvas.pointerInside) kotlin.math.floor(canvas.pointerDocX).toInt() to kotlin.math.floor(canvas.pointerDocY).toInt() else null
        c.infoSample(cur) { v, samplers ->
            busy = false
            show(v, samplers, cur, st)
            if (again) { again = false; refresh() }
        }
    }

    private fun show(cursor: Pair<Int, Int?>?, samplers: List<Pair<Int, Int?>>, pos: Pair<Int, Int>? = null, st: DocState? = null) {
        val profile = st?.profile
        val m1 = ReadoutMode.entries[mode1.selected]; val m2 = ReadoutMode.entries[mode2.selected]
        // Zeiger: zwei Spalten wie Photoshop
        var ch = cursorGrid.firstChild
        while (ch != null) { val n = ch.nextSibling; cursorGrid.remove(ch); ch = n }
        for ((col, m) in listOf(m1, m2).withIndex()) {
            val vals = cursor?.let { (now, before) -> m.format(before ?: now, profile, before?.let { now }) } ?: m.names().map { it to "" }
            for ((row, nv) in vals.withIndex()) cursorGrid.attach(valueLabel(nv.first, nv.second), col, row, 1, 1)
        }
        position.label = if (pos != null && cursor != null) "X: ${pos.first}   Y: ${pos.second}" else "X: –   Y: –"
        // Messpunkte in der ersten Anzeige
        var sc = samplerBox.firstChild
        while (sc != null) { val n = sc.nextSibling; samplerBox.remove(sc); sc = n }
        for ((i, v) in samplers.withIndex()) {
            val row = Box(Orientation.HORIZONTAL, 8)
            row.append(Label("#${i + 1}").apply { addCssClass("heading"); widthChars = 3; xalign = 0f; valign = Align.START })
            val g = Grid().apply { columnSpacing = 8; columnHomogeneous = true; hexpand = true }
            val (now, before) = v
            m1.format(before ?: now, profile, before?.let { now }).forEachIndexed { k, nv -> g.attach(valueLabel(nv.first, nv.second), k % 3, k / 3, 1, 1) }
            row.append(g)
            samplerBox.append(row)
        }
        samplerBox.visible = samplers.isNotEmpty()
        hint.visible = samplers.isEmpty()
    }

    private fun valueLabel(name: String, value: String) = Box(Orientation.HORIZONTAL, 4).apply {
        append(Label("$name:").apply { addCssClass("dim-label"); xalign = 0f; widthChars = 2 })
        append(Label(value).apply { addCssClass("numeric"); xalign = 0f; hexpand = true; selectable = false })
    }
}
