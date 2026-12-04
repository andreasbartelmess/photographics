package de.photographics.gnome

import de.photographics.core.doc.TextLayer
import de.photographics.core.image.Affine
import de.photographics.core.image.IntRect
import de.photographics.core.text.CharStyle
import de.photographics.core.text.ParaStyle
import de.photographics.core.text.RichText
import de.photographics.core.text.Run
import de.photographics.core.text.TextContent
import de.photographics.core.text.TextLayout
import de.photographics.core.text.TextShape
import de.photographics.core.text.TextSystem
import de.photographics.core.tr
import org.gnome.gdk.ModifierType
import org.gnome.gtk.Snapshot
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * Text direkt auf der Leinwand bearbeiten, wie in Photoshop: Klicken setzt Punkttext (Anker auf der
 * Grundlinie), Aufziehen einen Textrahmen; Tippen, Markieren mit Maus und Umschalt, Formatieren der
 * Markierung über Optionsleiste und Zeichen-/Absatzbedienfeld. Alles bis „Fertig“ ist ein
 * Verlaufsschritt; Esc verwirft, Strg+Eingabe oder Eingabe im Ziffernblock übernimmt.
 *
 * Läuft im Hauptthread; die Ebene im Dokument wird über den Engine-Thread nachgeführt.
 */
class TextTool(private val c: Controller, private val canvas: CanvasView) {
    /** Laufende Bearbeitung. */
    class Edit(
        val layerId: Int, var content: TextContent, var caret: Int, var anchor: Int,
        val before: TextContent, val beforeTransform: Affine, val beforeLegacy: Boolean, val beforeUnchanged: Boolean,
        /** Textkoordinaten → Dokument. */
        var transform: Affine, val isNew: Boolean,
    ) {
        var layout: TextLayout? = null
        val selMin get() = min(caret, anchor)
        val selMax get() = max(caret, anchor)
        val hasSelection get() = caret != anchor
        /** Gewünschte x-Lage für Auf/Ab (bleibt über kurze Zeilen erhalten). */
        var goalX: Double? = null
    }

    var edit: Edit? = null
        private set

    /** Format für neuen Text und für Eingaben ohne Markierung (Photoshop: Optionsleiste). */
    var typingStyle = CharStyle(size = 72f)
    var typingPara = ParaStyle()
    /** Nach einer Formatänderung ohne Markierung gilt sie für die nächsten Zeichen. */
    private var pendingStyle: CharStyle? = null

    /** Benachrichtigung an Optionsleiste und Bedienfelder (Cursor, Markierung, Format). */
    var onChanged: () -> Unit = {}

    val editing get() = edit != null

    // ---------------------------------------------------------------- Anfang und Ende

    /** Klick mit dem Textwerkzeug. true = verarbeitet (Ziehen folgt über [drag]/[release]). */
    private var dragStart: Pair<Double, Double>? = null
    private var dragNow: Pair<Double, Double>? = null
    private var selecting = false
    private var boxHandle = -1
    private var boxStart: TextShape.Box? = null
    private var boxStartTransform: Affine? = null

    fun press(x: Double, y: Double, mods: Set<ModifierType>) {
        val e = edit
        if (e != null) {
            val h = boxHandleAt(e, x, y)
            if (h >= 0) { boxHandle = h; boxStart = e.content.shape as? TextShape.Box; boxStartTransform = e.transform; dragStart = x to y; return }
            if (inside(e, x, y)) {
                val i = hitIndex(e, x, y)
                e.caret = i
                if (ModifierType.SHIFT_MASK !in mods) e.anchor = i
                e.goalX = null; pendingStyle = null
                selecting = true
                changed(false)
                return
            }
            // Außerhalb: übernehmen (wie Photoshop)
            finish(true)
            return
        }
        dragStart = x to y; dragNow = x to y
    }

    fun drag(x: Double, y: Double) {
        val e = edit
        if (e != null && boxHandle >= 0) { resizeBox(e, x, y); return }
        if (e != null && selecting) {
            e.caret = hitIndex(e, x, y)
            changed(false)
            return
        }
        dragNow = x to y
        canvas.queueDraw()
    }

