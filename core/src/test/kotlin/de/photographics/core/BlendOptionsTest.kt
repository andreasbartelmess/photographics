package de.photographics.core

import de.photographics.core.image.IntRect
import de.photographics.core.psd.PsdReader
import de.photographics.core.psd.PsdWriter
import de.photographics.core.render.Compositor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * Fülloptionen gegen Photoshop 2026 (Dateien aus ~/vm-tools/pg/blend/make.jsx): Aussparung flach/tief in
 * Durchreichen-/Normal-Gruppe und oben, „Schnittmaske als Gruppe füllen“ aus, „Interne Effekte als Gruppe“
 * an/aus mit Farbüberlagerung und aussparendem Schlagschatten.
 */
class BlendOptionsTest {
    private val files = listOf("k_pass_shallow_50_60", "k_normal_deep_50_100", "k_root_deep_50_60", "c_off_70", "i_on_50", "i_off_0")

    private fun bytes(n: String) = javaClass.getResourceAsStream("/psd/blendopts/$n.psd")!!.readBytes()

    @Test
    fun rendersLikePhotoshop() {
        for (n in files) {
            val b = bytes(n)
            val doc = PsdReader.read(b)
            val ps = PsdReader.readComposite(java.nio.ByteBuffer.wrap(b)).root.children.first() as de.photographics.core.doc.RasterLayer
            val r = IntRect(0, 0, doc.width, doc.height)
            val ours = Compositor.renderArgb(doc, r)
            val ref = IntArray(r.width * r.height).also { ps.raster.readRect(r, it) }
            var worst = 0
            for (i in ours.indices) for (sh in intArrayOf(16, 8, 0)) worst = maxOf(worst, abs(((ours[i] shr sh) and 0xFF) - ((ref[i] shr sh) and 0xFF)))
            assertTrue("$n: höchstens $worst", worst <= 1)
        }
    }

    @Test
    fun roundTrips() {
        for (n in files) {
            val doc = PsdReader.read(bytes(n))
            val written = PsdWriter.write(doc)
            System.getenv("PG_BLEND_OUT")?.let { java.io.File(it, "pg_$n.psd").writeBytes(written) }
            val back = PsdReader.read(written)
            for ((a, b) in doc.allLayers().zip(back.allLayers())) {
                assertEquals(n, a.knockout, b.knockout); assertEquals(n, a.blendClipped, b.blendClipped); assertEquals(n, a.blendInterior, b.blendInterior)
            }
            val r = IntRect(0, 0, doc.width, doc.height)
            assertTrue(n, Compositor.renderArgb(doc, r).contentEquals(Compositor.renderArgb(back, r)))
        }
        val k = PsdReader.read(bytes("k_root_deep_50_60"))
        assertEquals(2, k.allLayers().first { it.name == "K" }.knockout)
        assertTrue(k.allLayers().any { (it as? de.photographics.core.doc.PixelLayer)?.isBackground == true })
        assertEquals(false, PsdReader.read(bytes("c_off_70")).allLayers().first { it.name == "Basis" }.blendClipped)
        assertEquals(true, PsdReader.read(bytes("i_on_50")).allLayers().first { it.name == "Fx" }.blendInterior)
    }
}
