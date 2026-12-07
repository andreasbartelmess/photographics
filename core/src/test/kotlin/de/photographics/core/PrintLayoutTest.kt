package de.photographics.core

import de.photographics.core.print.PaperSize
import de.photographics.core.print.PrintGeometry
import de.photographics.core.print.PrintOptions
import de.photographics.core.print.PrintOrientation
import de.photographics.core.print.PrintSizing
import de.photographics.core.print.PrintSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PrintLayoutTest {
    private val eps = 0.01f

    @Test
    fun autoOrientationFollowsImage() {
        val o = PrintOptions(paper = PaperSize.A4)
        assertEquals(297f to 210f, PrintGeometry.page(o, 4000, 3000))
        assertEquals(210f to 297f, PrintGeometry.page(o, 3000, 4000))
        assertEquals(210f to 297f, PrintGeometry.page(o.copy(orientation = PrintOrientation.PORTRAIT), 4000, 3000))
    }

    @Test
    fun fitStaysInsideMarginsAndCentres() {
        val o = PrintOptions(paper = PaperSize.A4, marginMm = 10f)
        val (w, h) = PrintGeometry.page(o, 4000, 3000)
        val p = PrintGeometry.place(o, w, h, listOf(PrintSource(4000, 3000, 300f, "a"))).single()
        // 277 × 190 mm verfügbar: Höhe begrenzt → 253,33 × 190
        assertEquals(190f, p.rect.h, eps)
        assertEquals(253.33f, p.rect.w, 0.05f)
        assertEquals((297f - p.rect.w) / 2f, p.rect.x, eps)
        assertEquals(10f, p.rect.y, eps)
        assertEquals(4000f / (p.rect.w / 25.4f), p.ppi, 0.5f)
    }

    @Test
    fun docResolutionSizeAndShrink() {
        val o = PrintOptions(paper = PaperSize.A4, sizing = PrintSizing.DOC_DPI)
        val (w, h) = PrintGeometry.page(o, 1200, 900)
        val p = PrintGeometry.place(o, w, h, listOf(PrintSource(1200, 900, 300f, "a"))).single()
        assertEquals(101.6f, p.rect.w, eps) // 4 Zoll
        assertEquals(300f, p.ppi, 0.5f)
        assertFalse(p.shrunk)
        val big = PrintGeometry.place(o, w, h, listOf(PrintSource(6000, 4500, 300f, "b"))).single()
        assertTrue(big.shrunk)
        assertTrue(big.rect.w <= w - 2 * o.marginMm + eps)
    }

    @Test
    fun captionReservesSpace() {
        val o = PrintOptions(paper = PaperSize.A4, caption = true)
        val (w, h) = PrintGeometry.page(o, 4000, 3000)
        val p = PrintGeometry.place(o, w, h, listOf(PrintSource(4000, 3000, 72f, "a"))).single()
        assertTrue(p.rect.y + p.rect.h <= h - o.marginMm - PrintGeometry.CAPTION_MM + eps)
    }

    @Test
    fun contactSheetGrid() {
        val o = PrintOptions(paper = PaperSize.A4, contactSheet = true, columns = 3)
        val imgs = List(7) { PrintSource(if (it % 2 == 0) 3000 else 2000, if (it % 2 == 0) 2000 else 3000, 300f, "b$it") }
        val (w, h) = PrintGeometry.page(o, imgs[0].w, imgs[0].h)
        assertEquals(210f to 297f, w to h) // Kontaktabzug: automatisch Hochformat
        val placed = PrintGeometry.place(o, w, h, imgs)
        assertEquals(7, placed.size)
        for (p in placed) {
            assertTrue(p.rect.x >= o.marginMm - eps && p.rect.x + p.rect.w <= w - o.marginMm + eps)
            assertTrue(p.rect.y >= o.marginMm - eps && p.rect.y + p.rect.h <= h - o.marginMm + eps)
        }
        // keine Überlappung
        for (i in placed.indices) for (j in i + 1 until placed.size) {
            val a = placed[i].rect; val b = placed[j].rect
            assertTrue(a.x + a.w <= b.x + eps || b.x + b.w <= a.x + eps || a.y + a.h <= b.y + eps || b.y + b.h <= a.y + eps)
        }
        assertEquals("b3", placed[3].label)
    }

    @Test
    fun optionsRoundTrip() {
        val o = PrintOptions(PaperSize.P13X18, PrintOrientation.LANDSCAPE, PrintSizing.DOC_DPI, 5f, true, true, "printer.icc",
            de.photographics.core.color.RenderingIntent.RELATIVE, false, columns = 4)
        assertEquals(o, PrintOptions.decode(o.encode()))
        assertEquals(PrintOptions(), PrintOptions.decode("Unsinn"))
    }
}
