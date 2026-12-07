package de.photographics.app.ui

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AccountTree
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.FitScreen
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import de.photographics.app.EditorViewModel
import de.photographics.core.actions.ActionCommands
import de.photographics.core.actions.ActionLink
import de.photographics.core.actions.ActionNode
import de.photographics.core.actions.ActionParam
import de.photographics.core.actions.ActionRunner
import de.photographics.core.actions.ActionSet
import de.photographics.core.actions.ActionStep
import de.photographics.core.actions.PgAction
import de.photographics.core.adjust.AdjParam
import de.photographics.core.adjust.AdjustmentType
import de.photographics.core.export.ExportFormat
import de.photographics.core.filters.FilterCatalog
import de.photographics.core.tr
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Aktionen (wie Photoshops Aktionen-Bedienfeld) mit Knoteneditor. Telefon: Liste → Editor, Werte
 * im unteren Blatt. Tablet: Liste, Editor und Werte nebeneinander.
 */
@Composable
fun ActionsScreen(vm: EditorViewModel, hasImage: Boolean, onClose: () -> Unit) {
    LaunchedEffect(Unit) { vm.loadActions() }
    val sets by vm.actionSets.collectAsState()
    val recording by vm.recording.collectAsState()
    var selected by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var editing by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var pendingPlay by remember { mutableStateOf<PgAction?>(null) }
    var batchFor by remember { mutableStateOf<PgAction?>(null) }
    var renaming by remember { mutableStateOf<Pair<Int, Int>?>(null) }

    fun action(at: Pair<Int, Int>?) = at?.let { (s, a) -> sets.getOrNull(s)?.actions?.getOrNull(a) }
    fun replace(at: Pair<Int, Int>, a: PgAction) = vm.updateActions { ss ->
        ss.mapIndexed { i, st -> if (i != at.first) st else st.copy(actions = st.actions.mapIndexed { k, x -> if (k == at.second) a else x }) }
    }

    val folderLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { tree ->
        if (tree != null) {
            vm.setActionsFolder(tree)
            pendingPlay?.let { vm.playAction(it); onClose() }
        }
        pendingPlay = null
    }
    val atnImport = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(vm::importAtn) }
    var exportSet by remember { mutableStateOf(0) }
    val atnExport = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { it?.let { u -> vm.exportAtn(u, exportSet) } }

    fun play(a: PgAction) {
        if (!hasImage) { vm.showHint(tr("Zuerst ein Bild öffnen.")); return }
        val needsFolder = a.nodes.any { it.step.enabled && it.step.command == ActionCommands.EXPORT }
        if (needsFolder && vm.actionsFolder == null) { pendingPlay = a; folderLauncher.launch(null) }
        else { vm.playAction(a); onClose() }
    }

    fun startRecording() {
        if (!hasImage) { vm.showHint(tr("Zuerst ein Bild öffnen.")); return }
        val target = selected?.takeIf { action(it) != null } ?: run {
            val set = selected?.first ?: 0
            val name = vm.freeActionName(tr("Aktion"))
            vm.updateActions { vm.addAction(it, set, PgAction.empty(name)) }
            val si = set.coerceIn(0, max(0, vm.actionSets.value.size - 1))
            si to (vm.actionSets.value.getOrNull(si)?.actions?.size ?: 1) - 1
        }
        vm.startRecording(target)
        onClose()   // Aufnehmen heißt: im Bild arbeiten
    }

    Dialog(onClose, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
            BoxWithConstraints(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
                val wide = maxWidth >= 840.dp
                val list: @Composable (Modifier) -> Unit = { m ->
                    ActionList(
                        sets, selected, recording, wide, m,
                        onSelect = { selected = it; if (wide) editing = it },
                        onPlay = { at -> action(at)?.let(::play) },
                        onEdit = { editing = it; selected = it },
                        onRecord = { if (recording != null) vm.stopRecording() else startRecording() },
                        onClose = onClose,
                        menu = { at, close ->
                            val a = action(at)
                            DropdownMenuItem({ Text(tr("Umbenennen …")) }, { close(); renaming = at })
                            DropdownMenuItem({ Text(tr("Duplizieren")) }, { close(); a?.let { x -> vm.updateActions { vm.addAction(it, at.first, x.copy(name = vm.freeActionName(tr("{0} Kopie", x.name)))) } } })
                            DropdownMenuItem({ Text(tr("Farbe ändern")) }, { close(); a?.let { replace(at, it.copy(color = (it.color + 1) % PgAction.COLORS.size)) } })
                            DropdownMenuItem({ Text(tr("Stapelverarbeitung …")) }, { close(); batchFor = a })
                            DropdownMenuItem({ Text(tr("Löschen")) }, {
                                close()
                                vm.updateActions { ss -> ss.mapIndexed { i, st -> if (i != at.first) st else st.copy(actions = st.actions.filterIndexed { k, _ -> k != at.second }) } }
                                if (selected == at) selected = null; if (editing == at) editing = null
                            })
                        },
                        topMenu = { close ->
                            DropdownMenuItem({ Text(tr("Neue Aktion")) }, {
                                close()
                                val set = selected?.first ?: 0
                                vm.updateActions { vm.addAction(it, set, PgAction.empty(vm.freeActionName(tr("Aktion")))) }
                                val si = set.coerceIn(0, max(0, vm.actionSets.value.size - 1))
                                val at = si to (vm.actionSets.value.getOrNull(si)?.actions?.size ?: 1) - 1
                                selected = at; editing = at
                            })
                            if (hasImage) DropdownMenuItem({ Text(tr("Aktion aus Protokoll")) }, { close(); vm.actionFromHistory(selected?.first ?: 0) })
                            DropdownMenuItem({ Text(tr("Stapelverarbeitung …")) }, { close(); batchFor = action(selected) ?: sets.firstOrNull()?.actions?.firstOrNull() })
                            HorizontalDivider()
                            DropdownMenuItem({ Text(tr("Photoshop-Aktionen laden (.atn) …")) }, { close(); atnImport.launch(arrayOf("*/*")) })
                            DropdownMenuItem({ Text(tr("Satz als Photoshop-Aktionen sichern (.atn) …")) }, {
                                close(); exportSet = selected?.first ?: 0
                                atnExport.launch((sets.getOrNull(exportSet)?.name ?: "Aktionen") + ".atn")
                            })
                            DropdownMenuItem({ Text(tr("Exportordner wählen …")) }, { close(); folderLauncher.launch(null) })
                            DropdownMenuItem({ Text(tr("Standardaktionen wiederherstellen")) }, { close(); vm.updateActions { it + de.photographics.core.actions.ActionDefaults.sets() } })
                        },
                    )
                }
                val ed = editing
                val edAction = action(ed)
                if (wide) Row(Modifier.fillMaxSize()) {
                    list(Modifier.width(340.dp).fillMaxHeight())
                    VerticalDivider()
                    if (ed != null && edAction != null) NodeEditorPane(vm, edAction, hasImage, wide = true, onBack = null, onChange = { replace(ed, it) }, onPlay = { play(it) })
                    else Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) {
                        Text(tr("Eine Aktion wählen, um sie als Knoten zu bearbeiten."), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                } else if (ed != null && edAction != null) {
                    BackHandler { editing = null }
                    NodeEditorPane(vm, edAction, hasImage, wide = false, onBack = { editing = null }, onChange = { replace(ed, it) }, onPlay = { play(it) })
                } else list(Modifier.fillMaxSize())
            }
        }
    }

    renaming?.let { at ->
        val a = action(at)
        if (a == null) renaming = null else NameDialog(tr("Aktion umbenennen"), a.name, { n -> replace(at, a.copy(name = n)); renaming = null }) { renaming = null }
    }
    batchFor?.let { a -> BatchActionDialog(vm, sets, a) { batchFor = null } }
}

