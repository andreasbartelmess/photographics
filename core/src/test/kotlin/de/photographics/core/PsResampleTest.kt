package de.photographics.core

import de.photographics.core.doc.SmartLayer
import de.photographics.core.image.IntRect
import de.photographics.core.image.TileGrid
import de.photographics.core.psd.PsdReader
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * Smartobjekte skalieren wie Photoshops „Bikubisch automatisch“: Photoshop 2026 hat Rausch- und Streifenbilder
 * (PNG platziert, dann frei transformiert; ~/vm-tools/pg/rs) auf 25–300 % skaliert bzw. gedreht. Wir rechnen die Smartobjekte
 * neu und vergleichen mit Photoshops Ebenenpixeln.
 */
class PsResampleTest {
    @Test fun scaledSmartObjectsMatchPhotoshop() {
        val prev = PsdReader.imageDecoder
        PsdReader.imageDecoder = { data ->
            javax.imageio.ImageIO.read(java.io.ByteArrayInputStream(data))?.let { bi ->
                val px = IntArray(bi.width * bi.height); bi.getRGB(0, 0, bi.width, bi.height, px, 0, bi.width); TileGrid.fromPixels(bi.width, bi.height, px)
            }
        }
        try {
            // r_0/1/5: 100 % um 15°/30°/3° gedreht, r_3: 150 % um 15° (Drehung erst ab 100 % nachgebaut)
            for (n in listOf("noise_33", "noise_50", "noise_75", "noise_130", "noise_300", "stripe_25", "stripe_80", "stripe_177", "r_0", "r_1", "r_3", "r_5")) {
                val doc = PsdReader.read(javaClass.getResourceAsStream("/psd/resample/rs_$n.psd")!!.readBytes())
                val l = doc.allLayers().first { it.name == "Platziert" } as SmartLayer
                val r = IntRect(0, 0, doc.width, doc.height)
                val ps = IntArray(r.width * r.height).also { l.raster.readRect(r, it) }
                l.transform = l.transform
                val ours = IntArray(r.width * r.height).also { l.raster.readRect(r, it) }
                var sum = 0L; var cnt = 0; var worst = 0; var worstA = 0
                for (i in ps.indices) {
                    worstA = maxOf(worstA, abs((ps[i] ushr 24) - (ours[i] ushr 24)))
                    // Farbe nur, wo beide deckend sind (Deckkraft wird oben verglichen)
                    if (ps[i] ushr 24 == 0 || ours[i] ushr 24 == 0) continue
                    var d = 0; for (sh in intArrayOf(16, 8, 0)) d = maxOf(d, abs(((ps[i] shr sh) and 0xFF) - ((ours[i] shr sh) and 0xFF)))
                    sum += d; cnt++; worst = maxOf(worst, d)
                }
                val mean = sum.toDouble() / cnt
                val rotated = n.startsWith("r_")
                assertTrue("$n: mittel $mean, höchstens $worst, Deckkraft $worstA",
                    if (rotated) mean <= 1.5 && worst <= 6 && worstA <= 10 else mean <= 1.0 && worst <= 3 && worstA <= 2)
            }
        } finally { PsdReader.imageDecoder = prev }
    }
}
