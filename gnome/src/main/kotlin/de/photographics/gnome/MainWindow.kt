package de.photographics.gnome

import de.photographics.core.export.fileName
import de.photographics.core.editor.Recovery
import de.photographics.core.adjust.AdjustmentType
import de.photographics.core.color.IccProfiles
import de.photographics.core.color.RenderingIntent
import de.photographics.core.doc.Document
import de.photographics.core.doc.Layer
import de.photographics.core.doc.RasterLayer
import de.photographics.core.doc.TextStyle
import de.photographics.core.editor.Editor
import de.photographics.core.history.ScratchDisk
import de.photographics.core.image.IntRect
import de.photographics.core.render.BlendMode
import de.photographics.core.render.Compositor
import de.photographics.core.tools.PaintTarget
import de.photographics.core.tr
import org.gnome.adw.AlertDialog
import org.gnome.adw.ApplicationWindow
import org.gnome.adw.HeaderBar
import org.gnome.adw.OverlaySplitView
import org.gnome.adw.ResponseAppearance
import org.gnome.adw.Toast
import org.gnome.adw.ToastOverlay
import org.gnome.adw.ToolbarView
import org.gnome.adw.WindowTitle
import org.gnome.gdk.DragAction
import org.gnome.gdk.MemoryFormat
import org.gnome.gdk.MemoryTexture
import org.gnome.gdk.ModifierType
import org.gnome.gdk.Texture
import org.gnome.gio.ListStore
import org.gnome.gio.Menu
import org.gnome.gio.SimpleAction
import org.gnome.glib.GLib
import org.gnome.gtk.Box
import org.gnome.gtk.Button
import org.gnome.gtk.DropTarget
import org.gnome.gtk.EventControllerKey
import org.gnome.gtk.FileDialog
import org.gnome.gtk.FileFilter
import org.gnome.gtk.MenuButton
import org.gnome.gtk.Orientation
import org.gnome.gtk.PackType
import org.gnome.gtk.PropagationPhase
import org.gnome.gtk.Stack
import org.gnome.gtk.ToggleButton
import java.io.File

/** Automatisch sichern, wenn so lange nichts mehr geändert wurde (PG_AUTOSAVE_MS nur für Tests). */
private val AUTOSAVE_IDLE_MS = System.getenv("PG_AUTOSAVE_MS")?.toIntOrNull() ?: 120_000

/** Ein Fenster je Dokument. */
class MainWindow(private val app: PhotographicsApp) : Controller.Ui {
    val window = ApplicationWindow(app.adw)
    private val title = WindowTitle("photographics", "")
    val canvas = CanvasView()
    val c = Controller(canvas, this)
    private val layers = LayersPanel(LayerActions())
    private val sideStack = Stack()
    private val tabs = Stack()
    private val tabs2 = Stack()
    private val swatches = SwatchesPanel({ window }, { col, bg -> c.setOptions { if (bg) it.copy(bgColor = col or 0xFF000000.toInt()) else it.copy(color = col or 0xFF000000.toInt()) } }, { c.opts.color })
    private val history by lazy { HistoryPanel(c, { window }, ::openDocument) }
    private val actionsPanel by lazy { ActionsPanel(c, { window }, ::toast) { app.openImages() } }
    private val props = PropertiesPanel { propsWindow?.visible = false }
    /** Eigenschaften in einem eigenen, verschiebbaren Fenster (auf bei Bedarf). */
    private var propsWindow: org.gnome.adw.Window? = null
    private val paths = PathsPanel(c) { window }
    private val channels = ChannelsPanel(c, canvas) { window }
    private val palette = ToolPalette({ t -> c.setOptions { it.copy(tool = t) } }, ::pickColor, ::swapColors, ::resetColors)
    private val textControls by lazy { TextControls(c, window) { showTextPanel() } }
    private val info by lazy { InfoPanel(c, canvas) }
    private val options = OptionsBar({ f -> c.setOptions(f) }, { c.confirm() }, { c.cancel() }, { textControls.optionsBar() }, { c.clearSamplers() })
    /** Seitenleiste „Zeichen und Absatz“ (beim ersten Öffnen gefüllt). */
    private val textPage = Box(Orientation.VERTICAL, 0)
    /** Eingabemethode für das Textwerkzeug (tote Tasten, Compose, Eingabehilfen). */
    private val im = org.gnome.gtk.IMMulticontext()
    private val optionsBar = org.gnome.gtk.ScrolledWindow()
    private val split = OverlaySplitView()
    private var applySidebarMode: () -> Unit = {}
    private val stack = Stack()
    private val toasts = ToastOverlay()
    private val zoomLabel = Button.withLabel("100 %")
    /** Vorher/Nachher: gedrückt halten zeigt den ersten Schnappschuss (meist „Geöffnet“). */
    private val compareButton = Button.fromIconName("object-flip-horizontal-symbolic").apply {
        addCssClass("flat"); tooltipText = tr("Vorher/Nachher (gedrückt halten)"); visible = false
        addController(org.gnome.gtk.GestureClick().apply {
            onPressed { _, _, _ -> c.beginSnapshotCompare(0) }
            onReleased { _, _, _ -> c.endSnapshotCompare() }
            onStopped { c.endSnapshotCompare() }
        })
    }
    // Adw.Spinner: Gtk.Spinner ist seit GTK 4.20 veraltet und zeichnet in der Kopfleiste nichts mehr (0 × 0)
    private val spinner = org.gnome.adw.Spinner().apply { setSizeRequest(16, 16); valign = org.gnome.gtk.Align.CENTER; marginStart = 6 }
    private val actions = HashMap<String, SimpleAction>()
    private val rulerTop = Ruler(false, canvas)
    private val rulerLeft = Ruler(true, canvas)
    private val rulerCorner = Box(Orientation.HORIZONTAL, 0)

    private fun showRulers(on: Boolean) { rulerTop.visible = on; rulerLeft.visible = on; rulerCorner.visible = on }

    val session: Session? get() = c.session
    private val state: DocState? get() = c.state
    private var thumbs = HashMap<Int, Texture>()
    private var closing = false
    private var busyCount = 0

    /** Nur mit offenem Dokument sichtbar (Kopfleiste). */
    private val docWidgets = ArrayList<org.gnome.gtk.Widget>()
    private fun <W : org.gnome.gtk.Widget> docOnly(w: W): W { docWidgets += w; w.visible = false; return w }

    private val start = StartPage(
        onOpen = { chooseOpen() },
        onCustomNew = { actions["new"]?.activate(null) },
        onNew = { p -> newDocument(p.w, p.h, false, p.dpi) },
        onOpenFile = { f -> openFile(f) },
    )

    init {
        window.setDefaultSize(1400, 880)
        window.title = "photographics"

        val header = HeaderBar()
        header.titleWidget = title
        header.packStart(Button.fromIconName("document-open-symbolic").apply { actionName = "win.open"; tooltipText = tr("Öffnen …") + " (Strg+O)" })
        header.packStart(docOnly(Button.fromIconName("document-save-symbolic").apply { actionName = "win.save"; tooltipText = tr("Speichern") + " (Strg+S)" }))
        header.packStart(docOnly(Box(Orientation.HORIZONTAL, 0).apply {
            addCssClass("linked")
            append(Button.fromIconName("edit-undo-symbolic").apply { actionName = "win.undo"; tooltipText = tr("Rückgängig") + " (Strg+Z)" })
            append(Button.fromIconName("edit-redo-symbolic").apply { actionName = "win.redo"; tooltipText = tr("Wiederholen") + " (Strg+Umschalt+Z)" })
        }))
        header.packStart(docOnly(MenuButton().apply { label = tr("Bearbeiten"); menuModel = editMenu() }))
        header.packStart(docOnly(MenuButton().apply { label = tr("Bild"); menuModel = imageMenu() }))
        header.packStart(docOnly(MenuButton().apply { label = tr("Ebene"); menuModel = layerMenu() }))
        header.packStart(docOnly(MenuButton().apply { label = tr("Auswahl"); menuModel = selectMenu() }))
        header.packStart(docOnly(MenuButton().apply { label = tr("Korrekturen"); menuModel = adjustMenu() }))
        header.packStart(docOnly(MenuButton().apply { label = tr("Filter"); menuModel = filterMenu() }))
        spinner.visible = false
        header.packStart(spinner)

        header.packEnd(MenuButton().apply { iconName = "open-menu-symbolic"; menuModel = mainMenu(); primary = true; tooltipText = tr("Hauptmenü") })
        header.packEnd(docOnly(ToggleButton().apply {
            iconName = "sidebar-show-right-symbolic"; tooltipText = tr("Ebenen") + " (F7)"
            active = true
            bindProperty("active", split, "show-sidebar", org.gnome.gobject.BindingFlags.BIDIRECTIONAL)
        }))
        zoomLabel.addCssClass("flat"); zoomLabel.addCssClass("numeric")
        zoomLabel.actionName = "win.zoom-fit"; zoomLabel.tooltipText = tr("Einpassen") + " (Strg+0)"
        header.packEnd(compareButton)
        header.packEnd(docOnly(Box(Orientation.HORIZONTAL, 0).apply {
            append(Button.fromIconName("zoom-out-symbolic").apply { actionName = "win.zoom-out"; tooltipText = tr("Verkleinern") + " (Strg+−)"; addCssClass("flat") })
            append(zoomLabel)
            append(Button.fromIconName("zoom-in-symbolic").apply { actionName = "win.zoom-in"; tooltipText = tr("Vergrößern") + " (Strg++)"; addCssClass("flat") })
        }))

        val empty = start.widget
        tabs.addTitled(layers.widget, "layers", tr("Ebenen"))
        tabs.addTitled(channels.widget, "channels", tr("Kanäle"))
        tabs.addTitled(paths.widget, "paths", tr("Pfade"))
        tabs.onNotify("visible-child-name") { _ -> c.pathsVisible = tabs.visibleChildName == "paths" }
        tabs.vexpand = true
        // Wie Photoshops Arbeitsbereich „Grundelemente“: Farbfelder oben, Ebenen darunter (Höhe verschiebbar)
        tabs2.addTitled(swatches.widget, "swatches", tr("Farbfelder"))
        tabs2.addTitled(history.widget, "history", tr("Protokoll"))
        tabs2.addTitled(actionsPanel.widget, "actions", tr("Aktionen"))
        tabs2.addTitled(info.widget, "info", tr("Info"))
        tabs2.vexpand = true
        val switchers = ArrayList<org.gnome.gtk.StackSwitcher>()
        fun group(st: Stack) = Box(Orientation.VERTICAL, 0).apply {
            append(org.gnome.gtk.StackSwitcher().apply { stack = st; hexpand = true; marginStart = 12; marginEnd = 12; marginTop = 10; marginBottom = 4; addCssClass("sidebar-tabs") }.also { switchers += it })
            append(st)
        }
        // Alle Reiter sind gleich breit wie der längste – Beschriftungen kürzen statt die Seitenleiste
        // zu verbreitern (vier Reiter mit vollem Text erzwangen sonst über 550 px); Tooltip mit vollem Namen
        fun shrinkTabLabels() {
            for (sw in switchers) {
                var b = sw.firstChild
                while (b != null) {
                    val l = b.firstChild as? org.gnome.gtk.Label
                    if (l != null) { l.ellipsize = org.gnome.pango.EllipsizeMode.END; b.tooltipText = l.label }
                    b = b.nextSibling
                }
            }
        }
        val side = org.gnome.gtk.Paned(Orientation.VERTICAL).apply {
            startChild = group(tabs2); endChild = group(tabs)
            resizeStartChild = false; resizeEndChild = true; shrinkStartChild = false; shrinkEndChild = false
            position = 250
        }
        // Schmal: Reiter als Symbole (mit Tooltip), damit die Reiterleiste die Breite nicht erzwingt
        val tabIcons = mapOf(
            "swatches" to "color-select-symbolic", "history" to "document-open-recent-symbolic", "actions" to "media-playback-start-symbolic",
            "info" to "dialog-information-symbolic", "layers" to "view-paged-symbolic", "channels" to "view-dual-symbolic", "paths" to "pg-pen-symbolic",
        )
        fun compactTabs(on: Boolean) {
            for (st in listOf(tabs, tabs2)) {
                var ch = st.firstChild
                while (ch != null) { val pg = st.getPage(ch); pg.iconName = if (on) tabIcons[pg.name] else null; ch = ch.nextSibling }
            }
        }
        // Schmale Seitenleiste (Einstellungen): Reiter als Symbole, feste schmale Breite
        applySidebarMode = {
            val compact = Settings.compactSidebar
            compactTabs(compact)
            shrinkTabLabels()
            split.minSidebarWidth = if (compact) 250.0 else 280.0
            split.maxSidebarWidth = if (compact) 250.0 else 360.0
        }
        applySidebarMode()
        sideStack.addNamed(side, "layers")
        sideStack.addNamed(textPage, "text")
        sideStack.transitionType = org.gnome.gtk.StackTransitionType.CROSSFADE
        split.sidebarPosition = PackType.END
        val work = Box(Orientation.HORIZONTAL, 0)
        work.append(palette.widget)
        work.append(org.gnome.gtk.Separator(Orientation.VERTICAL))
        // Lineale oben und links (Strg+R), daraus Hilfslinien ziehen
        tabs.addCssClass("side-tabs")
        val grid = org.gnome.gtk.Grid()
        grid.attach(rulerCorner, 0, 0, 1, 1)
        grid.attach(rulerTop, 1, 0, 1, 1)
        grid.attach(rulerLeft, 0, 1, 1, 1)
        grid.attach(canvas, 1, 1, 1, 1)
        rulerTop.hexpand = true; rulerLeft.vexpand = true
        rulerCorner.setSizeRequest(Ruler.SIZE, Ruler.SIZE)
        rulerTop.onGuideDrag = { ph, pos -> c.rulerDrag(false, ph, pos) }
        rulerLeft.onGuideDrag = { ph, pos -> c.rulerDrag(true, ph, pos) }
        canvas.onDrawn = { rulerTop.queueDraw(); rulerLeft.queueDraw() }
        showRulers(Settings.showRulers)
        work.append(grid)
        split.content = work
        split.sidebar = sideStack
        stack.addNamed(empty, "empty")
        stack.addNamed(split, "doc")
        stack.visibleChildName = "empty"
        toasts.child = stack

        val tv = ToolbarView()
        tv.addTopBar(header)
        // Optionsleiste waagerecht rollbar, damit sie keine Mindestbreite des Fensters erzwingt
        optionsBar.setPolicy(org.gnome.gtk.PolicyType.EXTERNAL, org.gnome.gtk.PolicyType.NEVER)
        optionsBar.child = options.widget
        optionsBar.propagateNaturalHeight = true
        optionsBar.addCssClass("toolbar-scroller")
        tv.addTopBar(optionsBar)
        tv.content = toasts
        window.content = tv
        optionsBar.visible = false

        canvas.onZoomChanged = { z -> zoomLabel.label = "${Math.round(z * 100)} %" }
        canvas.input = c
        c.onContext = { x, y -> brushPicker(x, y) }
        canvas.overlay = { sn -> c.drawOverlay(sn) }
        // Laufende Ameisen
        GLib.timeoutAdd(0, 160) {
            if (state?.hasSelection == true && stack.visibleChildName == "doc") { c.antsPhase = (c.antsPhase + 1f) % 8f; canvas.queueDraw() }
            !closing
        }

        val drop = DropTarget(org.gnome.gio.File.getType(), DragAction.COPY)
        drop.onDrop { value, _, _ ->
            val f = value?.getObject() as? org.gnome.gio.File
            f?.local()?.let { openFile(it) }
            f != null
        }
        tv.addController(drop)

        setupKeys()
        setupActions()
        window.onCloseRequest { if (closing || session?.dirty != true) { closing = true; false } else { askSaveThen { closing = true; window.close() }; true } }
        // Fenster regulär geschlossen (gespeichert oder verworfen): Sicherung wird nicht mehr gebraucht
        window.onDestroy { autosaveGen++; val r = recovery; Engine.post { r.delete() } }
        optionsChanged(c.opts)
        updateActions()
    }