@Composable
private fun NameDialog(title: String, initial: String, onOk: (String) -> Unit, onDismiss: () -> Unit) {
    var name by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { OutlinedTextField(name, { name = it }, singleLine = true) },
        confirmButton = { TextButton(onClick = { if (name.isNotBlank()) onOk(name.trim()) }) { Text("OK") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Abbrechen")) } },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ActionList(
    sets: List<ActionSet>, selected: Pair<Int, Int>?, recording: Int?, wide: Boolean, modifier: Modifier,
    onSelect: (Pair<Int, Int>) -> Unit, onPlay: (Pair<Int, Int>) -> Unit, onEdit: (Pair<Int, Int>) -> Unit,
    onRecord: () -> Unit, onClose: () -> Unit,
    menu: @Composable (Pair<Int, Int>, () -> Unit) -> Unit,
    topMenu: @Composable (() -> Unit) -> Unit,
) {
    Column(modifier) {
        TopAppBar(
            title = { Text(tr("Aktionen")) },
            navigationIcon = { IconButton(onClick = onClose) { Icon(Icons.Filled.Close, tr("Schließen")) } },
            actions = {
                IconButton(onClick = onRecord) {
                    if (recording != null) Icon(Icons.Filled.Stop, tr("Aufnahme beenden"), tint = MaterialTheme.colorScheme.error)
                    else Icon(Icons.Filled.FiberManualRecord, tr("Aufnahme starten"), tint = Color(0xFFE5484D))
                }
                var open by remember { mutableStateOf(false) }
                Box {
                    IconButton(onClick = { open = true }) { Icon(Icons.Filled.MoreVert, tr("Weitere Optionen")) }
                    DropdownMenu(open, { open = false }) { topMenu { open = false } }
                }
            },
            colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface),
        )
        if (recording != null) Text(
            if (recording == 0) tr("● Aufnahme: jede Bearbeitung wird zum Schritt") else if (recording == 1) tr("● Aufnahme: 1 Schritt") else tr("● Aufnahme: {0} Schritte", recording),
            color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
        )
        LazyColumn(Modifier.fillMaxSize()) {
            sets.forEachIndexed { si, set ->
                item(key = "set$si") {
                    Text(set.name, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp))
                }
                items(set.actions.size, key = { "a$si-$it" }) { ai ->
                    val a = set.actions[ai]
                    val at = si to ai
                    val isSel = at == selected
                    val color = PgAction.COLORS.getOrElse(a.color) { 0 }
                    ListItem(
                        headlineContent = { Text(a.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        supportingContent = {
                            val chain = a.chain()
                            Text(
                                chain?.filter { it.step.command != ActionCommands.RESULT }?.let { c -> if (c.isEmpty()) tr("Leer") else c.joinToString(" › ") { ActionCommands.brief(it.step) } }
                                    ?: tr("Graph · {0} Knoten", a.nodes.size - 1),
                                maxLines = 2, overflow = TextOverflow.Ellipsis,
                            )
                        },
                        leadingContent = {
                            Box(Modifier.size(12.dp).background(if (color != 0) Color(color) else Color.Transparent, CircleShape)
                                .then(if (color == 0) Modifier.border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape) else Modifier))
                        },
                        trailingContent = {
                            Row {
                                IconButton(onClick = { onPlay(at) }) { Icon(Icons.Filled.PlayArrow, tr("Abspielen")) }
                                if (!wide) IconButton(onClick = { onEdit(at) }) { Icon(Icons.Filled.AccountTree, tr("Im Knoteneditor bearbeiten")) }
                                var open by remember { mutableStateOf(false) }
                                Box {
                                    IconButton(onClick = { open = true }) { Icon(Icons.Filled.MoreVert, tr("Weitere Optionen")) }
                                    DropdownMenu(open, { open = false }) { menu(at) { open = false } }
                                }
                            }
                        },
                        colors = ListItemDefaults.colors(containerColor = if (isSel) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface),
                        modifier = Modifier.clickable { onSelect(at) },
                    )
                }
            }
        }
    }
}

// ---------------------------------------------------------------- Knoteneditor

private const val NW = 196f
private const val NH = 76f
private const val GRID = 20f

private fun kindColor(cmd: String): Color = Color(when (cmd) {
    ActionCommands.SOURCE, ActionCommands.RESULT -> 0xFF8B8D98
    ActionCommands.EXPORT -> 0xFF30A46C
    ActionCommands.CONDITION, ActionCommands.MIXER -> 0xFFF76B15
    ActionCommands.FILTER, ActionCommands.SMART_FILTER -> 0xFF8E4EC6
    ActionCommands.ADJUST, ActionCommands.ADJUSTMENT_LAYER, ActionCommands.AUTO_TONE, ActionCommands.AUTO_CONTRAST -> 0xFF0090FF
    else -> 0xFFFFC53D
}.toInt())

/** Würde [from] → [to] einen Kreis bilden? */
private fun PgAction.reaches(from: Int, to: Int): Boolean {
    val seen = HashSet<Int>(); val st = ArrayDeque(listOf(from))
    while (st.isNotEmpty()) { val n = st.removeLast(); if (n == to) return true; if (seen.add(n)) outgoing(n).forEach { st.addLast(it.to) } }
    return false
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NodeEditorPane(
    vm: EditorViewModel, action: PgAction, hasImage: Boolean, wide: Boolean,
    onBack: (() -> Unit)?, onChange: (PgAction) -> Unit, onPlay: (PgAction) -> Unit,
) {
    // Lokaler Stand mit eigenem Rückgängig; jede Änderung wird sofort gesichert (wie Photoshop)
    var a by remember(action.name) { mutableStateOf(if (action.source == null) action.withChain(emptyList()) else action) }
    val undo = remember(action.name) { ArrayDeque<PgAction>() }
    val redo = remember(action.name) { ArrayDeque<PgAction>() }
    var mergeKey by remember { mutableStateOf<String?>(null) }
    var sel by remember(action.name) { mutableStateOf<Int?>(null) }
    var effectNode by remember(action.name) { mutableStateOf<Int?>(null) }
    var selLink by remember(action.name) { mutableStateOf<ActionLink?>(null) }
    var sheet by remember { mutableStateOf(false) }
    var catalogFrom by remember { mutableStateOf<Pair<Pair<Int, Int>?, Offset?>?>(null) }
    var renaming by remember { mutableStateOf(false) }
    val thumbs = remember { mutableStateMapOf<Int, ImageBitmap>() }
    var previewError by remember { mutableStateOf<String?>(null) }
    var fitRequest by remember { mutableStateOf(0) }
    var help by remember { mutableStateOf(false) }

    fun change(n: PgAction, merge: String? = null) {
        if (merge == null || merge != mergeKey) { undo.addLast(a); if (undo.size > 200) undo.removeFirst() }
        mergeKey = merge; redo.clear()
        a = n; onChange(n)
    }
    fun updateStep(id: Int, s: ActionStep, merge: String?) = change(a.copy(nodes = a.nodes.map { if (it.id == id) it.copy(step = s) else it }), merge?.let { "$id:$it" })
    fun deleteSelection() {
        selLink?.let { l -> selLink = null; change(a.copy(links = a.links - l)); return }
        val id = sel ?: return
        val n = a.node(id) ?: return
        if (n.step.command == ActionCommands.SOURCE) { vm.showHint(tr("Die Quelle lässt sich nicht löschen.")); return }
        val ins = a.incoming(id); val outs = a.outgoing(id)
        val heal = if (ins.size == 1 && ActionCommands.outputs(n.step) == 1) outs.map { ActionLink(ins[0].from, ins[0].fromPort, it.to, it.toPort) } else emptyList()
        sel = null; sheet = false
        change(a.copy(nodes = a.nodes.filter { it.id != id }, links = a.links.filter { it.from != id && it.to != id } + heal))
    }
    fun snap(v: Float) = (v / GRID).roundToInt() * GRID
    fun addNode(cmd: String, from: Pair<Int, Int>?, at: Offset?, extra: Map<String, String> = emptyMap()) {
        val step = ActionCommands.create(cmd, extra)
        val id = a.nextId
        val src = from ?: sel?.let { s -> a.node(s)?.takeIf { ActionCommands.outputs(it.step) > 0 }?.let { s to 0 } }
        val srcNode = src?.let { a.node(it.first) }
        val pos = at ?: srcNode?.let { Offset(it.x + NW + 50f, it.y) } ?: Offset((a.nodes.maxOfOrNull { it.x } ?: 0f) + NW + 50f, 0f)
        var nodes = a.nodes + ActionNode(id, step, snap(pos.x), snap(pos.y))
        var links = a.links
        if (src != null && ActionCommands.inputs(step) > 0) {
            val (sid, sport) = src
            if (from == null && ActionCommands.outputs(step) > 0) {
                val old = links.filter { it.from == sid && it.fromPort == sport }
                links = links - old.toSet() + old.map { it.copy(from = id, fromPort = 0) }
                val after = HashSet<Int>().also { s -> val st = ArrayDeque(old.map { it.to }); while (st.isNotEmpty()) { val n = st.removeLast(); if (s.add(n)) a.outgoing(n).forEach { st.addLast(it.to) } } }
                nodes = nodes.map { if (it.id in after) it.copy(x = it.x + NW + 50f) else it }
            }
            links = links + ActionLink(sid, sport, id, 0)
        }
        sel = id; selLink = null
        change(a.copy(nodes = nodes, links = links))
    }
    fun arrange() {
        val order = ActionRunner.order(a)
        val depth = HashMap<Int, Int>()
        for (n in order) depth[n.id] = (a.incoming(n.id).maxOfOrNull { (depth[it.from] ?: 0) + 1 } ?: 0)
        val maxD = depth.values.maxOrNull() ?: 0
        a.nodes.filter { it.id !in depth }.forEach { depth[it.id] = maxD + 1 }
        val cols = a.nodes.groupBy { depth[it.id] ?: 0 }
        change(a.copy(nodes = a.nodes.map { n ->
            val col = cols[depth[n.id] ?: 0]!!.sortedBy { it.y }
            val i = col.indexOf(n)
            n.copy(x = (depth[n.id] ?: 0) * (NW + 60f), y = ((i - (col.size - 1) / 2f) * (NH + 46f)))
        }))
        fitRequest++
    }

    // Vorschaubilder je Knoten (verzögert, damit Ziehen an Reglern flüssig bleibt)
    LaunchedEffect(a) {
        if (!hasImage) return@LaunchedEffect
        delay(250)
        val (t, err) = vm.actionPreview(a)
        thumbs.clear(); thumbs.putAll(t); previewError = err
    }

    Row(Modifier.fillMaxSize()) {
        Column(Modifier.weight(1f).fillMaxHeight()) {
            TopAppBar(
                title = {
                    Text(a.name, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.clickable { renaming = true })
                },
                navigationIcon = { if (onBack != null) IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, tr("Zurück")) } },
                actions = {
                    IconButton(onClick = { undo.removeLastOrNull()?.let { p -> redo.addLast(a); a = p; mergeKey = null; onChange(p) } }, enabled = undo.isNotEmpty()) { Icon(Icons.AutoMirrored.Filled.Undo, tr("Rückgängig")) }
                    IconButton(onClick = { redo.removeLastOrNull()?.let { p -> undo.addLast(a); a = p; mergeKey = null; onChange(p) } }, enabled = redo.isNotEmpty()) { Icon(Icons.AutoMirrored.Filled.Redo, tr("Wiederholen")) }
                    IconButton(onClick = { arrange() }) { Icon(Icons.Filled.FitScreen, tr("Automatisch anordnen")) }
                    IconButton(onClick = { help = true }) { Icon(Icons.AutoMirrored.Filled.HelpOutline, tr("Kurzhilfe")) }
                    if (hasImage) IconButton(onClick = { onPlay(a) }) { Icon(Icons.Filled.PlayArrow, tr("Abspielen")) }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface),
            )
            Box(Modifier.weight(1f).fillMaxWidth()) {
                NodeCanvas(
                    a, sel, selLink, thumbs, hasImage, fitRequest,
                    onSelect = { id -> sel = id; selLink = null; if (id != null && !wide) sheet = true },
                    onSelectLink = { l -> selLink = l; sel = null },
                    onMove = { id, x, y, gesture -> change(a.copy(nodes = a.nodes.map { if (it.id == id) it.copy(x = x, y = y) else it }), "move:$gesture") },
                    onConnect = { f, fp, t, tp ->
                        if (f == t || a.reaches(t, f)) vm.showHint(tr("Diese Verbindung würde einen Kreis bilden."))
                        else change(a.copy(links = a.links.filterNot { it.to == t && it.toPort == tp } + ActionLink(f, fp, t, tp)))
                    },
                    onDetach = { l -> change(a.copy(links = a.links - l)) },
                    onDropEmpty = { from, at -> catalogFrom = from to at },
                )
                // Unten: neuer Knoten; gewählte Verbindung löschen
                Row(Modifier.align(Alignment.BottomEnd).padding(16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (selLink != null) FilledTonalButton(onClick = { deleteSelection() }) { Icon(Icons.Filled.Delete, null); Spacer(Modifier.width(8.dp)); Text(tr("Verbindung löschen")) }
                    if (!wide && sel != null) FilledTonalButton(onClick = { sheet = true }) { Icon(Icons.Filled.Tune, null); Spacer(Modifier.width(8.dp)); Text(tr("Einstellungen")) }
                    Button(onClick = { catalogFrom = null to null }) { Icon(Icons.Filled.Add, null); Spacer(Modifier.width(8.dp)); Text(tr("Knoten")) }
                }
                previewError?.let { e ->
                    Text(tr("Vorschau: {0}", e), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.align(Alignment.BottomStart).padding(16.dp).width(260.dp))
                }
            }
        }
        if (wide) {
            VerticalDivider()
            Column(Modifier.width(340.dp).fillMaxHeight().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Inspector(a, sel, thumbs, ::updateStep, { change(it) }, { deleteSelection() }, { effectNode = it; sheet = false })
            }
        }
    }

    // Korrektur eines Knotens mit denselben Bedienfeldern wie Einstellungsebenen (Kurven, LUT …)
    effectNode?.let { id ->
        val st = a.node(id)?.step
        val adj = st?.let { ActionCommands.adjustment(it) }
        if (adj == null) { effectNode = null } else {
            val ui by vm.state.collectAsState()
            val lutLauncher = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { it?.let(vm::importLut) }
            Dialog(onDismissRequest = { effectNode = null }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
                AdjustmentPanel(
                    adj, onChange = { na -> a.node(id)?.step?.let { cur -> updateStep(id, ActionCommands.withAdjustment(cur, na), "fxwin") } },
                    onClose = { effectNode = null },
                    modifier = Modifier.widthIn(max = 420.dp).fillMaxWidth(0.94f).heightIn(max = 640.dp),
                    lutLibrary = ui.lutLibrary,
                    onLoadLut = { lutLauncher.launch(arrayOf("*/*")) },
                )
            }
        }
    }

    if (!wide && sheet && sel != null && a.node(sel!!) != null) {
        ModalBottomSheet(onDismissRequest = { sheet = false }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = false)) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Inspector(a, sel, thumbs, ::updateStep, { change(it) }, { deleteSelection() }, { effectNode = it; sheet = false })
            }
        }
    }

    catalogFrom?.let { (from, at) ->
        ModalBottomSheet(onDismissRequest = { catalogFrom = null }) {
            var query by remember { mutableStateOf("") }
            val hits = remember(query) { ActionCommands.search(query, a.source != null) }
            val searching = query.isNotBlank()
            val groups = if (searching) emptyList() else ActionCommands.catalog.map { (g, cmds) ->
                g to cmds.filter { it != ActionCommands.SOURCE || a.source == null }
            }
            OutlinedTextField(
                query, { query = it }, singleLine = true,
                placeholder = { Text(tr("Knoten suchen …")) },
                leadingIcon = { Icon(Icons.Filled.Search, null) },
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Done),
                keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = {
                    hits.firstOrNull()?.let { h -> catalogFrom = null; addNode(h.command, from, at, h.extra) }
                }),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
            )
            LazyColumn(Modifier.fillMaxWidth().padding(bottom = 24.dp)) {
                if (searching) items(hits) { h ->
                    ListItem(
                        headlineContent = { Text(h.title) },
                        supportingContent = { Text(h.group) },
                        leadingContent = { Box(Modifier.size(10.dp).background(kindColor(h.command), CircleShape)) },
                        modifier = Modifier.clickable { catalogFrom = null; addNode(h.command, from, at, h.extra) },
                    )
                }
                if (searching && hits.isEmpty()) item { Text(tr("Kein Knoten gefunden."), color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(20.dp)) }
                for ((group, cmds) in groups) {
                    item { Text(group, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(start = 20.dp, top = 12.dp, bottom = 4.dp)) }
                    items(cmds) { cmd ->
                        ListItem(
                            headlineContent = { Text(ActionCommands.title(cmd)) },
                            leadingContent = { Box(Modifier.size(10.dp).background(kindColor(cmd), CircleShape)) },
                            modifier = Modifier.clickable { catalogFrom = null; addNode(cmd, from, at) },
                        )
                    }
                }
            }
        }
    }
    if (help) AlertDialog(
        onDismissRequest = { help = false },
        title = { Text(tr("Kurzhilfe")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                for ((t, d) in listOf(
                    tr("Verbinden") to tr("Vom Ausgang (rechts) zum Eingang (links) ziehen. Ins Leere ziehen öffnet die Knotenauswahl."),
                    tr("Verzweigen") to tr("Einen Ausgang an mehrere Knoten ziehen – jeder Zweig bekommt eine Kopie, z. B. mehrere Exportgrößen."),
                    tr("Bedingung") to tr("Ja/Nein-Ausgang nach Format, Größe, Transparenz oder Dateiname."),
                    tr("Mischer") to tr("Zwei Zweige als Ebenen mit Füllmethode zusammenführen (z. B. Orton-Effekt)."),
                    tr("Ergebnis") to tr("Was hier ankommt, wird zum offenen Bild. Ohne Ergebnis-Knoten bleibt es beim Hauptzweig."),
                    tr("Gesten") to tr("Ein Finger verschiebt Knoten oder die Fläche, zwei Finger zoomen. Antippen wählt aus."),
                )) Column { Text(t, style = MaterialTheme.typography.labelLarge); Text(d, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
        },
        confirmButton = { TextButton(onClick = { help = false }) { Text("OK") } },
    )
    if (renaming) NameDialog(tr("Aktion umbenennen"), a.name, { n -> change(a.copy(name = n)); renaming = false }) { renaming = false }
}

/**
 * Zeichenfläche: ein Finger verschiebt Knoten bzw. die Fläche, zwei Finger zoomen. Vom Ausgang
 * (rechter Punkt) ziehen verbindet; ins Leere gezogen öffnet sich die Knotenauswahl.
 */
@Composable
private fun NodeCanvas(
    a: PgAction, sel: Int?, selLink: ActionLink?, thumbs: Map<Int, ImageBitmap>, hasImage: Boolean, fitRequest: Int,
    onSelect: (Int?) -> Unit, onSelectLink: (ActionLink) -> Unit,
    onMove: (Int, Float, Float, Int) -> Unit,
    onConnect: (Int, Int, Int, Int) -> Unit, onDetach: (ActionLink) -> Unit,
    onDropEmpty: (Pair<Int, Int>, Offset) -> Unit,
) {
    val density = LocalDensity.current
    val unit = with(density) { 1.dp.toPx() }
    var ox by remember { mutableStateOf(0f) }
    var oy by remember { mutableStateOf(0f) }
    var zoom by remember { mutableStateOf(1f) }
    var size by remember { mutableStateOf(IntSize.Zero) }
    var fitted by remember { mutableStateOf(-1) }
    var linkFrom by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var linkEnd by remember { mutableStateOf(Offset.Zero) }
    val cur by rememberUpdatedState(a)
    val cb by rememberUpdatedState(listOf(onSelect, onSelectLink, onMove, onConnect, onDetach, onDropEmpty))
    val measurer = rememberTextMeasurer()
    val scheme = MaterialTheme.colorScheme
    var gestureNo by remember { mutableStateOf(0) }

    // Graph-Einheiten (dp) → Bildschirmpixel
    fun sc() = zoom * unit
    fun sx(gx: Float) = gx * sc() + ox
    fun sy(gy: Float) = gy * sc() + oy
    fun inPort(n: ActionNode, i: Int) = Offset(sx(n.x), sy(n.y + NH * (i + 1) / (ActionCommands.inputs(n.step) + 1)))
    fun outPort(n: ActionNode, i: Int) = Offset(sx(n.x + NW), sy(n.y + NH * (i + 1) / (ActionCommands.outputs(n.step) + 1)))
    fun nodeAt(p: Offset) = cur.nodes.lastOrNull { n -> p.x >= sx(n.x) && p.x <= sx(n.x + NW) && p.y >= sy(n.y) && p.y <= sy(n.y + NH) }
    val touch = 22 * unit
    fun outPortAt(p: Offset): Pair<Int, Int>? {
        for (n in cur.nodes) for (i in 0 until ActionCommands.outputs(n.step)) if ((outPort(n, i) - p).getDistance() <= touch) return n.id to i
        return null
    }
    fun inPortAt(p: Offset, slack: Float = 0f): Pair<Int, Int>? {
        var best: Pair<Int, Int>? = null; var bd = Float.MAX_VALUE
        for (n in cur.nodes) for (i in 0 until ActionCommands.inputs(n.step)) {
            val d = (inPort(n, i) - p).getDistance()
            if (d <= touch + slack && d < bd) { bd = d; best = n.id to i }
        }
        if (best == null) nodeAt(p)?.takeIf { ActionCommands.inputs(it.step) > 0 }?.let { n ->
            best = n.id to ((0 until ActionCommands.inputs(n.step)).firstOrNull { k -> cur.links.none { it.to == n.id && it.toPort == k } } ?: 0)
        }
        return best
    }
    fun bez(p0: Offset, p1: Offset, t: Float): Offset {
        val dx = max(40 * unit, abs(p1.x - p0.x) * 0.5f)
        val c0 = Offset(p0.x + dx, p0.y); val c1 = Offset(p1.x - dx, p1.y)
        val u = 1 - t
        return p0 * (u * u * u) + c0 * (3 * u * u * t) + c1 * (3 * u * t * t) + p1 * (t * t * t)
    }
    fun linkAt(p: Offset): ActionLink? = cur.links.firstOrNull { l ->
        val f = cur.node(l.from) ?: return@firstOrNull false; val t = cur.node(l.to) ?: return@firstOrNull false
        val p0 = outPort(f, l.fromPort); val p1 = inPort(t, l.toPort)
        (0..24).any { k -> (bez(p0, p1, k / 24f) - p).getDistance() < 14 * unit }
    }
    fun fit() {
        if (cur.nodes.isEmpty() || size.width == 0) return
        val x0 = cur.nodes.minOf { it.x }; val y0 = cur.nodes.minOf { it.y }
        val x1 = cur.nodes.maxOf { it.x } + NW; val y1 = cur.nodes.maxOf { it.y } + NH
        val all = min(1.2f, min((size.width / unit - 48) / (x1 - x0), (size.height / unit - 120) / (y1 - y0)))
        // Schmale Bildschirme: lesbar bleiben (Titel ab 40 %) und lieber seitlich schieben
        val minZoom = if (size.width / unit < 600) 0.7f else 0.3f
        zoom = all.coerceIn(minZoom, 1.2f)
        ox = if (all < minZoom) 16 * unit - x0 * sc() else size.width / 2f - (x0 + x1) / 2 * sc()
        oy = size.height / 2f - (y0 + y1) / 2 * sc() - 24 * unit
    }
    if (fitted != fitRequest && size.width > 0) { fit(); fitted = fitRequest }

    Box(Modifier.fillMaxSize()) {
        Canvas(
            Modifier.fillMaxSize().background(scheme.surfaceContainerLowest)
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val start = down.position
                        val g = ++gestureNo
                        val out = outPortAt(start)
                        val node = nodeAt(start)
                        val inp = if (out == null && node == null) inPortAt(start) else null
                        var mode = when {
                            out != null -> 2
                            inp != null && cur.links.any { it.to == inp.first && it.toPort == inp.second } -> 3
                            node != null -> 1
                            else -> 0
                        }
                        if (mode == 3) {
                            val l = cur.links.first { it.to == inp!!.first && it.toPort == inp.second }
                            @Suppress("UNCHECKED_CAST") (cb[4] as (ActionLink) -> Unit)(l)
                            linkFrom = l.from to l.fromPort; linkEnd = start; mode = 2
                        } else if (mode == 2) { linkFrom = out; linkEnd = start }
                        val nodeStart = node?.let { Offset(it.x, it.y) }
                        var total = Offset.Zero
                        var moved = false
                        var pinched = false
                        while (true) {
                            val ev = awaitPointerEvent()
                            val pressed = ev.changes.filter { it.pressed }
                            if (pressed.isEmpty()) break
                            if (pressed.size >= 2) {
                                pinched = true; moved = true
                                val zc = ev.calculateZoom(); val pan = ev.calculatePan(); val c = ev.calculateCentroid()
                                val nz = (zoom * zc).coerceIn(0.25f, 2.5f)
                                val f = nz / zoom
                                ox = c.x - (c.x - ox) * f + pan.x; oy = c.y - (c.y - oy) * f + pan.y; zoom = nz
                                linkFrom = null
                            } else if (!pinched) {
                                val ch = pressed.first()
                                val d = ch.positionChange()
                                total += d
                                if (total.getDistance() > viewConfiguration.touchSlop) moved = true
                                when (mode) {
                                    0 -> if (moved) { ox += d.x; oy += d.y }
                                    1 -> if (moved && node != null && nodeStart != null) {
                                        @Suppress("UNCHECKED_CAST")
                                        (cb[2] as (Int, Float, Float, Int) -> Unit)(node.id, snapF(nodeStart.x + total.x / sc()), snapF(nodeStart.y + total.y / sc()), g)
                                    }
                                    2 -> linkEnd = ch.position
                                }
                            }
                            ev.changes.forEach { it.consume() }
                        }
                        val end = linkEnd
                        if (mode == 2) {
                            val from = linkFrom
                            linkFrom = null
                            if (from != null && !pinched) {
                                val target = inPortAt(end, slack = 10 * unit)
                                @Suppress("UNCHECKED_CAST")
                                if (target != null) (cb[3] as (Int, Int, Int, Int) -> Unit)(from.first, from.second, target.first, target.second)
                                else if (moved) (cb[5] as (Pair<Int, Int>, Offset) -> Unit)(from, Offset((end.x - ox) / sc(), (end.y - oy) / sc() - NH / 2))
                            }
                        } else if (!moved) {
                            @Suppress("UNCHECKED_CAST")
                            when {
                                node != null -> (cb[0] as (Int?) -> Unit)(node.id)
                                else -> linkAt(start)?.let { (cb[1] as (ActionLink) -> Unit)(it) } ?: (cb[0] as (Int?) -> Unit)(null)
                            }
                        } else if (mode == 1 && node != null) {
                            @Suppress("UNCHECKED_CAST") (cb[0] as (Int?) -> Unit)(node.id)
                        }
                    }
                },
        ) {
            if (size != IntSize(this.size.width.toInt(), this.size.height.toInt())) size = IntSize(this.size.width.toInt(), this.size.height.toInt())
            // Punktraster
            val step = GRID * sc() * (if (zoom < 0.6f) 2 else 1)
            var gx = ((ox % step) + step) % step
            val dot = scheme.outlineVariant.copy(alpha = 0.6f)
            while (gx < this.size.width) {
                var gy = ((oy % step) + step) % step
                while (gy < this.size.height) { drawRect(dot, Offset(gx - unit * 0.75f, gy - unit * 0.75f), Size(unit * 1.5f, unit * 1.5f)); gy += step }
                gx += step
            }
            // Verbindungen
            for (l in a.links) {
                val f = a.node(l.from) ?: continue; val t = a.node(l.to) ?: continue
                val p0 = outPort(f, l.fromPort); val p1 = inPort(t, l.toPort)
                val col = when {
                    l == selLink -> scheme.primary
                    f.step.command == ActionCommands.CONDITION -> if (l.fromPort == 0) Color(0xFF30A46C) else Color(0xFFE5484D)
                    else -> scheme.onSurfaceVariant.copy(alpha = 0.8f)
                }
                drawPath(curve(p0, p1, unit), col, style = Stroke(width = (if (l == selLink) 3.5f else 2.2f) * unit))
            }
            linkFrom?.let { (id, port) -> a.node(id)?.let { n -> drawPath(curve(outPort(n, port), linkEnd, unit), scheme.primary, style = Stroke(width = 2.5f * unit)) } }
            // Knoten
            val order = ActionRunner.order(a).map { it.id }
            for (n in a.nodes) drawNode(n, order.indexOf(n.id), n.id == sel, Offset(sx(n.x), sy(n.y)), sc(), unit, thumbs[n.id], measurer, scheme, inLabels = ActionCommands.inputLabels(n.step), outLabels = ActionCommands.outputLabels(n.step),
                connectedIn = (0 until ActionCommands.inputs(n.step)).map { i -> a.links.any { it.to == n.id && it.toPort == i } },
                connectedOut = (0 until ActionCommands.outputs(n.step)).map { i -> a.links.any { it.from == n.id && it.fromPort == i } })
        }
        // Zoomknöpfe
        Row(Modifier.align(Alignment.BottomStart).padding(16.dp).background(scheme.surfaceContainerHigh, RoundedCornerShape(20.dp))) {
            TextButton(onClick = { val c = Offset(size.width / 2f, size.height / 2f); val nz = (zoom / 1.25f).coerceIn(0.25f, 2.5f); ox = c.x - (c.x - ox) * nz / zoom; oy = c.y - (c.y - oy) * nz / zoom; zoom = nz }) { Text("−") }
            TextButton(onClick = { fit() }) { Text(tr("Alles")) }
            TextButton(onClick = { val c = Offset(size.width / 2f, size.height / 2f); val nz = (zoom * 1.25f).coerceIn(0.25f, 2.5f); ox = c.x - (c.x - ox) * nz / zoom; oy = c.y - (c.y - oy) * nz / zoom; zoom = nz }) { Text("+") }
        }
    }
}

