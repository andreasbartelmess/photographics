package de.photographics.gnome

import de.photographics.core.adjust.AdjParam
import de.photographics.core.adjust.Adjustment
import de.photographics.core.adjust.AdjustmentType
import de.photographics.core.adjust.CurvesAdj
import de.photographics.core.adjust.Histogram
import de.photographics.core.doc.TextAlign
import de.photographics.core.doc.TextStyle
import de.photographics.core.tr
import org.gnome.gdk.RGBA
import org.gnome.gtk.Adjustment as GtkAdjustment
import org.gnome.gtk.Align
import org.gnome.gtk.Box
import org.gnome.gtk.Button
import org.gnome.gtk.CheckButton
import org.gnome.gtk.DropDown
import org.gnome.gtk.GestureClick
import org.gnome.gtk.GestureDrag
import org.gnome.gtk.Label
import org.gnome.gtk.Orientation
import org.gnome.gtk.PolicyType
import org.gnome.gtk.Scale
import org.gnome.gtk.ScrolledWindow
import org.gnome.gtk.Snapshot
import org.gnome.gtk.SpinButton
import org.gnome.gtk.TextView
import org.gnome.gtk.ToggleButton
import org.gnome.gtk.Widget
import org.gnome.gtk.WrapMode
import java.lang.foreign.MemorySegment
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Eigenschaften in der Seitenleiste (statt eines Dialogs, damit das Bild sichtbar bleibt): Regler
 * für Filter, direkte Korrekturen, Einstellungsebenen und die Textbearbeitung. Oben Titel mit
 * „Abbrechen“ und „Anwenden“.
 */
class PropertiesPanel(private val onClosed: () -> Unit) {
    val widget = Box(Orientation.VERTICAL, 0)
    private val title = Label("").apply { addCssClass("heading"); hexpand = true; xalign = 0f; ellipsize = org.gnome.pango.EllipsizeMode.END }
    private val content = Box(Orientation.VERTICAL, 10).apply { marginStart = 12; marginEnd = 12; marginTop = 6; marginBottom = 12 }
    private var finish: ((Boolean) -> Unit)? = null
    private val compareButton = Button.withLabel(tr("Vorher")).apply { addCssClass("flat"); visible = false }
    /** Controller der laufenden Vorschau, die sich vergleichen lässt (sonst null: Knopf versteckt). */
    private var compareWith: Controller? = null
        set(v) { field = v; compareButton.visible = v != null }
    val open get() = finish != null
    /** Überschrift für das umgebende Fenster (der Titel steht dann im Fensterkopf statt im Bedienfeld). */
    var titleChanged: ((String) -> Unit)? = null
        set(v) { field = v; title.visible = v == null; v?.invoke(title.label) }

    init {
        val head = Box(Orientation.VERTICAL, 8).apply { marginStart = 12; marginEnd = 12; marginTop = 12; marginBottom = 6 }
        val top = Box(Orientation.HORIZONTAL, 6)
        top.append(title)
        // Gedrückt halten: Bild ohne die laufende Vorschau zeigen (Vorher/Nachher)
        compareButton.tooltipText = tr("Gedrückt halten, um den Stand vorher zu sehen")
        compareButton.valign = Align.CENTER
        val hold = GestureClick().apply { propagationPhase = org.gnome.gtk.PropagationPhase.CAPTURE }
        hold.onPressed { _, _, _ -> compareWith?.compare(true) }
        hold.onReleased { _, _, _ -> compareWith?.compare(false) }
        hold.onStopped { compareWith?.compare(false) }
        hold.onCancel { _ -> compareWith?.compare(false) }
        compareButton.addController(hold)
        top.append(compareButton)
        head.append(top)
        val buttons = Box(Orientation.HORIZONTAL, 6).apply { homogeneous = true }
        buttons.append(Button.withLabel(tr("Abbrechen")).apply { onClicked { close(false) } })
        buttons.append(Button.withLabel(tr("Anwenden")).apply { addCssClass("suggested-action"); onClicked { close(true) } })
        head.append(buttons)
        widget.append(head)
        widget.append(ScrolledWindow().apply {
            setPolicy(PolicyType.NEVER, PolicyType.AUTOMATIC)
            vexpand = true
            child = content
        })
    }

