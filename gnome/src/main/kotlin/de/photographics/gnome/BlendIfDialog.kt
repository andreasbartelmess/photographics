package de.photographics.gnome

import de.photographics.core.doc.BlendRanges
import de.photographics.core.tr
import org.gnome.gdk.ModifierType
import org.gnome.gdk.RGBA
import org.gnome.gtk.Box
import org.gnome.gtk.Button
import org.gnome.gtk.DropDown
import org.gnome.gtk.GestureDrag
import org.gnome.gtk.Label
import org.gnome.gtk.Orientation
import org.gnome.gtk.Snapshot
import org.gnome.gtk.Widget
import java.lang.foreign.MemorySegment
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Fülloptionen „Mischen, wenn“ wie Photoshop: Kanal (Grau, Rot, Grün, Blau), Regler „Diese Ebene“
 * und „Darunter liegende Ebene“ mit je einem Schwarz- und Weißregler; mit Alt lassen sie sich teilen
 * (weicher Übergang). Änderungen sind sofort zu sehen; Abbrechen stellt den Stand vorher wieder her.
 */
class BlendIfDialog(
    private val parent: Widget,
    initial: BlendRanges?,
    private val onPreview: (BlendRanges?) -> Unit,
    private val onFinish: (Boolean) -> Unit,
    /** Erweiterte Fülloptionen: Aussparung (0 keine, 1 flach, 2 tief), Interne Effekte / Schnittmaske als Gruppe. */
    advanced: Triple<Int, Boolean, Boolean>? = null,
    private val onAdvanced: (Int, Boolean, Boolean) -> Unit = { _, _, _ -> },
) {
    private val dialog = org.gnome.adw.Dialog()
    private var ranges = initial ?: BlendRanges.defaults()
    private var channel = 0
    private var finished = false
    private val bars = listOf(RangeBar(), RangeBar())
    private val values = listOf(Label(""), Label(""))

    init {
        dialog.title = tr("Fülloptionen")
        dialog.contentWidth = 460
        val header = org.gnome.adw.HeaderBar().apply { showEndTitleButtons = false; showStartTitleButtons = false }
        header.packStart(Button.withLabel(tr("Abbrechen")).apply { onClicked { finish(false) } })
        header.packEnd(Button.withLabel(tr("OK")).apply { addCssClass("suggested-action"); onClicked { finish(true) } })
        val body = Box(Orientation.VERTICAL, 10).apply { marginStart = 18; marginEnd = 18; marginTop = 12; marginBottom = 18 }
        if (advanced != null) {
            var (ko, infx, clbl) = advanced
            body.append(Label(tr("Erweiterte Fülloptionen")).apply { xalign = 0f; addCssClass("heading") })
            val koRow = Box(Orientation.HORIZONTAL, 8)
            koRow.append(Label(tr("Aussparung")).apply { hexpand = true; xalign = 0f })
            koRow.append(DropDown.fromStrings(arrayOf(tr("Ohne"), tr("Flach"), tr("Tief"))).apply {
                selected = ko
                onNotify("selected") { _ -> ko = selected; onAdvanced(ko, infx, clbl) }
            })
            body.append(koRow)
            body.append(org.gnome.gtk.CheckButton.withLabel(tr("Interne Effekte als Gruppe füllen")).apply {
                active = infx; onToggled { infx = active; onAdvanced(ko, infx, clbl) }
            })
            body.append(org.gnome.gtk.CheckButton.withLabel(tr("Schnittmaske als Gruppe füllen")).apply {
                active = clbl; onToggled { clbl = active; onAdvanced(ko, infx, clbl) }
            })
            body.append(org.gnome.gtk.Separator(Orientation.HORIZONTAL))
        }
        val top = Box(Orientation.HORIZONTAL, 8)
        top.append(Label(tr("Mischen, wenn")).apply { hexpand = true; xalign = 0f; addCssClass("heading") })
        val chans = DropDown.fromStrings(arrayOf(tr("Grau"), tr("Rot"), tr("Grün"), tr("Blau")))
        chans.onNotify("selected") { _ -> channel = chans.selected; show() }
        top.append(chans)
        body.append(top)
        for ((i, title) in listOf(tr("Diese Ebene"), tr("Darunter liegende Ebene")).withIndex()) {
            val row = Box(Orientation.HORIZONTAL, 8)
            row.append(Label(title).apply { hexpand = true; xalign = 0f })
            row.append(values[i].apply { addCssClass("numeric"); addCssClass("dim-label") })
            body.append(row)
            bars[i].onChanged = { v -> ranges = ranges.withRange(channel * 2 + i, v); show(); onPreview(ranges.takeUnless { it.isDefault }) }
            body.append(bars[i])
        }
        body.append(Label(tr("Alt beim Ziehen teilt einen Regler für einen weichen Übergang.")).apply { addCssClass("dim-label"); wrap = true; xalign = 0f })
        val tb = org.gnome.adw.ToolbarView()
        tb.addTopBar(header)
        tb.content = body
        dialog.child = tb
        dialog.onClosed { if (!finished) { finished = true; onFinish(false) } }
        show()
    }

    fun present() = dialog.present(parent)

    private fun finish(ok: Boolean) {
        if (finished) return
        finished = true
        onFinish(ok)
        dialog.forceClose()
    }

    private fun show() {
        val tint = when (channel) { 1 -> RGBA(1f, 0f, 0f, 1f); 2 -> RGBA(0f, 1f, 0f, 1f); 3 -> RGBA(0f, 0f, 1f, 1f); else -> RGBA(1f, 1f, 1f, 1f) }
        for (i in 0..1) {
            val v = ranges.range(channel * 2 + i)
            bars[i].values = v; bars[i].tint = tint
            fun pair(a: Int, b: Int) = if (a == b) "$a" else "$a/$b"
            values[i].label = "${pair(v[0], v[1])}   ${pair(v[2], v[3])}"
        }
    }
}