    /** Vorschaubild für den Startbildschirm (nach Öffnen und Speichern). */
    private fun storeThumb(s: Session, f: File) {
        Engine.call({
            val doc = s.doc
            var step = 1
            while (maxOf(doc.width, doc.height) / step > 480) step *= 2
            Compositor.prepare(doc, step)
            val r = IntRect(0, 0, (doc.width + step - 1) / step, (doc.height + step - 1) / step)
            r to Compositor.renderArgbSampled(doc, r, step)
        }) { res -> res.getOrNull()?.let { (r, px) -> Recent.storeThumb(f, r.width, r.height, px) } }
    }

    // ------------------------------------------------------------ Menüs

    private fun Menu.item(label: String, action: String) = append(label, "win.$action")
    private fun Menu.submenu(label: String, build: Menu.() -> Unit) = appendSubmenu(label, Menu().apply(build))
    private fun Menu.section(build: Menu.() -> Unit) = appendSection(null, Menu().apply(build))

    private fun mainMenu() = Menu().apply {
        section { item(tr("Neues Bild …"), "new"); item(tr("Öffnen …"), "open"); item(tr("Platzieren …"), "place") }
        section { item(tr("Speichern"), "save"); item(tr("Speichern unter …"), "save-as"); item(tr("Exportieren als …"), "export"); item(tr("Stapelexport …"), "batch-export"); item(tr("Drucken …"), "print") }
        section { item(tr("Stapelverarbeitung mit Aktion …"), "batch-action"); item(tr("Aktionen"), "show-actions") }
        submenu(tr("Ansicht")) {
            section { item(tr("Einpassen"), "zoom-fit"); item(tr("Originalgröße"), "zoom-100") }
            section {
                item(tr("Lineale"), "rulers"); item(tr("Hilfslinien"), "guides"); item(tr("Ausrichten"), "snap")
                item(tr("Neue Hilfslinie …"), "new-guide"); item(tr("Neues Hilfslinienlayout …"), "guide-layout"); item(tr("Hilfslinien löschen"), "clear-guides")
            }
            section {
                item(tr("Farbproof"), "proof"); item(tr("Farbumfang-Warnung"), "gamut")
                submenu(tr("Proof einrichten")) {
                    for (pc in de.photographics.core.color.ProofCondition.entries) append(pc.label, "win.proof-condition::${pc.name}")
                    appendSection(null, Menu().apply { append(tr("Papierfarbe simulieren"), "win.proof-paper") })
                }
            }
        }
        section { item(tr("KI-Modelle …"), "ai-models"); item(tr("Einstellungen"), "settings") }
        section { append(tr("Über photographics"), "app.about") }
    }

    private fun editMenu() = Menu().apply {
        section { item(tr("Rückgängig"), "undo"); item(tr("Wiederholen"), "redo") }
        section {
            item(tr("Ausschneiden"), "cut"); item(tr("Kopieren"), "copy"); item(tr("Auf eine Ebene reduziert kopieren"), "copy-merged")
            item(tr("Einfügen"), "paste"); item(tr("An Originalposition einfügen"), "paste-in-place")
        }
        section { item(tr("Frei transformieren"), "transform"); item(tr("Fläche füllen …"), "fill"); item(tr("Inhaltsbasiert füllen"), "content-fill") }
        section { item(tr("Retusche-Ebenen …"), "retouch-layers") }
    }

    private fun imageMenu() = Menu().apply {
        section { item(tr("Bildgröße …"), "image-size"); item(tr("Arbeitsfläche …"), "canvas-size") }
        section {
            item(tr("90° im Uhrzeigersinn drehen"), "rotate-cw"); item(tr("90° gegen den Uhrzeigersinn drehen"), "rotate-ccw")
            item(tr("Drehen …"), "rotate-any")
            item(tr("Horizontal spiegeln"), "flip-h"); item(tr("Vertikal spiegeln"), "flip-v")
        }
        section {
            submenu(tr("Profil zuweisen")) { for (b in IccProfiles.Builtin.entries) append(b.label, "win.assign-profile::${b.name}") }
            submenu(tr("In Profil umwandeln")) { for (b in IccProfiles.Builtin.entries) append(b.label, "win.convert-profile::${b.name}") }
        }
        section {
            submenu(tr("Modus")) {
                section { append(tr("Graustufen"), "win.color-mode::gray"); append(tr("RGB-Farbe"), "win.color-mode::rgb") }
                section { append(tr("8 Bit/Kanal"), "win.bit-depth::8"); append(tr("16 Bit/Kanal"), "win.bit-depth::16") }
            }
            item(tr("Auf Hintergrundebene reduzieren"), "flatten")
        }
    }

    private fun layerMenu() = Menu().apply {
        section {
            item(tr("Neue Ebene"), "new-layer"); item(tr("Neue Gruppe"), "new-group"); item(tr("Ebenen gruppieren"), "group-layers")
            submenu(tr("Neue Füllebene")) { append(tr("Volltonfarbe …"), "win.fill-layer::solid"); append(tr("Verlauf …"), "win.fill-layer::gradient") }
        }
        section { item(tr("Ebene duplizieren"), "duplicate-layer"); item(tr("Ebene löschen"), "delete-layer"); item(tr("Auf darunterliegende Ebene reduzieren"), "merge-down") }
        section { item(tr("Ebene durch Kopie"), "layer-via-copy"); item(tr("Ebene durch Ausschneiden"), "layer-via-cut") }
        section {
            item(tr("Ebenenmaske hinzufügen"), "add-mask"); item(tr("Maske aus Auswahl"), "add-mask-selection")
            item(tr("Maske aktivieren/deaktivieren"), "toggle-mask"); item(tr("Maske anwenden"), "apply-mask"); item(tr("Maske löschen"), "delete-mask")
            submenu(tr("Vektormaske")) {
                append(tr("Alles einblenden"), "win.vmask-reveal"); append(tr("Alles ausblenden"), "win.vmask-hide"); append(tr("Aktueller Pfad"), "win.vmask-path")
                append(tr("Vektormaske aktivieren/deaktivieren"), "win.vmask-toggle"); append(tr("Vektormaske rastern"), "win.vmask-rasterize"); append(tr("Vektormaske löschen"), "win.vmask-delete")
            }
        }
        section {
            item(tr("Schnittmaske erstellen/lösen"), "toggle-clip")
            submenu(tr("Smartobjekte")) {
                append(tr("In Smartobjekt umwandeln"), "win.smart")
                append(tr("Neues Smartobjekt durch Kopie"), "win.smart-copy")
                append(tr("Inhalt bearbeiten"), "win.smart-edit")
                append(tr("In Ebenen umwandeln"), "win.smart-layers")
                append(tr("Inhalt ersetzen …"), "win.smart-replace")
                append(tr("Inhalt exportieren …"), "win.smart-export")
                append(tr("Transformation zurücksetzen"), "win.smart-reset")
            }
            item(tr("Rastern"), "rasterize"); item(tr("Ebenenstil rastern"), "rasterize-style")
        }
        section { item(tr("Nach oben"), "layer-up"); item(tr("Nach unten"), "layer-down"); item(tr("Ebeneneigenschaften …"), "layer-props"); item(tr("Ebenenstil") + " …", "layer-style"); item(tr("Fülloptionen") + " …", "layer-blending") }
    }

    private fun selectMenu() = Menu().apply {
        section { item(tr("Alles auswählen"), "select-all"); item(tr("Auswahl aufheben"), "deselect"); item(tr("Auswahl umkehren"), "invert-selection") }
        section {
            item(tr("Motiv"), "select-subject")
            item(tr("Himmel"), "select-sky")
            item(tr("Auswählen und maskieren …"), "select-and-mask")
            item(tr("Farbbereich …"), "color-range")
            submenu(tr("Auswahl verändern")) {
                append(tr("Rand …"), "win.modify-selection::BORDER")
                append(tr("Abrunden …"), "win.modify-selection::SMOOTH")
                append(tr("Erweitern …"), "win.modify-selection::EXPAND")
                append(tr("Verkleinern …"), "win.modify-selection::CONTRACT")
            }
            item(tr("Weiche Auswahlkante …"), "feather")
        }
        section {
            item(tr("Mit Vordergrundfarbe füllen"), "fill-fg")
            item(tr("Mit Hintergrundfarbe füllen"), "fill-bg"); item(tr("Löschen"), "clear-selection")
            item(tr("Inhaltsbasiert füllen"), "content-fill"); item(tr("Mit KI füllen"), "ai-fill")
        }
    }

    private fun adjustMenu() = Menu().apply {
        section { append(tr("Volltonfarbe …"), "win.fill-layer::solid"); append(tr("Verlauf …"), "win.fill-layer::gradient") }
        section {
            for (t in AdjustmentType.entries) append(t.label, "win.adjust-layer::${t.name}")
        }
        submenu(tr("Direkt auf die Ebene anwenden")) {
            for (t in AdjustmentType.entries) if (t != AdjustmentType.COLOR_LOOKUP) append(t.label, "win.adjust-direct::${t.name}")
        }
    }

    private fun filterMenu() = Menu().apply {
        section { item(tr("Filtergalerie …"), "filter-gallery") }
        for ((group, specs) in FilterSpecs.withIndex().groupBy { it.value.group }) {
            submenu(group) { for ((i, s) in specs) append(s.label, "win.filter::$i") }
        }
    }

    // ------------------------------------------------------------ Aktionen

    private fun action(name: String, accels: Array<String> = emptyArray(), run: () -> Unit) {
        val a = SimpleAction(name, null)
        a.onActivate { _ -> run() }
        window.addAction(a)
        actions[name] = a
        if (accels.isNotEmpty()) app.adw.setAccelsForAction("win.$name", accels)
    }

    /** Ein/Aus-Aktion (Häkchen im Menü). */
    private fun toggleAction(name: String, accels: Array<String> = emptyArray(), initial: Boolean = false, run: (Boolean) -> Unit) {
        val a = SimpleAction.stateful(name, null, org.gnome.glib.Variant.boolean_(initial))
        a.onActivate { _ ->
            val on = !(a.state?.getBoolean() ?: false)
            a.state = org.gnome.glib.Variant.boolean_(on)
            run(on)
        }
        window.addAction(a)
        actions[name] = a
        if (accels.isNotEmpty()) app.adw.setAccelsForAction("win.$name", accels)
    }

    // Farbproof: Druck simulieren; sonst nur Dokumentprofil → Bildschirm (sRGB), falls nötig
    private var proofOn = false
    private var proofProfileName: String? = null

    private fun updateProof() {
        val s = session ?: return
        val on = proofOn; val cond = Settings.proofCondition; val paper = Settings.proofSimulatePaper
        Engine.call({
            val prof = s.doc.colorProfile
            val isSrgb = prof.bytes.contentEquals(de.photographics.core.color.IccProfiles.sRGB.bytes)
            when {
                on -> de.photographics.core.color.SoftProof(cond, paper, if (isSrgb) null else prof)
                isSrgb -> null
                else -> de.photographics.core.color.SoftProof.display(prof)
            }
        }) { r -> if (session === s) { canvas.proofIsDisplay = !on; canvas.proof = r.getOrNull() } }
        title.subtitle = title.subtitle
    }

    /** Aktion mit Textparameter (für Menüeinträge wie „win.filter::3“). */
    private fun paramAction(name: String, run: (String) -> Unit) {
        val a = SimpleAction(name, org.gnome.glib.VariantType("s"))
        a.onActivate { v -> v?.getString(null)?.let(run) }
        window.addAction(a)
        actions[name] = a
    }

