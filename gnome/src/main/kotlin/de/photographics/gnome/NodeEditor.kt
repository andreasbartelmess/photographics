package de.photographics.gnome

import de.photographics.core.actions.ActionCommands
import de.photographics.core.actions.ActionException
import de.photographics.core.actions.ActionHost
import de.photographics.core.actions.ActionLink
import de.photographics.core.actions.ActionNode
import de.photographics.core.actions.ActionParam
import de.photographics.core.actions.ActionRunner
import de.photographics.core.actions.ActionStep
import de.photographics.core.actions.PgAction
import de.photographics.core.adjust.AdjParam
import de.photographics.core.adjust.AdjustmentType
import de.photographics.core.doc.Document
import de.photographics.core.export.ExportFormat
import de.photographics.core.export.ExportPreset
import de.photographics.core.filters.FilterCatalog
import de.photographics.core.image.IntRect
import de.photographics.core.render.Compositor
import de.photographics.core.tr
import org.freedesktop.cairo.Context
import org.freedesktop.cairo.Format
import org.freedesktop.cairo.ImageSurface
import org.gnome.adw.ActionRow
import org.gnome.adw.PreferencesGroup
import org.gnome.adw.SwitchRow
import org.gnome.gdk.ModifierType
import org.gnome.gtk.Align
import org.gnome.gtk.Box
import org.gnome.gtk.Button
import org.gnome.gtk.DrawingArea
import org.gnome.gtk.DropDown
import org.gnome.gtk.Entry
import org.gnome.gtk.Label
import org.gnome.gtk.Orientation
import org.gnome.gtk.PolicyType
import org.gnome.gtk.Popover
import org.gnome.gtk.ScrolledWindow
import org.gnome.gtk.SpinButton
import org.gnome.gtk.Widget
import org.gnome.pango.EllipsizeMode
import org.gnome.pango.cairo.PangoCairo
import java.lang.foreign.ValueLayout
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import de.photographics.core.editor.Editor as CoreEditor

/**
 * Knoteneditor für Aktionen (wie die Node-Ansicht in DaVinci Resolve): Knoten auf einer Fläche,
 * Ausgänge rechts, Eingänge links. Ziehen von einem Ausgang verbindet, Ziehen ins Leere legt einen
 * passenden Knoten an. Jeder Knoten zeigt ein Vorschaubild – berechnet an einer verkleinerten Kopie
 * des offenen Bildes, damit man sieht, was die Aktion an dieser Stelle aus dem Bild macht.
 */
object NodeEditor {
    private var current: Ui? = null

    fun show(parent: org.gnome.gtk.Window, c: Controller, start: PgAction, save: (PgAction) -> Unit) {
        Ui(parent, c, start, save).also { current = it }.present()
    }

    /** Testhaken: „sel:<id>“, „link:<von>-<nach>“, „add:<befehl>“, „del“, „arrange“, „undo“. */
    fun debug(cmd: String) {
        val u = current ?: return
        when {
            cmd.startsWith("sel:") -> { u.sel = cmd.substring(4).toIntOrNull(); u.selLink = null; u.rebuildInspector(); u.area.queueDraw() }
            cmd.startsWith("link:") -> cmd.substring(5).split('-').mapNotNull { it.toIntOrNull() }.let { (f, t) -> u.selLink = u.a.links.firstOrNull { it.from == f && it.to == t }; u.sel = null; u.rebuildInspector(); u.area.queueDraw() }
            cmd.startsWith("add:") -> u.addNode(cmd.substring(4), null, null)
            cmd == "del" -> u.deleteSelection()
            cmd == "arrange" -> u.arrange()
            cmd == "undo" -> u.undo()
            cmd.startsWith("adjtype:") -> u.sel?.let { id -> u.a.node(id)?.step?.let { st -> u.updateStep(id, ActionCommands.reset(st.with("type", cmd.substring(8)), "type"), null, rebuild = true) } }
            cmd == "effect" -> u.sel?.let { u.openEffect(it) }
            cmd.startsWith("effect-shot:") -> u.effectWindow()?.let { w -> System.getenv("PG_SCREENSHOT")?.let { java.io.File(it).parentFile }?.let { dir -> PhotographicsApp.instance?.shootWindow(w, java.io.File(dir, cmd.substring(12) + ".png")) } }
            cmd.startsWith("zoom:") -> cmd.substring(5).toDoubleOrNull()?.let { z -> u.needFit = false; u.zoomCenter(z / u.zoom) }
            cmd == "catalog" -> u.addBtn.popup()
            cmd.startsWith("catalog-test") -> { u.inlineTest = true; u.searchTest = cmd.substringAfter(':', ""); u.catalog(null) ; u.inlineTest = false }
        }
    }

    private const val NW = 224.0
    private const val NH = 78.0
    private const val PORT = 7.0
    private const val THUMB_W = 64.0
    /** Unterhalb dieses Zooms: Bild füllt den Knoten, Titel steht darüber. */
    private const val COMPACT = 0.55
    private const val GRID = 20.0

    private class Thumb(val surface: ImageSurface, val w: Int, val h: Int)

    private class Ui(val parent: org.gnome.gtk.Window, val c: Controller, start: PgAction, val save: (PgAction) -> Unit) {
        var a: PgAction = if (start.source == null) start.withChain(emptyList()) else start
        private val undo = ArrayDeque<PgAction>()
        private val redo = ArrayDeque<PgAction>()
        private var dirty = false
        /** Letzte Wertänderung (Knoten + Schlüssel): Folgeänderungen ergeben keinen neuen Rückgängig-Schritt. */
        private var mergeKey: String? = null

        var sel: Int? = null
        var selLink: ActionLink? = null

        // Ansicht
        var ox = 0.0; var oy = 0.0; var zoom = 1.0
        var needFit = true
        var mouseX = 0.0; var mouseY = 0.0
        var mouseInside = false

        // Ziehen
        private enum class Mode { NONE, PAN, MOVE, LINK }
        private var mode = Mode.NONE
        private var bx = 0.0; private var by = 0.0
        private var startOx = 0.0; private var startOy = 0.0
        private var moveStart: Pair<Float, Float>? = null
        private var moved = false
        private var linkFrom: Pair<Int, Int>? = null
        private var linkX = 0.0; private var linkY = 0.0

        // Vorschau
        private var base: Document? = null
        private val thumbs = HashMap<Int, Thumb>()
        private var previewError: String? = null
        private var previewWanted = false
        private var previewRunning = false
        private var previewTimer = false
        /** Mindestens eine Berechnung ist abgeschlossen (erfolgreich oder nicht). */
        private var previewDone = false

        val d = org.gnome.adw.Dialog()
        val area = DrawingArea().apply { hexpand = true; vexpand = true; focusable = true; canFocus = true }
        val inspector = Box(Orientation.VERTICAL, 18).apply { marginStart = 18; marginEnd = 18; marginTop = 18; marginBottom = 18 }
        val nameEntry = Entry().apply { text = a.name; widthChars = 40; halign = Align.CENTER }
        val undoBtn = Button.fromIconName("edit-undo-symbolic").apply { tooltipText = tr("Rückgängig (Strg+Z)") }
        val redoBtn = Button.fromIconName("edit-redo-symbolic").apply { tooltipText = tr("Wiederholen (Strg+Umschalt+Z)") }
        val addBtn = org.gnome.gtk.MenuButton().apply {
            tooltipText = tr("Knoten hinzufügen (Tab)")
            child = org.gnome.adw.ButtonContent().apply { iconName = "list-add-symbolic"; label = tr("Knoten") }
        }
        val zoomLabel = Button.withLabel("100 %").apply {
            addCssClass("flat"); tooltipText = tr("Originalgröße (1)")
            (child as? Label)?.apply { widthChars = 5; addCssClass("numeric") }
        }
        val status = Label("").apply { xalign = 0f; addCssClass("caption"); addCssClass("dim-label"); wrap = true; marginStart = 12; marginEnd = 12; marginBottom = 8; marginTop = 6 }

        fun present() {
            d.title = tr("Aktion bearbeiten")
            d.contentWidth = 1240; d.contentHeight = 780
            val header = org.gnome.adw.HeaderBar().apply { showEndTitleButtons = false; showStartTitleButtons = false }
            header.packStart(Button.withLabel(tr("Abbrechen")).apply { onClicked { d.close() } })
            header.packStart(undoBtn); header.packStart(redoBtn)
            undoBtn.onClicked { undo() }; redoBtn.onClicked { redo() }
            header.titleWidget = nameEntry
            val saveBtn = Button.withLabel(tr("Sichern")).apply { addCssClass("suggested-action") }
            saveBtn.onClicked { commit(); d.close() }
            header.packEnd(saveBtn)
            header.packEnd(addBtn)
            header.packEnd(Button.fromIconName("view-grid-symbolic").apply { tooltipText = tr("Automatisch anordnen"); onClicked { arrange() } })
            header.packEnd(helpButton())
            nameEntry.onChanged { dirty = true }
            nameEntry.onActivate { commit(); d.close() }
            addBtn.popover = catalog(null)

            area.setDrawFunc { _, cr, w, h -> guarded { draw(cr, w, h) } }
            setupInput()

            // Fläche mit Zoomleiste (wie die Kartenansicht von GNOME: abgerundete OSD-Leiste)
            fun zbtn(icon: String, tip: String, act: () -> Unit) = Button.fromIconName(icon).apply { addCssClass("flat"); addCssClass("circular"); tooltipText = tip; onClicked { act() } }
            val zoomBox = Box(Orientation.HORIZONTAL, 2).apply {
                addCssClass("osd"); addCssClass("node-zoom"); halign = Align.END; valign = Align.END; marginEnd = 12; marginBottom = 12
                append(zbtn("zoom-out-symbolic", tr("Verkleinern")) { zoomCenter(1 / 1.25) })
                append(zoomLabel)
                append(zbtn("zoom-in-symbolic", tr("Vergrößern")) { zoomCenter(1.25) })
                append(zbtn("zoom-fit-best-symbolic", tr("Alles zeigen (F)")) { needFit = true; area.queueDraw() })
            }
            zoomLabel.onClicked { resetZoom() }
            val overlay = org.gnome.gtk.Overlay().apply { child = area; addOverlay(zoomBox) }

            val side = Box(Orientation.VERTICAL, 0).apply { setSizeRequest(360, -1) }
            side.append(ScrolledWindow().apply { setPolicy(PolicyType.NEVER, PolicyType.AUTOMATIC); vexpand = true; child = inspector })
            side.append(status)
            val paned = org.gnome.gtk.Paned(Orientation.HORIZONTAL).apply {
                startChild = overlay; endChild = side; resizeEndChild = false; shrinkEndChild = false; shrinkStartChild = false
            }
            d.child = org.gnome.adw.ToolbarView().apply { addTopBar(header); content = paned }
            d.onCloseAttempt {
                // Ungesicherte Änderungen beim Schließen behalten? (wie Photoshop: Aktionen speichern sofort)
            }
            d.canClose = true
            d.onClosed { closeEffect(); if (dirty) commit() }
            rebuildInspector()
            updateButtons()
            d.present(parent)
            area.grabFocus()
            schedulePreview()
        }

