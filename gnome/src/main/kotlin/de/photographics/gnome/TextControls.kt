package de.photographics.gnome

import de.photographics.core.text.BaselinePosition
import de.photographics.core.text.Caps
import de.photographics.core.text.CharStyle
import de.photographics.core.text.Composer
import de.photographics.core.text.Kerning
import de.photographics.core.text.ParaAlign
import de.photographics.core.text.TextAntiAlias
import de.photographics.core.text.TextShape
import de.photographics.core.text.TextSystem
import de.photographics.core.text.TextWarp
import de.photographics.core.tr
import org.gnome.gdk.RGBA
import org.gnome.gtk.Align
import org.gnome.gtk.Box
import org.gnome.gtk.Button
import org.gnome.gtk.CheckButton
import org.gnome.gtk.DropDown
import org.gnome.gtk.Grid
import org.gnome.gtk.Label
import org.gnome.gtk.Orientation
import org.gnome.gtk.Separator
import org.gnome.gtk.SpinButton
import org.gnome.gtk.ToggleButton
import org.gnome.gtk.Widget

/**
 * Bedienelemente für Text: Optionsleiste des Textwerkzeugs und Zeichen-/Absatzbedienfeld (wie
 * Photoshop). Größen in Punkt (Dokumentauflösung), Laufweite in 1/1000 Geviert. Änderungen
 * wirken auf die Markierung, ohne Markierung auf die nächsten Zeichen, ohne Bearbeitung auf die
 * gewählte Textebene.
 */
class TextControls(private val c: Controller, private val window: org.gnome.gtk.Window, private val showPanel: () -> Unit) {
    private var updating = false
    private val barRefreshers = ArrayList<() -> Unit>()
    private val panelRefreshers = ArrayList<() -> Unit>()
    /** Liste, in die gerade gebaute Elemente ihre Aktualisierung eintragen. */
    private var refreshers = barRefreshers

    private val tool get() = c.text
    private fun dpi() = (c.state?.dpi ?: 72f).toDouble().coerceAtLeast(1.0)
    private fun pt(px: Float) = px * 72.0 / dpi()
    private fun px(pt: Double) = (pt * dpi() / 72.0).toFloat()

    private fun ch(f: (CharStyle) -> CharStyle) { if (!updating) tool.applyChar(f) }
    private fun para(f: (de.photographics.core.text.ParaStyle) -> de.photographics.core.text.ParaStyle) { if (!updating) tool.applyPara(f) }

    /** Anzeige aus dem Format an Cursor/Markierung auffrischen. */
    fun refresh() {
        updating = true
        try { for (r in barRefreshers.toList() + panelRefreshers.toList()) r() } finally { updating = false }
    }

    // ---------------------------------------------------------------- Bausteine

    private fun families(): List<String> = TextSystem.catalog?.families() ?: emptyList()

    private fun familyDrop(): DropDown {
        val fams = families()
        val dd = DropDown.fromStrings(fams.toTypedArray())
        dd.enableSearch = true
        dd.expression = org.gnome.gtk.PropertyExpression(org.gnome.gtk.StringObject.getType(), null, "string")
        dd.tooltipText = tr("Schriftfamilie")
        dd.onNotify("selected") { _ ->
            val fam = fams.getOrNull(dd.selected) ?: return@onNotify
            ch { cs ->
                val face = TextSystem.catalog?.face(fam, cs.fontStyle) ?: TextSystem.catalog?.styles(fam)?.firstOrNull()
                cs.copy(family = fam, fontStyle = face?.style ?: cs.fontStyle, font = face?.postScript ?: "")
            }
            refresh()
        }
        refreshers += {
            val cs = tool.currentChar()
            val fam = cs.family.ifEmpty { TextSystem.catalog?.resolve(cs.font)?.face?.family ?: "" }
            val i = fams.indexOfFirst { it.equals(fam, true) }
            if (i >= 0 && dd.selected != i) dd.selected = i
        }
        return dd
    }

