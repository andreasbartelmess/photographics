package de.photographics.app.ui

import de.photographics.core.export.ExportFormat
import de.photographics.core.export.ExportPreset
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.SaveAs
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.photographics.app.AppSettings
import de.photographics.app.EditorUiState
import de.photographics.app.ImageIO
import de.photographics.app.exportSpec
import de.photographics.core.tr
import kotlin.math.roundToInt

/**
 * Exportieren als (wie Photoshop): Vorgaben, Format (JPEG, PNG, WebP), Qualität, Größe als Prozent oder
 * lange Kante, sRGB und ein Zusatz für den Dateinamen. Sind mehrere Dokumente geöffnet, zeigt eine
 * Bildleiste sie alle; mehrere gewählte werden gemeinsam in einen Ordner exportiert.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExportDialog(
    state: EditorUiState,
    settings: AppSettings,
    onRequestThumbs: () -> Unit,
    onSavePresets: (List<ExportPreset>) -> Unit,
    onExport: (ids: List<Int>, spec: ExportPreset) -> Unit,
    onDismiss: () -> Unit,
) {
    var spec by remember { mutableStateOf(settings.exportSpec) }
    var selected by remember { mutableStateOf(setOf(state.activeTabId)) }
    var naming by remember { mutableStateOf(false) }
    val multi = state.tabs.size > 1
    LaunchedEffect(multi) { if (multi) onRequestThumbs() }
    val presets = ExportPreset.builtIns + settings.exportPresets
    val current = presets.firstOrNull { it.sameSettings(spec) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr("Exportieren als")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                if (multi) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(tr("Bilder ({0} von {1})", selected.size, state.tabs.size), style = MaterialTheme.typography.titleSmall, color = headingColor, modifier = Modifier.weight(1f))
                        TextButton(onClick = { selected = if (selected.size == state.tabs.size) setOf(state.activeTabId) else state.tabs.map { it.id }.toSet() }) {
                            Text(if (selected.size == state.tabs.size) tr("Nur aktuelles") else tr("Alle"))
                        }
                    }
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(state.tabs, key = { it.id }) { t ->
                            val on = t.id in selected
                            val name = if (t.id == state.activeTabId) state.fileName else t.name
                            Column(Modifier.width(96.dp).clip(RoundedCornerShape(10.dp)).clickable {
                                selected = if (on) (selected - t.id).ifEmpty { selected } else selected + t.id
                            }) {
                                Box(
                                    Modifier.size(96.dp, 72.dp).clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.surfaceContainerHighest)
                                        .border(if (on) 2.dp else 1.dp, if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(10.dp)),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    state.tabThumbs[t.id]?.let { Image(it, null, Modifier.fillMaxSize().padding(6.dp), contentScale = ContentScale.Fit) }
                                    if (on) Icon(
                                        Icons.Filled.CheckCircle, null, tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.align(Alignment.TopEnd).padding(4.dp).size(20.dp).background(MaterialTheme.colorScheme.surface, CircleShape),
                                    )
                                }
                                Text(name, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp, start = 2.dp, end = 2.dp))
                            }
                        }
                    }
                    HorizontalDivider()
                }

                // Vorgabe
                Row(verticalAlignment = Alignment.CenterVertically) {
                    var open by remember { mutableStateOf(false) }
                    ExposedDropdownMenuBox(open, { open = it }, Modifier.weight(1f)) {
                        OutlinedTextField(
                            current?.name ?: tr("Eigene Einstellungen"), {}, readOnly = true, singleLine = true,
                            label = { Text(tr("Vorgabe")) },
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(open) },
                            modifier = Modifier.menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable).fillMaxWidth(),
                        )
                        ExposedDropdownMenu(open, { open = false }) {
                            for (p in presets) DropdownMenuItem(
                                text = { Text(p.name) },
                                onClick = { spec = p.copy(name = ""); open = false },
                            )
                        }
                    }
                    if (current != null && !current.builtIn) IconButton(onClick = { onSavePresets(settings.exportPresets.filterNot { it.name == current.name }) }) {
                        Icon(Icons.Filled.Delete, tr("Vorgabe löschen"))
                    } else if (current == null) IconButton(onClick = { naming = true }) {
                        Icon(Icons.Filled.SaveAs, tr("Als Vorgabe speichern …"))
                    }
                }

                // Format
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    val all = ExportFormat.entries
                    all.forEachIndexed { i, f ->
                        SegmentedButton(selected = spec.format == f, onClick = { spec = spec.copy(format = f) }, shape = SegmentedButtonDefaults.itemShape(i, all.size), icon = {}) {
                            Text(f.label, maxLines = 1, softWrap = false)
                        }
                    }
                }
                if (spec.format.lossy) Column {
                    LabelValue(tr("Qualität"), "${spec.quality}")
                    Slider(spec.quality.toFloat(), { spec = spec.copy(quality = it.roundToInt()) }, valueRange = 1f..100f)
                }
                if (spec.format == ExportFormat.JPEG) Text(
                    tr("JPEG kennt keine Transparenz – sie wird auf Weiß reduziert."),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                // Größe
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(tr("Größe"), style = MaterialTheme.typography.titleSmall, color = headingColor)
                    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                        SegmentedButton(selected = spec.longEdge == 0, onClick = { spec = spec.copy(longEdge = 0) }, shape = SegmentedButtonDefaults.itemShape(0, 2), icon = {}) {
                            Text(tr("Prozent"), maxLines = 1, softWrap = false)
                        }
                        SegmentedButton(selected = spec.longEdge > 0, onClick = { if (spec.longEdge == 0) spec = spec.copy(longEdge = 2048) }, shape = SegmentedButtonDefaults.itemShape(1, 2), icon = {}) {
                            Text(tr("Lange Kante"), maxLines = 1, softWrap = false)
                        }
                    }
                    if (spec.longEdge == 0) {
                        LabelValue(tr("Maßstab"), "${spec.percent} %")
                        Slider(spec.percent.toFloat(), { spec = spec.copy(percent = it.roundToInt()) }, valueRange = 5f..100f)
                    } else {
                        var text by remember(spec.longEdge == 0) { mutableStateOf(spec.longEdge.toString()) }
                        OutlinedTextField(
                            text, { v -> text = v.filter(Char::isDigit).take(5); text.toIntOrNull()?.takeIf { it in 16..30000 }?.let { spec = spec.copy(longEdge = it) } },
                            label = { Text(tr("Lange Kante (px)")) }, singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    val (w, h) = spec.size(state.docWidth, state.docHeight)
                    Text(
                        tr("{0} × {1} px → {2} × {3} px", state.docWidth, state.docHeight, w, h) +
                            if (spec.longEdge > 0 && maxOf(state.docWidth, state.docHeight) < spec.longEdge) " · " + tr("kleinere Bilder werden nicht vergrößert") else "",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                // Dateiname
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    OutlinedTextField(
                        spec.suffix, { v -> spec = spec.copy(suffix = v.filter { it !in "/\\\\:*?\"<>|\t\n" }.take(32)) },
                        label = { Text(tr("Zusatz zum Dateinamen")) }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                        placeholder = { Text("_web") },
                    )
                    Text(
                        state.fileName.substringBeforeLast('.') + spec.suffix + "." + spec.format.ext,
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }

                if (!state.docProfileIsSrgb || multi) Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable { spec = spec.copy(srgb = !spec.srgb) },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(spec.srgb, { spec = spec.copy(srgb = it) })
                    Text(tr("In sRGB umwandeln (Web, Geräte ohne Farbmanagement)"), Modifier.padding(start = 4.dp))
                }
            }
        },
        confirmButton = {
            Button(onClick = { onExport(state.tabs.map { it.id }.filter { it in selected }.ifEmpty { listOf(state.activeTabId) }, spec) }) {
                Text(if (selected.size > 1) tr("{0} Bilder exportieren …", selected.size) else tr("Exportieren …"))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Abbrechen")) } },
    )

    if (naming) {
        var name by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { naming = false },
            title = { Text(tr("Als Vorgabe speichern")) },
            text = { OutlinedTextField(name, { name = it.take(40) }, label = { Text(tr("Name")) }, singleLine = true, modifier = Modifier.fillMaxWidth()) },
            confirmButton = {
                TextButton(enabled = name.isNotBlank(), onClick = {
                    val n = name.trim()
                    onSavePresets(settings.exportPresets.filterNot { it.name == n } + spec.copy(name = n))
                    naming = false
                }) { Text(tr("Speichern")) }
            },
            dismissButton = { TextButton(onClick = { naming = false }) { Text(tr("Abbrechen")) } },
        )
    }
}

@Composable
private fun LabelValue(label: String, value: String) = Row(Modifier.fillMaxWidth()) {
    Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
    Text(value, style = MaterialTheme.typography.bodyMedium, color = valueColor)
}