    /** Schließt das Panel; [apply] = übernehmen, sonst verwerfen. */
    fun close(apply: Boolean) {
        val f = finish ?: return
        finish = null
        compareWith = null
        f(apply)
        onClosed()
    }

    /** Offenes Bedienfeld Farbton/Sättigung (für Testaktionen). */
    var hueSat: HueSatPanel? = null
        private set
    /** Offenes Bedienfeld Verlaufsumsetzung (für Testaktionen). */
    var gradientMap: GradientMapPanel? = null
        private set
    /** Pipetten des offenen Bedienfelds Tonwerte/Kurven (für Testaktionen). */
    var tone: ToneDroppers? = null
        private set

    private fun reset(heading: String, done: (Boolean) -> Unit) {
        finish?.invoke(false)
        hueSat = null; tone = null; gradientMap = null; fillPanel = null
        compareWith = null
        var c = content.firstChild
        while (c != null) { val n = c.nextSibling; content.remove(c); c = n }
        title.label = heading
        titleChanged?.invoke(heading)
        finish = done
    }

    // ------------------------------------------------------------ Regler

    /** Regler je Parameter; [changed] erhält alle Werte nach jeder Änderung. */
    private fun params(params: List<FilterParam>, changed: (FloatArray) -> Unit) {
        val values = FloatArray(params.size) { params[it].default }
        // Gruppen (Ausgabekanal, Farben, Tiefen/Mitteltöne/Lichter): Auswahl wie in Photoshop, nur deren Regler sichtbar
        val groups = params.mapNotNull { it.group }.distinct()
        val boxes = groups.associateWith { g -> Box(Orientation.VERTICAL, 10).apply { visible = g == groups.first() } }
        var chooserShown = false
        for ((i, p) in params.withIndex()) {
            val target = p.group?.let { boxes[it] } ?: content
            if (p.group != null && !chooserShown) {
                chooserShown = true
                if (groups.size > 1) content.append(DropDown.fromStrings(groups.toTypedArray()).apply {
                    onNotify("selected") { _ -> for ((g, b) in boxes) b.visible = g == groups[selected] }
                })
                for (g in groups) content.append(boxes.getValue(g))
            }
            when (p.kind) {
                ParamKind.SWITCH -> target.append(CheckButton.withLabel(p.label).apply {
                    active = p.default >= 0.5f
                    onToggled { values[i] = if (active) 1f else 0f; changed(values.copyOf()) }
                })
                ParamKind.CHOICE -> {
                    target.append(Label(p.label).apply { xalign = 0f; addCssClass("dim-label") })
                    target.append(DropDown.fromStrings(p.choices.toTypedArray()).apply {
                        selected = p.default.toInt()
                        onNotify("selected") { _ -> values[i] = selected.toFloat(); changed(values.copyOf()) }
                    })
                }
                else -> {
                    val adj = GtkAdjustment(p.default.toDouble(), p.min.toDouble(), p.max.toDouble(), stepOf(p), stepOf(p) * 10, 0.0)
                    val row = Box(Orientation.HORIZONTAL, 6)
                    row.append(Label(p.label).apply { xalign = 0f; hexpand = true; addCssClass("dim-label") })
                    row.append(SpinButton(adj, 1.0, p.decimals.toUInt().toInt()).apply { widthChars = 5; valign = Align.CENTER })
                    target.append(row)
                    target.append(Scale(Orientation.HORIZONTAL, adj).apply { drawValue = false; hexpand = true })
                    adj.onValueChanged { values[i] = adj.value.toFloat(); changed(values.copyOf()) }
                }
            }
        }
    }

    private fun stepOf(p: FilterParam) = when (p.decimals) { 0 -> 1.0; 1 -> 0.1; else -> 0.01 }

    private fun AdjParam.toFilterParam() = FilterParam(label, min, max, value, decimals,
        when (kind) { AdjParam.Kind.SWITCH -> ParamKind.SWITCH; AdjParam.Kind.HUE -> ParamKind.HUE; else -> ParamKind.SLIDER }, group = group)

