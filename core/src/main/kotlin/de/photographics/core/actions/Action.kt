package de.photographics.core.actions

import de.photographics.core.tr

/**
 * Ein Arbeitsschritt einer Aktion: Befehl ([command], siehe [ActionCommands]) mit Parametern als
 * Text (so steht alles lesbar in einer Datei). Abgeschaltete Schritte reichen das Bild unverändert
 * weiter (wie das Häkchen in Photoshops Aktionen-Bedienfeld).
 */
data class ActionStep(
    val command: String,
    val params: Map<String, String> = emptyMap(),
    val enabled: Boolean = true,
    /** Beim Abspielen auf einem offenen Bild anhalten und den Dialog zeigen (Photoshops „Dialog ein/aus“). */
    val dialog: Boolean = false,
) {
    fun str(key: String, def: String = ""): String = params[key] ?: def
    fun num(key: String, def: Float = 0f): Float = params[key]?.toFloatOrNull() ?: def
    fun int(key: String, def: Int = 0): Int = params[key]?.toFloatOrNull()?.toInt() ?: def
    fun bool(key: String, def: Boolean = false): Boolean = params[key]?.let { it == "1" || it == "true" } ?: def
    fun with(key: String, value: Any): ActionStep = copy(params = params + (key to fmt(value)))

    /** Kurzbeschreibung für Listen und Knoten (z. B. „Gaußscher Weichzeichner · 4,0 px“). */
    val label: String get() = ActionCommands.label(this)
    val summary: String get() = ActionCommands.summary(this)

    companion object {
        fun fmt(v: Any): String = when (v) {
            is Boolean -> if (v) "1" else "0"
            is Float -> if (v == v.toInt().toFloat()) v.toInt().toString() else v.toString()
            is Double -> fmt(v.toFloat())
            else -> v.toString()
        }
    }
}

/** Knoten im Graphen: ein Schritt an einer Stelle der Fläche. */
data class ActionNode(val id: Int, val step: ActionStep, val x: Float = 0f, val y: Float = 0f)

/** Verbindung: Ausgang [fromPort] von [from] → Eingang [toPort] von [to]. */
data class ActionLink(val from: Int, val fromPort: Int, val to: Int, val toPort: Int)

/**
 * Eine Aktion als Knotengraph (wie DaVinci Resolves Color-Seite): Quelle „Bild“, Schritte, Verzweigungen
 * (ein Ausgang an mehrere Knoten = Kopie des Bildes), Bedingungen mit Ja/Nein-Ausgang, ein Mischer
 * für zwei Zweige und Ausgänge (Export, Ergebnis). Eine Photoshop-Aktion ist hier einfach eine Kette.
 */
data class PgAction(
    val name: String,
    val nodes: List<ActionNode> = emptyList(),
    val links: List<ActionLink> = emptyList(),
    /** Farbe in der Liste (Photoshops Schalterfarbe), Index in [COLORS]; 0 = keine. */
    val color: Int = 0,
    /** Beim Abspielen auf einem offenen Bild: Filter als Smartfilter, Korrekturen als Einstellungsebenen. */
    val nonDestructive: Boolean = false,
) {
    val source: ActionNode? get() = nodes.firstOrNull { it.step.command == ActionCommands.SOURCE }
    fun node(id: Int) = nodes.firstOrNull { it.id == id }
    fun outgoing(id: Int) = links.filter { it.from == id }
    fun incoming(id: Int) = links.filter { it.to == id }
    val nextId: Int get() = (nodes.maxOfOrNull { it.id } ?: 0) + 1

    /**
     * Schritte als Liste, wenn die Aktion eine einfache Kette ist (ohne Verzweigung, Bedingung, Mischer);
     * sonst null. So lässt sie sich wie in Photoshop als Liste zeigen und bearbeiten.
     */
    fun chain(): List<ActionNode>? {
        val src = source ?: return null
        val out = ArrayList<ActionNode>()
        var cur = src
        val seen = HashSet<Int>()
        while (true) {
            if (!seen.add(cur.id)) return null
            val next = outgoing(cur.id)
            if (next.size > 1) return null
            val l = next.firstOrNull() ?: break
            val n = node(l.to) ?: return null
            if (incoming(n.id).size > 1 || ActionCommands.outputs(n.step) > 1 || ActionCommands.inputs(n.step) > 1) return null
            out += n
            cur = n
        }
        // Knoten außerhalb der Kette (lose) zählen nicht als Kette
        return if (out.size + 1 == nodes.size) out else null
    }

    /** Schritt [step] am Ende der Kette anhängen (bzw. vor einem abschließenden „Ergebnis“). */
    fun append(step: ActionStep): PgAction {
        val src = source ?: return withChain(listOf(step))
        val c = chain()
        if (c == null) {
            // Graph: neuer Knoten rechts von allen, nicht verbunden
            val x = (nodes.maxOfOrNull { it.x } ?: 0f) + NODE_GAP
            return copy(nodes = nodes + ActionNode(nextId, step, x, src.y))
        }
        val steps = c.map { it.step }.toMutableList()
        val endsInResult = steps.lastOrNull()?.command == ActionCommands.RESULT
        if (endsInResult) steps.add(steps.size - 1, step) else steps += step
        return withChain(steps)
    }

    /** Aktion als Kette dieser Schritte neu aufbauen (Quelle links, Schritte nach rechts). */
    fun withChain(steps: List<ActionStep>): PgAction {
        val ns = ArrayList<ActionNode>()
        val ls = ArrayList<ActionLink>()
        val src = source
        ns += ActionNode(1, src?.step ?: ActionStep(ActionCommands.SOURCE), 0f, 0f)
        for ((i, s) in steps.withIndex()) {
            val id = i + 2
            ns += ActionNode(id, s, (i + 1) * NODE_GAP, 0f)
            ls += ActionLink(id - 1, 0, id, 0)
        }
        return copy(nodes = ns, links = ls)
    }

    companion object {
        const val NODE_GAP = 270f
        /** Farben wie Photoshops Aktionsschalter: keine, Rot, Orange, Gelb, Grün, Blau, Violett, Grau. */
        val COLORS = intArrayOf(0, 0xFFE5484D.toInt(), 0xFFF76B15.toInt(), 0xFFFFC53D.toInt(), 0xFF30A46C.toInt(), 0xFF0090FF.toInt(), 0xFF8E4EC6.toInt(), 0xFF8B8D98.toInt())

        /** Neue, leere Aktion: nur die Quelle. */
        fun empty(name: String) = PgAction(name).withChain(emptyList())
    }
}

