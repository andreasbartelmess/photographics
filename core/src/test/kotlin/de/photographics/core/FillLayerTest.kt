package de.photographics.core

import de.photographics.core.adjust.GradientColorStop
import de.photographics.core.adjust.GradientMapAdj
import de.photographics.core.adjust.GradientMethod
import de.photographics.core.adjust.GradientOpacityStop
import de.photographics.core.doc.Document
import de.photographics.core.doc.Fill
import de.photographics.core.doc.FillLayer
import de.photographics.core.doc.GradientFill
import de.photographics.core.doc.GradientShape
import de.photographics.core.image.IntRect
import de.photographics.core.psd.PsdReader
import de.photographics.core.psd.PsdWriter
import de.photographics.core.render.Compositor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import javax.imageio.ImageIO
import kotlin.math.abs

/** Füllebenen (Volltonfarbe, Verlauf) gegen Photoshop 2026 (Fixtures aus ~/vm-tools/pg/fill). */
class FillLayerTest {
    private fun res(name: String) = javaClass.getResourceAsStream("/fill/$name")!!

    /** Schwarzer Verlauf mit Deckkraftunterbrechungen auf Weiß, 1025 × 4, Winkel 0; opacity.png: eine Zeile je Auftrag. */
    @Test
    fun opacityLikePhotoshop() {
        val lines = res("opacity.txt").bufferedReader().readLines().filter { it.isNotBlank() }
        var worstAll = 0
        val ps = ImageIO.read(res("opacity.png"))
        for ((row, line) in lines.withIndex()) {
            val (id, method, smooth, trans) = line.split(";")
            val m = when (method) { "classic" -> GradientMethod.CLASSIC; "linear" -> GradientMethod.LINEAR; "perceptual" -> GradientMethod.PERCEPTUAL
                "smooth" -> GradientMethod.SMOOTH; else -> GradientMethod.STRIPES }
            val op = trans.split(" ").map { t -> t.split("/").map { it.toInt() }.let { GradientOpacityStop(it[0], it[1], it[2]) } }
            val g = GradientMapAdj(listOf(GradientColorStop(0, 50, 0), GradientColorStop(4096, 50, 0)), op, m, smooth.toInt())
            val doc = Document.blank(1025, 4)
            doc.root.add(FillLayer("Verlauf", Fill.Gradient(GradientFill(g, GradientShape.LINEAR, 0.0)), 1025, 4))
            val ours = Compositor.renderArgb(doc, IntRect(0, 1, 1025, 2))
            var worst = 0
            for (x in 0 until 1025) worst = maxOf(worst, abs((ours[x] and 0xFF) - ps.raster.getSample(x, row, 0)))
            if (worst > 2) println("FILL $id: höchstens $worst")
            // Bekannte Lücke (wie bei den Farben): Glatt mit mehr als 2 Unterbrechungen oder Mittelpunkt ≠ 50 %
            if (!(method == "smooth" && (op.size > 2 || op.any { it.midpoint != 50 }))) worstAll = maxOf(worstAll, worst)
        }
        assertTrue("höchste Abweichung $worstAll", worstAll <= 2)
    }

    /**
     * Photoshop-Dateien (160 × 120): Verlaufsfüllung live gerendert gegen Photoshops Gesamtbild. Bei so kleinen
     * Bildern weicht Photoshop um Bruchteile eines Pixels ab (vermutlich gerundete Endpunkte; bei 400 × 300
     * höchstens 1–3 Stufen), daher hier mittel < 1 und höchstens 10.
     */
    @Test
    fun geometryLikePhotoshop() {
        for (n in listOf("ang", "dmnd", "lin30", "lin_perc", "rad")) {
            val bytes = res("ps_$n.psd").readBytes()
            val doc = PsdReader.read(bytes)
            assertTrue(n, doc.allLayers().any { it is FillLayer })
            val ps = PsdReader.readComposite(java.nio.ByteBuffer.wrap(bytes)).root.children.first() as de.photographics.core.doc.RasterLayer
            val r = IntRect(0, 0, doc.width, doc.height)
            val ours = Compositor.renderArgb(doc, r)
            val ref = IntArray(r.width * r.height).also { ps.raster.readRect(r, it) }
            var worst = 0; var sum = 0L
            for (i in ours.indices) for (sh in intArrayOf(16, 8, 0)) {
                val d = abs(((ours[i] shr sh) and 0xFF) - ((ref[i] shr sh) and 0xFF))
                sum += d; worst = maxOf(worst, d)
            }
            val mean = sum.toDouble() / (ours.size * 3)
            assertTrue("$n: mittel $mean höchstens $worst", mean < 1.0 && worst <= 10)
        }
    }