    /** Filter mit Live-Vorschau. */
    fun showFilter(spec: FilterSpec, c: Controller) {
        var last = spec.defaults
        reset(spec.label) { apply -> c.filterFinish(apply, spec.label, de.photographics.core.actions.ActionCommands.filterStep(spec.id, last)) }
        compareWith = c
        if (spec.params.isEmpty()) content.append(Label(tr("Keine Einstellungen")).apply { addCssClass("dim-label") })
        params(spec.params) { v -> last = v; c.filterPreview(spec.build(v)) }
        c.filterPreview(spec.build(FloatArray(spec.params.size) { spec.params[it].default }))
    }

    /**
     * Smartfilter einstellen: neu ([index] = -1, oben angehängt) oder ein vorhandener ([base] mit
     * seinen Werten und Fülloptionen). Live-Vorschau auf dem Smartobjekt.
     */
    fun showSmartFilter(spec: FilterSpec, c: Controller, layerId: Int, index: Int, base: de.photographics.core.doc.SmartFilter?) {
        reset(tr("{0} (Smartfilter)", spec.label)) { apply -> c.smartFilterFinish(apply) }
        c.smartFilterBegin(layerId, index)
        compareWith = c
        val start = FloatArray(spec.params.size) { i -> base?.values?.getOrNull(i) ?: spec.params[i].default }
        val ps = spec.params.mapIndexed { i, p -> FilterParam(p.label, p.min, p.max, start[i], p.decimals, p.kind, p.choices) }
        if (ps.isEmpty()) content.append(Label(tr("Keine Einstellungen")).apply { addCssClass("dim-label") })
        fun filter(v: FloatArray) = (base ?: de.photographics.core.doc.SmartFilter(spec.id)).copy(values = v.toList())
        params(ps) { v -> c.smartFilterPreview(filter(v)) }
        c.smartFilterPreview(filter(start))
    }

    /** Korrektur direkt auf die Pixelebene (wie ein Filter). */
    fun showDirectAdjustment(t: AdjustmentType, c: Controller) {
        val def = t.createDefault()
        val ps = def.params().map { it.toFilterParam() }
        var last = def
        reset(t.label) { apply -> c.filterFinish(apply, t.label, de.photographics.core.actions.ActionCommands.adjustStep(last)) }
        compareWith = c
        params(ps) { v -> last = def.withValues(v); c.filterPreview(AdjustmentFilter(last)) }
        c.filterPreview(AdjustmentFilter(def))
    }

    /** Offenes Bedienfeld Verlaufsfüllung (für Testaktionen). */
    var fillPanel: GradientMapPanel? = null
        private set

