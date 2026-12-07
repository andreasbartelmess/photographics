package de.photographics.gnome

import de.photographics.core.actions.ActionHost
import de.photographics.core.doc.Document
import de.photographics.core.export.ExportPreset
import de.photographics.core.tr
import java.io.File

/** Exporte von Aktionen in Dateien (GNOME). */
object ActionFiles {
    /**
     * Gastgeber für ein Bild [name]. Exporte ohne eigenen Ordner gehen nach [folder]; fehlt auch der,
     * scheitert der Schritt mit einer Meldung. Vorhandene Dateien bekommen eine Nummer.
     */
    fun host(name: String, folder: File?, index: Int = 1, onExport: (File) -> Unit = {}): ActionHost = object : ActionHost {
        override val sourceName = name
        override val index = index
        override fun export(doc: Document, preset: ExportPreset, folder0: String, fileName: String) {
            val dir = folder0.takeIf { it.isNotBlank() }?.let { File(expand(it)) } ?: folder
                ?: throw de.photographics.core.actions.ActionException(tr("Kein Zielordner für den Export – im Knoten einen Ordner eintragen oder das Bild zuerst speichern."))
            dir.mkdirs()
            var f = File(dir, fileName + preset.suffix + "." + preset.format.ext)
            var n = 2
            while (f.exists()) { f = File(dir, fileName + preset.suffix + "_" + n + "." + preset.format.ext); n++ }
            FileIO.export(doc, f, preset)
            onExport(f)
        }
    }

    /** „~/Bilder/web“ → Heimatordner. */
    fun expand(p: String) = if (p.startsWith("~/")) System.getProperty("user.home") + p.substring(1) else p

    /** Exportiert die Aktion etwas, ohne dass ein Ordner feststeht? */
    fun needsFolder(a: de.photographics.core.actions.PgAction) =
        a.nodes.any { it.step.enabled && it.step.command == de.photographics.core.actions.ActionCommands.EXPORT && it.step.str("folder").isBlank() }
}
