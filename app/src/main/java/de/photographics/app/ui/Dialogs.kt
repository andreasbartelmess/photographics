package de.photographics.app.ui

import de.photographics.core.tr
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.Switch
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Compare
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

/** Schwebende Karte mit Live-Vorschau (das Bild bleibt sichtbar). */
@Composable
fun FilterPanel(spec: FilterSpec, onPreview: (FloatArray) -> Unit, onApply: () -> Unit, onCancel: () -> Unit, modifier: Modifier = Modifier,
                onCompare: ((Boolean) -> Unit)? = null, initial: FloatArray? = null) {
    // [initial]: gespeicherte Werte (Smartfilter nachregeln), sonst die Grundeinstellung
    val values = remember(spec, initial) { mutableStateListOf(*spec.params.mapIndexed { i, p -> initial?.getOrNull(i) ?: p.default }.toTypedArray()) }
    LaunchedEffect(spec) { onPreview(values.toFloatArray()) }
    PanelCard(spec.icon, spec.label, modifier, onCompare = onCompare, actions = {
        PanelActions(
            onReset = { for (i in values.indices) values[i] = spec.params[i].default; onPreview(values.toFloatArray()) },
            onCancel = onCancel, onApply = onApply,
        )
    }) {
        ParamControls(spec.params, values) { onPreview(values.toFloatArray()) }
    }
}

/** „Vorher“: solange gedrückt, zeigt das Bild den Stand ohne die laufende Vorschau. */
@Composable
fun CompareButton(onCompare: (Boolean) -> Unit) {
    val cb by androidx.compose.runtime.rememberUpdatedState(onCompare)
    var held by remember { androidx.compose.runtime.mutableStateOf(false) }
    val label = tr("Vorher")
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = if (held) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent,
        modifier = Modifier
            .semantics { contentDescription = tr("Gedrückt halten, um den Stand vorher zu sehen") }
            .pointerInput(Unit) {
                detectTapGestures(onPress = {
                    held = true; cb(true)
                    try { tryAwaitRelease() } finally { held = false; cb(false) }
                })
            },
    ) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Compare, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(6.dp))
            Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        }
    }
}

/** Gemeinsamer Rahmen der schwebenden Panels. */
@Composable
fun PanelCard(
    icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, modifier: Modifier = Modifier,
    /** Schaltflächen am unteren Rand – bleiben sichtbar, auch wenn der Inhalt scrollt. */
    actions: (@Composable () -> Unit)? = null,
    /** Gedrückt halten zum Vergleichen (Knopf „Vorher“ neben dem Titel). */
    onCompare: ((Boolean) -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    Surface(modifier, color = MaterialTheme.colorScheme.surfaceContainerHigh, shadowElevation = 6.dp, shape = RoundedCornerShape(28.dp)) {
        Column(Modifier.heightIn(max = 720.dp).padding(start = 24.dp, end = 24.dp, top = 20.dp, bottom = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(12.dp))
                Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                if (onCompare != null) CompareButton(onCompare)
            }
            Spacer(Modifier.height(8.dp))
            val scroll = rememberScrollState()
            Column(Modifier.weight(1f, fill = false).verticalScroll(scroll)) { content() }
            if (actions != null) {
                if (scroll.maxValue > 0) androidx.compose.material3.HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                actions()
            }
        }
    }
}

@Composable
fun PanelActions(onReset: (() -> Unit)?, onCancel: (() -> Unit)?, onApply: () -> Unit, applyLabel: String = tr("Anwenden")) {
    Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        if (onReset != null) TextButton(onClick = onReset) { Text(tr("Zurücksetzen")) }
        Spacer(Modifier.weight(1f))
        if (onCancel != null) OutlinedButton(onClick = onCancel) { Text(tr("Abbrechen")) }
        Button(onClick = onApply) { Text(applyLabel) }
    }
}

