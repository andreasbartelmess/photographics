package de.photographics.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AssistChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import de.photographics.app.EditorUiState
import de.photographics.app.EditorViewModel
import de.photographics.core.tr

/** Eine Zeile wie im Ebenenbedienfeld: gewählt hervorgehoben, langes Drücken = umbenennen. */
@Composable
private fun PaneRow(text: String, selected: Boolean, dot: Color? = null, dim: Boolean = false, onClick: () -> Unit, onLong: (() -> Unit)? = null) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 1.dp).clip(RoundedCornerShape(12.dp))
            .background(if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
            .combinedClickable(onClick = onClick, onLongClick = onLong).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (dot != null) { Box(Modifier.size(12.dp).background(dot, RoundedCornerShape(3.dp))); Spacer(Modifier.width(12.dp)) }
        Text(text, style = MaterialTheme.typography.bodyLarge, color = if (dim) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ColumnScope.Commands(content: @Composable () -> Unit) {
    HorizontalDivider()
    FlowRow(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) { content() }
}

/** Kanäle: RGB und Farbkanäle ansehen, Alphakanäle (gespeicherte Auswahlen) laden und verwalten. */
@Composable
fun ColumnScope.ChannelsPane(state: EditorUiState, vm: EditorViewModel) {
    var alpha by remember { mutableStateOf(-1) }
    var rename by remember { mutableStateOf<Int?>(null) }
    LazyColumn(Modifier.weight(1f)) {
        val base = listOf(Triple("RGB", null, 0), Triple(tr("Rot"), Color(0xFFE03030), 1), Triple(tr("Grün"), Color(0xFF30B040), 2), Triple(tr("Blau"), Color(0xFF3060E0), 3))
        itemsIndexed(base) { _, (n, dot, v) -> PaneRow(n, alpha < 0 && state.channelView == v, dot, onClick = { alpha = -1; vm.setChannelView(v) }) }
        itemsIndexed(state.channelNames) { i, n -> PaneRow(n, alpha == i, Color.Gray, onClick = { alpha = i; vm.setChannelView(0) }, onLong = { rename = i }) }
    }
    if (state.channelNames.isEmpty()) Text(tr("Mit „Auswahl speichern“ entsteht ein Alphakanal."), style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp))
    Commands {
        AssistChip(onClick = { vm.saveSelectionChannel() }, label = { Text(tr("Auswahl speichern")) }, enabled = state.hasSelection)
        AssistChip(onClick = { vm.channelToSelection(alpha) }, label = { Text(tr("Als Auswahl laden")) }, enabled = alpha >= 0)
        AssistChip(onClick = { vm.deleteChannel(alpha); alpha = -1 }, label = { Text(tr("Löschen")) }, enabled = alpha >= 0)
    }
    rename?.let { i -> RenameDialog(state.channelNames.getOrElse(i) { "" }, onRename = { vm.renameChannel(i, it); rename = null }, onDismiss = { rename = null }) }
}

/** Pfade: Arbeitspfad und gesicherte Pfade; als Auswahl laden, füllen, Kontur, aus Auswahl, speichern, löschen. */
@Composable
fun ColumnScope.PathsPane(state: EditorUiState, vm: EditorViewModel) {
    var rename by remember { mutableStateOf<Int?>(null) }
    var saveWork by remember { mutableStateOf(false) }
    var clipping by remember { mutableStateOf(false) }
    LazyColumn(Modifier.weight(1f)) {
        if (state.workPath != null) item { PaneRow(tr("Arbeitspfad"), state.selectedPath < 0, dim = true, onClick = { vm.selectPath(-1) }, onLong = { saveWork = true }) }
        itemsIndexed(state.paths) { i, p -> PaneRow(if (p.clipFlatness != null) p.name + " · " + tr("Beschneidungspfad") else p.name, state.selectedPath == i, onClick = { vm.selectPath(i) }, onLong = { rename = i }) }
    }
    val has = state.workPath != null || state.paths.isNotEmpty()
    if (!has) Text(tr("Noch keine Pfade – Zeichenstift oder Formwerkzeug im Modus „Pfad“"), style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp))
    Commands {
        AssistChip(onClick = { vm.pathToSelection() }, label = { Text(tr("Als Auswahl laden")) }, enabled = has)
        AssistChip(onClick = { vm.fillPath() }, label = { Text(tr("Füllen")) }, enabled = has)
        AssistChip(onClick = { vm.strokePath() }, label = { Text(tr("Kontur")) }, enabled = has)
        AssistChip(onClick = { vm.pathFromSelection() }, label = { Text(tr("Aus Auswahl")) }, enabled = state.hasSelection)
        AssistChip(onClick = { saveWork = true }, label = { Text(tr("Speichern")) }, enabled = state.workPath != null)
        AssistChip(onClick = { clipping = true }, label = { Text(tr("Beschneidungspfad")) }, enabled = state.paths.isNotEmpty())
        AssistChip(onClick = { vm.deletePath() }, label = { Text(tr("Löschen")) }, enabled = has)
    }
    if (clipping) ClippingPathDialog(state.paths, state.selectedPath, onOk = { i, f -> vm.setClippingPath(i, f); clipping = false }, onDismiss = { clipping = false })
    rename?.let { i -> RenameDialog(state.paths.getOrNull(i)?.name ?: "", onRename = { vm.renamePath(i, it); rename = null }, onDismiss = { rename = null }) }
    if (saveWork) RenameDialog(tr("Pfad {0}", state.paths.size + 1), onRename = { vm.saveWorkPath(it); saveWork = false }, onDismiss = { saveWork = false })
}