    private fun styleDrop(): DropDown {
        val model = org.gnome.gtk.StringList(arrayOf())
        val dd = DropDown(model, null)
        dd.tooltipText = tr("Schriftschnitt")
        var styles: List<String> = emptyList()
        dd.onNotify("selected") { _ ->
            if (updating) return@onNotify
            val st = styles.getOrNull(dd.selected) ?: return@onNotify
            ch { cs -> cs.copy(fontStyle = st, font = TextSystem.postScript(cs.family, st)) }
        }
        refreshers += {
            val cs = tool.currentChar()
            val fam = cs.family.ifEmpty { TextSystem.catalog?.resolve(cs.font)?.face?.family ?: "" }
            val list = TextSystem.catalog?.styles(fam)?.map { it.style }?.distinct() ?: emptyList()
            if (list != styles) {
                styles = list
                model.splice(0, model.nItems, list.toTypedArray())
            }
            val i = styles.indexOfFirst { it.equals(cs.fontStyle, true) }
            if (i >= 0 && dd.selected != i) dd.selected = i
        }
        return dd
    }

    private fun spin(min: Double, max: Double, step: Double, digits: Int, tip: String, get: () -> Double, set: (Double) -> Unit): SpinButton {
        val s = SpinButton.withRange(min, max, step)
        s.digits = digits; s.widthChars = 5; s.tooltipText = tip
        s.onValueChanged { if (!updating) set(s.value) }
        refreshers += { val v = get(); if (kotlin.math.abs(s.value - v) > 1e-6) s.value = v }
        return s
    }

    private fun toggle(icon: String?, label: String?, tip: String, get: () -> Boolean, set: (Boolean) -> Unit): ToggleButton {
        val b = ToggleButton()
        if (icon != null) b.iconName = icon else b.label = label
        b.tooltipText = tip
        b.onToggled { if (!updating) set(b.active) }
        refreshers += { val v = get(); if (b.active != v) b.active = v }
        return b
    }

    private fun <E> drop(items: List<E>, name: (E) -> String, tip: String, get: () -> E, set: (E) -> Unit): DropDown {
        val dd = DropDown.fromStrings(items.map(name).toTypedArray())
        dd.tooltipText = tip
        dd.onNotify("selected") { _ -> if (!updating) items.getOrNull(dd.selected)?.let(set) }
        refreshers += { val i = items.indexOf(get()); if (i >= 0 && dd.selected != i) dd.selected = i }
        return dd
    }

    private fun colorButton(): Widget {
        val b = org.gnome.gtk.ColorDialogButton(org.gnome.gtk.ColorDialog().apply { withAlpha = false })
        b.tooltipText = tr("Textfarbe")
        b.onNotify("rgba") { _ -> if (!updating) b.rgba?.let { col -> val v = argbOf(col); ch { it.copy(color = v) } } }
        refreshers += {
            val s = tool.currentChar().color
            b.rgba = RGBA(((s shr 16) and 0xFF) / 255f, ((s shr 8) and 0xFF) / 255f, (s and 0xFF) / 255f, 1f)
        }
        return b
    }

    private fun alignToggles(all: Boolean): Box {
        val box = Box(Orientation.HORIZONTAL, 0).apply { addCssClass("linked") }
        val items = if (all) ParaAlign.entries else listOf(ParaAlign.LEFT, ParaAlign.CENTER, ParaAlign.RIGHT)
        val icons = mapOf(
            ParaAlign.LEFT to "format-justify-left-symbolic", ParaAlign.CENTER to "format-justify-center-symbolic",
            ParaAlign.RIGHT to "format-justify-right-symbolic", ParaAlign.JUSTIFY_ALL to "format-justify-fill-symbolic",
        )
        for (a in items) {
            val b = if (icons[a] != null && (!all || a != ParaAlign.JUSTIFY_LEFT)) toggle(icons[a], null, a.label, { tool.currentPara().align == a }) { on -> if (on) para { it.copy(align = a) }; refresh() }
                else toggle(null, when (a) { ParaAlign.JUSTIFY_LEFT -> "≡◂"; ParaAlign.JUSTIFY_CENTER -> "≡•"; ParaAlign.JUSTIFY_RIGHT -> "≡▸"; else -> "≡" }, a.label, { tool.currentPara().align == a }) { on -> if (on) para { it.copy(align = a) }; refresh() }
            box.append(b)
        }
        return box
    }

    // ---------------------------------------------------------------- Optionsleiste