        private var committed = false
        /** Änderungen übernehmen (auch beim Schließen – Aktionen werden wie in Photoshop sofort gesichert). */
        fun commit() {
            if (committed) return
            committed = true
            val n = nameEntry.text.toString().trim().ifEmpty { a.name }
            save(a.copy(name = n))
        }

        // ------------------------------------------------------------ Änderungen

        fun change(n: PgAction, merge: String? = null, rebuild: Boolean = true) {
            if (merge == null || merge != mergeKey) { undo.addLast(a); if (undo.size > 200) undo.removeFirst() }
            mergeKey = merge
            redo.clear()
            a = n; dirty = true
            area.queueDraw()
            if (rebuild) rebuildInspector()
            updateButtons()
            schedulePreview()
        }

        fun undo() {
            val p = undo.removeLastOrNull() ?: return
            redo.addLast(a); a = p; mergeKey = null; dirty = true
            if (sel != null && a.node(sel!!) == null) sel = null
            if (selLink != null && selLink !in a.links) selLink = null
            area.queueDraw(); rebuildInspector(); updateButtons(); schedulePreview()
        }

        fun redo() {
            val p = redo.removeLastOrNull() ?: return
            undo.addLast(a); a = p; mergeKey = null; dirty = true
            if (sel != null && a.node(sel!!) == null) sel = null
            area.queueDraw(); rebuildInspector(); updateButtons(); schedulePreview()
        }

        fun updateButtons() { undoBtn.sensitive = undo.isNotEmpty(); redoBtn.sensitive = redo.isNotEmpty() }

        fun updateStep(id: Int, s: ActionStep, mergeOn: String?, rebuild: Boolean = false) {
            change(a.copy(nodes = a.nodes.map { if (it.id == id) it.copy(step = s) else it }), mergeOn?.let { "$id:$it" }, rebuild)
        }

        /** Würde [from] → [to] einen Kreis bilden? */
        fun reaches(from: Int, to: Int): Boolean {
            val seen = HashSet<Int>(); val stack = ArrayDeque(listOf(from))
            while (stack.isNotEmpty()) {
                val n = stack.removeLast()
                if (n == to) return true
                if (seen.add(n)) a.outgoing(n).forEach { stack.addLast(it.to) }
            }
            return false
        }

        fun connect(from: Int, fromPort: Int, to: Int, toPort: Int): Boolean {
            if (from == to || reaches(to, from)) { status.label = tr("Diese Verbindung würde einen Kreis bilden."); return false }
            val links = a.links.filterNot { it.to == to && it.toPort == toPort } + ActionLink(from, fromPort, to, toPort)
            change(a.copy(links = links))
            return true
        }

        fun deleteSelection() {
            selLink?.let { l -> selLink = null; change(a.copy(links = a.links - l)); return }
            val id = sel ?: return
            val n = a.node(id) ?: return
            if (n.step.command == ActionCommands.SOURCE) { status.label = tr("Die Quelle lässt sich nicht löschen."); return }
            // Kette heilen: einziger Eingang → alle Ausgänge (wie in Resolve beim Löschen eines Knotens)
            val ins = a.incoming(id); val outs = a.outgoing(id)
            val heal = if (ins.size == 1 && ActionCommands.outputs(n.step) == 1) outs.map { ActionLink(ins[0].from, ins[0].fromPort, it.to, it.toPort) } else emptyList()
            sel = null
            change(a.copy(nodes = a.nodes.filter { it.id != id }, links = a.links.filter { it.from != id && it.to != id } + heal))
        }

        fun duplicateSelection() {
            val n = sel?.let { a.node(it) } ?: return
            if (n.step.command == ActionCommands.SOURCE) return
            val id = a.nextId
            sel = id
            change(a.copy(nodes = a.nodes + ActionNode(id, n.step, n.x + 30f, n.y + NH.toFloat() + 30f)))
        }

        /**
         * Knoten [cmd] anlegen. Ist ein Knoten gewählt (oder kommt der Zug von einem Ausgang [from]),
         * wird der neue dahinter eingehängt – bestehende Verbindungen laufen durch ihn hindurch.
         */
        fun addNode(cmd: String, at: Pair<Double, Double>?, from: Pair<Int, Int>?, extra: Map<String, String> = emptyMap()) {
            val step = ActionCommands.create(cmd, extra)
            val id = a.nextId
            val src = from ?: sel?.let { s -> a.node(s)?.takeIf { ActionCommands.outputs(it.step) > 0 }?.let { s to 0 } }
            val srcNode = src?.let { a.node(it.first) }
            val (gx, gy) = at ?: srcNode?.let { (it.x + NW + 46).toDouble() to it.y.toDouble() }
                ?: ((area.width / 2.0 - ox) / zoom - NW / 2 to (area.height / 2.0 - oy) / zoom - NH / 2)
            var nodes = a.nodes + ActionNode(id, step, snap(gx).toFloat(), snap(gy).toFloat())
            var links = a.links
            if (src != null && ActionCommands.inputs(step) > 0) {
                val (sid, sport) = src
                val old = links.filter { it.from == sid && it.fromPort == sport }
                // Einfügen: vorhandene Ziele hängen jetzt am neuen Knoten (nur ohne Ziehen ins Leere)
                if (from == null && ActionCommands.outputs(step) > 0) {
                    links = links - old.toSet() + old.map { it.copy(from = id, fromPort = 0) }
                    // Nachfolger nach rechts rücken, damit nichts überlappt
                    val shift = NW.toFloat() + 46f
                    val after = HashSet<Int>().also { s -> val st = ArrayDeque(old.map { it.to }); while (st.isNotEmpty()) { val n = st.removeLast(); if (s.add(n)) a.outgoing(n).forEach { st.addLast(it.to) } } }
                    nodes = nodes.map { if (it.id in after) it.copy(x = it.x + shift) else it }
                }
                links = links + ActionLink(sid, sport, id, 0)
            }
            sel = id; selLink = null
            change(a.copy(nodes = nodes, links = links))
        }

        fun snap(v: Double) = (v / GRID).roundToInt() * GRID

        /** Von der Quelle aus in Spalten anordnen (Tiefe = längster Weg), Zweige untereinander. */
        fun arrange() {
            val order = ActionRunner.order(a)
            val depth = HashMap<Int, Int>()
            for (n in order) depth[n.id] = (a.incoming(n.id).maxOfOrNull { (depth[it.from] ?: 0) + 1 } ?: 0)
            val loose = a.nodes.filter { it.id !in depth }
            val maxD = depth.values.maxOrNull() ?: 0
            loose.forEach { depth[it.id] = maxD + 1 }
            val cols = a.nodes.groupBy { depth[it.id] ?: 0 }
            val gapY = NH + 46
            val nodes = a.nodes.map { n ->
                val col = cols[depth[n.id] ?: 0]!!.sortedBy { it.y }
                val i = col.indexOf(n)
                n.copy(x = ((depth[n.id] ?: 0) * (NW + 60)).toFloat(), y = ((i - (col.size - 1) / 2.0) * gapY).toFloat())
            }
            change(a.copy(nodes = nodes))
            needFit = true; area.queueDraw()
        }

        // ------------------------------------------------------------ Katalog

        var inlineTest = false
        var searchTest = ""

