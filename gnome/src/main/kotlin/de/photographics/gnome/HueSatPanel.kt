package de.photographics.gnome

import de.photographics.core.adjust.Eyedroppers
import de.photographics.core.adjust.HueRange
import de.photographics.core.adjust.HueSaturationAdj
import de.photographics.core.image.Colors
import de.photographics.core.tr
import org.gnome.gdk.ModifierType
import org.gnome.gdk.RGBA
import org.gnome.gtk.Adjustment as GtkAdjustment
import org.gnome.gtk.Align
import org.gnome.gtk.Box
import org.gnome.gtk.CheckButton
import org.gnome.gtk.DropDown
import org.gnome.gtk.GestureDrag
import org.gnome.gtk.Label
import org.gnome.gtk.Orientation
import org.gnome.gtk.Scale
import org.gnome.gtk.Snapshot
import org.gnome.gtk.SpinButton
import org.gnome.gtk.ToggleButton
import org.gnome.gtk.Widget
import java.lang.foreign.MemorySegment
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Bedienfeld Farbton/Sättigung wie in Photoshop: Bereich (Standard oder Rottöne … Magentatöne),
 * Regler für den gewählten Bereich, Farbbalken mit verschiebbaren Bereichsgrenzen, Pipetten
 * (aufnehmen, hinzufügen, abziehen; Umschalt/Alt beim Klicken) und Bildregler (im Bild ziehen:
 * Sättigung, mit Strg: Farbton).
 */
