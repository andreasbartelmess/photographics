package de.photographics.app.ui

import de.photographics.core.export.ExportFormat
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.Spacer
import de.photographics.core.tr
import android.app.Activity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.compose.material.icons.filled.AccountTree
import androidx.compose.material.icons.filled.Colorize
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.FormatColorFill
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Print
import androidx.compose.material.icons.filled.Transform
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.platform.LocalContext
import de.photographics.app.ai.AiPurpose
import de.photographics.core.adjust.AdjParam
import de.photographics.core.adjust.AdjustmentType
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.SaveAs
import androidx.compose.ui.draw.rotate
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.GridOn
import androidx.compose.material.icons.filled.HorizontalRule
import androidx.compose.material.icons.filled.BlurOn
import androidx.compose.material.icons.filled.FlipToBack
import androidx.compose.material.icons.filled.Straighten
import androidx.compose.material.icons.filled.Pets
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.Crop
import androidx.compose.material.icons.filled.Deselect
import androidx.compose.material.icons.filled.Draw
import androidx.compose.material.icons.filled.Flip
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Gradient
import androidx.compose.material.icons.filled.CheckBoxOutlineBlank
import androidx.compose.material.icons.filled.CheckBox
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Style
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Photo
import androidx.compose.material.icons.filled.PhotoSizeSelectLarge
import androidx.compose.material.icons.filled.Rotate90DegreesCcw
import androidx.compose.material.icons.filled.Rotate90DegreesCw
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Face
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.Contrast
import androidx.compose.material.icons.filled.HighQuality
import androidx.compose.material.icons.filled.ColorLens
import androidx.compose.material.icons.filled.OpenInFull
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import de.photographics.app.SliderPlacement
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberDrawerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.photographics.app.BarPosition
import de.photographics.app.EditorViewModel
import de.photographics.app.Side
import de.photographics.app.ImageIO
import de.photographics.app.withExport
import de.photographics.app.Tool
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

internal val OPEN_TYPES = arrayOf(
    "image/*", "image/vnd.adobe.photoshop", "application/x-photoshop", "application/photoshop", "application/psd", "image/x-xcf", "application/octet-stream",
)

private enum class DialogKind { ACTIONS, UNSAVED, FILL, EXPORT, NEW, IMAGE_SIZE, CANVAS_SIZE, COLOR, TEXT_COLOR, FEATHER, MODIFY_SELECTION, COLOR_RANGE, SHORTCUTS, AI_MODELS, SETTINGS, RETOUCH, PRINT, ASSIGN_PROFILE, CONVERT_PROFILE, TIFF_OPTIONS, BG_COLOR, BRUSH, SWATCHES, CROP_SIZE, ROTATE, NEW_GUIDE, GUIDE_LAYOUT }

/** Ab dieser Breite wird das Ebenen-Panel fest angedockt (Tablet quer, große Tablets hoch). */
private val DOCK_WIDTH = 840.dp