private fun snapF(v: Float) = (v / GRID).roundToInt() * GRID

private fun curve(p0: Offset, p1: Offset, unit: Float) = Path().apply {
    val dx = max(40 * unit, abs(p1.x - p0.x) * 0.5f)
    moveTo(p0.x, p0.y); cubicTo(p0.x + dx, p0.y, p1.x - dx, p1.y, p1.x, p1.y)
}

private fun DrawScope.drawNode(
    n: ActionNode, index: Int, selected: Boolean, pos: Offset, s: Float, unit: Float, thumb: ImageBitmap?,
    measurer: androidx.compose.ui.text.TextMeasurer, scheme: androidx.compose.material3.ColorScheme,
    inLabels: List<String>, outLabels: List<String>, connectedIn: List<Boolean>, connectedOut: List<Boolean>,
) {
    val w = NW * s; val h = NH * s; val r = 10 * s
    val enabled = n.step.enabled
    val unreachable = index < 0 && n.step.command != ActionCommands.SOURCE
    val alpha = if (!enabled || unreachable) 0.55f else 1f
    drawRoundRect(Color.Black.copy(alpha = 0.18f), pos + Offset(0f, 3 * s), Size(w, h), CornerRadius(r))
    drawRoundRect(scheme.surfaceContainerHigh.copy(alpha = alpha), pos, Size(w, h), CornerRadius(r))
    drawRoundRect(if (selected) scheme.primary else scheme.outlineVariant, pos, Size(w, h), CornerRadius(r), style = Stroke(width = (if (selected) 2.5f else 1f) * unit))
    clipRect(pos.x, pos.y, pos.x + w, pos.y + 4 * s) { drawRoundRect(kindColor(n.step.command).copy(alpha = alpha), pos, Size(w, h), CornerRadius(r)) }

    var tx = pos.x + 10 * s
    if (thumb != null && s > 0.45f * unit) {
        val bw = 58 * s; val bh = h - 22 * s
        val sc = min(bw / thumb.width, bh / thumb.height)
        val iw = thumb.width * sc; val ih = thumb.height * sc
        val ix = tx + (bw - iw) / 2; val iy = pos.y + 11 * s + (bh - ih) / 2
        drawRect(Color(0xFFCCCCCC), Offset(ix, iy), Size(iw, ih))
        drawImage(thumb, IntOffset.Zero, IntSize(thumb.width, thumb.height), IntOffset(ix.roundToInt(), iy.roundToInt()), IntSize(iw.roundToInt().coerceAtLeast(1), ih.roundToInt().coerceAtLeast(1)), alpha = alpha)
        tx += bw + 8 * s
    }
    if (index > 0 && s > 0.45f * unit) {
        val l = measurer.measure(index.toString(), TextStyle(fontSize = (9 * s / unit).sp, fontWeight = FontWeight.Bold, color = scheme.onSurfaceVariant))
        val bw = max(l.size.width + 8 * s, 16 * s); val bh = 15 * s
        val b = Offset(pos.x + 5 * s, pos.y + 7 * s)
        drawRoundRect(scheme.surfaceContainerHighest, b, Size(bw, bh), CornerRadius(bh / 2))
        drawText(l, topLeft = b + Offset((bw - l.size.width) / 2, (bh - l.size.height) / 2))
    }
    val textW = (pos.x + w - tx - (if (outLabels.isNotEmpty()) 40 else 14) * s).roundToInt()
    if (s > 0.4f * unit && textW > 20) {
        val t1 = measurer.measure(ActionCommands.nodeTitle(n.step), TextStyle(fontSize = (11.5f * s / unit).sp, fontWeight = FontWeight.SemiBold, color = scheme.onSurface.copy(alpha = alpha)),
            overflow = TextOverflow.Ellipsis, maxLines = 1, constraints = Constraints(maxWidth = textW))
        drawText(t1, topLeft = Offset(tx, pos.y + 11 * s))
        val sub = when {
            !enabled -> tr("Aus – Bild läuft unverändert durch")
            unreachable -> tr("Nicht verbunden")
            n.step.command == ActionCommands.SOURCE -> tr("Offenes Bild oder Datei im Stapel")
            else -> n.step.summary.ifBlank { n.step.label }
        }
        val t2 = measurer.measure(sub, TextStyle(fontSize = (10f * s / unit).sp, color = scheme.onSurfaceVariant.copy(alpha = alpha)),
            overflow = TextOverflow.Ellipsis, maxLines = 2, constraints = Constraints(maxWidth = textW))
        drawText(t2, topLeft = Offset(tx, pos.y + 31 * s))
    }
    val pr = 7 * s
    fun port(p: Offset, filled: Boolean, color: Color?) {
        val c = color ?: scheme.onSurfaceVariant
        drawCircle(scheme.surfaceContainerLowest, pr, p)
        drawCircle(c, pr, p, style = Stroke(width = 2 * unit))
        if (filled) drawCircle(c, pr * 0.45f, p)
    }
    val ni = connectedIn.size; val no = connectedOut.size
    for (i in 0 until ni) {
        val p = Offset(pos.x, pos.y + h * (i + 1) / (ni + 1))
        port(p, connectedIn[i], null)
        inLabels.getOrNull(i)?.let { t ->
            val l = measurer.measure(t, TextStyle(fontSize = (9 * s / unit).sp, color = scheme.onSurfaceVariant))
            val lp = Offset(p.x - l.size.width - 10 * s, p.y - l.size.height - 3 * s)
            drawRoundRect(scheme.surfaceContainerLowest.copy(alpha = 0.92f), lp - Offset(4 * s, 1f), Size(l.size.width + 8 * s, l.size.height + 2f), CornerRadius(l.size.height / 2f))
            drawText(l, topLeft = lp)
        }
    }
    for (i in 0 until no) {
        val p = Offset(pos.x + w, pos.y + h * (i + 1) / (no + 1))
        val col = if (n.step.command == ActionCommands.CONDITION) (if (i == 0) Color(0xFF30A46C) else Color(0xFFE5484D)) else null
        port(p, connectedOut[i], col)
        outLabels.getOrNull(i)?.let { t ->
            val l = measurer.measure(t, TextStyle(fontSize = (9 * s / unit).sp, color = scheme.onSurfaceVariant))
            drawText(l, topLeft = Offset(p.x - l.size.width - 12 * s, p.y - l.size.height / 2f))
        }
    }
}