    private fun setupActions() {
        action("new", arrayOf("<Control>n")) { Dialogs.newDocument(window) { w, h, t, dpi -> newDocument(w, h, t, dpi) } }
        action("open", arrayOf("<Control>o")) { chooseOpen() }
        action("place") { choosePlace() }
        action("save", arrayOf("<Control>s")) { save(false) }
        action("save-as", arrayOf("<Control><Shift>s")) { save(true) }
        action("export", arrayOf("<Control><Shift>e")) { chooseExport() }
        action("batch-export") { ExportDialog.batch(window, app.openImages(), ::toast) }
        action("batch-action") { BatchActionDialog.show(window, null, app.openImages(), ::toast) }
        action("show-actions", arrayOf("<Alt>F9")) { tabs2.visibleChildName = "actions" }
        // Während des Transformierens nimmt Strg+Z die Transformation zurück
        action("undo", arrayOf("<Control>z")) { if (c.transforming) c.cancel() else if (!props.open) c.edit(null) { it.undo() } }
        action("redo", arrayOf("<Control><Shift>z", "<Control>y")) { if (c.transforming) c.cancelTransform() else if (!props.open) c.edit(null) { it.redo() } }
        action("zoom-in", arrayOf("<Control>plus", "<Control>equal", "<Control>KP_Add")) { canvas.zoomIn() }
        action("zoom-out", arrayOf("<Control>minus", "<Control>KP_Subtract")) { canvas.zoomOut() }
        action("zoom-fit", arrayOf("<Control>0")) { canvas.fit() }
        action("zoom-100", arrayOf("<Control>1")) { canvas.setZoom(1.0) }
        action("toggle-sidebar", arrayOf("F7")) { split.showSidebar = !split.showSidebar }
        action("print", arrayOf("<Control>p")) { showPrint(null) }
        action("ai-models") { de.photographics.gnome.ai.AiDialog.show(window) }
        action("settings", arrayOf("<Control>comma")) { SettingsDialog.show(window) { updateProof(); applySidebarMode() } }
        toggleAction("proof", arrayOf("<Control>y")) { on -> proofOn = on; updateProof() }
        toggleAction("rulers", arrayOf("<Control>r"), Settings.showRulers) { on -> Settings.showRulers = on; showRulers(on) }
        toggleAction("guides", arrayOf("<Control>semicolon"), Settings.showGuides) { on -> Settings.showGuides = on; canvas.queueDraw() }
        toggleAction("snap", arrayOf("<Control><Shift>semicolon"), Settings.snap) { on -> Settings.snap = on }
        action("new-guide") { Dialogs.newGuide(window) { v, pos -> c.addGuide(v, pos) } }
        action("clear-guides") { c.edit(tr("Hilfslinien löschen")) { it.setGuides(tr("Hilfslinien löschen"), emptyList()); IntRect.EMPTY } }
        action("guide-layout") {
            state?.let { st ->
                Dialogs.guideLayout(window) { cols, rows, margin, gutter ->
                    c.edit(tr("Neues Hilfslinienlayout")) { e -> e.setGuides(tr("Neues Hilfslinienlayout"), guideLayout(st.width.toDouble(), st.height.toDouble(), cols, rows, margin, gutter)); IntRect.EMPTY }
                }
            }
        }
        toggleAction("gamut", arrayOf("<Control><Shift>y")) { on -> canvas.gamutWarning = on; if (on && !proofOn) actions["proof"]?.activate(null) }
        toggleAction("proof-paper", initial = Settings.proofSimulatePaper) { on -> Settings.proofSimulatePaper = on; updateProof() }
        val cond = SimpleAction.stateful("proof-condition", org.gnome.glib.VariantType("s"), org.gnome.glib.Variant.string(Settings.proofCondition.name))
        cond.onActivate { v ->
            val n = v?.getString(null) ?: return@onActivate
            cond.state = org.gnome.glib.Variant.string(n)
            de.photographics.core.color.ProofCondition.entries.firstOrNull { it.name == n }?.let { Settings.proofCondition = it }
            if (!proofOn) actions["proof"]?.activate(null) else updateProof()
        }
        window.addAction(cond); actions["proof-condition"] = cond
        action("ai-fill") {
            val m = de.photographics.gnome.ai.AiModelManager.firstReady(de.photographics.gnome.ai.AiPurpose.INPAINT)
            when {
                state?.hasSelection != true -> toast(tr("Zuerst einen Bereich auswählen."))
                m == null -> requestAiModels()
                else -> c.edit(tr("Mit KI füllen"), busy = true) { it.contentAwareFill(de.photographics.gnome.ai.OnnxInpainter(de.photographics.gnome.ai.AiModelManager, m)) ?: IntRect.EMPTY }
            }
        }
        action("close", arrayOf("<Control>w")) { window.close() }

        // Bild
        action("image-size", arrayOf("<Control><Alt>i")) {
            state?.let { st ->
                val ai = de.photographics.gnome.ai.AiModelManager.firstReady(de.photographics.gnome.ai.AiPurpose.UPSCALE)
                Dialogs.imageSize(window, st.width, st.height, st.dpi, ai?.title) { w, h, m, dpi, useAi ->
                    val up = if (useAi && ai != null && (w > st.width || h > st.height))
                        de.photographics.gnome.ai.OnnxUpscaler(de.photographics.gnome.ai.AiModelManager, ai) { p -> onMain { title.subtitle = tr("KI-Hochskalierung ({0})", ai.title) + " ${(p * 100).toInt()} %" } }
                    else null
                    c.edit(tr("Bildgröße"), busy = true) { ed -> ed.resizeImage(w, h, m, up); ed.doc.dpi = dpi; null }
                }
            }
        }
        action("canvas-size", arrayOf("<Control><Alt>c")) { state?.let { st -> Dialogs.canvasSize(window, st.width, st.height) { w, h, ax, ay -> c.edit(tr("Arbeitsfläche"), busy = true) { ed -> ed.resizeCanvas(w, h, ax, ay); null } } } }
        action("rotate-cw") { c.edit(null, busy = true) { it.rotate(true); null } }
        action("rotate-ccw") { c.edit(null, busy = true) { it.rotate(false); null } }
        action("rotate-any") { Dialogs.rotate(window) { deg -> val bg = c.opts.bgColor; c.edit(null, busy = true) { it.rotateArbitrary(deg, bg); null } } }
        action("flip-h") { c.edit(null, busy = true) { it.flip(true); null } }
        action("flip-v") { c.edit(null, busy = true) { it.flip(false); null } }
        paramAction("assign-profile") { n -> IccProfiles.Builtin.entries.firstOrNull { it.name == n }?.let { b -> c.edit(tr("Profil zuweisen")) { it.assignProfile(b.profile); null } } }
        paramAction("convert-profile") { n ->
            IccProfiles.Builtin.entries.firstOrNull { it.name == n }?.let { b -> c.edit(tr("In Profil umwandeln"), busy = true) { it.convertToProfile(b.profile, RenderingIntent.RELATIVE, true); null } }
        }
        val depth = SimpleAction.stateful("bit-depth", org.gnome.glib.VariantType("s"), org.gnome.glib.Variant.string("8"))
        depth.onActivate { v ->
            val d = v?.getString(null)?.toIntOrNull() ?: return@onActivate
            c.edit(null, busy = true) { it.setBitDepth(d); null }
        }
        window.addAction(depth); actions["bit-depth"] = depth
        // Bild › Modus › Graustufen / RGB-Farbe (Graustufen: Profil Gamma 2.2; RGB: Arbeitsfarbraum)
        val mode = SimpleAction.stateful("color-mode", org.gnome.glib.VariantType("s"), org.gnome.glib.Variant.string("rgb"))
        mode.onActivate { v ->
            when (v?.getString(null)) {
                "gray" -> if (state?.grayscale == false) c.edit(tr("Graustufen"), busy = true) { it.convertToGrayscale(IccProfiles.grayGamma22, RenderingIntent.RELATIVE, true); null }
                "rgb" -> if (state?.grayscale == true) c.edit(tr("RGB-Farbe"), busy = true) { it.convertToRgb(Settings.workingRgb.profile, RenderingIntent.RELATIVE, true); null }
            }
        }
        window.addAction(mode); actions["color-mode"] = mode
        action("flatten") { c.edit(null, busy = true) { it.flatten(); null } }

        // Ebenen
        action("new-layer", arrayOf("<Control><Shift>n")) { c.edit(null) { it.addLayer(); it.recordStep(de.photographics.core.actions.ActionStep(de.photographics.core.actions.ActionCommands.NEW_LAYER)); IntRect.EMPTY } }
        action("new-group") { c.edit(null) { it.addGroup(); IntRect.EMPTY } }
        // Mit Mehrfachauswahl wirken die Befehle auf alle ausgewählten Ebenen (wie Photoshop)
        action("group-layers", arrayOf("<Control>g")) { val ids = selectedIds(); c.edit(null) { e -> e.groupLayers(e.selectedLayers(ids)); null } }
        action("duplicate-layer") { val ids = selectedIds(); c.edit(null) { e -> e.duplicateLayers(e.selectedLayers(ids)); null } }
        action("delete-layer") { val ids = selectedIds(); c.edit(null) { e -> e.deleteLayers(e.selectedLayers(ids)); null } }
        action("merge-down", arrayOf("<Control>e")) {
            val ids = selectedIds()
            c.edit(null, busy = true) { ed -> if (!(if (ids.size > 1) ed.mergeLayers(ed.selectedLayers(ids)) else ed.mergeDown())) toastLater(tr("Nichts zum Zusammenfügen.")); null }
        }
        action("layer-up", arrayOf("<Control>bracketright")) { val ids = selectedIds(); c.edit(null) { e -> for (l in e.selectedLayers(ids).sortedByDescending { e.doc.allLayers().indexOf(it) }) e.moveLayer(l, true); null } }
        action("layer-down", arrayOf("<Control>bracketleft")) { val ids = selectedIds(); c.edit(null) { e -> for (l in e.selectedLayers(ids).sortedBy { e.doc.allLayers().indexOf(it) }) e.moveLayer(l, false); null } }
        action("layer-front", arrayOf("<Control><Shift>bracketright")) { val ids = selectedIds(); c.edit(null) { e -> val ls = e.selectedLayers(ids); val p = e.doc.parentOf(ls.first()); e.moveLayersTo(ls, p, p.children.size); null } }
        action("layer-back", arrayOf("<Control><Shift>bracketleft")) { val ids = selectedIds(); c.edit(null) { e -> val ls = e.selectedLayers(ids); e.moveLayersTo(ls, e.doc.parentOf(ls.first()), 0); null } }
        // Alt+[ / Alt+]: nächste Ebene darunter/darüber auswählen
        action("select-layer-above", arrayOf("<Alt>bracketright")) { stepLayer(-1) }
        action("select-layer-below", arrayOf("<Alt>bracketleft")) { stepLayer(1) }
        // Wie Photoshop: nach dem Anlegen wird auf der Maske gemalt
        action("add-mask") { c.edit(null) { it.addMask(false); null }; c.setOptions { it.copy(paintTarget = PaintTarget.MASK) } }
        action("add-mask-selection") { c.edit(null) { it.addMask(true); null }; c.setOptions { it.copy(paintTarget = PaintTarget.MASK) } }
        action("delete-mask") { c.setOptions { it.copy(paintTarget = PaintTarget.PIXELS) }; c.edit(null) { it.deleteMask(); null } }
        action("apply-mask") { c.setOptions { it.copy(paintTarget = PaintTarget.PIXELS) }; c.edit(null) { it.applyMask(); null } }
        action("vmask-reveal") { c.edit(null) { it.addVectorMask(Editor.VectorMaskKind.REVEAL_ALL); null } }
        action("vmask-hide") { c.edit(null) { it.addVectorMask(Editor.VectorMaskKind.HIDE_ALL); null } }
        action("vmask-path") {
            val p = c.currentPath()
            if (p == null || p.isEmpty) c.toastError(tr("Kein Pfad gewählt – erst im Pfade-Bedienfeld einen Pfad wählen oder zeichnen."))
            else c.edit(null) { it.addVectorMask(Editor.VectorMaskKind.CURRENT_PATH, p); null }
        }
        action("vmask-toggle") { c.edit(null) { e -> e.doc.activeLayer?.vectorMask?.let { e.setVectorMaskEnabled(!it.enabled) }; null } }
        action("vmask-rasterize") { c.edit(null) { it.rasterizeVectorMask(); null } }
        action("vmask-delete") { c.edit(null) { it.deleteVectorMask(); null } }
        action("toggle-mask") { c.edit(tr("Maske")) { e -> e.doc.activeLayer?.let { l -> l.mask?.let { m -> val on = !m.enabled; e.setProps(l, tr("Maske")) { m.enabled = on } } }; null } }
        action("toggle-clip", arrayOf("<Control><Alt>g")) { c.edit(null) { e -> e.doc.activeLayer?.let { l -> if (!e.setClipping(l, !l.clipped)) toastLater(tr("Diese Ebene kann keine Schnittmaske bilden.")) }; null } }
        action("smart") { val ids = selectedIds(); c.edit(null, busy = true) { e -> if (e.convertToSmartObject(e.selectedLayers(ids)) == null) toastLater(tr("Nichts Sichtbares zum Umwandeln.")); null } }
        action("smart-replace") { chooseReplaceContents() }
        action("smart-edit") { state?.active?.takeIf { it.kind == LayerRow.Kind.SMART }?.let { editSmartContents(it.id) } }
        action("smart-copy") { c.edit(null) { e -> (e.doc.activeLayer as? de.photographics.core.doc.SmartLayer)?.let { e.duplicateSmartObject(it) }; null } }
        action("smart-layers") { c.edit(null, busy = true) { e -> (e.doc.activeLayer as? de.photographics.core.doc.SmartLayer)?.let { if (!e.convertSmartToLayers(it)) toastLater(tr("Nur möglich, solange das Smartobjekt unverzerrt in Originalgröße liegt und keine Smartfilter hat – sonst Rastern.")) }; null } }
        action("smart-export") { exportSmartContents() }
        action("smart-reset") { c.edit(null) { e -> (e.doc.activeLayer as? de.photographics.core.doc.SmartLayer)?.let { e.resetSmartTransform(it) }; null } }
        action("rasterize") { c.edit(null) { e -> e.doc.activeLayer?.let { e.rasterize(it) }; null } }
        action("rasterize-style") { c.edit(null) { e -> if (e.doc.activeLayer?.let { e.rasterizeStyle(it) } != true) toastLater(tr("Die Ebene hat keinen sichtbaren Ebenenstil.")); null } }
        action("layer-style") {
            state?.active?.let { row ->
                c.startEffects(row.id) { fx ->
                    styleDialog = LayerStyleDialog(window, fx, onPreview = { c.previewEffects(row.id, it) }, onFinish = { c.finishEffects(row.id, it) }, onCompare = { c.compare(it) }).also { it.present() }
                }
            }
        }
        action("layer-blending") {
            state?.active?.let { row ->
                c.startBlendIf(row.id) { br, adv ->
                    BlendIfDialog(window, br, onPreview = { c.previewBlendIf(row.id, it) }, onFinish = { c.finishBlendIf(row.id, it) },
                        advanced = adv, onAdvanced = { ko, ix, cl -> c.previewBlendOptions(row.id, ko, ix, cl) }).present()
                }
            }
        }
        action("layer-props") {
            state?.active?.let { row ->
                Dialogs.layerProps(window, row) { n, op, fill, bl, lock ->
                    c.edit(tr("Ebeneneigenschaften")) { e ->
                        e.doc.findLayer(row.id)?.let { l -> e.setProps(l, tr("Ebeneneigenschaften")) { name = n; opacity = op; fillOpacity = fill; blendMode = bl; lockTransparency = lock } }
                        null
                    }
                }
            }
        }

        // Auswahl
        action("select-all", arrayOf("<Control>a")) { c.edit(null) { it.selectAll(); IntRect.EMPTY } }
        action("deselect", arrayOf("<Control>d")) { c.edit(null) { it.deselect(); IntRect.EMPTY } }
        action("invert-selection", arrayOf("<Control><Shift>i")) { c.edit(null) { it.invertSelection(); IntRect.EMPTY } }
        action("feather", arrayOf("<Shift>F6")) { Dialogs.feather(window) { r -> c.edit(null) { it.featherSelection(r); IntRect.EMPTY } } }
        // Auswahl › Motiv (Photoshop): Hauptmotiv per KI-Modell, weiche Kanten
        action("select-subject") {
            val m = de.photographics.gnome.ai.AiModelManager.firstReady(de.photographics.gnome.ai.AiPurpose.SUBJECT)
            if (m == null) requestAiModels() else c.selectSubject(de.photographics.gnome.ai.OnnxSegmenter(de.photographics.gnome.ai.AiModelManager, m))
        }
        action("select-and-mask", arrayOf("<Control><Alt>r")) {
            c.refineStart { ok -> if (ok) { showProps(); props.showSelectAndMask(c) } else toast(tr("Zuerst eine Auswahl erstellen (z. B. Auswahl › Motiv).")) }
        }
        // Auswahl › Himmel (Photoshop)
        action("select-sky") {
            val m = de.photographics.gnome.ai.AiModelManager.firstReady(de.photographics.gnome.ai.AiPurpose.SKY)
            if (m == null) requestAiModels() else c.selectSubject(de.photographics.gnome.ai.OnnxSegmenter(de.photographics.gnome.ai.AiModelManager, m), label = tr("Himmel auswählen"))
        }
        action("color-range") {
            val s = session ?: return@action
            colorRangeDialog = ColorRangeDialog(window, s, c.opts.sampleAll) { src, spec ->
                c.edit(tr("Farbbereich"), busy = true) { it.colorRangeSelection(src, spec); IntRect.EMPTY }
            }.also { it.present() }
        }
        paramAction("modify-selection") { name ->
            val kind = de.photographics.core.selection.SelectionModifyKind.valueOf(name)
            if (state?.hasSelection != true) { toast(tr("Zuerst einen Bereich auswählen.")); return@paramAction }
            Dialogs.modifySelection(window, kind) { amount, atCanvas -> c.edit(kind.label, busy = true) { it.modifySelection(kind, amount, atCanvas); IntRect.EMPTY } }
        }
        // Strg+J wie Photoshop: Auswahl in neue Ebene, ohne Auswahl die Ebene(n) duplizieren
        action("layer-via-copy", arrayOf("<Control>j")) {
            val ids = selectedIds()
            c.edit(null) { e -> if (ids.size > 1) e.duplicateLayers(e.selectedLayers(ids)) else e.layerViaCopy(); null }
        }
        action("layer-via-cut", arrayOf("<Control><Shift>j")) { c.edit(null) { it.layerViaCut(); null } }
        // Strg+Eingabe wie Photoshop: gewählten Pfad (sonst den Arbeitspfad) als Auswahl laden
        action("path-to-selection", arrayOf("<Control>Return", "<Control>KP_Enter")) {
            val st = state ?: return@action
            val p = (if (c.selectedPath >= 0) st.paths.getOrNull(c.selectedPath)?.path else st.workPath) ?: st.shapePath ?: return@action
            val op = c.opts.selectionOp; val f = c.opts.feather
            c.edit(tr("Pfad als Auswahl laden")) { it.selectionFromPath(p, op, f); IntRect.EMPTY }
        }
        action("copy", arrayOf("<Control>c")) { copy(merged = false, cut = false) }
        action("copy-merged", arrayOf("<Control><Shift>c")) { copy(merged = true, cut = false) }
        action("cut", arrayOf("<Control>x")) { copy(merged = false, cut = true) }
        action("paste", arrayOf("<Control>v")) { paste(false) }
        action("paste-in-place", arrayOf("<Control><Shift>v")) { paste(true) }
        action("fill", arrayOf("<Shift>F5")) {
            Dialogs.fill(window, c.opts.color) { content, custom, mode, opacity, keep ->
                if (content == de.photographics.core.editor.FillContent.CONTENT_AWARE) actions["content-fill"]?.activate(null)
                else {
                    val col = content.color(c.opts.color, c.opts.bgColor, custom) ?: return@fill
                    c.edit(tr("Fläche füllen"), busy = true) { it.fillArea(col, mode, opacity, keep) ?: run { toastLater(tr("Nur auf Pixelebenen möglich.")); IntRect.EMPTY } }
                }
            }
        }
        action("fill-fg", arrayOf("<Alt>BackSpace")) { val col = c.opts.color; c.edit(null) { it.fillSelection(col) ?: IntRect.EMPTY } }
        action("fill-bg", arrayOf("<Control>BackSpace")) { val col = c.opts.bgColor; c.edit(null) { it.fillSelection(col) ?: IntRect.EMPTY } }
        action("clear-selection") { c.edit(null) { it.clearSelection() ?: IntRect.EMPTY } }
        action("retouch-layers") { if (session != null) Retouch.show(window, c) }
        action("content-fill", arrayOf("<Shift>BackSpace")) {
            if (state?.hasSelection != true) toast(tr("Zuerst einen Bereich auswählen."))
            else c.edit(tr("Inhaltsbasiert füllen"), busy = true) { it.contentAwareFill() ?: run { toastLater(tr("Nur auf Pixelebenen möglich.")); IntRect.EMPTY } }
        }

        // Korrekturen und Filter
        paramAction("fill-layer") { n -> c.addFill(n == "gradient", ::openFill) }
        paramAction("adjust-layer") { n -> AdjustmentType.entries.firstOrNull { it.name == n }?.let { t -> c.addAdjustment(t, ::openAdjustment) } }
        // Auf einem Smartobjekt werden Filter und direkte Korrekturen zu Smartfiltern (bleiben nachregelbar)
        paramAction("adjust-direct") { n -> AdjustmentType.entries.firstOrNull { it.name == n }?.let { t ->
            c.filterTarget { smart -> showProps(); if (smart == null) props.showDirectAdjustment(t, c) else props.showSmartFilter(de.photographics.core.filters.FilterCatalog.adjustment(t), c, smart, -1, null) }
        } }
        paramAction("filter") { n -> n.toIntOrNull()?.let { FilterSpecs.getOrNull(it) }?.let { spec ->
            c.filterTarget { smart -> showProps(); if (smart == null) props.showFilter(spec, c) else props.showSmartFilter(spec, c, smart, -1, null) }
        } }
        action("filter-gallery") { openGallery(null, -1) }
        action("levels", arrayOf("<Control>l")) { c.addAdjustment(AdjustmentType.LEVELS, ::openAdjustment) }
        action("curves", arrayOf("<Control>m")) { c.addAdjustment(AdjustmentType.CURVES, ::openAdjustment) }
        action("hue-sat", arrayOf("<Control>u")) { c.addAdjustment(AdjustmentType.HUE_SATURATION, ::openAdjustment) }
        action("color-balance", arrayOf("<Control>b")) { c.addAdjustment(AdjustmentType.COLOR_BALANCE, ::openAdjustment) }
        action("invert", arrayOf("<Control>i")) { c.filterTarget { smart ->
            if (smart == null) { c.filterPreview(AdjustmentFilter(AdjustmentType.INVERT.createDefault())); c.filterFinish(true, AdjustmentType.INVERT.label, de.photographics.core.actions.ActionCommands.adjustStep(AdjustmentType.INVERT.createDefault())) }
            else c.smartFilterChange(smart) { ed, l -> ed.addSmartFilter(l, de.photographics.core.doc.SmartFilter("adjust:INVERT")) }
        } }
        action("transform", arrayOf("<Control>t")) { c.setOptions { it.copy(tool = Tool.TRANSFORM) } }
    }

