package de.photographics.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Print
import androidx.compose.material.icons.filled.Warning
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
import androidx.compose.material3.Surface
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import de.photographics.app.EditorUiState
import de.photographics.app.IccEntry
import de.photographics.core.print.PaperSize
import de.photographics.core.print.PrintGeometry
import de.photographics.core.print.PrintOptions
import de.photographics.core.print.PrintOrientation
import de.photographics.app.PrintPage
import de.photographics.core.print.PrintSizing
import de.photographics.core.print.PrintSource
import de.photographics.core.color.RenderingIntent
import de.photographics.core.tr
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Drucken (wie Photoshops Druckdialog, auf das Wesentliche reduziert): Seitenvorschau, Papier und
 * Ausrichtung, Größe (einpassen oder nach Dokumentauflösung), Rand, Farbmanagement mit Druckerprofil,
 * Schnittmarken, Beschriftung und Kontaktabzug aller geöffneten Bilder. Danach folgt der Android-Druckdialog.
 */
@Composable
fun PrintDialog(
    state: EditorUiState,
    initial: PrintOptions,
    onRequestThumbs: () -> Unit,
    onImportIcc: () -> Unit,
    onPrint: (PrintOptions) -> Unit,
    onDismiss: () -> Unit,
) {
    LaunchedEffect(Unit) { onRequestThumbs() }
    val multi = state.tabs.size > 1
    var o by remember { mutableStateOf(initial.copy(contactSheet = initial.contactSheet && multi)) }
    val profiles = state.iccLibrary.filter { it.isRgb }
    // Gemerktes Druckerprofil inzwischen aus der Bibliothek gelöscht → wieder sRGB
    LaunchedEffect(profiles, o.printerIcc) {
        if (o.printerIcc != null && profiles.none { it.fileName == o.printerIcc }) o = o.copy(printerIcc = null)
    }

    val sources = if (o.contactSheet) state.tabs.map { t ->
        if (t.id == state.activeTabId) PrintSource(state.docWidth, state.docHeight, state.docDpi, state.fileName)
        else PrintSource(maxOf(1, t.width), maxOf(1, t.height), t.dpi, t.name)
    } else listOf(PrintSource(state.docWidth, state.docHeight, state.docDpi, state.fileName))
    val thumbIds = if (o.contactSheet) state.tabs.map { it.id } else listOf(state.activeTabId)
    val (pageW, pageH) = PrintGeometry.page(o, sources.first().w, sources.first().h)
    val placed = PrintGeometry.place(o, pageW, pageH, sources)

    Dialog(onDismiss, DialogProperties(usePlatformDefaultWidth = false)) {
        BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            val wide = maxWidth >= 720.dp && maxHeight >= 480.dp
            val preview: @Composable (Modifier) -> Unit = { m ->
                PagePreview(o, pageW, pageH, sources, thumbIds.map { state.tabThumbs[it]?.asAndroidBitmap() }, m)
            }
            val settings: @Composable ColumnScope.() -> Unit = {
                PrintSettings(o, { o = it }, multi, state.tabs.size, profiles, placed, sources, onImportIcc)
            }
            val actions: @Composable () -> Unit = {
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = onDismiss) { Text(tr("Abbrechen")) }
                    Spacer(Modifier.width(8.dp))
                    Button(onClick = { onPrint(o) }) {
                        Icon(Icons.Filled.Print, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text(tr("Drucken …"))
                    }
                }
            }
            if (wide) {
                Surface(
                    Modifier.padding(24.dp).widthIn(max = 1100.dp).fillMaxWidth().fillMaxHeight(0.9f).heightIn(max = 860.dp),
                    shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.surfaceContainerHigh,
                ) {
                    Row {
                        Box(Modifier.weight(1f).fillMaxHeight().background(MaterialTheme.colorScheme.surfaceContainer).padding(32.dp), contentAlignment = Alignment.Center) {
                            preview(Modifier.fillMaxSize())
                        }
                        Column(Modifier.width(380.dp).fillMaxHeight()) {
                            Text(tr("Drucken"), style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(start = 24.dp, top = 24.dp, end = 24.dp, bottom = 8.dp))
                            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp), content = settings)
                            HorizontalDivider()
                            actions()
                        }
                    }
                }
            } else {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                    Column {
                        Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 16.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            IconButton(onClick = onDismiss) { Icon(Icons.Filled.Close, tr("Schließen")) }
                            Text(tr("Drucken"), style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(start = 8.dp))
                        }
                        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                            Box(Modifier.fillMaxWidth().height(260.dp).background(MaterialTheme.colorScheme.surfaceContainer).padding(20.dp), contentAlignment = Alignment.Center) {
                                preview(Modifier.fillMaxSize())
                            }
                            Column(Modifier.padding(horizontal = 20.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp), content = settings)
                        }
                        HorizontalDivider()
                        actions()
                    }
                }
            }
        }
    }
}

