package de.photographics.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import de.photographics.core.adjust.GradientColorStop
import de.photographics.core.adjust.GradientMapAdj
import de.photographics.core.adjust.GradientMethod
import de.photographics.core.tr
import kotlin.math.abs
import kotlin.math.roundToInt

private fun rgbColor(c: Int) = Color(0xFF000000.toInt() or (c and 0xFFFFFF))

/**
 * Verlaufsumsetzung wie in Photoshop: Vorgaben, Verlaufsbalken mit Farbunterbrechungen (antippen wählt,
 * ziehen verschiebt, unter dem Balken tippen fügt hinzu, nach unten wegziehen löscht), Farbe/Position/
 * Mittelpunkt der gewählten Unterbrechung, Methode, Glättung, Dithern, Umkehren.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun GradientMapControls(adj: GradientMapAdj, onChange: (GradientMapAdj) -> Unit) {
    val cur by rememberUpdatedState(adj.copy(stops = adj.stops.sortedBy { it.location }))
    var sel by remember { mutableStateOf(0) }
    if (sel > cur.stops.lastIndex) sel = cur.stops.lastIndex
    var presetsOpen by remember { mutableStateOf(false) }
    var picking by remember { mutableStateOf(false) }

    fun setStops(list: List<GradientColorStop>, select: GradientColorStop? = null) {
        val sorted = list.sortedBy { it.location }
        if (select != null) sel = sorted.indexOf(select).coerceAtLeast(0)
        onChange(cur.copy(stops = sorted))
    }

    Box {
        OutlinedButton(onClick = { presetsOpen = true }, modifier = Modifier.fillMaxWidth()) { Text(tr("Vorgabe wählen …")) }
        DropdownMenu(presetsOpen, onDismissRequest = { presetsOpen = false }) {
            for ((name, stops) in GradientMapAdj.PRESETS) DropdownMenuItem(text = { Text(name) }, onClick = {
                presetsOpen = false; sel = 0; onChange(cur.copy(stops = stops, name = name))
            })
        }
    }

    // Verlaufsbalken und Unterbrechungen
    val fg = MaterialTheme.colorScheme.onSurface
    val accent = MaterialTheme.colorScheme.primary
    var dragIdx by remember { mutableStateOf(-1) }
    var dragDown by remember { mutableStateOf(0f) }
    Canvas(
        Modifier.fillMaxWidth().height(64.dp)
            .pointerInput(Unit) {
                val pad = 12.dp.toPx()
                fun locAt(x: Float) = ((x - pad) / (size.width - 2 * pad) * 4096).roundToInt().coerceIn(0, 4096)
                fun xOf(loc: Int) = pad + loc / 4096f * (size.width - 2 * pad)
                detectTapGestures { p ->
                    val near = cur.stops.indices.minByOrNull { abs(xOf(cur.stops[it].location) - p.x) }
                    if (near != null && abs(xOf(cur.stops[near].location) - p.x) <= 16.dp.toPx() && p.y > size.height * 0.5f) sel = near
                    else if (p.y > size.height * 0.5f) {
                        val loc = locAt(p.x)
                        val s = GradientColorStop(loc, 50, cur.copy(reverse = false).colorAt(loc / 4096.0))
                        setStops(cur.stops + s, s)
                    }
                }
            }
            .pointerInput(Unit) {
                val pad = 12.dp.toPx()
                fun locAt(x: Float) = ((x - pad) / (size.width - 2 * pad) * 4096).roundToInt().coerceIn(0, 4096)
                fun xOf(loc: Int) = pad + loc / 4096f * (size.width - 2 * pad)
                var x = 0f
                detectDragGestures(
                    onDragStart = { p ->
                        val near = cur.stops.indices.minByOrNull { abs(xOf(cur.stops[it].location) - p.x) }
                        dragIdx = if (near != null && abs(xOf(cur.stops[near].location) - p.x) <= 16.dp.toPx()) near else -1
                        if (dragIdx >= 0) sel = dragIdx
                        x = p.x; dragDown = 0f
                    },
                    onDragEnd = {
                        if (dragIdx >= 0 && dragDown > 40.dp.toPx() && cur.stops.size > 2) { setStops(cur.stops.filterIndexed { k, _ -> k != dragIdx }); sel = 0 }
                        dragIdx = -1; dragDown = 0f
                    },
                    onDragCancel = { dragIdx = -1; dragDown = 0f },
                ) { ch, d ->
                    ch.consume()
                    if (dragIdx < 0) return@detectDragGestures
                    x += d.x; dragDown += d.y
                    if (dragDown > 40.dp.toPx()) return@detectDragGestures
                    val moved = cur.stops[dragIdx].copy(location = locAt(x))
                    val list = cur.stops.toMutableList().also { it[dragIdx] = moved }.sortedBy { it.location }
                    dragIdx = list.indexOf(moved); setStops(list, moved)
                }
            },
    ) {
        val pad = 12.dp.toPx()
        val w = size.width - 2 * pad
        val barH = size.height * 0.5f
        val n = 128
        val shown = cur.copy(reverse = false)
        for (i in 0 until n) drawRect(rgbColor(shown.colorAt((i + 0.5) / n)), Offset(pad + i * w / n, 0f), Size(w / n + 1f, barH))
        val ym = barH + 6.dp.toPx(); val mh = size.height - ym - 2.dp.toPx(); val mw = 14.dp.toPx()
        for ((i, s) in cur.stops.withIndex()) {
            val x = pad + s.location / 4096f * w
            val gone = i == dragIdx && dragDown > 40.dp.toPx()
            drawRect(rgbColor(s.color).copy(alpha = if (gone) 0.3f else 1f), Offset(x - mw / 2, ym), Size(mw, mh))
            drawRect(if (i == sel) accent else fg, Offset(x - mw / 2, ym), Size(mw, mh), style = Stroke(if (i == sel) 3.dp.toPx() else 1.dp.toPx()))
        }
    }
    Text(tr("Unter dem Balken tippen: Unterbrechung hinzufügen · nach unten wegziehen: löschen"),
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

    val st = cur.stops[sel]
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.size(36.dp).background(rgbColor(st.color), RoundedCornerShape(6.dp)).border(1.dp, fg, RoundedCornerShape(6.dp)).clickable { picking = true })
        Text(tr("Farbunterbrechung {0} von {1}", sel + 1, cur.stops.size), Modifier.weight(1f))
        IconButton(onClick = { setStops(cur.stops.filterIndexed { k, _ -> k != sel }); sel = 0 }, enabled = cur.stops.size > 2) {
            Icon(Icons.Filled.Delete, tr("Unterbrechung löschen"))
        }
    }
    LabeledSlider(tr("Position"), st.location / 40.96f, 0f..100f, display = "${(st.location / 40.96f).roundToInt()} %") { v ->
        val moved = st.copy(location = (v * 40.96f).roundToInt().coerceIn(0, 4096))
        setStops(cur.stops.toMutableList().also { it[sel] = moved }, moved)
    }
    if (sel > 0 && cur.method != GradientMethod.STRIPES) {
        LabeledSlider(tr("Mittelpunkt"), st.midpoint.toFloat(), 5f..95f, display = "${st.midpoint} %") { v ->
            setStops(cur.stops.toMutableList().also { it[sel] = st.copy(midpoint = v.roundToInt()) })
        }
    }

    Text(tr("Methode"), style = MaterialTheme.typography.labelLarge)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth()) {
        for (m in GradientMethod.entries) FilterChip(selected = cur.method == m, onClick = { onChange(cur.copy(method = m)) }, label = { Text(m.label, maxLines = 1) })
    }
    if (cur.method in setOf(GradientMethod.CLASSIC, GradientMethod.LINEAR, GradientMethod.PERCEPTUAL)) {
        LabeledSlider(tr("Glättung"), cur.smoothness / 40.96f, 0f..100f, display = "${(cur.smoothness / 40.96f).roundToInt()} %") { v ->
            onChange(cur.copy(smoothness = (v * 40.96f).roundToInt().coerceIn(0, 4096)))
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(tr("Dithern"), Modifier.weight(1f)); Switch(cur.dither, { onChange(cur.copy(dither = it)) })
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(tr("Umkehren"), Modifier.weight(1f)); Switch(cur.reverse, { onChange(cur.copy(reverse = it)) })
    }

    if (picking) ColorPickerDialog(initial = 0xFF000000.toInt() or st.color, onPick = { c ->
        setStops(cur.stops.toMutableList().also { it[sel] = st.copy(color = c and 0xFFFFFF) })
    }, onDismiss = { picking = false })
}
