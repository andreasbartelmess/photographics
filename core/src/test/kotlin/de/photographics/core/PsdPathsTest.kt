package de.photographics.core

import de.photographics.core.psd.PsdReader
import de.photographics.core.psd.PsdWriter
import java.io.File
import de.photographics.core.vector.PathOp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pfade, Hilfslinien und Vektormasken im PSD (Rundlauf mit Photoshop: ~/vm-tools/pg). */
class PsdPathsTest {
    /** PG_PATHS_IN=datei.psd [PG_PATHS_OUT=neu.psd]: Inhalt ausgeben und mit photographics neu speichern. */
    @Test
    fun roundTripFixture() {
        val inp = System.getenv("PG_PATHS_IN") ?: return
        val doc = PsdReader.read(File(inp).readBytes())
        println("GUIDES ${doc.guides.size}")
        for (g in doc.guides) println("  ${if (g.vertical) "VERTICAL" else "HORIZONTAL"} ${g.position}")
        fun dump(title: String, p: de.photographics.core.vector.VectorPath) {
            println("PATH $title subs=${p.subpaths.size}")
            for (s in p.subpaths) {
                println("  SUB closed=${s.closed} n=${s.anchors.size}")
                for (a in s.anchors) println("    ${if (a.smooth) "SMOOTH" else "CORNER"} a=${a.x},${a.y} l=${a.inX},${a.inY} r=${a.outX},${a.outY}")
            }
        }
        for (p in doc.paths) dump("\"${p.name}\"", p.path)
        doc.workPath?.let { dump("WORKPATH", it) }
        for (l in doc.root.children) println("LAYER \"${l.name}\" ${l::class.simpleName}")
        System.getenv("PG_PATHS_OUT")?.let { File(it).writeBytes(PsdWriter.write(doc)) }
    }

    /** PG_PATHS_FILLS=fills_ps.psd: Pfade als Auswahl (Photoshop-Alphakanäle sel0…) gegen unsere Füllung. */
    @Test
    fun fillParityFixture() {
        val inp = System.getenv("PG_PATHS_FILLS") ?: return
        val doc = PsdReader.read(File(inp).readBytes())
        val list = doc.paths.map { it.name to it.path } + listOfNotNull(doc.workPath?.let { "Arbeitspfad" to it })
        for ((i, np) in list.withIndex()) {
            val ch = doc.channels.firstOrNull { it.name == "sel$i" } ?: run { println("FILL $i ${np.first}: kein Kanal"); continue }
            val ours = np.second.fillMask(doc.width, doc.height)
            var sum = 0L; var max = 0; var over2 = 0
            for (y in 0 until doc.height) for (x in 0 until doc.width) {
                val d = kotlin.math.abs((ours.get(x, y) and 0xFF) - (ch.grid.get(x, y) and 0xFF))
                sum += d; if (d > max) max = d; if (d > 2) over2++
            }
            println("FILL $i \"${np.first}\" mittel=${"%.3f".format(sum.toDouble() / (doc.width * doc.height))} max=$max über2=$over2")
        }
    }

    /**
     * Von Photoshop 2026 erzeugte Datei (~/vm-tools/pg/make.jsx): sechs Pfade mit allen Pfadvorgängen,
     * offenem Beschneidungspfad, Umlautnamen, Arbeitspfad aus einer Auswahl mit Loch, Formebene,
     * Hilfslinien und je Pfad Photoshops Auswahl als Alphakanal „selN“.
     */
    private fun psFile() = PsdReader.read(javaClass.getResourceAsStream("/psd/paths/ps2026-pfade.psd")!!.readBytes())

    @Test
    fun readsPhotoshopPathsGuidesAndClippingPath() {
        val doc = psFile()
        assertEquals(listOf(true to 100.5, true to 400.0, false to 333.25), doc.guides.map { it.vertical to it.position })
        assertEquals(listOf("Rahmen mit Loch", "Schnitt und XOR", "Offene Kurve", "tmp", "Grün Äß überlappend", "Nur subtrahieren"), doc.paths.map { it.name })
        assertEquals(listOf(PathOp.ADD, PathOp.SUBTRACT), doc.paths[0].path.subpaths.map { it.op })
        assertEquals(listOf(PathOp.ADD, PathOp.INTERSECT, PathOp.XOR), doc.paths[1].path.subpaths.map { it.op })
        assertEquals(listOf(null, null, 2.5f, null, null, null), doc.paths.map { it.clipFlatness })
        assertEquals(3, doc.workPath!!.subpaths.size)
    }

    /** Pfadfläche (Pfad als Auswahl, Formebenen) wie Photoshop: Kurvenkanten weichen höchstens leicht ab. */
    @Test
    fun pathFillMatchesPhotoshopSelections() {
        val doc = psFile()
        val list = doc.paths.map { it.path } + doc.workPath!!
        for ((i, p) in list.withIndex()) {
            val ch = doc.channels.first { it.name == "sel$i" }
            val ours = p.fillMask(doc.width, doc.height)
            var sum = 0L; var max = 0
            for (y in 0 until doc.height) for (x in 0 until doc.width) {
                val d = kotlin.math.abs((ours.get(x, y) and 0xFF) - (ch.grid.get(x, y) and 0xFF)); sum += d; if (d > max) max = d
            }
            val mean = sum.toDouble() / (doc.width * doc.height)
            assertTrue("Pfad $i: mittel $mean", mean < 0.06)
            assertTrue("Pfad $i: max $max", max <= 40)
        }
    }

    @Test
    fun roundTripKeepsOpsClippingPathAndNames() {
        val doc = psFile()
        val back = PsdReader.read(PsdWriter.write(doc))
        assertEquals(doc.guides, back.guides)
        assertEquals(doc.paths.map { it.name }, back.paths.map { it.name })
        assertEquals(doc.paths.map { p -> p.path.subpaths.map { it.op to it.closed } }, back.paths.map { p -> p.path.subpaths.map { it.op to it.closed } })
        assertEquals(doc.paths.map { it.clipFlatness }, back.paths.map { it.clipFlatness })
        assertEquals(doc.workPath!!.subpaths.map { it.op }, back.workPath!!.subpaths.map { it.op })
    }

    @Test
    fun pathFromSelectionKeepsHolesForPhotoshop() {
        // Ring: außen 10..90, innen 30..70 (gegenläufig wie Auswahlumrisse) → alle Teilpfade „ausschließen“
        val outer = floatArrayOf(10f, 10f, 90f, 10f, 90f, 90f, 10f, 90f)
        val inner = floatArrayOf(30f, 30f, 30f, 70f, 70f, 70f, 70f, 30f)
        val p = de.photographics.core.vector.VectorPath.fromOutlines(listOf(outer, inner), 0.5)
        assertTrue(p.subpaths.all { it.op == PathOp.XOR })
        val m = p.fillMask(100, 100)
        assertEquals(255, m.get(20, 20) and 0xFF); assertEquals(0, m.get(50, 50) and 0xFF)
    }
}
