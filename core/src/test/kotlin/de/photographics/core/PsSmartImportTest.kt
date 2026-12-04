package de.photographics.core

import de.photographics.core.doc.SmartLayer
import de.photographics.core.image.IntRect
import de.photographics.core.image.TileGrid
import de.photographics.core.psd.PsdDescriptor
import de.photographics.core.psd.PsdLinked
import de.photographics.core.psd.PsdReader
import de.photographics.core.psd.PsdWriter
import de.photographics.core.render.Compositor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * Photoshop-Smartobjekte, die früher gerastert blieben: Korrekturen als Smartfilter („Invr“, „HStr“;
 * ~/vm-tools/pg/so/make2.jsx) und „warpCustom“ mit unverändertem Gitter (in 9 Archivdateien, alle
 * Gitterpunkte gleichmäßig).
 */
class PsSmartImportTest {
    private fun withDecoder(block: () -> Unit) {
        val prev = PsdReader.imageDecoder
        PsdReader.imageDecoder = { data ->
            javax.imageio.ImageIO.read(java.io.ByteArrayInputStream(data))?.let { bi ->
                val px = IntArray(bi.width * bi.height); bi.getRGB(0, 0, bi.width, bi.height, px, 0, bi.width)
                TileGrid.fromPixels(bi.width, bi.height, px)
            }
        }
        try { block() } finally { PsdReader.imageDecoder = prev }
    }

    private fun bytes(n: String) = javaClass.getResourceAsStream("/psd/smartimport/$n.psd")!!.readBytes()

    /** Photoshop 2026: PNG eingebettet platziert (100 %), dann Bild › Korrekturen als Smartfilter. */
    @Test
    fun adjustmentSmartFiltersLikePhotoshop() = withDecoder {
        val more = listOf("brgc" to "BRIGHTNESS_CONTRAST", "exps" to "EXPOSURE", "vibr" to "VIBRANCE", "pstr" to "POSTERIZE", "thrs" to "THRESHOLD",
            "clrb" to "COLOR_BALANCE", "banw" to "BLACK_WHITE", "phfl" to "PHOTO_FILTER", "chnm" to "CHANNEL_MIXER", "slcc" to "SELECTIVE_COLOR",
            "lvls2" to "LEVELS", "crvs2" to "CURVES")
            .map { (n, t) -> "adj_$n" to "adjust:$t" }
        val report = System.getenv("PG_SMARTIMPORT_REPORT") != null
        for ((n, id) in listOf("invert" to "adjust:INVERT", "huesat" to "adjust:HUE_SATURATION", "colorize" to "adjust:HUE_SATURATION", "huesat16" to "adjust:HUE_SATURATION") + more) {
            val b = bytes(n)
            val doc = PsdReader.read(b)
            val l = doc.allLayers().first { it.name == "Platziert" }
            if (report && l !is SmartLayer) { println("REPORT $n: gerastert"); continue }
            assertTrue("$n: ${l.javaClass.simpleName}", l is SmartLayer)
            l as SmartLayer
            assertEquals(n, listOf(id), l.smartFilters.filters.map { it.filterId })
            // Neu berechnen (statt Photoshops Raster) und gegen Photoshops Gesamtbild vergleichen
            l.transform = l.transform
            val r = IntRect(0, 0, doc.width, doc.height)
            val ours = Compositor.renderArgb(doc, r)
            val ps = IntArray(r.width * r.height).also { (PsdReader.readComposite(java.nio.ByteBuffer.wrap(b)).root.children.first() as de.photographics.core.doc.RasterLayer).raster.readRect(r, it) }
            var worst = 0
            for (i in ours.indices) for (sh in intArrayOf(16, 8, 0)) worst = maxOf(worst, abs(((ours[i] shr sh) and 0xFF) - ((ps[i] shr sh) and 0xFF)))
            var sum = 0L; for (i in ours.indices) for (sh in intArrayOf(16, 8, 0)) sum += abs(((ours[i] shr sh) and 0xFF) - ((ps[i] shr sh) and 0xFF))
            if (report) { println("REPORT $n: ${l.smartFilters.filters.map { it.filterId to it.values }} höchstens $worst mittel ${"%.2f".format(sum / (ours.size * 3.0))}"); continue }
            // Fotofilter: unser Filter kennt nur den Farbton der Filterfarbe (Photoshop: beliebige Lab-Farbe)
            assertTrue("$n: höchstens $worst", worst <= if (n == "adj_phfl") 4 else 2)
            // Rundreise: bleibt Smartobjekt mit denselben Filterwerten
            val written = PsdWriter.write(doc)
            System.getenv("PG_SMARTIMPORT_OUT")?.let { java.io.File(it, "pg_$n.psd").writeBytes(written) }
            val bl = PsdReader.read(written).allLayers().first { it.name == "Platziert" } as SmartLayer
            assertEquals(n, l.smartFilters.filters.map { it.filterId to it.values }, bl.smartFilters.filters.map { it.filterId to it.values })
            // Photoshop braucht „FEid“ (ungefiltertes Bild + weiße Maske), sonst filtert es doppelt; die weiße Maske
            // wird beim Lesen nicht zur eigenen Filtermaske
            assertTrue(n, String(written, Charsets.ISO_8859_1).contains("FEid"))
            assertEquals(n, null, bl.smartFilters.mask)
        }
    }