    private fun toastLater(msg: String) = onMain { toast(msg) }

    /** Füllung und Kontur einer Formebene (Doppelklick im Ebenenbedienfeld). */
    private fun editShape(id: Int) {
        val s = session ?: return
        Engine.call({ (s.doc.findLayer(id) as? de.photographics.core.doc.ShapeLayer)?.let { it.fill to it.stroke } }) { r ->
            val (fill, stroke) = r.getOrNull() ?: return@call
            Dialogs.shapeStyle(window, fill, stroke) { f, st ->
                c.edit(tr("Formeigenschaften")) { e -> (e.doc.findLayer(id) as? de.photographics.core.doc.ShapeLayer)?.let { e.setShapeStyle(it, f, st) }; null }
            }
        }
    }

    // ------------------------------------------------------------ Zwischenablage

    /** Kopieren/Ausschneiden: in die eigene Zwischenablage und als Bild in die von GNOME. */
    private fun copy(merged: Boolean, cut: Boolean) {
        val block: (Editor) -> IntRect? = { ed ->
            val clip = if (cut) ed.cut() else ed.copy(merged)
            if (clip == null) { toastLater(tr("Kein Pixel ausgewählt.")); IntRect.EMPTY }
            else {
                de.photographics.core.editor.Clipboard.clip = clip
                // Für andere Programme (sehr große Ausschnitte nur intern; Testläufe lassen die Zwischenablage in Ruhe)
                if (clip.rect.width.toLong() * clip.rect.height <= 50_000_000L && System.getenv("PG_SCREENSHOT") == null) {
                    val bytes = CanvasView.toBytes(clip.pixels())
                    onMain { runCatching { window.clipboard.setTexture(MemoryTexture(clip.rect.width, clip.rect.height, MemoryFormat.B8G8R8A8, bytes, clip.rect.width * 4L)) } }
                }
                if (cut) null else IntRect.EMPTY
            }
        }
        if (cut) c.edit(tr("Ausschneiden"), block = block) else c.query(block)
    }

    /** Einfügen: eigene Pixel (mit Lage) oder ein Bild aus einem anderen Programm. */
    private fun paste(inPlace: Boolean) {
        val cb = window.clipboard
        val foreign = !cb.isLocal && cb.formats?.containGtype(Texture.getType()) == true
        if (!foreign) { pasteClip(null, inPlace); return }
        cb.readTextureAsync(null) { res ->
            val tex = runCatching { cb.readTextureFinish(res) }.getOrNull()
            if (tex == null) { pasteClip(null, inPlace); return@readTextureAsync }
            val d = org.gnome.gdk.TextureDownloader(tex)
            d.format = MemoryFormat.B8G8R8A8
            val stride = org.javagi.base.Out(0L)
            val bytes = d.downloadBytes(stride) ?: return@readTextureAsync
            val w = tex.width; val h = tex.height; val st = (stride.get() ?: (w * 4L)).toInt()
            val px = IntArray(w * h)
            val bb = java.nio.ByteBuffer.wrap(bytes).order(java.nio.ByteOrder.LITTLE_ENDIAN)
            for (y in 0 until h) for (x in 0 until w) px[y * w + x] = bb.getInt(y * st + x * 4)
            pasteClip(w to h to px, inPlace)
        }
    }

    private fun pasteClip(foreign: Pair<Pair<Int, Int>, IntArray>?, inPlace: Boolean) {
        val view = canvas.liveView().region
        c.edit(tr("Einfügen")) { ed ->
            val clip = foreign?.let { (size, px) ->
                val (w, h) = size
                val g = de.photographics.core.image.TileGrid(w, h)
                g.writeRect(IntRect.ofSize(w, h), px)
                de.photographics.core.editor.PixelClip(g, IntRect.ofSize(w, h))
            } ?: de.photographics.core.editor.Clipboard.clip ?: run { toastLater(tr("Die Zwischenablage ist leer.")); return@edit IntRect.EMPTY }
            ed.paste(clip, inPlace && foreign == null, view)
        }
    }

    /** Spalten/Zeilen mit Rand und Abstand (wie Photoshops „Neues Hilfslinienlayout“). */
    private fun guideLayout(w: Double, h: Double, cols: Int, rows: Int, margin: Double, gutter: Double): List<de.photographics.core.doc.Guide> {
        val out = ArrayList<de.photographics.core.doc.Guide>()
        fun axis(len: Double, n: Int, vertical: Boolean) {
            val inner = len - 2 * margin
            if (inner <= 0 || n < 1) return
            val cell = (inner - gutter * (n - 1)) / n
            if (margin > 0) { out += de.photographics.core.doc.Guide(vertical, margin); out += de.photographics.core.doc.Guide(vertical, len - margin) }
            for (i in 1 until n) {
                val p = margin + i * cell + (i - 1) * gutter
                out += de.photographics.core.doc.Guide(vertical, p)
                if (gutter > 0) out += de.photographics.core.doc.Guide(vertical, p + gutter)
            }
        }
        axis(w, cols, true); axis(h, rows, false)
        return out.distinct()
    }

    private fun showProps() {
        // × übernimmt (wie das Schließen von Photoshops Eigenschaften); Abbrechen steht im Fenster
        val w = propsWindow ?: FloatingPanel.create(window, tr("Eigenschaften"), props.widget) { if (props.open) props.close(true) }.also { w -> propsWindow = w; props.titleChanged = { t -> w.title = t } }
        w.present()
    }

    /** Zeichen- und Absatzbedienfeld in der Seitenleiste zeigen. */
    private fun showTextPanel() {
        if (textPage.firstChild == null) {
            val head = Box(Orientation.HORIZONTAL, 6).apply { marginStart = 12; marginEnd = 6; marginTop = 8 }
            head.append(org.gnome.gtk.Label(tr("Zeichen und Absatz")).apply { addCssClass("heading"); hexpand = true; xalign = 0f })
            head.append(org.gnome.gtk.Button().apply { iconName = "window-close-symbolic"; addCssClass("flat"); tooltipText = tr("Schließen"); onClicked { sideStack.visibleChildName = "layers" } })
            textPage.append(head)
            textPage.append(textControls.panel())
        }
        textControls.refresh()
        sideStack.visibleChildName = "text"; split.showSidebar = true
    }

    override fun textChanged() {
        textControls.refresh()
        if (c.text.editing) { im.focusIn() } else { im.reset(); im.focusOut() }
    }

    // ------------------------------------------------------------ Texteingabe

    /**
     * Tasten während der Textbearbeitung: vor allen Kürzeln (Capture-Phase), über die
     * Eingabemethode (tote Tasten, Compose). Eingabefelder (Größe, Suche …) behalten ihre Tasten.
     */
    private fun setupTextKeys() {
        im.setClientWidget(canvas)
        im.onCommit { str -> c.text.insert(str) }
        val k = EventControllerKey()
        k.propagationPhase = PropagationPhase.CAPTURE
        k.onKeyPressed { keyval, _, mods -> textKey(k, keyval, mods) }
        window.addController(k)
    }

    private fun focusInField(): Boolean {
        val f = window.focus ?: return false
        return f is org.gnome.gtk.Text || f is org.gnome.gtk.TextView || f is org.gnome.gtk.Editable
    }

    private fun textKey(k: EventControllerKey, keyval: Int, mods: Set<ModifierType>): Boolean {
        val t = c.text
        if (!t.editing || focusInField()) return false
        val ctrl = ModifierType.CONTROL_MASK in mods; val shift = ModifierType.SHIFT_MASK in mods; val alt = ModifierType.ALT_MASK in mods
        when (keyval) {
            org.gnome.gdk.Gdk.KEY_Escape -> { t.finish(false); return true }
            org.gnome.gdk.Gdk.KEY_KP_Enter -> { t.finish(true); return true }
            org.gnome.gdk.Gdk.KEY_Return -> { if (ctrl) t.finish(true) else t.insert(if (shift) de.photographics.core.text.RichText.LINE_BREAK.toString() else "\n"); return true }
            org.gnome.gdk.Gdk.KEY_BackSpace -> { t.deleteBackward(ctrl); return true }
            org.gnome.gdk.Gdk.KEY_Delete, org.gnome.gdk.Gdk.KEY_KP_Delete -> { t.deleteForward(ctrl); return true }
            org.gnome.gdk.Gdk.KEY_Left, org.gnome.gdk.Gdk.KEY_Right -> {
                val dir = if (keyval == org.gnome.gdk.Gdk.KEY_Left) -1 else 1
                // Alt: Laufweite (mit Markierung) bzw. Unterschneidung (am Cursor) in Schritten von 20/1000 (Photoshop)
                if (alt) { val d = dir * (if (ctrl) 100 else 20); t.applyChar { if (t.edit?.hasSelection == true) it.copy(tracking = it.tracking + d) else it.copy(manualKern = it.manualKern + d) }; return true }
                t.moveHorizontal(dir, ctrl, shift); return true
            }
            org.gnome.gdk.Gdk.KEY_Up, org.gnome.gdk.Gdk.KEY_Down -> {
                if (alt) { val d = if (keyval == org.gnome.gdk.Gdk.KEY_Up) -2f else 2f; t.applyChar { cs -> cs.copy(leading = (cs.leading ?: cs.size * 1.2f) + d) }; return true }
                t.moveVertical(if (keyval == org.gnome.gdk.Gdk.KEY_Up) -1 else 1, shift); return true
            }
            org.gnome.gdk.Gdk.KEY_Home, org.gnome.gdk.Gdk.KEY_End -> { t.moveLineEdge(keyval == org.gnome.gdk.Gdk.KEY_End, ctrl, shift); return true }
            org.gnome.gdk.Gdk.KEY_Tab -> { t.insert("\t"); return true }
        }
        if (ctrl) {
            val ch = org.gnome.gdk.Gdk.keyvalToUnicode(org.gnome.gdk.Gdk.keyvalToLower(keyval)).toChar()
            if (!shift) when (ch) {
                'a' -> { t.selectAll(); return true }
                'c' -> { t.selectedText()?.let { window.clipboard.setText(it) }; return true }
                'x' -> { t.selectedText()?.let { window.clipboard.setText(it); t.deleteBackward(false) }; return true }
                'v' -> {
                    val cb = window.clipboard
                    cb.readTextAsync(null) { res -> runCatching { cb.readTextFinish(res) }.getOrNull()?.let { s -> onMain { c.text.insert(s.replace("\r\n", "\n")) } } }
                    return true
                }
                // Während der Bearbeitung kein Rückgängig im Dokument (die Ebene ist noch offen)
                'z', 'y' -> return true
                '+', '=', '-', '0', '1' -> return false
            } else when (ch) {
                'b' -> { t.applyChar { it.copy(fauxBold = !it.fauxBold) }; return true }
                'i' -> { t.applyChar { it.copy(fauxItalic = !it.fauxItalic) }; return true }
                'u' -> { t.applyChar { it.copy(underline = !it.underline) }; return true }
                'k' -> { t.applyChar { it.copy(caps = if (it.caps == de.photographics.core.text.Caps.ALL) de.photographics.core.text.Caps.NORMAL else de.photographics.core.text.Caps.ALL) }; return true }
                'h' -> { t.applyChar { it.copy(caps = if (it.caps == de.photographics.core.text.Caps.SMALL) de.photographics.core.text.Caps.NORMAL else de.photographics.core.text.Caps.SMALL) }; return true }
                'l' -> { t.applyPara { it.copy(align = de.photographics.core.text.ParaAlign.LEFT) }; return true }
                'c' -> { t.applyPara { it.copy(align = de.photographics.core.text.ParaAlign.CENTER) }; return true }
                'r' -> { t.applyPara { it.copy(align = de.photographics.core.text.ParaAlign.RIGHT) }; return true }
                'j' -> { t.applyPara { it.copy(align = de.photographics.core.text.ParaAlign.JUSTIFY_LEFT) }; return true }
                'f' -> { t.applyPara { it.copy(align = de.photographics.core.text.ParaAlign.JUSTIFY_ALL) }; return true }
                '>', '.', ':' -> { val d = (state?.dpi ?: 72f) / 72f * 2f; t.applyChar { it.copy(size = it.size + d) }; return true }
                '<', ',', ';' -> { val d = (state?.dpi ?: 72f) / 72f * 2f; t.applyChar { it.copy(size = (it.size - d).coerceAtLeast(1f)) }; return true }
            }
            // Andere Befehle (Speichern …): Text vorher übernehmen
            t.finish(true)
            return false
        }
        if (alt) return false
        k.currentEvent?.let { ev -> if (im.filterKeypress(ev)) return true }
        val u = org.gnome.gdk.Gdk.keyvalToUnicode(keyval)
        if (u >= 32) { t.insert(String(Character.toChars(u))); return true }
        return true
    }

    private fun openFill(id: Int, f: de.photographics.core.doc.Fill) {
        showProps()
        props.showFill(id, f, c)
    }

    private fun openAdjustment(id: Int, a: de.photographics.core.adjust.Adjustment, h: IntArray?) {
        showProps()
        props.showAdjustment(id, a, h, c)
    }