/** Regler, Schalter, Farbtonleisten und Auswahlfelder für eine Parameterliste. */
@Composable
fun ParamControls(params: List<FilterParam>, values: MutableList<Float>, onChange: () -> Unit) {
    // Gruppen (Ausgabekanal, Farben, Tiefen/Mitteltöne/Lichter): Auswahl wie in Photoshop, nur deren Regler sichtbar
    val groups = remember(params) { params.mapNotNull { it.group }.distinct() }
    var group by remember(params) { mutableStateOf(groups.firstOrNull()) }
    var chooserShown = false
    for ((i, p) in params.withIndex()) {
        if (p.group != null && !chooserShown) {
            chooserShown = true
            if (groups.size > 1) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (g in groups) FilterChip(g == group, { group = g }, label = { Text(g, maxLines = 1) })
            }
        }
        if (p.group != null && p.group != group) continue
        when (p.kind) {
            ParamKind.SWITCH -> Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(p.label, style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
                Switch(values[i] >= 0.5f, { values[i] = if (it) 1f else 0f; onChange() })
            }
            ParamKind.CHOICE -> {
                Text(p.label, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 8.dp))
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(top = 4.dp)) {
                    p.choices.forEachIndexed { k, label ->
                        SegmentedButton(
                            selected = values[i].toInt() == k,
                            onClick = { values[i] = k.toFloat(); onChange() },
                            shape = SegmentedButtonDefaults.itemShape(k, p.choices.size),
                        ) { Text(label, maxLines = 1) }
                    }
                }
            }
            else -> {
                Row(Modifier.padding(top = 8.dp)) {
                    Text(p.label, style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
                    Text(format(values[i], p.decimals), style = MaterialTheme.typography.labelLarge, color = valueColor)
                }
                if (p.kind == ParamKind.HUE) HueStrip(p.min, p.max)
                Slider(values[i], { values[i] = it; onChange() }, valueRange = p.min..p.max)
            }
        }
    }
}

/** Farbspektrum über einem Farbton-Regler. */
@Composable
internal fun HueStrip(min: Float, max: Float) {
    val colors = (0..12).map { k ->
        val h = ((min + (max - min) * k / 12f) % 360f + 360f) % 360f
        Color(android.graphics.Color.HSVToColor(floatArrayOf(h, 0.75f, 0.95f)))
    }
    Box(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 2.dp).height(6.dp).background(Brush.horizontalGradient(colors), RoundedCornerShape(3.dp)))
}

private fun format(v: Float, decimals: Int) = if (decimals == 0) v.roundToInt().toString() else "%.${decimals}f".format(v)

@Composable
fun NewDocumentDialog(onCreate: (Int, Int, Boolean) -> Unit, onDismiss: () -> Unit) {
    var w by remember { mutableStateOf("2000") }
    var h by remember { mutableStateOf("1500") }
    var transparent by remember { mutableStateOf(false) }
    val presets = listOf("1920×1080" to (1920 to 1080), "3000×2000" to (3000 to 2000), tr("A4 300 dpi") to (2480 to 3508), "1080×1080" to (1080 to 1080))
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr("Neues Dokument")) },
        text = {
            Column {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for ((label, size) in presets.take(2)) FilterChip(false, { w = size.first.toString(); h = size.second.toString() }, { Text(label) })
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for ((label, size) in presets.drop(2)) FilterChip(false, { w = size.first.toString(); h = size.second.toString() }, { Text(label) })
                }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    NumberField(tr("Breite"), w, { w = it }, Modifier.weight(1f))
                    NumberField(tr("Höhe"), h, { h = it }, Modifier.weight(1f))
                }
                Row(Modifier.clickable { transparent = !transparent }, verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(transparent, { transparent = it })
                    Text(tr("Transparenter Hintergrund"))
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val ww = w.toIntOrNull()?.coerceIn(1, 30000); val hh = h.toIntOrNull()?.coerceIn(1, 30000)
                if (ww != null && hh != null) onCreate(ww, hh, transparent)
            }) { Text(tr("Erstellen")) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Abbrechen")) } },
    )
}

@Composable
fun NumberField(label: String, value: String, onChange: (String) -> Unit, modifier: Modifier = Modifier) {
    OutlinedTextField(
        value = value,
        onValueChange = { v -> onChange(v.filter { it.isDigit() }.take(5)) },
        label = { Text(label) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        modifier = modifier,
    )
}

@Composable
fun RenameDialog(initial: String, onRename: (String) -> Unit, onDismiss: () -> Unit) {
    var name by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr("Ebene umbenennen")) },
        text = { OutlinedTextField(name, { name = it }, singleLine = true) },
        confirmButton = { TextButton(onClick = { if (name.isNotBlank()) onRename(name.trim()) }) { Text("OK") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Abbrechen")) } },
    )
}

@Composable
fun WarningsDialog(warnings: List<String>, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr("Hinweise zum Import")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                for (w in warnings) Text("• $w", Modifier.padding(vertical = 2.dp))
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("OK") } },
    )
}

