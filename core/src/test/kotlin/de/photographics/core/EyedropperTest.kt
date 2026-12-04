package de.photographics.core

import de.photographics.core.adjust.CurvesAdj
import de.photographics.core.adjust.Eyedroppers
import de.photographics.core.adjust.LevelsAdj
import de.photographics.core.adjust.LevelsChannel
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

/** Pipetten von Tonwertkorrektur und Gradationskurven gegen Photoshop 2026 (Werte aus Photoshop ausgelesen). */
class EyedropperTest {
    private fun rgb(r: Int, g: Int, b: Int) = (r shl 16) or (g shl 8) or b

    @Test fun grayPointGammasLikePhotoshop() {
        assertArrayEquals(floatArrayOf(0.49f, 1.07f, 1.89f), Eyedroppers.grayGammas(rgb(200, 150, 100)), 0.001f)
        assertArrayEquals(floatArrayOf(1.39f, 1.00f, 0.72f), Eyedroppers.grayGammas(rgb(60, 90, 120)), 0.001f)
        assertArrayEquals(floatArrayOf(0.67f, 0.95f, 1.57f), Eyedroppers.grayGammas(rgb(230, 220, 200)), 0.001f)
    }

    @Test fun curvesGrayPointLikePhotoshop() {
        val a = Eyedroppers.curvesGray(CurvesAdj(), rgb(200, 150, 100))
        assertEquals(listOf(0 to 0, 182 to 127, 255 to 255), a.red)
        assertEquals(listOf(0 to 0, 121 to 127, 255 to 255), a.green)
        assertEquals(listOf(0 to 0, 69 to 127, 255 to 255), a.blue)
        val b = Eyedroppers.curvesGray(CurvesAdj(), rgb(60, 90, 120))
        assertEquals(listOf(0 to 0, 97 to 127, 255 to 255), b.red)
        assertEquals(null, b.green)   // Gamma 1,00: Photoshop lässt den Kanal unverändert
        assertEquals(listOf(0 to 0, 155 to 127, 255 to 255), b.blue)
        val c = Eyedroppers.curvesGray(CurvesAdj(), rgb(230, 220, 200))
        assertEquals(listOf(0 to 0, 160 to 127, 255 to 255), c.red)
        assertEquals(listOf(0 to 0, 132 to 127, 255 to 255), c.green)
        assertEquals(listOf(0 to 0, 86 to 127, 255 to 255), c.blue)
    }

    @Test fun blackAndWhitePointsLikePhotoshop() {
        val w = Eyedroppers.curvesWhite(CurvesAdj(), rgb(230, 220, 200))
        assertEquals(listOf(0 to 0, 230 to 255), w.red); assertEquals(listOf(0 to 0, 220 to 255), w.green); assertEquals(listOf(0 to 0, 200 to 255), w.blue)
        val k = Eyedroppers.curvesBlack(CurvesAdj(), rgb(60, 90, 120))
        assertEquals(listOf(60 to 0, 255 to 255), k.red); assertEquals(listOf(90 to 0, 255 to 255), k.green); assertEquals(listOf(120 to 0, 255 to 255), k.blue)
        val lw = Eyedroppers.levelsWhite(LevelsAdj(), rgb(230, 220, 200))
        assertEquals(LevelsChannel(inWhite = 230), lw.red); assertEquals(LevelsChannel(inWhite = 220), lw.green); assertEquals(LevelsChannel(inWhite = 200), lw.blue)
        val lb = Eyedroppers.levelsBlack(LevelsAdj(), rgb(60, 90, 120))
        assertEquals(LevelsChannel(inBlack = 60), lb.red); assertEquals(LevelsChannel(inBlack = 90), lb.green); assertEquals(LevelsChannel(inBlack = 120), lb.blue)
        val lg = Eyedroppers.levelsGray(LevelsAdj(), rgb(60, 90, 120))
        assertEquals(LevelsChannel(gamma = 1.39f), lg.red); assertEquals(null, lg.green); assertEquals(LevelsChannel(gamma = 0.72f), lg.blue)
    }

    @Test fun grayPointMakesPixelNeutral() {
        for (c in listOf(rgb(200, 150, 100), rgb(60, 90, 120), rgb(230, 220, 200), rgb(120, 60, 180))) {
            val out = Eyedroppers.levelsGray(LevelsAdj(), c).compile().map(c)
            val r = (out shr 16) and 0xFF; val g = (out shr 8) and 0xFF; val b = out and 0xFF
            assertEquals("Levels-Graupunkt ${Integer.toHexString(c)} → ${Integer.toHexString(out)}", 0.0, (maxOf(r, g, b) - minOf(r, g, b)).toDouble(), 2.0)
        }
    }

    @Test fun psdKeepsChannelLevels() {
        val a = LevelsAdj(10, 240, 1.1f, 5, 250, red = LevelsChannel(30, 220, 0.8f), blue = LevelsChannel(gamma = 1.4f, outWhite = 240))
        val doc = de.photographics.core.doc.Document(32, 32)
        doc.root.add(de.photographics.core.doc.PixelLayer("H", de.photographics.core.image.TileGrid(32, 32, 0xFF808080.toInt())))
        doc.root.add(de.photographics.core.doc.AdjustmentLayer("T", a))
        val back = de.photographics.core.psd.PsdReader.read(de.photographics.core.psd.PsdWriter.write(doc)).root.children
            .filterIsInstance<de.photographics.core.doc.AdjustmentLayer>().single().adjustment
        assertEquals(a, back)
    }
}
