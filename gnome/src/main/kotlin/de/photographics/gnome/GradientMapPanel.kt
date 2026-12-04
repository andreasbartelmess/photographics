package de.photographics.gnome

import de.photographics.core.adjust.GradientColorStop
import de.photographics.core.adjust.GradientMapAdj
import de.photographics.core.adjust.GradientMethod
import de.photographics.core.adjust.GradientOpacityStop
import de.photographics.core.tr
import org.gnome.gdk.RGBA
import org.gnome.gtk.Adjustment as GtkAdjustment
import org.gnome.gtk.Align
import org.gnome.gtk.Box
import org.gnome.gtk.Button
import org.gnome.gtk.CheckButton
import org.gnome.gtk.ColorDialog
import org.gnome.gtk.ColorDialogButton
import org.gnome.gtk.DropDown
import org.gnome.gtk.GestureDrag
import org.gnome.gtk.Label
import org.gnome.gtk.Orientation
import org.gnome.gtk.Scale
import org.gnome.gtk.Snapshot
import org.gnome.gtk.SpinButton
import org.gnome.gtk.Widget
import java.lang.foreign.MemorySegment
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Bedienfeld Verlaufsumsetzung wie in Photoshop: Vorgaben, Verlaufsbalken mit Farbunterbrechungen
 * (anklicken wählt, ziehen verschiebt, unter dem Balken klicken fügt hinzu, nach unten wegziehen löscht),
 * Farbe/Position/Mittelpunkt der gewählten Unterbrechung, Methode, Glättung, Dithern, Umkehren.
 * Mit [withOpacity] (Verlaufsfüllung) zusätzlich Deckkraftunterbrechungen über dem Balken.
 */
class GradientMapPanel(start: GradientMapAdj, content: Box, private val withOpacity: Boolean = false, private val onChange: (GradientMapAdj) -> Unit) {
    private var cur = start.copy(stops = start.stops.sortedBy { it.location }.ifEmpty { GradientMapAdj().stops },
        opacityStops = start.opacityStops.sortedBy { it.location }.ifEmpty { GradientMapAdj().opacityStops })
    private var sel = 0
    /** Gewählt ist eine Deckkraftunterbrechung (sonst eine Farbunterbrechung). */
    private var selOpacity = false
    private var updating = false
    private val opacityAdj = GtkAdjustment(100.0, 0.0, 100.0, 1.0, 10.0, 0.0)
    private val opacitySpin = SpinButton(opacityAdj, 1.0, 0)
    private val opacityLabel = Label(tr("Deckkraft")).apply { addCssClass("dim-label") }

    private val bar = GradientStopsBar()
    private val colorBtn = ColorDialogButton(ColorDialog().apply { withAlpha = false })
    private val locAdj = GtkAdjustment(0.0, 0.0, 100.0, 1.0, 10.0, 0.0)
    private val midAdj = GtkAdjustment(50.0, 5.0, 95.0, 1.0, 10.0, 0.0)
    private val midSpin = SpinButton(midAdj, 1.0, 0)
    private val delBtn = Button.fromIconName("user-trash-symbolic").apply { tooltipText = tr("Unterbrechung löschen") }
    private val methodBox = DropDown.fromStrings(GradientMethod.entries.map { it.label }.toTypedArray())
    private val smoothAdj = GtkAdjustment(100.0, 0.0, 100.0, 1.0, 10.0, 0.0)
    private val smoothRow = Box(Orientation.VERTICAL, 2)
    private val dither = CheckButton.withLabel(tr("Dithern"))
    private val reverse = CheckButton.withLabel(tr("Umkehren"))

