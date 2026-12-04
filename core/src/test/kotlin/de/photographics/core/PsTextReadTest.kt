package de.photographics.core

import de.photographics.core.doc.TextLayer
import de.photographics.core.psd.PsdReader
import de.photographics.core.text.BaselinePosition
import de.photographics.core.text.Caps
import de.photographics.core.text.ParaAlign
import de.photographics.core.text.TextShape
import de.photographics.core.text.TextWarp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Photoshop-Textebenen (in Photoshop 2026 erzeugt, siehe ~/vm-tools/text/make_text.jsx) mit allen Formaten lesen. */
class PsTextReadTest {
    private fun load(name: String) = PsdReader.read(javaClass.getResourceAsStream("/psd/text/$name")!!.readBytes())

    @Test fun readsFormattingRunsShapeAndWarp() {
        val doc = load("text72.psd")
        val layers = doc.allLayers().filterIsInstance<TextLayer>().associateBy { it.name }
        if (System.getenv("PG_DUMP_TEXT") != null) for ((n, l) in layers) {
            println("== $n transform=${l.transform} shape=${l.content.shape} warp=${l.content.warp} aa=${l.content.antiAlias}")
            println("   text=${l.content.rich.text.replace("\n", "⏎")}")
            for (r in l.content.rich.chars) println("   char ${r.length}: ${r.style}")
            for (r in l.content.rich.paras) println("   para: ${r.style.align} first=${r.style.firstLineIndent} before=${r.style.spaceBefore}")
        }
        val punkt = layers.getValue("punkt")
        assertEquals("Hallo Welt AV", punkt.content.rich.text)
        assertEquals(60f, punkt.content.rich.charStyleAt(0).size, 0.01f)
        assertEquals("ArialMT", punkt.content.rich.charStyleAt(0).font)
        // Anker auf der Grundlinie bei (100, 120), wie textItem.position
        assertEquals(100.0, punkt.transform.tx, 0.01); assertEquals(120.0, punkt.transform.ty, 0.01)

        val l = layers.getValue("laeufe").content.rich
        assertEquals("Rot Fett unter klein HOCH weit", l.text)
        assertEquals(0xFFDC1428.toInt(), l.charStyleAt(1).color)
        assertTrue(l.charStyleAt(4).fauxBold)
        // Unterstreichung: Photoshop übernimmt sie beim Anlegen per ActionManager nicht (Datei hat überall false)
        assertEquals(Caps.SMALL, l.charStyleAt(15).caps)
        assertEquals(BaselinePosition.SUPER, l.charStyleAt(21).position)
        assertEquals(200, l.charStyleAt(27).tracking)
        assertEquals(36f, l.charStyleAt(27).size, 0.01f)

        val a = layers.getValue("absatz")
        val box = a.content.shape as TextShape.Box
        assertEquals(450f, box.width, 0.5f); assertEquals(300f, box.height, 0.5f)
        assertEquals(2, a.content.rich.paras.size)
        assertEquals(ParaAlign.JUSTIFY_LEFT, a.content.rich.paraStyleAt(0).align)
        assertEquals(20f, a.content.rich.paraStyleAt(0).firstLineIndent, 0.01f)
        assertEquals(ParaAlign.CENTER, a.content.rich.paraStyleAt(a.content.rich.text.length - 1).align)
        assertEquals(650.0, a.transform.tx, 0.5); assertEquals(330.0, a.transform.ty, 0.5)

        val b = layers.getValue("bogen")
        assertEquals(TextWarp.Style.ARC, b.content.warp.style)
        assertEquals(0.5f, b.content.warp.bend, 0.001f)
        assertEquals("Verkrümmt", b.content.rich.text)
    }
}