/** Filter-Spezifikation für eine direkt angewendete Korrektur. */
private fun directAdjustmentSpec(t: AdjustmentType): FilterSpec = de.photographics.core.filters.FilterCatalog.adjustment(t)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditorScreen(vm: EditorViewModel, adjustSettings: (de.photographics.app.AppSettings) -> de.photographics.app.AppSettings = { it }) {
    val state by vm.state.collectAsStateWithLifecycle()
    val storedSettings by vm.settings.collectAsStateWithLifecycle()
    val settings = adjustSettings(storedSettings)
    var settingsTab by remember { mutableStateOf(SettingsTab.GENERAL) }
    val aiStatus by vm.ai.status.collectAsStateWithLifecycle()
    var layersOverlay by remember { mutableStateOf(false) }
    var phoneLayout by remember { mutableStateOf(false) }
    var layersDocked by remember { mutableStateOf(true) }
    var fullscreen by remember { mutableStateOf(false) }
    var spacePressed by remember { mutableStateOf(false) }
    var keyMods by remember { mutableStateOf(KeyModifiers()) }
    var dialog by remember { mutableStateOf<DialogKind?>(null) }
    var activeSpec by remember { mutableStateOf<FilterSpec?>(null) }
    /** Werte beim Öffnen (Smartfilter nachregeln), sonst null = Grundeinstellung. */
    var activeValues by remember { mutableStateOf<FloatArray?>(null) }
    LaunchedEffect(state.smartFilterOpen) {
        state.smartFilterOpen?.let { (spec, values) -> activeValues = values; activeSpec = spec; vm.smartFilterOpened() }
    }
    var adjustSheet by remember { mutableStateOf(false) }
    var galleryOpen by remember { mutableStateOf(false) }
    var menuPage by remember { mutableStateOf(MenuPage.ROOT) }
    var galleryInitial by remember { mutableStateOf<List<de.photographics.core.filters.GalleryEffect>?>(null) }
    LaunchedEffect(state.galleryEditOpen) {
        state.galleryEditOpen?.let { galleryInitial = it; galleryOpen = true; vm.galleryEditOpened() }
    }
    var adjustAsLayer by remember { mutableStateOf(true) }
    var overflow by remember { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }
    val viewport = remember { ViewportState() }
    // Ansicht (Zoom, Ausschnitt) je Reiter merken
    val tabViews = remember { HashMap<Int, ViewportState.Snapshot>() }
    var shownTab by remember { mutableIntStateOf(state.activeTabId) }
    if (state.activeTabId != shownTab) {
        tabViews[shownTab] = viewport.snapshot()
        val back = tabViews.remove(state.activeTabId)
        if (back != null) viewport.restore(back) else viewport.forget()
        tabViews.keys.retainAll(state.tabs.map { it.id }.toSet())
        shownTab = state.activeTabId
    }
    val focus = remember { FocusRequester() }
    val drawer = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val lastTools = remember { mutableStateMapOf<ToolGroup, Tool>() }
    LaunchedEffect(state.tool) { lastTools[state.tool.group] = state.tool }

    val openLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(vm::open) }
    val galleryLauncher = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { it?.let(vm::open) }
    val placeLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(vm::placeAsLayer) }
    // Nach „Speichern unter“ ausführen (z. B. die Aktion, wegen der nach ungespeicherten Änderungen gefragt wurde)
    var afterSave by remember { mutableStateOf<(() -> Unit)?>(null) }
    val saveLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/vnd.adobe.photoshop")) { uri ->
        val then = afterSave; afterSave = null
        uri?.let { vm.savePsd(it, then) }
    }
    // Ungespeicherte Änderungen: vor dem Ersetzen des Dokuments nachfragen
    var pendingReplace by remember { mutableStateOf<(() -> Unit)?>(null) }
    fun guarded(action: () -> Unit) {
        if (state.unsaved && state.hasDocument) { pendingReplace = action; dialog = DialogKind.UNSAVED } else action()
    }
    /** Reiter schließen; ungespeichert → erst zu ihm wechseln und nachfragen (Speichern gilt dem angezeigten Dokument). */
    fun requestCloseTab(id: Int) {
        val t = state.tabs.firstOrNull { it.id == id }
        val unsaved = if (id == state.activeTabId) state.unsaved else t?.unsaved == true
        if (!unsaved) { vm.closeTab(id); return }
        if (id != state.activeTabId) {
            if (state.transform != null || state.textEdit != null || state.adjustEdit != null || state.cropRect != null || state.filterActive != null) {
                scope.launch { snackbar.showSnackbar(tr("Erst die laufende Bearbeitung abschließen oder abbrechen.")) }
                return
            }
            vm.switchTab(id)
        }
        pendingReplace = { vm.closeTab(id) }; dialog = DialogKind.UNSAVED
    }
    val tiffLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/tiff")) { it?.let(vm::saveTiff) }
    val xcfLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/x-xcf")) { it?.let(vm::saveXcf) }
    val paletteImportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(vm::importPalette) }
    var paletteExportExt by remember { mutableStateOf("aco") }
    val paletteExportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        uri?.let { vm.exportPalette(it, paletteExportExt) }
    }
    val pngLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/png")) { uri -> uri?.let { vm.export(it) } }
    val jpgLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/jpeg")) { uri -> uri?.let { vm.export(it) } }
    val webpLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/webp")) { uri -> uri?.let { vm.export(it) } }
    // Mehrere Dokumente: Zielordner wählen
    var exportIds by remember { mutableStateOf<List<Int>>(emptyList()) }
    val exportDirLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { tree ->
        val spec = vm.pendingExport
        if (tree != null && spec != null && exportIds.isNotEmpty()) vm.exportTabs(tree, exportIds, spec)
    }
    val baseName = state.fileName.substringBeforeLast('.')
    val psdExt = if (state.preferPsb) "psb" else "psd"
    val lutLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(vm::importLut) }
    val iccLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(vm::importIcc) }
    val lutExportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        uri?.let(vm::exportLut)
    }

    LaunchedEffect(state.message) {
        state.message?.let { snackbar.showSnackbar(it); vm.clearMessage() }
    }
    LaunchedEffect(state.requestAiModels) {
        if (state.requestAiModels != null) dialog = DialogKind.AI_MODELS
    }
    // Tastaturfokus zurückholen, sobald kein Dialog mehr offen ist
    LaunchedEffect(dialog, activeSpec, adjustSheet, drawer.isOpen, state.showStart, state.textEdit) {
        if (dialog == null && !adjustSheet && !drawer.isOpen && state.textEdit == null) runCatching { focus.requestFocus() }
    }

    // Vollbild: Status- und Navigationsleiste ausblenden
    val view = LocalView.current
    LaunchedEffect(fullscreen) {
        val window = (view.context as? Activity)?.window ?: return@LaunchedEffect
        val ctrl = WindowCompat.getInsetsController(window, view)
        ctrl.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (fullscreen) ctrl.hide(WindowInsetsCompat.Type.systemBars()) else ctrl.show(WindowInsetsCompat.Type.systemBars())
    }

    fun runFilter(spec: FilterSpec) {
        vm.startFilter(spec.label)
        activeValues = null
        if (spec.params.isEmpty()) {
            vm.previewFilterSpec(spec, FloatArray(0))
            vm.applyFilter(spec.label)
        } else {
            activeSpec = spec
        }
    }

    fun runAdjustment(t: AdjustmentType) {
        // Die Farbtabelle braucht die LUT-Auswahl im Panel → immer als Einstellungsebene
        if (adjustAsLayer || t == AdjustmentType.COLOR_LOOKUP) vm.addAdjustmentLayer(t) else runFilter(directAdjustmentSpec(t))
    }

    fun print() { dialog = DialogKind.PRINT }

    /** Seiten berechnen und an den Android-Druckdienst übergeben (Druckerwahl, Kopien, Papierfach dort). */
    fun startPrint(o: de.photographics.core.print.PrintOptions) {
        vm.updateSettings { it.copy(print = o) }
        vm.renderPrintImages(o) { images ->
            if (images.isEmpty()) return@renderPrintImages
            val name = if (o.contactSheet && images.size > 1) tr("photographics – Kontaktabzug") else tr("photographics – {0}", baseName)
            val pm = context.getSystemService(android.content.Context.PRINT_SERVICE) as android.print.PrintManager
            pm.print(name, de.photographics.app.PhotoPrintAdapter(context, name, o, images), de.photographics.app.PhotoPrintAdapter.attributes(o, images.first().first))
        }
    }

    fun onKey(e: KeyEvent): Boolean {
        // Modifikatoren für Maus/Stift (Alt-Klick = Stempelquelle, Shift = proportional)
        keyMods = KeyModifiers(e.isShiftPressed, e.isAltPressed, e.isCtrlPressed || e.isMetaPressed)
        if (state.textEdit != null) return false // Texteingabe nicht abfangen
        if (e.key == Key.Spacebar) {
            spacePressed = e.type == KeyEventType.KeyDown
            return true
        }
        if (e.type != KeyEventType.KeyDown) return false
        val ctrl = e.isCtrlPressed || e.isMetaPressed
        val shift = e.isShiftPressed
        val alt = e.isAltPressed
        // Photoshop: Alt+F9 = Aktionen
        if (alt && !ctrl && e.key == Key.F9) { dialog = DialogKind.ACTIONS; return true }
        if (ctrl) {
            when (e.key) {
                Key.Z -> if (shift) vm.redo() else vm.undo()
                // Photoshop: Ebene eine Stufe / ganz nach oben bzw. unten
                Key.RightBracket -> state.activeLayerId?.let { if (shift) vm.moveLayerToEdge(front = true) else vm.moveLayer(it, up = true) }
                Key.LeftBracket -> state.activeLayerId?.let { if (shift) vm.moveLayerToEdge(front = false) else vm.moveLayer(it, up = false) }
                Key.Y -> if (shift) vm.toggleGamutWarning() else vm.toggleProof()
                Key.S -> if (shift || !vm.save()) saveLauncher.launch("$baseName.$psdExt")
                Key.O -> openLauncher.launch(OPEN_TYPES)
                Key.N -> if (shift) vm.addLayer() else dialog = DialogKind.NEW
                Key.A -> vm.selectAll()
                Key.D -> vm.deselect()
                Key.Backspace, Key.Delete -> vm.fillSelected(background = true)
                Key.I -> when { alt -> dialog = DialogKind.IMAGE_SIZE; shift -> vm.invertSelection(); else -> runFilter(directAdjustmentSpec(AdjustmentType.INVERT)) }
                Key.C -> if (alt) dialog = DialogKind.CANVAS_SIZE else vm.copy(merged = shift)
                Key.X -> vm.cut()
                Key.V -> vm.paste(inPlace = shift)
                Key.J -> if (shift) vm.layerViaCut() else vm.layerViaCopy()
                Key.E -> if (shift) dialog = DialogKind.EXPORT else vm.mergeDown()
                // Photoshop: Strg+Alt+Umschalt+W = Exportieren als
                Key.W -> if (alt && shift) dialog = DialogKind.EXPORT else if (!alt && !shift) requestCloseTab(state.activeTabId) else return false
                Key.Tab -> vm.cycleTab(if (shift) -1 else 1)
                Key.G -> if (alt) vm.toggleClippingActive() else vm.groupActive()
                Key.T -> vm.selectTool(Tool.TRANSFORM)
                Key.P -> print()
                Key.R -> vm.updateSettings { it.copy(showRulers = !it.showRulers) }
                Key.Semicolon -> if (shift) vm.updateSettings { it.copy(snap = !it.snap) } else vm.updateSettings { it.copy(showGuides = !it.showGuides) }
                Key.L -> runAdjustment(AdjustmentType.LEVELS)
                Key.M -> runAdjustment(AdjustmentType.CURVES)
                Key.U -> runAdjustment(AdjustmentType.HUE_SATURATION)
                Key.B -> runAdjustment(AdjustmentType.COLOR_BALANCE)
                Key.Zero -> viewport.fit()
                Key.One -> viewport.zoomTo(1f)
                Key.Equals, Key.Plus, Key.NumPadAdd -> viewport.transform(1.25f)
                Key.Minus, Key.NumPadSubtract -> viewport.transform(0.8f)
                else -> return false
            }
            return true
        }
        // Pfeiltasten: aktive Ebene verschieben (Shift: 10 px)
        val step = if (shift) 10 else 1
        when (e.key) {
            Key.DirectionLeft -> { vm.nudge(-step, 0); return true }
            Key.DirectionRight -> { vm.nudge(step, 0); return true }
            Key.DirectionUp -> { vm.nudge(0, -step); return true }
            Key.DirectionDown -> { vm.nudge(0, step); return true }
            else -> {}
        }
        if (shift && e.key == Key.F5) { dialog = DialogKind.FILL; return true }
        if (e.key == Key.F5) { dialog = DialogKind.BRUSH; return true }
        if (alt && (e.key == Key.Backspace || e.key == Key.Delete)) { vm.fillSelected(background = false); return true }
        when (e.key) {
            Key.X -> { vm.swapColors(); return true }
            Key.D -> { vm.resetColors(); return true }
            else -> {}
        }
        val tool = when (e.key) {
            Key.V -> Tool.MOVE
            Key.M -> Tool.SELECT
            Key.C -> Tool.CROP
            Key.B -> if (shift) Tool.PENCIL else Tool.BRUSH
            Key.E -> when { shift && alt -> Tool.MAGIC_ERASER; shift -> Tool.BG_ERASER; else -> Tool.ERASER }
            Key.S -> Tool.CLONE
            Key.J -> when { shift && alt -> Tool.RED_EYE; shift -> Tool.HEAL; alt -> Tool.PATCH; else -> Tool.SPOT_HEAL }
            Key.K -> Tool.AI_REMOVE
            Key.R -> if (shift) Tool.SHARPEN else Tool.BLUR
            Key.W -> Tool.SMUDGE
            Key.O -> if (shift) Tool.BURN else Tool.DODGE
            Key.I -> Tool.EYEDROPPER
            Key.T -> Tool.TEXT
            Key.G -> if (shift) Tool.BUCKET else Tool.GRADIENT
            Key.U -> Tool.SHAPE
            Key.P -> Tool.PEN
            else -> null
        }
        if (tool != null) { vm.selectTool(tool); return true }
        when (e.key) {
            Key.LeftBracket -> if (alt) vm.selectAdjacentLayer(up = false) else vm.stepBrushSize(up = false)
            Key.RightBracket -> if (alt) vm.selectAdjacentLayer(up = true) else vm.stepBrushSize(up = true)
            Key.Delete, Key.Backspace -> if (state.polyPoints.isNotEmpty()) vm.polyUndo() else vm.clearSelected()
            Key.Tab -> { layersDocked = !layersDocked; layersOverlay = !layersOverlay }
            Key.F -> fullscreen = !fullscreen
            Key.Enter, Key.NumPadEnter -> when {
                state.transform != null -> vm.applyTransform()
                state.tool == Tool.CROP -> vm.applyCrop()
                state.polyPoints.isNotEmpty() -> vm.polyClose()
                state.penAnchors.isNotEmpty() -> vm.penFinish(false)
                else -> return false
            }
            Key.Escape -> when {
                activeSpec != null -> { vm.cancelFilter(); activeSpec = null }
                state.polyPoints.isNotEmpty() -> vm.polyCancel()
                state.penAnchors.isNotEmpty() -> vm.penFinish(false)
                state.transform != null -> vm.cancelTransform()
                state.adjustEdit != null -> vm.closeAdjustment()
                state.fillEdit != null -> vm.closeFill(false)
                state.tool == Tool.CROP -> vm.cancelCrop()
                else -> vm.deselect()
            }
            else -> {
                // Ziffern setzen die Deckkraft wie in Photoshop (1 = 10 %, 0 = 100 %)
                val digit = when (e.key) {
                    Key.One -> 1; Key.Two -> 2; Key.Three -> 3; Key.Four -> 4; Key.Five -> 5
                    Key.Six -> 6; Key.Seven -> 7; Key.Eight -> 8; Key.Nine -> 9; Key.Zero -> 10
                    else -> return false
                }
                vm.setBrushOpacity(digit / 10f)
            }
        }
        return true
    }

    // Zurück-Taste schließt zuerst offene Panels, statt die App zu beenden
    BackHandler(enabled = activeSpec != null) { vm.cancelFilter(); activeSpec = null }
    BackHandler(enabled = activeSpec == null && state.textEdit != null) { vm.commitTextEdit() }
    BackHandler(enabled = activeSpec == null && state.adjustEdit != null) { vm.closeAdjustment() }
    BackHandler(enabled = activeSpec == null && state.fillEdit != null) { vm.closeFill(false) }
    BackHandler(enabled = activeSpec == null && state.transform != null) { vm.cancelTransform() }
    // Auf dem Handy sind die Ebenen ein Bottom Sheet, das Zurück selbst behandelt (sonst doppelt → Startbildschirm)
    BackHandler(enabled = activeSpec == null && layersOverlay && !phoneLayout) { layersOverlay = false }
    BackHandler(enabled = activeSpec == null && !layersOverlay && fullscreen) { fullscreen = false }
    // „Inhalt bearbeiten“: Zurück schließt den Inhalt (bei Änderungen mit Rückfrage)
    var askCloseContents by remember { mutableStateOf(false) }
    fun closeContents() { if (state.contentsUnsaved) askCloseContents = true else vm.closeSmartContents(apply = false) }
    BackHandler(enabled = !state.showStart && activeSpec == null && state.textEdit == null && state.adjustEdit == null && state.fillEdit == null &&
        state.transform == null && !layersOverlay && !fullscreen) { if (state.editingContentsOf != null) closeContents() else vm.showStartScreen(true) }
    // Offenes Menü (Navigationsleiste) zuerst schließen; zuletzt registriert = hat Vorrang
    BackHandler(enabled = drawer.isOpen || drawer.targetValue == DrawerValue.Open) { scope.launch { drawer.close() } }
    if (askCloseContents) AlertDialog(
        onDismissRequest = { askCloseContents = false },
        title = { Text(tr("Inhalt übernehmen?")) },
        text = { Text(tr("Die Änderungen an „{0}“ in das Smartobjekt übernehmen?", state.fileName)) },
        confirmButton = { TextButton(onClick = { askCloseContents = false; vm.closeSmartContents(apply = true) }) { Text(tr("Übernehmen")) } },
        dismissButton = {
            Row {
                TextButton(onClick = { askCloseContents = false }) { Text(tr("Abbrechen")) }
                TextButton(onClick = { askCloseContents = false; vm.closeSmartContents(apply = false) }, colors = androidx.compose.material3.ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) { Text(tr("Verwerfen")) }
            }
        },
    )

    fun closeDrawerThen(action: () -> Unit) {
        scope.launch { drawer.close() }
        action()
    }

    // Automatische Sicherung vom letzten Mal (App beendet, ohne zu speichern): entscheiden lassen
    if (state.recoveries.isNotEmpty()) {
        val list = state.recoveries
        val fmt = java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT)
        AlertDialog(
            onDismissRequest = {},
            icon = { Icon(Icons.Filled.Restore, null) },
            title = { Text(tr("Ungespeicherte Arbeit wiederherstellen?")) },
            text = {
                if (list.size == 1) list[0].let { r ->
                    Text(tr("„{0}“ ({1} × {2} px) wurde am {3} automatisch gesichert, aber nicht gespeichert.", r.name, r.width, r.height, fmt.format(java.util.Date(r.time))))
                } else Column(verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
                    Text(tr("photographics wurde beendet, ohne zu speichern. Automatisch gesichert:"))
                    for (r in list) Text("• " + tr("„{0}“ ({1} × {2} px), gesichert am {3}", r.name, r.width, r.height, fmt.format(java.util.Date(r.time))),
                        style = MaterialTheme.typography.bodyMedium)
                }
            },
            confirmButton = { Button(onClick = { vm.restoreRecovery() }) { Text(tr("Wiederherstellen")) } },
            dismissButton = { TextButton(onClick = { vm.discardRecovery() }, colors = androidx.compose.material3.ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) { Text(tr("Verwerfen")) } },
        )
    }

    if (state.showStart) {
        StartScreen(
            recent = state.recent,
            hasDocument = state.hasDocument && state.fileName != tr("Unbenannt") || state.canUndo || state.tabs.size > 1,
            loadThumb = vm::loadRecentThumb,
            onNew = { w, h, dpi -> vm.newDocument(w, h, transparent = false, dpi = dpi) },
            onCustomNew = { dialog = DialogKind.NEW },
            onOpen = { openLauncher.launch(OPEN_TYPES) },
            onGallery = { galleryLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
            onOpenRecent = { vm.open(it.uri) },
            onRemoveRecent = { vm.removeRecent(it.uri) },
            onContinue = { vm.showStartScreen(false) },
        )
    } else BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .onPreviewKeyEvent(::onKey)
            .focusRequester(focus)
            .focusable(),
    ) {
        val screenWidth = maxWidth
        // Andocken nur, wenn neben der Breite auch die Höhe reicht (Tablet, nicht Handy quer)
        val wide = screenWidth >= DOCK_WIDTH && maxHeight >= 520.dp
        val compact = screenWidth < 600.dp
        // Smartphone hochkant: Werkzeuge unten statt Leiste an der Seite, Ebenen als Bottom Sheet
        val phone = compact && maxHeight > maxWidth
        // Handy quer: wenig Höhe → Werkzeugleiste nur mit Symbolen, damit alle Gruppen sichtbar bleiben
        val lowHeight = maxHeight < 480.dp
        SideEffect { phoneLayout = phone }
        val showDocked = wide && layersDocked && !fullscreen
        val layersVisible = if (wide) layersDocked else layersOverlay

        ModalNavigationDrawer(
            drawerState = drawer,
            gesturesEnabled = drawer.isOpen,
            drawerContent = {
                ModalDrawerSheet {
                    Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 12.dp)) {
                        Row(Modifier.padding(16.dp, 20.dp, 16.dp, 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            AppLogo(40.dp)
                            Wordmark(MaterialTheme.typography.titleLarge, Modifier.padding(start = 14.dp))
                        }
                        Text(
                            tr("{0} · {1} × {2} px", state.fileName, state.docWidth, state.docHeight),
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                        )
                        HorizontalDivider(Modifier.padding(vertical = 12.dp))
                        DrawerItem(Icons.Filled.Home, tr("Startbildschirm")) { closeDrawerThen { vm.showStartScreen(true) } }
                        DrawerItem(Icons.Filled.Add, tr("Neues Dokument"), tr("Strg+N")) { closeDrawerThen { dialog = DialogKind.NEW } }
                        DrawerItem(Icons.Filled.FolderOpen, tr("Öffnen"), tr("Strg+O")) { closeDrawerThen { openLauncher.launch(OPEN_TYPES) } }
                        DrawerItem(Icons.Filled.AddPhotoAlternate, tr("Platzieren …")) { closeDrawerThen { placeLauncher.launch(OPEN_TYPES) } }
                        DrawerItem(Icons.Filled.Close, tr("Dokument schließen"), tr("Strg+W")) { closeDrawerThen { requestCloseTab(state.activeTabId) } }
                        HorizontalDivider(Modifier.padding(vertical = 12.dp))
                        Text(tr("Speichern & Ausgeben"), style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(16.dp, 0.dp, 16.dp, 8.dp))
                        if (state.saveTarget != null) DrawerItem(Icons.Filled.Save, tr("Speichern"), tr("Strg+S")) { closeDrawerThen { vm.save() } }
                        DrawerItem(Icons.Filled.SaveAs, tr("Als PSD speichern …"), if (state.saveTarget != null) tr("Strg+Umschalt+S") else tr("Strg+S")) { closeDrawerThen { saveLauncher.launch("$baseName.$psdExt") } }
                        DrawerItem(Icons.Filled.Layers, tr("Als TIFF speichern …")) { closeDrawerThen { dialog = DialogKind.TIFF_OPTIONS } }
                        DrawerItem(Icons.Filled.Pets, tr("Als GIMP-Datei speichern (.xcf)")) { closeDrawerThen { xcfLauncher.launch("$baseName.xcf") } }
                        DrawerItem(Icons.Filled.Photo, tr("Exportieren als …"), tr("Strg+Umschalt+E")) { closeDrawerThen { dialog = DialogKind.EXPORT } }
                        DrawerItem(Icons.Filled.Gradient, tr("Farbtabelle exportieren (.cube)")) { closeDrawerThen { lutExportLauncher.launch("$baseName.cube") } }
                        DrawerItem(Icons.Filled.Print, tr("Drucken"), tr("Strg+P")) { closeDrawerThen { print() } }
                        DrawerItem(Icons.Filled.AccountTree, tr("Aktionen"), tr("Alt+F9")) { closeDrawerThen { dialog = DialogKind.ACTIONS } }
                        HorizontalDivider(Modifier.padding(vertical = 12.dp))
                        DrawerItem(Icons.Filled.AutoAwesome, tr("KI-Modelle")) { closeDrawerThen { dialog = DialogKind.AI_MODELS } }
                        DrawerItem(Icons.Filled.Keyboard, tr("Gesten & Tastaturkürzel")) { closeDrawerThen { dialog = DialogKind.SHORTCUTS } }
                        DrawerItem(Icons.Filled.School, tr("Einführung")) { closeDrawerThen { vm.updateSettings { it.copy(introSeen = false) } } }
                        DrawerItem(Icons.Filled.Settings, tr("Einstellungen")) { closeDrawerThen { settingsTab = SettingsTab.GENERAL; dialog = DialogKind.SETTINGS } }
                    }
                }
            },
        ) {
            Scaffold(
                topBar = {
                    if (!fullscreen) TopAppBar(
                        navigationIcon = {
                            if (state.editingContentsOf != null) IconButton(onClick = { closeContents() }) { Icon(Icons.Filled.Close, tr("Inhalt schließen")) }
                            else IconButton(onClick = { scope.launch { drawer.open() } }) { Icon(Icons.Filled.Menu, tr("Menü")) }
                        },
                        // Handy quer: flachere Titelleiste, Reiter als Liste im Titel
                        expandedHeight = if (lowHeight) 52.dp else TopAppBarDefaults.TopAppBarExpandedHeight,
                        title = {
                            if (lowHeight && state.tabs.size > 1 && state.editingContentsOf == null) {
                                DocTabTitle(state, onSelect = vm::switchTab, onClose = { requestCloseTab(it) }, onNew = { vm.showStartScreen(true) })
                            } else Column {
                                // Punkt = ungespeicherte Änderungen
                                Text((if (state.unsaved) "• " else "") + state.fileName, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                state.editingContentsOf?.let { parent ->
                                    Text(tr("Inhalt eines Smartobjekts in „{0}“", parent), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary, maxLines = 1)
                                }
                                if (!compact && !lowHeight && state.editingContentsOf == null) Text(
                                    tr("{0} × {1} px", state.docWidth, state.docHeight) +
                                        " · ${state.docProfileName}" + (if (state.bitDepth == 16) tr(" · 16 Bit") else "") +
                                        (if (state.proofOn) tr(" · Proof: {0}", state.proofLabel) else "") +
                                        (if (state.gamutWarning) tr(" · Farbumfang-Warnung") else ""),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        },
                        actions = {
                            if (state.editingContentsOf != null) TextButton(onClick = { vm.applySmartContents() }, enabled = state.contentsUnsaved) { Text(tr("Übernehmen")) }
                            IconButton(onClick = vm::undo, enabled = state.canUndo) { Icon(Icons.AutoMirrored.Filled.Undo, tr("Rückgängig")) }
                            IconButton(onClick = vm::redo, enabled = state.canRedo) { Icon(Icons.AutoMirrored.Filled.Redo, tr("Wiederholen")) }
                            if (!compact) IconToggleButton(checked = state.stylusOnly, onCheckedChange = { vm.setStylusOnly(it) }) {
                                Icon(if (state.stylusOnly) Icons.Filled.Draw else Icons.Filled.TouchApp, if (state.stylusOnly) tr("Nur Stift malt") else tr("Finger malen"))
                            }
                            IconButton(onClick = { adjustSheet = true }) { Icon(Icons.Filled.Tune, tr("Korrekturen & Filter")) }
                            IconToggleButton(
                                checked = layersVisible,
                                onCheckedChange = { if (wide) layersDocked = it else layersOverlay = it },
                            ) { Icon(Icons.Filled.Layers, tr("Ebenen")) }
                            Box {
                                IconButton(onClick = { overflow = true }) { Icon(Icons.Filled.MoreVert, tr("Weitere Optionen")) }
                                // Erste Ebene: Kategorien wie eine Menüleiste; ein Eintrag öffnet seine Befehle (Zurück-Zeile oben)
                                DropdownMenu(expanded = overflow, onDismissRequest = { overflow = false; menuPage = MenuPage.ROOT }, modifier = Modifier.widthIn(min = 260.dp)) {
                                    fun go(action: () -> Unit) { overflow = false; menuPage = MenuPage.ROOT; action() }
                                    when (menuPage) {
                                        MenuPage.ROOT -> {
                                            SubmenuItem(tr("Bild"), Icons.Filled.Image) { menuPage = MenuPage.IMAGE }
                                            SubmenuItem(tr("Bearbeiten"), Icons.Filled.Edit) { menuPage = MenuPage.EDIT }
                                            SubmenuItem(tr("Auswahl"), Icons.Filled.SelectAll) { menuPage = MenuPage.SELECT }
                                            SubmenuItem(tr("Ansicht"), Icons.Filled.Visibility) { menuPage = MenuPage.VIEW }
                                            HorizontalDivider(Modifier.padding(vertical = 4.dp))
                                            Item(tr("Drucken …"), tr("Strg+P"), Icons.Filled.Print) { go { print() } }
                                            Item(tr("Aktionen …"), tr("Alt+F9"), Icons.Filled.AccountTree) { go { dialog = DialogKind.ACTIONS } }
                                        }
                                        MenuPage.IMAGE -> {
                                            MenuBack(tr("Bild")) { menuPage = MenuPage.ROOT }
                                        Item(tr("Bildgröße …"), tr("Strg+Alt+I"), Icons.Filled.PhotoSizeSelectLarge) { go { dialog = DialogKind.IMAGE_SIZE } }
                                        Item(tr("Arbeitsfläche …"), tr("Strg+Alt+C"), Icons.Filled.AspectRatio) { go { dialog = DialogKind.CANVAS_SIZE } }
                                            HorizontalDivider(Modifier.padding(vertical = 4.dp))
                                        // RGB-Profile passen nicht zu Graustufen-Dokumenten (erst Modus › RGB-Farbe)
                                        if (!state.grayscale) {
                                            Item(tr("Profil zuweisen …"), icon = Icons.Filled.Style) { go { dialog = DialogKind.ASSIGN_PROFILE } }
                                            Item(tr("In Profil umwandeln …"), icon = Icons.Filled.Palette) { go { dialog = DialogKind.CONVERT_PROFILE } }
                                        }
                                        Item(if (state.grayscale) tr("Modus: RGB-Farbe") else tr("Modus: Graustufen"), icon = Icons.Filled.Contrast) { go { vm.setGrayscale(!state.grayscale) } }
                                        Item(if (state.bitDepth == 16) tr("Modus: 8 Bit/Kanal") else tr("Modus: 16 Bit/Kanal"), icon = Icons.Filled.HighQuality) { go { vm.setBitDepth(if (state.bitDepth == 16) 8 else 16) } }
                                        Item(tr("Farbeinstellungen …"), icon = Icons.Filled.ColorLens) { go { settingsTab = SettingsTab.COLOR; dialog = DialogKind.SETTINGS } }
                                            HorizontalDivider(Modifier.padding(vertical = 4.dp))
                                        Item(tr("Freistellen"), "C", Icons.Filled.Crop) { go { vm.selectTool(Tool.CROP) } }
                                        Item(tr("Nach rechts drehen"), icon = Icons.Filled.Rotate90DegreesCw) { go { vm.rotate(true) } }
                                        Item(tr("Nach links drehen"), icon = Icons.Filled.Rotate90DegreesCcw) { go { vm.rotate(false) } }
                                        Item(tr("Horizontal spiegeln"), icon = Icons.Filled.Flip) { go { vm.flip(true) } }
                                        Item(tr("Vertikal spiegeln"), icon = Icons.Filled.Flip, iconRotation = 90f) { go { vm.flip(false) } }
                                        Item(tr("Drehen um Winkel …"), icon = Icons.Filled.Straighten) { go { dialog = DialogKind.ROTATE } }
                                            HorizontalDivider(Modifier.padding(vertical = 4.dp))
                                        Item(tr("Auf Hintergrund reduzieren"), icon = Icons.Filled.Layers) { go { vm.flatten() } }
                                        }
                                        MenuPage.EDIT -> {
                                            MenuBack(tr("Bearbeiten")) { menuPage = MenuPage.ROOT }
                                        Item(tr("Frei transformieren"), tr("Strg+T"), Icons.Filled.Transform) { go { vm.selectTool(Tool.TRANSFORM) } }
                                            HorizontalDivider(Modifier.padding(vertical = 4.dp))
                                        Item(tr("Fläche füllen …"), tr("Umschalt+F5"), Icons.Filled.FormatColorFill) { go { dialog = DialogKind.FILL } }
                                        Item(tr("Inhaltsbasiert füllen"), icon = Icons.Filled.AutoFixHigh) { go { vm.contentAwareFill() } }
                                        Item(tr("KI-Füllen (Auswahl entfernen)"), icon = Icons.Filled.AutoAwesome) { go { vm.aiFillSelection() } }
                                        Item(tr("Retusche-Ebenen …"), icon = Icons.Filled.Face) { go { dialog = DialogKind.RETOUCH } }
                                        }
                                        MenuPage.SELECT -> {
                                            MenuBack(tr("Auswahl")) { menuPage = MenuPage.ROOT }
                                        Item(tr("Alles auswählen"), tr("Strg+A"), Icons.Filled.SelectAll) { go { vm.selectAll() } }
                                        Item(tr("Auswahl aufheben"), tr("Strg+D"), Icons.Filled.Deselect) { go { vm.deselect() } }
                                        Item(tr("Auswahl umkehren"), tr("Strg+Umschalt+I"), Icons.Filled.FlipToBack) { go { vm.invertSelection() } }
                                            HorizontalDivider(Modifier.padding(vertical = 4.dp))
                                        Item(tr("Motiv"), icon = Icons.Filled.Person) { go { vm.selectByModel(de.photographics.core.ai.AiPurpose.SUBJECT) } }
                                        Item(tr("Himmel"), icon = Icons.Filled.Cloud) { go { vm.selectByModel(de.photographics.core.ai.AiPurpose.SKY) } }
                                        Item(tr("Farbbereich …"), icon = Icons.Filled.Colorize) { go { dialog = DialogKind.COLOR_RANGE } }
                                            HorizontalDivider(Modifier.padding(vertical = 4.dp))
                                        Item(tr("Auswahl verändern …"), icon = Icons.Filled.OpenInFull) { go { if (state.hasSelection) dialog = DialogKind.MODIFY_SELECTION else vm.modifySelection(de.photographics.core.selection.SelectionModifyKind.EXPAND, 0, false) } }
                                        Item(tr("Weiche Auswahlkante …"), icon = Icons.Filled.BlurOn) { go { dialog = DialogKind.FEATHER } }
                                        }
                                        MenuPage.VIEW -> {
                                            MenuBack(tr("Ansicht")) { menuPage = MenuPage.ROOT }
                                        CheckItem(tr("Farbproof"), tr("Strg+Y"), state.proofOn) { go { vm.toggleProof() } }
                                        CheckItem(tr("Farbumfang-Warnung"), tr("Strg+Umschalt+Y"), state.gamutWarning) { go { vm.toggleGamutWarning() } }
                                            HorizontalDivider(Modifier.padding(vertical = 4.dp))
                                        CheckItem(tr("Lineale"), tr("Strg+R"), settings.showRulers) { go { vm.updateSettings { it.copy(showRulers = !it.showRulers) } } }
                                        CheckItem(tr("Hilfslinien"), tr("Strg+;"), settings.showGuides) { go { vm.updateSettings { it.copy(showGuides = !it.showGuides) } } }
                                        CheckItem(tr("Ausrichten"), tr("Strg+Umschalt+;"), settings.snap) { go { vm.updateSettings { it.copy(snap = !it.snap) } } }
                                        CheckItem(tr("Intelligente Hilfslinien"), null, settings.smartGuides) { go { vm.updateSettings { it.copy(smartGuides = !it.smartGuides) } } }
                                            HorizontalDivider(Modifier.padding(vertical = 4.dp))
                                        Item(tr("Neue Hilfslinie …"), icon = Icons.Filled.HorizontalRule) { go { dialog = DialogKind.NEW_GUIDE } }
                                        Item(tr("Hilfslinienlayout …"), icon = Icons.Filled.GridOn) { go { dialog = DialogKind.GUIDE_LAYOUT } }
                                        Item(tr("Hilfslinien löschen"), icon = Icons.Filled.Clear) { go { vm.clearGuides() } }
                                            HorizontalDivider(Modifier.padding(vertical = 4.dp))
                                        Item(tr("Proof einrichten …"), icon = Icons.Filled.Palette) { go { settingsTab = SettingsTab.PROOF; dialog = DialogKind.SETTINGS } }
                                        Item(tr("Arbeitsbereich …"), icon = Icons.Filled.Dashboard) { go { settingsTab = SettingsTab.WORKSPACE; dialog = DialogKind.SETTINGS } }
                                            HorizontalDivider(Modifier.padding(vertical = 4.dp))
                                        Item(tr("Vollbild"), "F", Icons.Filled.Fullscreen) { go { fullscreen = true } }
                                        }
                                    }
                                }
                            }
                        },
                        colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                    )
                },
                // Handy: Hinweise über der Werkzeugleiste (in der Bildfläche), sonst unten im Fenster
                snackbarHost = { if (!phone) SnackbarHost(snackbar) },
            ) { padding ->
                val rail: @Composable () -> Unit = {
                    ToolRail(
                        state,
                        lastTool = { g -> lastTools[g] ?: g.tools.first() },
                        onTool = { vm.selectTool(it) },
                        onColorClick = { dialog = DialogKind.COLOR },
                        onBgColorClick = { dialog = DialogKind.BG_COLOR },
                        onSwapColors = vm::swapColors,
                        onResetColors = vm::resetColors,
                        onSwatches = { dialog = DialogKind.SWATCHES },
                        showLabels = settings.toolLabels && !lowHeight,
                        dense = lowHeight,
                    )
                }
                val dockedLayers: @Composable () -> Unit = {
                    if (showDocked) Row {
                        val line: @Composable () -> Unit = { androidx.compose.material3.VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant) }
                        if (settings.layersSide != Side.LEFT) line()
                        LayersPanel(
                            state, vm, width = settings.layersWidth.dp,
                            onAddAdjustment = { adjustAsLayer = true; adjustSheet = true },
                        )
                        if (settings.layersSide == Side.LEFT) line()
                    }
                }
                val layersLeft = settings.layersSide == Side.LEFT
                val canvasBox: @Composable (Modifier) -> Unit = { boxModifier -> Column(boxModifier) {
                    if (state.tabs.size > 1 && !lowHeight) DocTabStrip(state, onSelect = vm::switchTab, onClose = { requestCloseTab(it) }, onNew = { vm.showStartScreen(true) })
                    Box(Modifier.weight(1f).fillMaxWidth()) {
                        CanvasArea(
                            state, vm, viewport, spacePressed, Modifier.fillMaxSize(), keys = keyMods,
                            sliders = if (phone) SliderPlacement.HIDDEN else settings.quickSliders, optionsAtBottom = settings.optionsBar == BarPosition.BOTTOM,
                            showRulers = settings.showRulers, showGuides = settings.showGuides,
                            contextMenu = { close ->
                                fun go(action: () -> Unit) { close(); action() }
                                Item(tr("Rückgängig"), tr("Strg+Z")) { go { vm.undo() } }
                                Item(tr("Wiederholen"), tr("Strg+Umschalt+Z")) { go { vm.redo() } }
                                HorizontalDivider()
                                Item(tr("Ausschneiden"), tr("Strg+X")) { go { vm.cut() } }
                                Item(tr("Kopieren"), tr("Strg+C")) { go { vm.copy() } }
                                Item(tr("Auf eine Ebene reduziert kopieren"), tr("Strg+Umschalt+C")) { go { vm.copy(merged = true) } }
                                if (de.photographics.core.editor.Clipboard.clip != null) {
                                    Item(tr("Einfügen"), tr("Strg+V")) { go { vm.paste() } }
                                    Item(tr("An Originalposition einfügen"), tr("Strg+Umschalt+V")) { go { vm.paste(inPlace = true) } }
                                }
                                HorizontalDivider()
                                if (state.hasSelection) {
                                    Item(tr("Auswahl aufheben"), tr("Strg+D")) { go { vm.deselect() } }
                                    Item(tr("Auswahl umkehren"), tr("Strg+Umschalt+I")) { go { vm.invertSelection() } }
                                    Item(tr("Ebene durch Kopie"), tr("Strg+J")) { go { vm.layerViaCopy() } }
                                    Item(tr("Ebene durch Ausschneiden"), tr("Strg+Umschalt+J")) { go { vm.layerViaCut() } }
                                    Item(tr("Fläche füllen …"), tr("Umschalt+F5")) { go { dialog = DialogKind.FILL } }
                                    Item(tr("Inhaltsbasiert füllen")) { go { vm.contentAwareFill() } }
                                    Item(tr("KI-Füllen")) { go { vm.aiFillSelection() } }
                                    Item(tr("Löschen"), tr("Entf")) { go { vm.clearSelected() } }
                                } else {
                                    Item(tr("Alles auswählen"), tr("Strg+A")) { go { vm.selectAll() } }
                                }
                                HorizontalDivider()
                                Item(tr("Frei transformieren"), tr("Strg+T")) { go { vm.selectTool(Tool.TRANSFORM) } }
                                Item(tr("Neue Ebene"), tr("Strg+Umschalt+N")) { go { vm.addLayer() } }
                                Item(tr("Einpassen"), tr("Strg+0")) { go { viewport.fit() } }
                            },
                        )

                        if (!phone) ToolOptionsBar(
                            state, vm,
                            onFeatherClick = { dialog = DialogKind.FEATHER },
                            onFillClick = { dialog = DialogKind.FILL },
                            onManageAi = { dialog = DialogKind.AI_MODELS },
                            onBrushSettings = { dialog = DialogKind.BRUSH },
                            onTargetSize = { dialog = DialogKind.CROP_SIZE },
                            onRetouchLayers = { dialog = DialogKind.RETOUCH },
                            modifier = if (lowHeight) Modifier.align(Alignment.TopCenter).fillMaxWidth()
                            else Modifier.align(if (settings.optionsBar == BarPosition.TOP) Alignment.TopCenter else Alignment.BottomCenter)
                                .padding(
                                    start = 12.dp + (if (settings.showRulers) 20.dp else 0.dp), end = 12.dp,
                                    top = 12.dp + (if (settings.showRulers && settings.optionsBar == BarPosition.TOP) 20.dp else 0.dp),
                                    bottom = if (settings.optionsBar == BarPosition.TOP) 12.dp else 76.dp,
                                ),
                            attached = lowHeight,
                        )
                        if (state.busy) {
                            val p = state.progress
                            Column(Modifier.fillMaxWidth().align(Alignment.TopCenter)) {
                                if (p != null) LinearProgressIndicator({ p }, Modifier.fillMaxWidth()) else LinearProgressIndicator(Modifier.fillMaxWidth())
                                state.progressLabel?.let {
                                    Text("$it · ${((p ?: 0f) * 100).toInt()} %", style = MaterialTheme.typography.labelMedium,
                                        modifier = Modifier.align(Alignment.CenterHorizontally).padding(top = 72.dp)
                                            .background(MaterialTheme.colorScheme.surfaceContainerHigh, RoundedCornerShape(12.dp)).padding(horizontal = 12.dp, vertical = 6.dp))
                                }
                            }
                        }
                        if (fullscreen) {
                            SmallFloatingActionButton(
                                onClick = { fullscreen = false },
                                modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp),
                            ) { Icon(Icons.Filled.FullscreenExit, tr("Vollbild beenden")) }
                        }

                        if (phone) SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(bottom = 56.dp))
                        // Laufende Aktionsaufnahme: oben mittig, antippen beendet
                        RecordingChip(vm, Modifier.align(Alignment.TopCenter).padding(top = 12.dp))
                        // Handy: Ebenen-Chip mit Anzahl unten rechts auf der Bildfläche
                        if (phone && !fullscreen) AssistChip(
                            onClick = { layersOverlay = true },
                            label = { Text(state.layers.size.toString()) },
                            leadingIcon = { Icon(Icons.Filled.Layers, tr("Ebenen"), Modifier.size(18.dp)) },
                            colors = AssistChipDefaults.assistChipColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                            modifier = Modifier.align(Alignment.BottomEnd).padding(12.dp),
                        )

                        val panelModifier = Modifier.align(if (!wide) Alignment.BottomCenter else if (layersLeft) Alignment.BottomStart else Alignment.BottomEnd)
                            .padding(if (phone) 8.dp else 16.dp).widthIn(max = if (wide) 420.dp else 640.dp)
                        val spec = activeSpec
                        val adj = state.adjustEdit
                        val text = state.textEdit
                        val fillE = state.fillEdit
                        when {
                            fillE != null -> FillPanel(fillE.fill, onChange = vm::previewFill, onDone = { vm.closeFill(true) },
                                onCancel = { vm.closeFill(false) }, modifier = panelModifier)
                            spec != null && state.filterActive != null -> FilterPanel(
                                spec,
                                onPreview = { values -> vm.previewFilterSpec(spec, values) },
                                initial = activeValues,
                                onApply = { vm.applyFilter(spec.label); activeSpec = null },
                                onCancel = { vm.cancelFilter(); activeSpec = null },
                                modifier = panelModifier,
                                onCompare = { vm.compare(it) },
                            )
                            adj != null -> AdjustmentPanel(
                                adj.adjustment, onChange = vm::previewAdjustment, onClose = vm::closeAdjustment, modifier = panelModifier,
                                histogram = adj.histogram,
                                lutLibrary = state.lutLibrary,
                                onLoadLut = { lutLauncher.launch(arrayOf("*/*")) },
                                clipped = state.layers.firstOrNull { it.id == adj.layerId }?.clipped,
                                onToggleClip = { vm.toggleClipping(adj.layerId) },
                                onCompare = { vm.compare(it) },
                                onPicker = vm::setAdjustPicker,
                                onHint = vm::showHint,
                            )
                            text != null -> TextPanel(
                                text.style, onChange = vm::updateTextLive, onDone = vm::commitTextEdit, onCancel = vm::cancelTextEdit,
                                onPickColor = { dialog = DialogKind.TEXT_COLOR }, modifier = panelModifier, sessionKey = text.layerId,
                            )
                        }

                        // Ebenen als modales Side Sheet auf schmalen Bildschirmen
                        if (!wide && !phone && layersOverlay) {
                            Box(
                                Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.32f)).clickable(
                                    interactionSource = remember { MutableInteractionSource() }, indication = null,
                                ) { layersOverlay = false },
                            )
                        }
                        androidx.compose.animation.AnimatedVisibility(
                            visible = !wide && !phone && layersOverlay,
                            enter = slideInHorizontally { if (layersLeft) -it else it },
                            exit = slideOutHorizontally { if (layersLeft) -it else it },
                            modifier = Modifier.align(if (layersLeft) Alignment.CenterStart else Alignment.CenterEnd).fillMaxHeight(),
                        ) {
                            LayersPanel(
                                state, vm,
                                width = if (compact) screenWidth * 0.88f else maxOf(settings.layersWidth.dp, 320.dp),
                                shape = if (layersLeft) RoundedCornerShape(topEnd = 28.dp, bottomEnd = 28.dp) else RoundedCornerShape(topStart = 28.dp, bottomStart = 28.dp),
                                elevated = true,
                                onAddAdjustment = { adjustAsLayer = true; adjustSheet = true },
                            )
                        }
                }
                } }
                if (phone) Column(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding)) {
                    canvasBox(Modifier.weight(1f).fillMaxWidth())
                    if (!fullscreen) {
                        HorizontalDivider()
                        ToolOptionsBar(
                            state, vm,
                            onFeatherClick = { dialog = DialogKind.FEATHER },
                            onFillClick = { dialog = DialogKind.FILL },
                            onManageAi = { dialog = DialogKind.AI_MODELS },
                            onBrushSettings = { dialog = DialogKind.BRUSH },
                            onTargetSize = { dialog = DialogKind.CROP_SIZE },
                            onRetouchLayers = { dialog = DialogKind.RETOUCH },
                            modifier = Modifier.fillMaxWidth(),
                            docked = true,
                        )
                        PhoneToolBar(
                            state,
                            lastTool = { g -> lastTools[g] ?: g.tools.first() },
                            onTool = { vm.selectTool(it) },
                            onColorClick = { dialog = DialogKind.COLOR },
                            onBgColorClick = { dialog = DialogKind.BG_COLOR },
                            onSwapColors = vm::swapColors,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                } else Row(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding)) {
                    // Reihenfolge nach Einstellungen: Werkzeugleiste außen, Ebenen innen, wenn beide auf einer Seite
                    if (settings.toolbarSide == Side.LEFT) rail()
                    if (layersLeft) dockedLayers()
                    canvasBox(Modifier.weight(1f).fillMaxSize())
                    if (!layersLeft) dockedLayers()
                    if (settings.toolbarSide == Side.RIGHT) rail()
                }
                if (phone && layersOverlay) ModalBottomSheet(
                    onDismissRequest = { layersOverlay = false },
                    // Gleich ganz offen: halb geöffnet wäre nur eine Ebene zu sehen
                    sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
                ) {
                    LayersPanel(
                        state, vm, modifier = Modifier.fillMaxHeight(0.7f).navigationBarsPadding(), width = screenWidth,
                        onAddAdjustment = { layersOverlay = false; adjustAsLayer = true; adjustSheet = true },
                    )
                }
            }
        }
    }

    if (adjustSheet) {
        AdjustmentsSheet(
            asLayer = adjustAsLayer,
            onModeChange = { adjustAsLayer = it },
            onAdjustment = { t -> adjustSheet = false; runAdjustment(t) },
            onFill = { gradient -> adjustSheet = false; vm.addFillLayer(gradient) },
            onFilter = { spec -> adjustSheet = false; runFilter(spec) },
            onGallery = { adjustSheet = false; galleryInitial = null; galleryOpen = true },
            onDismiss = { adjustSheet = false },
        )
    }
    if (galleryOpen) FilterGalleryDialog(vm, state.color, state.bgColor, galleryInitial, onDismiss = { galleryOpen = false; galleryInitial = null })

    when (dialog) {
        DialogKind.UNSAVED -> AlertDialog(
            onDismissRequest = { dialog = null; pendingReplace = null },
            title = { Text(tr("Änderungen speichern?")) },
            text = { Text(tr("Ohne Speichern gehen die Änderungen an „{0}“ verloren.", state.fileName)) },
            confirmButton = {
                Button(onClick = {
                    val action = pendingReplace; pendingReplace = null; dialog = null
                    // Direkt in die Datei speichern, sonst „Speichern unter“; die Aktion folgt erst nach erfolgreichem Speichern
                    if (!vm.save(then = action)) { afterSave = action; saveLauncher.launch("$baseName.$psdExt") }
                }) { Text(tr("Speichern")) }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = { dialog = null; pendingReplace = null }) { Text(tr("Abbrechen")) }
                    TextButton(onClick = { val action = pendingReplace; pendingReplace = null; dialog = null; action?.invoke() }, colors = androidx.compose.material3.ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) { Text(tr("Verwerfen")) }
                }
            },
        )
        DialogKind.NEW -> NewDocumentDialog(onCreate = { w, h, t -> vm.newDocument(w, h, t); dialog = null }, onDismiss = { dialog = null })
        DialogKind.IMAGE_SIZE -> ImageSizeDialog(
            state.docWidth, state.docHeight, state.docDpi, aiReady = vm.ai.firstReady(AiPurpose.UPSCALE, state.aiUpscaleModel) != null,
            onResize = { w, h, m, ai, dpi -> vm.resizeImage(w, h, m, ai, dpi); dialog = null },
            onManageAi = { dialog = DialogKind.AI_MODELS },
            onDismiss = { dialog = null },
        )
        DialogKind.CANVAS_SIZE -> CanvasSizeDialog(state.docWidth, state.docHeight, state.color, state.bgColor,
            onResize = { w, h, ax, ay, ext -> vm.resizeCanvas(w, h, ax, ay, ext); dialog = null }, onDismiss = { dialog = null })
        DialogKind.COLOR -> ColorPickerDialog(state.color, onPick = { vm.setColor(it); dialog = null }, onDismiss = { dialog = null },
            recent = state.recentColors, palette = state.palettes.firstOrNull { it.name == state.activePalette })
        DialogKind.BG_COLOR -> ColorPickerDialog(state.bgColor, onPick = { vm.setBgColor(it); dialog = null }, onDismiss = { dialog = null },
            recent = state.recentColors, palette = state.palettes.firstOrNull { it.name == state.activePalette })
        DialogKind.BRUSH -> BrushSettingsDialog(vm, onDismiss = { dialog = null })
        DialogKind.CROP_SIZE -> CropTargetDialog(state.cropTarget, state.docDpi, onConfirm = { vm.setCropTarget(it); dialog = null }, onDismiss = { dialog = null })
        DialogKind.NEW_GUIDE -> NewGuideDialog(onAdd = { v, p -> vm.addGuide(v, p); dialog = null }, onDismiss = { dialog = null })
        DialogKind.GUIDE_LAYOUT -> GuideLayoutDialog(onCreate = { c, r, m, g -> vm.guideLayout(c, r, m, g); dialog = null }, onDismiss = { dialog = null })
        DialogKind.ROTATE -> RotateDialog(onRotate = { vm.rotateArbitrary(it); dialog = null }, onDismiss = { dialog = null })
        DialogKind.SWATCHES -> SwatchesDialog(
            vm, onImport = { paletteImportLauncher.launch(arrayOf("*/*")) },
            onExport = { ext -> paletteExportExt = ext; paletteExportLauncher.launch("${state.activePalette}.$ext") },
            onDismiss = { dialog = null },
        )
        DialogKind.TEXT_COLOR -> ColorPickerDialog(state.textEdit?.style?.color ?: state.color, onPick = { c ->
            state.textEdit?.let { vm.updateTextLive(it.style.copy(color = c or 0xFF000000.toInt())) }; dialog = null
        }, onDismiss = { dialog = null })
        DialogKind.MODIFY_SELECTION -> ModifySelectionDialog(onApply = { k, a, e -> vm.modifySelection(k, a, e); dialog = null }, onDismiss = { dialog = null })
        DialogKind.COLOR_RANGE -> ColorRangeDialog(vm, state.sampleAllLayers, onDismiss = { dialog = null })
        DialogKind.FEATHER -> FeatherDialog(onApply = { vm.featherSelection(it); dialog = null }, onDismiss = { dialog = null })
        DialogKind.FILL -> FillDialog(state.color, onApply = { c, col, m, o, k -> vm.fillArea(c, col, m, o, k); dialog = null }, onDismiss = { dialog = null })
        DialogKind.SHORTCUTS -> ShortcutsDialog(onDismiss = { dialog = null })
        DialogKind.SETTINGS -> SettingsDialog(
            settings, state.proofOn, state.gamutWarning, settingsTab,
            onChange = vm::updateSettings, onToggleProof = vm::toggleProof, onToggleGamut = vm::toggleGamutWarning,
            iccLibrary = state.iccLibrary, onImportIcc = { iccLauncher.launch(arrayOf("*/*")) }, onDeleteIcc = vm::deleteIcc,
            onDismiss = { dialog = null },
        )
        DialogKind.EXPORT -> ExportDialog(
            state, settings,
            onRequestThumbs = vm::requestTabThumbs,
            onSavePresets = { list -> vm.updateSettings { it.copy(exportPresets = list) } },
            onExport = { ids, spec ->
                vm.updateSettings { it.withExport(spec) }
                vm.pendingExport = spec
                dialog = null
                if (ids.size == 1 && ids[0] == state.activeTabId) {
                    val file = "$baseName${spec.suffix}.${spec.format.ext}"
                    when (spec.format) {
                        ExportFormat.JPEG -> jpgLauncher.launch(file)
                        ExportFormat.PNG -> pngLauncher.launch(file)
                        ExportFormat.WEBP -> webpLauncher.launch(file)
                    }
                } else { exportIds = ids; exportDirLauncher.launch(null) }
            },
            onDismiss = { dialog = null },
        )
        DialogKind.ACTIONS -> ActionsScreen(vm, hasImage = !state.showStart && state.docWidth > 0, onClose = { dialog = null })
        DialogKind.PRINT -> PrintDialog(
            state, settings.print, onRequestThumbs = { vm.requestTabThumbs(900) }, onImportIcc = { iccLauncher.launch(arrayOf("*/*")) },
            onPrint = { o -> dialog = null; startPrint(o) }, onDismiss = { dialog = null },
        )
        DialogKind.RETOUCH -> RetouchDialog(
            state.docWidth, state.docHeight,
            helpersVisible = state.layers.firstOrNull { it.depth == 0 && it.isGroup && it.name == de.photographics.core.editor.RETOUCH_HELPERS }?.visible,
            onFrequency = vm::addFrequencySeparation, onDodgeBurn = vm::addDodgeBurnLayer, onHelpers = vm::toggleRetouchHelpers,
            onDismiss = { dialog = null },
        )
        DialogKind.TIFF_OPTIONS -> TiffOptionsDialog(settings.tiffCompression, settings.tiffLayers,
            onConfirm = { c, l -> vm.updateSettings { it.copy(tiffCompression = c, tiffLayers = l) }; dialog = null; tiffLauncher.launch("$baseName.tif") },
            onDismiss = { dialog = null },
        )
        DialogKind.ASSIGN_PROFILE, DialogKind.CONVERT_PROFILE -> {
            val convert = dialog == DialogKind.CONVERT_PROFILE
            ProfileDialog(
                convert, state.docProfileName, state.iccLibrary, settings.conversionIntent, settings.conversionBpc,
                onConfirm = { c, intent, bpc ->
                    if (convert) vm.convertToProfile(c.builtin, c.library, intent, bpc) else vm.assignProfile(c.builtin, c.library)
                    dialog = null
                },
                onDismiss = { dialog = null },
            )
        }
        DialogKind.AI_MODELS -> AiModelsDialog(
            status = aiStatus, selectedInpaint = state.aiInpaintModel, selectedUpscale = state.aiUpscaleModel,
            highlight = state.requestAiModels,
            onDownload = vm::downloadModel, onDelete = vm::deleteModel, onSelect = vm::setAiModel,
            onDismiss = { dialog = null; vm.clearAiRequest() },
        )
        null -> {}
    }
    if (state.warnings.isNotEmpty()) WarningsDialog(state.warnings, onDismiss = vm::clearWarnings)
}