    /** Füllebene bearbeiten: Volltonfarbe oder Verlauf (Art, Winkel, Skalierung, Versatz) wie Photoshops Dialoge. */
    fun showFill(id: Int, f: de.photographics.core.doc.Fill, c: Controller) {
        reset(if (f is de.photographics.core.doc.Fill.Solid) tr("Volltonfarbe") else tr("Verlaufsfüllung")) { apply -> c.finishFill(id, apply) }
        when (f) {
            is de.photographics.core.doc.Fill.Solid -> {
                val btn = org.gnome.gtk.ColorDialogButton(org.gnome.gtk.ColorDialog().apply { withAlpha = false })
                btn.rgba = org.gnome.gdk.RGBA(((f.color shr 16) and 0xFF) / 255f, ((f.color shr 8) and 0xFF) / 255f, (f.color and 0xFF) / 255f, 1f)
                btn.onNotify("rgba") { _ -> btn.rgba?.let { c.previewFill(id, de.photographics.core.doc.Fill.Solid(argbOf(it) and 0xFFFFFF)) } }
                val row = Box(Orientation.HORIZONTAL, 6)
                row.append(Label(tr("Farbe")).apply { xalign = 0f; hexpand = true; addCssClass("dim-label") })
                row.append(btn)
                content.append(row)
            }
            is de.photographics.core.doc.Fill.Gradient -> {
                var cur = f.g
                fun push() = c.previewFill(id, de.photographics.core.doc.Fill.Gradient(cur))
                fillPanel = GradientMapPanel(cur.gradient, content, withOpacity = true) { g -> cur = cur.copy(gradient = g); push() }
                content.append(org.gnome.gtk.Separator(Orientation.HORIZONTAL))
                val shapes = de.photographics.core.doc.GradientShape.entries
                val shapeRow = Box(Orientation.HORIZONTAL, 6)
                shapeRow.append(Label(tr("Art")).apply { xalign = 0f; hexpand = true; addCssClass("dim-label") })
                shapeRow.append(DropDown.fromStrings(shapes.map { it.label }.toTypedArray()).apply {
                    selected = cur.shape.ordinal
                    onNotify("selected") { _ -> cur = cur.copy(shape = shapes[selected]); push() }
                })
                content.append(shapeRow)
                fun spin(label: String, v: Double, min: Double, max: Double, unit: String, set: (Double) -> Unit) {
                    val adj = GtkAdjustment(v, min, max, 1.0, 10.0, 0.0)
                    val row = Box(Orientation.HORIZONTAL, 6)
                    row.append(Label(label).apply { xalign = 0f; hexpand = true; addCssClass("dim-label") })
                    row.append(SpinButton(adj, 1.0, 1).apply { widthChars = 6; valign = Align.CENTER })
                    row.append(Label(unit).apply { addCssClass("dim-label") })
                    content.append(row)
                    adj.onValueChanged { set(adj.value); push() }
                }
                spin(tr("Winkel"), cur.angle, -180.0, 180.0, "°") { cur = cur.copy(angle = it) }
                spin(tr("Skalierung"), cur.scale, 10.0, 1000.0, "%") { cur = cur.copy(scale = it) }
                spin(tr("Versatz waagerecht"), cur.offsetX, -1000.0, 1000.0, "%") { cur = cur.copy(offsetX = it) }
                spin(tr("Versatz senkrecht"), cur.offsetY, -1000.0, 1000.0, "%") { cur = cur.copy(offsetY = it) }
            }
        }
    }

    /** Einstellungsebene bearbeiten (nicht destruktiv). */
    fun showAdjustment(id: Int, a: Adjustment, histogram: IntArray?, c: Controller) {
        reset(a.label) { apply -> c.finishAdjustment(id, apply) }
        compareWith = c
        adjustmentEditor(id, a, histogram, c) { c.previewAdjustment(id, it) }
    }

    /**
     * Korrektur eines Aktionsknotens mit denselben Bedienfeldern wie Einstellungsebenen; [send]
     * bekommt jede Änderung, [done] beim Schließen (true = übernehmen, false = zurücksetzen).
     */
    fun showNodeAdjustment(a: Adjustment, histogram: IntArray?, c: Controller, send: (Adjustment) -> Unit, done: (Boolean) -> Unit) {
        reset(a.label) { apply -> c.adjustPick = null; done(apply) }
        adjustmentEditor(-1, a, histogram, c, send)
    }

    /** Filter eines Aktionsknotens: Regler mit den Werten [start]; [send] bei jeder Änderung. */
    fun showNodeFilter(spec: FilterSpec, start: FloatArray, send: (FloatArray) -> Unit, done: (Boolean) -> Unit) {
        reset(spec.label, done)
        val ps = spec.params.mapIndexed { i, p -> FilterParam(p.label, p.min, p.max, start.getOrElse(i) { p.default }, p.decimals, p.kind, p.choices, group = p.group) }
        if (ps.isEmpty()) content.append(Label(tr("Keine Einstellungen")).apply { addCssClass("dim-label") })
        params(ps, send)
    }

