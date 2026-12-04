package de.photographics.core

import de.photographics.core.adjust.GradientColorStop
import de.photographics.core.adjust.GradientMapAdj
import de.photographics.core.adjust.GradientMethod
import de.photographics.core.doc.AdjustmentLayer
import de.photographics.core.doc.Document
import de.photographics.core.doc.PixelLayer
import de.photographics.core.image.TileGrid
import de.photographics.core.psd.PsdReader
import de.photographics.core.psd.PsdWriter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Verlaufsumsetzung gegen Photoshop 2026 (resources/adjust/gradientmap: gmin.png = Eingabe 256×36 –
 * Graurampe, R/G/B-Rampen, Zufallsfarben –, gm_*.png = Photoshops Ergebnis; erzeugt mit ~/vm-tools/pg/gm).
 */
class GradientMapTest {
    private fun png(name: String): IntArray {
        val img = javax.imageio.ImageIO.read(javaClass.getResourceAsStream("/adjust/gradientmap/$name")!!)
        return img.getRGB(0, 0, img.width, img.height, null, 0, img.width)
    }

    private fun stops(vararg s: IntArray) = s.map { GradientColorStop(it[0], it[1], (it[2] shl 16) or (it[3] shl 8) or it[4]) }
    private val bw = stops(intArrayOf(0, 50, 0, 0, 0), intArrayOf(4096, 50, 255, 255, 255))
    private val rb = stops(intArrayOf(0, 50, 255, 0, 0), intArrayOf(4096, 50, 0, 0, 255))
    private val tri = stops(intArrayOf(0, 50, 0, 0, 0), intArrayOf(1229, 25, 255, 128, 0), intArrayOf(4096, 50, 255, 255, 255))
    private val m3a = stops(intArrayOf(0, 50, 0, 0, 0), intArrayOf(1229, 50, 255, 128, 0), intArrayOf(4096, 50, 255, 255, 255))
    private val m3d = stops(intArrayOf(0, 50, 0, 0, 0), intArrayOf(1000, 50, 200, 50, 100), intArrayOf(4096, 50, 0, 255, 0))
    private val m4 = stops(intArrayOf(0, 50, 30, 0, 90), intArrayOf(1200, 50, 250, 40, 10), intArrayOf(2500, 50, 60, 220, 60), intArrayOf(4096, 50, 240, 240, 200))
    private val m3mid = stops(intArrayOf(0, 50, 0, 0, 0), intArrayOf(1229, 30, 255, 128, 0), intArrayOf(4096, 70, 255, 255, 255))
    private val ovs = stops(intArrayOf(0, 50, 0, 0, 0), intArrayOf(1365, 50, 200, 60, 30), intArrayOf(2731, 50, 100, 200, 90), intArrayOf(4096, 50, 255, 255, 255))
    private val m3c = stops(intArrayOf(0, 50, 0, 0, 0), intArrayOf(2048, 50, 200, 50, 100), intArrayOf(4096, 50, 0, 255, 0))
    private val off = stops(intArrayOf(800, 70, 20, 200, 60), intArrayOf(3000, 50, 240, 240, 40))

    /** Höchste Abweichung (Stufen) und Anteil der Werte > 1 daneben. */
    private fun compare(job: String, a: GradientMapAdj): Pair<Int, Double> {
        val input = png("gmin.png"); val ps = png("gm_$job.png")
        val map = a.compile()
        var worst = 0; var over = 0
        for (i in input.indices) {
            val o = map.map(input[i] and 0xFFFFFF)
            for (s in intArrayOf(16, 8, 0)) {
                val d = kotlin.math.abs(((o shr s) and 0xFF) - ((ps[i] shr s) and 0xFF))
                worst = maxOf(worst, d); if (d > 1) over++
            }
        }
        val share = over.toDouble() / (input.size * 3)
        println("Verlaufsumsetzung $job: höchstens $worst, ${"%.3f".format(share * 100)} % > 1")
        return worst to share
    }

    @Test
    fun classicLinearPerceptualMatchPhotoshop() {
        val jobs = listOf(
            "bw_classic50" to GradientMapAdj(bw, method = GradientMethod.CLASSIC, smoothness = 2048),
            "rb_classic100" to GradientMapAdj(rb, method = GradientMethod.CLASSIC),
            "tri_classic100" to GradientMapAdj(tri, method = GradientMethod.CLASSIC),
            "m3d_classic100" to GradientMapAdj(m3d, method = GradientMethod.CLASSIC),
            "m4_classic50" to GradientMapAdj(m4, method = GradientMethod.CLASSIC, smoothness = 2048),
            "m3mid_classic100" to GradientMapAdj(m3mid, method = GradientMethod.CLASSIC),
            "off_classic100" to GradientMapAdj(off, method = GradientMethod.CLASSIC),
            "bw_linear" to GradientMapAdj(bw, method = GradientMethod.LINEAR),
            "m3a_linear0" to GradientMapAdj(m3a, method = GradientMethod.LINEAR, smoothness = 0),
            "bw_perceptual" to GradientMapAdj(bw, method = GradientMethod.PERCEPTUAL),
            "m3a_perceptual100" to GradientMapAdj(m3a, method = GradientMethod.PERCEPTUAL),
            "m3d_perceptual0" to GradientMapAdj(m3d, method = GradientMethod.PERCEPTUAL, smoothness = 0),
            "tri_stripes" to GradientMapAdj(tri, method = GradientMethod.STRIPES),
            // kräftige Farben: Begrenzung je Abschnitt
            "m4_perceptual100" to GradientMapAdj(m4, method = GradientMethod.PERCEPTUAL),
            "m3c_perceptual100" to GradientMapAdj(m3c, method = GradientMethod.PERCEPTUAL),
            "ovs_classic100" to GradientMapAdj(ovs, method = GradientMethod.CLASSIC),
            "ovs_perceptual100" to GradientMapAdj(ovs, method = GradientMethod.PERCEPTUAL),
        )
        val bad = jobs.mapNotNull { (job, a) -> compare(job, a).first.takeIf { it > 1 }?.let { "$job: $it" } }
        assertTrue(bad.toString(), bad.isEmpty())
    }

