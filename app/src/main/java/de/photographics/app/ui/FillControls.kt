package de.photographics.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FormatColorFill
import androidx.compose.material.icons.filled.Gradient
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import de.photographics.core.doc.Fill
import de.photographics.core.doc.GradientShape
import de.photographics.core.tr
import kotlin.math.roundToInt

/**
 * Füllebene bearbeiten wie Photoshops Dialoge „Volltonfarbe“ und „Verlaufsfüllung“: Farbe bzw. Verlauf
 * (Farbunterbrechungen, Methode …), Art, Winkel, Skalierung, Versatz. Deckkraftunterbrechungen bleiben
 * erhalten, sind hier aber (noch) nicht bearbeitbar.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FillPanel(fill: Fill, onChange: (Fill) -> Unit, onDone: () -> Unit, onCancel: () -> Unit, modifier: Modifier = Modifier) {
    val solid = fill is Fill.Solid
    PanelCard(if (solid) Icons.Filled.FormatColorFill else Icons.Filled.Gradient, if (solid) tr("Volltonfarbe") else tr("Verlaufsfüllung"), modifier, actions = {
        PanelActions(onReset = null, onCancel = onCancel, onApply = onDone)
    }) {
        when (fill) {
            is Fill.Solid -> {
                var picking by remember { mutableStateOf(false) }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Box(Modifier.size(48.dp).background(Color(0xFF000000.toInt() or fill.color), RoundedCornerShape(8.dp))
                        .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(8.dp)).clickable { picking = true })
                    Text(tr("Farbe antippen zum Ändern"), style = MaterialTheme.typography.bodySmall)
                }
                if (picking) ColorPickerDialog(initial = 0xFF000000.toInt() or fill.color, onPick = { onChange(Fill.Solid(it and 0xFFFFFF)) }, onDismiss = { picking = false })
            }
            is Fill.Gradient -> {
                val g = fill.g
                GradientMapControls(g.gradient) { onChange(Fill.Gradient(g.copy(gradient = it))) }
                Text(tr("Art"), style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth()) {
                    for (s in GradientShape.entries) FilterChip(selected = g.shape == s, onClick = { onChange(Fill.Gradient(g.copy(shape = s))) }, label = { Text(s.label, maxLines = 1) })
                }
                LabeledSlider(tr("Winkel"), g.angle.toFloat(), -180f..180f, display = "${g.angle.roundToInt()}°") { onChange(Fill.Gradient(g.copy(angle = it.roundToInt().toDouble()))) }
                LabeledSlider(tr("Skalierung"), g.scale.toFloat(), 10f..150f, display = "${g.scale.roundToInt()} %") { onChange(Fill.Gradient(g.copy(scale = it.roundToInt().toDouble()))) }
                LabeledSlider(tr("Versatz waagerecht"), g.offsetX.toFloat(), -100f..100f, display = "${g.offsetX.roundToInt()} %") { onChange(Fill.Gradient(g.copy(offsetX = it.roundToInt().toDouble()))) }
                LabeledSlider(tr("Versatz senkrecht"), g.offsetY.toFloat(), -100f..100f, display = "${g.offsetY.roundToInt()} %") { onChange(Fill.Gradient(g.copy(offsetY = it.roundToInt().toDouble()))) }
            }
        }
    }
}
