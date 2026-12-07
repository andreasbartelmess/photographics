package de.photographics.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddAPhoto
import androidx.compose.material.icons.filled.Compare
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.Start
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.photographics.app.EditorUiState
import de.photographics.app.EditorViewModel
import de.photographics.core.tr

/**
 * Protokoll (wie Photoshops Protokoll-Bedienfeld): oben die Schnappschüsse, darunter alle Schritte.
 * Antippen springt zu einem Schritt; spätere Schritte bleiben (abgeblendet) wiederherstellbar, bis
 * etwas Neues bearbeitet wird.
 */
@Composable
fun HistoryPane(state: EditorUiState, vm: EditorViewModel) = Column(Modifier.fillMaxSize()) {
    var renaming by remember { mutableStateOf<Int?>(null) }
    // ---- Schnappschüsse
    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(tr("Schnappschüsse"), style = MaterialTheme.typography.titleSmall, color = headingColor, modifier = Modifier.weight(1f))
        IconButton(onClick = vm::takeSnapshot) { Icon(Icons.Filled.AddAPhoto, tr("Schnappschuss anlegen"), tint = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
    if (state.snapshots.isEmpty()) Text(
        tr("Ein Schnappschuss hält den jetzigen Stand fest – zum Vergleichen oder als neues Dokument."),
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 8.dp),
    )
    state.snapshots.forEachIndexed { i, name ->
        SnapshotRow(name, comparing = state.comparing == i,
            onCompareStart = { vm.beginSnapshotCompare(i) }, onCompareEnd = vm::endSnapshotCompare,
            onOpen = { vm.openSnapshot(i) }, onRename = { renaming = i }, onDelete = { vm.deleteSnapshot(i) })
    }
    HorizontalDivider(Modifier.padding(top = 8.dp), color = MaterialTheme.colorScheme.outlineVariant)

    // ---- Schritte
    Text(tr("Schritte"), style = MaterialTheme.typography.titleSmall, color = headingColor,
        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 4.dp))
    val steps = state.historySteps + state.redoSteps
    val current = state.historySteps.size - 1
    val list = rememberLazyListState()
    LaunchedEffect(current, steps.size) { if (steps.isNotEmpty()) list.animateScrollToItem(maxOf(0, current + 1 - 2)) }
    LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = list) {
        // Vor dem ersten (noch gespeicherten) Schritt
        item(key = "start") {
            StepRow(tr("Ausgangszustand"), Icons.Filled.Start, active = current == -1, future = false) { vm.jumpHistory(-1) }
        }
        itemsIndexed(steps, key = { i, _ -> i }) { i, label ->
            StepRow(label, null, active = i == current, future = i > current) { vm.jumpHistory(i) }
        }
        if (steps.isEmpty()) item(key = "empty") {
            Text(tr("Noch keine Bearbeitungsschritte."), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
        }
    }

    renaming?.let { i ->
        var text by remember(i) { mutableStateOf(state.snapshots.getOrNull(i) ?: "") }
        AlertDialog(
            onDismissRequest = { renaming = null },
            title = { Text(tr("Schnappschuss umbenennen")) },
            text = { OutlinedTextField(text, { text = it }, singleLine = true, label = { Text(tr("Name")) }) },
            confirmButton = { TextButton(onClick = { vm.renameSnapshot(i, text.trim()); renaming = null }) { Text(tr("OK")) } },
            dismissButton = { TextButton(onClick = { renaming = null }) { Text(tr("Abbrechen")) } },
        )
    }
}

@Composable
private fun SnapshotRow(
    name: String, comparing: Boolean,
    onCompareStart: () -> Unit, onCompareEnd: () -> Unit, onOpen: () -> Unit, onRename: () -> Unit, onDelete: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 8.dp).clip(RoundedCornerShape(12.dp))
            .background(if (comparing) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
            .padding(start = 12.dp).height(48.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Filled.PhotoCamera, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(16.dp))
        Text(name, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        // Gedrückt halten = dieser Stand statt des aktuellen
        Box(
            Modifier.size(40.dp).clip(RoundedCornerShape(50)).pointerInput(Unit) {
                detectTapGestures(onPress = { onCompareStart(); tryAwaitRelease(); onCompareEnd() })
            }.semantics { contentDescription = tr("Vergleichen (gedrückt halten)") },
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Filled.Compare, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant) }
        Box {
            IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, tr("Weitere Optionen"), tint = MaterialTheme.colorScheme.onSurfaceVariant) }
            DropdownMenu(menu, { menu = false }) {
                DropdownMenuItem(text = { Text(tr("Als neues Dokument öffnen")) }, onClick = { menu = false; onOpen() })
                DropdownMenuItem(text = { Text(tr("Umbenennen …")) }, onClick = { menu = false; onRename() })
                DropdownMenuItem(text = { Text(tr("Löschen")) }, onClick = { menu = false; onDelete() })
            }
        }
    }
}

@Composable
private fun StepRow(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector?, active: Boolean, future: Boolean, onClick: () -> Unit) =
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 8.dp).clip(RoundedCornerShape(12.dp))
            .background(if (active) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
            .clickable(onClick = onClick).padding(horizontal = 12.dp).height(40.dp).alpha(if (future) 0.45f else 1f),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Start,
    ) {
        if (icon != null) { Icon(icon, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant); Spacer(Modifier.width(16.dp)) }
        else Spacer(Modifier.width(34.dp))
        Text(label, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
            fontWeight = if (active) FontWeight.SemiBold else null,
            color = if (active) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurface)
    }