/**
 * Verlaufsbalken mit Schwarz- (links) und Weißregler (rechts) wie in Photoshops Fülloptionen;
 * jeder Regler besteht aus zwei Hälften, die mit Alt getrennt gezogen werden.
 */
class RangeBar : Widget {
    constructor() : super() { init() }
    constructor(address: MemorySegment) : super(address)

    /** b0, b1, w0, w1 (0..255). */
    var values = intArrayOf(0, 0, 255, 255)
        set(v) { field = v.copyOf(); queueDraw() }
    var tint = RGBA(1f, 1f, 1f, 1f)
        set(v) { field = v; queueDraw() }
    var onChanged: (IntArray) -> Unit = {}

    private val pad = 10f
    private val barH = 14f
    private var grabbed = -1
    private var startVals = IntArray(4)

    private fun xOf(v: Int) = pad + v / 255f * (width - 2 * pad)
    private fun vAt(x: Double) = ((x - pad) / (width - 2 * pad) * 255).roundToInt().coerceIn(0, 255)

    private fun init() {
        setSizeRequest(300, 40)
        hexpand = true
        val drag = GestureDrag()
        var sx = 0.0
        drag.onDragBegin { x, _ ->
            sx = x
            startVals = values.copyOf()
            // Nächster Regler; bei gleichem Abstand innen der Schwarz-, außen der Weißregler
            grabbed = (0..3).minByOrNull { abs(xOf(values[it]) - x) + (if (it == 1 || it == 2) 0.01 else 0.0) }!!
        }
        drag.onDragUpdate { dx, _ ->
            if (grabbed < 0) return@onDragUpdate
            val split = ModifierType.ALT_MASK in drag.currentEventState
            val v = vAt(sx + dx)
            val n = startVals.copyOf()
            val black = grabbed < 2
            if (split) {
                n[grabbed] = v
            } else if (black) {
                // Ganzer Schwarzregler: beide Hälften mit gleichem Abstand verschieben
                val d = v - startVals[grabbed]
                n[0] = (startVals[0] + d); n[1] = (startVals[1] + d)
            } else {
                val d = v - startVals[grabbed]
                n[2] = (startVals[2] + d); n[3] = (startVals[3] + d)
            }
            // Reihenfolge b0 ≤ b1 ≤ w0 ≤ w1 einhalten
            for (k in 0..3) n[k] = n[k].coerceIn(0, 255)
            if (black) { n[1] = n[1].coerceAtMost(n[2]); n[0] = n[0].coerceAtMost(n[1]) } else { n[2] = n[2].coerceAtLeast(n[1]); n[3] = n[3].coerceAtLeast(n[2]) }
            values = n
            onChanged(n)
        }
        drag.onDragEnd { _, _ -> grabbed = -1 }
        addController(drag)
    }

    override fun snapshot(s: Snapshot) = guarded {
        val w = width - 2 * pad
        val steps = 64
        for (i in 0 until steps) {
            val t = (i + 0.5f) / steps
            s.appendColor(RGBA(tint.readRed() * t, tint.readGreen() * t, tint.readBlue() * t, 1f), Draw.rect(pad + i * w / steps, 4f, w / steps + 0.6f, barH))
        }
        val fg = RGBA().also { getColor(it) }
        for ((k, v) in values.withIndex()) {
            val x = xOf(v)
            val fill = if (k < 2) RGBA(0f, 0f, 0f, 1f) else RGBA(1f, 1f, 1f, 1f)
            // Reglerhälfte unter dem Balken (geteilte Hälften stehen getrennt)
            s.appendColor(fg, Draw.rect(x - 5f, 4f + barH + 2f, 10f, 12f))
            s.appendColor(fill, Draw.rect(x - 4f, 4f + barH + 3f, 8f, 10f))
        }
    }
}
