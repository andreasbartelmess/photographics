package de.photographics.core.actions

import de.photographics.core.doc.Document
import de.photographics.core.doc.PixelLayer
import de.photographics.core.editor.Editor
import de.photographics.core.image.Resample
import de.photographics.core.image.ResampleMethod
import de.photographics.core.render.BlendMode
import de.photographics.core.render.Compositor
import de.photographics.core.tr

/**
 * Spielt eine Aktion als Graph ab. Das Bild läuft von der Quelle durch die Knoten; ein Ausgang mit
 * mehreren Verbindungen teilt es (die weiteren Zweige bekommen Kopien), eine Bedingung schickt es
 * nur in einen Zweig, der Mischer legt zwei Zweige als Ebenen übereinander.
 *
 * Der Zweig, der zu „Ergebnis ins Bild“ führt (sonst der erste), arbeitet auf dem übergebenen
 * Editor – auf einem offenen Bild also mit Verlauf. Kopien haben keinen Verlauf.
 */
object ActionRunner {
    class Result(val warnings: List<String>, val steps: Int)

    /** Knoten in Abarbeitungsreihenfolge (nur von der Quelle erreichbare). */
    fun order(a: PgAction): List<ActionNode> {
        val src = a.source ?: return emptyList()
        val reach = HashSet<Int>()
        val stack = ArrayDeque(listOf(src.id))
        while (stack.isNotEmpty()) { val id = stack.removeLast(); if (reach.add(id)) a.outgoing(id).forEach { stack.addLast(it.to) } }
        val indeg = HashMap<Int, Int>()
        for (id in reach) indeg[id] = a.incoming(id).count { it.from in reach }
        val q = ArrayDeque(listOf(src.id))
        val out = ArrayList<ActionNode>()
        while (q.isNotEmpty()) {
            val id = q.removeFirst()
            a.node(id)?.let { out += it }
            // Nach Lage auf der Fläche, damit gleichrangige Zweige in sichtbarer Reihenfolge laufen
            for (l in a.outgoing(id).sortedWith(compareBy({ a.node(it.to)?.y ?: 0f }, { a.node(it.to)?.x ?: 0f }))) {
                val d = (indeg[l.to] ?: 0) - 1
                indeg[l.to] = d
                if (d == 0) q.addLast(l.to)
            }
        }
        return out   // Knoten in Zyklen fehlen (der Editor lässt keine zu)
    }

    /** Knoten, von denen ein „Ergebnis ins Bild“ erreichbar ist. */
    private fun towardsResult(a: PgAction): Set<Int> {
        val res = HashSet<Int>()
        val stack = ArrayDeque(a.nodes.filter { it.step.command == ActionCommands.RESULT }.map { it.id })
        while (stack.isNotEmpty()) { val id = stack.removeLast(); if (res.add(id)) a.incoming(id).forEach { stack.addLast(it.from) } }
        return res
    }

