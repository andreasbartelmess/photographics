package de.photographics.core

import de.photographics.core.doc.PixelLayer
import de.photographics.core.editor.Editor
import de.photographics.core.image.IntRect
import de.photographics.core.psd.PsdReader
import de.photographics.core.psd.PsdWriter
import de.photographics.core.render.Compositor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Vektormasken gewöhnlicher Ebenen gegen Photoshop 2026 (resources/psd/vectormask/vm_ps.psd + .png, erzeugt mit
 * ~/vm-tools/pg/vm/make.jsx): gekrümmte Maske, Viereck, Vektor- + Pixelmaske, deaktivierte Maske.
 */
class VectorMaskTest {
    private fun load() = PsdReader.read(javaClass.getResourceAsStream("/psd/vectormask/vm_ps.psd")!!.readBytes())

    @Test
    fun rendersLikePhotoshop() {
        val doc = load()
        val img = javax.imageio.ImageIO.read(javaClass.getResourceAsStream("/psd/vectormask/vm_ps.png")!!)
        val ps = img.getRGB(0, 0, img.width, img.height, null, 0, img.width)
        val ours = Compositor.renderArgb(doc, IntRect(0, 0, doc.width, doc.height))
        var sum = 0L; var worst = 0
        for (i in ps.indices) for (s in intArrayOf(16, 8, 0)) {
            val d = kotlin.math.abs(((ours[i] shr s) and 0xFF) - ((ps[i] shr s) and 0xFF)); sum += d; worst = maxOf(worst, d)
        }
        val mean = sum.toDouble() / (ps.size * 3)
        println("Vektormasken: mittel %.3f, höchstens %d".format(mean, worst))
        // Rest: Kanten gekrümmter Pfade (Photoshop flacht Kurven anders ab)
        assertTrue("mittel $mean", mean < 0.05)
        assertTrue("höchstens $worst", worst <= 16)
        // Photoshops gerasterte Fassung der Vektormaske (Maskenflag Bit 3) wird nicht als Pixelmaske gelesen
        val layers = doc.allLayers().associateBy { it.name }
        assertEquals(null, layers["Viereck"]!!.mask)
        assertNotNull(layers["Dreieck"]!!.mask)
        assertEquals(false, layers["Aus"]!!.vectorMask!!.enabled)
    }

    @Test
    fun roundTripsAndFollowsEdits() {
        val doc = load()
        val back = PsdReader.read(PsdWriter.write(doc))
        for (l in doc.allLayers()) {
            val a = l.vectorMask; val b = back.allLayers().first { it.name == l.name }.vectorMask
            assertEquals(l.name, a == null, b == null)
            if (a != null && b != null) {
                assertEquals(a.enabled, b.enabled); assertEquals(a.invert, b.invert); assertEquals(a.linked, b.linked)
                assertEquals(a.path.subpaths.flatMap { it.anchors }.map { Math.round(it.x * 100) to Math.round(it.y * 100) },
                    b.path.subpaths.flatMap { it.anchors }.map { Math.round(it.x * 100) to Math.round(it.y * 100) })
            }
        }
        // Verschieben (verbunden) und Arbeitsfläche erweitern nehmen den Pfad mit, Rückgängig stellt ihn wieder her
        val ed = Editor(doc)
        val l = doc.allLayers().first { it.name == "Viereck" } as PixelLayer
        val x0 = l.vectorMask!!.path.subpaths[0].anchors[0].x
        ed.commitMove(l, 10, 5)
        assertEquals(x0 + 10, l.vectorMask!!.path.subpaths[0].anchors[0].x, 1e-9)
        ed.undo()
        assertEquals(x0, l.vectorMask!!.path.subpaths[0].anchors[0].x, 1e-9)
        ed.resizeCanvas(doc.width + 40, doc.height, 1f, 0f)
        assertEquals(x0 + 40, l.vectorMask!!.path.subpaths[0].anchors[0].x, 1e-9)
        ed.resizeImage(doc.width / 2, doc.height / 2)
        assertEquals((x0 + 40) / 2, l.vectorMask!!.path.subpaths[0].anchors[0].x, 1e-6)
        // Dokumentweite Schritte (Drehen) rückgängig: Vektormaske bleibt erhalten
        ed.rotate(true)
        ed.undo()
        assertEquals((x0 + 40) / 2, l.vectorMask!!.path.subpaths[0].anchors[0].x, 1e-6)
        ed.undo()
        assertEquals(x0 + 40, l.vectorMask!!.path.subpaths[0].anchors[0].x, 1e-9)
    }
}
