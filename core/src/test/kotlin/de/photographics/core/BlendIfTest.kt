package de.photographics.core

import de.photographics.core.doc.BlendRanges
import de.photographics.core.psd.PsdReader
import de.photographics.core.psd.PsdWriter
import de.photographics.core.render.Compositor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * „Mischen, wenn“ gegen Photoshop 2026 (resources/psd/blendif: Rampen Grau/Rot/Grün/Blau, darüber
 * eine Ebene mit Bereichen; .rgb = Photoshops Gesamtbild). Erzeugt mit ~/vm-tools/pg/blendif.jsx.
 */
class BlendIfTest {
    private val names = listOf("u_gray_split", "u_gray_thr", "u_red", "u_gray_hi", "s_gray_split", "s_gray_thr", "both")
    private fun bytes(n: String) = javaClass.getResourceAsStream("/psd/blendif/$n")!!.readBytes()

    @Test
    fun matchesPhotoshop() {
        var over1 = 0; var total = 0; var worst = 0
        for (n in names) {
            val doc = PsdReader.read(bytes("$n.psd"))
            assertTrue("$n: Bereiche gelesen", doc.allLayers().any { it.blendRanges != null })
            val ours = Compositor.renderArgb(doc, de.photographics.core.image.IntRect(0, 0, 256, 64))
            val ps = bytes("$n.rgb")
            var f = 0; var ex = ""
            for (i in 0 until 256 * 64) for (c in 0..2) {
                val o = (ours[i] shr (16 - 8 * c)) and 0xFF; val p = ps[i * 3 + c].toInt() and 0xFF
                val d = kotlin.math.abs(o - p); total++; if (d > 1) { over1++; f++; if (ex.length < 200) ex += " (${i % 256},${i / 256},$c: $o/$p)" }; worst = maxOf(worst, d)
            }
            println("  $n: $f$ex")
        }
        println("Mischen, wenn: $over1 von $total Werten > 1 daneben, höchstens $worst")
        assertEquals("über 1", 0, over1)
        assertTrue("höchstens $worst", worst <= 1)
    }

    @Test
    fun rangesSurviveSaving() {
        for (n in names) {
            val doc = PsdReader.read(bytes("$n.psd"))
            val back = PsdReader.read(PsdWriter.write(doc))
            assertEquals(n, doc.allLayers().map { it.blendRanges }, back.allLayers().map { it.blendRanges })
        }
    }

    @Test
    fun grayAndRamps() {
        assertEquals(128, BlendRanges.gray(0x00D900))   // reines Grün 217 erreicht in Photoshop gerade 128
        assertEquals(127, BlendRanges.gray(0x00D800))
        assertEquals(1f, BlendRanges.ramp(100, intArrayOf(50, 100, 150, 200)))
        assertEquals(1f / 51, BlendRanges.ramp(50, intArrayOf(50, 100, 150, 200)), 1e-6f)
        assertEquals(0f, BlendRanges.ramp(201, intArrayOf(50, 100, 150, 200)))
    }
}