/** HSV-Farbwähler mit Hex-Eingabe, zuletzt verwendeten Farben und der aktiven Farbfeldbibliothek. */
@Composable
fun ColorPickerDialog(
    initial: Int, onPick: (Int) -> Unit, onDismiss: () -> Unit,
    recent: List<Int> = emptyList(), palette: de.photographics.core.color.Palette? = null,
) {
    val hsv = remember { FloatArray(3).also { android.graphics.Color.colorToHSV(initial, it) } }
    var h by remember { mutableStateOf(hsv[0]) }
    var s by remember { mutableStateOf(hsv[1]) }
    var v by remember { mutableStateOf(hsv[2]) }
    val color = android.graphics.Color.HSVToColor(floatArrayOf(h, s, v))
    var hex by remember(color) { mutableStateOf("%06X".format(color and 0xFFFFFF)) }
    val swatches = listOf(
        0xFF000000, 0xFFFFFFFF, 0xFF808080, 0xFFE53935, 0xFFFB8C00, 0xFFFDD835,
        0xFF43A047, 0xFF1E88E5, 0xFF8E24AA, 0xFFF5D0B5, 0xFFC68642, 0xFF6D4C41,
    ).map { it.toInt() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr("Farbe")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Box(Modifier.fillMaxWidth().height(48.dp).background(Color(color), RoundedCornerShape(8.dp)))
                Spacer(Modifier.height(8.dp))
                // Verlauf in der Spur zeigt, wohin der Regler die Farbe verändert
                val hues = (0..6).map { Color(android.graphics.Color.HSVToColor(floatArrayOf(it * 60f, 1f, 1f))) }
                ColorSlider(tr("Farbton"), h, 0f..360f, hues) { h = it }
                ColorSlider(tr("Sättigung"), s, 0f..1f, listOf(
                    Color(android.graphics.Color.HSVToColor(floatArrayOf(h, 0f, v))), Color(android.graphics.Color.HSVToColor(floatArrayOf(h, 1f, v))),
                )) { s = it }
                ColorSlider(tr("Helligkeit"), v, 0f..1f, listOf(Color.Black, Color(android.graphics.Color.HSVToColor(floatArrayOf(h, s, 1f))))) { v = it }
                OutlinedTextField(
                    value = hex,
                    onValueChange = { t ->
                        hex = t.uppercase().filter { it in "0123456789ABCDEF" }.take(6)
                        if (hex.length == 6) {
                            val c = hex.toInt(16) or 0xFF000000.toInt()
                            val out = FloatArray(3); android.graphics.Color.colorToHSV(c, out)
                            h = out[0]; s = out[1]; v = out[2]
                        }
                    },
                    label = { Text(tr("Hex")) },
                    singleLine = true,
                )
                val take = { c: Int -> val o = FloatArray(3); android.graphics.Color.colorToHSV(c, o); h = o[0]; s = o[1]; v = o[2] }
                if (recent.isNotEmpty()) {
                    Text(tr("Zuletzt verwendet"), style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 12.dp, bottom = 4.dp))
                    Row(Modifier.scrollRow(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (c in recent) Swatch(c) { take(c) }
                    }
                }
                Text(palette?.name ?: tr("Schnellfarben"), style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 12.dp, bottom = 4.dp))
                androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (c in palette?.swatches?.map { it.color } ?: swatches) Swatch(c) { take(c) }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onPick(color) }) { Text("OK") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Abbrechen")) } },
    )
}

@Composable
private fun Swatch(c: Int, onClick: () -> Unit) {
    Box(
        Modifier.size(32.dp).background(Color(c), CircleShape).border(1.dp, Color.Gray, CircleShape).clickable(onClick = onClick),
    )
}

/** Regler mit Farbverlauf in der Spur (Farbwähler): Tippen oder Ziehen setzt den Wert. */
@Composable
private fun ColorSlider(label: String, value: Float, range: ClosedFloatingPointRange<Float>, colors: List<Color>, onChange: (Float) -> Unit) {
    val change by androidx.compose.runtime.rememberUpdatedState(onChange)
    val span = range.endInclusive - range.start
    val knobBorder = MaterialTheme.colorScheme.outline
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 4.dp)) {
        Text(label, Modifier.width(84.dp), style = MaterialTheme.typography.bodySmall)
        androidx.compose.foundation.Canvas(
            Modifier.weight(1f).height(32.dp)
                .pointerInput(range) {
                    detectTapGestures { p -> change(range.start + (p.x / size.width).coerceIn(0f, 1f) * span) }
                }
                .pointerInput(range) {
                    detectHorizontalDragGestures { ch, _ ->
                        ch.consume(); change(range.start + (ch.position.x / size.width).coerceIn(0f, 1f) * span)
                    }
                },
        ) {
            val r = 10.dp.toPx()
            val barH = 12.dp.toPx()
            val top = (size.height - barH) / 2
            drawRoundRect(
                androidx.compose.ui.graphics.Brush.horizontalGradient(colors, r, size.width - r),
                topLeft = androidx.compose.ui.geometry.Offset(0f, top), size = androidx.compose.ui.geometry.Size(size.width, barH),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(barH / 2),
            )
            val x = r + (size.width - 2 * r) * ((value - range.start) / span).coerceIn(0f, 1f)
            val c = androidx.compose.ui.geometry.Offset(x, size.height / 2)
            drawCircle(Color.Black.copy(alpha = 0.25f), r + 1.5f, c.copy(y = c.y + 1.5f))
            drawCircle(Color.White, r, c)
            drawCircle(knobBorder, r, c, style = androidx.compose.ui.graphics.drawscope.Stroke(1.dp.toPx()))
        }
    }
}

