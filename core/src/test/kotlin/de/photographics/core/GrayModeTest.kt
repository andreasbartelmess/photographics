package de.photographics.core

import de.photographics.core.color.IccProfiles
import de.photographics.core.doc.Document
import de.photographics.core.doc.GrayMode
import de.photographics.core.doc.PixelLayer
import de.photographics.core.image.IntRect
import de.photographics.core.image.TileGrid
import de.photographics.core.psd.PsdReader
import de.photographics.core.psd.PsdWriter
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Graustufen-PSDs bleiben Graustufen (Photoshop-Modus 1, ein Farbkanal, Graustufenprofil). */
class GrayModeTest {
    private fun header(b: ByteArray) = java.nio.ByteBuffer.wrap(b).let { bb -> Triple(bb.getShort(12).toInt(), bb.getShort(22).toInt(), bb.getShort(24).toInt()) }

    private fun grayDoc(w: Int, h: Int, profile: de.photographics.core.color.IccProfile?): Document {
        val d = Document(w, h)
        val g = GrayMode(profile)
        d.grayMode = g; d.colorProfile = g.rgbEquivalent
        val px = IntArray(w * h) { i -> val v = (i % w) * 255 / (w - 1); 0xFF000000.toInt() or (v * 0x010101) }
        d.root.add(PixelLayer("Hintergrund", TileGrid.fromPixels(w, h, px)))
        return d
    }

    @Test
    fun grayRoundTripKeepsValuesAndProfile() {
        val d = grayDoc(256, 4, IccProfiles.grayGamma22)
        // halbtransparente Ebene darüber → Gesamtbild mit Transparenz? Nein: Hintergrund deckt; zweite Ebene teilweise leer
        val top = d.newGrid().also { it.writeRect(IntRect(0, 0, 10, 2), IntArray(20) { 0x80404040.toInt() }) }
        d.root.add(PixelLayer("Ebene 1", top))
        val bytes = PsdWriter.write(d)
        val (channels, depth, mode) = header(bytes)
        assertEquals("Graustufen", 1, mode); assertEquals(8, depth); assertEquals(1, channels)
        val back = PsdReader.read(bytes)
        assertNotNull(back.grayMode)
        assertArrayEquals(IccProfiles.grayGamma22.bytes, back.grayMode!!.profile!!.bytes)
        assertTrue(back.importWarnings.toString(), back.importWarnings.none { "umgewandelt" in it })
        val a = IntArray(256 * 4); val b = IntArray(256 * 4)
        (d.root.children[0] as PixelLayer).raster.readRect(IntRect(0, 0, 256, 4), a)
        (back.root.children[0] as PixelLayer).raster.readRect(IntRect(0, 0, 256, 4), b)
        assertArrayEquals(a, b)
        val t = IntArray(20); (back.root.children[1] as PixelLayer).raster.readRect(IntRect(0, 0, 10, 2), t)
        assertEquals(0x80404040.toInt(), t[0])
    }

    @Test
    fun coloredPixelsBecomeLuminanceGray() {
        val d = grayDoc(4, 1, null)
        val g = d.grayMode!!
        // Rot: Y = Anteil von R im gleichwertigen Profil (sRGB-Primärfarben, Weiß D50: 0.25) → Grau 137 (sRGB-Kurve)
        val v = g.gray8(0xFFFF0000.toInt())
        assertEquals(137, v)
        assertEquals(200, g.gray8(0xFFC8C8C8.toInt()))
        assertEquals(255, g.gray8(-1)); assertEquals(0, g.gray8(0xFF000000.toInt()))
        (d.root.children[0] as PixelLayer).raster.writeRect(IntRect(0, 0, 1, 1), intArrayOf(0xFFFF0000.toInt()))
        val back = PsdReader.read(PsdWriter.write(d))
        val p = IntArray(1); (back.root.children[0] as PixelLayer).raster.readRect(IntRect(0, 0, 1, 1), p)
        assertEquals(0xFF000000.toInt() or (v * 0x010101), p[0])
        assertEquals(null, back.grayMode!!.profile)
    }

