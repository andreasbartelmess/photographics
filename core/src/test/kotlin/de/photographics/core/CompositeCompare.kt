package de.photographics.core

import de.photographics.core.image.IntRect
import de.photographics.core.psd.PsdReader
import de.photographics.core.render.Compositor
import org.junit.Test
import java.io.File

/**
 * PG_COMPOSITE_LIST=liste.txt (ein PSD-Pfad je Zeile): unser Gesamtbild gegen das von Photoshop gespeicherte
 * zusammengeführte Bild (nur Dateien mit echtem Gesamtbild), auf einem Raster jedes 4. Pixels.
 * Ausgabe je Datei: mittlere und höchste Abweichung, Anteil > 2 Stufen.
 */
class CompositeCompare {
    @Test
    fun compare() {
        val list = System.getenv("PG_COMPOSITE_LIST") ?: return
        for (path in File(list).readLines().filter { it.isNotBlank() }) {
            try {
                // Speicherabgebildet: große Dateien nicht in den (bewusst kleinen) Test-Heap laden
                val bytes = java.io.RandomAccessFile(path, "r").use { it.channel.map(java.nio.channels.FileChannel.MapMode.READ_ONLY, 0, it.length()) }
                val ps = PsdReader.readComposite(bytes.duplicate())
                if (ps.hasRealComposite == false) { println("COMPOSITE übersprungen (kein echtes Gesamtbild): $path"); continue }
                // PG_SMART_RERENDER: Bildinhalte von Smartobjekten dekodieren und alle Smartobjekte neu berechnen
                // (statt Photoshops gespeichertem Raster)
                val rerender = System.getenv("PG_SMART_RERENDER") != null
                if (rerender) PsdReader.imageDecoder = { data ->
                    javax.imageio.ImageIO.read(java.io.ByteArrayInputStream(data))?.let { bi ->
                        val px = IntArray(bi.width * bi.height); bi.getRGB(0, 0, bi.width, bi.height, px, 0, bi.width)
                        de.photographics.core.image.TileGrid.fromPixels(bi.width, bi.height, px)
                    }
                }
                val doc = PsdReader.read(bytes.duplicate())
                if (rerender) for (l in doc.allLayers()) if (l is de.photographics.core.doc.SmartLayer) {
                    // Photoshops Raster streifenweise sichern (kleiner Test-Heap), dann neu berechnen und vergleichen
                    val band = 64
                    val saved = ArrayList<IntArray>()
                    var yy = 0
                    while (yy < doc.height) { val r = IntRect(0, yy, doc.width, minOf(doc.height, yy + band)); saved += IntArray(r.width * r.height).also { l.raster.readRect(r, it) }; yy += band }
                    l.transform = l.transform
                    var sum = 0L; var n = 0L; var mx = 0; var over = 0L
                    yy = 0
                    for (ps in saved) {
                        val r = IntRect(0, yy, doc.width, minOf(doc.height, yy + band)); yy += band
                        val ours = IntArray(r.width * r.height).also { l.raster.readRect(r, it) }
                        for (i in ps.indices) {
                            val a = ps[i]; val b = ours[i]
                            if ((a ushr 24) == 0 && (b ushr 24) == 0) continue
                            for (sh in intArrayOf(24, 16, 8, 0)) { val d = kotlin.math.abs(((a ushr sh) and 0xFF) - ((b ushr sh) and 0xFF)); sum += d; n++; if (d > mx) mx = d; if (d > 2) over++ }
                        }
                    }
                    saved.clear()
                    println("COMPOSITE   Smartobjekt neu: ${l.name} Filter ${l.smartFilters.filters.map { it.filterId }}: Ebene gegen Photoshop mittel %.2f, höchstens %d, > 2: %.2f %%".format(sum.toDouble() / maxOf(1, n), mx, over * 100.0 / maxOf(1, n)))
                }
                if (System.getenv("PG_VM_EXPERIMENT") == "nofull") for (l in doc.allLayers()) l.vectorMask = l.vectorMask?.let { de.photographics.core.doc.VectorMask(it.path, it.invert, it.enabled, it.linked, startFull = false) }
                if (System.getenv("PG_VM_EXPERIMENT") == "nomask") for (l in doc.allLayers()) if (l.vectorMask != null) l.mask = null
                val step = 4
                val w = doc.width; val h = doc.height
                var sum = 0L; var n = 0L; var worst = 0; var over = 0L
                val pairs = HashMap<Pair<Int, Int>, Int>()
                val psLayer = ps.root.children.first() as de.photographics.core.doc.RasterLayer
                var y = 0
                while (y < h) {
                    val r = IntRect(0, y, w, minOf(h, y + 1))
                    val ours = Compositor.renderArgb(doc, r)
                    val ref = IntArray(w); psLayer.raster.readRect(r, ref)
                    var x = 0
                    while (x < w) {
                        val a = ours[x]; val b = ref[x]
                        if ((b ushr 24) > 0 && System.getenv("PG_COMPOSITE_PAIRS") != null) {
                            val dd = intArrayOf(16, 8, 0).maxOf { s -> kotlin.math.abs(((a shr s) and 0xFF) - ((b shr s) and 0xFF)) }
                            if (dd > 2) pairs.merge((a and 0xFFFFFF) to (b and 0xFFFFFF), 1, Int::plus)
                        }
                        if ((b ushr 24) > 0) for (s in intArrayOf(16, 8, 0)) {
                            val d = kotlin.math.abs(((a shr s) and 0xFF) - ((b shr s) and 0xFF))
                            sum += d; n++; if (d > worst) worst = d; if (d > 2) over++
                        }
                        x += step
                    }
                    y += step
                }
                for ((k, v) in pairs.entries.sortedByDescending { it.value }.take(15)) println("COMPOSITE   unser %06X Photoshop %06X × %d".format(k.first, k.second, v))
                System.getenv("PG_COMPOSITE_OUT")?.let { dir ->
                    val all = Compositor.renderArgb(doc, IntRect(0, 0, w, h))
                    val bi = java.awt.image.BufferedImage(w, h, java.awt.image.BufferedImage.TYPE_INT_ARGB); bi.setRGB(0, 0, w, h, all, 0, w)
                    javax.imageio.ImageIO.write(bi, "png", File(dir, File(path).nameWithoutExtension + "_pg.png"))
                }
                println("COMPOSITE %s: mittel %.2f, höchstens %d, > 2: %.2f %%".format(File(path).name, sum.toDouble() / maxOf(1, n), worst, over * 100.0 / maxOf(1, n)))
            } catch (e: Throwable) {
                println("COMPOSITE FEHLER ${File(path).name}: ${e.message}")
            }
            System.gc()
        }
    }
}