    fun release(x: Double, y: Double) {
        if (boxHandle >= 0) { boxHandle = -1; boxStart = null; boxStartTransform = null; dragStart = null; return }
        if (selecting) { selecting = false; return }
        val s = dragStart ?: return
        dragStart = null; dragNow = null
        val dx = x - s.first; val dy = y - s.second
        if (abs(dx) * canvas.zoom < 6 && abs(dy) * canvas.zoom < 6) clickAt(s.first, s.second)
        else {
            // Textrahmen aufziehen
            val x0 = min(s.first, x); val y0 = min(s.second, y)
            begin(null, x0, y0, TextShape.Box(abs(dx).toFloat(), abs(dy).toFloat()))
        }
    }

    fun doubleClick(x: Double, y: Double) {
        val e = edit ?: return
        if (!inside(e, x, y)) return
        val t = e.content.rich.text
        var a = hitIndex(e, x, y); var b = a
        while (a > 0 && t[a - 1].isLetterOrDigit()) a--
        while (b < t.length && t[b].isLetterOrDigit()) b++
        e.anchor = a; e.caret = b
        changed(false)
    }

    /** Klick ohne Ziehen: vorhandenen Text bearbeiten oder neuen Punkttext setzen. */
    private fun clickAt(x: Double, y: Double) {
        val s = c.session ?: return
        Engine.call({
            s.doc.allLayers().asReversed().firstOrNull { l -> l is TextLayer && l.visible && l.bounds().inset(-6).contains(x.toInt(), y.toInt()) } as? TextLayer
        }) { r ->
            val hit = r.getOrNull()
            if (hit != null) startOn(hit.id, x, y) else begin(null, x, y, TextShape.Point)
        }
    }

    /** Neue Ebene: Punkttext mit Anker (x, y) oder Textrahmen ab (x, y). */
    private fun begin(@Suppress("UNUSED_PARAMETER") unused: Int?, x: Double, y: Double, shape: TextShape) {
        val s = c.session ?: return
        val style = typingStyle.copy(color = c.opts.color)
        val content = TextContent(RichText("", listOf(Run(0, style)), listOf(Run(0, typingPara))), shape)
        val t = Affine.translate(x, y)
        Engine.call({
            val l = s.editor.addTextLayer(content, t)
            s.editor.setActive(l)
            l.id to s.state()
        }) { r ->
            val (id, st) = r.getOrNull() ?: return@call
            c.publishState(st)
            edit = Edit(id, content, 0, 0, content, t, false, false, t, isNew = true)
            relayout()
            changed(true)
        }
    }

    /** Vorhandene Textebene bearbeiten; Cursor an (x, y) oder ans Ende. */
    fun startOn(layerId: Int, x: Double? = null, y: Double? = null) {
        val s = c.session ?: return
        if (edit != null) finish(true)
        Engine.call({
            val l = s.doc.findLayer(layerId) as? TextLayer ?: return@call null
            s.editor.setActive(l)
            val before = l.content; val bt = l.transform; val bl = l.legacyOrigin; val bu = l.unchangedFromPsd
            // Ältere Ebenen auf die Anker-Konvention umstellen, sonst wandert zentrierter Text beim Tippen
            if (l.legacyOrigin) { val a = l.anchorTransform(); l.legacyOrigin = false; l.transform = a }
            Triple(Edit(l.id, l.content, 0, 0, before, bt, bl, bu, l.transform, isNew = false), l.originalRaster != null, s.state())
        }) { r ->
            val (e, _, st) = r.getOrNull() ?: return@call
            c.publishState(st)
            edit = e
            relayout()
            val n = e.content.rich.text.length
            e.caret = if (x != null && y != null) hitIndex(e, x, y) else n
            e.anchor = e.caret
            changed(true)
        }
    }

    /** Bearbeitung beenden: [commit] übernimmt als ein Verlaufsschritt, sonst wird der Ausgangszustand hergestellt. */
    fun finish(commit: Boolean) {
        val e = edit ?: return
        edit = null; pendingStyle = null
        c.edit(if (commit) tr("Textebene bearbeiten") else null) { ed ->
            val l = ed.doc.findLayer(e.layerId) as? TextLayer ?: return@edit null
            val old = l.bounds()
            if (commit && e.content.rich.text.isEmpty() && e.isNew) {
                // Leerer neuer Text: Ebene wieder entfernen (wie Photoshop)
                ed.undo()
                return@edit old
            }
            if (!commit) {
                if (e.isNew) { ed.undo(); return@edit old }
                l.content = e.before; l.legacyOrigin = e.beforeLegacy; l.transform = e.beforeTransform; l.unchangedFromPsd = e.beforeUnchanged
                return@edit old.union(l.bounds())
            }
            ed.commitTextEdit(l, e.before, e.beforeTransform, e.beforeLegacy, e.beforeUnchanged)
            old.union(l.bounds())
        }
        changed(true)
    }

