package de.photographics.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Colorize
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledIconToggleButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import de.photographics.app.AdjustPicker
import de.photographics.core.adjust.Eyedroppers
import de.photographics.core.adjust.HueRange
import de.photographics.core.adjust.HueSaturationAdj
import de.photographics.core.adjust.LevelsAdj
import de.photographics.core.adjust.LevelsChannel
import de.photographics.core.image.Colors
import de.photographics.core.tr
import kotlin.math.abs
import kotlin.math.roundToInt

// Pipetten und Bildregler der Korrekturen wie in Photoshops Eigenschaften-Bedienfeld: ein Knopf ist
// aktiv, Klicks im Bild liefern die Farbe unter der Einstellungsebene (EditorViewModel.AdjustPicker).

/** Meldet den Picker des Bedienfelds an, solange [active] gilt; [picker] wird stets mit aktuellen Werten gerufen. */
@Composable
internal fun RegisterPicker(active: Boolean, onPicker: (AdjustPicker?) -> Unit, picker: AdjustPicker) {
    val p by rememberUpdatedState(picker)
    DisposableEffect(active) {
        onPicker(if (active) object : AdjustPicker {
            override fun press(color: Int, shift: Boolean, alt: Boolean) = p.press(color, shift, alt)
            override fun drag(dx: Float, dy: Float, ctrl: Boolean) = p.drag(dx, dy, ctrl)
            override fun release() = p.release()
        } else null)
        onDispose { if (active) onPicker(null) }
    }
}

@Composable
private fun PickButton(checked: Boolean, onChecked: (Boolean) -> Unit, tint: Color?, badge: (@Composable () -> Unit)? = null, icon: androidx.compose.ui.graphics.vector.ImageVector = Icons.Filled.Colorize) {
    FilledIconToggleButton(checked, onChecked) {
        Box {
            if (tint != null) Box(Modifier.size(24.dp).background(MaterialTheme.colorScheme.surfaceVariant, CircleShape))
            Icon(icon, null, Modifier.size(24.dp).padding(if (tint != null) 3.dp else 0.dp), tint = tint ?: androidx.compose.material3.LocalContentColor.current)
            if (badge != null) Box(Modifier.align(Alignment.BottomEnd).size(12.dp)) { badge() }
        }
    }
}

/** Schwarz-, Grau-, Weißpunkt-Pipetten (+ optional Bildregler). Ergebnis: aktiver Modus (-1 = keiner). */
@Composable
internal fun ToneDropperRow(mode: Int, onMode: (Int) -> Unit, withTarget: Boolean, trailing: @Composable () -> Unit = {}) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        if (withTarget) PickButton(mode == TONE_TARGET, { onMode(if (it) TONE_TARGET else -1) }, null, icon = Icons.Filled.TouchApp)
        PickButton(mode == TONE_BLACK, { onMode(if (it) TONE_BLACK else -1) }, Color.Black)
        PickButton(mode == TONE_GRAY, { onMode(if (it) TONE_GRAY else -1) }, Color(0xFF808080))
        PickButton(mode == TONE_WHITE, { onMode(if (it) TONE_WHITE else -1) }, Color.White)
        Box(Modifier.weight(1f))
        trailing()
    }
}

internal const val TONE_TARGET = 0
internal const val TONE_BLACK = 1
internal const val TONE_GRAY = 2
internal const val TONE_WHITE = 3