    init {
        val presets = PRESETS
        val presetBox = DropDown.fromStrings((listOf(tr("Vorgabe wählen …")) + presets.map { it.first }).toTypedArray())
        presetBox.onNotify("selected") { _ ->
            val i = presetBox.selected - 1
            if (i < 0 || updating) return@onNotify
            cur = cur.copy(stops = presets[i].second, name = presets[i].first); sel = 0; selOpacity = false
            showValues(); publish()
        }
        content.append(presetBox)

        bar.showOpacity = withOpacity
        bar.onSelect = { op, i -> selOpacity = op; sel = i; showValues() }
        bar.onMove = { op, i, loc ->
            if (op) {
                val moved = cur.opacityStops[i].copy(location = loc)
                val list = cur.opacityStops.toMutableList().also { it[i] = moved }.sortedBy { it.location }
                sel = list.indexOf(moved); cur = cur.copy(opacityStops = list)
            } else {
                val moved = cur.stops[i].copy(location = loc)
                val list = cur.stops.toMutableList().also { it[i] = moved }.sortedBy { it.location }
                sel = list.indexOf(moved); cur = cur.copy(stops = list)
            }
            selOpacity = op; showValues(); publish()
            sel
        }
        bar.onAdd = { op, loc ->
            if (op) {
                val s = GradientOpacityStop(loc, 50, (cur.copy(reverse = false, method = GradientMethod.CLASSIC).opacityAt(loc / 4096.0) * 100).roundToInt())
                val list = (cur.opacityStops + s).sortedBy { it.location }
                sel = list.indexOf(s); cur = cur.copy(opacityStops = list)
            } else {
                val col = cur.copy(reverse = false).colorAt(loc / 4096.0)
                val s = GradientColorStop(loc, 50, col)
                val list = (cur.stops + s).sortedBy { it.location }
                sel = list.indexOf(s); cur = cur.copy(stops = list)
            }
            selOpacity = op; showValues(); publish()
        }
        bar.onDelete = { op, i -> selOpacity = op; deleteStop(i) }
        content.append(bar)

        val stopRow = Box(Orientation.HORIZONTAL, 6)
        stopRow.append(colorBtn.apply { tooltipText = tr("Farbe der Unterbrechung") })
        stopRow.append(opacityLabel)
        stopRow.append(opacitySpin.apply { widthChars = 3; tooltipText = tr("Deckkraft der Unterbrechung (%)") })
        stopRow.append(Label(tr("Position")).apply { addCssClass("dim-label") })
        stopRow.append(SpinButton(locAdj, 1.0, 0).apply { widthChars = 4 })
        stopRow.append(Label(tr("Mitte")).apply { addCssClass("dim-label") })
        stopRow.append(midSpin.apply { widthChars = 3; tooltipText = tr("Mittelpunkt zur vorigen Unterbrechung (%)") })
        stopRow.append(delBtn.apply { hexpand = true; halign = Align.END })
        content.append(stopRow)

        val mRow = Box(Orientation.HORIZONTAL, 6)
        mRow.append(Label(tr("Methode")).apply { addCssClass("dim-label"); hexpand = true; xalign = 0f })
        mRow.append(methodBox)
        content.append(mRow)
        val sHead = Box(Orientation.HORIZONTAL, 6)
        sHead.append(Label(tr("Glättung")).apply { addCssClass("dim-label"); hexpand = true; xalign = 0f })
        sHead.append(SpinButton(smoothAdj, 1.0, 0).apply { widthChars = 4 })
        smoothRow.append(sHead)
        smoothRow.append(Scale(Orientation.HORIZONTAL, smoothAdj).apply { drawValue = false; hexpand = true })
        content.append(smoothRow)
        content.append(dither)
        content.append(reverse)

        colorBtn.onNotify("rgba") { _ ->
            if (updating) return@onNotify
            val c0 = colorBtn.rgba ?: return@onNotify
            if (!selOpacity) change(cur.stops[sel].copy(color = argbOf(c0) and 0xFFFFFF))
        }
        opacityAdj.onValueChanged {
            if (updating || !selOpacity) return@onValueChanged
            changeOpacity(cur.opacityStops[sel].copy(opacity = opacityAdj.value.roundToInt()))
        }
        locAdj.onValueChanged {
            if (updating) return@onValueChanged
            bar.onMove(selOpacity, sel, (locAdj.value * 40.96).roundToInt().coerceIn(0, 4096))
        }
        midAdj.onValueChanged {
            if (updating || sel == 0) return@onValueChanged
            if (selOpacity) changeOpacity(cur.opacityStops[sel].copy(midpoint = midAdj.value.roundToInt()))
            else change(cur.stops[sel].copy(midpoint = midAdj.value.roundToInt()))
        }
        delBtn.onClicked { deleteStop(sel) }
        methodBox.onNotify("selected") { _ ->
            if (updating) return@onNotify
            cur = cur.copy(method = GradientMethod.entries[methodBox.selected]); showValues(); publish()
        }
        smoothAdj.onValueChanged { if (!updating) { cur = cur.copy(smoothness = (smoothAdj.value * 40.96).roundToInt().coerceIn(0, 4096)); bar.adj = cur; publish() } }
        dither.onToggled { if (!updating) { cur = cur.copy(dither = dither.active); publish() } }
        reverse.onToggled { if (!updating) { cur = cur.copy(reverse = reverse.active); bar.adj = cur; publish() } }
        showValues()
    }