        fun catalog(dropAt: Pair<Double, Double>?, from: Pair<Int, Int>? = null): Popover {
            val pop = Popover().apply { addCssClass("menu") }
            val search = org.gnome.gtk.SearchEntry().apply { placeholderText = tr("Knoten suchen …"); marginStart = 6; marginEnd = 6; marginTop = 6; marginBottom = 6 }
            val list = org.gnome.gtk.ListBox().apply { selectionMode = org.gnome.gtk.SelectionMode.NONE; addCssClass("navigation-sidebar") }
            // Zeile → Befehl (Überschriften: null)
            val rows = ArrayList<Pair<org.gnome.gtk.ListBoxRow, String?>>()
            for ((group, cmds) in ActionCommands.catalog) {
                val head = org.gnome.gtk.ListBoxRow().apply {
                    selectable = false; activatable = false
                    child = Label(group).apply { xalign = 0f; addCssClass("caption-heading"); addCssClass("dim-label"); marginStart = 6; marginTop = 8; marginBottom = 2 }
                }
                list.append(head); rows += head to null
                for (cmd in cmds) {
                    if (cmd == ActionCommands.SOURCE && a.source != null) continue
                    val row = org.gnome.gtk.ListBoxRow().apply {
                        val b = Box(Orientation.HORIZONTAL, 10).apply { marginStart = 6; marginEnd = 6; marginTop = 3; marginBottom = 3 }
                        val col = kindColor(cmd)
                        b.append(DrawingArea().apply {
                            setSizeRequest(8, 8); valign = Align.CENTER
                            setDrawFunc { _, cr, w, h -> cr.rgb(col); cr.arc(w / 2.0, h / 2.0, minOf(w, h) / 2.0, 0.0, Math.PI * 2); cr.fill() }
                        })
                        b.append(Label(ActionCommands.title(cmd)).apply { xalign = 0f; hexpand = true })
                        child = b
                    }
                    list.append(row); rows += row to cmd
                }
            }
            fun pick(cmd: String) { pop.popdown(); addNode(cmd, dropAt, from) }
            // Suchtreffer (auch einzelne Filter/Korrekturen) in eigener Liste
            val hitList = org.gnome.gtk.ListBox().apply { selectionMode = org.gnome.gtk.SelectionMode.NONE; addCssClass("navigation-sidebar"); visible = false }
            var hits: List<ActionCommands.SearchHit> = emptyList()
            hitList.onRowActivated { r -> hits.getOrNull(r?.index ?: -1)?.let { h -> pop.popdown(); addNode(h.command, dropAt, from, h.extra) } }
            list.onRowActivated { r -> rows.firstOrNull { it.first == r }?.second?.let(::pick) }
            val none = Label(tr("Kein Knoten gefunden.")).apply { addCssClass("dim-label"); marginTop = 18; marginBottom = 18; visible = false }
            search.onSearchChanged {
                hits = ActionCommands.search(search.text.toString(), a.source != null)
                val searching = search.text.toString().isNotBlank()
                list.visible = !searching; hitList.visible = searching && hits.isNotEmpty()
                none.visible = searching && hits.isEmpty()
                var c = hitList.firstChild
                while (c != null) { val nx = c.nextSibling; hitList.remove(c); c = nx }
                for (h in hits.take(40)) hitList.append(org.gnome.gtk.ListBoxRow().apply {
                    val col = kindColor(h.command)
                    child = Box(Orientation.HORIZONTAL, 10).apply {
                        marginStart = 6; marginEnd = 6; marginTop = 3; marginBottom = 3
                        append(DrawingArea().apply { setSizeRequest(8, 8); valign = Align.CENTER; setDrawFunc { _, cr, w, hh -> cr.rgb(col); cr.arc(w / 2.0, hh / 2.0, minOf(w, hh) / 2.0, 0.0, Math.PI * 2); cr.fill() } })
                        append(Label(h.title).apply { xalign = 0f; hexpand = true; ellipsize = EllipsizeMode.END })
                        append(Label(h.group).apply { addCssClass("dim-label"); addCssClass("caption") })
                    }
                })
            }
            search.onActivate { hits.firstOrNull()?.let { h -> pop.popdown(); addNode(h.command, dropAt, from, h.extra) } }
            val box = Box(Orientation.VERTICAL, 0)
            box.append(search)
            box.append(none)
            box.append(ScrolledWindow().apply {
                setPolicy(PolicyType.NEVER, PolicyType.AUTOMATIC); propagateNaturalHeight = true; maxContentHeight = 480; minContentWidth = 300
                child = Box(Orientation.VERTICAL, 0).apply { append(list); append(hitList) }
            })
            if (inlineTest) {
                // Nur für Bildschirmfotos: Popover erscheinen nicht im Fensterbild
                d.child = null
                val dd = org.gnome.adw.Dialog().apply { title = "Katalog"; contentWidth = 300; contentHeight = 560; child = box }
                dd.present(parent)
                search.text = searchTest
                return pop
            }
            pop.child = box
            pop.onShow { search.text = ""; search.grabFocus() }
            return pop
        }

        /** Katalog an der Stelle ([x],[y] in Flächenpixeln) öffnen. */
        fun catalogAt(x: Double, y: Double, from: Pair<Int, Int>?) {
            val pop = catalog((x - ox) / zoom to (y - oy) / zoom - NH / 2, from)
            pop.setParent(area)
            pop.setPointingTo(Arena.rect(x, y))
            pop.onClosed { org.gnome.glib.GLib.idleAddOnce { pop.unparent() } }
            pop.popup()
        }

        // ------------------------------------------------------------ Geometrie

        fun sx(gx: Double) = gx * zoom + ox
        fun sy(gy: Double) = gy * zoom + oy

        fun inPort(n: ActionNode, i: Int): Pair<Double, Double> {
            val k = ActionCommands.inputs(n.step)
            return sx(n.x.toDouble()) to sy(n.y + NH * (i + 1) / (k + 1))
        }

        fun outPort(n: ActionNode, i: Int): Pair<Double, Double> {
            val k = ActionCommands.outputs(n.step)
            return sx(n.x + NW) to sy(n.y + NH * (i + 1) / (k + 1))
        }

        fun nodeAt(x: Double, y: Double): ActionNode? = a.nodes.lastOrNull { n ->
            labelRects[n.id]?.let { r -> x >= r[0] && x <= r[0] + r[2] && y >= r[1] && y <= r[1] + r[3] } == true
        } ?: a.nodes.lastOrNull { n ->
            x >= sx(n.x.toDouble()) && x <= sx(n.x + NW) && y >= sy(n.y.toDouble()) && y <= sy(n.y + NH)
        }

        fun outPortAt(x: Double, y: Double): Pair<Int, Int>? {
            val r = max(PORT * zoom, 9.0) + 3
            for (n in a.nodes) for (i in 0 until ActionCommands.outputs(n.step)) { val (px, py) = outPort(n, i); if (hypot(px - x, py - y) <= r) return n.id to i }
            return null
        }

        fun inPortAt(x: Double, y: Double, slack: Double = 0.0): Pair<Int, Int>? {
            val r = max(PORT * zoom, 9.0) + 3 + slack
            var best: Pair<Int, Int>? = null; var bd = Double.MAX_VALUE
            for (n in a.nodes) for (i in 0 until ActionCommands.inputs(n.step)) {
                val (px, py) = inPort(n, i); val dd = hypot(px - x, py - y)
                if (dd <= r && dd < bd) { bd = dd; best = n.id to i }
            }
            // Auf den Knoten selbst fallen lassen: freien (sonst ersten) Eingang nehmen
            if (best == null) nodeAt(x, y)?.takeIf { ActionCommands.inputs(it.step) > 0 }?.let { n ->
                val free = (0 until ActionCommands.inputs(n.step)).firstOrNull { p -> a.links.none { it.to == n.id && it.toPort == p } } ?: 0
                best = n.id to free
            }
            return best
        }

        fun linkAt(x: Double, y: Double): ActionLink? = a.links.firstOrNull { l ->
            val f = a.node(l.from) ?: return@firstOrNull false; val t = a.node(l.to) ?: return@firstOrNull false
            val (x0, y0) = outPort(f, l.fromPort); val (x1, y1) = inPort(t, l.toPort)
            (0..24).any { k -> val (px, py) = bezier(x0, y0, x1, y1, k / 24.0); hypot(px - x, py - y) < 6 }
        }

        fun bezier(x0: Double, y0: Double, x1: Double, y1: Double, t: Double): Pair<Double, Double> {
            val dx = max(40.0, abs(x1 - x0) * 0.5)
            val cx0 = x0 + dx; val cx1 = x1 - dx
            val u = 1 - t
            return (u * u * u * x0 + 3 * u * u * t * cx0 + 3 * u * t * t * cx1 + t * t * t * x1) to (u * u * u * y0 + 3 * u * u * t * y0 + 3 * u * t * t * y1 + t * t * t * y1)
        }

        fun fit(w: Int, h: Int) {
            if (a.nodes.isEmpty() || w <= 0 || h <= 0) return
            val x0 = a.nodes.minOf { it.x }.toDouble(); val y0 = a.nodes.minOf { it.y }.toDouble()
            val x1 = a.nodes.maxOf { it.x } + NW; val y1 = a.nodes.maxOf { it.y } + NH
            val z = min(1.3, min((w - 120) / (x1 - x0), (h - 140) / (y1 - y0)))
            // Kaputte Koordinaten (NaN/Unendlich) dürfen keinen NaN-Zoom erzeugen
            if (!z.isFinite() || !x0.isFinite() || !y0.isFinite() || !x1.isFinite() || !y1.isFinite()) { zoom = 1.0; ox = 0.0; oy = 0.0; return }
            zoom = z.coerceAtLeast(0.35)
            ox = w / 2.0 - (x0 + x1) / 2 * zoom
            oy = h / 2.0 - (y0 + y1) / 2 * zoom - 16
        }

        private var shownZoom = "100 %"
        fun zoomText() = if (zoom.isFinite()) "${(zoom * 100).roundToInt()} %" else "– %"
        fun updateZoomLabel() { val t = zoomText(); if (t != shownZoom) { shownZoom = t; zoomLabel.label = t } }

        fun zoomAt(x: Double, y: Double, f: Double) {
            val nz = (zoom * f).coerceIn(0.25, 2.5)
            if (!nz.isFinite() || !x.isFinite() || !y.isFinite()) return
            ox = x - (x - ox) * nz / zoom; oy = y - (y - oy) * nz / zoom; zoom = nz
            updateZoomLabel()
            area.queueDraw()
        }

        /** Um die Mitte der Fläche zoomen (Knöpfe, Testbefehl). */
        fun zoomCenter(f: Double) = zoomAt(area.width / 2.0, area.height / 2.0, f)

        /** Zurück auf 100 % um den Punkt ([x], [y]), standardmäßig die Mitte der Fläche. */
        fun resetZoom(x: Double = area.width / 2.0, y: Double = area.height / 2.0) =
            zoomAt(x, y, if (zoom.isFinite() && zoom > 0) 1.0 / zoom else 1.0)

        // ------------------------------------------------------------ Zeichnen

        private val dark get() = org.gnome.adw.StyleManager.getDefault().dark
        private val accent: Triple<Double, Double, Double> get() = runCatching {
            val c = org.gnome.adw.StyleManager.getDefault().accentColorRgba
            Triple(c.readRed().toDouble(), c.readGreen().toDouble(), c.readBlue().toDouble())
        }.getOrDefault(Triple(0.21, 0.52, 0.89))