    // ---------------------------------------------------------------- Ändern

    private fun relayout() { edit?.let { it.layout = TextSystem.layout(it.content) } }

    /** Inhalt [nc] übernehmen und die Ebene nachführen. */
    private fun setContent(e: Edit, nc: TextContent, t: Affine = e.transform) {
        e.content = nc; e.transform = t
        relayout()
        val s = c.session ?: return
        val id = e.layerId
        Engine.post {
            val l = s.doc.findLayer(id) as? TextLayer ?: return@post
            val old = l.bounds()
            l.content = nc
            if (l.transform != t) l.transform = t
            l.unchangedFromPsd = false
            c.repaintArea(old.union(l.bounds()).inset(-4))
        }
        changed(false)
    }

    private fun changed(full: Boolean) {
        canvas.queueDraw()
        onChanged()
        if (full) c.notifyTextMode()
    }

    /** Format für neu getippte Zeichen: ausstehende Änderung oder das Zeichen vor dem Cursor. */
    private fun styleForTyping(e: Edit): CharStyle =
        pendingStyle ?: e.content.rich.charStyleAt(if (e.hasSelection) e.selMin else (e.caret - 1).coerceAtLeast(0))

    fun insert(s: String) {
        val e = edit ?: return
        if (s.isEmpty()) return
        val st = styleForTyping(e)
        val nc = e.content.copy(rich = e.content.rich.replace(e.selMin, e.selMax, s, st))
        val pos = e.selMin + s.length
        e.caret = pos; e.anchor = pos; e.goalX = null
        setContent(e, nc)
    }

    fun deleteBackward(word: Boolean) {
        val e = edit ?: return
        if (e.hasSelection) { deleteSelection(e); return }
        if (e.caret == 0) return
        val t = e.content.rich.text
        var a = e.caret - 1
        if (word) { while (a > 0 && !t[a - 1].isLetterOrDigit()) a--; while (a > 0 && t[a - 1].isLetterOrDigit()) a-- }
        else if (a > 0 && Character.isLowSurrogate(t[a])) a--
        val nc = e.content.copy(rich = e.content.rich.delete(a, e.caret))
        e.caret = a; e.anchor = a
        setContent(e, nc)
    }

    fun deleteForward(word: Boolean) {
        val e = edit ?: return
        if (e.hasSelection) { deleteSelection(e); return }
        val t = e.content.rich.text
        if (e.caret >= t.length) return
        var b = e.caret + 1
        if (word) { while (b < t.length && t[b].isLetterOrDigit()) b++; while (b < t.length && !t[b].isLetterOrDigit() && t[b] != '\n') b++ }
        else if (b < t.length && Character.isLowSurrogate(t[b])) b++
        setContent(e, e.content.copy(rich = e.content.rich.delete(e.caret, b)))
    }

    private fun deleteSelection(e: Edit) {
        val a = e.selMin
        val nc = e.content.copy(rich = e.content.rich.delete(e.selMin, e.selMax))
        e.caret = a; e.anchor = a
        setContent(e, nc)
    }

    /** Zeichenformat der Markierung ändern (ohne Markierung: für die nächsten Zeichen). */
    fun applyChar(f: (CharStyle) -> CharStyle) {
        val e = edit
        if (e == null) {
            typingStyle = f(typingStyle)
            // Nicht in Bearbeitung, aber Textebene gewählt: ganze Ebene (Photoshop-Verhalten)
            applyToActiveLayer { it.copy(rich = it.rich.withAllChars(f)) }
            onChanged()
            return
        }
        if (!e.hasSelection) {
            pendingStyle = f(styleForTyping(e))
            // Leerer Text: Format sofort übernehmen, damit Größe/Schrift sichtbar werden
            if (e.content.rich.text.isEmpty()) setContent(e, e.content.copy(rich = e.content.rich.mapChars(0, 0, f)))
            onChanged()
            return
        }
        setContent(e, e.content.copy(rich = e.content.rich.mapChars(e.selMin, e.selMax, f)))
    }

    /** Absatzformat der Absätze an Cursor/Markierung (ohne Bearbeitung: ganze Ebene). */
    fun applyPara(f: (ParaStyle) -> ParaStyle) {
        val e = edit
        if (e == null) {
            typingPara = f(typingPara)
            applyToActiveLayer { it.copy(rich = it.rich.mapParas(0, it.rich.text.length, f)) }
            onChanged()
            return
        }
        setContent(e, e.content.copy(rich = e.content.rich.mapParas(e.selMin, e.selMax, f)))
    }