    /** Testaktionen: „sel:1“, „method:CLASSIC“, „add:2048“, „del“, „preset:2“; Deckkraft: „osel:1“, „oadd:2048“, „opacity:30“. */
    fun debug(cmd: String) {
        val (k, v) = cmd.split(':', limit = 2).let { it[0] to it.getOrElse(1) { "" } }
        when (k) {
            "sel" -> { selOpacity = false; sel = v.toInt().coerceIn(0, cur.stops.lastIndex); showValues() }
            "osel" -> { selOpacity = true; sel = v.toInt().coerceIn(0, cur.opacityStops.lastIndex); showValues() }
            "oadd" -> bar.onAdd(true, v.toInt())
            "opacity" -> opacityAdj.value = v.toDouble()
            "method" -> methodBox.selected = GradientMethod.valueOf(v).ordinal
            "add" -> bar.onAdd(false, v.toInt())
            "del" -> deleteStop(sel)
            "preset" -> { cur = cur.copy(stops = PRESETS[v.toInt()].second, name = PRESETS[v.toInt()].first); sel = 0; selOpacity = false; showValues(); publish() }
        }
    }

    private fun deleteStop(i: Int) {
        if (selOpacity) {
            if (cur.opacityStops.size <= 2) return
            cur = cur.copy(opacityStops = cur.opacityStops.filterIndexed { k, _ -> k != i })
            sel = sel.coerceAtMost(cur.opacityStops.lastIndex)
        } else {
            if (cur.stops.size <= 2) return
            cur = cur.copy(stops = cur.stops.filterIndexed { k, _ -> k != i })
            sel = sel.coerceAtMost(cur.stops.lastIndex)
        }
        showValues(); publish()
    }

    private fun change(s: GradientColorStop) {
        cur = cur.copy(stops = cur.stops.toMutableList().also { it[sel] = s })
        bar.adj = cur; publish()
    }

    private fun changeOpacity(s: GradientOpacityStop) {
        cur = cur.copy(opacityStops = cur.opacityStops.toMutableList().also { it[sel] = s })
        bar.adj = cur; publish()
    }

    private fun publish() = onChange(cur)

    private fun showValues() {
        updating = true
        if (selOpacity) {
            val s = cur.opacityStops[sel]
            opacityAdj.value = s.opacity.toDouble()
            locAdj.value = s.location / 40.96
            midAdj.value = s.midpoint.coerceIn(5, 95).toDouble()
            delBtn.sensitive = cur.opacityStops.size > 2
        } else {
            val s = cur.stops[sel]
            colorBtn.rgba = RGBA(((s.color shr 16) and 0xFF) / 255f, ((s.color shr 8) and 0xFF) / 255f, (s.color and 0xFF) / 255f, 1f)
            locAdj.value = s.location / 40.96
            midAdj.value = s.midpoint.coerceIn(5, 95).toDouble()
            delBtn.sensitive = cur.stops.size > 2
        }
        colorBtn.visible = !selOpacity
        opacityLabel.visible = selOpacity; opacitySpin.visible = selOpacity
        midSpin.sensitive = sel > 0 && cur.method != GradientMethod.STRIPES
        methodBox.selected = cur.method.ordinal
        smoothAdj.value = cur.smoothness / 40.96
        smoothRow.sensitive = cur.method in setOf(GradientMethod.CLASSIC, GradientMethod.LINEAR, GradientMethod.PERCEPTUAL)
        dither.active = cur.dither
        reverse.active = cur.reverse
        bar.adj = cur; bar.selected = sel; bar.selectedOpacity = selOpacity
        updating = false
    }

    private companion object { val PRESETS get() = GradientMapAdj.PRESETS }
}

/** Verlaufsbalken mit Farbunterbrechungen darunter und (optional) Deckkraftunterbrechungen darüber. */
class GradientStopsBar : Widget {
    constructor() : super() { init() }
    constructor(address: MemorySegment) : super(address)

    var adj = GradientMapAdj()
        set(v) { field = v; queueDraw() }
    var selected = 0
        set(v) { field = v; queueDraw() }
    var selectedOpacity = false
        set(v) { field = v; queueDraw() }
    var showOpacity = false
        set(v) { field = v; setSizeRequest(240, height()); queueDraw() }
    /** (Deckkraft?, Index) gewählt. */
    var onSelect: (Boolean, Int) -> Unit = { _, _ -> }
    /** Unterbrechung verschoben; gibt den neuen Index zurück (die Liste bleibt sortiert). */
    var onMove: (Boolean, Int, Int) -> Int = { _, i, _ -> i }
    var onAdd: (Boolean, Int) -> Unit = { _, _ -> }
    var onDelete: (Boolean, Int) -> Unit = { _, _ -> }

    private val pad = 9f
    private val barH = 26f
    private val markH = 14f
    private val barTop get() = if (showOpacity) 4f + markH + 3f else 4f
    private fun height() = (barTop + barH + markH + 10).toInt()

    private fun xOf(loc: Int) = pad + loc / 4096f * (width - 2 * pad)
    private fun locAt(x: Double) = ((x - pad) / (width - 2 * pad) * 4096).roundToInt().coerceIn(0, 4096)