    /** Optionen des Textwerkzeugs (Familie, Schnitt, Größe, Glättung, Ausrichtung, Farbe, Verkrümmen, Bedienfeld). */
    fun optionsBar(): Widget {
        barRefreshers.clear(); refreshers = barRefreshers
        val box = Box(Orientation.HORIZONTAL, 8)
        box.append(familyDrop())
        box.append(styleDrop())
        box.append(spin(0.5, 3000.0, 1.0, 1, tr("Schriftgröße (pt)"), { pt(tool.currentChar().size) }) { v -> ch { it.copy(size = px(v)) } })
        box.append(Label("pt").apply { addCssClass("dim-label") })
        box.append(drop(TextAntiAlias.entries, { it.label }, tr("Glätten"), { tool.currentContent()?.antiAlias ?: TextAntiAlias.SHARP }) { aa -> tool.applyContent { it.copy(antiAlias = aa) } })
        box.append(alignToggles(false))
        box.append(colorButton())
        box.append(Button().apply { iconName = "object-flip-vertical-symbolic"; tooltipText = tr("Verkrümmten Text erstellen"); onClicked { warpDialog() } })
        box.append(Button().apply { iconName = "view-paged-symbolic"; tooltipText = tr("Zeichen- und Absatzbedienfeld"); onClicked { showPanel() } })
        box.append(Separator(Orientation.VERTICAL))
        val commit = Button().apply { iconName = "object-select-symbolic"; tooltipText = tr("Übernehmen (Strg+Eingabe)"); addCssClass("suggested-action"); onClicked { tool.finish(true) } }
        val cancel = Button().apply { iconName = "process-stop-symbolic"; tooltipText = tr("Abbrechen (Esc)"); onClicked { tool.finish(false) } }
        box.append(commit); box.append(cancel)
        refreshers += { commit.sensitive = tool.editing; cancel.sensitive = tool.editing }
        refresh()
        return box
    }

    // ---------------------------------------------------------------- Bedienfeld