    /** Tonwerte/Kurven mit Einzelkanälen kann der Filter nicht abbilden: bleibt gerastert (Photoshops Pixel). */
    @Test
    fun perChannelLevelsAndCurvesStayRasterized() = withDecoder {
        for (n in listOf("adj_lvls", "adj_crvs")) {
            val l = PsdReader.read(bytes(n)).allLayers().first { it.name == "Platziert" }
            assertFalse(n, l is SmartLayer)
        }
    }

    private fun warp(style: String, mesh: (Int, Int) -> Pair<Double, Double>, value: Double = 0.0): PsdDescriptor {
        val w = PsdDescriptor("warp")
        w["warpStyle"] = PsdDescriptor.EnumValue("warpStyle", style)
        w["warpValue"] = value; w["warpPerspective"] = 0.0; w["warpPerspectiveOther"] = 0.0
        w["bounds"] = PsdDescriptor("classFloatRect").also { b -> b["Top "] = 0.0; b["Left"] = 0.0; b["Btom"] = 160.0; b["Rght"] = 240.0 }
        w["uOrder"] = 4; w["vOrder"] = 4
        val hx = DoubleArray(16); val vy = DoubleArray(16)
        for (k in 0 until 16) { val (x, y) = mesh(k % 4, k / 4); hx[k] = x; vy[k] = y }
        w["customEnvelopeWarp"] = PsdDescriptor("customEnvelopeWarp").also { e ->
            e["meshPoints"] = PsdDescriptor.ObjectArray(16, "", "rationalPoint", linkedMapOf("Hrzn" to PsdDescriptor.UnitFloats("#Pxl", hx), "Vrtc" to PsdDescriptor.UnitFloats("#Pxl", vy)))
        }
        return w
    }

    @Test
    fun flatCustomWarpIsNoWarp() {
        assertTrue(PsdLinked.isFlatMesh(warp("warpCustom", { i, j -> 240.0 * i / 3 to 160.0 * j / 3 })))
        assertFalse(PsdLinked.isFlatMesh(warp("warpCustom", { i, j -> 240.0 * i / 3 + (if (i == 1 && j == 1) 5.0 else 0.0) to 160.0 * j / 3 })))
        assertFalse(PsdLinked.isFlatMesh(warp("warpCustom", { i, j -> 240.0 * i / 3 to 160.0 * j / 3 }, value = 20.0)))
    }
}