    @Test
    fun smoothMatchesPhotoshopForTwoStops() {
        for ((job, a) in listOf(
            "bw_smooth" to GradientMapAdj(bw), "rb_smooth" to GradientMapAdj(rb),
            "rb_smooth_rev" to GradientMapAdj(rb, reverse = true),
        )) {
            val (worst, share) = compare(job, a)
            assertTrue("$job höchstens $worst", worst <= 3)
            assertTrue("$job Anteil $share", share < 0.02)
        }
    }

    /** Zwei Unterbrechungen an derselben Stelle (Photoshop-Datei aus dem Korpus): Schwarz bekommt die spätere. */
    @Test
    fun duplicateStopLaterWins() {
        val a = GradientMapAdj(stops(intArrayOf(0, 50, 0xDF, 0xDC, 0), intArrayOf(0, 50, 255, 255, 255), intArrayOf(4082, 50, 0, 0x7D, 0x21)), method = GradientMethod.CLASSIC)
        assertEquals(0xFFFFFF, a.compile().map(0x000000))
        assertEquals(0x007D21, a.compile().map(0xFFFFFF))
    }

    @Test
    fun readsPhotoshopFilesAndRoundTrips() {
        val tri = PsdReader.read(javaClass.getResourceAsStream("/adjust/gradientmap/gm_tri_classic100.psd")!!.readBytes())
        val a = (tri.allLayers().first { it is AdjustmentLayer } as AdjustmentLayer).adjustment as GradientMapAdj
        assertEquals(GradientMethod.CLASSIC, a.method); assertEquals(4096, a.smoothness); assertEquals(false, a.reverse)
        assertEquals(listOf(0 to 0x000000, 1229 to 0xFF8000, 4096 to 0xFFFFFF), a.stops.map { it.location to it.color })
        assertEquals(25, a.stops[1].midpoint)
        val rev = PsdReader.read(javaClass.getResourceAsStream("/adjust/gradientmap/gm_rb_smooth_rev.psd")!!.readBytes())
        val b = (rev.allLayers().first { it is AdjustmentLayer } as AdjustmentLayer).adjustment as GradientMapAdj
        assertEquals(GradientMethod.SMOOTH, b.method); assertEquals(true, b.reverse)
        // Speichern und wieder lesen: alles bleibt
        val d = Document(8, 8); d.root.add(PixelLayer("Hintergrund", TileGrid(8, 8)))
        d.root.add(AdjustmentLayer("Verlaufsumsetzung", a.copy(method = GradientMethod.PERCEPTUAL, smoothness = 1000, dither = true)))
        val back = (PsdReader.read(PsdWriter.write(d)).allLayers().first { it is AdjustmentLayer } as AdjustmentLayer).adjustment
        assertEquals(a.copy(method = GradientMethod.PERCEPTUAL, smoothness = 1000, dither = true), back)
    }

    /** PG_GM_OUT=dir: gmin.png mit unserer Verlaufsumsetzung als PSD schreiben (je Methode), für die Gegenprobe in Photoshop. */
    @Test
    fun writeFixturesForPhotoshop() {
        val dir = System.getenv("PG_GM_OUT") ?: return
        val img = javax.imageio.ImageIO.read(javaClass.getResourceAsStream("/adjust/gradientmap/gmin.png")!!)
        val px = img.getRGB(0, 0, img.width, img.height, null, 0, img.width)
        for ((n, a) in listOf(
            "pg_perc" to GradientMapAdj(m4, method = GradientMethod.PERCEPTUAL, smoothness = 3000, name = "Test Perzeptiv"),
            "pg_lin_rev" to GradientMapAdj(m3mid, method = GradientMethod.LINEAR, smoothness = 1000, reverse = true),
            "pg_smooth" to GradientMapAdj(rb),
            "pg_stripes" to GradientMapAdj(tri, method = GradientMethod.STRIPES),
        )) {
            val d = Document(img.width, img.height)
            val g = TileGrid(img.width, img.height); g.writeRect(de.photographics.core.image.IntRect(0, 0, img.width, img.height), px)
            d.root.add(PixelLayer("Hintergrund", g))
            d.root.add(AdjustmentLayer("Verlaufsumsetzung", a))
            java.io.File(dir, "$n.psd").writeBytes(PsdWriter.write(d))
            val out = de.photographics.core.render.Compositor.renderArgb(d, de.photographics.core.image.IntRect(0, 0, img.width, img.height))
            val bi = java.awt.image.BufferedImage(img.width, img.height, java.awt.image.BufferedImage.TYPE_INT_RGB); bi.setRGB(0, 0, img.width, img.height, out, 0, img.width)
            javax.imageio.ImageIO.write(bi, "png", java.io.File(dir, "$n.png"))
        }
    }
}