    private fun adjustmentEditor(id: Int, a: Adjustment, histogram: IntArray?, c: Controller, send: (Adjustment) -> Unit) {
        if (a is CurvesAdj) { tone = CurvesPanel(id, a, histogram, c, content, send).droppers; return }
        if (a is de.photographics.core.adjust.LevelsAdj) { tone = LevelsPanel(id, a, c, content, send).droppers; return }
        if (a is de.photographics.core.adjust.ColorLookupAdj) { lookup(a, c, send); return }
        if (a is de.photographics.core.adjust.HueSaturationAdj) { hueSat = HueSatPanel(id, a, c, content, send); return }
        if (a is de.photographics.core.adjust.GradientMapAdj) { gradientMap = GradientMapPanel(a, content) { send(it) }; return }
        val ps = a.params().map { it.toFilterParam() }
        if (ps.isEmpty()) content.append(Label(tr("Keine Einstellungen")).apply { addCssClass("dim-label") })
        params(ps) { v -> send(a.withValues(v)) }
    }

    /** Farbtabelle: eingebaute Looks und Filmsimulationen oder eine eigene .cube/.3dl-Datei. */
    private fun lookup(a: de.photographics.core.adjust.ColorLookupAdj, c: Controller, send: (Adjustment) -> Unit) {
        val looks = de.photographics.core.color.Looks.all
        val names = looks.map { "${it.name} (${tr(it.category)})" }.toMutableList()
        val fileName = if (a.fileData != null) a.lutName else null
        if (fileName != null) names.add(0, fileName)
        val dd = DropDown.fromStrings(names.toTypedArray())
        dd.selected = if (fileName != null) 0 else looks.indexOfFirst { it.name == a.lutName }.coerceAtLeast(0)
        val desc = Label("").apply { wrap = true; xalign = 0f; addCssClass("dim-label") }
        fun showDesc(i: Int) { desc.label = looks.getOrNull(i - (if (fileName != null) 1 else 0))?.description ?: "" }
        showDesc(dd.selected)
        dd.onNotify("selected") { _ ->
            val i = dd.selected - (if (fileName != null) 1 else 0)
            showDesc(dd.selected)
            if (i >= 0) looks.getOrNull(i)?.let { send(de.photographics.core.adjust.ColorLookupAdj(it.name)) }
            else send(a)
        }
        content.append(dd)
        content.append(desc)
        content.append(Button.withLabel(tr("Datei laden (.cube, .3dl) …")).apply {
            onClicked {
                val d = org.gnome.gtk.FileDialog()
                d.title = tr("Farbtabelle laden")
                val f = org.gnome.gtk.FileFilter().apply { name = tr("Farbtabellen"); addSuffix("cube"); addSuffix("3dl") }
                d.filters = org.gnome.gio.ListStore<org.gnome.gtk.FileFilter>(org.gnome.gtk.FileFilter.getType()).apply { append(f) }
                d.open(widget.root as? org.gnome.gtk.Window, null) { res ->
                    val file = runCatching { d.openFinish(res) }.getOrNull()?.local() ?: return@open
                    runCatching { de.photographics.core.adjust.ColorLookupAdj.fromFile(file.readBytes(), file.name) }
                        .onSuccess { lut -> send(lut); names.add(0, lut.lutName); dd.model = org.gnome.gtk.StringList(arrayOf(lut.lutName) + looks.map { it.name }.toTypedArray()) }
                        .onFailure { e -> c.toastError(tr("Farbtabelle konnte nicht gelesen werden: {0}", e.message ?: "")) }
                }
            }
        })
    }