    /** Pinselauswahl wie Photoshops Rechtsklick-Menü: Größe, Härte, Vorgaben – direkt am Zeiger. */
    private fun brushPicker(x: Double, y: Double) {
        val o = c.opts.brush
        val pop = org.gnome.gtk.Popover()
        val box = Box(Orientation.VERTICAL, 6).apply { marginStart = 8; marginEnd = 8; marginTop = 8; marginBottom = 8; setSizeRequest(280, -1) }
        fun slider(label: String, min: Double, max: Double, v: Double, log: Boolean, set: (Double) -> Unit) {
            val row = Box(Orientation.HORIZONTAL, 6)
            row.append(org.gnome.gtk.Label(label).apply { xalign = 0f; hexpand = true; addCssClass("dim-label") })
            val value = org.gnome.gtk.Label("").apply { addCssClass("numeric") }
            row.append(value)
            box.append(row)
            // Größe logarithmisch: feine Schritte bei kleinen Pinseln, schnell bei großen
            val sc = org.gnome.gtk.Scale.withRange(Orientation.HORIZONTAL, if (log) kotlin.math.ln(min) else min, if (log) kotlin.math.ln(max) else max, if (log) 0.01 else 1.0)
            sc.drawValue = false
            sc.value = if (log) kotlin.math.ln(v) else v
            fun show() { val real = if (log) kotlin.math.exp(sc.value) else sc.value; value.label = if (log) "${real.toInt()} px" else "${real.toInt()} %"; real.let(set) }
            value.label = if (log) "${v.toInt()} px" else "${v.toInt()} %"
            sc.onValueChanged { show() }
            box.append(sc)
        }
        slider(tr("Größe"), 1.0, 5000.0, o.size.toDouble(), true) { v -> c.setOptions { it.copy(brush = it.brush.copy(size = v.toFloat())) } }
        slider(tr("Härte"), 0.0, 100.0, o.hardness * 100.0, false) { v -> c.setOptions { it.copy(brush = it.brush.copy(hardness = (v / 100).toFloat())) } }
        box.append(org.gnome.gtk.Separator(Orientation.HORIZONTAL))
        val flow = org.gnome.gtk.FlowBox().apply { selectionMode = org.gnome.gtk.SelectionMode.NONE; maxChildrenPerLine = 2; minChildrenPerLine = 2; homogeneous = true }
        val own = Settings.userBrushes()
        for (p in own + de.photographics.core.tools.BrushPresets.builtin) flow.append(Button.withLabel(p.name).apply {
            addCssClass("flat")
            if (p in own) { addCssClass("accent"); tooltipText = tr("Eigene Vorgabe – Rechtsklick: löschen") }
            onClicked { c.setOptions { it.copy(brush = if (p.keepSize) p.settings.copy(size = it.brush.size) else p.settings) }; pop.popdown() }
            if (p in own) addController(org.gnome.gtk.GestureClick().apply {
                button = 3
                onPressed { _, _, _ -> Settings.deleteBrush(p.name); options.rebuild(); options.update(c.opts, state?.active?.hasMask == true); pop.popdown() }
            })
        })
        box.append(flow)
        box.append(Button.withLabel(tr("Als Vorgabe speichern …")).apply {
            onClicked {
                pop.popdown()
                val entry = org.gnome.gtk.Entry().apply { placeholderText = tr("Name"); activatesDefault = true }
                val d = AlertDialog(tr("Pinselvorgabe speichern"), null)
                d.extraChild = entry
                d.addResponse("cancel", tr("Abbrechen")); d.addResponse("ok", tr("Speichern"))
                d.setResponseAppearance("ok", ResponseAppearance.SUGGESTED); d.defaultResponse = "ok"; d.closeResponse = "cancel"
                d.onResponse(null) { r ->
                    val n = entry.text.trim()
                    if (r == "ok" && n.isNotEmpty()) { Settings.saveBrush(n, c.opts.brush); options.rebuild(); options.update(c.opts, state?.active?.hasMask == true); toast(tr("Vorgabe „{0}“ gespeichert", n)) }
                }
                d.present(window)
            }
        })
        pop.child = box
        pop.setParent(canvas)
        pop.setPointingTo(org.gnome.gdk.Rectangle(x.toInt(), y.toInt(), 1, 1))
        pop.onClosed { onMain { pop.unparent() } }
        pop.popup()
    }

    /** Aktive Ebene in der Liste um [d] Zeilen wechseln (−1 = darüber). */
    private fun stepLayer(d: Int) {
        val rows = state?.layers ?: return
        val i = rows.indexOfFirst { it.active }
        val n = rows.getOrNull((i + d).coerceIn(0, rows.size - 1)) ?: return
        c.query { e -> e.doc.findLayer(n.id)?.let { e.setActive(it) }; IntRect.EMPTY }
    }

    override fun requestAiModels() {
        toast(tr("Zuerst ein KI-Modell laden."))
        de.photographics.gnome.ai.AiDialog.show(window)
    }

    override fun editText(layerId: Int, style: TextStyle) {
        showProps()
        props.showText(style, c, window)
    }

    private fun updateActions() {
        val s = state
        val has = s != null
        for (a in actions.values) a.enabled = has
        for (n in listOf("new", "open", "close", "ai-models", "settings")) actions[n]?.enabled = true
        actions["undo"]?.enabled = s?.canUndo == true
        actions["redo"]?.enabled = s?.canRedo == true
        val a = s?.active
        actions["cut"]?.enabled = a?.kind == LayerRow.Kind.PIXEL
        actions["layer-via-cut"]?.enabled = a?.kind == LayerRow.Kind.PIXEL && s.hasSelection
        actions["delete-layer"]?.enabled = a != null && s.layers.size > 1
        actions["merge-down"]?.enabled = a != null
        for (n in listOf("duplicate-layer", "layer-up", "layer-down", "layer-props", "toggle-clip")) actions[n]?.enabled = a != null
        for (n in listOf("delete-mask", "apply-mask", "toggle-mask")) actions[n]?.enabled = a?.hasMask == true
        actions["add-mask"]?.enabled = a != null && !a.hasMask
        for (n in listOf("vmask-reveal", "vmask-hide", "vmask-path")) actions[n]?.enabled = a != null && a.vectorMask == null && a.kind != LayerRow.Kind.SHAPE
        for (n in listOf("vmask-toggle", "vmask-rasterize", "vmask-delete")) actions[n]?.enabled = a?.vectorMask != null
        actions["add-mask-selection"]?.enabled = a != null && !a.hasMask && s.hasSelection
        actions["smart"]?.enabled = a != null && a.kind != LayerRow.Kind.ADJUSTMENT && (a.kind != LayerRow.Kind.SMART || selectedIds().size > 1)
        for (n in listOf("smart-replace", "smart-export", "smart-reset", "smart-edit", "smart-copy", "smart-layers")) actions[n]?.enabled = a?.kind == LayerRow.Kind.SMART
        // Effekte rechnet der Compositor für Pixel-, Text-, Form- und Smartobjektebenen
        actions["layer-style"]?.enabled = a != null && a.kind != LayerRow.Kind.GROUP && a.kind != LayerRow.Kind.ADJUSTMENT
        actions["rasterize"]?.enabled = a != null && (a.kind == LayerRow.Kind.TEXT || a.kind == LayerRow.Kind.SMART || a.kind == LayerRow.Kind.FILL)
        actions["rasterize-style"]?.enabled = a != null && a.kind != LayerRow.Kind.GROUP && a.kind != LayerRow.Kind.ADJUSTMENT
        for (n in listOf("deselect", "invert-selection", "feather", "modify-selection", "fill-fg", "fill-bg", "clear-selection", "content-fill", "ai-fill")) actions[n]?.enabled = s?.hasSelection == true
        zoomLabel.sensitive = has
        for (w in docWidgets) w.visible = has
    }

    // ------------------------------------------------------------ Tastatur

    private fun setupKeys() {
        setupTextKeys()
        val keys = EventControllerKey()
        // Nach den Eingabefeldern: Buchstaben in Textfeldern kommen hier nicht an
        keys.propagationPhase = PropagationPhase.BUBBLE
        keys.onKeyPressed { keyval, _, mods -> keyPressed(keyval, mods) }
        keys.onKeyReleased { keyval, _, mods ->
            c.canvasMods = mods
            if (keyval == org.gnome.gdk.Gdk.KEY_space) canvas.panMode = false
        }
        window.addController(keys)
    }

    private fun keyPressed(keyval: Int, mods: Set<ModifierType>): Boolean {
        c.canvasMods = mods
        if (session == null) return false
        val ctrl = ModifierType.CONTROL_MASK in mods; val alt = ModifierType.ALT_MASK in mods
        val shift = ModifierType.SHIFT_MASK in mods
        when (keyval) {
            org.gnome.gdk.Gdk.KEY_space -> { canvas.panMode = true; return true }
            org.gnome.gdk.Gdk.KEY_Escape -> { if (props.open) props.close(false) else c.cancel(); return true }
            org.gnome.gdk.Gdk.KEY_Return, org.gnome.gdk.Gdk.KEY_KP_Enter -> { if (c.confirmable) { c.confirm(); return true }; return false }
            // Polygon-Lasso: letzte Ecke entfernen (wie Photoshop)
            org.gnome.gdk.Gdk.KEY_BackSpace -> { if (c.polyActive && !ctrl && !alt) { c.polyBack(); return true }; return false }
            org.gnome.gdk.Gdk.KEY_Delete -> {
                if (c.polyActive) { c.polyBack(); return true }
                if (c.deleteAnchor()) return true
                if (state?.hasSelection == true) actions["clear-selection"]?.activate(null) else actions["delete-layer"]?.activate(null); return true }
            org.gnome.gdk.Gdk.KEY_Left, org.gnome.gdk.Gdk.KEY_Right, org.gnome.gdk.Gdk.KEY_Up, org.gnome.gdk.Gdk.KEY_Down -> {
                if (c.opts.tool != Tool.MOVE) return false
                val d = if (shift) 10 else 1
                when (keyval) {
                    org.gnome.gdk.Gdk.KEY_Left -> c.nudge(-d, 0); org.gnome.gdk.Gdk.KEY_Right -> c.nudge(d, 0)
                    org.gnome.gdk.Gdk.KEY_Up -> c.nudge(0, -d); else -> c.nudge(0, d)
                }
                return true
            }
            org.gnome.gdk.Gdk.KEY_bracketleft, org.gnome.gdk.Gdk.KEY_bracketright -> if (!ctrl && !alt) {
                val up = keyval == org.gnome.gdk.Gdk.KEY_bracketright
                c.setOptions { o -> val s = o.brush.size; o.copy(brush = o.brush.copy(size = (if (up) s * 1.15f + 1 else s / 1.15f - 1).coerceIn(1f, 5000f))) }
                return true
            }
        }
        if (ctrl || alt) return false
        val ch = org.gnome.gdk.Gdk.keyvalToUnicode(keyval).toChar().lowercaseChar()
        when (ch) {
            'x' -> { swapColors(); return true }
            'd' -> { resetColors(); return true }
        }
        // Werkzeug per Buchstabe; mit Umschalt wechselt es innerhalb der Gruppe
        val tools = Tool.entries.filter { it.key == ch }
        if (tools.isNotEmpty()) {
            val cur = c.opts.tool
            val t = if (shift && cur.group == tools[0].group) cur.group.tools[(cur.group.tools.indexOf(cur) + 1) % cur.group.tools.size] else tools[0]
            c.setOptions { it.copy(tool = t) }
            return true
        }
        return false
    }

    // ------------------------------------------------------------ Farben

    private fun pickColor(background: Boolean) {
        val o = c.opts
        val cur = if (background) o.bgColor else o.color
        val d = org.gnome.gtk.ColorDialog()
        d.title = if (background) tr("Hintergrundfarbe") else tr("Vordergrundfarbe")
        d.withAlpha = false
        d.chooseRgba(window, org.gnome.gdk.RGBA(((cur shr 16) and 0xFF) / 255f, ((cur shr 8) and 0xFF) / 255f, (cur and 0xFF) / 255f, 1f), null) { res ->
            val rgba = runCatching { d.chooseRgbaFinish(res) }.getOrNull() ?: return@chooseRgba
            val v = argbOf(rgba)
            c.setOptions { if (background) it.copy(bgColor = v) else it.copy(color = v) }
        }
    }

    private fun swapColors() = c.setOptions { it.copy(color = it.bgColor, bgColor = it.color) }
    private fun resetColors() = c.setOptions { it.copy(color = 0xFF000000.toInt(), bgColor = 0xFFFFFFFF.toInt()) }

    // ------------------------------------------------------------ Controller.Ui

    override fun snapshotCompareChanged() = updateTitle()

    override fun stateChanged(st: DocState, dirty: IntRect?) {
        if (dirty == null || !dirty.isEmpty) canvas.invalidate(dirty, st)
        layers.update(st, thumbs)
        history.update(st)
        paths.update(st)
        channels.update(st)
        info.refresh()
        if (st.profileName != proofProfileName) { proofProfileName = st.profileName; updateProof() }
        if (st.active?.hasMask != true && c.opts.paintTarget == PaintTarget.MASK) c.setOptions { it.copy(paintTarget = PaintTarget.PIXELS) }
        if (st.active?.filterMask != true && c.opts.paintTarget == PaintTarget.FILTER_MASK) c.setOptions { it.copy(paintTarget = PaintTarget.PIXELS) }
        options.update(c.opts, st.active?.hasMask == true)
        updateTitle(); updateActions()
        requestThumbs()
        canvas.queueDraw()
        planAutosave(st)
    }

    // ------------------------------------------------------------ Automatische Sicherung

    /** Sicherung dieses Fensters (eigenes Verzeichnis; nach einer Wiederherstellung das alte). */
    private var recovery = Recovery(File(FileIO.recoveryDir, "w-${ProcessHandle.current().pid()}-${System.nanoTime()}"))
    private var autosaveGen = 0
    private var autosavePlannedFor = -1L
    /** Nur auf dem Engine-Thread: Änderungszähler beim letzten Sichern. */
    @Volatile private var autosavedAt = -1L

    /** Zwei Minuten nach der letzten echten Änderung sichern; gespeichert = Sicherung entfernen. */
    private fun planAutosave(st: DocState) {
        if (!st.dirty) {
            if (autosavePlannedFor != -1L) { autosaveGen++; autosavePlannedFor = -1L; autosavedAt = -1L; val r = recovery; Engine.post { r.clear() } }
            return
        }
        if (st.changes == autosavePlannedFor) return
        autosavePlannedFor = st.changes
        val gen = ++autosaveGen
        org.gnome.glib.GLib.timeoutAddOnce(AUTOSAVE_IDLE_MS) { if (gen == autosaveGen) autosaveNow() }
    }

    private fun autosaveNow() {
        val s = session ?: return
        val r = recovery
        Engine.post {
            if (!s.dirty || s.editor.history.changeCount == autosavedAt) return@post
            try {
                val f = s.file
                r.write(s.doc, s.name, f?.path, f?.let { FileIO.Format.of(it)?.name }, File(FileIO.cacheDir, "spool").apply { mkdirs() })
                autosavedAt = s.editor.history.changeCount
            } catch (e: Exception) {
                System.err.println("Automatische Sicherung fehlgeschlagen: $e")
            } catch (e: OutOfMemoryError) {
                System.err.println("Automatische Sicherung: zu wenig Speicher")
            }
        }
    }

    /** Sicherung aus einem früheren Lauf öffnen – ungespeichert, mit altem Namen und Speicherort. */
    fun openRecovery(r: Recovery, info: Recovery.Info) {
        title.subtitle = tr("Wird geöffnet …")
        busy(true)
        Engine.call({
            val doc = de.photographics.core.psd.PsdReader.read(java.io.RandomAccessFile(r.file, "r").use { f -> f.channel.map(java.nio.channels.FileChannel.MapMode.READ_ONLY, 0, f.length()) }, Settings.workingRgb.profile)
            val target = info.target?.let { File(it) }?.takeIf { it.isFile && FileIO.Format.of(it)?.layered == true }
            val s = Session(newEditor(doc), target, info.name, true)
            s.editor.history.markUnsaved()
            s to s.state()
        }) { res ->
            busy(false)
            res.onSuccess { (s, st) ->
                // Das alte Verzeichnis übernehmen: bis zum Speichern bleibt die Arbeit gesichert
                val mine = recovery
                recovery = r; autosavedAt = s.editor.history.changeCount
                Engine.post { mine.delete() }
                attach(s, st)
                toast(tr("Wiederhergestellt – noch nicht gespeichert."))
            }.onFailure { e -> updateTitle(); error(tr("Die Sicherung konnte nicht gelesen werden: {0}", e.message ?: ""), e) }
        }
    }

    private var lastColor = 0xFF000000.toInt()

    override fun optionsChanged(o: ToolOptions) {
        if (o.color != lastColor) { lastColor = o.color; swatches.used(o.color) }
        palette.update(o)
        options.update(o, state?.active?.hasMask == true)
        layers.setTarget(o.paintTarget)
        optionsBar.visible = session != null
    }

    override fun toast(msg: String) = toasts.addToast(Toast(msg).apply { timeout = 3 })

    override fun error(heading: String, e: Throwable) {
        val d = AlertDialog(heading, e.message ?: e.javaClass.simpleName)
        d.addResponse("ok", tr("OK"))
        d.present(window)
    }

    override fun busy(on: Boolean) {
        busyCount = maxOf(0, busyCount + if (on) 1 else -1)
        spinner.visible = busyCount > 0
    }

