package de.photographics.core

import de.photographics.core.psd.PsdReader
import org.junit.Test
import java.io.File

/** PG_CORPUS=liste.txt (ein PSD-Pfad je Zeile): Import-Hinweise aller Dateien zählen (Kompatibilitätsübersicht). */
class CorpusScan {
    @Test
    fun scan() {
        val list = System.getenv("PG_CORPUS") ?: return
        val counts = java.util.TreeMap<String, Int>()
        var ok = 0; var failed = 0
        for (path in File(list).readLines().filter { it.isNotBlank() }) {
            try {
                val f = File(path)
                if (f.length() > (System.getenv("PG_CORPUS_MAX_MB")?.toLong() ?: 400L) shl 20) { counts.merge("(übersprungen: > 400 MB)", 1, Int::plus); continue }
                val doc = java.nio.channels.FileChannel.open(f.toPath()).use { ch ->
                    PsdReader.read(ch.map(java.nio.channels.FileChannel.MapMode.READ_ONLY, 0, ch.size()))
                }
                for (w in doc.importWarnings.toSet()) counts.merge(w, 1, Int::plus)
                ok++
                doc.root.children.clear(); System.gc()
            } catch (e: Throwable) {
                failed++; counts.merge("FEHLER " + (e.message ?: e.javaClass.simpleName).take(120), 1, Int::plus)
            }
        }
        println("CORPUS gelesen $ok, Fehler $failed")
        for ((k, v) in counts.entries.sortedByDescending { it.value }) println("CORPUS %4d  %s".format(v, k))
    }
}
