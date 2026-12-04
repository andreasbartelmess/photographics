package de.photographics.core

import de.photographics.core.adjust.BrightnessContrastAdj
import de.photographics.core.doc.AdjustmentLayer
import de.photographics.core.doc.Document
import de.photographics.core.psd.PsdReader
import de.photographics.core.psd.PsdWriter
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Helligkeit/Kontrast „Früheren Wert verwenden“ gegen Photoshop 2026 (48 Einstellungsebenen, Graurampe). */
class BrightnessContrastLegacyTest {
    @Test fun matchesPhotoshopTables() {
        val rows = javaClass.getResource("/adjust/bc_legacy_ps2026.tsv")!!.readText().lines().filter { it.isNotBlank() }
        assertTrue(rows.size >= 40)
        for (r in rows) {
            val p = r.split('\t'); val b = p[0].toInt(); val c = p[1].toInt()
            val want = p[2].split(' ').map { it.toInt() }.toIntArray()
            assertArrayEquals("b=$b c=$c", want, BrightnessContrastAdj.legacyTable(b, c))
        }
    }

    @Test fun legacyFlagRoundTrips() {
        val doc = Document.blank(4, 4)
        doc.root.add(AdjustmentLayer("BC", BrightnessContrastAdj(30, -20, legacy = true)), doc.root.children.size)
        val back = PsdReader.read(java.nio.ByteBuffer.wrap(PsdWriter.write(doc)))
        val adj = back.allLayers().filterIsInstance<AdjustmentLayer>().single().adjustment as BrightnessContrastAdj
        assertEquals(BrightnessContrastAdj(30, -20, legacy = true), adj)
        // Wertebereiche wie Photoshop
        assertEquals(100, BrightnessContrastAdj(legacy = true).withValues(floatArrayOf(150f, -80f, 1f)).brightness)
        assertEquals(-50, BrightnessContrastAdj().withValues(floatArrayOf(0f, -80f, 0f)).contrast)
    }

    /** Neues Verfahren: gemessene Tabellen; Einzelwerte exakt, Kombinationen (verkettet) höchstens 1 daneben. */
    @Test fun newModeMatchesPhotoshop() {
        val rows = javaClass.getResource("/adjust/bc_new_ps2026.tsv")!!.readText().lines().filter { it.isNotBlank() }
        assertTrue(BrightnessContrastAdj.psTables != null)
        for (r in rows) {
            val p = r.split('\t'); val b = p[0].toInt(); val c = p[1].toInt()
            val want = p[2].split(' ').map { it.toInt() }.toIntArray()
            val m = BrightnessContrastAdj(b, c).compile()
            val got = IntArray(256) { (m.map(0xFF000000.toInt() or (it shl 16) or (it shl 8) or it) shr 8) and 0xFF }
            val worst = want.indices.maxOf { kotlin.math.abs(want[it] - got[it]) }
            if (b == 0 || c == 0) assertArrayEquals("b=$b c=$c", want, got) else assertTrue("b=$b c=$c Abweichung $worst", worst <= 1)
        }
    }
}
