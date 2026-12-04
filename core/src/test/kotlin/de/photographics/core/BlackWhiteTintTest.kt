package de.photographics.core

import de.photographics.core.adjust.BlackWhiteAdj
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Schwarzweiß-Tönung gegen Photoshop 2026 (Einstellungsebene, Graurampe, ~/vm-tools/pg/bc/bwtint.py):
 * Photoshop färbt im Mischmodus „Farbe“; Farbton + Buntheit der Tönungsfarbe genügen.
 */
class BlackWhiteTintTest {
    @Test fun tintMatchesPhotoshop() {
        val rows = javaClass.getResource("/adjust/bw_tint_ps2026.tsv")!!.readText().lines().filter { it.isNotBlank() }
        for (r in rows) {
            val (col, data) = r.split('\t')
            val (cr, cg, cb) = col.split(' ').map { it.toDouble() }
            val want = data.split(' ').map { it.toInt() }
            val (h, s) = BlackWhiteAdj.tintFromRgb(cr, cg, cb)
            val m = BlackWhiteAdj(tint = true, tintHue = h, tintSaturation = s).compile()
            var worst = 0
            for (g in 0..255) {
                val o = m.map((g shl 16) or (g shl 8) or g)
                for ((i, sh) in intArrayOf(16, 8, 0).withIndex()) worst = maxOf(worst, kotlin.math.abs(((o shr sh) and 0xFF) - want[g * 3 + i]))
            }
            assertTrue("Tönung $col: höchstens $worst", worst <= 3)
        }
    }
}