    /** Ebeneneigenschaften (Glättung, Verkrümmung, Form) ändern. */
    fun applyContent(f: (TextContent) -> TextContent) {
        val e = edit
        if (e == null) { applyToActiveLayer(f); onChanged(); return }
        setContent(e, f(e.content))
    }

    /** Vorschau ohne Verlauf (Engine-Thread): Ebene und ihr Inhalt vor der Vorschau. */
    @Volatile private var previewBase: Pair<Int, TextContent>? = null

    private fun applyToActiveLayer(f: (TextContent) -> TextContent) {
        c.edit(tr("Textebene bearbeiten")) { ed ->
            val l = ed.doc.activeLayer as? TextLayer ?: return@edit IntRect.EMPTY
            val base = previewBase?.takeIf { it.first == l.id }?.second
            previewBase = null
            val before = base ?: l.content
            val bt = l.transform; val bl = l.legacyOrigin; val bu = l.unchangedFromPsd
            val old = l.bounds()
            if (l.legacyOrigin) { val a = l.anchorTransform(); l.legacyOrigin = false; l.transform = a }
            l.content = f(before)
            ed.commitTextEdit(l, before, bt, bl, bu)
            old.union(l.bounds())
        }
    }

    /** Wie [applyContent], aber nur als Vorschau (Dialoge); [applyContent] übernimmt danach. */
    fun applyContentLive(f: (TextContent) -> TextContent) {
        val e = edit
        if (e != null) { setContent(e, f(e.content)); return }
        val s = c.session ?: return
        Engine.post {
            val l = s.doc.activeLayer as? TextLayer ?: return@post
            val base = previewBase?.takeIf { it.first == l.id }?.second ?: l.content.also { previewBase = l.id to it }
            val old = l.bounds()
            l.content = f(base)
            c.repaintArea(old.union(l.bounds()).inset(-4))
        }
    }

    /** Punkttext ↔ Absatztext. */
    fun convertShape() {
        val e = edit
        if (e == null) { c.edit(tr("Textebene bearbeiten")) { ed -> val l = ed.doc.activeLayer as? TextLayer ?: return@edit IntRect.EMPTY; val old = l.bounds(); ed.convertTextShape(l); old.union(l.bounds()) }; return }
        val lay = e.layout ?: return
        val b = lay.bounds
        if (e.content.shape is TextShape.Point) {
            val nc = e.content.copy(shape = TextShape.Box((b[2] - b[0]).toFloat() + 1f, (b[3] - b[1]).toFloat() + 1f))
            setContent(e, nc, Affine.translate(b[0], b[1]).then(e.transform))
        } else {
            val first = lay.lines.firstOrNull()
            val nc = e.content.copy(shape = TextShape.Point)
            val nl = TextSystem.layout(nc)
            val dx = (first?.left ?: 0.0) - (nl?.lines?.firstOrNull()?.left ?: 0.0)
            setContent(e, nc, Affine.translate(dx, first?.baseline ?: 0.0).then(e.transform))
        }
        onChanged()
    }

    /** Format an der Cursorstelle (für die Anzeige in Optionsleiste und Bedienfeld). */
    fun currentChar(): CharStyle = edit?.let { e -> pendingStyle ?: e.content.rich.charStyleAt(if (e.hasSelection) e.selMin else (e.caret - 1).coerceAtLeast(0)) } ?: typingStyle
    fun currentPara(): ParaStyle = edit?.let { e -> e.content.rich.paraStyleAt(e.caret.coerceAtMost(maxOf(0, e.content.rich.text.length - 1))) } ?: typingPara
    fun currentContent(): TextContent? = edit?.content

    // ---------------------------------------------------------------- Cursor bewegen

    fun moveHorizontal(dir: Int, word: Boolean, extend: Boolean) {
        val e = edit ?: return
        val t = e.content.rich.text
        if (!extend && e.hasSelection) { val p = if (dir < 0) e.selMin else e.selMax; e.caret = p; e.anchor = p; changed(false); return }
        var p = e.caret
        if (dir < 0 && p > 0) {
            p--
            if (p > 0 && Character.isLowSurrogate(t[p])) p--
            if (word) { while (p > 0 && !t[p - 1].isLetterOrDigit()) p--; while (p > 0 && t[p - 1].isLetterOrDigit()) p-- }
        } else if (dir > 0 && p < t.length) {
            p++
            if (p < t.length && Character.isLowSurrogate(t[p])) p++
            if (word) { while (p < t.length && t[p].isLetterOrDigit()) p++; while (p < t.length && !t[p].isLetterOrDigit() && t[p] != '\n') p++ }
        }
        e.caret = p; if (!extend) e.anchor = p
        e.goalX = null; pendingStyle = null
        changed(false)
    }