@Composable
fun LabeledSlider(label: String, value: Float, range: ClosedFloatingPointRange<Float>, display: String? = null, onDone: (() -> Unit)? = null, onChange: (Float) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.width(84.dp), style = MaterialTheme.typography.bodySmall)
        Slider(value, onChange, Modifier.weight(1f), valueRange = range, onValueChangeFinished = onDone)
        if (display != null) Text(display, Modifier.width(48.dp), style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
fun ShortcutsDialog(onDismiss: () -> Unit) {
    val gestures = listOf(
        tr("Stift") to tr("malt mit Druckstärke; Radier-Ende = Radiergummi; Seitentaste = Pipette"),
        tr("Stift schwebend") to tr("zeigt die Pinselgröße vorab an"),
        tr("1 Finger") to tr("im Stift-Modus verschieben, sonst Werkzeug"),
        tr("2 Finger ziehen/spreizen") to tr("verschieben und zoomen"),
        tr("2 Finger tippen") to tr("Rückgängig"),
        tr("3 Finger tippen") to tr("Wiederholen"),
        tr("Regler am linken Rand") to tr("Pinselgröße und Deckkraft"),
        tr("Maus") to tr("Rad = Zoom, Rechts-/Mittelklick = verschieben"),
    )
    val keys = listOf(
        "V / M / C" to tr("Verschieben / Auswahl / Freistellen"),
        "B / E / I" to tr("Pinsel / Radiergummi / Pipette"),
        tr("S / J / Umschalt+J") to tr("Kopierstempel / Bereichsreparatur / Reparatur-Pinsel"),
        tr("R / Umschalt+R / O / Umschalt+O") to tr("Weich- / Scharfzeichner / Abwedler / Nachbelichter"),
        "[  ]" to tr("Pinsel kleiner / größer"),
        "1 … 0" to tr("Deckkraft 10 … 100 %"),
        tr("Leertaste halten") to tr("Ansicht verschieben"),
        tr("Strg+Z / Strg+Umschalt+Z") to tr("Rückgängig / Wiederholen"),
        tr("Strg+Y / Strg+Umschalt+Y") to tr("Farbproof / Farbumfang-Warnung"),
        tr("Strg+S / Strg+O / Strg+N") to tr("Speichern / Öffnen / Neu"),
        tr("Strg+A / Strg+D / Strg+Umschalt+I") to tr("Alles / Aufheben / Auswahl umkehren"),
        tr("Strg+J / Strg+E") to tr("Ebene durch Kopie / Auf eine Ebene reduzieren"),
        tr("Strg+Umschalt+E") to tr("Exportieren als …"),
        tr("Strg+L / Strg+U / Strg+I") to tr("Tonwert / Farbton/Sättigung / Umkehren"),
        tr("Strg+0 / Strg+1 / Strg± ") to tr("Einpassen / 100 % / Zoom"),
        tr("Tab / F / Entf") to tr("Panels / Vollbild / Auswahl löschen"),
        "X / D" to tr("Vorder- und Hintergrundfarbe tauschen / Schwarz-Weiß"),
        "F5" to tr("Pinseleinstellungen"),
        tr("Strg+Alt+G") to tr("Schnittmaske erstellen / zurückwandeln"),
        tr("Strg+R / Strg+; / Strg+Umschalt+;") to tr("Lineale / Hilfslinien / Ausrichten ein-aus"),
        tr("Alt+Entf / Strg+Entf") to tr("Mit Vordergrund- / Hintergrundfarbe füllen"),
    )
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr("Gesten & Tastaturkürzel")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(tr("Gesten"), style = MaterialTheme.typography.titleSmall)
                for ((k, v) in gestures) ShortcutRow(k, v)
                Spacer(Modifier.height(12.dp))
                Text(tr("Tastatur"), style = MaterialTheme.typography.titleSmall)
                for ((k, v) in keys) ShortcutRow(k, v)
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("OK") } },
    )
}

@Composable
private fun ShortcutRow(key: String, desc: String) {
    Row(Modifier.padding(vertical = 3.dp)) {
        Text(key, Modifier.width(150.dp), style = MaterialTheme.typography.labelMedium, color = valueColor)
        Text(desc, style = MaterialTheme.typography.bodySmall)
    }
}