class HueSatPanel(private val id: Int, start: HueSaturationAdj, private val c: Controller, content: Box,
    private val send: (de.photographics.core.adjust.Adjustment) -> Unit = { c.previewAdjustment(id, it) }) {
    private var cur = start
    /** -1 = Standard (Master), sonst Index des Farbbereichs. */
    private var sel = -1
    private var updating = false
    private enum class Pick { NONE, SET, ADD, SUBTRACT, TARGET }
    private var pick = Pick.NONE

    private val rangeBox = DropDown.fromStrings((listOf(tr("Standard")) + HueRange.NAMES).toTypedArray())
    private val hueAdj = GtkAdjustment(0.0, -180.0, 180.0, 1.0, 10.0, 0.0)
    private val satAdj = GtkAdjustment(0.0, -100.0, 100.0, 1.0, 10.0, 0.0)
    private val lightAdj = GtkAdjustment(0.0, -100.0, 100.0, 1.0, 10.0, 0.0)
    private val colorize = CheckButton.withLabel(tr("Färben"))
    private val bar = HueRangeBar()
    private val pickButtons = ArrayList<Pair<Pick, ToggleButton>>()
    private val rangeInfo = Label("").apply { addCssClass("dim-label"); addCssClass("numeric"); xalign = 0f }

    init {
        // Kopfzeile: Bildregler + Bereich
        val top = Box(Orientation.HORIZONTAL, 6)
        val target = ToggleButton().apply { iconName = "pg-hand-symbolic"; tooltipText = tr("Im Bild ziehen: Sättigung ändern, mit Strg den Farbton") }
        top.append(target); pickButtons += Pick.TARGET to target
        rangeBox.hexpand = true
        top.append(rangeBox)
        content.append(top)

        slider(content, tr("Farbton"), hueAdj)
        slider(content, tr("Sättigung"), satAdj)
        slider(content, tr("Helligkeit"), lightAdj)

        colorize.active = cur.colorize
        content.append(colorize)

        // Pipetten wie in Photoshop
        val picks = Box(Orientation.HORIZONTAL, 0).apply { addCssClass("linked"); halign = Align.START }
        for ((mode, label, tip) in listOf(
            Triple(Pick.SET, "pg-eyedropper-symbolic", tr("Pipette: Farbbereich aus dem Bild aufnehmen")),
            Triple(Pick.ADD, "pg-eyedropper-add-symbolic", tr("Zum Bereich hinzufügen (Umschalt+Klick)")),
            Triple(Pick.SUBTRACT, "pg-eyedropper-subtract-symbolic", tr("Vom Bereich abziehen (Alt+Klick)")),
        )) {
            val b = ToggleButton().apply { iconName = label; tooltipText = tip }
            picks.append(b); pickButtons += mode to b
        }
        content.append(picks)
        content.append(bar)
        content.append(rangeInfo)
        content.append(Label(tr("Pipetten und Bildregler nehmen die Farbe unter der Einstellungsebene auf. Aufnahmebereich wie bei der Pipette.")).apply {
            addCssClass("dim-label"); wrap = true; xalign = 0f
        })

        for ((mode, b) in pickButtons) b.onToggled {
            if (updating) return@onToggled
            if (b.active) {
                updating = true
                for ((m, o) in pickButtons) if (m != mode) o.active = false
                updating = false
                setPick(mode)
            } else if (pick == mode) setPick(Pick.NONE)
        }
        rangeBox.onNotify("selected") { _ -> sel = rangeBox.selected - 1; showValues() }
        hueAdj.onValueChanged { if (!updating) change(h = hueAdj.value.roundToInt()) }
        satAdj.onValueChanged { if (!updating) change(s = satAdj.value.roundToInt()) }
        lightAdj.onValueChanged { if (!updating) change(l = lightAdj.value.roundToInt()) }
        colorize.onToggled {
            if (updating) return@onToggled
            // Färben: Photoshop setzt Farbton/Sättigung auf Färbewerte (0/25/0) und schaltet auf Standard
            cur = if (colorize.active) cur.copy(colorize = true, hue = 0, saturation = 25, lightness = 0) else cur.copy(colorize = false, hue = 0, saturation = 0, lightness = 0)
            if (sel >= 0) { rangeBox.selected = 0 } else showValues()
            publish()
        }
        bar.onRangeChanged = { r -> if (sel >= 0) { cur = cur.withRange(sel, r); showInfo(); publish() } }
        showValues()
    }

    /** Testaktionen: „range:2“ (0 = Standard, 1 = Rottöne …), „pick:set|add|sub|target|none“. */
    fun debug(cmd: String) {
        val (k, v) = cmd.split(':', limit = 2).let { it[0] to it.getOrElse(1) { "" } }
        when (k) {
            "range" -> rangeBox.selected = v.toInt()
            "pick" -> {
                val m = when (v) { "set" -> Pick.SET; "add" -> Pick.ADD; "sub" -> Pick.SUBTRACT; "target" -> Pick.TARGET; else -> Pick.NONE }
                pickButtons.firstOrNull { it.first == m }?.second?.active = true
                if (m == Pick.NONE) pickButtons.forEach { it.second.active = false }
            }
        }
    }

    private fun slider(content: Box, label: String, adj: GtkAdjustment) {
        val row = Box(Orientation.HORIZONTAL, 6)
        row.append(Label(label).apply { xalign = 0f; hexpand = true; addCssClass("dim-label") })
        row.append(SpinButton(adj, 1.0, 0).apply { widthChars = 5; valign = Align.CENTER })
        content.append(row)
        content.append(Scale(Orientation.HORIZONTAL, adj).apply { drawValue = false; hexpand = true })
    }

    private fun change(h: Int? = null, s: Int? = null, l: Int? = null) {
        cur = if (sel < 0) cur.copy(hue = h ?: cur.hue, saturation = s ?: cur.saturation, lightness = l ?: cur.lightness)
        else cur.withRange(sel, cur.ranges[sel].let { it.copy(hue = h ?: it.hue, saturation = s ?: it.saturation, lightness = l ?: it.lightness) })
        bar.adj = cur
        publish()
    }

    private fun publish() = send(cur)

    /** Regler, Balken und Pipetten auf den gewählten Bereich stellen. */
    private fun showValues() {
        updating = true
        if (sel >= 0 && cur.colorize) { sel = -1; rangeBox.selected = 0 }
        val (h, s, l) = if (sel < 0) Triple(cur.hue, cur.saturation, cur.lightness) else cur.ranges[sel].let { Triple(it.hue, it.saturation, it.lightness) }
        // Färben: Farbton 0…360 und Sättigung 0…100 wie in Photoshop
        if (sel < 0 && cur.colorize) { hueAdj.lower = 0.0; hueAdj.upper = 360.0; satAdj.lower = 0.0 }
        else { hueAdj.lower = -180.0; hueAdj.upper = 180.0; satAdj.lower = -100.0 }
        hueAdj.value = h.toDouble(); satAdj.value = s.toDouble(); lightAdj.value = l.toDouble()
        colorize.active = cur.colorize
        rangeBox.sensitive = !cur.colorize
        for ((m, b) in pickButtons) if (m != Pick.TARGET) b.sensitive = !cur.colorize
        updating = false
        bar.adj = cur; bar.selected = sel
        showInfo()
    }

    private fun showInfo() {
        rangeInfo.label = if (sel < 0) "" else cur.ranges[sel].let { "${it.b1}° / ${it.b2}° – ${it.b3}° \\ ${it.b4}°" }
        rangeInfo.visible = sel >= 0
    }

    private fun setPick(mode: Pick) {
        pick = mode
        c.adjustPick = if (mode == Pick.NONE) null else Controller.AdjustPick(id, press = ::pressed, drag = ::dragged,
            release = { if (dragStart == null) released = true else dragStart = null })
    }

    // ------------------------------------------------------------ Klicks im Bild

    /** Stand beim Drücken (Bildregler); null, solange die Farbe unter dem Zeiger noch nicht da ist. */
    private var dragStart: HueSaturationAdj? = null
    /** Zug, der vor der Farbaufnahme kam (wird danach nachgeholt), und ob schon losgelassen wurde. */
    private var pendingDrag: Pair<Double, Set<ModifierType>>? = null
    private var released = false

    private fun pressed(color: Int, mods: Set<ModifierType>) {
        if ((color ushr 24) == 0) { pendingDrag = null; released = false; return }
        val mode = when {
            pick == Pick.TARGET -> null
            ModifierType.SHIFT_MASK in mods -> Eyedroppers.HuePick.ADD
            ModifierType.ALT_MASK in mods -> Eyedroppers.HuePick.SUBTRACT
            pick == Pick.ADD -> Eyedroppers.HuePick.ADD
            pick == Pick.SUBTRACT -> Eyedroppers.HuePick.SUBTRACT
            else -> Eyedroppers.HuePick.SET
        }
        val res = Eyedroppers.hueSatPick(cur, sel, color, mode)
        if (res == null) { pendingDrag = null; released = false; c.toastError(tr("Grau hat keinen Farbton – bitte eine Farbe anklicken.")); return }
        val (ns, na) = res
        if (ns != sel) { sel = ns; updating = true; rangeBox.selected = ns + 1; updating = false }
        if (na != cur) { cur = na; publish() }
        showValues()
        dragStart = cur
        pendingDrag?.let { (dx, m) -> pendingDrag = null; dragged(dx, 0.0, m) }
        if (released) { released = false; dragStart = null }
    }

    /** Bildregler: waagerecht ziehen ändert Sättigung (mit Strg: Farbton) des gewählten Bereichs. */
    private fun dragged(dx: Double, @Suppress("UNUSED_PARAMETER") dy: Double, mods: Set<ModifierType>) {
        if (pick != Pick.TARGET) return
        val base = dragStart ?: run { pendingDrag = dx to mods; return }
        if (sel < 0) return
        val r = base.ranges[sel]
        val step = (dx / 2).roundToInt()
        val nr = if (ModifierType.CONTROL_MASK in mods) r.copy(hue = (r.hue + step).coerceIn(-180, 180))
        else r.copy(saturation = (r.saturation + step).coerceIn(-100, 100))
        cur = base.withRange(sel, nr)
        showValues(); publish()
    }
}