    fun moveVertical(dir: Int, extend: Boolean) {
        val e = edit ?: return
        val lay = e.layout ?: return
        val cur = lay.caret(e.caret)
        val gx = e.goalX ?: cur[0]
        val li = lay.lines.indexOf(lay.lineOf(e.caret))
        val ni = li + dir
        val p = when {
            ni < 0 -> 0
            ni >= lay.lines.size -> e.content.rich.text.length
            else -> { val l = lay.lines[ni]; lay.hit(gx, l.baseline) }
        }
        e.caret = p; if (!extend) e.anchor = p
        e.goalX = gx; pendingStyle = null
        changed(false)
    }

    fun moveLineEdge(end: Boolean, whole: Boolean, extend: Boolean) {
        val e = edit ?: return
        val p = if (whole) (if (end) e.content.rich.text.length else 0) else {
            val l = e.layout?.lineOf(e.caret) ?: return
            if (end) (if (l.end > l.start && l.end <= e.content.rich.text.length && l.end > 0 && e.content.rich.text.getOrNull(l.end - 1)?.let { it == ' ' || it == RichText.LINE_BREAK } == true && l.end < e.content.rich.text.length) l.end - 1 else l.end) else l.start
        }
        e.caret = p; if (!extend) e.anchor = p
        e.goalX = null; pendingStyle = null
        changed(false)
    }

    fun selectAll() {
        val e = edit ?: return
        e.anchor = 0; e.caret = e.content.rich.text.length
        changed(false)
    }

    fun selectedText(): String? = edit?.takeIf { it.hasSelection }?.let { it.content.rich.text.substring(it.selMin, it.selMax).replace(RichText.LINE_BREAK, '\n') }

    // ---------------------------------------------------------------- Treffer und Rahmen

    private fun toText(e: Edit, x: Double, y: Double): Pair<Double, Double> {
        val inv = e.transform.inverse()
        return inv.mapX(x, y) to inv.mapY(x, y)
    }

    private fun hitIndex(e: Edit, x: Double, y: Double): Int {
        val (tx, ty) = toText(e, x, y)
        return e.layout?.hit(tx, ty) ?: 0
    }

    private fun inside(e: Edit, x: Double, y: Double): Boolean {
        val (tx, ty) = toText(e, x, y)
        val b = e.layout?.bounds ?: return false
        val m = 8 / canvas.zoom / max(1e-6, e.transform.scale)
        val box = e.content.shape as? TextShape.Box
        if (box != null) return tx >= -m && ty >= -m && tx <= box.width + m && ty <= box.height + m
        return tx >= b[0] - m && ty >= b[1] - m && tx <= b[2] + m && ty <= b[3] + m
    }

    /** Anfasser des Textrahmens (0…7 im Uhrzeigersinn ab oben links) unter (x, y) oder −1. */
    private fun boxHandleAt(e: Edit, x: Double, y: Double): Int {
        val box = e.content.shape as? TextShape.Box ?: return -1
        val pts = handlePoints(box)
        val r = 7 / canvas.zoom
        for ((i, p) in pts.withIndex()) {
            val dx = e.transform.mapX(p.first, p.second) - x; val dy = e.transform.mapY(p.first, p.second) - y
            if (hypot(dx, dy) <= r) return i
        }
        return -1
    }

    private fun handlePoints(b: TextShape.Box): List<Pair<Double, Double>> {
        val w = b.width.toDouble(); val h = b.height.toDouble()
        return listOf(0.0 to 0.0, w / 2 to 0.0, w to 0.0, w to h / 2, w to h, w / 2 to h, 0.0 to h, 0.0 to h / 2)
    }

