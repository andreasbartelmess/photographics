package de.photographics.gnome

import de.photographics.core.adjust.CurvesAdj
import de.photographics.core.adjust.Eyedroppers
import de.photographics.core.adjust.LevelsAdj
import de.photographics.core.adjust.LevelsChannel
import de.photographics.core.tr
import org.gnome.gdk.ModifierType
import org.gnome.gtk.Adjustment as GtkAdjustment
import org.gnome.gtk.Align
import org.gnome.gtk.Box
import org.gnome.gtk.DropDown
import org.gnome.gtk.Label
import org.gnome.gtk.Orientation
import org.gnome.gtk.Scale
import org.gnome.gtk.SpinButton
import org.gnome.gtk.ToggleButton
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Pipetten für Tiefen, Mitteltöne und Lichter (und optional Bildregler) wie in Photoshop: ein Knopf
 * ist aktiv, Klicks im Bild liefern die Farbe unter der Einstellungsebene. Die Pipetten bleiben
 * aktiv, bis man sie wieder ausschaltet (wie in Photoshops Eigenschaften-Bedienfeld).
 */
class ToneDroppers(
    private val c: Controller, private val id: Int,
    private val onPoint: (kind: Int, color: Int) -> Unit,
    /** Bildregler: Drücken (Farbe) und senkrechter Zug (Bildschirmpixel, nach oben negativ). */
    private val onTargetPress: ((color: Int) -> Unit)? = null,
    private val onTargetDrag: ((dy: Double) -> Unit)? = null,
) {
    val widget = Box(Orientation.HORIZONTAL, 0).apply { addCssClass("linked"); halign = Align.START }
    private val buttons = ArrayList<Pair<Int, ToggleButton>>()
    private var mode = -1
    private var updating = false
    private var pressedReady = false
    /** Zug bzw. Loslassen, die vor der Farbaufnahme kamen (werden danach nachgeholt). */
    private var pendingDy: Double? = null
    private var releasedEarly = false

    init {
        if (onTargetPress != null) add(TARGET, "pg-hand-symbolic", tr("Im Bild ziehen: Punkt der Kurve an dieser Stelle setzen und auf/ab bewegen"))
        add(BLACK, "pg-eyedropper-black", tr("Im Bild klicken, um den Schwarzpunkt festzulegen"))
        add(GRAY, "pg-eyedropper-gray", tr("Im Bild klicken, um den Graupunkt festzulegen"))
        add(WHITE, "pg-eyedropper-white", tr("Im Bild klicken, um den Weißpunkt festzulegen"))
    }

    private fun add(kind: Int, icon: String, tip: String) {
        val b = ToggleButton().apply { iconName = icon; tooltipText = tip }
        b.onToggled {
            if (updating) return@onToggled
            if (b.active) {
                updating = true; for ((k, o) in buttons) if (k != kind) o.active = false; updating = false
                set(kind)
            } else if (mode == kind) set(-1)
        }
        buttons += kind to b; widget.append(b)
    }

    /** Testaktion: Pipette einschalten (-1 = aus). */
    fun activate(kind: Int) { buttons.firstOrNull { it.first == kind }?.second?.active = true; if (kind < 0) buttons.forEach { it.second.active = false } }

    private fun set(kind: Int) {
        mode = kind
        c.adjustPick = if (kind < 0) null else Controller.AdjustPick(id,
            press = { col, _ ->
                if ((col ushr 24) == 0) { pendingDy = null; releasedEarly = false; return@AdjustPick }
                if (mode == TARGET) {
                    onTargetPress?.invoke(col); pressedReady = true
                    pendingDy?.let { dy -> pendingDy = null; onTargetDrag?.invoke(dy) }
                    if (releasedEarly) { releasedEarly = false; pressedReady = false }
                } else onPoint(mode, col and 0xFFFFFF)
            },
            drag = { _, dy, _ -> if (mode == TARGET) { if (pressedReady) onTargetDrag?.invoke(dy) else pendingDy = dy } },
            release = { if (pressedReady) pressedReady = false else releasedEarly = true })
    }

    companion object { const val TARGET = 0; const val BLACK = 1; const val GRAY = 2; const val WHITE = 3 }
}