/**
 * Zwei Farbbalken wie in Photoshop: oben die Eingangsfarbtöne, unten, wohin sie nach der Einstellung
 * wandern. Bei einem gewählten Farbbereich dazwischen dessen Grenzen – innen (voll wirksam) dunkel,
 * die Übergänge heller; Griffe und Mitte lassen sich ziehen.
 */
class HueRangeBar : Widget {
    constructor() : super() { init() }
    constructor(address: MemorySegment) : super(address)

    var adj: HueSaturationAdj = HueSaturationAdj()
        set(v) { field = v; queueDraw() }
    var selected = -1
        set(v) { field = v; queueDraw() }
    var onRangeChanged: (HueRange) -> Unit = {}

    private val pad = 8f
    private val barH = 14f

    /** Farbton am linken Rand: gewählter Bereich in der Mitte, sonst Rot in der Mitte (wie Photoshop). */
    private fun startHue(): Float = (if (selected >= 0) adj.ranges[selected].center else 0f) - 180f

    private fun xOf(hue: Float): Float {
        val w = width - 2 * pad
        val rel = ((hue - startHue()) % 360f + 360f) % 360f
        return pad + rel / 360f * w
    }

    private fun hueAt(x: Double): Float = startHue() + ((x - pad) / (width - 2 * pad) * 360.0).toFloat()

    private var dragging = -1   // 0..3 Grenze, 4 = ganzer Bereich
    private var grabUnwrapped = FloatArray(4)
    private var grabHue = 0f

