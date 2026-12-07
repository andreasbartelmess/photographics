package de.photographics.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Contrast
import androidx.compose.material.icons.filled.Exposure
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import de.photographics.core.tr
import kotlin.math.roundToInt

/**
 * Retusche-Ebenen (der übliche Aufbau für Porträt- und Produktretusche): Frequenztrennung, eine Ebene
 * zum Abwedeln und Nachbelichten und Hilfsebenen, die Flecken sichtbar machen.
 */
@Composable
fun RetouchDialog(
    docWidth: Int, docHeight: Int,
    /** null = keine Hilfsebenen, sonst ob sie eingeblendet sind. */
    helpersVisible: Boolean?,
    onFrequency: (radius: Float, fromVisible: Boolean) -> Unit,
    onDodgeBurn: () -> Unit,
    onHelpers: () -> Unit,
    onDismiss: () -> Unit,
) {
    // Übliche Faustregel: Radius wächst mit der Bildgröße (Poren/Hautstruktur in den Höhen)
    var radius by remember { mutableFloatStateOf((maxOf(docWidth, docHeight) / 600f).roundToInt().coerceIn(2, 30).toFloat()) }
    var fromVisible by remember { mutableStateOf(true) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr("Retusche-Ebenen")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Section(Icons.Filled.Layers, tr("Frequenztrennung"),
                    tr("Trennt die Struktur (hohe Frequenzen) von Farbe und Ton (tiefe Frequenzen). Poren und Fältchen auf „Struktur“ mit Kopierstempel oder Reparatur-Pinsel bearbeiten, Flecken und Übergänge auf „Farbe & Ton“ glätten."))
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    SegmentedButton(fromVisible, { fromVisible = true }, SegmentedButtonDefaults.itemShape(0, 2), icon = {}) { Text(tr("Sichtbares Bild"), maxLines = 1, softWrap = false) }
                    SegmentedButton(!fromVisible, { fromVisible = false }, SegmentedButtonDefaults.itemShape(1, 2), icon = {}) { Text(tr("Aktive Ebene"), maxLines = 1, softWrap = false) }
                }
                Column {
                    Row(Modifier.fillMaxWidth()) {
                        Text(tr("Radius"), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                        Text(tr("{0} px", radius.roundToInt()), style = MaterialTheme.typography.bodyMedium, color = valueColor)
                    }
                    Slider(radius, { radius = it.roundToInt().toFloat() }, valueRange = 1f..60f)
                    Text(tr("Größer, wenn Hautstruktur noch in „Farbe & Ton“ zu sehen ist."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                FilledTonalButton(onClick = { onFrequency(radius, fromVisible); onDismiss() }, modifier = Modifier.align(Alignment.End)) { Text(tr("Anlegen")) }

                HorizontalDivider()
                Section(Icons.Filled.Exposure, tr("Abwedeln und Nachbelichten"),
                    tr("Leere Ebene im Modus Weiches Licht. Mit Weiß aufhellen, mit Schwarz abdunkeln, bei 5–10 % Deckkraft; der Radiergummi nimmt zurück."))
                FilledTonalButton(onClick = { onDodgeBurn(); onDismiss() }, modifier = Modifier.align(Alignment.End)) { Text(tr("Anlegen")) }

                HorizontalDivider()
                Section(Icons.Filled.Contrast, tr("Hilfsebenen"),
                    tr("Schwarzweiß und eine starke Kontrastkurve ganz oben machen Flecken und unruhige Helligkeit sichtbar. Vor dem Export ausblenden."))
                FilledTonalButton(onClick = { onHelpers(); onDismiss() }, modifier = Modifier.align(Alignment.End)) {
                    Text(when (helpersVisible) { null -> tr("Anlegen"); true -> tr("Ausblenden"); false -> tr("Einblenden") })
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(tr("Schließen")) } },
    )
}

@Composable
private fun Section(icon: ImageVector, title: String, text: String) = Row(verticalAlignment = Alignment.Top) {
    Icon(icon, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 2.dp, end = 12.dp))
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, style = MaterialTheme.typography.titleSmall, color = headingColor)
        Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