        private fun Context.rgb(c: Int, alpha: Double = 1.0) = setSourceRGBA(((c shr 16) and 255) / 255.0, ((c shr 8) and 255) / 255.0, (c and 255) / 255.0, alpha)

        private fun Context.round(x: Double, y: Double, w: Double, h: Double, r: Double) {
            newSubPath()
            arc(x + w - r, y + r, r, -Math.PI / 2, 0.0); arc(x + w - r, y + h - r, r, 0.0, Math.PI / 2)
            arc(x + r, y + h - r, r, Math.PI / 2, Math.PI); arc(x + r, y + r, r, Math.PI, Math.PI * 1.5)
            closePath()
        }

        /** Farbe der Knotenart (Akzentstreifen oben). */
        fun kindColor(cmd: String): Int = when (cmd) {
            ActionCommands.SOURCE, ActionCommands.RESULT -> 0x8B8D98
            ActionCommands.EXPORT -> 0x30A46C
            ActionCommands.CONDITION, ActionCommands.MIXER -> 0xF76B15
            ActionCommands.FILTER, ActionCommands.SMART_FILTER -> 0x8E4EC6
            ActionCommands.ADJUST, ActionCommands.ADJUSTMENT_LAYER, ActionCommands.AUTO_TONE, ActionCommands.AUTO_CONTRAST -> 0x0090FF
            else -> 0xFFC53D
        }

        fun draw(cr: Context, w: Int, h: Int) {
            if (needFit) { fit(w, h); needFit = false }
            // Anzeige nicht während des Zeichnens ändern (sonst Neu-Anordnung mitten im Snapshot)
            if (zoomText() != shownZoom) org.gnome.glib.GLib.idleAddOnce { updateZoomLabel() }
            val bg = if (dark) 0x1E1E20 else 0xF4F4F5
            cr.rgb(bg); cr.paint()
            // Punktraster
            val step = GRID * zoom * (if (zoom < 0.6) 2 else 1)
            cr.rgb(if (dark) 0x3A3A3E else 0xD4D4D8)
            var gx = ((ox % step) + step) % step
            while (gx < w) { var gy = ((oy % step) + step) % step; while (gy < h) { cr.rectangle(gx - 0.75, gy - 0.75, 1.5, 1.5); gy += step }; gx += step }
            cr.fill()

            val (ar, ag, ab) = accent
            // Verbindungen
            val toResult = HashSet<Int>()
            run { val st = ArrayDeque(a.nodes.filter { it.step.command == ActionCommands.RESULT }.map { it.id }); while (st.isNotEmpty()) { val n = st.removeLast(); if (toResult.add(n)) a.incoming(n).forEach { st.addLast(it.from) } } }
            val lw = (2.2 * zoom).coerceIn(1.4, 2.6)
            for (l in a.links) {
                val f = a.node(l.from) ?: continue; val t = a.node(l.to) ?: continue
                val (x0, y0) = outPort(f, l.fromPort); val (x1, y1) = inPort(t, l.toPort)
                val dx = max(40.0, abs(x1 - x0) * 0.5)
                cr.moveTo(x0, y0); cr.curveTo(x0 + dx, y0, x1 - dx, y1, x1, y1)
                when {
                    l == selLink -> { cr.setSourceRGB(ar, ag, ab); cr.lineWidth = 3.5 }
                    f.step.command == ActionCommands.CONDITION -> { cr.rgb(if (l.fromPort == 0) 0x30A46C else 0xE5484D, 0.9); cr.lineWidth = lw }
                    else -> { cr.rgb(if (dark) 0x9A9AA2 else 0x71717A, if (l.to in toResult || t.step.command == ActionCommands.EXPORT) 0.95 else 0.6); cr.lineWidth = lw }
                }
                cr.stroke()
            }
            linkFrom?.let { (id, port) ->
                val n = a.node(id) ?: return@let
                val (x0, y0) = outPort(n, port)
                val dx = max(40.0, abs(linkX - x0) * 0.5)
                cr.moveTo(x0, y0); cr.curveTo(x0 + dx, y0, linkX - dx, linkY, linkX, linkY)
                cr.setSourceRGBA(ar, ag, ab, 0.9); cr.lineWidth = 2.5; cr.stroke()
            }

            // Knoten
            val order = ActionRunner.order(a).map { it.id }
            labelRects.clear(); pendingLabels.clear()
            for (n in a.nodes) drawNode(cr, n, order.indexOf(n.id))
            for (f in pendingLabels) f()
            pendingLabels.clear()
            // Leere Aktion: dezenter Hinweis rechts neben der Quelle
            if (a.nodes.size == 1) a.source?.let { src ->
                val l = area.createPangoLayout(tr("Tab oder + fügt den ersten Schritt an"))
                l.fontDescription = org.gnome.pango.FontDescription.fromString("Sans ${"%.2f".format(java.util.Locale.ROOT, (9.5 * zoom).coerceAtLeast(8.0))}")
                cr.rgb(if (dark) 0x8B8D98 else 0x71717A); cr.moveTo(sx(src.x + NW) + 24 * zoom, sy(src.y + NH / 2) - 8 * zoom); PangoCairo.showLayout(cr, l)
            }
        }

        /** Text-Layout mit fester Punktgröße; [width] in Pixeln (≤ 0: ohne Umbruch/Kürzung). */
        fun textLayout(t: String, pt: Double, bold: Boolean, width: Double = 0.0, lines: Int = 1): org.gnome.pango.Layout {
            val l = area.createPangoLayout(t)
            l.fontDescription = org.gnome.pango.FontDescription.fromString("Sans${if (bold) " Bold" else ""} ${"%.2f".format(java.util.Locale.ROOT, pt)}")
            if (width > 0) {
                l.width = (width * org.gnome.pango.Pango.SCALE).toInt(); l.ellipsize = EllipsizeMode.END
                if (lines > 1) { l.height = -lines; l.wrap = org.gnome.pango.WrapMode.WORD_CHAR }
            }
            return l
        }

        fun pixelSize(l: org.gnome.pango.Layout): Pair<Double, Double> {
            val pw = org.javagi.base.Out(0); val ph = org.javagi.base.Out(0); l.getPixelSize(pw, ph)
            return (pw.get() ?: 0).toDouble() to (ph.get() ?: 0).toDouble()
        }

        /** Gemessene Nummernpille: einmal ausmessen, für Breite und Zeichnen verwenden. */
        class Badge(val layout: org.gnome.pango.Layout, val tw: Double, val th: Double) {
            val h get() = th + 2
            val w get() = max(tw + 8, h)
        }

        fun badgeOf(index: Int, pt: Double): Badge {
            val l = textLayout(index.toString(), pt, true)
            val (tw, th) = pixelSize(l)
            return Badge(l, tw, th)
        }

        /** Nummer in Abspielreihenfolge als kleine Pille (wie Resolve); gibt die Breite zurück. */
        fun badge(cr: Context, b: Badge, x: Double, cy: Double, alpha: Double): Double {
            val bh = b.h; val bw = b.w
            cr.newPath(); cr.round(x, cy - bh / 2, bw, bh, bh / 2); cr.rgb(if (dark) 0x46464C else 0xE4E4E7, alpha); cr.fill()
            cr.rgb(if (dark) 0xD4D4D8 else 0x52525B, alpha); cr.moveTo(x + (bw - b.tw) / 2, cy - b.th / 2); PangoCairo.showLayout(cr, b.layout)
            return bw
        }

        /** Zeilenhöhe der Beschreibung; hängt nur von der Schriftgröße ab, daher je Größe einmal messen. */
        private var lineHeightPt = Double.NaN
        private var lineHeightPx = 0.0
        fun lineHeight(pt: Double): Double {
            if (pt != lineHeightPt) { lineHeightPx = pixelSize(textLayout("Ag", pt, false)).second; lineHeightPt = pt }
            return lineHeightPx
        }

        /** Vorschaubild mit Schachbrett in das Rechteck einpassen (ganz sichtbar, mittig, abgerundet). */
        fun drawThumb(cr: Context, th: Thumb, bx: Double, by: Double, bw: Double, bh: Double, alpha: Double) {
            if (bw < 4 || bh < 4) return
            val s = min(bw / th.w, bh / th.h)
            val iw = th.w * s; val ih = th.h * s
            val ix = bx + (bw - iw) / 2; val iy = by + (bh - ih) / 2
            cr.save(); cr.newPath(); cr.round(ix, iy, iw, ih, min(4.0, min(iw, ih) / 4)); cr.clip()
            cr.rgb(0xCCCCCC); cr.paint()
            cr.rgb(0xFFFFFF); val q = 5.0
            var yy = iy; var row = 0
            while (yy < iy + ih) { var xx = ix + (row % 2) * q; while (xx < ix + iw) { cr.rectangle(xx, yy, q, q); xx += 2 * q }; yy += q; row++ }
            cr.fill()
            cr.translate(ix, iy); cr.scale(s, s)
            cr.setSource(th.surface, 0.0, 0.0)
            // Beim Verkleinern sauber filtern statt Treppen
            runCatching { (cr.source as? org.freedesktop.cairo.SurfacePattern)?.filter = org.freedesktop.cairo.Filter.GOOD }
            cr.paintWithAlpha(alpha)
            cr.restore()
        }

        /** Titel über verkleinerten Knoten: Lage (x, y, b, h) für Klicks, Zeichnen nach allen Knoten. */
        private val labelRects = HashMap<Int, DoubleArray>()
        private val pendingLabels = ArrayList<() -> Unit>()