    // ------------------------------------------------------------ Ebenen

    /** Ausgewählte Ebenen im Bedienfeld (mindestens die aktive). */
    private fun selectedIds(): Set<Int> = layers.selected.ifEmpty { setOfNotNull(state?.active?.id) }
    private fun Editor.selectedLayers(ids: Set<Int>): List<Layer> = ids.mapNotNull { doc.findLayer(it) }

    /**
     * Filtergalerie: auf einer Pixelebene wie bisher; auf einem Smartobjekt als Smartfilter – neu
     * ([index] -1) oder einen vorhandenen nachregeln ([layerId], [index]).
     */
    private fun openGallery(layerId: Int?, index: Int) {
        val s = session ?: return
        fun open(source: de.photographics.core.image.TileGrid?, initial: List<de.photographics.core.filters.GalleryEffect>?, smart: Int?, base: de.photographics.core.doc.SmartFilter?) {
            FilterGallery(window, s, canvas.liveView().region, c.opts.color, c.opts.bgColor, source, initial) { chain, effects ->
                if (chain.isEmpty) return@FilterGallery
                if (smart == null) c.edit(tr("Filtergalerie"), busy = true) { ed ->
                    ed.previewFilter(chain)?.let { (tx, r) -> ed.commitFilter(tx, tr("Filtergalerie")); r } ?: IntRect.EMPTY
                } else c.smartFilterChange(smart) { ed, l ->
                    val f = (base ?: de.photographics.core.doc.SmartFilter.gallery(effects, c.opts.color, c.opts.bgColor)).copy(gallery = effects)
                    if (base == null) ed.addSmartFilter(l, f) else ed.updateSmartFilter(l, index, f)
                }
            }.present()
        }
        if (layerId != null) { c.smartFilterOf(layerId, index, { f, below -> open(below, f.gallery, layerId, f) }, withSourceBelow = true); return }
        c.filterTarget { smart ->
            if (smart == null) open(null, null, null, null)
            else Engine.call({ (s.doc.findLayer(smart) as? de.photographics.core.doc.SmartLayer)?.raster }) { r -> open(r.getOrNull(), null, smart, null) }
        }
    }

    /** Smartfilter nachregeln (Doppelklick in der Ebenenliste). */
    private fun editSmartFilter(layerId: Int, index: Int) {
        c.smartFilterOf(layerId, index, { f, _ ->
            if (f.gallery != null) { openGallery(layerId, index); return@smartFilterOf }
            val spec = de.photographics.core.filters.FilterCatalog.byId(f.filterId) ?: run { toast(tr("Dieser Filter ist in dieser Version nicht verfügbar.")); return@smartFilterOf }
            showProps(); props.showSmartFilter(spec, c, layerId, index, f)
        })
    }

    /** Fülloptionen eines Smartfilters: Mischmodus und Deckkraft. */
    private fun smartFilterBlending(layerId: Int, index: Int) {
        c.smartFilterOf(layerId, index, { f, _ ->
            val modes = BlendMode.entries.filter { it != BlendMode.PASS_THROUGH }
            val dd = org.gnome.gtk.DropDown.fromStrings(modes.map { it.label }.toTypedArray()).apply { selected = modes.indexOf(f.blendMode).coerceAtLeast(0) }
            val op = org.gnome.gtk.SpinButton.withRange(0.0, 100.0, 1.0).apply { value = (f.opacity * 100.0) }
            val box = org.gnome.gtk.Box(org.gnome.gtk.Orientation.VERTICAL, 8)
            box.append(org.gnome.gtk.Label(tr("Modus")).apply { xalign = 0f; addCssClass("dim-label") }); box.append(dd)
            box.append(org.gnome.gtk.Label(tr("Deckkraft (%)")).apply { xalign = 0f; addCssClass("dim-label") }); box.append(op)
            val d = org.gnome.adw.AlertDialog(tr("Fülloptionen: {0}", f.label), null)
            d.extraChild = box
            d.addResponse("cancel", tr("Abbrechen")); d.addResponse("ok", tr("OK"))
            d.setResponseAppearance("ok", org.gnome.adw.ResponseAppearance.SUGGESTED)
            d.defaultResponse = "ok"; d.closeResponse = "cancel"
            d.onResponse("ok") {
                val mode = modes[dd.selected]; val o = (op.value / 100.0).toFloat()
                c.smartFilterChange(layerId) { ed, l -> ed.updateSmartFilter(l, index, f.copy(blendMode = mode, opacity = o), tr("Fülloptionen")) }
            }
            d.present(window)
        })
    }

    private inner class LayerActions : LayersPanel.Actions {
        override fun select(active: Int, selected: Set<Int>) { c.query { e -> e.doc.findLayer(active)?.let { e.setActive(it) }; IntRect.EMPTY } }

        override fun setVisible(id: Int, visible: Boolean) {
            // Mehrfachauswahl: das Auge einer ausgewählten Ebene gilt für alle ausgewählten
            val ids = if (id in layers.selected) layers.selected else setOf(id)
            changeLayers(if (visible) tr("Ebene einblenden") else tr("Ebene ausblenden"), ids) { it.visible = visible }
        }

        override fun solo(id: Int) = c.edit(tr("Sichtbarkeit")) { e ->
            val all = e.doc.allLayers()
            val l = e.doc.findLayer(id) ?: return@edit IntRect.EMPTY
            // Ebenen auf dem Weg zur Wurzel bleiben sichtbar (sonst wäre die Ebene unsichtbar)
            val keep = HashSet<Layer>().apply { var p: Layer? = l; while (p != null) { add(p); p = p.parent }; if (l is de.photographics.core.doc.GroupLayer) addAll(all.filter { e.doc.isDescendant(it, l) }) }
            val before = all.associateWith { it.visible }
            val othersHidden = all.none { it !in keep && it.visible }
            // Zweites Alt+Klick: alle wieder einblenden
            val after = all.associateWith { if (othersHidden) true else it in keep }
            for ((x, v) in after) x.visible = v
            e.push(de.photographics.core.history.LambdaEntry(tr("Sichtbarkeit"), { for ((x, v) in before) x.visible = v }, { for ((x, v) in after) x.visible = v }))
            null
        }

        override fun smartFilterToggle(id: Int, index: Int) = c.smartFilterChange(id) { ed, l ->
            l.smartFilters.filters.getOrNull(index)?.let { f -> ed.updateSmartFilter(l, index, f.copy(enabled = !f.enabled), if (f.enabled) tr("Smartfilter ausblenden") else tr("Smartfilter einblenden")) }
        }
        override fun smartFiltersVisible(id: Int, visible: Boolean) = c.smartFilterChange(id) { ed, l -> ed.setSmartFiltersVisible(l, visible) }
        override fun smartFilterEdit(id: Int, index: Int) = editSmartFilter(id, index)
        override fun smartFilterBlending(id: Int, index: Int) = this@MainWindow.smartFilterBlending(id, index)
        override fun smartFilterDelete(id: Int, index: Int) = c.smartFilterChange(id) { ed, l -> ed.removeSmartFilter(l, index) }
        override fun smartFilterMove(id: Int, from: Int, to: Int) = c.smartFilterChange(id) { ed, l -> ed.moveSmartFilter(l, from, to) }
        override fun filterMask(id: Int, on: Boolean) {
            c.smartFilterChange(id) { ed, l -> ed.setFilterMask(l, on) }
            // Wie bei der Ebenenmaske: nach dem Anlegen wird auf der Filtermaske gemalt
            c.setOptions { it.copy(paintTarget = if (on) PaintTarget.FILTER_MASK else PaintTarget.PIXELS) }
        }

        override fun filterMaskOp(id: Int, op: FilterMaskOp) {
            c.smartFilterChange(id) { ed, l -> if (op == FilterMaskOp.INVERT) ed.invertFilterMask(l) else ed.filterMaskFromSelection(l) }
            c.setOptions { it.copy(paintTarget = PaintTarget.FILTER_MASK) }
        }

        override fun opacity(v: Float) = liveChange(tr("Deckkraft")) { it.opacity = v }
        override fun fill(v: Float) = liveChange(tr("Fläche")) { it.fillOpacity = v }
        override fun blend(mode: BlendMode) = changeLayers(tr("Mischmodus"), selectedIds()) { it.blendMode = mode }
        override fun lockTransparency(on: Boolean) = changeLayers(tr("Transparente Pixel fixieren"), selectedIds()) { it.lockTransparency = on }

        override fun open(row: LayerRow) {
            when (row.kind) {
                LayerRow.Kind.ADJUSTMENT -> c.openAdjustment(row.id, ::openAdjustment)
                LayerRow.Kind.TEXT -> c.editTextLayer(row.id)
                LayerRow.Kind.SHAPE -> editShape(row.id)
                LayerRow.Kind.FILL -> c.openFill(row.id, ::openFill)
                // Doppelklick auf ein Smartobjekt öffnet wie in Photoshop seinen Inhalt
                LayerRow.Kind.SMART -> editSmartContents(row.id)
                else -> actions["layer-props"]?.activate(null)
            }
        }

        override fun rename(id: Int, name: String) = c.edit(tr("Ebene umbenennen")) { e ->
            e.doc.findLayer(id)?.let { l -> e.setProps(l, tr("Ebene umbenennen")) { this.name = name } }
            IntRect.EMPTY
        }

        override fun target(id: Int, target: PaintTarget) {
            c.query { e -> e.doc.findLayer(id)?.let { e.setActive(it) }; IntRect.EMPTY }
            c.setOptions { it.copy(paintTarget = target) }
        }

        override fun toggleMaskEnabled(id: Int) = c.edit(tr("Maske")) { e ->
            e.doc.findLayer(id)?.let { l -> l.mask?.let { m -> val on = !m.enabled; e.setProps(l, if (on) tr("Maske aktivieren") else tr("Maske deaktivieren")) { m.enabled = on } } }
            null
        }

        override fun loadSelection(id: Int, mask: Boolean, op: de.photographics.core.selection.SelectionOp) = c.edit(tr("Auswahl laden"), busy = true) { e ->
            e.doc.findLayer(id)?.let { e.selectionFromLayer(it, mask, op) }
            IntRect.EMPTY
        }

        override fun toggleVectorMask(id: Int) = c.edit(null) { e ->
            e.doc.findLayer(id)?.let { l -> e.doc.activeLayer = l; l.vectorMask?.let { e.setVectorMaskEnabled(!it.enabled) } }
            null
        }

        override fun toggleExpanded(id: Int) = c.query { e ->
            (e.doc.findLayer(id) as? de.photographics.core.doc.GroupLayer)?.let { it.expanded = !it.expanded }
            IntRect.EMPTY
        }

        override fun deleteLayers(ids: List<Int>) = c.edit(null) { e -> e.deleteLayers(e.selectedLayers(ids.toSet())); null }
        override fun duplicateLayers(ids: List<Int>) = c.edit(null) { e -> e.duplicateLayers(e.selectedLayers(ids.toSet())); null }

        override fun drop(ids: List<Int>, parentId: Int, index: Int) = c.edit(tr("Ebene verschieben")) { e ->
            val parent = if (parentId == 0) e.doc.root else e.doc.findLayer(parentId) as? de.photographics.core.doc.GroupLayer ?: return@edit IntRect.EMPTY
            if (e.moveLayersTo(e.selectedLayers(ids.toSet()), parent, index)) null else IntRect.EMPTY
        }
    }

    /** Eigenschaft mehrerer Ebenen in einem Verlaufsschritt ändern. */
    private fun changeLayers(label: String, ids: Set<Int>, f: (Layer) -> Unit) = c.edit(label) { e ->
        val ls = e.selectedLayers(ids)
        val before = ls.associateWith { it.props() }
        for (l in ls) f(l)
        val after = ls.associateWith { it.props() }
        if (before != after) e.push(de.photographics.core.history.LambdaEntry(label, { for ((l, p) in before) l.applyProps(p) }, { for ((l, p) in after) l.applyProps(p) }))
        null
    }

    // Deckkraft/Fläche: live ändern, nach einer kurzen Pause als ein Verlaufsschritt festhalten
    private var liveBefore: Map<Int, Layer.Props>? = null
    private var liveCommit = 0

    private fun liveChange(label: String, f: (Layer) -> Unit) {
        val s = session ?: return
        val ids = selectedIds()
        val v = canvas.liveView()
        Engine.call({
            val ls = s.editor.selectedLayers(ids)
            if (liveBefore?.keys != ids) liveBefore = ls.associate { it.id to it.props() }
            for (l in ls) f(l)
            // Eine Ebene: über die GPU, wenn möglich
            val one = ls.singleOrNull()
            if (one != null) c.liveLayer(one, (one as? RasterLayer)?.raster?.contentBounds() ?: s.doc.bounds, v)
            one == null
        }) { r -> if (r.getOrNull() == true) state?.let { canvas.invalidate(null, it, live = true) } }
        if (liveCommit != 0) org.gnome.glib.Source.remove(liveCommit)
        liveCommit = GLib.timeoutAddOnce(400) {
            liveCommit = 0
            c.edit(null) { e ->
                val before = liveBefore ?: return@edit IntRect.EMPTY
                liveBefore = null
                val ls = before.keys.mapNotNull { e.doc.findLayer(it) }
                val after = ls.associateWith { it.props() }
                e.push(de.photographics.core.history.LambdaEntry(label, { for (l in ls) before[l.id]?.let { l.applyProps(it) } }, { for ((l, p) in after) l.applyProps(p) }))
                IntRect.EMPTY
            }
        }
    }

    /** Vorschaubilder der Rasterebenen und Masken (verkleinert, auf dem Engine-Thread). */
    private var thumbsPending = false
    private fun requestThumbs() {
        val s = session ?: return
        if (thumbsPending) return
        thumbsPending = true
        GLib.timeoutAddOnce(250) {
            Engine.call({
                val doc = s.doc
                var step = 1
                while (maxOf(doc.width, doc.height) / step > LayersPanel.THUMB * 3) step *= 2
                Compositor.prepare(doc, step)
                val r = IntRect(0, 0, (doc.width + step - 1) / step, (doc.height + step - 1) / step)
                val out = HashMap<Int, ByteArray>()
                for (l in doc.allLayers()) {
                    if (l is RasterLayer) out[l.id] = CanvasView.toBytes(maskless(l, r, step))
                    l.mask?.let { m ->
                        val mv = IntArray(r.width * r.height)
                        for (y in 0 until r.height) for (x in 0 until r.width) {
                            val v = m.grid[minOf(doc.width - 1, x * step), minOf(doc.height - 1, y * step)] and 0xFF
                            mv[y * r.width + x] = (0xFF shl 24) or (v shl 16) or (v shl 8) or v
                        }
                        out[-l.id] = CanvasView.toBytes(mv)
                    }
                    (l as? de.photographics.core.doc.SmartLayer)?.smartFilters?.mask?.let { m ->
                        val mv = IntArray(r.width * r.height)
                        for (y in 0 until r.height) for (x in 0 until r.width) {
                            val v = m.grid[minOf(doc.width - 1, x * step), minOf(doc.height - 1, y * step)] and 0xFF
                            mv[y * r.width + x] = (0xFF shl 24) or (v shl 16) or (v shl 8) or v
                        }
                        out[filterMaskKey(l.id)] = CanvasView.toBytes(mv)
                    }
                }
                out to r
            }) { res ->
                thumbsPending = false
                val (map, r) = res.getOrNull() ?: return@call
                if (session !== s) return@call
                thumbs = HashMap(map.mapValues { (_, b) -> MemoryTexture(r.width, r.height, MemoryFormat.B8G8R8A8, b, r.width * 4L) as Texture })
                layers.updateThumbs(thumbs)
            }
        }
    }

    /** Ebenenpixel ohne Maske (die Maske hat ein eigenes Vorschaubild). */
    private fun maskless(l: RasterLayer, r: IntRect, step: Int): IntArray {
        val m = l.mask ?: return Compositor.renderLayerSampled(l, r, step)
        val was = m.enabled
        m.enabled = false
        try { return Compositor.renderLayerSampled(l, r, step) } finally { m.enabled = was }
    }

    // ------------------------------------------------------------ Dokument

    private fun attach(s: Session, st: DocState) {
        c.attach(s, st)
        canvas.setSession(s, st)
        stack.visibleChildName = "doc"
        thumbs.clear()
        optionsBar.visible = true
        stateChanged(st, IntRect.EMPTY)
        optionsChanged(c.opts)
    }