// ---------------------------------------------------------------- Werte

@Composable
private fun Inspector(
    a: PgAction, sel: Int?, thumbs: Map<Int, ImageBitmap>,
    updateStep: (Int, ActionStep, String?) -> Unit, change: (PgAction) -> Unit, delete: () -> Unit,
    openEffect: (Int) -> Unit = {},
) {
    val n = sel?.let { a.node(it) }
    if (n == null) {
        Text(tr("Aktion"), style = MaterialTheme.typography.titleMedium)
        Text(a.chain()?.let { when (it.size) {
                0 -> tr("Noch leer. Mit „Knoten“ einen Schritt hinzufügen, oder in der Aktionsliste aufnehmen.")
                1 -> tr("Kette mit 1 Schritt – wie eine Photoshop-Aktion.")
                else -> tr("Kette mit {0} Schritten – wie eine Photoshop-Aktion.", it.size)
            } }
            ?: tr("Graph mit {0} Knoten. Abgespielt wird von der Quelle aus; Verzweigungen arbeiten mit Kopien des Bildes.", a.nodes.size - 1),
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        SwitchLine(tr("Nicht-destruktiv abspielen"), tr("Filter als Smartfilter, Korrekturen als Einstellungsebenen"), a.nonDestructive) { change(a.copy(nonDestructive = it)) }
        Text(tr("Farbe"), style = MaterialTheme.typography.labelLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PgAction.COLORS.forEachIndexed { i, c ->
                Box(Modifier.size(28.dp).background(if (c != 0) Color(c) else MaterialTheme.colorScheme.surfaceContainerHighest, CircleShape)
                    .border(if (a.color == i) 3.dp else 1.dp, if (a.color == i) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant, CircleShape)
                    .clickable { change(a.copy(color = i)) })
            }
        }
        return
    }
    val s = n.step
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(ActionCommands.nodeTitle(s), style = MaterialTheme.typography.titleMedium)
            val help = when (s.command) {
                ActionCommands.SOURCE -> tr("Das Bild, auf dem die Aktion läuft (offenes Bild oder Datei im Stapel).")
                ActionCommands.RESULT -> tr("Was hier ankommt, wird zum offenen Bild.")
                ActionCommands.CONDITION -> tr("Leitet das Bild in den Ja- oder Nein-Ausgang.")
                ActionCommands.MIXER -> tr("Legt den oberen Zweig als Ebene über den unteren.")
                ActionCommands.EXPORT -> tr("Schreibt eine Datei; das Bild läuft unverändert weiter.")
                else -> ""
            }
            if (help.isNotEmpty()) Text(help, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (s.command != ActionCommands.SOURCE && s.command != ActionCommands.RESULT) IconButton(onClick = delete) { Icon(Icons.Filled.Delete, tr("Knoten löschen")) }
    }
    if (s.command != ActionCommands.SOURCE && s.command != ActionCommands.RESULT)
        SwitchLine(tr("Aktiv"), tr("Aus: das Bild läuft unverändert durch"), s.enabled) { updateStep(n.id, s.copy(enabled = it), null) }
    thumbs[n.id]?.let { t ->
        androidx.compose.foundation.Image(t, null, Modifier.fillMaxWidth().height(160.dp).background(MaterialTheme.colorScheme.surfaceContainerHighest, RoundedCornerShape(12.dp)).padding(4.dp))
        Text(tr("Bild nach diesem Knoten"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    for (p in ActionCommands.params(s).filter { it.visibleIf?.invoke(s) != false }) ParamField(n.id, s, p, updateStep)
    if ((s.command == ActionCommands.ADJUST || s.command == ActionCommands.ADJUSTMENT_LAYER) && ActionCommands.adjustment(s) != null) {
        Text(tr("Werte"), style = MaterialTheme.typography.labelLarge)
        androidx.compose.material3.FilledTonalButton(onClick = { openEffect(n.id) }, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Filled.Tune, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text(tr("Einstellungen öffnen …"))
        }
        Text(tr("Dieselben Bedienfelder wie bei Einstellungsebenen."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (s.command == ActionCommands.EXPORT) {
        val p0 = ActionCommands.preset(s)
        fun set(p: de.photographics.core.export.ExportPreset, key: String?) = updateStep(n.id, s.with("preset", p.encode()), key?.let { "preset:$it" })
        Text(tr("Datei"), style = MaterialTheme.typography.labelLarge)
        ChoiceField(tr("Format"), ExportFormat.entries.map { it.name to it.label }, p0.format.name) { set(p0.copy(format = ExportFormat.valueOf(it)), null) }
        if (p0.format.lossy) SliderLine(tr("Qualität"), p0.quality.toFloat(), 1f, 100f, 0) { set(p0.copy(quality = it.roundToInt()), "q") }
        NumberLine(tr("Lange Kante (px, 0 = Originalgröße)"), p0.longEdge.toFloat(), 0) { set(p0.copy(longEdge = it.roundToInt().coerceIn(0, 30000)), "le") }
        OutlinedTextField(p0.suffix, { set(p0.copy(suffix = it), "sfx") }, label = { Text(tr("Namenszusatz")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
        SwitchLine(tr("In sRGB umwandeln"), null, p0.srgb) { set(p0.copy(srgb = it), null) }
        Text(tr("Platzhalter im Namen: {name} Dateiname · {n} laufende Nummer · {w}/{h} Größe · {date} Datum"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun ParamField(id: Int, s: ActionStep, p: ActionParam, updateStep: (Int, ActionStep, String?) -> Unit) {
    val v = s.str(p.key, p.default)
    when (p.kind) {
        ActionParam.Kind.NUMBER ->
            if (p.max - p.min <= 1000f) SliderLine(p.label, v.toFloatOrNull() ?: p.default.toFloat(), p.min, p.max, p.decimals) { updateStep(id, s.with(p.key, roundTo(it, p.decimals)), p.key) }
            else NumberLine(p.label, v.toFloatOrNull() ?: p.default.toFloat(), p.decimals) { updateStep(id, s.with(p.key, roundTo(it.coerceIn(p.min, p.max), p.decimals)), p.key) }
        ActionParam.Kind.SWITCH -> SwitchLine(p.label, null, v == "1" || v == "true") { updateStep(id, s.with(p.key, it), null) }
        ActionParam.Kind.TEXT -> OutlinedTextField(v, { updateStep(id, s.with(p.key, it), p.key) }, label = { Text(p.label) }, singleLine = true, modifier = Modifier.fillMaxWidth())
        ActionParam.Kind.CHOICE -> ChoiceField(p.label, p.choices, v) { updateStep(id, ActionCommands.reset(s.with(p.key, it), p.key), null) }
        ActionParam.Kind.FILTER -> ChoiceField(p.label, FilterCatalog.specs.map { it.id to it.label }, v) { updateStep(id, ActionCommands.reset(s.with("id", it), "id"), null) }
        ActionParam.Kind.ADJUSTMENT -> ChoiceField(p.label, AdjustmentType.entries.map { it.name to it.label }, v) { updateStep(id, ActionCommands.reset(s.with("type", it), "type"), null) }
        ActionParam.Kind.EXPORT_PRESET -> {}
    }
}

private fun roundTo(v: Float, decimals: Int): Float = if (decimals == 0) v.roundToInt().toFloat() else (Math.round(v * Math.pow(10.0, decimals.toDouble())) / Math.pow(10.0, decimals.toDouble())).toFloat()

@Composable
private fun SwitchLine(title: String, sub: String?, value: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clickable { onChange(!value) }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (sub != null) Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(12.dp))
        Switch(value, onChange)
    }
}

@Composable
private fun SliderLine(label: String, value: Float, min: Float, max: Float, decimals: Int, onChange: (Float) -> Unit) {
    Column {
        Row(Modifier.fillMaxWidth()) {
            Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, maxLines = 2)
            Text(if (decimals == 0) value.roundToInt().toString() else String.format(java.util.Locale.getDefault(), "%.${decimals}f", value),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
        }
        Slider(value.coerceIn(min, max), onChange, valueRange = min..max)
    }
}

@Composable
private fun NumberLine(label: String, value: Float, decimals: Int, onChange: (Float) -> Unit) {
    var text by remember(value) { mutableStateOf(if (decimals == 0) value.roundToInt().toString() else value.toString()) }
    OutlinedTextField(text, { t -> text = t; t.replace(',', '.').toFloatOrNull()?.let(onChange) }, label = { Text(label) }, singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = if (decimals == 0) KeyboardType.Number else KeyboardType.Decimal), modifier = Modifier.fillMaxWidth())
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ChoiceField(label: String, choices: List<Pair<String, String>>, value: String, onChange: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(open, { open = it }) {
        OutlinedTextField(
            choices.firstOrNull { it.first == value }?.second ?: value, {}, readOnly = true, singleLine = true,
            label = { Text(label) }, trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(open) },
            modifier = Modifier.menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable).fillMaxWidth(),
        )
        ExposedDropdownMenu(open, { open = false }) {
            for ((k, t) in choices) DropdownMenuItem({ Text(t) }, { open = false; if (k != value) onChange(k) })
        }
    }
}

// ---------------------------------------------------------------- Stapel

@Composable
private fun BatchActionDialog(vm: EditorViewModel, sets: List<ActionSet>, initial: PgAction?, onDismiss: () -> Unit) {
    val all = sets.flatMap { st -> st.actions.map { st.name to it } }
    var actionIdx by remember { mutableStateOf(all.indexOfFirst { it.second == initial }.coerceAtLeast(0)) }
    var files by remember { mutableStateOf<List<Uri>>(emptyList()) }
    var tree by remember { mutableStateOf(vm.actionsFolder) }
    val a = all.getOrNull(actionIdx)?.second
    val exportsItself = a?.nodes?.any { it.step.enabled && it.step.command == ActionCommands.EXPORT } == true
    var saveResult by remember(actionIdx) { mutableStateOf(!exportsItself) }
    var format by remember { mutableStateOf(ExportFormat.JPEG) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { files = (files + it).distinct() }
    val pickTree = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { it?.let { t -> vm.setActionsFolder(t); tree = t } }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr("Stapelverarbeitung")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (all.isEmpty()) Text(tr("Noch keine Aktionen.")) else ChoiceField(tr("Aktion"), all.mapIndexed { i, (st, x) -> i.toString() to "$st › ${x.name}" }, actionIdx.toString()) { actionIdx = it.toInt() }
                Text(if (exportsItself) tr("Die Aktion exportiert selbst ({0} Export-Knoten)", a?.nodes?.count { it.step.enabled && it.step.command == ActionCommands.EXPORT } ?: 0) else tr("Die Aktion exportiert nichts"),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(when (files.size) { 0 -> tr("Noch keine Bilder."); 1 -> tr("1 Bild"); else -> tr("{0} Bilder", files.size) }, Modifier.weight(1f))
                    TextButton(onClick = { pick.launch(arrayOf("image/*", "application/octet-stream")) }) { Text(tr("Hinzufügen …")) }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(tree?.lastPathSegment?.substringAfterLast(':') ?: tr("Zielordner nicht gewählt"), Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    TextButton(onClick = { pickTree.launch(null) }) { Text(tr("Zielordner …")) }
                }
                SwitchLine(tr("Ergebnis zusätzlich sichern"), tr("Das Bild am Ende der Aktion als Datei in den Zielordner"), saveResult) { saveResult = it }
                if (saveResult) ChoiceField(tr("Format"), listOf(ExportFormat.JPEG, ExportFormat.PNG, ExportFormat.WEBP).map { it.name to it.label }, format.name) { format = ExportFormat.valueOf(it) }
            }
        },
        confirmButton = {
            TextButton(enabled = a != null && files.isNotEmpty() && tree != null, onClick = {
                vm.batchAction(a!!, files, tree!!, if (saveResult) format else null); onDismiss()
            }) { Text(tr("Ausführen")) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Abbrechen")) } },
    )
}

/** Hinweis über dem Bild während einer Aufnahme: Schritte zählen, antippen beendet. */
@Composable
fun RecordingChip(vm: EditorViewModel, modifier: Modifier = Modifier) {
    val rec by vm.recording.collectAsState()
    val n = rec ?: return
    Surface(onClick = { vm.stopRecording() }, shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.errorContainer, modifier = modifier) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(10.dp).background(Color(0xFFE5484D), CircleShape))
            Spacer(Modifier.width(8.dp))
            Text(if (n == 1) tr("Aufnahme · 1 Schritt") else tr("Aufnahme · {0} Schritte", n), color = MaterialTheme.colorScheme.onErrorContainer, style = MaterialTheme.typography.labelLarge)
            Spacer(Modifier.width(8.dp))
            Icon(Icons.Filled.Stop, tr("Aufnahme beenden"), tint = MaterialTheme.colorScheme.onErrorContainer, modifier = Modifier.size(18.dp))
        }
    }
}