    /** Textebene bearbeiten: Inhalt, Schrift, Größe, Farbe, Stil, Ausrichtung – Änderungen erscheinen sofort. */
    fun showText(style0: TextStyle, c: Controller, window: org.gnome.gtk.Window) {
        var style = style0
        reset(tr("Text")) { apply -> c.finishText(apply) }
        fun upd(s: TextStyle) { style = s; c.updateTextLive(s) }
        val tv = TextView().apply {
            wrapMode = WrapMode.WORD_CHAR
            buffer.setText(style.text, -1)
            topMargin = 6; bottomMargin = 6; leftMargin = 6; rightMargin = 6
            buffer.onChanged {
                val a = org.gnome.gtk.TextIter(); val b = org.gnome.gtk.TextIter()
                buffer.getBounds(a, b)
                upd(style.copy(text = buffer.getText(a, b, false) ?: ""))
            }
        }
        content.append(ScrolledWindow().apply { child = tv; minContentHeight = 90; addCssClass("card") })
        val fontBtn = org.gnome.gtk.FontDialogButton(org.gnome.gtk.FontDialog()).apply {
            level = org.gnome.gtk.FontLevel.FAMILY
            // Android-Familiennamen („sans-serif“) auf die Fontconfig-Namen abbilden, die der Dialog kennt
            fontDesc = org.gnome.pango.FontDescription.fromString(PangoText.family(style.fontFamily))
            onNotify("font-desc") { _ -> fontDesc?.family?.let { upd(style.copy(fontFamily = it)) } }
        }
        content.append(row(tr("Schrift"), fontBtn))
        content.append(row(tr("Größe (px)"), SpinButton.withRange(4.0, 4000.0, 1.0).apply { value = style.sizePx.toDouble(); onValueChanged { upd(style.copy(sizePx = value.toFloat())) } }))
        val colorBtn = org.gnome.gtk.ColorDialogButton(org.gnome.gtk.ColorDialog().apply { withAlpha = false }).apply {
            val s = style.color
            rgba = RGBA(((s shr 16) and 0xFF) / 255f, ((s shr 8) and 0xFF) / 255f, (s and 0xFF) / 255f, 1f)
            onNotify("rgba") { _ -> rgba?.let { upd(style.copy(color = argbOf(it))) } }
        }
        content.append(row(tr("Farbe"), colorBtn))
        val styleBox = Box(Orientation.HORIZONTAL, 0).apply { addCssClass("linked") }
        styleBox.append(ToggleButton().apply { iconName = "format-text-bold-symbolic"; active = style.bold; tooltipText = tr("Fett"); onToggled { upd(style.copy(bold = active)) } })
        styleBox.append(ToggleButton().apply { iconName = "format-text-italic-symbolic"; active = style.italic; tooltipText = tr("Kursiv"); onToggled { upd(style.copy(italic = active)) } })
        content.append(row(tr("Stil"), styleBox))
        val al = DropDown.fromStrings(TextAlign.entries.map { it.label }.toTypedArray()).apply {
            selected = style.align.ordinal
            onNotify("selected") { _ -> upd(style.copy(align = TextAlign.entries[selected])) }
        }
        content.append(row(tr("Ausrichtung"), al))
        content.append(row(tr("Zeilenabstand"), SpinButton.withRange(0.5, 4.0, 0.05).apply { digits = 2; value = style.lineHeight.toDouble(); onValueChanged { upd(style.copy(lineHeight = value.toFloat())) } }))
        content.append(row(tr("Laufweite (em)"), SpinButton.withRange(-0.5, 2.0, 0.01).apply { digits = 2; value = style.letterSpacing.toDouble(); onValueChanged { upd(style.copy(letterSpacing = value.toFloat())) } }))
        tv.grabFocus()
    }

