package de.photographics.app.ui

import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.draw.alpha
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.DropdownMenu
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.Column
import de.photographics.app.EditorUiState
import de.photographics.core.tr

/**
 * Reiter der geöffneten Dokumente (wie Photoshops Dokumentreiter): antippen wechselt, × schließt,
 * + öffnet den Startbildschirm für ein weiteres Dokument. Ein Punkt markiert ungespeicherte Änderungen.
 */
@Composable
fun DocTabStrip(state: EditorUiState, onSelect: (Int) -> Unit, onClose: (Int) -> Unit, onNew: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().background(cs.surfaceContainer)) {
        Row(Modifier.fillMaxWidth().height(44.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(
                Modifier.weight(1f, fill = false).horizontalScroll(rememberScrollState()).padding(start = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically,
            ) {
                for (t in state.tabs) {
                    val active = t.id == state.activeTabId
                    DocTab(
                        name = if (active) state.fileName else t.name,
                        unsaved = if (active) state.unsaved else t.unsaved,
                        active = active,
                        onClick = { onSelect(t.id) },
                        onClose = { onClose(t.id) },
                    )
                }
            }
            IconButton(onClick = onNew) { Icon(Icons.Filled.Add, tr("Weiteres Dokument")) }
        }
        HorizontalDivider(color = cs.outlineVariant)
    }
}

@Composable
private fun DocTab(name: String, unsaved: Boolean, active: Boolean, onClick: () -> Unit, onClose: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(10.dp),
        color = if (active) cs.secondaryContainer else Color.Transparent,
        contentColor = if (active) cs.onSecondaryContainer else cs.onSurfaceVariant,
        modifier = Modifier.height(34.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 12.dp, end = 2.dp)) {
            if (unsaved) {
                Box(Modifier.size(7.dp).clip(CircleShape).background(LocalContentColor.current))
                Spacer(Modifier.width(8.dp))
            }
            Text(name, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 200.dp))
            IconButton(onClick = onClose, modifier = Modifier.size(32.dp)) {
                Icon(Icons.Filled.Close, tr("Schließen"), Modifier.size(16.dp))
            }
        }
    }
}

/**
 * Wenig Höhe (Handy quer): statt der Reiterleiste ein Titel mit Liste der geöffneten Dokumente –
 * spart eine ganze Zeile für das Bild.
 */
@Composable
fun DocTabTitle(state: EditorUiState, onSelect: (Int) -> Unit, onClose: (Int) -> Unit, onNew: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        Row(
            Modifier.clip(RoundedCornerShape(10.dp)).clickable { open = true }.padding(start = 6.dp, end = 2.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text((if (state.unsaved) "• " else "") + state.fileName, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
            Spacer(Modifier.width(8.dp))
            Surface(shape = CircleShape, color = MaterialTheme.colorScheme.secondaryContainer) {
                Text("${state.tabs.size}", style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(horizontal = 7.dp, vertical = 1.dp))
            }
            Icon(Icons.Filled.ArrowDropDown, tr("Geöffnete Dokumente"))
        }
        DropdownMenu(open, { open = false }) {
            for (t in state.tabs) {
                val active = t.id == state.activeTabId
                val name = if (active) state.fileName else t.name
                val unsaved = if (active) state.unsaved else t.unsaved
                DropdownMenuItem(
                    text = { Text((if (unsaved) "• " else "") + name, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = if (active) FontWeight.SemiBold else null) },
                    leadingIcon = { Icon(Icons.Filled.Check, null, Modifier.alpha(if (active) 1f else 0f)) },
                    trailingIcon = { IconButton(onClick = { open = false; onClose(t.id) }) { Icon(Icons.Filled.Close, tr("Schließen"), Modifier.size(18.dp)) } },
                    onClick = { open = false; onSelect(t.id) },
                )
            }
            HorizontalDivider()
            DropdownMenuItem(text = { Text(tr("Weiteres Dokument")) }, leadingIcon = { Icon(Icons.Filled.Add, null) }, onClick = { open = false; onNew() })
        }
    }
}