    private fun newEditor(doc: Document): Editor = Editor(doc).also {
        it.history.scratch = ScratchDisk(File(FileIO.cacheDir, "scratch-${ProcessHandle.current().pid()}-${System.nanoTime()}"))
    }

    fun newDocument(w: Int, h: Int, transparent: Boolean, dpi: Float) {
        if (session != null) { app.newWindow().also { it.present() }.newDocument(w, h, transparent, dpi); return }
        Engine.call({
            val d = Document.blank(w, h, if (transparent) null else 0xFFFFFFFF.toInt())
            d.dpi = dpi
            val s = Session(newEditor(d), null, tr("Unbenannt"), true)
            s to s.state()
        }) { r -> r.onSuccess { (s, st) -> attach(s, st) }.onFailure { e -> error(tr("Bild konnte nicht angelegt werden"), e) } }
    }

    fun openFile(f: File) {
        if (session != null) { app.newWindow().also { it.present() }.openFile(f); return }
        title.subtitle = tr("Wird geöffnet …")
        busy(true)
        Engine.call({
            val loaded = FileIO.open(f, Settings.workingRgb.profile)
            val s = Session(newEditor(loaded.doc), if (loaded.layered) f else null, f.name, loaded.layered)
            s to s.state()
        }) { r ->
            busy(false)
            r.onSuccess { (s, st) ->
                attach(s, st)
                c.autoSnapshot()
                app.recent(f)
                storeThumb(s, f)
                if (s.doc.importWarnings.isNotEmpty()) toast(s.doc.importWarnings.first())
            }.onFailure { e ->
                updateTitle()
                error(tr("„{0}“ konnte nicht geöffnet werden", f.name), e)
            }
        }
    }

    // ------------------------------------------------------------ Dateien

    private fun filters(vararg spec: Pair<String, List<String>>): ListStore<FileFilter> {
        val store = ListStore<FileFilter>(FileFilter.getType())
        for ((name, patterns) in spec) store.append(FileFilter().apply {
            this.name = name
            for (p in patterns) if ('/' in p) addMimeType(p) else addSuffix(p)
        })
        return store
    }

    private fun imageFilters() = filters(
        tr("Alle Bilder") to listOf("image/*", "psd", "psb", "xcf", "tif", "tiff"),
        "Photoshop (PSD)" to listOf("psd", "psb"), "TIFF" to listOf("tif", "tiff"), "GIMP (XCF)" to listOf("xcf"),
    )

    private fun chooseOpen() {
        val d = FileDialog()
        d.title = tr("Bild öffnen")
        d.filters = imageFilters()
        d.open(window, null) { res -> runCatching { d.openFinish(res) }.getOrNull()?.local()?.let { openFile(it) } }
    }

    /**
     * Datei platzieren wie Photoshop: als eingebettetes Smartobjekt (PSD zusammengeführt) mittig über
     * der aktiven Ebene, in das Dokumentprofil umgerechnet; zu große Bilder eingepasst.
     */
    private fun choosePlace() {
        val d = FileDialog()
        d.title = tr("Platzieren")
        d.filters = imageFilters()
        d.open(window, null) { res ->
            val f = runCatching { d.openFinish(res) }.getOrNull()?.local() ?: return@open
            c.edit(tr("Platzieren"), busy = true) { ed ->
                ed.placeSmartObject(f.nameWithoutExtension, ed.importedContents(FileIO.open(f, Settings.workingRgb.profile).doc))
                null
            }
        }
    }

    /** Smartobjekt: Inhalt in einem eigenen Fenster bearbeiten; Speichern dort übernimmt ihn. */
    private fun editSmartContents(layerId: Int) {
        val s = session ?: return
        busy(true)
        Engine.call({
            val l = s.doc.findLayer(layerId) as? de.photographics.core.doc.SmartLayer ?: return@call null
            l.name to s.editor.editableContents(l)
        }) { r ->
            busy(false)
            val (name, doc) = r.getOrNull() ?: return@call
            app.newWindow().also { it.present() }.openContents(doc, "$name.psb", SmartParent(this, s, layerId))
        }
    }

    /** Druckeinstellungen mit Vorschau; [pdf]: Tests drucken gleich in diese Datei. */
    private fun showPrint(pdf: File?) {
        val s = session ?: return
        if (c.transforming) c.applyTransform()
        PrintDialog.show(window, Printing.Item(s.doc, s.name), app.printItems(this), pdf)
    }

    /** Dokument ohne Datei (z. B. aus einem Schnappschuss) – in einem neuen Fenster, wenn hier schon eins offen ist. */
    fun openDocument(doc: Document, name: String) {
        if (session != null) { app.newWindow().also { it.present() }.openDocument(doc, name); return }
        Engine.call({
            val s = Session(newEditor(doc), null, name, true)
            s.editor.history.markUnsaved()
            s to s.state()
        }) { r -> r.onSuccess { (s, st) -> attach(s, st) }.onFailure { e -> error(tr("Bild konnte nicht angelegt werden"), e) } }
    }

    /** Fenster „Inhalt bearbeiten“: Dokument [doc] ohne Datei, gekoppelt an das Smartobjekt [parent]. */
    fun openContents(doc: Document, name: String, parent: SmartParent) {
        Engine.call({
            val s = Session(newEditor(doc), null, name, true)
            s.smartParent = parent
            s to s.state()
        }) { r -> r.onSuccess { (s, st) -> attach(s, st); toast(tr("Speichern (Strg+S) übernimmt den Inhalt in das Smartobjekt.")) } }
    }

    /** Speichern im Fenster „Inhalt bearbeiten“: Inhalt in das Smartobjekt des Ursprungsdokuments übernehmen. */
    private fun saveToSmartObject(s: Session, p: SmartParent, then: () -> Unit) {
        if (p.window.session !== p.session) {
            toast(tr("Das Ursprungsdokument ist geschlossen – bitte unter einem Namen speichern."))
            save(true, then); return
        }
        p.window.c.edit(tr("Inhalt bearbeiten"), busy = true) { ed ->
            val l = ed.doc.findLayer(p.layerId) as? de.photographics.core.doc.SmartLayer ?: run { toastLater(tr("Das Smartobjekt gibt es nicht mehr.")); return@edit null }
            p.layerId = ed.updateSmartContents(l, s.doc).id
            null
        }
        // Danach (gleicher Engine-Thread, also nach dem Übernehmen) als gespeichert markieren
        c.query { s.markSaved(); IntRect.EMPTY }
        Engine.call({ }) { then() }
    }

    /** Smartobjekt: Inhalt durch eine Datei ersetzen (Lage, Smartfilter und Ebenenstil bleiben). */
    private fun chooseReplaceContents() {
        val id = state?.active?.takeIf { it.kind == LayerRow.Kind.SMART }?.id ?: return
        val d = FileDialog()
        d.title = tr("Inhalt ersetzen")
        d.filters = imageFilters()
        d.open(window, null) { res ->
            val f = runCatching { d.openFinish(res) }.getOrNull()?.local() ?: return@open
            c.edit(tr("Inhalt ersetzen"), busy = true) { ed ->
                (ed.doc.findLayer(id) as? de.photographics.core.doc.SmartLayer)?.let { l ->
                    ed.replaceSmartContents(l, ed.importedContents(FileIO.open(f, Settings.workingRgb.profile).doc))
                }
                null
            }
        }
    }

    /** Smartobjekt: Inhalt (ohne Transformation und Smartfilter) als PSD oder PNG speichern. */
    private fun exportSmartContents() {
        val s = session ?: return
        val row = state?.active?.takeIf { it.kind == LayerRow.Kind.SMART } ?: return
        val d = FileDialog()
        d.title = tr("Inhalt exportieren")
        d.initialName = row.name + ".psd"
        d.filters = filters("Photoshop (PSD)" to listOf("psd"), "PNG" to listOf("png"), "TIFF" to listOf("tif", "tiff"))
        d.save(window, null) { res ->
            val g = runCatching { d.saveFinish(res) }.getOrNull()?.local() ?: return@save
            val fmt = FileIO.Format.of(g)?.takeIf { it != FileIO.Format.JPEG && it != FileIO.Format.XCF }
            val target = if (fmt == null) File(g.path + ".psd") else g
            busy(true)
            Engine.call({
                val l = s.doc.findLayer(row.id) as? de.photographics.core.doc.SmartLayer ?: return@call
                val out = s.editor.editableContents(l)
                val format = fmt ?: FileIO.Format.PSD
                if (format.layered) FileIO.save(out, target, format) else FileIO.export(out, target, format)
            }) { r ->
                busy(false)
                r.exceptionOrNull()?.let { error(tr("Export fehlgeschlagen"), it) } ?: toast(tr("Inhalt exportiert: {0}", target.name))
            }
        }
    }

    private fun save(chooseName: Boolean, then: () -> Unit = {}) {
        val s = session ?: return
        // Offene Transformation erst übernehmen – sonst landet die schwebende Auswahl als eigene Ebene in der Datei
        if (c.transforming) c.applyTransform()
        s.smartParent?.let { p -> if (!chooseName && s.file == null) { saveToSmartObject(s, p, then); return } }
        val f = s.file
        if (!chooseName && f != null) { writeTo(s, f, FileIO.Format.of(f) ?: FileIO.Format.PSD, then); return }
        val d = FileDialog()
        d.title = tr("Speichern unter")
        // Über 30 000 Pixel geht nur PSB (wie Photoshop); als PSB geöffnet bleibt PSB
        val tooBig = s.doc.width > de.photographics.core.psd.PsdWriter.PSD_MAX_SIZE || s.doc.height > de.photographics.core.psd.PsdWriter.PSD_MAX_SIZE
        val defaultExt = s.file?.let { FileIO.Format.of(it)?.takeIf { f -> f.layered }?.ext }?.let { if (tooBig && it == "psd") "psb" else it }
            ?: if (tooBig || s.doc.loadedAsPsb) "psb" else "psd"
        d.initialName = s.name.substringBeforeLast('.') + "." + defaultExt
        d.filters = filters("Photoshop (PSD)" to listOf("psd"), tr("Photoshop-Großformat (PSB)") to listOf("psb"), "TIFF" to listOf("tif", "tiff"), "GIMP (XCF)" to listOf("xcf"))
        d.save(window, null) { res ->
            val g = runCatching { d.saveFinish(res) }.getOrNull()?.local() ?: return@save
            val fmt = FileIO.Format.of(g)?.takeIf { it.layered }
            val target = if (fmt == null) File(g.path + "." + defaultExt) else g
            writeTo(s, target, fmt ?: FileIO.Format.of(target) ?: FileIO.Format.PSD) { s.file = target; s.name = target.name; updateTitle(); then() }
        }
    }

    /** Exportieren als: erst Optionen (Format, Qualität, Größe), dann der Speicherort mit passender Endung. */
    private fun chooseExport() {
        val s = session ?: return
        if (c.transforming) c.applyTransform()
        val st = state ?: return
        ExportDialog.show(window, st.width, st.height) { spec ->
            val fmt = spec.format
            val d = FileDialog()
            d.title = tr("Exportieren")
            d.initialName = spec.fileName(s.name)
            d.filters = when (fmt) {
                de.photographics.core.export.ExportFormat.JPEG -> filters("JPEG" to listOf("jpg", "jpeg"))
                de.photographics.core.export.ExportFormat.PNG -> filters("PNG" to listOf("png"))
                de.photographics.core.export.ExportFormat.WEBP -> filters("WebP" to listOf("webp"))
            }
            d.save(window, null) { res ->
                val g = runCatching { d.saveFinish(res) }.getOrNull()?.local() ?: return@save
                // Endung passend zum gewählten Format ergänzen
                val ok = g.extension.lowercase().let { it == fmt.ext || (fmt == de.photographics.core.export.ExportFormat.JPEG && it == "jpeg") }
                val target = if (ok) g else File(g.path + "." + fmt.ext)
                busy(true)
                Engine.call({ FileIO.export(s.doc, target, spec) }) { r ->
                    busy(false)
                    r.onSuccess { toast(tr("Exportiert: {0}", target.name)) }.onFailure { e -> error(tr("Export fehlgeschlagen"), e) }
                }
            }
        }
    }

    private fun writeTo(s: Session, f: File, format: FileIO.Format, then: () -> Unit) {
        title.subtitle = tr("Wird gespeichert …")
        busy(true)
        Engine.call({ FileIO.save(s.doc, f, format); s.markSaved(); s.state() }) { r ->
            busy(false)
            r.onSuccess { st -> stateChanged(st, IntRect.EMPTY); toast(tr("Gespeichert: {0}", f.name)); app.recent(f); storeThumb(s, f); then() }
                .onFailure { e -> updateTitle(); error(tr("Speichern fehlgeschlagen"), e) }
        }
    }

    /** Vor dem Schließen: Änderungen speichern, verwerfen oder abbrechen. */
    private fun askSaveThen(proceed: () -> Unit) {
        val d = AlertDialog(tr("Änderungen speichern?"), tr("Ohne Speichern gehen die Änderungen an „{0}“ verloren.", session?.name ?: ""))
        d.addResponse("cancel", tr("Abbrechen"))
        d.addResponse("discard", tr("Verwerfen"))
        d.addResponse("save", tr("Speichern"))
        d.setResponseAppearance("discard", ResponseAppearance.DESTRUCTIVE)
        d.setResponseAppearance("save", ResponseAppearance.SUGGESTED)
        d.defaultResponse = "save"; d.closeResponse = "cancel"
        d.onResponse(null) { id ->
            when (id) {
                "discard" -> proceed()
                "save" -> save(false, proceed)
            }
        }
        d.present(window)
    }

    private fun updateTitle() {
        val s = session
        val st = state
        if (s == null || st == null) { title.title = "photographics"; title.subtitle = ""; window.title = "photographics"; return }
        val mark = if (st.dirty) "• " else ""
        title.title = mark + s.name
        title.subtitle = c.snapshotViewName?.let { tr("Vorher: {0}", it) }
            ?: ("${st.width} × ${st.height} px · " + (if (st.grayscale) tr("Graustufen") + " · " else "") + st.profileName +
                if (st.bitDepth == 16) tr(" · 16 Bit") else "")
        compareButton.visible = st.snapshots.isNotEmpty()
        (actions["bit-depth"] as? SimpleAction)?.state = org.gnome.glib.Variant.string(st.bitDepth.toString())
        (actions["color-mode"] as? SimpleAction)?.state = org.gnome.glib.Variant.string(if (st.grayscale) "gray" else "rgb")
        // RGB-Profile zuweisen/umwandeln passt nicht zu einem Graustufen-Dokument (erst Modus › RGB-Farbe)
        (actions["assign-profile"] as? SimpleAction)?.enabled = !st.grayscale
        (actions["convert-profile"] as? SimpleAction)?.enabled = !st.grayscale
        window.title = "$mark${s.name} – photographics"
    }

    fun present() = window.present()

    private var heldAt: Pair<Double, Double>? = null

    /** Nur für Bildschirmfotos (siehe PhotographicsApp.screenshotLater). */
    fun debugZoom(z: Double) = canvas.setZoom(z)
    fun debugScale(s: Double) { canvas.screenshotScale = s }

    /**
     * Testaktionen: Fensteraktion („new-layer“, „filter::3“), „tool:BRUSH“ wählt ein Werkzeug,
     * „drag:x0;y0;x1;y1“ zieht mit dem aktiven Werkzeug (Dokumentkoordinaten), „color:FFRRGGBB“.
     */
    /** Zuletzt geöffneter Ebenenstil (für Testaktionen „fx:…“). */
    private var styleDialog: LayerStyleDialog? = null
    private var colorRangeDialog: ColorRangeDialog? = null

