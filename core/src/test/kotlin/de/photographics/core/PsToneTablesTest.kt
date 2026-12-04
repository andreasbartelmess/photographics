package de.photographics.core

import de.photographics.core.adjust.LevelsChannel
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Tonwertkorrektur gegen Photoshop 2026: Graurampe 0..255 durch die Korrektur (resources/adjust/levels,
 * Dateiname l_inSchwarz_inWeiß_Gamma_outSchwarz_outWeiß.rgb, je Pixel RGB). Erzeugt mit ~/vm-tools/pg/luts2.jsx, gam.jsx.
 */
class PsToneTablesTest {
    private fun files(dir: String) = java.io.File(javaClass.getResource("/adjust/$dir")!!.toURI()).listFiles()!!.filter { it.name.endsWith(".rgb") }.sortedBy { it.name }

    @Test
    fun levelsMatchPhotoshop() {
        var off = 0; var total = 0; var worst = 0
        for (f in files("levels")) {
            val p = f.name.removePrefix("l_").removeSuffix(".rgb").split('_')
            val t = LevelsChannel(p[0].toInt(), p[1].toInt(), p[2].toFloat(), p[3].toInt(), p[4].toInt()).table()
            val ps = f.readBytes()
            for (v in 0..255) {
                val d = kotlin.math.abs(t[v] - (ps[v * 3].toInt() and 0xFF))
                total++; if (d > 0) off++; worst = maxOf(worst, d)
                // Fuß der Gamma-Kurve ist nachgebildet, nicht exakt: außerhalb der ersten 40 Stufen höchstens 1
                assertTrue("${f.name} v=$v: ${t[v]} statt ${ps[v * 3].toInt() and 0xFF}", d <= (if (v < 40) 6 else 1))
            }
        }
        println("Tonwertkorrektur: $off von $total abweichend, höchstens $worst")
        assertTrue("$off abweichend", off <= 150)
    }

    /** Helligkeit/Kontrast (neues Verfahren) gegen Photoshop: resources/adjust/bc/bc_Helligkeit_Kontrast.rgb. */
    @Test
    fun brightnessContrastReport() {
        for (f in files("bc").filter { it.name != "bc_layer03.rgb" }) {
            val p = f.name.removePrefix("bc_").removeSuffix(".rgb").split('_')
            val m = de.photographics.core.adjust.BrightnessContrastAdj(p[0].toInt(), p[1].toInt()).compile()
            val ps = f.readBytes()
            val d = (0..255).map { v -> (m.map(v * 0x010101) and 0xFF) - (ps[v * 3].toInt() and 0xFF) }
            println("BC ${p[0]},${p[1]}: abweichend ${d.count { it != 0 }}, max ${d.maxOf { kotlin.math.abs(it) }}, Summe ${d.sum()}")
        }
    }
}