        /**
         * Knoten zeichnen. Statt Inhalte beim Herauszoomen wegzulassen, gibt es Detailstufen:
         * nah = Bild + Titel + Beschreibung, mittel = Bild + Titel, fern = das Bild füllt den Knoten
         * und der Titel steht in lesbarer Größe darüber.
         */
        fun drawNode(cr: Context, n: ActionNode, index: Int) {
            val x = sx(n.x.toDouble()); val y = sy(n.y.toDouble()); val w = NW * zoom; val h = NH * zoom
            val r = max(3.0, 9 * zoom)
            val selected = n.id == sel
            val enabled = n.step.enabled
            val unreachable = index < 0 && n.step.command != ActionCommands.SOURCE
            val alpha = if (!enabled || unreachable) 0.55 else 1.0
            val compact = zoom < COMPACT
            val fg = if (dark) 0xF4F4F5 else 0x18181B
            val dim = if (dark) 0xA1A1AA else 0x71717A
            val (ar, ag, ab) = accent
            cr.newPath()
            // Schatten + Fläche
            cr.round(x + 1, y + max(1.0, 3 * zoom), w, h, r); cr.setSourceRGBA(0.0, 0.0, 0.0, if (dark) 0.35 else 0.10); cr.fill()
            cr.round(x, y, w, h, r); cr.rgb(if (dark) 0x2E2E32 else 0xFFFFFF, alpha); cr.fill()
            // Farbstreifen der Knotenart
            val stripe = max(2.5, 4 * zoom)
            cr.save(); cr.round(x, y, w, h, r); cr.clip()
            cr.rectangle(x, y, w, stripe); cr.rgb(kindColor(n.step.command), alpha); cr.fill()
            cr.restore()

            val th = thumbs[n.id]
            val inLabels = if (compact) emptyList() else ActionCommands.inputLabels(n.step)
            val outLabels = if (compact) emptyList() else ActionCommands.outputLabels(n.step)
            val title = ActionCommands.nodeTitle(n.step)

            if (compact) {
                // Fern: Bild füllt den Knoten, Titel darüber (feste, lesbare Größe)
                val pad = max(2.0, 4 * zoom)
                val inset = max(PORT * zoom, 4.0)   // Anschlüsse nicht über das Bild legen
                if (th != null) drawThumb(cr, th, x + pad + inset, y + stripe + pad, w - 2 * pad - 2 * inset, h - stripe - 2 * pad, alpha)
                val maxW = (NW + 40) * zoom
                val pt = 8.0
                val bdg = if (index > 0) badgeOf(index, 6.5) else null
                val bw = if (bdg != null) bdg.w + 4 else 0.0
                val l = textLayout(title, pt, true, maxW - bw)
                val (tw, tht) = pixelSize(l)
                val total = tw + bw
                val x0 = x + (w - total) / 2
                val cy = y - 4 - tht / 2
                // Titel erst nach allen Knoten zeichnen (liegt sonst unter dem Knoten darüber) und anklickbar machen
                labelRects[n.id] = doubleArrayOf(x0 - 4, cy - tht / 2 - 1, total + 8, tht + 2)
                pendingLabels += {
                    var lx = x0
                    // Hintergrund, damit Verbindungslinien den Titel nicht kreuzen
                    cr.newPath(); cr.round(x0 - 4, cy - tht / 2 - 1, total + 8, tht + 2, (tht + 2) / 2)
                    cr.rgb(if (dark) 0x1E1E20 else 0xF4F4F5, 0.9); cr.fill()
                    if (bdg != null) lx += badge(cr, bdg, lx, cy, alpha) + 4
                    if (selected) cr.setSourceRGB(ar, ag, ab) else cr.rgb(fg, alpha)
                    cr.moveTo(lx, cy - tht / 2); PangoCairo.showLayout(cr, l)
                }
            } else {
                // Eingangsbeschriftungen (z. B. Unten/Oben) innen neben dem Anschluss – nicht auf den Linien
                val labPt = (7.0 * zoom).coerceIn(6.5, 9.0)
                var left = x + 10 * zoom
                if (inLabels.isNotEmpty()) {
                    var lw = 0.0
                    for (i in 0 until ActionCommands.inputs(n.step)) inLabels.getOrNull(i)?.let { t ->
                        val l = textLayout(t, labPt, false); val (tw, tht) = pixelSize(l)
                        val (_, py) = inPort(n, i)
                        cr.rgb(dim, alpha); cr.moveTo(x + PORT * zoom + 4, py - tht / 2); PangoCairo.showLayout(cr, l)
                        lw = max(lw, tw)
                    }
                    left = x + PORT * zoom + 4 + lw + 6 * zoom
                }
                var right = x + w - 12 * zoom
                if (outLabels.isNotEmpty()) {
                    var lw = 0.0
                    for (i in 0 until ActionCommands.outputs(n.step)) outLabels.getOrNull(i)?.let { t ->
                        val l = textLayout(t, labPt, false); val (tw, tht) = pixelSize(l)
                        val (px, py) = outPort(n, i)
                        cr.rgb(dim, alpha); cr.moveTo(px - PORT * zoom - 4 - tw, py - tht / 2); PangoCairo.showLayout(cr, l)
                        lw = max(lw, tw)
                    }
                    right = x + w - PORT * zoom - 4 - lw - 6 * zoom
                }
                // Vorschaubild links, volle Höhe
                val pad = 8 * zoom
                val top = y + stripe + pad * 0.75; val bot = y + h - pad
                if (th != null) {
                    val bw = THUMB_W * zoom
                    drawThumb(cr, th, left, top, bw, bot - top, alpha)
                    left += bw + 8 * zoom
                }
                val textW = right - left
                if (textW > 16) {
                    // Schrift wächst mit dem Zoom, bleibt aber lesbar
                    val tPt = (9.5 * zoom).coerceIn(8.0, 14.0)
                    val sPt = (8.5 * zoom).coerceIn(7.0, 12.0)
                    val bPt = tPt * 0.8
                    val bdg = if (index > 0) badgeOf(index, bPt) else null
                    val l1 = textLayout(title, tPt, true, textW - (if (bdg != null) bdg.w + 5 else 0.0))
                    val (_, h1) = pixelSize(l1)
                    val sub = when {
                        !enabled -> tr("Aus – Bild läuft unverändert durch")
                        unreachable -> tr("Nicht verbunden")
                        n.step.command == ActionCommands.SOURCE -> c.session?.name ?: tr("Offenes Bild oder Datei im Stapel")
                        else -> n.step.summary.ifBlank { n.step.label }
                    }
                    val room = bot - top
                    val oneLine = lineHeight(sPt)
                    val subLines = when { room >= h1 + 2 + 2 * oneLine -> 2; room >= h1 + 2 + oneLine -> 1; else -> 0 }
                    val l2 = if (subLines > 0 && sub.isNotBlank()) textLayout(sub, sPt, false, textW, subLines) else null
                    val h2 = l2?.let { pixelSize(it).second } ?: 0.0
                    val blockH = h1 + (if (l2 != null) 2 + h2 else 0.0)
                    var ty = top + (room - blockH) / 2
                    var tx = left
                    if (bdg != null) tx += badge(cr, bdg, tx, ty + h1 / 2, alpha) + 5
                    cr.rgb(fg, alpha); cr.moveTo(tx, ty); PangoCairo.showLayout(cr, l1)
                    if (l2 != null) { ty += h1 + 2; cr.rgb(dim, alpha); cr.moveTo(left, ty); PangoCairo.showLayout(cr, l2) }
                }
            }

            // Rahmen zuletzt (über dem Bild)
            cr.newPath(); cr.round(x, y, w, h, r)
            if (selected) { cr.setSourceRGB(ar, ag, ab); cr.lineWidth = 2.5 } else { cr.rgb(if (dark) 0x46464C else 0xD4D4D8); cr.lineWidth = 1.0 }
            cr.stroke()

            // Anschlüsse
            val pr = max(PORT * zoom, 4.0)
            fun port(px: Double, py: Double, filled: Boolean, color: Int?) {
                cr.newPath()
                cr.arc(px, py, pr, 0.0, Math.PI * 2)
                cr.rgb(if (dark) 0x1E1E20 else 0xFFFFFF); cr.fillPreserve()
                if (color != null) cr.rgb(color) else cr.rgb(dim)
                cr.lineWidth = if (pr < 6) 1.5 else 2.0; cr.stroke()
                if (filled) { cr.newPath(); cr.arc(px, py, pr * 0.45, 0.0, Math.PI * 2); if (color != null) cr.rgb(color) else cr.rgb(dim); cr.fill() }
            }
            for (i in 0 until ActionCommands.inputs(n.step)) {
                val (px, py) = inPort(n, i)
                port(px, py, a.links.any { it.to == n.id && it.toPort == i }, null)
            }
            for (i in 0 until ActionCommands.outputs(n.step)) {
                val (px, py) = outPort(n, i)
                val col = if (n.step.command == ActionCommands.CONDITION) (if (i == 0) 0x30A46C else 0xE5484D) else null
                port(px, py, a.links.any { it.from == n.id && it.fromPort == i }, col)
            }
        }

        // ------------------------------------------------------------ Eingabe

