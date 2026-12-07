package de.photographics.gnome

import de.photographics.core.actions.ActionCodec
import de.photographics.core.actions.ActionDefaults
import de.photographics.core.actions.ActionSet
import de.photographics.core.actions.PgAction
import java.io.File

/**
 * Aktionssätze der GNOME-Version (~/.config/photographics/actions.pga), für alle Fenster gemeinsam.
 * Beim ersten Start mit den mitgelieferten Beispielen.
 */
object ActionStore {
    private val file: File by lazy {
        val base = System.getenv("XDG_CONFIG_HOME")?.takeIf { it.isNotBlank() } ?: (System.getProperty("user.home") + "/.config")
        File(base, "photographics").apply { mkdirs() }.resolve("actions.pga")
    }

    var sets: List<ActionSet> = load()
        private set

    private val listeners = ArrayList<() -> Unit>()

    /** [l] bei jeder Änderung aufrufen (Hauptthread). */
    fun listen(l: () -> Unit) { listeners += l }
    fun unlisten(l: () -> Unit) { listeners -= l }

    private fun load(): List<ActionSet> =
        runCatching { if (file.exists()) ActionCodec.decode(file.readText()) else null }.getOrNull() ?: ActionDefaults.sets()

    fun update(f: (List<ActionSet>) -> List<ActionSet>) {
        sets = f(sets)
        runCatching {
            val tmp = File(file.parentFile, file.name + ".tmp")
            tmp.writeText(ActionCodec.encode(sets))
            java.nio.file.Files.move(tmp.toPath(), file.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING, java.nio.file.StandardCopyOption.ATOMIC_MOVE)
        }
        for (l in listeners.toList()) l()
    }

    /** Aktion [a] an Stelle ([set], [index]) ersetzen. */
    fun replace(set: Int, index: Int, a: PgAction) = update { s ->
        s.mapIndexed { i, st -> if (i != set) st else st.copy(actions = st.actions.mapIndexed { k, x -> if (k == index) a else x }) }
    }

    fun add(set: Int, a: PgAction) = update { s ->
        if (s.isEmpty()) listOf(ActionSet(de.photographics.core.tr("Eigene Aktionen"), listOf(a)))
        else s.mapIndexed { i, st -> if (i != set.coerceIn(0, s.size - 1)) st else st.copy(actions = st.actions + a) }
    }

    fun remove(set: Int, index: Int) = update { s ->
        s.mapIndexed { i, st -> if (i != set) st else st.copy(actions = st.actions.filterIndexed { k, _ -> k != index }) }
    }

    /** Freier Satzname („Standardaktionen 2“). */
    fun freeSetName(base: String): String {
        val names = sets.map { it.name }.toSet()
        if (base !in names) return base
        var n = 2
        while ("$base $n" in names) n++
        return "$base $n"
    }

    /** Freier Name („Aktion 3“). */
    fun freeName(base: String): String {
        val names = sets.flatMap { it.actions }.map { it.name }.toSet()
        if (base !in names) return base
        var n = 2
        while ("$base $n" in names) n++
        return "$base $n"
    }
}