/** Photoshop „Beschneidungspfad …“: Pfad (oder ohne) und Kurvennäherung in Gerätepixeln (0 = Drucker). */
@Composable
private fun ClippingPathDialog(paths: List<de.photographics.core.vector.NamedPath>, selected: Int, onOk: (Int, Float) -> Unit, onDismiss: () -> Unit) {
    val cur = paths.indexOfFirst { it.clipFlatness != null }
    var pick by remember { mutableStateOf(if (cur >= 0) cur else selected.coerceAtLeast(0)) }
    var flat by remember { mutableStateOf((paths.getOrNull(cur)?.clipFlatness ?: 0f).toString()) }
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr("Beschneidungspfad")) },
        text = {
            androidx.compose.foundation.layout.Column {
                (listOf(-1 to tr("Ohne")) + paths.mapIndexed { i, p -> i to p.name }).forEach { (i, n) ->
                    androidx.compose.foundation.layout.Row(Modifier.fillMaxWidth().clickable { pick = i }.padding(vertical = 4.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        androidx.compose.material3.RadioButton(pick == i, { pick = i }); Text(n)
                    }
                }
                androidx.compose.material3.OutlinedTextField(flat, { flat = it }, label = { Text(tr("Kurvennäherung (Gerätepixel, 0 = Standard des Druckers)")) },
                    singleLine = true, enabled = pick >= 0, modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
            }
        },
        confirmButton = { androidx.compose.material3.TextButton(onClick = { onOk(pick, flat.replace(',', '.').toFloatOrNull() ?: 0f) }) { Text(tr("OK")) } },
        dismissButton = { androidx.compose.material3.TextButton(onClick = onDismiss) { Text(tr("Abbrechen")) } },
    )
}

/**
 * Info (wie Photoshop): Werte unter dem Zeiger bzw. der letzten Berührung mit Pipette/Farbaufnahme in
 * zwei wählbaren Anzeigen, Lage, Farbaufnahmepunkte #1 … #10; beim Bearbeiten einer Einstellungsebene
 * „vorher/nachher“.
 */
@Composable
fun ColumnScope.InfoPane(state: EditorUiState, vm: EditorViewModel) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val prefs = remember { ctx.getSharedPreferences("info", android.content.Context.MODE_PRIVATE) }
    var m1 by remember { mutableStateOf(runCatching { de.photographics.core.color.ReadoutMode.valueOf(prefs.getString("m1", "RGB")!!) }.getOrDefault(de.photographics.core.color.ReadoutMode.RGB)) }
    var m2 by remember { mutableStateOf(runCatching { de.photographics.core.color.ReadoutMode.valueOf(prefs.getString("m2", "LAB")!!) }.getOrDefault(de.photographics.core.color.ReadoutMode.LAB)) }
    val info = state.info
    val profile = state.docProfile
    androidx.compose.foundation.lazy.LazyColumn(Modifier.weight(1f).padding(horizontal = 16.dp)) {
        item {
            androidx.compose.foundation.layout.Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
                ReadoutChoice(m1, Modifier.weight(1f)) { m1 = it; prefs.edit().putString("m1", it.name).apply() }
                ReadoutChoice(m2, Modifier.weight(1f)) { m2 = it; prefs.edit().putString("m2", it.name).apply() }
            }
            androidx.compose.foundation.layout.Row(Modifier.fillMaxWidth()) {
                for (m in listOf(m1, m2)) androidx.compose.foundation.layout.Column(Modifier.weight(1f)) {
                    val vals = info?.cursor?.let { (now, before) -> m.format(before ?: now, profile, before?.let { now }) } ?: m.names().map { it to "" }
                    for ((n, v) in vals) InfoValue(n, v)
                }
            }
            Text(info?.pos?.let { "X: ${it.first}   Y: ${it.second}" } ?: "X: –   Y: –", style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 6.dp))
            androidx.compose.material3.HorizontalDivider()
        }
        val samplers = info?.samplers ?: emptyList()
        itemsIndexed(samplers) { i, (now, before) ->
            androidx.compose.foundation.layout.Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = androidx.compose.ui.Alignment.Top) {
                Text("#${i + 1}", style = MaterialTheme.typography.labelLarge, modifier = Modifier.width(32.dp))
                for ((n, v) in m1.format(before ?: now, profile, before?.let { now })) androidx.compose.foundation.layout.Box(Modifier.weight(1f)) { InfoValue(n, v) }
            }
        }
        if (state.colorSamplers.isEmpty()) item {
            Text(tr("Mit dem Farbaufnahme-Werkzeug bis zu zehn Messpunkte setzen; aus dem Bild ziehen löscht sie."), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 8.dp))
        }
    }
}

@Composable
private fun InfoValue(name: String, value: String) = androidx.compose.foundation.layout.Row {
    Text("$name:", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(24.dp))
    Text(value, style = MaterialTheme.typography.bodyMedium, fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace)
}

@Composable
private fun ReadoutChoice(mode: de.photographics.core.color.ReadoutMode, modifier: Modifier, onChange: (de.photographics.core.color.ReadoutMode) -> Unit) {
    var open by remember { mutableStateOf(false) }
    androidx.compose.foundation.layout.Box(modifier) {
        androidx.compose.material3.OutlinedButton(onClick = { open = true }, modifier = Modifier.fillMaxWidth()) { Text(mode.label, maxLines = 1) }
        androidx.compose.material3.DropdownMenu(open, { open = false }) {
            for (m in de.photographics.core.color.ReadoutMode.entries) androidx.compose.material3.DropdownMenuItem(text = { Text(m.label) }, onClick = { open = false; onChange(m) })
        }
    }
}