        fun setupInput() {
            val drag = org.gnome.gtk.GestureDrag().apply { button = 0 }
            drag.onDragBegin { x, y ->
                area.grabFocus()
                bx = x; by = y; moved = false
                val btn = drag.currentButton
                val out = outPortAt(x, y)
                val inp = if (out == null) inPortAt(x, y)?.takeIf { p -> nodeAt(x, y) == null || run { val n = a.node(p.first)!!; val (px, py) = inPort(n, p.second); hypot(px - x, py - y) < 14 } } else null
                val node = nodeAt(x, y)
                when {
                    btn == 2 || btn == 3 && node == null -> { mode = Mode.PAN; startOx = ox; startOy = oy }
                    btn == 3 -> { mode = Mode.NONE }
                    out != null -> { mode = Mode.LINK; linkFrom = out; linkX = x; linkY = y }
                    inp != null && a.links.any { it.to == inp.first && it.toPort == inp.second } -> {
                        // Vorhandene Verbindung am Eingang abziehen und neu legen
                        val l = a.links.first { it.to == inp.first && it.toPort == inp.second }
                        change(a.copy(links = a.links - l), rebuild = false)
                        mode = Mode.LINK; linkFrom = l.from to l.fromPort; linkX = x; linkY = y
                    }
                    node != null -> {
                        mode = Mode.MOVE; moveStart = node.x to node.y
                        if (sel != node.id || selLink != null) { sel = node.id; selLink = null; rebuildInspector() }
                    }
                    else -> {
                        val l = linkAt(x, y)
                        if (l != null) { selLink = l; sel = null; mode = Mode.NONE; rebuildInspector() }
                        else { if (sel != null || selLink != null) { sel = null; selLink = null; rebuildInspector() }; mode = Mode.PAN; startOx = ox; startOy = oy }
                    }
                }
                area.queueDraw()
            }
            drag.onDragUpdate { dx, dy ->
                if (abs(dx) + abs(dy) > 3) moved = true
                when (mode) {
                    Mode.PAN -> { ox = startOx + dx; oy = startOy + dy }
                    Mode.MOVE -> if (moved) {
                        val id = sel ?: return@onDragUpdate
                        val (x0, y0) = moveStart ?: return@onDragUpdate
                        val nx = snap(x0 + dx / zoom).toFloat(); val ny = snap(y0 + dy / zoom).toFloat()
                        val n = a.node(id) ?: return@onDragUpdate
                        if (n.x != nx || n.y != ny) {
                            val next = a.copy(nodes = a.nodes.map { if (it.id == id) it.copy(x = nx, y = ny) else it })
                            // Verschieben: ein Rückgängig-Schritt je Zug, ohne Vorschau neu zu rechnen
                            if (mergeKey != "move:$id:$bx:$by") { undo.addLast(a); redo.clear(); mergeKey = "move:$id:$bx:$by" }
                            a = next; dirty = true; updateButtons()
                        }
                    }
                    Mode.LINK -> { linkX = bx + dx; linkY = by + dy }
                    else -> {}
                }
                area.queueDraw()
            }
            drag.onDragEnd { dx, dy ->
                val ex = bx + dx; val ey = by + dy
                when (mode) {
                    Mode.LINK -> {
                        val from = linkFrom
                        linkFrom = null
                        if (from != null) {
                            val target = inPortAt(ex, ey, slack = 8.0)
                            if (target != null) connect(from.first, from.second, target.first, target.second)
                            else if (moved) catalogAt(ex, ey, from)   // ins Leere gezogen: Knoten auswählen
                        }
                    }
                    else -> {}
                }
                mode = Mode.NONE
                area.queueDraw()
            }
            area.addController(drag)

            val click = org.gnome.gtk.GestureClick().apply { button = 0 }
            click.onPressed { n, x, y ->
                val node = nodeAt(x, y)
                when {
                    click.currentButton == 3 -> node?.let { sel = it.id; selLink = null; rebuildInspector(); area.queueDraw(); contextMenu(it, x, y) } ?: catalogAt(x, y, null)
                    n == 2 && node == null -> catalogAt(x, y, null)
                    n == 2 && node != null && hasEffectSettings(node.step) -> { sel = node.id; selLink = null; rebuildInspector(); area.queueDraw(); openEffect(node.id) }
                    n == 2 && node != null && node.step.command != ActionCommands.SOURCE && node.step.command != ActionCommands.RESULT ->
                        updateStep(node.id, node.step.copy(enabled = !node.step.enabled), null, rebuild = true)
                }
            }
            area.addController(click)

            val motion = org.gnome.gtk.EventControllerMotion()
            motion.onMotion { x, y -> mouseX = x; mouseY = y; mouseInside = true }
            motion.onEnter { x, y -> mouseX = x; mouseY = y; mouseInside = true }
            motion.onLeave { mouseInside = false }
            area.addController(motion)

            val scroll = org.gnome.gtk.EventControllerScroll(org.gnome.gtk.EventControllerScrollFlags.BOTH_AXES)
            scroll.onScroll { dx, dy ->
                if (scroll.currentEventState.contains(ModifierType.CONTROL_MASK)) zoomAt(mouseX, mouseY, if (dy < 0) 1.12 else 1 / 1.12)
                else { ox -= dx * 30; oy -= dy * 30; area.queueDraw() }
                true
            }
            area.addController(scroll)

            val keys = org.gnome.gtk.EventControllerKey()
            keys.onKeyPressed { k, code, st ->
                val ctrl = st.contains(ModifierType.CONTROL_MASK); val shift = st.contains(ModifierType.SHIFT_MASK)
                when {
                    k == org.gnome.gdk.Gdk.KEY_Delete || k == org.gnome.gdk.Gdk.KEY_BackSpace -> { deleteSelection(); true }
                    ctrl && (k == org.gnome.gdk.Gdk.KEY_z || k == org.gnome.gdk.Gdk.KEY_Z) -> { if (shift) redo() else undo(); true }
                    ctrl && k == org.gnome.gdk.Gdk.KEY_y -> { redo(); true }
                    ctrl && k == org.gnome.gdk.Gdk.KEY_d -> { duplicateSelection(); true }
                    !ctrl && (k == org.gnome.gdk.Gdk.KEY_f || k == org.gnome.gdk.Gdk.KEY_Home) -> { needFit = true; area.queueDraw(); true }
                    !ctrl && k == org.gnome.gdk.Gdk.KEY_e -> { sel?.let { id -> a.node(id)?.takeIf { it.step.command != ActionCommands.SOURCE }?.let { n -> updateStep(id, n.step.copy(enabled = !n.step.enabled), null, true) } }; true }
                    !ctrl && (k == org.gnome.gdk.Gdk.KEY_1 || k == org.gnome.gdk.Gdk.KEY_KP_1 || code == 10) -> {
                        if (mouseInside) resetZoom(mouseX, mouseY) else resetZoom(); true
                    }
                    k == org.gnome.gdk.Gdk.KEY_Tab -> { catalogAt(mouseX, mouseY, null); true }
                    else -> false
                }
            }
            area.addController(keys)
        }

        fun contextMenu(n: ActionNode, x: Double, y: Double) {
            val pop = Popover()
            val box = Box(Orientation.VERTICAL, 0)
            fun item(label: String, enabled: Boolean = true, act: () -> Unit) = box.append(Button.withLabel(label).apply {
                addCssClass("flat"); (child as? Label)?.xalign = 0f; sensitive = enabled
                onClicked { pop.popdown(); act() }
            })
            val fixed = n.step.command == ActionCommands.SOURCE
            item(if (n.step.enabled) tr("Ausschalten (E)") else tr("Einschalten (E)"), !fixed) { updateStep(n.id, n.step.copy(enabled = !n.step.enabled), null, true) }
            item(tr("Duplizieren (Strg+D)"), !fixed) { duplicateSelection() }
            item(tr("Verbindungen lösen")) { change(a.copy(links = a.links.filter { it.from != n.id && it.to != n.id })) }
            item(tr("Löschen (Entf)"), !fixed) { deleteSelection() }
            pop.child = box
            pop.setParent(area)
            pop.setPointingTo(Arena.rect(x, y))
            pop.onClosed { org.gnome.glib.GLib.idleAddOnce { pop.unparent() } }
            pop.popup()
        }

        // ------------------------------------------------------------ Inspektor

        fun rebuildInspector() {
            var ch = inspector.firstChild
            while (ch != null) { val nx = ch.nextSibling; inspector.remove(ch); ch = nx }
            val n = sel?.let { a.node(it) }
            when {
                selLink != null -> linkInspector(selLink!!)
                n != null -> nodeInspector(n)
                else -> actionInspector()
            }
            previewBox()
        }

        fun linkInspector(l: ActionLink) {
            val f = a.node(l.from); val t = a.node(l.to)
            inspector.append(PreferencesGroup().apply {
                title = tr("Verbindung")
                description = markup("${f?.step?.label ?: "?"} → ${t?.step?.label ?: "?"}")
                add(org.gnome.adw.ButtonRow().apply { title = tr("Verbindung löschen"); addCssClass("destructive-action"); onActivated { deleteSelection() } })
            })
        }

        fun actionInspector() {
            val g = PreferencesGroup().apply {
                title = tr("Aktion")
                description = markup(when (val ch = a.chain()) {
                    null -> tr("Graph mit {0} Knoten. Abgespielt wird von der Quelle aus; Verzweigungen arbeiten mit Kopien des Bildes.", a.nodes.size - 1)
                    else -> when (ch.size) {
                        0 -> tr("Noch leer. Mit „Knoten“ oder Tab einen Schritt hinzufügen, oder im Aktionen-Bedienfeld aufnehmen.")
                        1 -> tr("Kette mit 1 Schritt – wie eine Photoshop-Aktion.")
                        else -> tr("Kette mit {0} Schritten – wie eine Photoshop-Aktion.", ch.size)
                    }
                })
            }
            g.add(SwitchRow().apply {
                title = tr("Nicht-destruktiv abspielen")
                subtitle = tr("Filter als Smartfilter, Korrekturen als Einstellungsebenen")
                active = a.nonDestructive
                onNotify("active") { _ -> if (active != a.nonDestructive) change(a.copy(nonDestructive = active), rebuild = false) }
            })
            val colors = listOf(tr("Keine"), tr("Rot"), tr("Orange"), tr("Gelb"), tr("Grün"), tr("Blau"), tr("Violett"), tr("Grau"))
            g.add(org.gnome.adw.ComboRow().apply {
                title = tr("Farbe")
                model = org.gnome.gtk.StringList(colors.toTypedArray())
                selected = a.color.coerceIn(0, colors.size - 1)
                onNotify("selected") { _ -> if (selected != a.color) change(a.copy(color = selected), rebuild = false) }
            })
            inspector.append(g)
        }

