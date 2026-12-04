package de.photographics.core

import de.photographics.core.doc.AlphaChannel
import de.photographics.core.doc.Document
import de.photographics.core.doc.GrayMode
import de.photographics.core.doc.GroupLayer
import de.photographics.core.doc.LayerMask
import de.photographics.core.doc.PixelLayer
import de.photographics.core.image.IntRect
import de.photographics.core.image.TileGrid
import de.photographics.core.psd.PsdFormatException
import de.photographics.core.psd.PsdReader
import de.photographics.core.psd.PsdWriter
import de.photographics.core.render.Compositor
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File

/** Speichern als PSB (Photoshop-Großformat, Version 2): Aufbau, Rücklesen, Größengrenzen. */
class PsbTest {
    private fun version(b: ByteArray) = java.nio.ByteBuffer.wrap(b).getShort(4).toInt()

    private fun doc(w: Int, h: Int, deep: Boolean = false, gray: Boolean = false): Document {
        val d = Document(w, h)
        if (deep) d.bitDepth = 16
        if (gray) GrayMode(null).let { d.grayMode = it; d.colorProfile = it.rgbEquivalent }
        val bg = IntArray(w * h) { i -> val x = i % w; val y = i / w; 0xFF000000.toInt() or (((x * 7) and 0xFF) * (if (gray) 0x010101 else 0x010000)) or (if (gray) 0 else ((y * 13) and 0xFF) shl 8) }
        d.root.add(PixelLayer("Hintergrund", TileGrid.fromPixels(w, h, bg)).also { it.isBackground = true })
        val g = GroupLayer("Gruppe")
        val top = d.newGrid().also { it.writeRect(IntRect(w / 4, 0, w / 2, h / 2), IntArray((w / 2 - w / 4) * (h / 2)) { if (gray) 0x80606060.toInt() else 0x80C04020.toInt() }) }
        val pl = PixelLayer("Ebene 1", top)
        pl.mask = LayerMask(TileGrid(w, h, 0).also { it.writeRect(IntRect(0, 0, w, h / 4), IntArray(w * (h / 4)) { 255 }) })
        g.add(pl)
        d.root.add(g)
        d.channels = listOf(AlphaChannel("Alpha 1", TileGrid(w, h, 0).also { it.writeRect(IntRect(0, 0, w / 3, h), IntArray(w / 3 * h) { 255 }) }))
        return d
    }

    private fun assertSame(a: Document, b: Document) {
        assertEquals(a.width, b.width); assertEquals(a.height, b.height)
        assertEquals(a.allLayers().map { it.name }, b.allLayers().map { it.name })
        val r = IntRect(0, 0, a.width, a.height)
        assertArrayEquals(Compositor.renderArgb(a, r), Compositor.renderArgb(b, r))
        assertEquals(a.channels.map { it.name }, b.channels.map { it.name })
        val ca = IntArray(r.width * r.height); val cb = IntArray(r.width * r.height)
        a.channels[0].grid.readRect(r, ca); b.channels[0].grid.readRect(r, cb)
        assertArrayEquals(ca, cb)
    }

    @Test
    fun roundTrips() {
        for ((deep, gray) in listOf(false to false, true to false, false to true)) {
            val d = doc(300, 200, deep, gray)
            val bytes = PsdWriter.write(d, big = true)
            assertEquals(2, version(bytes))
            System.getenv("PG_PSB_OUT")?.let { File(it, "pg_${if (deep) "16" else "8"}${if (gray) "g" else ""}.psb").writeBytes(bytes) }
            val back = PsdReader.read(bytes)
            assertTrue(back.loadedAsPsb)
            assertEquals(if (deep) 16 else 8, back.bitDepth)
            assertEquals(gray, back.grayMode != null)
            assertSame(d, back)
            // Gleicher Inhalt wie als PSD
            assertSame(PsdReader.read(PsdWriter.write(d)), back)
        }
    }