    private fun init() {
        setSizeRequest(240, height())
        hexpand = true
        val drag = GestureDrag()
        var sx = 0.0; var dragging = -1; var deleting = false; var op = false
        drag.onDragBegin { x, y ->
            sx = x; deleting = false
            op = showOpacity && y < barTop
            val locs = if (op) adj.opacityStops.map { it.location } else adj.stops.map { it.location }
            val near = locs.indices.minByOrNull { abs(xOf(locs[it]) - x) }
            val inMarks = if (op) true else y >= barTop + barH - 2
            dragging = if (near != null && abs(xOf(locs[near]) - x) <= 7 && inMarks) near else -1
            if (dragging >= 0) onSelect(op, dragging)
            else if (op || y >= barTop + barH) onAdd(op, locAt(x))
        }
        drag.onDragUpdate { dx, dy ->
            if (dragging < 0) return@onDragUpdate
            val n = if (op) adj.opacityStops.size else adj.stops.size
            deleting = (if (op) dy < -30 else dy > 30) && n > 2
            if (!deleting) dragging = onMove(op, dragging, locAt(sx + dx))
            queueDraw()
        }
        drag.onDragEnd { _, _ -> if (deleting && dragging >= 0) onDelete(op, dragging); dragging = -1; deleting = false }
        addController(drag)
    }

    override fun snapshot(s: Snapshot) = guarded { draw(s) }

    private fun draw(s: Snapshot) {
        val w = width - 2 * pad
        val n = maxOf(64, (w / 2).toInt())
        val shown = adj.copy(reverse = false)
        val y0 = barTop
        if (showOpacity) {
            // Schachbrett hinter dem Verlauf mit Deckkraft
            val cell = 6f
            var yy = 0
            while (yy * cell < barH) {
                var xx = 0
                while (xx * cell < w) {
                    val light = (xx + yy) % 2 == 0
                    s.appendColor(if (light) RGBA(0.8f, 0.8f, 0.8f, 1f) else RGBA(0.55f, 0.55f, 0.55f, 1f),
                        Draw.rect(pad + xx * cell, y0 + yy * cell, minOf(cell, w - xx * cell), minOf(cell, barH - yy * cell)))
                    xx++
                }
                yy++
            }
        }
        for (i in 0 until n) {
            val t = (i + 0.5) / n
            val c = shown.colorAt(t)
            val a = if (showOpacity) shown.opacityAt(t).toFloat() else 1f
            s.appendColor(RGBA(((c shr 16) and 0xFF) / 255f, ((c shr 8) and 0xFF) / 255f, (c and 0xFF) / 255f, a), Draw.rect(pad + i * w / n, y0, w / n + 0.6f, barH))
        }
        val fg = RGBA().also { getColor(it) }
        val ym = y0 + barH + 3
        for ((i, st) in adj.stops.withIndex()) {
            val x = xOf(st.location)
            val edge = if (i == selected && !selectedOpacity) Draw.ACCENT else fg
            s.appendColor(edge, Draw.rect(x - 6, ym, 12f, markH))
            s.appendColor(RGBA(((st.color shr 16) and 0xFF) / 255f, ((st.color shr 8) and 0xFF) / 255f, (st.color and 0xFF) / 255f, 1f), Draw.rect(x - 4, ym + 2, 8f, markH - 4))
            s.appendColor(edge, Draw.rect(x - 1, ym - 3, 2f, 3f))
            // Mittelpunkt zum vorigen Abschnitt als kleine Raute
            if (i > 0 && i == selected && !selectedOpacity && adj.method != GradientMethod.STRIPES) {
                val p = adj.stops[i - 1].location + (st.location - adj.stops[i - 1].location) * st.midpoint / 100
                val xm = xOf(p)
                s.appendColor(fg, Draw.rect(xm - 2, ym + markH / 2 - 2, 4f, 4f))
            }
        }
        if (showOpacity) for ((i, st) in adj.opacityStops.withIndex()) {
            val x = xOf(st.location)
            val edge = if (i == selected && selectedOpacity) Draw.ACCENT else fg
            val top = 4f
            s.appendColor(edge, Draw.rect(x - 6, top, 12f, markH))
            val g = 1f - st.opacity / 100f
            s.appendColor(RGBA(g, g, g, 1f), Draw.rect(x - 4, top + 2, 8f, markH - 4))
            s.appendColor(edge, Draw.rect(x - 1, top + markH, 2f, 3f))
            if (i > 0 && i == selected && selectedOpacity) {
                val p = adj.opacityStops[i - 1].location + (st.location - adj.opacityStops[i - 1].location) * st.midpoint / 100
                s.appendColor(fg, Draw.rect(xOf(p) - 2, top + markH / 2 - 2, 4f, 4f))
            }
        }
    }
}