    /**
     * [live]: Editor des Bildes (offenes Bild oder im Stapel geöffnete Datei). [onNode]: nach jedem
     * Knoten (Vorschaubilder im Editor). Wirft [ActionException], wenn ein Schritt scheitert.
     */
    fun run(
        a: PgAction, live: Editor, host: ActionHost,
        cancelled: () -> Boolean = { false },
        onNode: ((ActionNode, Editor) -> Unit)? = null,
    ): Result {
        val warnings = ArrayList<String>()
        val warnHost = object : ActionHost by host {
            override fun warn(msg: String) { warnings += msg; host.warn(msg) }
        }
        val toResult = towardsResult(a)
        val inbox = HashMap<Int, Array<Editor?>>()
        var steps = 0
        val pausedBefore = live.recordingPaused
        live.recordingPaused = true
        try {
            for (n in order(a)) {
                if (cancelled()) throw ActionException(tr("Abgebrochen"))
                val s = n.step
                val ins: Array<Editor?> = if (s.command == ActionCommands.SOURCE) arrayOf(live) else inbox.remove(n.id) ?: continue
                val first = ins.firstOrNull { it != null } ?: continue
                val outs = arrayOfNulls<Editor>(ActionCommands.outputs(s))
                when {
                    !s.enabled -> if (outs.isNotEmpty()) outs[0] = first
                    s.command == ActionCommands.CONDITION -> outs[if (ActionCommands.test(s, first.doc, warnHost)) 0 else 1] = first
                    s.command == ActionCommands.MIXER -> {
                        val lo = ins.getOrNull(0); val hi = ins.getOrNull(1)
                        // Ebenennamen nach dem, was im Zweig zuletzt geschah („Gaußscher Weichzeichner“)
                        fun branch(port: Int) = a.links.firstOrNull { it.to == n.id && it.toPort == port }?.let { a.node(it.from) }
                            ?.let { b -> if (b.step.command == ActionCommands.SOURCE) host.sourceName.substringBeforeLast('.').ifBlank { null } else ActionCommands.nodeTitle(b.step) }
                        outs[0] = if (lo == null || hi == null) first else mix(s, lo, hi, live, branch(0) ?: tr("Unten"), branch(1) ?: tr("Oben"))
                    }
                    else -> {
                        try {
                            ActionCommands.execute(s, first, warnHost, a.nonDestructive && first === live)
                        } catch (e: ActionException) {
                            throw ActionException(tr("{0}: {1}", s.label, e.message ?: ""))
                        }
                        if (first !== live) first.history.clear()
                        if (s.command != ActionCommands.SOURCE && s.command != ActionCommands.RESULT) steps++
                        if (outs.isNotEmpty()) outs[0] = first
                    }
                }
                onNode?.invoke(n, first)
                // Weitergeben: der Zweig zum Ergebnis bekommt das Bild selbst, die anderen Kopien
                for ((port, ed) in outs.withIndex()) {
                    if (ed == null) continue
                    val links = a.outgoing(n.id).filter { it.fromPort == port }
                        .sortedByDescending { it.to in toResult }
                    for ((k, l) in links.withIndex()) {
                        val target = a.node(l.to) ?: continue
                        val e = if (k == 0) ed else Editor(ed.doc.duplicate()).also { it.recordingPaused = true }
                        val box = inbox.getOrPut(l.to) { arrayOfNulls(maxOf(1, ActionCommands.inputs(target.step))) }
                        if (l.toPort in box.indices) box[l.toPort] = e
                    }
                }
            }
        } finally {
            live.recordingPaused = pausedBefore
        }
        return Result(warnings, steps)
    }

    /**
     * Zwei Zweige als Ebenen: unten [lo], oben [hi] (mit Modus und Deckkraft). Läuft einer der beiden
     * auf dem offenen Bild, bekommt es den gemischten Inhalt als einen Verlaufsschritt.
     */
    private fun mix(s: ActionStep, lo: Editor, hi: Editor, live: Editor, loName: String, hiName: String): Editor {
        val a = lo.doc; val b = hi.doc
        val d = Document(a.width, a.height)
        d.dpi = a.dpi; d.colorProfile = a.colorProfile
        val bottom = PixelLayer(loName, Compositor.renderGrid(a))
        var topGrid = Compositor.renderGrid(b)
        if (b.width != a.width || b.height != a.height) topGrid = Resample.resizeGrid(topGrid, a.width, a.height, ResampleMethod.BICUBIC)
        val top = PixelLayer(if (hiName == loName) tr("{0} Kopie", hiName) else hiName, topGrid)
        top.blendMode = BlendMode.entries.firstOrNull { it.name == s.str("blend") } ?: BlendMode.NORMAL
        top.opacity = (s.num("opacity", 100f) / 100f).coerceIn(0f, 1f)
        d.root.add(bottom); d.root.add(top); d.activeLayer = top
        if (!s.bool("layers", true)) {
            val flat = PixelLayer(tr("Hintergrund"), Compositor.renderGrid(d))
            d.root.remove(bottom); d.root.remove(top); d.root.add(flat); d.activeLayer = flat
        }
        val target = if (lo === live || hi === live) live else null
        return if (target != null) { target.replaceContent(tr("Ebenenmischer"), d); target } else Editor(d).also { it.recordingPaused = true }
    }
}