@Composable
private fun DrawerItem(icon: ImageVector, label: String, shortcut: String? = null, onClick: () -> Unit) {
    NavigationDrawerItem(
        icon = { Icon(icon, null) },
        label = { Text(label, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis) },
        badge = shortcut?.takeIf { hasKeyboard() }?.let { { Text(it, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false) } },
        selected = false,
        onClick = onClick,
    )
}

private enum class MenuPage { ROOT, IMAGE, EDIT, SELECT, VIEW }

/** Tastenkürzel nur zeigen, wenn eine Tastatur angeschlossen ist – auf dem Handy wären sie nur Ballast. */
@Composable
private fun hasKeyboard(): Boolean = androidx.compose.ui.platform.LocalConfiguration.current.keyboard != android.content.res.Configuration.KEYBOARD_NOKEYS

@Composable
private fun Shortcut(text: String) = Text(
    text, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
    maxLines = 1, softWrap = false, modifier = Modifier.padding(start = 24.dp, end = 4.dp),
)

@Composable
private fun SubmenuItem(label: String, icon: ImageVector, onClick: () -> Unit) = DropdownMenuItem(
    text = { Text(label) },
    leadingIcon = { Icon(icon, null) },
    trailingIcon = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null) },
    onClick = onClick,
)

/** Kopfzeile einer Untermenü-Seite: Zurück zur Kategorienliste. */
@Composable
private fun MenuBack(title: String, onBack: () -> Unit) {
    DropdownMenuItem(
        text = { Text(title, style = MaterialTheme.typography.titleSmall, color = headingColor) },
        leadingIcon = { Icon(Icons.AutoMirrored.Filled.ArrowBack, tr("Zurück")) },
        onClick = onBack,
    )
    HorizontalDivider(Modifier.padding(bottom = 4.dp))
}