    fun debugAction(name: String) {
        when {
            // „fx:bevel“ schaltet einen Effekt im offenen Ebenenstil ein, „fx:ok“ übernimmt
            name.startsWith("fx:") -> styleDialog?.debug(name.substring(3))
            // „cr:pick;0.5;0.3[;add|sub]“ nimmt im Farbbereich eine Farbe auf (Bildanteile), „cr:ok“, „cr:image“
            name.startsWith("cr:") -> colorRangeDialog?.debug(name.substring(3))
            // „sfilter:gaussian-blur;8“ legt auf dem aktiven Smartobjekt einen Smartfilter an, „fmask“ eine Filtermaske
            name.startsWith("sfilter:") -> state?.active?.id?.let { id ->
                val p = name.substring(8).split(';')
                c.smartFilterChange(id) { ed, l -> ed.addSmartFilter(l, de.photographics.core.doc.SmartFilter.of(p[0], p.drop(1).map { it.toFloat() }.toFloatArray())) }
            }
            name == "fmask" -> state?.active?.id?.let { LayerActions().filterMask(it, true) }
            name.startsWith("tool:") -> Tool.entries.firstOrNull { it.name == name.substring(5) }?.let { t -> c.setOptions { it.copy(tool = t) } }
            name.startsWith("drag:") -> {
                val v = name.substring(5).split(';').map { it.toDouble() }
                c.press(v[0], v[1], 1f, emptySet())
                val n = 24
                for (i in 1..n) c.drag(v[0] + (v[2] - v[0]) * i / n, v[1] + (v[3] - v[1]) * i / n, 1f, emptySet())
                c.release(v[2], v[3], emptySet())
            }
            // „hold:x0;y0;x1;y1“ zieht ohne loszulassen (Vorschau prüfen), „release“ lässt los
            name.startsWith("hold:") || name.startsWith("chold:") -> {
                val v = name.substringAfter(':').split(';').map { it.toDouble() }
                val m = if (name[0] == 'c') setOf(ModifierType.CONTROL_MASK) else emptySet()
                c.press(v[0], v[1], 1f, m)
                for (i in 1..12) c.drag(v[0] + (v[2] - v[0]) * i / 12, v[1] + (v[3] - v[1]) * i / 12, 1f, m)
                heldAt = v[2] to v[3]
            }
            // Protokoll: „snapshot“ legt einen an, „snapcmp:on|off“ hält den ersten gedrückt, „jump:i“ springt, „panel:history“ zeigt das Bedienfeld
            // „batch:/pfad“ exportiert alle offenen Bilder mit den aktuellen Einstellungen dorthin
            name.startsWith("batch:") -> ExportDialog.batch(window, app.openImages(), ::toast, File(name.substring(6)))
            // Aktionen: abspielen, Knoteneditor, Aufnahme, Stapel (batch-action:<Ordner>|<Aktion>)
            name.startsWith("action-play:") -> actionsPanel.debugPlay(name.substringAfter(':'))
            name.startsWith("action-edit:") -> actionsPanel.debugEdit(name.substringAfter(':'))
            name.startsWith("node:") -> NodeEditor.debug(name.substring(5))
            name == "action-record" -> actionsPanel.debugRecord(true)
            name == "action-stop" -> actionsPanel.debugRecord(false)
            name.startsWith("batch-action:") -> name.substringAfter(':').split('|').let { (dir, act) ->
                BatchActionDialog.show(window, ActionStore.sets.flatMap { it.actions }.firstOrNull { it.name == act }, app.openImages(), ::toast, File(dir))
            }
            name == "snapshot" -> c.takeSnapshot()
            name == "snapcmp:on" -> c.beginSnapshotCompare(0)
            name == "snapcmp:off" -> c.endSnapshotCompare()
            name.startsWith("jump:") -> c.jumpHistory(name.substring(5).toInt())
            name.startsWith("panel:") -> tabs2.visibleChildName = name.substring(6)
            name == "compare:on" -> c.compare(true)
            name == "compare:off" -> c.compare(false)
            name == "pathmode" -> c.setOptions { it.copy(shapeLayerMode = false) }
            name.startsWith("chview:") -> canvas.channelView = name.substring(7).toInt()
            name == "savesel" -> c.edit(null) { it.saveSelectionAsChannel(); IntRect.EMPTY }
            // „modsel:BORDER;30“ – Auswahl verändern ohne Dialog
            name.startsWith("modsel:") -> name.substring(7).split(';').let { (k, v) ->
                c.edit(null) { it.modifySelection(de.photographics.core.selection.SelectionModifyKind.valueOf(k), v.toInt()); IntRect.EMPTY }
            }
            // Textwerkzeug: „type:Text|zweiter Absatz“ tippen, „tsel:a;b“ markieren, Format der Markierung ändern
            name.startsWith("type:") -> c.text.insert(name.substring(5).replace('|', '\n').replace('~', de.photographics.core.text.RichText.LINE_BREAK))
            name.startsWith("tsel:") -> name.substring(5).split(';').map { it.toInt() }.let { (a, b) -> c.text.edit?.let { e -> e.anchor = a; e.caret = b; canvas.queueDraw(); textControls.refresh() } }
            name.startsWith("tsize:") -> name.substring(6).toFloat().let { v -> c.text.applyChar { it.copy(size = v) } }
            name.startsWith("tfont:") -> name.substring(6).let { ps -> val f = de.photographics.core.text.TextSystem.catalog?.resolve(ps)?.face; c.text.applyChar { it.copy(font = ps, family = f?.family ?: it.family, fontStyle = f?.style ?: it.fontStyle) } }
            name.startsWith("tcolor:") -> name.substring(7).toLong(16).toInt().let { v -> c.text.applyChar { it.copy(color = v) } }
            name.startsWith("tchar:") -> when (name.substring(6)) {
                "fbold" -> c.text.applyChar { it.copy(fauxBold = true) }; "fitalic" -> c.text.applyChar { it.copy(fauxItalic = true) }
                "under" -> c.text.applyChar { it.copy(underline = true) }; "strike" -> c.text.applyChar { it.copy(strikethrough = true) }
                "caps" -> c.text.applyChar { it.copy(caps = de.photographics.core.text.Caps.ALL) }; "small" -> c.text.applyChar { it.copy(caps = de.photographics.core.text.Caps.SMALL) }
                "super" -> c.text.applyChar { it.copy(position = de.photographics.core.text.BaselinePosition.SUPER) }
                "track" -> c.text.applyChar { it.copy(tracking = 200) }
                else -> {}
            }
            name.startsWith("talign:") -> de.photographics.core.text.ParaAlign.valueOf(name.substring(7)).let { a -> c.text.applyPara { it.copy(align = a) } }
            name.startsWith("twarp:") -> name.substring(6).split(';').let { (st, b) -> c.text.applyContent { it.copy(warp = de.photographics.core.text.TextWarp(de.photographics.core.text.TextWarp.Style.valueOf(st), b.toFloat())) } }
            name == "textpanel" -> showTextPanel()
            // „refine:radius;smooth;feather;contrast;shift;decont“ – Auswählen und maskieren ohne Regler
            name.startsWith("refine:") -> name.substring(7).split(';').map { it.toFloat() }.let { v ->
                c.refineUpdate(de.photographics.core.selection.RefineParams(radius = v[0], smartRadius = true, smooth = v[1].toInt(), feather = v[2], contrast = v[3].toInt(), shiftEdge = v[4].toInt(), decontaminate = v[5] > 0))
            }
            name.startsWith("refineview:") -> c.refineView = Controller.RefineView.valueOf(name.substring(11))
            name == "tcommit" -> c.text.finish(true)
            name.startsWith("click:") -> name.substring(6).split(';').map { it.toDouble() }.let { (x, y) -> c.press(x, y, 1f, emptySet()); c.release(x, y, emptySet()) }
            // Bedienfeld Farbton/Sättigung: „hs:range:2“, „hs:pick:set|add|sub|target|none“
            name.startsWith("hs:") -> props.hueSat?.debug(name.substring(3))
            name.startsWith("gm:") -> props.gradientMap?.debug(name.substring(3))
            name.startsWith("fp:") -> props.fillPanel?.debug(name.substring(3))
            // Pipetten Tonwerte/Kurven: „tone:0“ Bildregler, 1 Schwarz, 2 Grau, 3 Weiß, -1 aus
            name.startsWith("tone:") -> props.tone?.activate(name.substring(5).toInt())
            // Zug im Bild in Dokumentpixeln: „dragx:x;y;dx[;ctrl]“
            name.startsWith("dragy:") -> name.substring(6).split(';').let { v ->
                val x = v[0].toDouble(); val y = v[1].toDouble(); val dy = v[2].toDouble()
                c.press(x, y, 1f, emptySet())
                org.gnome.glib.GLib.timeoutAddOnce(400) { c.drag(x, y + dy / 2, 1f, emptySet()); c.drag(x, y + dy, 1f, emptySet()); c.release(x, y + dy, emptySet()) }
            }
            name.startsWith("dragx:") -> name.substring(6).split(';').let { v ->
                val x = v[0].toDouble(); val y = v[1].toDouble(); val dx = v[2].toDouble()
                val mods = if (v.getOrNull(3) == "ctrl") setOf(ModifierType.CONTROL_MASK) else emptySet()
                c.press(x, y, 1f, mods)
                org.gnome.glib.GLib.timeoutAddOnce(400) { c.drag(x + dx / 2, y, 1f, mods); c.drag(x + dx, y, 1f, mods); c.release(x + dx, y, mods) }
            }
            name == "release" -> heldAt?.let { (x, y) -> c.release(x, y, emptySet()); heldAt = null }
            name.startsWith("color:") -> name.substring(6).toLongOrNull(16)?.let { col -> c.setOptions { it.copy(color = col.toInt()) } }
            name == "apply" -> if (props.open) props.close(true) else c.confirm()
            // „drop:Name;Ziel;into|above|below“ – wie Ziehen im Ebenenbedienfeld
            name.startsWith("drop:") -> {
                val (n, t, where) = name.substring(5).split(';')
                val rows = state?.layers ?: return
                val src = rows.firstOrNull { it.name == n } ?: return
                val dst = rows.firstOrNull { it.name == t } ?: return
                val a = LayerActions()
                when (where) {
                    "into" -> a.drop(listOf(src.id), dst.id, dst.childCount)
                    "above" -> a.drop(listOf(src.id), dst.parentId, dst.index + 1)
                    else -> a.drop(listOf(src.id), dst.parentId, dst.index)
                }
            }
            name.startsWith("layer:") -> state?.layers?.firstOrNull { it.name == name.substring(6) }?.let { LayerActions().select(it.id, setOf(it.id)) }
            name.startsWith("solo:") -> state?.layers?.firstOrNull { it.name == name.substring(5) }?.let { LayerActions().solo(it.id) }
            name.startsWith("adjust:") -> {
                val (dx, dy) = name.substring(7).split(';').map { it.toDouble() }
                c.brushAdjust(0, 0.0, 0.0); c.brushAdjust(1, dx, dy)
            }
            name.startsWith("picker") -> brushPicker(400.0, 300.0)
            name.startsWith("opacity:") -> LayerActions().opacity(name.substring(8).toFloat())
            // Messung: Pinselstrich über die Mitte (wie mit der Maus), Zeit bis der Strich fertig ist
            name.startsWith("paint-bench") -> {
                val parts = name.split(':')
                val n = parts.getOrNull(1)?.toIntOrNull() ?: 300
                val runs = parts.getOrNull(2)?.toIntOrNull() ?: 1
                val st = c.state ?: return
                val w = st.width.toDouble(); val h = st.height.toDouble()
                c.setOptions { it.copy(tool = Tool.BRUSH, brush = it.brush.copy(size = 120f)) }
                // Echtzeit: ein Punkt alle 8 ms (Maus mit 125 Hz), Hauptthread zeichnet dazwischen
                if (parts.getOrNull(3) == "live") {
                    var i = 0; val t0 = System.nanoTime(); var last = t0; var maxGap = 0L
                    c.press(w * 0.2, h * 0.5, 1f, emptySet())
                    org.gnome.glib.GLib.timeoutAdd(0, 8) {
                        val now = System.nanoTime(); maxGap = maxOf(maxGap, now - last); last = now
                        i++
                        c.drag(w * (0.2 + 0.6 * i / n), h * (0.5 + 0.05 * kotlin.math.sin(i / 20.0)), 1f, emptySet())
                        if (i < n) true else {
                            c.release(w * 0.8, h * 0.5, emptySet())
                            Engine.call({ System.nanoTime() }) { r ->
                                System.err.println("PAINT-LIVE $n Punkte: Soll %d ms, Ist %d ms, längste Pause im Hauptthread %d ms, fertig nach %d ms".format(
                                    n * 8, (now - t0) / 1_000_000, maxGap / 1_000_000, (r.getOrDefault(System.nanoTime()) - t0) / 1_000_000))
                            }
                            false
                        }
                    }
                    return
                }
                fun one(k: Int) {
                    val t0 = System.nanoTime()
                    val yy = 0.2 + 0.6 * k / runs.coerceAtLeast(1)
                    c.press(w * 0.2, h * yy, 1f, emptySet())
                    for (i in 1..n) c.drag(w * (0.2 + 0.6 * i / n), h * (yy + 0.05 * kotlin.math.sin(i / 20.0)), 1f, emptySet())
                    c.release(w * 0.8, h * yy, emptySet())
                    Engine.call({ System.nanoTime() }) { r ->
                        val tEnd = r.getOrDefault(System.nanoTime())
                        val m = de.photographics.core.image.TileMemory.current
                        System.err.println("PAINT-BENCH ${st.width}x${st.height} Strich ${k + 1}: %d ms, Kachelspeicher %d/%d MB".format((tEnd - t0) / 1_000_000, m.usedBytes shr 20, m.limitBytes shr 20))
                        // Oberfläche zwischendurch zeichnen lassen (wie echte Bedienung)
                        if (k + 1 < runs) org.gnome.glib.GLib.timeoutAddOnce(150) { one(k + 1) }
                    }
                }
                one(0)
            }
            name == "measure" -> {
                fun m(w: org.gnome.gtk.Widget?, label: String, depth: Int = 0) {
                    if (w == null || depth > 9) return
                    val mn = org.javagi.base.Out<Int>(); val nat = org.javagi.base.Out<Int>()
                    w.measure(Orientation.HORIZONTAL, -1, mn, nat, null, null)
                    if ((mn.get() ?: 0) > 300) System.err.println("MEASURE ${"  ".repeat(depth)}$label ${w.javaClass.simpleName} min=${mn.get()} nat=${nat.get()}")
                    var ch = w.firstChild; var i = 0
                    while (ch != null) { m(ch, "$label/$i", depth + 1); ch = ch.nextSibling; i++ }
                }
                m(split.sidebar, "side")
                System.err.println("MEASURE split min=${split.minSidebarWidth} max=${split.maxSidebarWidth} frac=${split.sidebarWidthFraction} unit=${split.sidebarWidthUnit}")
            }
            name.startsWith("tab:") -> name.substring(4).let { n -> if (n == "history" || n == "swatches" || n == "info" || n == "actions") tabs2.visibleChildName = n else tabs.visibleChildName = n }
            name.startsWith("cropangle:") -> c.setOptions { it.copy(cropAngle = name.substring(10).toFloat()) }
            name == "cropstraighten" -> c.setOptions { it.copy(cropStraighten = true) }
            name == "cropperspective" -> c.setOptions { it.copy(cropPerspective = true) }
            name.startsWith("printpdf:") -> showPrint(File(name.substring(9)))
            name.startsWith("guide:") -> name.substring(6).split(';').let { (v, p) -> c.addGuide(v == "v", p.toDouble()) }
            name.startsWith("layout:") -> state?.let { st -> name.substring(7).split(';').map { it.toDouble() }.let { v -> c.edit(null) { e -> e.setGuides("Layout", guideLayout(st.width.toDouble(), st.height.toDouble(), v[0].toInt(), v[1].toInt(), v[2], v[3])); IntRect.EMPTY } } }
            name.startsWith("cdrag:") -> {
                val v = name.substring(6).split(';').map { it.toDouble() }
                val m = setOf(ModifierType.CONTROL_MASK)
                c.press(v[0], v[1], 1f, m)
                for (i in 1..12) c.drag(v[0] + (v[2] - v[0]) * i / 12, v[1] + (v[3] - v[1]) * i / 12, 1f, m)
                c.release(v[2], v[3], m)
            }
            name.startsWith("pan:") -> name.substring(4).split(';').map { it.toDouble() }.let { (dx, dy) -> canvas.debugPan(dx, dy) }
            else -> {
                val a = actions[name.substringBefore("::")]
                if (a == null || !a.enabled) System.err.println("Aktion $name nicht verfügbar")
                else if ("::" in name) a.activate(org.gnome.glib.Variant.string(name.substringAfter("::"))) else a.activate(null)
            }
        }
    }
}