    /** Auswählen und maskieren (Photoshop): Ansicht, Kante verbessern, globale Verbesserungen, Ausgabe. */
    fun showSelectAndMask(c: Controller) {
        var p = de.photographics.core.selection.RefineParams()
        var output = de.photographics.core.editor.Editor.RefineOutput.SELECTION
        reset(tr("Auswählen und maskieren")) { apply -> c.refineFinish(apply, output) }
        fun upd(np: de.photographics.core.selection.RefineParams) { p = np; c.refineUpdate(p) }
        fun scale(min: Double, max: Double, v: Double, digits: Int, set: (Double) -> Unit) = org.gnome.gtk.Scale.withRange(Orientation.HORIZONTAL, min, max, if (digits == 0) 1.0 else 0.1).apply {
            value = v; this.digits = digits; drawValue = true; hexpand = true; setSizeRequest(160, -1); onValueChanged { set(value) }
        }
        fun head(t: String) = content.append(Label(t).apply { addCssClass("heading"); xalign = 0f; marginTop = 4 })
        head(tr("Ansicht"))
        content.append(row(tr("Ansicht"), DropDown.fromStrings(Controller.RefineView.entries.map { it.label }.toTypedArray()).apply {
            selected = c.refineView.ordinal; onNotify("selected") { _ -> c.refineView = Controller.RefineView.entries[selected] }
        }))
        content.append(Button.withLabel(tr("Motiv auswählen")).apply {
            actionName = "win.select-subject"; tooltipText = tr("Auswahl durch das Hauptmotiv ersetzen, danach verfeinern")
        })
        head(tr("Kantenerkennung"))
        content.append(row(tr("Radius (px)"), scale(0.0, 250.0, 0.0, 0) { upd(p.copy(radius = it.toFloat())) }))
        content.append(CheckButton.withLabel(tr("Smartradius")).apply { onToggled { upd(p.copy(smartRadius = active)) } })
        head(tr("Globale Verbesserungen"))
        content.append(row(tr("Abrunden"), scale(0.0, 100.0, 0.0, 0) { upd(p.copy(smooth = it.toInt())) }))
        content.append(row(tr("Weiche Kante (px)"), scale(0.0, 250.0, 0.0, 1) { upd(p.copy(feather = it.toFloat())) }))
        content.append(row(tr("Kontrast (%)"), scale(0.0, 100.0, 0.0, 0) { upd(p.copy(contrast = it.toInt())) }))
        content.append(row(tr("Kante verschieben (%)"), scale(-100.0, 100.0, 0.0, 0) { upd(p.copy(shiftEdge = it.toInt())) }))
        head(tr("Ausgabe"))
        val amount = scale(0.0, 100.0, 100.0, 0) { upd(p.copy(decontaminateAmount = it.toInt())) }.apply { sensitive = false }
        content.append(CheckButton.withLabel(tr("Farben dekontaminieren")).apply { onToggled { amount.sensitive = active; upd(p.copy(decontaminate = active)) } })
        content.append(row(tr("Stärke (%)"), amount))
        content.append(row(tr("Ausgabe in"), DropDown.fromStrings(de.photographics.core.editor.Editor.RefineOutput.entries.map { it.label }.toTypedArray()).apply {
            onNotify("selected") { _ -> output = de.photographics.core.editor.Editor.RefineOutput.entries[selected] }
        }))
    }

    private fun row(label: String, w: Widget) = Box(Orientation.HORIZONTAL, 8).apply {
        append(Label(label).apply { xalign = 0f; hexpand = true; addCssClass("dim-label") })
        w.valign = Align.CENTER
        append(w)
    }
}

fun argbOf(c: RGBA): Int = (0xFF shl 24) or ((c.readRed() * 255).roundToInt().coerceIn(0, 255) shl 16) or
    ((c.readGreen() * 255).roundToInt().coerceIn(0, 255) shl 8) or (c.readBlue() * 255).roundToInt().coerceIn(0, 255)

/** Gradationskurve: Punkte ziehen, Klick fügt hinzu, aus dem Feld ziehen entfernt (Ecken bleiben). */
class CurveEditor : Widget {
    constructor() : super() { init() }
    constructor(address: MemorySegment) : super(address)

    var points: List<Pair<Int, Int>> = listOf(0 to 0, 255 to 255)
        set(v) { field = v.sortedBy { it.first }; queueDraw() }
    var histogram: IntArray? = null
        set(v) { field = v; queueDraw() }
    var channel = 0
        set(v) { field = v; queueDraw() }
    var onChange: (List<Pair<Int, Int>>) -> Unit = {}
    private var dragging = -1
    private val pad = 10f