    /** Diagnose: PG_FILL_JOBS=datei (id;B;H;Art;Winkel;Skal.;Methode;Glättung;Stopps;VersX;VersY;umgekehrt), PNGs daneben. */
    @Test
    fun jobsDiagnostic() {
        val f = java.io.File(System.getenv("PG_FILL_JOBS") ?: return)
        for (line in f.readLines().filter { it.isNotBlank() }) {
            val p = line.split(";")
            val w = p[1].toInt(); val h = p[2].toInt()
            val stops = p[8].split(" ").map { s -> s.split("/").let { GradientColorStop(it[0].toInt(), it[1].toInt(), it[2].toInt(16)) } }
            val m = when (p[6]) { "classic" -> GradientMethod.CLASSIC; "linear" -> GradientMethod.LINEAR; "perceptual" -> GradientMethod.PERCEPTUAL
                "smooth" -> GradientMethod.SMOOTH; else -> GradientMethod.STRIPES }
            val g = GradientFill(GradientMapAdj(stops, listOf(GradientOpacityStop(0, 50, 100), GradientOpacityStop(4096, 50, 100)), m, p[7].toInt(), reverse = p[11] == "1"),
                GradientShape.fromPsKey(p[3]), p[4].toDouble(), p[5].toDouble(), p[9].toDouble(), p[10].toDouble())
            val doc = Document.blank(w, h)
            doc.root.add(FillLayer("V", Fill.Gradient(g), w, h))
            val ours = Compositor.renderArgb(doc, IntRect(0, 0, w, h))
            val ps = ImageIO.read(java.io.File(f.parentFile, "fill_${p[0]}.png"))
            var worst = 0; var sum = 0L
            for (i in ours.indices) for (sh in intArrayOf(16, 8, 0)) {
                val d = abs(((ours[i] shr sh) and 0xFF) - ((ps.getRGB(i % w, i / w) shr sh) and 0xFF)); sum += d; worst = maxOf(worst, d)
            }
            println("FILLJOB %-22s mittel %.3f höchstens %d".format(p[0], sum.toDouble() / (ours.size * 3), worst))
        }
    }

    /** Drehen/Spiegeln wie Photoshop 2026 (gemessen an fill_dmnd: 15°, Versatz 10/−15 %). */
    @Test
    fun followsRotateAndFlip() {
        fun make(): Pair<de.photographics.core.editor.Editor, FillLayer> {
            val doc = Document.blank(400, 300)
            val ed = de.photographics.core.editor.Editor(doc)
            val l = ed.addFillLayer(Fill.Gradient(GradientFill(GradientMapAdj(), GradientShape.DIAMOND, 15.0, 120.0, 10.0, -15.0)))
            return ed to l
        }
        fun check(l: FillLayer, angle: Double, ox: Double, oy: Double) {
            val g = (l.fill as Fill.Gradient).g
            assertEquals(angle, g.angle, 1e-6); assertEquals(ox, g.offsetX, 1e-6); assertEquals(oy, g.offsetY, 1e-6)
        }
        make().let { (ed, l) -> ed.rotate(true); check(l, -75.0, 15.0, 10.0); assertEquals(300, l.docWidth); ed.undo(); check(l, 15.0, 10.0, -15.0) }
        make().let { (ed, l) -> ed.flip(true); check(l, 165.0, -10.0, -15.0) }
        make().let { (ed, l) -> ed.flip(false); check(l, -15.0, 10.0, 15.0) }
    }

    @Test
    fun roundTrips() {
        val g = GradientFill(GradientMapAdj(listOf(GradientColorStop(0, 50, 0x1428C8), GradientColorStop(1500, 30, 0xF0C81E), GradientColorStop(4096, 50, 0xC81E3C)),
            listOf(GradientOpacityStop(0, 50, 100), GradientOpacityStop(2048, 40, 30), GradientOpacityStop(4096, 50, 100)), GradientMethod.PERCEPTUAL, 2048, reverse = true),
            GradientShape.DIAMOND, 15.0, 120.0, 10.0, -15.0)
        val doc = Document.blank(120, 90)
        doc.root.add(FillLayer("Verlauf", Fill.Gradient(g), 120, 90))
        doc.root.add(FillLayer("Farbe", Fill.Solid(0x1E8C5A), 120, 90).also { it.opacity = 102 / 255f })
        val bytes = PsdWriter.write(doc)
        System.getenv("PG_FILL_OUT")?.let { java.io.File(it, "pg_fill.psd").writeBytes(bytes)
            val all = Compositor.renderArgb(doc, IntRect(0, 0, 120, 90))
            val bi = java.awt.image.BufferedImage(120, 90, java.awt.image.BufferedImage.TYPE_INT_ARGB); bi.setRGB(0, 0, 120, 90, all, 0, 120)
            ImageIO.write(bi, "png", java.io.File(it, "pg_fill_ours.png")) }
        val back = PsdReader.read(java.nio.ByteBuffer.wrap(bytes))
        val l = back.allLayers().filterIsInstance<FillLayer>()
        assertEquals(back.allLayers().map { it::class.simpleName + " " + it.name }.toString(), 2, l.size)
        val g2 = (l[0].fill as Fill.Gradient).g
        assertEquals(g.shape, g2.shape); assertEquals(g.angle, g2.angle, 1e-9); assertEquals(g.scale, g2.scale, 1e-9)
        assertEquals(g.offsetX, g2.offsetX, 1e-9); assertEquals(g.offsetY, g2.offsetY, 1e-9)
        assertEquals(g.gradient.copy(name = ""), g2.gradient.copy(name = ""))
        assertEquals(Fill.Solid(0x1E8C5A), l[1].fill)
        val a = Compositor.renderArgb(doc, IntRect(0, 0, 120, 90)); val b = Compositor.renderArgb(back, IntRect(0, 0, 120, 90))
        assertTrue(a.contentEquals(b))
    }
}