/** Papier im richtigen Seitenverhältnis, darauf die Seite genau so, wie sie gedruckt wird. */
@Composable
private fun PagePreview(o: PrintOptions, pageW: Float, pageH: Float, sources: List<PrintSource>, images: List<android.graphics.Bitmap?>, modifier: Modifier) =
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        val k = min(maxWidth.value / pageW, maxHeight.value / pageH)
        val density = LocalDensity.current.density
        Box(
            Modifier.size((pageW * k).dp, (pageH * k).dp).shadow(6.dp, MaterialTheme.shapes.extraSmall)
                .background(Color.White)
                .drawBehind { drawIntoCanvas { PrintPage.draw(it.nativeCanvas, pageW, pageH, k * density, o, sources, images) } }
        )
    }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ColumnScope.PrintSettings(
    o: PrintOptions, set: (PrintOptions) -> Unit, multi: Boolean, tabCount: Int,
    profiles: List<IccEntry>, placed: List<de.photographics.core.print.PrintPlacement>, sources: List<PrintSource>, onImportIcc: () -> Unit,
) {
    // ---- Was
    if (multi) {
        Heading(tr("Bilder"))
        Segments(listOf(tr("Dieses Bild"), tr("Kontaktabzug ({0})", tabCount)), if (o.contactSheet) 1 else 0) { set(o.copy(contactSheet = it == 1)) }
        if (o.contactSheet) LabeledSlider(tr("Spalten"), o.columns.toString(), o.columns.toFloat(), 2f..6f, steps = 3) { set(o.copy(columns = it.roundToInt())) }
    }

    // ---- Papier
    Heading(tr("Papier"))
    Dropdown(tr("Papierformat"), o.paper.label, PaperSize.entries.map { it.label }) { set(o.copy(paper = PaperSize.entries[it])) }
    Segments(listOf(tr("Automatisch"), tr("Hoch"), tr("Quer")), o.orientation.ordinal) { set(o.copy(orientation = PrintOrientation.entries[it])) }
    LabeledSlider(tr("Rand"), tr("{0} mm", o.marginMm.roundToInt()), o.marginMm, 0f..30f) { set(o.copy(marginMm = it.roundToInt().toFloat())) }

    // ---- Größe
    if (!o.contactSheet) {
        Heading(tr("Größe"))
        Segments(listOf(tr("Einpassen"), tr("{0} dpi", sources.first().dpi.roundToInt())), o.sizing.ordinal) { set(o.copy(sizing = PrintSizing.entries[it])) }
        placed.firstOrNull()?.let { p ->
            Text(tr("Druckgröße {0} · {1} ppi", PrintPage.sizeText(p), p.ppi.roundToInt()), style = MaterialTheme.typography.bodyMedium, color = valueColor)
            if (p.shrunk) Hint(tr("Passt bei dieser Auflösung nicht aufs Papier – wird verkleinert."))
            if (p.ppi < 150f) Warning(tr("Nur {0} ppi im Druck – das Bild kann unscharf wirken.", p.ppi.roundToInt()))
        }
    }

    // ---- Farbe
    Heading(tr("Farbmanagement"))
    val names = listOf(tr("Drucker verwaltet die Farben (sRGB)")) + profiles.map { it.description.ifBlank { it.fileName } }
    val sel = profiles.indexOfFirst { it.fileName == o.printerIcc } + 1
    Dropdown(tr("Druckerprofil"), names[sel], names) { set(o.copy(printerIcc = if (it == 0) null else profiles[it - 1].fileName)) }
    if (o.printerIcc != null) {
        Dropdown(tr("Rendering Intent"), o.intent.label, RenderingIntent.entries.map { it.label }) { set(o.copy(intent = RenderingIntent.entries[it])) }
        Check(tr("Tiefenkompensierung"), o.bpc) { set(o.copy(bpc = it)) }
        Hint(tr("Im Druckertreiber das Farbmanagement ausschalten, sonst werden die Farben doppelt umgerechnet."))
    }
    TextButton(onClick = onImportIcc, modifier = Modifier.padding(start = 0.dp)) {
        Icon(Icons.Filled.Add, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text(tr("ICC-Profil hinzufügen …"))
    }

    // ---- Marken
    Heading(tr("Marken und Beschriftung"))
    Check(tr("Schnittmarken"), o.cropMarks) { set(o.copy(cropMarks = it)) }
    Check(if (o.contactSheet) tr("Bildanzahl unten") else tr("Name, Größe und Auflösung"), o.caption) { set(o.copy(caption = it)) }
    Spacer(Modifier.height(4.dp))
}

@Composable
private fun Heading(text: String) =
    Text(text, style = MaterialTheme.typography.titleSmall, color = headingColor, modifier = Modifier.padding(top = 8.dp))

@Composable
private fun Hint(text: String) =
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
private fun Warning(text: String) = Row(verticalAlignment = Alignment.CenterVertically) {
    Icon(Icons.Filled.Warning, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.error)
    Spacer(Modifier.width(8.dp))
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
}

@Composable
private fun Segments(labels: List<String>, selected: Int, onSelect: (Int) -> Unit) =
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        labels.forEachIndexed { i, l ->
            SegmentedButton(i == selected, { onSelect(i) }, SegmentedButtonDefaults.itemShape(i, labels.size), icon = {}) {
                Text(l, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }

@Composable
private fun LabeledSlider(label: String, value: String, v: Float, range: ClosedFloatingPointRange<Float>, steps: Int = 0, onChange: (Float) -> Unit) = Column {
    Row(Modifier.fillMaxWidth()) {
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Text(value, style = MaterialTheme.typography.bodyMedium, color = valueColor)
    }
    Slider(v, onChange, valueRange = range, steps = steps)
}

@Composable
private fun Check(label: String, checked: Boolean, onChange: (Boolean) -> Unit) = Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { onChange(!checked) }) {
    Checkbox(checked, onChange)
    Text(label, style = MaterialTheme.typography.bodyMedium)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Dropdown(label: String, value: String, options: List<String>, onSelect: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(open, { open = it }) {
        OutlinedTextField(
            value, {}, readOnly = true, singleLine = true, label = { Text(label) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(open) },
            modifier = Modifier.menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable).fillMaxWidth(),
        )
        ExposedDropdownMenu(open, { open = false }) {
            options.forEachIndexed { i, s -> DropdownMenuItem(text = { Text(s) }, onClick = { onSelect(i); open = false }) }
        }
    }
}