    private fun init() {
        setSizeRequest(256, 256)
        hexpand = true
        val drag = GestureDrag()
        var sx = 0.0; var sy = 0.0
        drag.onDragBegin { x, y ->
            sx = x; sy = y
            val (vx, vy) = toValue(x, y)
            dragging = points.indices.minByOrNull { abs(points[it].first - vx) + abs(points[it].second - vy) }
                ?.takeIf { abs(points[it].first - vx) + abs(points[it].second - vy) < 24 } ?: -1
            if (dragging < 0 && points.none { abs(it.first - vx) < 8 }) {
                val np = (points + (vx.roundToInt().coerceIn(0, 255) to vy.roundToInt().coerceIn(0, 255))).sortedBy { it.first }
                points = np
                dragging = np.indexOfFirst { it.first == vx.roundToInt().coerceIn(0, 255) }
                onChange(np)
            }
        }
        drag.onDragUpdate { dx, dy ->
            val i = dragging
            if (i < 0 || i >= points.size) return@onDragUpdate
            val x = sx + dx; val y = sy + dy
            val (vx, vy) = toValue(x, y)
            val list = points.toMutableList()
            val outside = y < -30 || y > height + 30
            if (outside && i != 0 && i != list.lastIndex) { list.removeAt(i); dragging = -1 }
            else {
                val lo = if (i == 0) 0 else list[i - 1].first + 1
                val hi = if (i == list.lastIndex) 255 else list[i + 1].first - 1
                list[i] = vx.roundToInt().coerceIn(lo, maxOf(lo, hi)) to vy.roundToInt().coerceIn(0, 255)
            }
            points = list
            onChange(list)
        }
        drag.onDragEnd { _, _ -> dragging = -1 }
        addController(drag)
    }

    private fun toValue(x: Double, y: Double): Pair<Double, Double> {
        val w = width - 2 * pad; val h = height - 2 * pad
        return (x - pad) / w * 255 to 255 - (y - pad) / h * 255
    }

    override fun snapshot(s: Snapshot) = guarded { draw(s) }

    private fun draw(s: Snapshot) {
        val w = width - 2 * pad; val h = height - 2 * pad
        val fg = RGBA().also { getColor(it) }
        val dim = RGBA(fg.readRed(), fg.readGreen(), fg.readBlue(), 0.15f)
        s.appendColor(RGBA(0f, 0f, 0f, 0.15f), Draw.rect(pad, pad, w, h))
        for (k in 1..3) {
            Draw.path(floatArrayOf(pad + w * k / 4, pad, pad + w * k / 4, pad + h), false)?.let { s.appendStroke(it, org.gnome.gsk.Stroke(1f), dim) }
            Draw.path(floatArrayOf(pad, pad + h * k / 4, pad + w, pad + h * k / 4), false)?.let { s.appendStroke(it, org.gnome.gsk.Stroke(1f), dim) }
        }
        val tint = when (channel) { 1 -> RGBA(0.9f, 0.22f, 0.21f, 1f); 2 -> RGBA(0.26f, 0.63f, 0.28f, 1f); 3 -> RGBA(0.12f, 0.53f, 0.9f, 1f); else -> fg }
        histogram?.let { hist ->
            val bars = Histogram.display(hist, channel)
            val pts = FloatArray(516)
            for (x in 0..255) { pts[x * 2] = pad + x / 255f * w; pts[x * 2 + 1] = pad + h - bars[x] * h * 0.9f }
            pts[512] = pad + w; pts[513] = pad + h; pts[514] = pad; pts[515] = pad + h
            Draw.path(pts, true)?.let { s.appendFill(it, org.gnome.gsk.FillRule.WINDING, RGBA(tint.readRed(), tint.readGreen(), tint.readBlue(), 0.22f)) }
        }
        Draw.path(floatArrayOf(pad, pad + h, pad + w, pad), false)?.let { s.appendStroke(it, org.gnome.gsk.Stroke(1f), dim) }
        val table = CurvesAdj.table(points)
        val curve = FloatArray(512) { i -> val x = i / 2; if (i % 2 == 0) pad + x / 255f * w else pad + h - table[x] / 255f * h }
        Draw.path(curve, false)?.let { s.appendStroke(it, org.gnome.gsk.Stroke(2f), tint) }
        for ((px, py) in points) {
            val cx = pad + px / 255f * w; val cy = pad + h - py / 255f * h
            val b = org.gnome.gsk.PathBuilder(); b.addCircle(org.gnome.graphene.Point().init(cx, cy), 5f)
            val p = b.toPath()
            s.appendFill(p, org.gnome.gsk.FillRule.WINDING, RGBA(0.15f, 0.15f, 0.15f, 1f))
            s.appendStroke(p, org.gnome.gsk.Stroke(2f), tint)
        }
    }
}