    @Test
    fun widerThanPsdAllows() {
        val d = doc(PsdWriter.PSD_MAX_SIZE + 40, 6)
        try { PsdWriter.write(d); fail("PSD über 30 000 Pixel darf nicht gehen") } catch (_: PsdFormatException) {}
        val bytes = PsdWriter.write(d, big = true)
        System.getenv("PG_PSB_OUT")?.let { File(it, "pg_wide.psb").writeBytes(bytes) }
        assertSame(d, PsdReader.read(bytes))
    }

    /** PG_PSB_FILE=echte.psb [PG_PSB_OUT=Ordner]: lesen, als PSB schreiben, wieder lesen, Gesamtbild gleich. */
    @Test
    fun realFile() {
        val path = System.getenv("PG_PSB_FILE") ?: return
        val src = java.io.RandomAccessFile(path, "r").use { it.channel.map(java.nio.channels.FileChannel.MapMode.READ_ONLY, 0, it.length()) }
        val d = PsdReader.read(src)
        println("PSB Ebenenblöcke " + d.allLayers().map { l -> l.name + ":" + l.preservedBlocks.joinToString("+") { it.key + "(" + it.data.size + ")" } })
        // Diagnose: PG_PSB_DROP=Schlüssel,… (global und je Ebene) weglassen
        val drop = System.getenv("PG_PSB_DROP")?.split(',')?.toSet().orEmpty()
        if (drop.isNotEmpty()) {
            d.preservedGlobalBlocks = d.preservedGlobalBlocks.filter { it.key !in drop && "*" !in drop }
            for (l in d.allLayers()) l.preservedBlocks = l.preservedBlocks.filter { it.key !in drop && "L*" !in drop }
        }
        val out = File(System.getenv("PG_PSB_OUT") ?: System.getProperty("java.io.tmpdir"), "pg_real" + (System.getenv("PG_PSB_NAME") ?: "") + ".psb")
        out.outputStream().buffered().use { PsdWriter.write(d, it, File(out.parentFile, "psbspool"), big = true) }
        val back = java.io.RandomAccessFile(out, "r").use { it.channel.map(java.nio.channels.FileChannel.MapMode.READ_ONLY, 0, it.length()) }.let { PsdReader.read(it) }
        assertEquals(d.allLayers().map { it.name }, back.allLayers().map { it.name })
        // „FMsk“ ohne Smartfilter-Einträge lässt der Schreiber wie bei PSD weg
        if (drop.isEmpty()) assertEquals(d.preservedGlobalBlocks.map { it.key }.filter { it != "FMsk" }, back.preservedGlobalBlocks.map { it.key }.filter { it != "FMsk" })
        var worst = 0; var y = 0
        while (y < d.height) {
            val r = IntRect(0, y, d.width, minOf(d.height, y + 1))
            val a = Compositor.renderArgb(d, r); val b = Compositor.renderArgb(back, r)
            for (i in a.indices) if (a[i] != b[i]) worst++
            y += 8
        }
        println("PSB ${File(path).name}: ${d.width}×${d.height}, ${d.allLayers().size} Ebenen, Blöcke ${d.preservedGlobalBlocks.map { it.key }}, abweichende Pixel $worst")
        assertEquals(0, worst)
        if (System.getenv("PG_PSB_OUT") == null) out.delete()
        // Dieselben Daten als PSD (aus „8B64“-Blöcken werden gewöhnliche): muss sich ebenso lesen lassen
        if (d.width <= PsdWriter.PSD_MAX_SIZE && d.height <= PsdWriter.PSD_MAX_SIZE) {
            val psd = File(out.parentFile, out.nameWithoutExtension + ".psd")
            psd.outputStream().buffered().use { PsdWriter.write(d, it, File(out.parentFile, "psbspool")) }
            val p2 = java.io.RandomAccessFile(psd, "r").use { it.channel.map(java.nio.channels.FileChannel.MapMode.READ_ONLY, 0, it.length()) }.let { PsdReader.read(it) }
            assertEquals(back.preservedGlobalBlocks.map { it.key }, p2.preservedGlobalBlocks.map { it.key })
            assertTrue(p2.preservedGlobalBlocks.none { it.signature == "8B64" })
            if (System.getenv("PG_PSB_OUT") == null) psd.delete()
        }
    }
}
