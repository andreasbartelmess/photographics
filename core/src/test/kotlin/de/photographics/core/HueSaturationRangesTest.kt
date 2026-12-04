package de.photographics.core

import de.photographics.core.adjust.HueRange
import de.photographics.core.adjust.HueSaturationAdj
import de.photographics.core.doc.AdjustmentLayer
import de.photographics.core.doc.Document
import de.photographics.core.psd.PsdReader
import de.photographics.core.psd.PsdWriter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import javax.imageio.ImageIO
import kotlin.math.abs

/**
 * Farbton/Sättigung mit Farbbereichen gegen Photoshop 2026: Testbild (alle Farbtöne × Sättigung ×
 * Helligkeit + Graukeil) und Photoshops Ergebnisse je Einstellung (adjust/hs/jobs.tsv,
 * vermessen mit ~/vm-tools/parity/hs/hs.py).
 */
class HueSaturationRangesTest {
    private fun png(name: String) = ImageIO.read(javaClass.getResourceAsStream("/adjust/hs/$name.png")!!)

    private fun parse(line: String): Pair<String, HueSaturationAdj> {
        val parts = line.split('\t')
        val (h, s, l) = parts[1].split(',').map { it.trim().toInt() }
        var ranges = HueRange.DEFAULTS
        if (parts.size > 2 && parts[2].isNotBlank()) for (r in parts[2].split(';')) {
            val (idx, bounds, vals) = r.split(':')
            val b = bounds.split(',').map { it.toInt() }; val v = vals.split(',').map { it.toInt() }
            ranges = ranges.toMutableList().also { it[idx.toInt() - 1] = HueRange(b[0], b[1], b[2], b[3], v[0], v[1], v[2]) }
        }
        return parts[0] to HueSaturationAdj(h, s, l, false, ranges)
    }

    @Test fun matchesPhotoshop() {
        val probe = png("probe")
        val jobs = javaClass.getResourceAsStream("/adjust/hs/jobs.tsv")!!.bufferedReader().readLines().filter { it.isNotBlank() }.map(::parse)
        val report = StringBuilder()
        for ((name, adj) in jobs) {
            val ps = png(name); val map = adj.compile()
            var sum = 0L; var over = 0; var n = 0
            for (y in 0 until probe.height) for (x in 0 until probe.width) {
                val out = map.map(probe.getRGB(x, y) and 0xFFFFFF); val ref = ps.getRGB(x, y)
                var d = 0
                for (sh in intArrayOf(16, 8, 0)) d = maxOf(d, abs(((out shr sh) and 0xFF) - ((ref shr sh) and 0xFF)))
                sum += d; n++; if (d > 2) over++
            }
            val mean = sum.toDouble() / n; val share = over * 100.0 / n
            println("Farbton/Sättigung $name: Mittel %.2f, >2: %.2f %%".format(mean, share))
            // Messstand: Mittel ≤ 1; Pixel über 2 nur an Kippkanten (Bereichsrand bei +100 %, starke
            // Farbtondrehung in schmalen Übergängen mehrerer Bereiche: bis 4,8 %)
            if (mean > 1.0 || share > 6.0) report.append("$name: Mittel %.2f, Anteil >2 %.2f %%\n".format(mean, share))
        }
        assertTrue(report.toString(), report.isEmpty())
    }

    @Test fun grayIsUntouchedByRanges() {
        val a = HueSaturationAdj(ranges = HueRange.DEFAULTS.map { it.copy(hue = 50, saturation = 80, lightness = 60) }).compile()
        for (v in intArrayOf(0, 37, 128, 200, 255)) { val c = (v shl 16) or (v shl 8) or v; assertEquals(c, a.map(c)) }
    }

    @Test fun psdKeepsRanges() {
        val adj = HueSaturationAdj(10, -20, 5, false, HueRange.DEFAULTS.toMutableList().also {
            it[0] = HueRange(300, 330, 20, 50, 25, 40, -15); it[4] = it[4].copy(saturation = -60)
        })
        val doc = Document(64, 48)
        doc.root.add(de.photographics.core.doc.PixelLayer("H", de.photographics.core.image.TileGrid(64, 48, 0xFF808080.toInt())))
        doc.root.add(AdjustmentLayer("FS", adj))
        val back = PsdReader.read(PsdWriter.write(doc)).root.children.filterIsInstance<AdjustmentLayer>().single().adjustment
        assertEquals(adj, back)
    }

    @Test fun eyedroppersFollowPhotoshopRule() {
        // Pipette: 30° voll, je 30° Übergang
        val r = HueRange.around(100f, HueRange.DEFAULTS[2])
        assertEquals(HueRange(55, 85, 115, 145), r)
        // Hinzufügen erweitert die nähere Seite, Übergang bleibt 30°
        assertEquals(HueRange(55, 85, 130, 160), r.extendTo(130f))
        assertEquals(HueRange(40, 70, 115, 145), r.extendTo(70f))
        // Abziehen verkleinert von der näheren Seite
        assertEquals(HueRange(55, 85, 105, 135), r.shrinkFrom(105f))
        // über 0° hinweg
        assertEquals(HueRange(305, 335, 5, 35), HueRange.around(350f, HueRange.DEFAULTS[0]))
    }

    /**
     * Prüfdatei für Photoshop: PG_HS_PSD=ordner → hs_roundtrip.psd (Testbild + Farbton/Sättigung mit
     * mehreren Bereichen, eigener Bereich über 0°) und unser Ergebnis hs_roundtrip_ours.png.
     */
    @Test fun writePhotoshopFixture() {
        val dir = System.getenv("PG_HS_PSD")?.takeIf { it.isNotBlank() }?.let { java.io.File(it) } ?: return
        val probe = png("probe")
        val w = probe.width; val h = probe.height
        val px = IntArray(w * h) { i -> probe.getRGB(i % w, i / w) or (0xFF shl 24) }
        val doc = Document(w, h)
        doc.root.add(de.photographics.core.doc.PixelLayer("Testbild", de.photographics.core.image.TileGrid.fromPixels(w, h, px)))
        val ranges = HueRange.DEFAULTS.toMutableList().also {
            it[0] = HueRange(340, 350, 10, 30, -40, 50, 20)
            it[2] = it[2].copy(hue = 70, saturation = -30)
            it[4] = it[4].copy(saturation = 60, lightness = -25)
            it[5] = HueRange(250, 290, 300, 330, 20, -80, 30)
        }
        doc.root.add(AdjustmentLayer("Farbton/Sättigung", HueSaturationAdj(10, 15, -5, false, ranges)))
        dir.mkdirs()
        java.io.File(dir, "hs_roundtrip.psd").writeBytes(PsdWriter.write(doc))
        val out = de.photographics.core.render.Compositor.renderArgb(doc, de.photographics.core.image.IntRect(0, 0, w, h))
        val img = java.awt.image.BufferedImage(w, h, java.awt.image.BufferedImage.TYPE_INT_RGB)
        img.setRGB(0, 0, w, h, out, 0, w)
        ImageIO.write(img, "png", java.io.File(dir, "hs_roundtrip_ours.png"))
    }
}