    private fun init() {
        setSizeRequest(240, 64)
        hexpand = true
        val drag = GestureDrag()
        var sx = 0.0
        drag.onDragBegin { x, _ ->
            sx = x
            if (selected < 0) { dragging = -1; return@onDragBegin }
            val r = adj.ranges[selected]
            val xs = listOf(r.b1, r.b2, r.b3, r.b4).map { xOf(it.toFloat()) }
            val near = xs.indices.minByOrNull { abs(xs[it] - x) }!!
            dragging = if (abs(xs[near] - x) <= 8) near else if (x > xs[1] && x < xs[2]) 4 else -1
            // Grenzen ohne Sprung bei 0/360: relativ zum Anfang des Übergangs
            val base = r.b1.toFloat()
            grabUnwrapped = floatArrayOf(base, base + rel(r.b2 - r.b1), base + rel(r.b3 - r.b1), base + rel(r.b4 - r.b1))
            grabHue = hueAt(x)
        }
        drag.onDragUpdate { dx, _ ->
            if (dragging < 0 || selected < 0) return@onDragUpdate
            val d = hueAt(sx + dx) - grabHue
            val u = grabUnwrapped.copyOf()
            if (dragging == 4) for (k in 0..3) u[k] += d
            else {
                val k = dragging
                val lo = if (k == 0) u[3] - 360f else u[k - 1]
                val hi = if (k == 3) u[0] + 360f else u[k + 1]
                u[k] = (u[k] + d).coerceIn(lo, hi)
            }
            val r = adj.ranges[selected]
            fun n(v: Float) = ((v.roundToInt() % 360) + 360) % 360
            onRangeChanged(r.copy(b1 = n(u[0]), b2 = n(u[1]), b3 = n(u[2]), b4 = n(u[3])))
            adj = adj.withRange(selected, r.copy(b1 = n(u[0]), b2 = n(u[1]), b3 = n(u[2]), b4 = n(u[3])))
        }
        drag.onDragEnd { _, _ -> dragging = -1 }
        addController(drag)
    }

    private fun rel(v: Int) = (((v % 360) + 360) % 360).toFloat()

    override fun snapshot(s: Snapshot) = guarded { draw(s) }

    private fun draw(s: Snapshot) {
        val w = width - 2 * pad
        val map = adj.compile()
        val tmp = FloatArray(3)
        val n = max(60, (w / 2).toInt())
        val start = startHue()
        val yTop = pad; val yBot = height - pad - barH
        for (i in 0 until n) {
            val h = start + (i + 0.5f) / n * 360f
            Colors.hslToRgb(((h % 360f) + 360f) % 360f, 1f, 0.5f, tmp)
            val inC = (((tmp[0] * 255).roundToInt()) shl 16) or (((tmp[1] * 255).roundToInt()) shl 8) or (tmp[2] * 255).roundToInt()
            val outC = map.map(inC)
            val x0 = pad + i * w / n; val ww = w / n + 0.6f
            s.appendColor(RGBA(((inC shr 16) and 0xFF) / 255f, ((inC shr 8) and 0xFF) / 255f, (inC and 0xFF) / 255f, 1f), Draw.rect(x0, yTop, ww, barH))
            s.appendColor(RGBA(((outC shr 16) and 0xFF) / 255f, ((outC shr 8) and 0xFF) / 255f, (outC and 0xFF) / 255f, 1f), Draw.rect(x0, yBot, ww, barH))
        }
        if (selected < 0) return
        val r = adj.ranges[selected]
        val fg = RGBA().also { getColor(it) }
        val yMid = yTop + barH + 2; val hMid = yBot - yMid - 2
        val x1 = xOf(r.b1.toFloat()); val x2 = xOf(r.b2.toFloat()); val x3 = xOf(r.b3.toFloat()); val x4 = xOf(r.b4.toFloat())
        fun seg(a: Float, b: Float, col: RGBA) {
            if (b >= a) s.appendColor(col, Draw.rect(a, yMid, b - a, hMid))
            else { s.appendColor(col, Draw.rect(a, yMid, pad + w - a, hMid)); s.appendColor(col, Draw.rect(pad, yMid, b - pad, hMid)) }
        }
        seg(x1, x2, RGBA(fg.readRed(), fg.readGreen(), fg.readBlue(), 0.25f))
        seg(x2, x3, RGBA(fg.readRed(), fg.readGreen(), fg.readBlue(), 0.55f))
        seg(x3, x4, RGBA(fg.readRed(), fg.readGreen(), fg.readBlue(), 0.25f))
        for (x in floatArrayOf(x1, x2, x3, x4)) s.appendColor(fg, Draw.rect(x - 1f, yMid - 2, 2f, hMid + 4))
    }
}