/** Ein Satz Aktionen (Photoshops Aktionssatz / .atn-Datei). */
data class ActionSet(val name: String, val actions: List<PgAction> = emptyList())

/**
 * Textformat für Aktionen (eine Zeile je Eintrag, Tabs trennen, Werte prozentkodiert):
 * ```
 * photographics-actions	1
 * set	Name
 * action	Name	Farbe	nichtDestruktiv
 * node	id	x	y	aktiv	dialog	befehl	k=v	k=v …
 * link	von	ausgang	nach	eingang
 * ```
 */
object ActionCodec {
    /** Kaputte Koordinaten (NaN/Unendlich) aus Dateien auf 0 setzen – sonst entsteht im Editor ein NaN-Zoom. */
    private fun finiteOr0(v: Float) = if (v.isFinite()) v else 0f

    private const val MAGIC = "photographics-actions"

    private fun esc(s: String) = buildString {
        for (c in s) when (c) {
            '%' -> append("%25"); '\t' -> append("%09"); '\n' -> append("%0A"); '\r' -> append("%0D"); '=' -> append("%3D")
            else -> append(c)
        }
    }

    private fun unesc(s: String): String {
        if ('%' !in s) return s
        val sb = StringBuilder()
        var i = 0
        while (i < s.length) {
            val h = if (s[i] == '%' && i + 3 <= s.length) s.substring(i + 1, i + 3).toIntOrNull(16) else null
            if (h != null) { sb.append(h.toChar()); i += 3 } else { sb.append(s[i]); i++ }
        }
        return sb.toString()
    }

    fun encode(sets: List<ActionSet>): String = buildString {
        append(MAGIC).append("\t1\n")
        for (set in sets) {
            append("set\t").append(esc(set.name)).append('\n')
            for (a in set.actions) {
                append("action\t").append(esc(a.name)).append('\t').append(a.color).append('\t').append(if (a.nonDestructive) 1 else 0).append('\n')
                for (n in a.nodes) {
                    append("node\t").append(n.id).append('\t').append(n.x).append('\t').append(n.y).append('\t')
                        .append(if (n.step.enabled) 1 else 0).append('\t').append(if (n.step.dialog) 1 else 0).append('\t').append(esc(n.step.command))
                    for ((k, v) in n.step.params) append('\t').append(esc(k)).append('=').append(esc(v))
                    append('\n')
                }
                for (l in a.links) append("link\t").append(l.from).append('\t').append(l.fromPort).append('\t').append(l.to).append('\t').append(l.toPort).append('\n')
            }
        }
    }

    /** Liest Aktionssätze; unlesbare Zeilen werden übersprungen. Leere Liste = kein Aktionsformat. */
    fun decode(text: String): List<ActionSet> {
        val lines = text.lines()
        if (lines.firstOrNull()?.startsWith(MAGIC) != true) return emptyList()
        val sets = ArrayList<ActionSet>()
        var setName: String? = null
        val actions = ArrayList<PgAction>()
        var cur: PgAction? = null
        val nodes = ArrayList<ActionNode>(); val links = ArrayList<ActionLink>()
        fun closeAction() { cur?.let { actions += it.copy(nodes = nodes.toList(), links = links.toList()) }; cur = null; nodes.clear(); links.clear() }
        fun closeSet() { closeAction(); setName?.let { sets += ActionSet(it, actions.toList()) }; setName = null; actions.clear() }
        for (line in lines.drop(1)) {
            val p = line.split('\t')
            runCatching {
                when (p[0]) {
                    "set" -> { closeSet(); setName = unesc(p[1]) }
                    "action" -> { closeAction(); if (setName == null) setName = tr("Aktionen"); cur = PgAction(unesc(p[1]), color = p.getOrNull(2)?.toIntOrNull() ?: 0, nonDestructive = p.getOrNull(3) == "1") }
                    "node" -> if (cur != null) {
                        val params = LinkedHashMap<String, String>()
                        for (kv in p.drop(7)) { val i = kv.indexOf('='); if (i > 0) params[unesc(kv.substring(0, i))] = unesc(kv.substring(i + 1)) }
                        nodes += ActionNode(p[1].toInt(), ActionStep(unesc(p[6]), params, p[4] == "1", p[5] == "1"), finiteOr0(p[2].toFloat()), finiteOr0(p[3].toFloat()))
                    }
                    "link" -> if (cur != null) links += ActionLink(p[1].toInt(), p[2].toInt(), p[3].toInt(), p[4].toInt())
                }
            }
        }
        closeSet()
        return sets
    }
}