        /** Kurzhilfe hinter dem „?“-Knopf statt dauerhaft im Inspektor. */
        fun helpButton(): Widget {
            val pop = Popover()
            val box = Box(Orientation.VERTICAL, 10).apply { marginStart = 12; marginEnd = 12; marginTop = 12; marginBottom = 12; setSizeRequest(320, -1) }
            for ((t, d) in listOf(
                tr("Knoten einfügen") to tr("Tab, Doppelklick ins Leere oder +. Ist ein Knoten gewählt, kommt der neue dahinter."),
                tr("Verbinden") to tr("Vom Ausgang (rechts) zum Eingang (links) ziehen. Ins Leere ziehen öffnet die Knotenauswahl."),
                tr("Verzweigen") to tr("Einen Ausgang an mehrere Knoten ziehen – jeder Zweig bekommt eine Kopie, z. B. mehrere Exportgrößen."),
                tr("Bedingung") to tr("Ja/Nein-Ausgang nach Format, Größe, Transparenz oder Dateiname."),
                tr("Mischer") to tr("Zwei Zweige als Ebenen mit Füllmethode zusammenführen (z. B. Orton-Effekt)."),
                tr("Ergebnis") to tr("Was hier ankommt, wird zum offenen Bild. Ohne Ergebnis-Knoten bleibt es beim Hauptzweig."),
                tr("Tasten") to tr("Entf löschen · E ein/aus · Strg+D duplizieren · F alles zeigen · Strg+Mausrad zoomen"),
            )) box.append(Box(Orientation.VERTICAL, 2).apply {
                append(Label(t).apply { xalign = 0f; addCssClass("heading") })
                append(Label(d).apply { xalign = 0f; wrap = true; maxWidthChars = 40; addCssClass("dim-label") })
            })
            pop.child = box
            return org.gnome.gtk.MenuButton().apply { iconName = "help-about-symbolic"; tooltipText = tr("Kurzhilfe"); popover = pop }
        }

        fun nodeInspector(n: ActionNode) {
            val s = n.step
            val g = PreferencesGroup().apply {
                title = ActionCommands.title(s.command)
                description = markup(help(s.command))
            }
            if (s.command != ActionCommands.SOURCE && s.command != ActionCommands.RESULT) {
                g.headerSuffix = Button.fromIconName("user-trash-symbolic").apply { addCssClass("flat"); tooltipText = tr("Knoten löschen (Entf)"); onClicked { deleteSelection() } }
                g.add(SwitchRow().apply {
                    title = tr("Aktiv")
                    subtitle = tr("Aus: das Bild läuft unverändert durch")
                    active = s.enabled
                    onNotify("active") { _ -> if (active != a.node(n.id)?.step?.enabled) updateStep(n.id, a.node(n.id)!!.step.copy(enabled = active), null, rebuild = false) }
                })
            }
            inspector.append(g)
            val ps = ActionCommands.params(s).filter { it.visibleIf?.invoke(s) != false }
            if (ps.isEmpty()) return
            val vals = PreferencesGroup().apply { title = tr("Einstellungen") }
            for (p in ps) paramRow(n.id, p, vals)
            inspector.append(vals)
            if (hasEffectSettings(s)) inspector.append(PreferencesGroup().apply {
                title = tr("Werte")
                description = tr("Dieselben Bedienfelder wie bei Einstellungsebenen, in einem eigenen Fenster (auch: Doppelklick auf den Knoten).")
                add(org.gnome.adw.ButtonRow().apply {
                    title = tr("Einstellungen öffnen …"); startIconName = "emblem-system-symbolic"
                    onActivated { openEffect(n.id) }
                })
            })
            if (s.command == ActionCommands.EXPORT) exportRows(n.id)
            if (s.command == ActionCommands.EXPORT || s.command == ActionCommands.CONDITION) inspector.append(Label(tr("Platzhalter im Namen: {name} Dateiname · {n} laufende Nummer · {w}/{h} Größe · {date} Datum")).apply {
                addCssClass("caption"); addCssClass("dim-label"); wrap = true; xalign = 0f; visible = s.command == ActionCommands.EXPORT
            })
        }

        fun help(cmd: String): String = when (cmd) {
            ActionCommands.SOURCE -> tr("Das Bild, auf dem die Aktion läuft (offenes Bild oder Datei im Stapel).")
            ActionCommands.RESULT -> tr("Was hier ankommt, wird zum offenen Bild.")
            ActionCommands.CONDITION -> tr("Leitet das Bild in den Ja- oder Nein-Ausgang.")
            ActionCommands.MIXER -> tr("Legt den oberen Zweig als Ebene über den unteren.")
            ActionCommands.EXPORT -> tr("Schreibt eine Datei; das Bild läuft unverändert weiter.")
            else -> ""
        }

        private fun currentStep(id: Int) = a.node(id)?.step

        fun paramRow(id: Int, p: ActionParam, g: PreferencesGroup) {
            val s = currentStep(id) ?: return
            val value = s.str(p.key, p.default)
            when (p.kind) {
                ActionParam.Kind.NUMBER -> {
                    val row = org.gnome.adw.SpinRow.withRange(p.min.toDouble(), p.max.toDouble(), if (p.decimals == 0) 1.0 else Math.pow(10.0, -p.decimals.toDouble()))
                    row.title = p.label; row.digits = p.decimals
                    row.value = value.toDoubleOrNull() ?: p.default.toDouble()
                    row.onNotify("value") { _ ->
                        val cur = currentStep(id) ?: return@onNotify
                        val v = ActionStep.fmt(if (p.decimals == 0) row.value.roundToInt().toFloat() else row.value.toFloat())
                        if (cur.str(p.key) != v) updateStep(id, cur.with(p.key, v), p.key)
                    }
                    g.add(row)
                }
                ActionParam.Kind.SWITCH -> g.add(SwitchRow().apply {
                    title = p.label; active = value == "1" || value == "true"
                    onNotify("active") { _ -> val cur = currentStep(id) ?: return@onNotify; if (cur.bool(p.key) != active) updateStep(id, cur.with(p.key, active), null) }
                })
                ActionParam.Kind.TEXT -> g.add(org.gnome.adw.EntryRow().apply {
                    title = p.label; text = value
                    onChanged { val cur = currentStep(id) ?: return@onChanged; val t = text.toString(); if (cur.str(p.key) != t) updateStep(id, cur.with(p.key, t), p.key) }
                })
                ActionParam.Kind.CHOICE -> choiceRow(g, p.label, p.choices, value) { v ->
                    val cur = currentStep(id) ?: return@choiceRow
                    if (cur.str(p.key) != v) updateStep(id, ActionCommands.reset(cur.with(p.key, v), p.key), null, rebuild = true)
                }
                ActionParam.Kind.FILTER -> choiceRow(g, p.label, FilterCatalog.specs.map { it.id to it.label }, value) { v ->
                    val cur = currentStep(id) ?: return@choiceRow
                    if (cur.str("id") != v) updateStep(id, ActionCommands.reset(cur.with("id", v), "id"), null, rebuild = true)
                }
                ActionParam.Kind.ADJUSTMENT -> choiceRow(g, p.label, AdjustmentType.entries.map { it.name to it.label }, value) { v ->
                    val cur = currentStep(id) ?: return@choiceRow
                    if (cur.str("type") != v) updateStep(id, ActionCommands.reset(cur.with("type", v), "type"), null, rebuild = true)
                }
                ActionParam.Kind.EXPORT_PRESET -> {}   // eigene Gruppe, siehe exportRows
            }
        }

        fun choiceRow(g: PreferencesGroup, label: String, choices: List<Pair<String, String>>, value: String, set: (String) -> Unit) {
            g.add(org.gnome.adw.ComboRow().apply {
                title = label
                model = org.gnome.gtk.StringList(choices.map { it.second }.toTypedArray())
                selected = choices.indexOfFirst { it.first == value }.coerceAtLeast(0)
                onNotify("selected") { _ -> choices.getOrNull(selected)?.let { set(it.first) } }
            })
        }

        // ------------------------------------------------------------ Einstellungsfenster

        private val effectPanel by lazy { PropertiesPanel { effectWin?.visible = false } }
        private var effectWin: org.gnome.adw.Window? = null

        fun hasEffectSettings(s: ActionStep) = when (s.command) {
            ActionCommands.ADJUST, ActionCommands.ADJUSTMENT_LAYER -> ActionCommands.adjustment(s) != null
            ActionCommands.FILTER, ActionCommands.SMART_FILTER -> FilterCatalog.byId(s.str("id"))?.params?.isNotEmpty() == true
            else -> false
        }

        /**
         * Einstellungen des Knotens [id] in einem eigenen, verschiebbaren Fenster – Korrekturen mit
         * denselben Bedienfeldern wie Einstellungsebenen (Kurven, Tonwerte, Farbtabelle …), Filter
         * mit ihren Reglern. Änderungen gehen sofort in den Knoten (Vorschau läuft mit);
         * „Abbrechen“ stellt den Stand vor dem Öffnen wieder her.
         */
        fun openEffect(id: Int) {
            if (effectPanel.open) effectPanel.close(true)
            val s0 = currentStep(id) ?: return
            fun done(ok: Boolean) {
                if (!ok) currentStep(id)?.let { cur -> updateStep(id, cur.copy(params = s0.params), null, rebuild = true) }
                else rebuildInspector()
            }
            when (s0.command) {
                ActionCommands.ADJUST, ActionCommands.ADJUSTMENT_LAYER -> {
                    val adj = ActionCommands.adjustment(s0) ?: return
                    effectPanel.showNodeAdjustment(adj, null, c, send = { a2 ->
                        currentStep(id)?.let { cur -> updateStep(id, ActionCommands.withAdjustment(cur, a2), "fxwin") }
                    }, done = ::done)
                }
                ActionCommands.FILTER, ActionCommands.SMART_FILTER -> {
                    val spec = FilterCatalog.byId(s0.str("id")) ?: return
                    val start = ActionCommands.filterValues(s0) ?: return
                    effectPanel.showNodeFilter(spec, start, send = { v ->
                        currentStep(id)?.let { cur -> updateStep(id, cur.copy(params = cur.params + v.mapIndexed { i, x -> "v$i" to ActionStep.fmt(x) }), "fxwin") }
                    }, done = ::done)
                }
                else -> return
            }
            val w = effectWin ?: FloatingPanel.create(parent, tr("Knoteneinstellungen"), effectPanel.widget) { if (effectPanel.open) effectPanel.close(true) }
                .also { w -> effectWin = w; effectPanel.titleChanged = { t -> w.title = t } }
            w.present()
        }