    /** Zeichen- und Absatzbedienfeld (Seitenleiste). */
    fun panel(): Widget {
        panelRefreshers.clear(); refreshers = panelRefreshers
        val root = Box(Orientation.VERTICAL, 10).apply { marginStart = 12; marginEnd = 12; marginTop = 8; marginBottom = 12 }
        fun heading(t: String) = Label(t).apply { addCssClass("heading"); xalign = 0f; marginTop = 6 }
        val grid = Grid().apply { rowSpacing = 6; columnSpacing = 8 }
        var row = 0
        fun add(label: String, w: Widget, wide: Boolean = false) {
            grid.attach(Label(label).apply { xalign = 0f; addCssClass("dim-label") }, 0, row, 1, 1)
            w.hexpand = true; w.halign = if (wide) Align.FILL else Align.START
            grid.attach(w, 1, row, 1, 1)
            row++
        }

        root.append(heading(tr("Zeichen")))
        add(tr("Schrift"), familyDrop(), true)
        add(tr("Schnitt"), styleDrop(), true)
        add(tr("Größe (pt)"), spin(0.5, 3000.0, 1.0, 1, tr("Schriftgröße"), { pt(tool.currentChar().size) }) { v -> ch { it.copy(size = px(v)) } })
        val auto = CheckButton.withLabel(tr("Auto"))
        val leading = spin(0.5, 5000.0, 1.0, 1, tr("Zeilenabstand (pt)"), { val cs = tool.currentChar(); pt(cs.leading ?: (cs.size * tool.currentPara().autoLeading)) }) { v -> ch { it.copy(leading = px(v)) } }
        auto.onToggled { if (!updating) { ch { cs -> cs.copy(leading = if (auto.active) null else cs.size * tool.currentPara().autoLeading) }; refresh() } }
        refreshers += { val a = tool.currentChar().leading == null; if (auto.active != a) auto.active = a; leading.sensitive = !a }
        add(tr("Zeilenabstand"), Box(Orientation.HORIZONTAL, 6).apply { append(leading); append(auto) })
        add(tr("Unterschneidung"), drop(Kerning.entries, { it.label }, tr("Unterschneidung zwischen Zeichen"), { tool.currentChar().kerning }) { k -> ch { it.copy(kerning = k) } })
        add(tr("Manuell (1/1000 Geviert)"), spin(-1000.0, 10000.0, 10.0, 0, tr("Abstand nach dem Zeichen vor dem Cursor"), { tool.currentChar().manualKern.toDouble() }) { v -> ch { it.copy(manualKern = v.toInt()) } })
        add(tr("Laufweite (1/1000 Geviert)"), spin(-1000.0, 10000.0, 10.0, 0, tr("Laufweite"), { tool.currentChar().tracking.toDouble() }) { v -> ch { it.copy(tracking = v.toInt()) } })
        add(tr("Vertikal skalieren (%)"), spin(0.0, 1000.0, 1.0, 0, tr("Vertikal skalieren"), { tool.currentChar().verticalScale * 100.0 }) { v -> ch { it.copy(verticalScale = (v / 100).toFloat()) } })
        add(tr("Horizontal skalieren (%)"), spin(0.0, 1000.0, 1.0, 0, tr("Horizontal skalieren"), { tool.currentChar().horizontalScale * 100.0 }) { v -> ch { it.copy(horizontalScale = (v / 100).toFloat()) } })
        add(tr("Grundlinienversatz (pt)"), spin(-1000.0, 1000.0, 1.0, 1, tr("Grundlinienversatz"), { pt(tool.currentChar().baselineShift) }) { v -> ch { it.copy(baselineShift = px(v)) } })
        add(tr("Farbe"), colorButton())
        root.append(grid)

        // Faux-Stile, Großbuchstaben, Hoch/Tief, Linien (Reihenfolge wie Photoshop)
        val styles = Box(Orientation.HORIZONTAL, 0).apply { addCssClass("linked") }
        styles.append(toggle(null, "T", tr("Faux fett (Strg+Umschalt+B)"), { tool.currentChar().fauxBold }) { v -> ch { it.copy(fauxBold = v) } }.apply { addCssClass("heading") })
        styles.append(toggle(null, "T̸", tr("Faux kursiv (Strg+Umschalt+I)"), { tool.currentChar().fauxItalic }) { v -> ch { it.copy(fauxItalic = v) } })
        styles.append(toggle(null, "TT", tr("Großbuchstaben (Strg+Umschalt+K)"), { tool.currentChar().caps == Caps.ALL }) { v -> ch { it.copy(caps = if (v) Caps.ALL else Caps.NORMAL) }; refresh() })
        styles.append(toggle(null, "Tᴛ", tr("Kapitälchen (Strg+Umschalt+H)"), { tool.currentChar().caps == Caps.SMALL }) { v -> ch { it.copy(caps = if (v) Caps.SMALL else Caps.NORMAL) }; refresh() })
        styles.append(toggle(null, "T¹", tr("Hochgestellt"), { tool.currentChar().position == BaselinePosition.SUPER }) { v -> ch { it.copy(position = if (v) BaselinePosition.SUPER else BaselinePosition.NORMAL) }; refresh() })
        styles.append(toggle(null, "T₁", tr("Tiefgestellt"), { tool.currentChar().position == BaselinePosition.SUB }) { v -> ch { it.copy(position = if (v) BaselinePosition.SUB else BaselinePosition.NORMAL) }; refresh() })
        styles.append(toggle("format-text-underline-symbolic", null, tr("Unterstrichen (Strg+Umschalt+U)"), { tool.currentChar().underline }) { v -> ch { it.copy(underline = v) } })
        styles.append(toggle("format-text-strikethrough-symbolic", null, tr("Durchgestrichen"), { tool.currentChar().strikethrough }) { v -> ch { it.copy(strikethrough = v) } })
        root.append(styles)

        // OpenType
        val ot = Box(Orientation.HORIZONTAL, 0).apply { addCssClass("linked") }
        ot.append(toggle(null, "fi", tr("Standardligaturen"), { tool.currentChar().ligatures }) { v -> ch { it.copy(ligatures = v) } })
        ot.append(toggle(null, "st", tr("Bedingte Ligaturen"), { tool.currentChar().discretionaryLigatures }) { v -> ch { it.copy(discretionaryLigatures = v) } })
        ot.append(toggle(null, "𝒜", tr("Schwungschrift"), { tool.currentChar().swash }) { v -> ch { it.copy(swash = v) } })
        ot.append(toggle(null, "aa", tr("Stilistische Alternativen"), { tool.currentChar().stylisticAlternates }) { v -> ch { it.copy(stylisticAlternates = v) } })
        ot.append(toggle(null, "T", tr("Titelschriftvarianten"), { tool.currentChar().titling }) { v -> ch { it.copy(titling = v) } })
        ot.append(toggle(null, "1st", tr("Ordinalzeichen"), { tool.currentChar().ordinals }) { v -> ch { it.copy(ordinals = v) } })
        ot.append(toggle(null, "½", tr("Brüche"), { tool.currentChar().fractions }) { v -> ch { it.copy(fractions = v) } })
        ot.append(toggle(null, "123", tr("Mediävalziffern"), { tool.currentChar().oldstyleFigures }) { v -> ch { it.copy(oldstyleFigures = v) } })
        root.append(ot)
        val langs = listOf("de" to tr("Deutsch"), "de-CH" to tr("Deutsch (Schweiz)"), "en" to tr("Englisch (USA)"), "en-GB" to tr("Englisch (GB)"), "fr" to tr("Französisch"),
            "it" to tr("Italienisch"), "es" to tr("Spanisch"), "nl" to tr("Niederländisch"), "pl" to tr("Polnisch"), "pt" to tr("Portugiesisch"))
        val g2 = Grid().apply { rowSpacing = 6; columnSpacing = 8 }
        g2.attach(Label(tr("Sprache")).apply { xalign = 0f; addCssClass("dim-label") }, 0, 0, 1, 1)
        g2.attach(drop(langs, { it.second }, tr("Sprache (Silbentrennung)"), { langs.firstOrNull { it.first == tool.currentChar().language } ?: langs[0] }) { l -> ch { it.copy(language = l.first) } }, 1, 0, 1, 1)
        g2.attach(Label(tr("Glätten")).apply { xalign = 0f; addCssClass("dim-label") }, 0, 1, 1, 1)
        g2.attach(drop(TextAntiAlias.entries, { it.label }, tr("Glätten"), { tool.currentContent()?.antiAlias ?: TextAntiAlias.SHARP }) { aa -> tool.applyContent { it.copy(antiAlias = aa) } }, 1, 1, 1, 1)
        root.append(g2)

        // Absatz
        root.append(heading(tr("Absatz")))
        root.append(alignToggles(true))
        val pg = Grid().apply { rowSpacing = 6; columnSpacing = 8 }
        var pr = 0
        fun padd(label: String, w: Widget) {
            pg.attach(Label(label).apply { xalign = 0f; addCssClass("dim-label") }, 0, pr, 1, 1)
            w.hexpand = true; w.halign = Align.START
            pg.attach(w, 1, pr, 1, 1); pr++
        }
        padd(tr("Einzug links (pt)"), spin(-2000.0, 2000.0, 1.0, 1, tr("Einzug am linken Rand"), { pt(tool.currentPara().startIndent) }) { v -> para { it.copy(startIndent = px(v)) } })
        padd(tr("Einzug rechts (pt)"), spin(-2000.0, 2000.0, 1.0, 1, tr("Einzug am rechten Rand"), { pt(tool.currentPara().endIndent) }) { v -> para { it.copy(endIndent = px(v)) } })
        padd(tr("Einzug erste Zeile (pt)"), spin(-2000.0, 2000.0, 1.0, 1, tr("Einzug erste Zeile"), { pt(tool.currentPara().firstLineIndent) }) { v -> para { it.copy(firstLineIndent = px(v)) } })
        padd(tr("Abstand davor (pt)"), spin(0.0, 2000.0, 1.0, 1, tr("Abstand vor dem Absatz"), { pt(tool.currentPara().spaceBefore) }) { v -> para { it.copy(spaceBefore = px(v)) } })
        padd(tr("Abstand danach (pt)"), spin(0.0, 2000.0, 1.0, 1, tr("Abstand nach dem Absatz"), { pt(tool.currentPara().spaceAfter) }) { v -> para { it.copy(spaceAfter = px(v)) } })
        padd(tr("Auto-Zeilenabstand (%)"), spin(0.0, 500.0, 1.0, 0, tr("Automatischer Zeilenabstand"), { tool.currentPara().autoLeading * 100.0 }) { v -> para { it.copy(autoLeading = (v / 100).toFloat()) } })
        padd(tr("Setzer"), drop(Composer.entries, { it.label }, tr("Absatzsetzer"), { tool.currentPara().composer }) { cmp -> para { it.copy(composer = cmp) } })
        val hy = CheckButton.withLabel(tr("Silbentrennung"))
        hy.onToggled { if (!updating) para { it.copy(hyphenate = hy.active) } }
        refreshers += { val v = tool.currentPara().hyphenate; if (hy.active != v) hy.active = v }
        padd("", hy)
        root.append(pg)

        // Blocksatz (Photoshop: Abstände)
        root.append(heading(tr("Blocksatz")))
        val jg = Grid().apply { rowSpacing = 6; columnSpacing = 6 }
        jg.attach(Label(""), 0, 0, 1, 1)
        for ((i, h) in listOf(tr("Min."), tr("Opt."), tr("Max.")).withIndex()) jg.attach(Label(h).apply { addCssClass("dim-label") }, i + 1, 0, 1, 1)
        fun jrow(r: Int, label: String, get: (de.photographics.core.text.ParaStyle) -> FloatArray, set: (de.photographics.core.text.ParaStyle, FloatArray) -> de.photographics.core.text.ParaStyle) {
            jg.attach(Label(label).apply { xalign = 0f; addCssClass("dim-label") }, 0, r, 1, 1)
            for (k in 0..2) jg.attach(spin(0.0, 1000.0, 1.0, 0, label, { get(tool.currentPara())[k] * 100.0 }) { v ->
                para { p -> val a = get(p).copyOf(); a[k] = (v / 100).toFloat(); set(p, a) }
            }.apply { widthChars = 4 }, k + 1, r, 1, 1)
        }
        jrow(1, tr("Wortabstand %"), { it.wordSpacing }) { p, a -> p.copy(wordSpacing = a) }
        jrow(2, tr("Zeichenabstand %"), { it.letterSpacing }) { p, a -> p.copy(letterSpacing = a) }
        jrow(3, tr("Glyphenskalierung %"), { it.glyphScaling }) { p, a -> p.copy(glyphScaling = a) }
        root.append(jg)

        // Ebene
        root.append(heading(tr("Textebene")))
        val conv = Button.withLabel(tr("In Absatztext umwandeln"))
        conv.onClicked { c.convertTextShape() }
        refreshers += { conv.label = if (tool.currentContent()?.shape is TextShape.Box || (tool.currentContent() == null && false)) tr("In Punkttext umwandeln") else tr("In Absatztext umwandeln") }
        root.append(conv)
        root.append(Button.withLabel(tr("Text verkrümmen …")).apply { onClicked { warpDialog() } })
        refresh()
        return org.gnome.gtk.ScrolledWindow().apply {
            setPolicy(org.gnome.gtk.PolicyType.NEVER, org.gnome.gtk.PolicyType.AUTOMATIC)
            vexpand = true
            child = root
        }
    }