@Composable
private fun MenuHeader(text: String) = Text(
    text, style = MaterialTheme.typography.labelLarge, color = headingColor,
    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
)

@Composable
private fun CheckItem(label: String, shortcut: String?, checked: Boolean, onClick: () -> Unit) = DropdownMenuItem(
    text = { Text(label) },
    leadingIcon = { Icon(if (checked) Icons.Filled.CheckBox else Icons.Filled.CheckBoxOutlineBlank, null) },
    trailingIcon = shortcut?.takeIf { hasKeyboard() }?.let { { Shortcut(it) } },
    onClick = onClick,
)

@Composable
private fun Item(label: String, shortcut: String? = null, icon: ImageVector? = null, iconRotation: Float = 0f, onClick: () -> Unit) = DropdownMenuItem(
    text = { Text(label) },
    leadingIcon = icon?.let { { Icon(it, null, Modifier.rotate(iconRotation)) } },
    trailingIcon = shortcut?.takeIf { hasKeyboard() }?.let { { Shortcut(it) } },
    onClick = onClick,
)

/** Korrekturen (als Einstellungsebene oder direkt) und Filter als Material Bottom Sheet. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AdjustmentsSheet(
    asLayer: Boolean,
    onModeChange: (Boolean) -> Unit,
    onAdjustment: (AdjustmentType) -> Unit,
    onFill: (Boolean) -> Unit,
    onFilter: (FilterSpec) -> Unit,
    onGallery: () -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        // Breite Bildschirme (Tablet): zwei Spalten statt einer langen Liste
        BoxWithConstraints {
        val cols = if (maxWidth >= 560.dp) 2 else 1
        Column(Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = 24.dp)) {
            Text(tr("Korrekturen"), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 4.dp, bottom = 12.dp))
            SingleChoiceSegmentedButtonRow(Modifier.padding(horizontal = 24.dp).fillMaxWidth()) {
                SegmentedButton(asLayer, { onModeChange(true) }, SegmentedButtonDefaults.itemShape(0, 2)) { Text(tr("Als Einstellungsebene"), maxLines = 1, softWrap = false) }
                SegmentedButton(!asLayer, { onModeChange(false) }, SegmentedButtonDefaults.itemShape(1, 2)) { Text(tr("Direkt anwenden"), maxLines = 1, softWrap = false) }
            }
            Text(
                if (asLayer) tr("Nicht-destruktiv: jederzeit änderbar, mit Maske, bleibt in der PSD erhalten.") else tr("Verändert die Pixel der aktiven Ebene."),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 8.dp, bottom = 8.dp),
            )
            val adjust = buildList<Triple<String, ImageVector, () -> Unit>> {
                if (asLayer) {
                    add(Triple(tr("Volltonfarbe"), Icons.Filled.FormatColorFill) { onFill(false) })
                    add(Triple(tr("Verlauf"), Icons.Filled.Gradient) { onFill(true) })
                }
                for (t in AdjustmentType.entries) add(Triple(t.label, t.icon) { onAdjustment(t) })
            }
            SheetGrid(adjust, cols) { (label, icon, act), m -> SheetEntry(label, null, icon, act, m) }
            HorizontalDivider(Modifier.padding(horizontal = 24.dp, vertical = 12.dp))
            SheetEntry(tr("Filtergalerie …"), tr("Künstlerische Effekte mit Vorschau, mehrere nacheinander"), Icons.Filled.AutoAwesome, onGallery,
                Modifier.padding(horizontal = 12.dp).fillMaxWidth())
            for ((group, specs) in FilterSpecs.groupBy { it.group }) {
                Text(group, style = MaterialTheme.typography.titleSmall, color = headingColor,
                    modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 20.dp, bottom = 4.dp))
                SheetGrid(specs, cols) { spec, m ->
                    SheetEntry(spec.label, if (spec.params.isEmpty()) tr("Wird direkt angewendet") else spec.params.joinToString { it.label }, spec.icon, { onFilter(spec) }, m)
                }
            }
        }
        }
    }
}

/** Einträge in [cols] Spalten, zeilenweise. */
@Composable
private fun <T> SheetGrid(items: List<T>, cols: Int, entry: @Composable (T, Modifier) -> Unit) =
    Column(Modifier.padding(horizontal = 12.dp)) {
        for (row in items.chunked(cols)) Row(Modifier.fillMaxWidth()) {
            for (it in row) entry(it, Modifier.weight(1f))
            repeat(cols - row.size) { Spacer(Modifier.weight(1f)) }
        }
    }

/** Ein Eintrag im Korrekturen-Blatt: Symbol, Name, optional eine Zeile Erklärung. */
@Composable
private fun SheetEntry(label: String, detail: String?, icon: ImageVector, onClick: () -> Unit, modifier: Modifier) = Row(
    modifier.clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick).heightIn(min = 52.dp).padding(horizontal = 12.dp, vertical = 8.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Icon(icon, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    Spacer(Modifier.width(16.dp))
    Column(Modifier.weight(1f)) {
        Text(label, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (detail != null) Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun FeatherDialog(onApply: (Float) -> Unit, onDismiss: () -> Unit) {
    var r by remember { mutableFloatStateOf(5f) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr("Weiche Auswahlkante")) },
        text = { LabeledSlider(tr("Radius"), r, 0.5f..100f, tr("{0} px", r.roundToInt())) { r = it } },
        confirmButton = { TextButton(onClick = { onApply(r) }) { Text("OK") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Abbrechen")) } },
    )
}
