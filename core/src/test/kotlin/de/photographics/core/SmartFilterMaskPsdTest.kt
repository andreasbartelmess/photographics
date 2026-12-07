package de.photographics.core

import de.photographics.core.doc.Document
import de.photographics.core.doc.LayerMask
import de.photographics.core.doc.PixelLayer
import de.photographics.core.doc.SmartFilter
import de.photographics.core.doc.SmartLayer
import de.photographics.core.editor.Editor
import de.photographics.core.image.IntRect
import de.photographics.core.image.TileGrid
import de.photographics.core.psd.PsdReader
import de.photographics.core.psd.PsdWriter
import de.photographics.core.render.Compositor
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Photoshop speichert die Ebenenpixel eines Smartobjekts gefiltert, aber OHNE Filtermaske
 * (vm-tools/fm/fm-ref.psd aus Photoshop 2026). Eine weiche Maske darf beim Speichern und
 * Wiederöffnen nicht doppelt wirken.
 */
class SmartFilterMaskPsdTest {
    @Test fun softFilterMaskSurvivesRoundTrip() {
        val doc = Document(200, 120); val ed = Editor(doc)
        val g = TileGrid(200, 120).also { it.writeRect(IntRect(40, 30, 160, 90), IntArray(120 * 60) { 0xFFDC281E.toInt() }) }
        val a = PixelLayer("Inhalt", g); doc.root.add(a)
        val s = ed.convertToSmartObject(listOf(a))!!
        ed.addSmartFilter(s, SmartFilter.of("gaussian-blur", floatArrayOf(8f)))
        // weiche Filtermaske: links 0 %, Mitte 50 %, rechts 100 %
        val m = TileGrid(200, 120, 255).also { mg ->
            mg.writeRect(IntRect(0, 0, 70, 120), IntArray(70 * 120) { 0 })
            mg.writeRect(IntRect(70, 0, 130, 120), IntArray(60 * 120) { 128 })
        }
        s.smartFilters = s.smartFilters.copy(mask = LayerMask(m, enabled = true))
        s.invalidate()
        val before = Compositor.renderGrid(doc, doc.bounds)
        val back = PsdReader.read(PsdWriter.write(doc))
        val sl = back.root.children.single { it is SmartLayer } as SmartLayer
        assertTrue("Filtermaske nicht gelesen", sl.hasActiveFilterMask)
        val after = Compositor.renderGrid(back, back.bounds)
        var worst = 0
        for (y in 0 until 120) for (x in 0 until 200) {
            val p = before[x, y]; val q = after[x, y]
            for (sh in intArrayOf(24, 16, 8, 0)) worst = maxOf(worst, kotlin.math.abs(((p shr sh) and 255) - ((q shr sh) and 255)))
        }
        assertTrue("Abweichung nach Speichern/Öffnen: $worst", worst <= 2)
    }
}