    @Test
    fun sixteenBitGrayKeepsLowBits() {
        val d = grayDoc(64, 2, IccProfiles.grayGamma22)
        d.bitDepth = 16
        val layer = d.root.children[0] as PixelLayer
        layer.low = TileGrid.fromPixels(64, 2, IntArray(128) { i -> 0xFF000000.toInt() or ((i * 3 and 0xFF) * 0x010101) })
        val bytes = PsdWriter.write(d)
        val (channels, depth, mode) = header(bytes)
        assertEquals(1, mode); assertEquals(16, depth); assertEquals(1, channels)
        val back = PsdReader.read(bytes)
        assertEquals(16, back.bitDepth)
        val lo = IntArray(128); (back.root.children[0] as PixelLayer).low!!.readRect(IntRect(0, 0, 64, 2), lo)
        for (i in 0 until 128) assertEquals("Pixel $i", (i * 3 and 0xFF) * 0x010101, lo[i] and 0xFFFFFF)
    }

    /** PG_GRAY_PSD=datei.psd [PG_GRAY_OUT=ziel.psd]: echte Graustufendatei lesen, speichern, Pixel vergleichen. */
    @Test
    fun realFileRoundTrip() {
        val path = System.getenv("PG_GRAY_PSD") ?: return
        val doc = PsdReader.read(File(path).readBytes())
        assertNotNull(doc.grayMode)
        val out = PsdWriter.write(doc)
        System.getenv("PG_GRAY_OUT")?.let { File(it).writeBytes(out) }
        println("Header ${header(out)}, Profil ${doc.grayMode?.profile?.description}, Ebenen ${doc.allLayers().size}, Bit ${doc.bitDepth}")
        val back = PsdReader.read(out)
        val r = IntRect(0, 0, doc.width, minOf(doc.height, 256))
        val a = IntArray(r.width * r.height); val b = IntArray(a.size)
        for ((la, lb) in doc.allLayers().zip(back.allLayers())) {
            val pa = la as? PixelLayer ?: continue; val pb = lb as PixelLayer
            pa.raster.readRect(r, a); pb.raster.readRect(r, b); assertArrayEquals(a, b)
            pa.low?.let { l -> l.readRect(r, a); pb.low!!.readRect(r, b); assertArrayEquals(a, b) }
        }
    }

    @Test
    fun convertRgbToGrayAndBackWithUndo() {
        val d = Document(8, 1)
        val px = IntArray(8) { i -> intArrayOf(0xFFFF0000.toInt(), 0xFF00FF00.toInt(), 0xFF0000FF.toInt(), -1, 0xFF000000.toInt(), 0xFF808080.toInt(), 0x80FF8000.toInt(), 0)[i] }
        val layer = PixelLayer("Hintergrund", TileGrid.fromPixels(8, 1, px)); d.root.add(layer); d.activeLayer = layer
        val ed = de.photographics.core.editor.Editor(d)
        val srgb = d.colorProfile
        ed.convertToGrayscale(IccProfiles.grayGamma22, de.photographics.core.color.RenderingIntent.RELATIVE, true)
        assertNotNull(d.grayMode)
        val out = IntArray(8); layer.raster.readRect(IntRect(0, 0, 8, 1), out)
        for (c in out) assertTrue("neutral ${Integer.toHexString(c)}", ((c shr 16) and 0xFF) == (c and 0xFF) && ((c shr 8) and 0xFF) == (c and 0xFF))
        // Grün heller als Rot heller als Blau; Weiß/Schwarz bleiben; Deckkraft bleibt
        assertTrue((out[1] and 0xFF) > (out[0] and 0xFF) && (out[0] and 0xFF) > (out[2] and 0xFF))
        assertEquals(-1, out[3]); assertEquals(0xFF000000.toInt(), out[4]); assertEquals(0x80, out[6] ushr 24)
        // Graustufen-PSD schreiben
        assertEquals(1, header(PsdWriter.write(d)).third)
        ed.undo()
        assertEquals(null, d.grayMode); assertArrayEquals(srgb.bytes, d.colorProfile.bytes)
        layer.raster.readRect(IntRect(0, 0, 8, 1), out); assertArrayEquals(px, out)
        ed.redo(); assertNotNull(d.grayMode)
        // Zurück nach RGB: Grauwerte bleiben neutral, Profil sRGB
        ed.convertToRgb(srgb, de.photographics.core.color.RenderingIntent.RELATIVE, true)
        assertEquals(null, d.grayMode); assertArrayEquals(srgb.bytes, d.colorProfile.bytes)
        assertEquals(3, header(PsdWriter.write(d)).third)
    }
}
