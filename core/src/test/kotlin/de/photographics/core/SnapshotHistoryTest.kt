package de.photographics.core

import de.photographics.core.doc.Document
import de.photographics.core.doc.PixelLayer
import de.photographics.core.editor.Editor
import de.photographics.core.image.IntRect
import de.photographics.core.image.TileGrid
import org.junit.Assert.assertEquals
import org.junit.Test

class SnapshotHistoryTest {
    private fun px(g: TileGrid, x: Int, y: Int) = IntArray(1).also { g.readRect(IntRect(x, y, x + 1, y + 1), it) }[0]

    private fun setup(): Triple<Document, Editor, PixelLayer> {
        val doc = Document(20, 10)
        val l = PixelLayer("Hintergrund", TileGrid.fromPixels(20, 10, IntArray(200) { 0xFF0000FF.toInt() }))
        doc.root.add(l); doc.activeLayer = l
        return Triple(doc, Editor(doc), l)
    }

    @Test
    fun historyLabelsAndJump() {
        val (doc, ed, l) = setup()
        ed.setProps(l, "A") { opacity = 0.5f }
        ed.setProps(l, "B") { opacity = 0.4f }
        ed.setProps(l, "C") { opacity = 0.3f }
        assertEquals(listOf("A", "B", "C"), ed.history.entries)
        // zu „A“ springen = zwei Schritte zurück
        ed.stepHistory(2, 0)
        assertEquals(0.5f, l.opacity, 0f)
        assertEquals(listOf("A"), ed.history.entries)
        assertEquals(listOf("B", "C"), ed.history.redoLabels)
        ed.stepHistory(0, 2)
        assertEquals(0.3f, l.opacity, 0f)
        assertEquals(emptyList<String>(), ed.history.redoLabels)
        assertEquals(20, doc.width)
    }

    @Test
    fun snapshotKeepsStateAndOpensAsDocument() {
        val (doc, ed, l) = setup()
        val s = ed.takeSnapshot("Vorher")
        l.pixels = TileGrid.fromPixels(20, 10, IntArray(200) { 0xFFFF0000.toInt() })
        assertEquals(0xFF0000FF.toInt(), px(s.image, 3, 3))
        val d = ed.snapshotDocument(s)
        assertEquals(20, d.width); assertEquals(10, d.height)
        assertEquals("Vorher", d.root.children.single().name)
        assertEquals(0xFF0000FF.toInt(), px((d.root.children.single() as PixelLayer).pixels, 19, 9))
        ed.deleteSnapshot(s)
        assertEquals(0, ed.snapshots.size)
        assertEquals(20, doc.width)
    }
}
