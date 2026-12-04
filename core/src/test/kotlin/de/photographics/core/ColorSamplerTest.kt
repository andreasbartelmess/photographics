package de.photographics.core

import de.photographics.core.color.ReadoutMode
import de.photographics.core.doc.ColorSampler
import de.photographics.core.doc.Document
import de.photographics.core.editor.Editor
import de.photographics.core.psd.PsdReader
import de.photographics.core.psd.PsdWriter
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

/** Farbaufnahmepunkte (Ressource 1073) und Info-Werte; Vergleich mit Photoshop: ~/vm-tools/pg/samplers.jsx. */
class ColorSamplerTest {
    /** PG_SAMPLERS_PSD=samplers_ps.psd: unsere Werte gegen Photoshops Gesamtbild an den Punkten ausgeben. */
    @Test
    fun photoshopFixture() {
        val f = System.getenv("PG_SAMPLERS_PSD") ?: return
        val bytes = File(f).readBytes()
        val doc = PsdReader.read(bytes)
        val flat = PsdReader.readComposite(java.nio.ByteBuffer.wrap(bytes))
        val ed = Editor(doc)
        for ((i, c) in doc.colorSamplers.withIndex()) {
            val x = c.x.toInt(); val y = c.y.toInt()
            val ours = ed.sampleInput(null, x, y) and 0xFFFFFF
            val ps = de.photographics.core.render.Compositor.sample(flat, x, y) and 0xFFFFFF
            println("S${i + 1} (${c.x}, ${c.y}) unser ${hex(ours)} PS-Gesamtbild ${hex(ps)} " +
                ReadoutMode.HSB.format(ours, doc.colorProfile).joinToString(" ") { "${it.first}=${it.second}" } + " " +
                ReadoutMode.LAB.format(ours, doc.colorProfile).joinToString(" ") { "${it.first}=${it.second}" } +
                " | PS-Bild " + ReadoutMode.LAB.format(ps, doc.colorProfile).joinToString(" ") { "${it.first}=${it.second}" })
        }
    }

    private fun hex(c: Int) = "${(c shr 16) and 0xFF},${(c shr 8) and 0xFF},${c and 0xFF}"

    @Test
    fun roundTripKeepsFractionalPositions() {
        val doc = Document(400, 300)
        doc.colorSamplers = listOf(ColorSampler(10.0, 20.0), ColorSampler(333.5, 222.25), ColorSampler(399.0, 299.0))
        val back = PsdReader.read(PsdWriter.write(doc))
        assertEquals(doc.colorSamplers, back.colorSamplers)
    }

    @Test
    fun samplersFollowCropAndAreUndoable() {
        val doc = Document(400, 300)
        val ed = Editor(doc)
        ed.setColorSamplers("x", listOf(ColorSampler(10.0, 20.0), ColorSampler(300.0, 200.0)))
        ed.undo(); assertEquals(emptyList<ColorSampler>(), doc.colorSamplers)
        ed.redo(); assertEquals(2, doc.colorSamplers.size)
        ed.crop(de.photographics.core.image.IntRect(100, 100, 400, 300))
        assertEquals(listOf(ColorSampler(200.0, 100.0)), doc.colorSamplers)
        ed.undo(); assertEquals(2, doc.colorSamplers.size)
    }

    /**
     * Photoshop 2026 (sRGB): HSB wie im Info-Bedienfeld; Lab aus SolidColor.lab im Skript. Das Skript
     * rechnet aus Photoshops 16-Bit-Lab mit Versatz um (a, b = wahr·255/256 − 0,5; Weiß ergibt −0,5),
     * daher hier zurückgerechnet und auf 0,06 genau verglichen.
     */
    @Test
    fun readoutsMatchPhotoshop() {
        val cases = listOf(
            0x35457A to ("226,57,48" to doubleArrayOf(30.00, 6.00, -33.14)),
            0x91A3BC to ("215,23,74" to doubleArrayOf(66.22, -2.87, -15.62)),
            0xE0EEED to ("176,6,93" to doubleArrayOf(93.02, -5.42, -1.70)),
            0x0B1E57 to ("225,87,34" to doubleArrayOf(13.13, 11.51, -37.75)),
            0xFFFFFF to ("0,0,100" to doubleArrayOf(100.0, -0.50, -0.50)),
            0x4E6390 to ("221,46,56" to doubleArrayOf(41.74, 1.07, -28.06)),
        )
        for ((rgb, exp) in cases) {
            val hsb = ReadoutMode.HSB.format(rgb, null).joinToString(",") { it.second.trimEnd('°', '%', ' ') }
            assertEquals("HSB ${Integer.toHexString(rgb)}", exp.first, hsb)
            val lab = ReadoutMode.lab(rgb, null)
            val ps = exp.second
            val want = doubleArrayOf(ps[0], (ps[1] + 0.5) * 256 / 255, (ps[2] + 0.5) * 256 / 255)
            for (k in 0..2) assertEquals("Lab ${Integer.toHexString(rgb)}[$k]", want[k], lab[k], 0.06)
        }
    }

    /** PG_LAYERS_PSD=datei.psd: Gesamtbild an festen Punkten, alle/keine/je eine Ebene über dem Hintergrund (wie layers.jsx). */
    @Test
    fun perLayerFixture() {
        val f = System.getenv("PG_LAYERS_PSD") ?: return
        val doc = PsdReader.read(File(f).readBytes())
        val pts = listOf(200 to 150, 600 to 400, 900 to 700, 0 to 0, 333 to 222, 100 to 700, 1100 to 100)
        val top = doc.root.children.reversed()   // wie Photoshop: oben zuerst
        fun rd(tag: String) = println("$tag " + pts.joinToString(" ") { (x, y) -> hex(de.photographics.core.render.Compositor.sample(doc, x, y)) })
        rd("ALL")
        for (l in top.dropLast(1)) l.visible = false
        rd("BG")
        for ((i, l) in top.dropLast(1).withIndex()) { l.visible = true; rd("ONLY$i ${(l as? de.photographics.core.doc.AdjustmentLayer)?.adjustment}"); l.visible = false }
    }

    /** PG_LUT_DIR=dir mit lutN.rgb (Photoshop: Graurampe durch Ebene N von PG_LAYERS_PSD): Tabellen vergleichen. */
    @Test
    fun lutFixture() {
        val dir = System.getenv("PG_LUT_DIR") ?: return
        val doc = PsdReader.read(File(System.getenv("PG_LAYERS_PSD")).readBytes())
        val top = doc.root.children.reversed()
        for ((i, l) in top.dropLast(1).withIndex()) {
            val a = (l as? de.photographics.core.doc.AdjustmentLayer)?.adjustment ?: continue
            val f = File(dir, "lut$i.rgb"); if (!f.exists()) continue
            val ps = f.readBytes()
            val map = a.compile()
            val diffs = (0..255).mapNotNull { v ->
                val o = map.map(v * 0x010101) and 0xFF; val p = ps[v * 3].toInt() and 0xFF
                if (o != p) "$v:$o/$p" else null
            }
            println("LUT$i ${a::class.simpleName} abweichend ${diffs.size}: ${diffs.take(40).joinToString(" ")}")
        }
    }
}