    // ---------------------------------------------------------------- Verkrümmen

    fun warpDialog() {
        val start = tool.currentContent()?.warp ?: TextWarp()
        var w = start
        val d = org.gnome.adw.AlertDialog(tr("Text verkrümmen"), null)
        val g = Grid().apply { rowSpacing = 8; columnSpacing = 12; marginTop = 6 }
        val style = DropDown.fromStrings(TextWarp.Style.entries.map { it.label }.toTypedArray()).apply { selected = start.style.ordinal }
        val horiz = CheckButton.withLabel(tr("Horizontal")).apply { active = !start.vertical }
        val vert = CheckButton.withLabel(tr("Vertikal")).apply { setGroup(horiz); active = start.vertical }
        fun scale(v: Float) = org.gnome.gtk.Scale.withRange(Orientation.HORIZONTAL, -100.0, 100.0, 1.0).apply { value = v * 100.0; hexpand = true; drawValue = true; digits = 0; setSizeRequest(220, -1) }
        val bend = scale(start.bend); val hd = scale(start.horizontalDistortion); val vd = scale(start.verticalDistortion)
        fun apply() {
            w = TextWarp(TextWarp.Style.entries[style.selected], (bend.value / 100).toFloat(), (hd.value / 100).toFloat(), (vd.value / 100).toFloat(), vert.active)
            tool.applyContentLive { it.copy(warp = w) }
        }
        style.onNotify("selected") { _ -> apply() }
        vert.onToggled { apply() }
        bend.onValueChanged { apply() }; hd.onValueChanged { apply() }; vd.onValueChanged { apply() }
        var r = 0
        fun row(l: String, wd: Widget) { g.attach(Label(l).apply { xalign = 0f; addCssClass("dim-label") }, 0, r, 1, 1); g.attach(wd, 1, r, 1, 1); r++ }
        row(tr("Stil"), style)
        row("", Box(Orientation.HORIZONTAL, 12).apply { append(horiz); append(vert) })
        row(tr("Biegung (%)"), bend); row(tr("Horizontale Verzerrung (%)"), hd); row(tr("Vertikale Verzerrung (%)"), vd)
        d.extraChild = g
        d.addResponse("cancel", tr("Abbrechen")); d.addResponse("ok", tr("OK"))
        d.setResponseAppearance("ok", org.gnome.adw.ResponseAppearance.SUGGESTED)
        d.defaultResponse = "ok"; d.closeResponse = "cancel"
        d.onResponse(null) { id ->
            if (id == "ok") tool.applyContent { it.copy(warp = w) } else tool.applyContentLive { it.copy(warp = start) }
        }
        d.present(window)
    }
}
