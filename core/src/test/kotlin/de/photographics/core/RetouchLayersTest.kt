package de.photographics.core

import de.photographics.core.doc.Document
import de.photographics.core.doc.GroupLayer
import de.photographics.core.doc.PixelLayer
import de.photographics.core.editor.Editor
import de.photographics.core.image.TileGrid
import de.photographics.core.render.BlendMode
import de.photographics.core.render.Compositor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.random.Random

class RetouchLayersTest {
    private fun photoLike(w: Int, h: Int): IntArray {
        val rnd = Random(7)
        return IntArray(w * h) { i ->
            val x = i % w; val y = i / w
            // Verlauf + Struktur + Rauschen, damit beide Frequenzbereiche Inhalt haben
            fun ch(base: Int) = (base + x * 90 / w + y * 60 / h + (if ((x / 3 + y / 5) % 2 == 0) 18 else -18) + rnd.nextInt(-12, 13)).coerceIn(0, 255)
            (0xFF shl 24) or (ch(70) shl 16) or (ch(110) shl 8) or ch(40)
        }
    }

    /** Tiefen + Höhen (Lineares Licht) ergeben wieder das Original – bis auf Rundung (wie in Photoshop 8 Bit). */
    @Test
    fun frequencySeparationReconstructsOriginal() {
        val w = 96; val h = 64
        val orig = photoLike(w, h)
        val doc = Document(w, h)
        val base = PixelLayer("Hintergrund", TileGrid.fromPixels(w, h, orig))
        doc.root.add(base); doc.activeLayer = base
        val ed = Editor(doc)
        val g = ed.addFrequencySeparation(4f, fromVisible = true)
        assertNotNull(g)
        g!!
        assertEquals(2, g.children.size)
        assertEquals(BlendMode.LINEAR_LIGHT, g.children[1].blendMode)
        assertTrue(doc.activeLayer === g.children[1])
        // Original ausblenden: nur die beiden Frequenzebenen bilden das Bild
        base.visible = false
        val out = IntArray(w * h).also { Compositor.renderGrid(doc).readRect(doc.bounds, it) }
        var maxErr = 0
        for (i in orig.indices) for (s in intArrayOf(0, 8, 16)) {
            maxErr = maxOf(maxErr, abs(((orig[i] shr s) and 0xFF) - ((out[i] shr s) and 0xFF)))
        }
        assertTrue("größte Abweichung $maxErr", maxErr <= 2)
        // Abwedeln/Nachbelichten aus der Gruppe heraus landet über der Gruppe
        val db = ed.addDodgeBurnLayer()
        assertTrue(doc.root.children.last() === db)
        assertTrue(g.children.none { it === db })
        ed.undo()
        // Ein Verlaufsschritt
        ed.undo()
        assertTrue(doc.root.children.none { it is GroupLayer })
    }

    @Test
    fun dodgeBurnAndHelpers() {
        val doc = Document(32, 32)
        val base = PixelLayer("Hintergrund", TileGrid.fromPixels(32, 32, IntArray(32 * 32) { 0xFF808080.toInt() }))
        doc.root.add(base); doc.activeLayer = base
        val ed = Editor(doc)
        val db = ed.addDodgeBurnLayer()
        assertEquals(BlendMode.SOFT_LIGHT, db.blendMode)
        assertTrue(doc.activeLayer === db)
        // Leer = neutral: das Bild bleibt unverändert
        val out = IntArray(32 * 32).also { Compositor.renderGrid(doc).readRect(doc.bounds, it) }
        assertEquals(0xFF808080.toInt(), out[0])
        val helpers = ed.addRetouchHelpers()
        assertTrue(doc.root.children.last() === helpers)
        assertTrue("aktive Ebene bleibt", doc.activeLayer === db)
        assertTrue(ed.retouchHelpers() === helpers)
        ed.setProps(helpers, "Ebene ausblenden") { visible = false }
        assertEquals(false, helpers.visible)
        ed.undo()
        assertEquals(true, helpers.visible)
    }
}
