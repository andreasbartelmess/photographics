package de.photographics.core

import de.photographics.core.doc.AlphaChannel
import de.photographics.core.doc.ChannelDisplay
import de.photographics.core.doc.Document
import de.photographics.core.doc.PixelLayer
import de.photographics.core.psd.BinaryWriter
import de.photographics.core.psd.PsdImageResource
import de.photographics.core.psd.PsdReader
import de.photographics.core.psd.PsdWriter
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File

/** Bildressourcen, die photographics beim Speichern erhalten muss (Druck, Slices, Zusatzmodule, Kanaloptionen). */
class PsdResourcesTest {
    private fun doc(w: Int = 64, h: Int = 48) = Document(w, h).also { d ->
        d.root.add(PixelLayer("Hintergrund", d.newGrid()))
    }

    @Test
    fun channelNamesOptionsAndIdsSurviveSaving() {
        val d = doc()
        val red = ChannelDisplay(0, 0, 0xFFFF, 0, 0, 75, 0)
        d.channels = listOf(
            AlphaChannel("Haare – Übergang ☃", d.newGrid(), red, 7),
            AlphaChannel("Alpha 2", d.newGrid(), ChannelDisplay.DEFAULT, 9),
        )
        val back = PsdReader.read(PsdWriter.write(d))
        assertEquals(listOf("Haare – Übergang ☃", "Alpha 2"), back.channels.map { it.name })
        assertEquals(listOf(red, ChannelDisplay.DEFAULT), back.channels.map { it.display })
        assertEquals(listOf(7, 9), back.channels.map { it.psdId })
        // Neuer Kanal ohne Kennung: dann keine 1053 (Photoshop vergibt neu), Optionen bleiben
        d.channels = d.channels + AlphaChannel("Neu", d.newGrid())
        val back2 = PsdReader.read(PsdWriter.write(d))
        assertEquals(listOf(0, 0, 0), back2.channels.map { it.psdId })
        assertEquals(red, back2.channels[0].display)
    }

    private fun slicesV6(top: Int, left: Int, bottom: Int, right: Int) = BinaryWriter().also { b ->
        b.i32(6); b.i32(top); b.i32(left); b.i32(bottom); b.i32(right); b.i32(0); b.i32(0)
    }.toByteArray()

    @Test
    fun printAndPluginResourcesPassThroughSlicesOnlyAtSameSize() {
        val d = doc()
        val print = byteArrayOf(0, 1, 0, 0, 1, 0, 0, 0, 0, 1)
        val plugin = "mopt-test".toByteArray()
        d.preservedResources = listOf(
            PsdImageResource(1011, "", print), PsdImageResource(4000, "", plugin),
            PsdImageResource(PsdReader.SLICES, "", slicesV6(0, 0, 48, 64)),
        )
        val back = PsdReader.read(PsdWriter.write(d))
        assertArrayEquals(print, back.preservedResources.first { it.id == 1011 }.data)
        assertArrayEquals(plugin, back.preservedResources.first { it.id == 4000 }.data)
        assertEquals(1, back.preservedResources.count { it.id == PsdReader.SLICES })
        // Andere Bildgröße: Slices passen nicht mehr und entfallen
        back.resizeCanvas(32, 24, 0, 0)
        val small = PsdReader.read(PsdWriter.write(back))
        assertNull(small.preservedResources.firstOrNull { it.id == PsdReader.SLICES })
        assertArrayEquals(print, small.preservedResources.first { it.id == 1011 }.data)
    }

    /** PG_RES_PSD=datei.psd [PG_RES_OUT=ziel.psd]: Photoshop-Datei lesen, speichern, Ressourcen vergleichen. */
    @Test
    fun realFileRoundTrip() {
        val path = System.getenv("PG_RES_PSD") ?: return
        val src = File(path).readBytes()
        val doc = PsdReader.read(src)
        val out = PsdWriter.write(doc)
        System.getenv("PG_RES_OUT")?.let { File(it).writeBytes(out) }
        val back = PsdReader.read(out)
        val before = doc.preservedResources.map { it.id }.sorted()
        val after = back.preservedResources.map { it.id }.sorted()
        println("Ressourcen vorher $before\nnachher $after\nKanäle ${back.channels.map { "${it.name} ${it.display} ${it.psdId}" }}")
        assertEquals(before, after)
        assertEquals(doc.channels.map { it.name to it.display }, back.channels.map { it.name to it.display })
    }

    /** PG_CH_OUT=verzeichnis: Testdateien für Photoshop (Kanäle mit/ohne transparentes Gesamtbild). */
    @Test
    fun channelFixtures() {
        val dir = System.getenv("PG_CH_OUT")?.let { File(it) } ?: return
        for (transparent in listOf(false, true)) {
            val d = Document(200, 100)
            val g = d.newGrid()
            val px = IntArray(200 * 100) { i -> if (transparent && i % 200 < 100) 0 else 0xFF336699.toInt() }
            g.writeRect(de.photographics.core.image.IntRect(0, 0, 200, 100), px)
            d.root.add(PixelLayer("Ebene", g))
            fun mask(x0: Int) = d.newGrid().also { m -> m.writeRect(de.photographics.core.image.IntRect(x0, 0, x0 + 50, 100), IntArray(50 * 100) { -1 }) }
            d.channels = listOf(
                AlphaChannel("Kanal Eins Ä", mask(0), ChannelDisplay(0, 0, 0xFFFF, 0, 0, 75, 0)),
                AlphaChannel("Kanal Zwei", mask(100), ChannelDisplay.DEFAULT),
            )
            File(dir, if (transparent) "kanaele_transparent.psd" else "kanaele_deckend.psd").writeBytes(PsdWriter.write(d))
        }
        // Graustufen 8/16 Bit: Verlauf, halbtransparente Ebene, ein Alphakanal
        for (bits in listOf(8, 16)) {
            val d = Document(256, 64)
            val gm = de.photographics.core.doc.GrayMode(de.photographics.core.color.IccProfiles.grayGamma22)
            d.grayMode = gm; d.colorProfile = gm.rgbEquivalent; d.bitDepth = bits
            val bg = de.photographics.core.image.TileGrid.fromPixels(256, 64, IntArray(256 * 64) { i -> 0xFF000000.toInt() or ((i % 256) * 0x010101) })
            d.root.add(PixelLayer("Verlauf", bg).also { if (bits == 16) it.low = bg.copy() })
            val top = d.newGrid().also { it.writeRect(de.photographics.core.image.IntRect(32, 16, 96, 48), IntArray(64 * 32) { 0x80FFFFFF.toInt() }) }
            d.root.add(PixelLayer("Halb weiß", top).also { if (bits == 16) it.low = top.copy() })
            d.channels = listOf(AlphaChannel("Auswahl", d.newGrid().also { it.writeRect(de.photographics.core.image.IntRect(0, 0, 128, 64), IntArray(128 * 64) { -1 }) }))
            File(dir, "grau$bits.psd").writeBytes(PsdWriter.write(d))
        }
    }
}