@Composable
private fun ValueSlider(label: String, value: Float, range: ClosedFloatingPointRange<Float>, decimals: Int = 0, hue: Boolean = false, onChange: (Float) -> Unit) {
    Row(Modifier.padding(top = 8.dp)) {
        Text(label, style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
        Text(if (decimals == 0) value.roundToInt().toString() else "%.${decimals}f".format(value),
            style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
    }
    if (hue) HueStrip(range.start, range.endInclusive)
    Slider(value, onChange, valueRange = range)
}

@Composable
private fun SmallHint(text: String) = Text(text, style = MaterialTheme.typography.bodySmall,
    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))

// ---------------------------------------------------------------- Tonwertkorrektur

/** Tonwertkorrektur: Kanal, Eingabe/Gamma/Ausgabe, Schwarz-/Grau-/Weißpunkt-Pipetten (je Kanal wie Photoshop). */
@Composable
internal fun LevelsControls(adj: LevelsAdj, onChange: (LevelsAdj) -> Unit, onPicker: (AdjustPicker?) -> Unit) {
    val cur by rememberUpdatedState(adj)
    var channel by remember { mutableStateOf(0) }
    var mode by remember { mutableStateOf(-1) }
    RegisterPicker(mode >= 0, onPicker, object : AdjustPicker {
        override fun press(color: Int, shift: Boolean, alt: Boolean) {
            val c = color and 0xFFFFFF
            onChange(when (mode) { TONE_BLACK -> Eyedroppers.levelsBlack(cur, c); TONE_WHITE -> Eyedroppers.levelsWhite(cur, c); else -> Eyedroppers.levelsGray(cur, c) })
        }
    })
    ToneDropperRow(mode, { mode = it }, withTarget = false) { ChannelChoice(channel, adj::channel) { channel = it } }
    val ch = adj.channel(channel)
    fun set(c: LevelsChannel) = onChange(cur.withChannel(channel, c))
    ValueSlider(tr("Tiefen"), ch.inBlack.toFloat(), 0f..253f) { set(ch.copy(inBlack = it.roundToInt().coerceAtMost(ch.inWhite - 2))) }
    ValueSlider(tr("Mitteltöne (Gamma)"), ch.gamma, 0.1f..9.99f, decimals = 2) { set(ch.copy(gamma = (it * 100).roundToInt() / 100f)) }
    ValueSlider(tr("Lichter"), ch.inWhite.toFloat(), 2f..255f) { set(ch.copy(inWhite = it.roundToInt().coerceAtLeast(ch.inBlack + 2))) }
    ValueSlider(tr("Ausgabe Schwarz"), ch.outBlack.toFloat(), 0f..255f) { set(ch.copy(outBlack = it.roundToInt())) }
    ValueSlider(tr("Ausgabe Weiß"), ch.outWhite.toFloat(), 0f..255f) { set(ch.copy(outWhite = it.roundToInt())) }
    SmallHint(tr("Pipetten: Schwarz-, Grau- und Weißpunkt wie in Photoshop (je Kanal). Aufnahmebereich wie bei der Pipette."))
}

/** Kanalwahl RGB/Rot/Grün/Blau als Menüknopf; bearbeitete Kanäle mit Punkt. */
@Composable
private fun ChannelChoice(channel: Int, channelOf: (Int) -> LevelsChannel, onSelect: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val names = listOf(tr("RGB"), tr("Rot"), tr("Grün"), tr("Blau"))
    fun label(i: Int) = if (i > 0 && !channelOf(i).isIdentity) "${names[i]} •" else names[i]
    Box {
        OutlinedButton(onClick = { open = true }) { Text(label(channel), maxLines = 1) }
        DropdownMenu(open, { open = false }) {
            for (i in names.indices) DropdownMenuItem(text = { Text(label(i)) }, onClick = { open = false; onSelect(i) })
        }
    }
}

// ---------------------------------------------------------------- Farbton/Sättigung

/**
 * Farbton/Sättigung wie in Photoshop: Bereich (Standard oder Rottöne … Magentatöne), Regler des
 * Bereichs, Farbbalken mit ziehbaren Grenzen, Pipetten (setzen, hinzufügen, abziehen; Umschalt/Alt)
 * und Bildregler (im Bild waagerecht ziehen: Sättigung, mit Strg: Farbton).
 */
@Composable
internal fun HueSatControls(adj: HueSaturationAdj, onChange: (HueSaturationAdj) -> Unit, onPicker: (AdjustPicker?) -> Unit, onHint: (String) -> Unit) {
    val cur by rememberUpdatedState(adj)
    /** -1 = Standard (Master), sonst Index des Farbbereichs. */
    var sel by remember { mutableStateOf(-1) }
    // 0 = Bildregler, 1 = Pipette, 2 = hinzufügen, 3 = abziehen
    var mode by remember { mutableStateOf(-1) }
    if (adj.colorize && sel >= 0) sel = -1
    var dragBase by remember { mutableStateOf<HueSaturationAdj?>(null) }

    RegisterPicker(mode >= 0, onPicker, object : AdjustPicker {
        override fun press(color: Int, shift: Boolean, alt: Boolean) {
            val m = when {
                mode == 0 -> null
                shift || mode == 2 -> Eyedroppers.HuePick.ADD
                alt || mode == 3 -> Eyedroppers.HuePick.SUBTRACT
                else -> Eyedroppers.HuePick.SET
            }
            val r = Eyedroppers.hueSatPick(cur, sel, color and 0xFFFFFF, m)
            if (r == null) { onHint(tr("Grau hat keinen Farbton – bitte eine Farbe anklicken.")); dragBase = null; return }
            sel = r.first
            if (r.second != cur) onChange(r.second)
            dragBase = r.second
        }
        override fun drag(dx: Float, dy: Float, ctrl: Boolean) {
            val base = dragBase ?: return
            if (mode != 0 || sel < 0) return
            val rg = base.ranges[sel]
            val step = (dx / 2).roundToInt()
            val nr = if (ctrl) rg.copy(hue = (rg.hue + step).coerceIn(-180, 180)) else rg.copy(saturation = (rg.saturation + step).coerceIn(-100, 100))
            onChange(base.withRange(sel, nr))
        }
        override fun release() { dragBase = null }
    })

    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        PickButton(mode == 0, { mode = if (it) 0 else -1 }, null, icon = Icons.Filled.TouchApp)
        Box(Modifier.weight(1f)) {
            var open by remember { mutableStateOf(false) }
            val names = listOf(tr("Standard")) + HueRange.NAMES
            OutlinedButton(onClick = { open = true }, enabled = !adj.colorize, modifier = Modifier.fillMaxWidth()) {
                Text(names[sel + 1] + if (sel >= 0 && adj.ranges[sel].active) " •" else "", maxLines = 1)
            }
            DropdownMenu(open, { open = false }) {
                names.forEachIndexed { i, n ->
                    val edited = i > 0 && adj.ranges[i - 1].active
                    DropdownMenuItem(text = { Text(if (edited) "$n •" else n) }, onClick = { open = false; sel = i - 1 })
                }
            }
        }
    }
    val colorize = adj.colorize
    val (h, s, l) = if (sel < 0) Triple(adj.hue, adj.saturation, adj.lightness) else adj.ranges[sel].let { Triple(it.hue, it.saturation, it.lightness) }
    fun change(nh: Int = h, ns: Int = s, nl: Int = l) = onChange(
        if (sel < 0) cur.copy(hue = nh, saturation = ns, lightness = nl)
        else cur.withRange(sel, cur.ranges[sel].copy(hue = nh, saturation = ns, lightness = nl)))
    // Färben: Farbton 0…360 und Sättigung 0…100 wie in Photoshop
    ValueSlider(tr("Farbton"), h.toFloat(), if (colorize) 0f..360f else -180f..180f, hue = true) { change(nh = it.roundToInt()) }
    ValueSlider(tr("Sättigung"), s.toFloat(), if (colorize) 0f..100f else -100f..100f) { change(ns = it.roundToInt()) }
    ValueSlider(tr("Helligkeit"), l.toFloat(), -100f..100f) { change(nl = it.roundToInt()) }
    Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(tr("Färben"), style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
        Switch(colorize, { on ->
            // Photoshop setzt beim Färben Farbton/Sättigung auf 0/25/0 und schaltet auf Standard
            sel = -1
            onChange(if (on) cur.copy(colorize = true, hue = 0, saturation = 25, lightness = 0) else cur.copy(colorize = false, hue = 0, saturation = 0, lightness = 0))
        })
    }
    Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        val badge: @Composable (androidx.compose.ui.graphics.vector.ImageVector) -> Unit = { v ->
            Icon(v, null, Modifier.size(12.dp).background(MaterialTheme.colorScheme.surface, CircleShape))
        }
        val off = colorize
        if (!off) {
            PickButton(mode == 1, { mode = if (it) 1 else -1 }, null)
            PickButton(mode == 2, { mode = if (it) 2 else -1 }, null, badge = { badge(Icons.Filled.Add) })
            PickButton(mode == 3, { mode = if (it) 3 else -1 }, null, badge = { badge(Icons.Filled.Remove) })
        }
    }
    HueRangeBar(adj, sel) { r -> if (sel >= 0) onChange(cur.withRange(sel, r)) }
    if (sel >= 0) adj.ranges[sel].let {
        Text("${it.b1}° / ${it.b2}° – ${it.b3}° \\ ${it.b4}°", style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    SmallHint(tr("Pipetten und Bildregler nehmen die Farbe unter der Einstellungsebene auf. Aufnahmebereich wie bei der Pipette."))
}

/**
 * Zwei Farbbalken wie in Photoshop: oben die Eingangsfarbtöne, unten, wohin sie wandern. Bei einem
 * gewählten Bereich dazwischen dessen Grenzen (innen dunkel, Übergänge heller); Griffe und Mitte ziehbar.
 */
@Composable
private fun HueRangeBar(adj: HueSaturationAdj, selected: Int, onRange: (HueRange) -> Unit) {
    val cur by rememberUpdatedState(adj)
    val sel by rememberUpdatedState(selected)
    val fg = MaterialTheme.colorScheme.onSurface
    val map = remember(adj) { adj.compile() }
    fun startHue() = (if (sel >= 0) cur.ranges[sel].center else 0f) - 180f
    Canvas(
        Modifier.fillMaxWidth().height(64.dp).padding(vertical = 4.dp).pointerInput(Unit) {
            var dragging = -1
            var grab = FloatArray(4)
            var sx = 0f
            fun rel(v: Int) = (((v % 360) + 360) % 360).toFloat()
            fun xOf(h: Float) = (((h - startHue()) % 360f + 360f) % 360f) / 360f * size.width
            detectDragGestures(
                onDragStart = { p ->
                    sx = p.x
                    if (sel < 0) { dragging = -1; return@detectDragGestures }
                    val r = cur.ranges[sel]
                    val xs = listOf(r.b1, r.b2, r.b3, r.b4).map { xOf(it.toFloat()) }
                    val near = xs.indices.minByOrNull { abs(xs[it] - p.x) }!!
                    dragging = if (abs(xs[near] - p.x) <= 16.dp.toPx()) near else if (p.x > xs[1] && p.x < xs[2]) 4 else -1
                    val base = r.b1.toFloat()
                    grab = floatArrayOf(base, base + rel(r.b2 - r.b1), base + rel(r.b3 - r.b1), base + rel(r.b4 - r.b1))
                },
                onDragEnd = { dragging = -1 },
            ) { ch, _ ->
                if (dragging < 0 || sel < 0) return@detectDragGestures
                ch.consume()
                // Mitte fest: die Ansicht bleibt beim Ziehen stehen (Anfang des Balkens vom Druck)
                val d = (ch.position.x - sx) / size.width * 360f
                val u = grab.copyOf()
                if (dragging == 4) for (k in 0..3) u[k] += d
                else {
                    val k = dragging
                    val lo = if (k == 0) u[3] - 360f else u[k - 1]
                    val hi = if (k == 3) u[0] + 360f else u[k + 1]
                    u[k] = (u[k] + d).coerceIn(lo, hi)
                }
                fun n(v: Float) = ((v.roundToInt() % 360) + 360) % 360
                onRange(cur.ranges[sel].copy(b1 = n(u[0]), b2 = n(u[1]), b3 = n(u[2]), b4 = n(u[3])))
            }
        },
    ) {
        val w = size.width
        val barH = 14.dp.toPx()
        val n = maxOf(60, (w / 3).toInt())
        val start = (if (selected >= 0) adj.ranges[selected].center else 0f) - 180f
        val tmp = FloatArray(3)
        for (i in 0 until n) {
            val h = start + (i + 0.5f) / n * 360f
            Colors.hslToRgb(((h % 360f) + 360f) % 360f, 1f, 0.5f, tmp)
            val inC = ((tmp[0] * 255).roundToInt() shl 16) or ((tmp[1] * 255).roundToInt() shl 8) or (tmp[2] * 255).roundToInt()
            val outC = map.map(inC)
            val x0 = i * w / n; val ww = w / n + 0.6f
            drawRect(Color(0xFF000000.toInt() or inC), Offset(x0, 0f), Size(ww, barH))
            drawRect(Color(0xFF000000.toInt() or (outC and 0xFFFFFF)), Offset(x0, size.height - barH), Size(ww, barH))
        }
        if (selected < 0) return@Canvas
        val r = adj.ranges[selected]
        fun xOf(h: Float) = (((h - start) % 360f + 360f) % 360f) / 360f * w
        val yMid = barH + 2f; val hMid = size.height - 2 * barH - 4f
        val x1 = xOf(r.b1.toFloat()); val x2 = xOf(r.b2.toFloat()); val x3 = xOf(r.b3.toFloat()); val x4 = xOf(r.b4.toFloat())
        fun seg(a: Float, b: Float, c: Color) {
            if (b >= a) drawRect(c, Offset(a, yMid), Size(b - a, hMid))
            else { drawRect(c, Offset(a, yMid), Size(w - a, hMid)); drawRect(c, Offset(0f, yMid), Size(b, hMid)) }
        }
        seg(x1, x2, fg.copy(alpha = 0.25f)); seg(x2, x3, fg.copy(alpha = 0.55f)); seg(x3, x4, fg.copy(alpha = 0.25f))
        for (x in floatArrayOf(x1, x2, x3, x4)) drawRect(fg, Offset(x - 1.5f, yMid - 3f), Size(3f, hMid + 6f))
    }
}
