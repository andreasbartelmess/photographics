package de.photographics.gpu

import de.photographics.core.doc.Document
import de.photographics.core.doc.PixelLayer
import de.photographics.core.gpu.GpuDisplay
import de.photographics.core.image.IntRect
import de.photographics.core.image.TileGrid
import de.photographics.core.render.Compositor
import org.junit.Assert.assertTrue
import kotlin.math.abs
import org.junit.Assert.assertNotNull
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * Ein zweiter GL-Kontext auf demselben Thread (KI-Hochskalierung, Messungen) darf die Anzeige
 * nicht kaputt machen: früher hat sein close() den Anzeige-Kontext abgehängt und das gemeinsame
 * EGL-Display beendet – danach liefen die Aufrufe der Anzeige ins Leere.
 */
class ContextIsolationTest {
    private val w = 300; private val h = 200

    private fun doc(seed: Int) = Document(w, h).also {
        it.root.add(PixelLayer("Hintergrund", TileGrid.fromPixels(w, h, IntArray(w * h) { i ->
            val x = i % w; val y = i / w
            (0xFF shl 24) or (((x * 255 / w) xor seed) shl 16) or ((y * 255 / h) shl 8) or ((x xor y xor seed) and 0xFF)
        })))
    }

    /** Größte Kanalabweichung GPU gegen CPU. */
    private fun diffToCpu(d: Document, r: IntRect, gpu: IntArray): Int {
        Compositor.prepare(d, 1, r)
        val cpu = Compositor.renderArgbSampled(d, r, 1)
        var worst = 0
        for (i in cpu.indices) for (s in intArrayOf(24, 16, 8, 0)) worst = maxOf(worst, abs(((cpu[i] shr s) and 0xFF) - ((gpu[i] shr s) and 0xFF)))
        return worst
    }

    @Test fun secondContextOnSameThreadKeepsDisplayWorking() {
        assumeTrue(HeadlessEgl.open()?.also { it.close() } != null)
        val display = GpuDisplay { HeadlessEgl.open()?.let { LwjglGles() to it } }
        try {
            val r = IntRect(0, 0, w, h)
            val before = display.render(doc(0), r, 1)
            assertNotNull("GPU-Anzeige läuft nicht: ${display.broken}", before)

            // Wie GpuUpscaler: eigener Kontext, etwas rechnen, wieder schließen – zweimal hintereinander
            repeat(2) {
                val other = HeadlessEgl.open()!!
                LwjglGles().let { gl -> gl.clearColor(1f, 0f, 0f, 1f); gl.clear(0x4000); gl.finish() }
                other.close()
            }

            // Anderes Bild, damit alte Inhalte im Rücklesepuffer nicht als Erfolg durchgehen
            val d2 = doc(0x5A)
            val after = display.render(d2, r, 1)
            assertNotNull("GPU-Anzeige nach zweitem Kontext abgeschaltet: ${display.broken}", after)
            val diff = diffToCpu(d2, r, after!!)
            assertTrue("GPU-Anzeige nach zweitem Kontext falsch (Abweichung $diff)", diff <= 2)
        } finally { display.close() }
    }

    @Test fun displayRebindsWhileOtherContextIsOpen() {
        assumeTrue(HeadlessEgl.open()?.also { it.close() } != null)
        val display = GpuDisplay { HeadlessEgl.open()?.let { LwjglGles() to it } }
        try {
            val r = IntRect(0, 0, w, h)
            assertNotNull(display.render(doc(0), r, 1))
            val other = HeadlessEgl.open()!!
            val mid = display.render(doc(0x33), r, 1)
            assertNotNull("abgeschaltet: ${display.broken}", mid)
            assertTrue("falsch bei offenem zweitem Kontext", diffToCpu(doc(0x33), r, mid!!) <= 2)
            // Der zweite Kontext rechnet weiter (macht sich selbst wieder aktuell) und wird geschlossen
            assertTrue(other.makeCurrent())
            LwjglGles().let { gl -> gl.clearColor(0f, 1f, 0f, 1f); gl.clear(0x4000); gl.finish() }
            other.close()
            val after = display.render(doc(0x77), r, 1)
            assertNotNull("abgeschaltet: ${display.broken}", after)
            assertTrue("falsch nach dem Schließen", diffToCpu(doc(0x77), r, after!!) <= 2)
        } finally { display.close() }
    }
}