        fun effectWindow() = effectWin
        /** Fenster schließen, wenn der Editor zugeht (übernimmt den Stand). */
        fun closeEffect() { if (effectPanel.open) effectPanel.close(true); effectWin?.destroy(); effectWin = null }

        /** Werte der Korrektur (Regler wie im Eigenschaften-Bedienfeld). */
        fun adjustmentRows(id: Int) {
            val adj = currentStep(id)?.let { ActionCommands.adjustment(it) } ?: return
            val ps: List<AdjParam> = adj.params()
            if (ps.isEmpty()) return
            val g = PreferencesGroup().apply { title = tr("Werte") }
            ps.forEachIndexed { i, p ->
                if (p.kind == AdjParam.Kind.SWITCH) g.add(SwitchRow().apply {
                    title = p.label; active = p.value >= 0.5f
                    onNotify("active") { _ -> setAdj(id, i, if (active) 1f else 0f) }
                }) else {
                    val row = org.gnome.adw.SpinRow.withRange(p.min.toDouble(), p.max.toDouble(), if (p.decimals == 0) 1.0 else Math.pow(10.0, -p.decimals.toDouble()))
                    row.title = p.label; row.digits = p.decimals; row.value = p.value.toDouble()
                    row.onNotify("value") { _ -> setAdj(id, i, row.value.toFloat()) }
                    g.add(row)
                }
            }
            inspector.append(g)
        }

        fun setAdj(id: Int, i: Int, v: Float) {
            val cur = currentStep(id) ?: return
            val adj = ActionCommands.adjustment(cur) ?: return
            val vals = adj.params().map { it.value }.toFloatArray()
            if (vals.getOrNull(i) == v) return
            vals[i] = v
            updateStep(id, ActionCommands.withAdjustment(cur, adj.withValues(vals)), "adj$i")
        }

        /** Exportvorgabe: Format, Qualität, Größe, Namenszusatz, sRGB. */
        fun exportRows(id: Int) {
            val p0 = currentStep(id)?.let { ActionCommands.preset(it) } ?: return
            fun set(p: ExportPreset, key: String?) { val cur = currentStep(id) ?: return; if (ActionCommands.preset(cur) != p) updateStep(id, cur.with("preset", p.encode()), key?.let { "preset:$it" }, rebuild = key == null) }
            val g = PreferencesGroup().apply { title = tr("Datei") }
            choiceRow(g, tr("Format"), ExportFormat.entries.map { it.name to it.label }, p0.format.name) { v -> currentStep(id)?.let { set(ActionCommands.preset(it).copy(format = ExportFormat.valueOf(v)), null) } }
            if (p0.format.lossy) g.add(org.gnome.adw.SpinRow.withRange(1.0, 100.0, 1.0).apply {
                title = tr("Qualität"); value = p0.quality.toDouble()
                onNotify("value") { _ -> currentStep(id)?.let { set(ActionCommands.preset(it).copy(quality = value.roundToInt()), "q") } }
            })
            g.add(org.gnome.adw.SpinRow.withRange(0.0, 30000.0, 1.0).apply {
                title = tr("Lange Kante (px)"); subtitle = tr("0 = Originalgröße"); value = p0.longEdge.toDouble()
                onNotify("value") { _ -> currentStep(id)?.let { set(ActionCommands.preset(it).copy(longEdge = value.roundToInt()), "le") } }
            })
            g.add(org.gnome.adw.EntryRow().apply {
                title = tr("Namenszusatz"); text = p0.suffix
                onChanged { currentStep(id)?.let { set(ActionCommands.preset(it).copy(suffix = text.toString()), "sfx") } }
            })
            g.add(SwitchRow().apply {
                title = tr("In sRGB umwandeln"); active = p0.srgb
                onNotify("active") { _ -> currentStep(id)?.let { set(ActionCommands.preset(it).copy(srgb = active), "srgb") } }
            })
            inspector.append(g)
        }

        // ------------------------------------------------------------ Vorschau

        private var previewPicture: org.gnome.gtk.Picture? = null
        private var previewLabel: Label? = null

        fun previewBox() {
            if (c.session == null) {
                inspector.append(Label(tr("Öffne ein Bild, um an jedem Knoten eine Vorschau zu sehen.")).apply { addCssClass("dim-label"); wrap = true; xalign = 0f })
                return
            }
            val g = PreferencesGroup().apply { title = tr("Vorschau") }
            val pic = org.gnome.gtk.Picture().apply { canShrink = true; contentFit = org.gnome.gtk.ContentFit.CONTAIN; setSizeRequest(-1, 200); addCssClass("card") }
            val lab = Label("").apply { addCssClass("caption"); addCssClass("dim-label"); xalign = 0f; wrap = true; marginTop = 6 }
            g.add(Box(Orientation.VERTICAL, 0).apply { append(pic); append(lab) })
            inspector.append(g)
            previewPicture = pic; previewLabel = lab
            showPreview()
        }

        /** Vorschau des gewählten Knotens (sonst des Ergebnisses/letzten Knotens) zeigen. */
        fun showPreview() {
            val pic = previewPicture ?: return
            val id = sel ?: a.nodes.firstOrNull { it.step.command == ActionCommands.RESULT }?.id ?: ActionRunner.order(a).lastOrNull()?.id
            val th = id?.let { thumbs[it] }
            pic.paintable = th?.let { textures[id] }
            previewLabel?.label = previewError ?: when {
                th == null && !previewDone -> tr("Vorschau wird berechnet …")
                th == null && id != null -> tr("Dieser Knoten wird beim Abspielen nicht erreicht.")
                sel == null -> tr("Ergebnis (verkleinerte Kopie des offenen Bildes)")
                else -> tr("Bild nach diesem Knoten")
            }
        }

        private val textures = HashMap<Int, org.gnome.gdk.Texture>()

        fun schedulePreview() {
            if (c.session == null) return
            previewWanted = true
            if (previewTimer || previewRunning) return
            previewTimer = true
            org.gnome.glib.GLib.timeoutAddOnce(220) { previewTimer = false; runPreview() }
        }

        fun runPreview() {
            if (!previewWanted || previewRunning) return
            val s = c.session ?: return
            previewWanted = false; previewRunning = true
            val act = a
            Engine.call({
                val b = base ?: run {
                    val d = s.editor.doc.duplicate()
                    val e = CoreEditor(d)
                    val sc = 360.0 / max(d.width, d.height)
                    if (sc < 1) e.resizeImage(max(1, (d.width * sc).roundToInt()), max(1, (d.height * sc).roundToInt()))
                    e.doc
                }.also { base = it }
                val out = HashMap<Int, Triple<IntArray, Int, Int>>()
                val ed = CoreEditor(b.duplicate())
                val host = object : ActionHost {
                    override val sourceName = s.name
                    override val preview = true
                    override fun export(doc: Document, preset: ExportPreset, folder: String, fileName: String) {}
                }
                val err = try {
                    ActionRunner.run(act, ed, host) { n, e -> out[n.id] = render(e.doc) }
                    null
                } catch (ex: ActionException) { ex.message }
                catch (ex: Exception) { ex.message ?: ex.toString() }
                out to err
            }) { r ->
                previewRunning = false
                previewDone = true
                r.onFailure { ex ->
                    previewError = tr("Vorschau: {0}", ex.message ?: ex.toString())
                    status.label = previewError ?: ""
                    showPreview()
                }
                r.onSuccess { (out, err) ->
                    thumbs.clear(); textures.clear()
                    for ((id, t) in out) {
                        val (px, w, h) = t
                        thumbs[id] = Thumb(surface(px, w, h), w, h)
                        textures[id] = org.gnome.gdk.MemoryTexture(w, h, org.gnome.gdk.MemoryFormat.B8G8R8A8, CanvasView.toBytes(px), w * 4L)
                    }
                    previewError = err?.let { tr("Vorschau: {0}", it) }
                    status.label = previewError ?: ""
                    area.queueDraw(); showPreview()
                }
                if (previewWanted) schedulePreview()
            }
        }

        /** Verkleinert rendern (höchstens ~360 px lange Kante). */
        fun render(doc: Document): Triple<IntArray, Int, Int> {
            val step = max(1, ceil(max(doc.width, doc.height) / 360.0).toInt())
            val w = (doc.width + step - 1) / step; val h = (doc.height + step - 1) / step
            return Triple(Compositor.renderArgbSampled(doc, IntRect(0, 0, w, h), step), w, h)
        }

        fun surface(px: IntArray, w: Int, h: Int): ImageSurface {
            val s = ImageSurface.create(Format.ARGB32, w, h)
            val stride = s.stride
            val data = s.data.reinterpret(stride.toLong() * h)
            for (y in 0 until h) for (x in 0 until w) {
                // Cairo erwartet vormultipliziertes ARGB
                val v = px[y * w + x]; val al = v ushr 24
                val pm = if (al == 255) v else if (al == 0) 0 else {
                    val r = ((v shr 16) and 255) * al / 255; val g = ((v shr 8) and 255) * al / 255; val b = (v and 255) * al / 255
                    (al shl 24) or (r shl 16) or (g shl 8) or b
                }
                data.set(ValueLayout.JAVA_INT, y.toLong() * stride + x * 4L, pm)
            }
            s.markDirty()
            return s
        }
    }

    private fun markup(t: String) = org.gnome.glib.GLib.markupEscapeText(t, -1)

    /** Hilfsrechteck für Popover-Ziele. */
    private object Arena {
        fun rect(x: Double, y: Double): org.gnome.gdk.Rectangle = org.gnome.gdk.Rectangle().apply {
            writeX(x.toInt()); writeY(y.toInt()); writeWidth(1); writeHeight(1)
        }
    }
}