    /** Rahmen über einen Anfasser in der Größe ändern (der Text wird neu umbrochen, nicht skaliert). */
    private fun resizeBox(e: Edit, x: Double, y: Double) {
        val b0 = boxStart ?: return; val t0 = boxStartTransform ?: return
        val inv = t0.inverse()
        val tx = inv.mapX(x, y); val ty = inv.mapY(x, y)
        var l = 0.0; var t = 0.0; var r = b0.width.toDouble(); var bt = b0.height.toDouble()
        when (boxHandle) {
            0 -> { l = tx; t = ty }; 1 -> t = ty; 2 -> { r = tx; t = ty }; 3 -> r = tx
            4 -> { r = tx; bt = ty }; 5 -> bt = ty; 6 -> { l = tx; bt = ty }; 7 -> l = tx
        }
        val nl = min(l, r - 4); val nt = min(t, bt - 4)
        val nw = max(4.0, r - nl); val nh = max(4.0, bt - nt)
        setContent(e, e.content.copy(shape = TextShape.Box(nw.toFloat(), nh.toFloat())), Affine.translate(nl, nt).then(t0))
    }

    // ---------------------------------------------------------------- Zeichnen

    fun draw(sn: Snapshot) {
        // Rahmen beim Aufziehen
        val s = dragStart; val n = dragNow
        if (edit == null && s != null && n != null && (abs(n.first - s.first) + abs(n.second - s.second)) * canvas.zoom > 6) {
            val x0 = canvas.viewX(min(s.first, n.first)); val y0 = canvas.viewY(min(s.second, n.second))
            val x1 = canvas.viewX(max(s.first, n.first)); val y1 = canvas.viewY(max(s.second, n.second))
            Draw.path(floatArrayOf(x0, y0, x1, y0, x1, y1, x0, y1), true)?.let { Draw.ants(sn, it) }
        }
        val e = edit ?: return
        val lay = e.layout ?: return
        val t = e.transform
        fun v(x: Double, y: Double) = floatArrayOf(canvas.viewX(t.mapX(x, y)), canvas.viewY(t.mapY(x, y)))
        fun quad(x0: Double, y0: Double, x1: Double, y1: Double): FloatArray = v(x0, y0) + v(x1, y0) + v(x1, y1) + v(x0, y1)

        // Markierung
        if (e.hasSelection) {
            val hl = org.gnome.gdk.RGBA(0.21f, 0.52f, 0.89f, 0.35f)
            for (l in lay.lines) {
                val a = max(e.selMin, l.start); val b = min(e.selMax, l.end)
                if (b <= a && !(e.selMin <= l.start && e.selMax > l.end)) continue
                val xa = l.caretX[(a - l.start).coerceIn(0, l.caretX.size - 1)]
                val xb = if (e.selMax > l.end) l.caretX.last() + l.ascent * 0.25 else l.caretX[(b - l.start).coerceIn(0, l.caretX.size - 1)]
                Draw.path(quad(xa, l.baseline - l.ascent, xb, l.baseline + l.descent), true)?.let { sn.appendFill(it, org.gnome.gsk.FillRule.WINDING, hl) }
            }
        }
        // Rahmen bzw. Grundlinien
        val box = e.content.shape as? TextShape.Box
        if (box != null) {
            Draw.path(quad(0.0, 0.0, box.width.toDouble(), box.height.toDouble()), true)?.let { Draw.ants(sn, it) }
            for (p in handlePoints(box)) { val q = v(p.first, p.second); Draw.handle(sn, q[0], q[1], 7f) }
            if (lay.overflowFrom != null) {
                // Übersatz: Plus im Anfasser unten rechts (wie Photoshop)
                val q = v(box.width.toDouble(), box.height.toDouble())
                sn.appendColor(org.gnome.gdk.RGBA(0.85f, 0.1f, 0.1f, 1f), Draw.rect(q[0] - 3f, q[1] - 0.5f, 6f, 1f))
                sn.appendColor(org.gnome.gdk.RGBA(0.85f, 0.1f, 0.1f, 1f), Draw.rect(q[0] - 0.5f, q[1] - 3f, 1f, 6f))
            }
        } else for (l in lay.lines) {
            val w = max(l.width, 2.0)
            Draw.path(v(l.left, l.baseline) + v(l.left + w, l.baseline), false)?.let { Draw.line(sn, it, 1f) }
        }
        // Cursor
        if (!e.hasSelection) {
            val cpos = lay.caret(e.caret)
            val top = v(cpos[0], cpos[2]); val bot = v(cpos[0], cpos[3])
            Draw.path(top + bot, false)?.let { p ->
                sn.appendStroke(p, org.gnome.gsk.Stroke(3f), org.gnome.gdk.RGBA(1f, 1f, 1f, 0.8f))
                sn.appendStroke(p, org.gnome.gsk.Stroke(1.2f), org.gnome.gdk.RGBA(0f, 0f, 0f, 1f))
            }
        }
    }
}