/** Tonwertkorrektur wie in Photoshop: Kanal (RGB, Rot, Grün, Blau), Eingabe/Gamma/Ausgabe, Pipetten. */
class LevelsPanel(private val id: Int, start: LevelsAdj, private val c: Controller, content: Box,
    private val send: (de.photographics.core.adjust.Adjustment) -> Unit = { c.previewAdjustment(id, it) }) {
    private var cur = start
    private var channel = 0
    private var updating = false
    private val inBlack = GtkAdjustment(0.0, 0.0, 253.0, 1.0, 10.0, 0.0)
    private val gamma = GtkAdjustment(1.0, 0.1, 9.99, 0.01, 0.1, 0.0)
    private val inWhite = GtkAdjustment(255.0, 2.0, 255.0, 1.0, 10.0, 0.0)
    private val outBlack = GtkAdjustment(0.0, 0.0, 255.0, 1.0, 10.0, 0.0)
    private val outWhite = GtkAdjustment(255.0, 0.0, 255.0, 1.0, 10.0, 0.0)
    val droppers = ToneDroppers(c, id, onPoint = { kind, col ->
        cur = when (kind) { ToneDroppers.BLACK -> Eyedroppers.levelsBlack(cur, col); ToneDroppers.WHITE -> Eyedroppers.levelsWhite(cur, col); else -> Eyedroppers.levelsGray(cur, col) }
        show(); publish()
    })

    init {
        val top = Box(Orientation.HORIZONTAL, 6)
        top.append(droppers.widget)
        val chans = DropDown.fromStrings(arrayOf("RGB", tr("Rot"), tr("Grün"), tr("Blau"))).apply { hexpand = true }
        chans.onNotify("selected") { _ -> channel = chans.selected; show() }
        top.append(chans)
        content.append(top)
        row(content, tr("Tiefen"), inBlack, 0)
        row(content, tr("Mitteltöne (Gamma)"), gamma, 2)
        row(content, tr("Lichter"), inWhite, 0)
        row(content, tr("Ausgabe Schwarz"), outBlack, 0)
        row(content, tr("Ausgabe Weiß"), outWhite, 0)
        content.append(Label(tr("Pipetten: Schwarz-, Grau- und Weißpunkt wie in Photoshop (je Kanal). Aufnahmebereich wie bei der Pipette.")).apply {
            addCssClass("dim-label"); wrap = true; xalign = 0f
        })
        for (a in listOf(inBlack, gamma, inWhite, outBlack, outWhite)) a.onValueChanged { if (!updating) changed() }
        show()
    }

    private fun row(content: Box, label: String, adj: GtkAdjustment, digits: Int) {
        val r = Box(Orientation.HORIZONTAL, 6)
        r.append(Label(label).apply { xalign = 0f; hexpand = true; addCssClass("dim-label") })
        r.append(SpinButton(adj, 1.0, digits).apply { widthChars = 5; valign = Align.CENTER })
        content.append(r)
        content.append(Scale(Orientation.HORIZONTAL, adj).apply { drawValue = false; hexpand = true })
    }

    private fun changed() {
        cur = cur.withChannel(channel, LevelsChannel(inBlack.value.roundToInt(), inWhite.value.roundToInt(), gamma.value.toFloat(), outBlack.value.roundToInt(), outWhite.value.roundToInt()))
        publish()
    }

    private fun show() {
        updating = true
        val ch = cur.channel(channel)
        inBlack.value = ch.inBlack.toDouble(); gamma.value = ch.gamma.toDouble(); inWhite.value = ch.inWhite.toDouble()
        outBlack.value = ch.outBlack.toDouble(); outWhite.value = ch.outWhite.toDouble()
        updating = false
    }

    private fun publish() = send(cur)
}

/**
 * Gradationskurven wie in Photoshop: Kanal, Kurveneditor, Pipetten und Bildregler (im Bild drücken
 * setzt einen Punkt bei der Helligkeit des Pixels – im RGB-Kanal Photoshops Luminanz
 * 0,30·R + 0,59·G + 0,11·B, sonst der Kanalwert –, senkrecht ziehen verschiebt ihn um einen
 * Tonwert je Bildschirmpixel).
 */
class CurvesPanel(private val id: Int, start: CurvesAdj, histogram: IntArray?, private val c: Controller, content: Box,
    private val send: (de.photographics.core.adjust.Adjustment) -> Unit = { c.previewAdjustment(id, it) }) {
    private var cur = start
    private var channel = 0
    private val editor = CurveEditor()
    private var dragIndex = -1
    private var dragY0 = 0
    val droppers: ToneDroppers

    private fun pts() = when (channel) { 1 -> cur.red; 2 -> cur.green; 3 -> cur.blue; else -> cur.master } ?: listOf(0 to 0, 255 to 255)
    private fun setPts(p: List<Pair<Int, Int>>) {
        cur = when (channel) { 1 -> cur.copy(red = p); 2 -> cur.copy(green = p); 3 -> cur.copy(blue = p); else -> cur.copy(master = p) }
    }

    init {
        editor.histogram = histogram
        editor.points = pts()
        editor.onChange = { p -> setPts(p); send(cur) }
        droppers = ToneDroppers(c, id,
            onPoint = { kind, col ->
                cur = when (kind) { ToneDroppers.BLACK -> Eyedroppers.curvesBlack(cur, col); ToneDroppers.WHITE -> Eyedroppers.curvesWhite(cur, col); else -> Eyedroppers.curvesGray(cur, col) }
                editor.points = pts(); send(cur)
            },
            onTargetPress = { col -> targetPress(col) },
            onTargetDrag = { dy -> targetDrag(dy) })
        val top = Box(Orientation.HORIZONTAL, 6)
        top.append(droppers.widget)
        val chans = Box(Orientation.HORIZONTAL, 0).apply { addCssClass("linked"); halign = Align.END; hexpand = true }
        val btns = listOf("RGB", tr("Rot"), tr("Grün"), tr("Blau")).mapIndexed { i, n -> ToggleButton.withLabel(n).apply { active = i == 0 } }
        for ((i, b) in btns.withIndex()) {
            b.onToggled {
                if (!b.active) { if (channel == i) b.active = true; return@onToggled }
                channel = i
                for ((j, o) in btns.withIndex()) if (j != i) o.active = false
                editor.channel = i; editor.points = pts()
            }
            chans.append(b)
        }
        top.append(chans)
        content.append(top)
        content.append(editor)
        content.append(Label(tr("Klicken: Punkt hinzufügen · aus dem Feld ziehen: entfernen · Pipetten: Schwarz-, Grau-, Weißpunkt · Hand: im Bild ziehen")).apply {
            addCssClass("dim-label"); wrap = true; xalign = 0f
        })
    }

    private fun targetPress(col: Int) {
        val (p, i) = Eyedroppers.curveGrab(pts(), Eyedroppers.curveInput(col, channel))
        dragIndex = i; dragY0 = p[i].second
        setPts(p); editor.points = p; send(cur)
    }

    private fun targetDrag(dy: Double) {
        val p = pts().toMutableList()
        if (dragIndex !in p.indices) return
        p[dragIndex] = p[dragIndex].first to (dragY0 - dy.roundToInt()).coerceIn(0, 255)
        setPts(p); editor.points = p; send(cur)
    }
}
