package de.photographics.core

import de.photographics.core.actions.ActionCodec
import de.photographics.core.actions.ActionCommands
import de.photographics.core.actions.ActionHost
import de.photographics.core.actions.ActionLink
import de.photographics.core.actions.ActionNode
import de.photographics.core.actions.ActionRecorder
import de.photographics.core.actions.ActionRunner
import de.photographics.core.actions.ActionSet
import de.photographics.core.actions.ActionStep
import de.photographics.core.actions.PgAction
import de.photographics.core.doc.Document
import de.photographics.core.doc.PixelLayer
import de.photographics.core.editor.Editor
import de.photographics.core.export.ExportPreset
import de.photographics.core.image.IntRect
import de.photographics.core.image.ResampleMethod
import de.photographics.core.image.TileGrid
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ActionsTest {
    private fun doc(w: Int, h: Int, color: Int = 0xFF336699.toInt()): Document {
        val d = Document(w, h)
        val l = PixelLayer("Hintergrund", TileGrid.fromPixels(w, h, IntArray(w * h) { color }))
        d.root.add(l); d.activeLayer = l
        return d
    }

    /** Merkt sich Exporte statt zu schreiben. */
    private class Host(override val sourceName: String = "bild.psd") : ActionHost {
        val exports = ArrayList<Triple<String, Int, Int>>()
        override fun export(doc: Document, preset: ExportPreset, folder: String, fileName: String) {
            val (w, h) = preset.size(doc.width, doc.height)
            exports += Triple(fileName + preset.suffix + "." + preset.format.ext, w, h)
        }
    }

    @Test
    fun codecRoundTrip() {
        val a = PgAction.empty("Web\tExport = 100 %").append(ActionCommands.create(ActionCommands.IMAGE_SIZE))
            .append(ActionStep(ActionCommands.NEW_LAYER, mapOf("name" to "a=b\n50%"))).copy(color = 3, nonDestructive = true)
        val sets = listOf(ActionSet("Mein Satz", listOf(a)))
        val back = ActionCodec.decode(ActionCodec.encode(sets))
        assertEquals(sets, back)
    }

    @Test
    fun recordsGeneralSteps() {
        val e = Editor(doc(400, 200))
        val rec = ActionRecorder()
        e.recorder = rec
        e.resizeImage(200, 100, ResampleMethod.BICUBIC)
        e.flip(true)
        e.crop(IntRect(50, 0, 150, 100))   // 1:1 aus der Mitte
        e.rotate(true)
        val steps = rec.steps
        assertEquals(listOf(ActionCommands.IMAGE_SIZE, ActionCommands.FLIP, ActionCommands.CROP_ASPECT, ActionCommands.ROTATE), steps.map { it.command })
        // Bildgröße als lange Kante, Zuschnitt als Seitenverhältnis mit Anker Mitte
        assertEquals("longedge", steps[0].str("mode")); assertEquals("200", steps[0].str("value"))
        assertEquals("1", steps[2].str("w")); assertEquals("1", steps[2].str("h")); assertEquals("0.5,0.5", steps[2].str("anchor"))
        // Dieselben Schritte stehen am Protokoll
        assertEquals(steps, e.historySteps())
    }

    @Test
    fun innerOperationsAreNotRecorded() {
        val e = Editor(doc(300, 300))
        val rec = ActionRecorder()
        e.recorder = rec
        e.cropRotated(150.0, 150.0, 100, 100, 10.0)   // nutzt intern rotate/crop
        assertTrue(rec.steps.none { it.command == ActionCommands.CROP_ASPECT })
    }

    @Test
    fun playsChainOnOtherSizesAsOneUndoStep() {
        val a = PgAction.empty("Web")
            .append(ActionStep(ActionCommands.IMAGE_SIZE, mapOf("mode" to "longedge", "value" to "100", "noUpscale" to "1")))
            .append(ActionStep(ActionCommands.CROP_ASPECT, mapOf("w" to "4", "h" to "5", "orient" to "1")))
            .append(ActionStep(ActionCommands.EXPORT, mapOf("preset" to ExportPreset("", de.photographics.core.export.ExportFormat.PNG, 100, 0, 100, true, "_x").encode())))
        val d = doc(400, 200)
        val e = Editor(d)
        val host = Host()
        e.grouped("Aktion") { ActionRunner.run(a, e, host) }
        // Lange Kante 100 → 100×50; 4:5 an Querformat angepasst = 5:4 → 62,5 (gerundet 63)×50
        assertEquals(63, e.doc.width); assertEquals(50, e.doc.height)
        assertEquals(listOf(Triple("bild_x.png", 63, 50)), host.exports)
        assertEquals(1, e.history.entries.size)
        e.undo()
        assertEquals(400, e.doc.width); assertEquals(200, e.doc.height)
        // Kleineres Bild wird nicht vergrößert
        val small = Editor(doc(50, 40))
        ActionRunner.run(a, small, Host())
        assertEquals(50, small.doc.width)
    }

    @Test
    fun graphBranchesConditionsAndMixer() {
        // Quelle → Bedingung Querformat: ja → Export „quer“, nein → Export „hoch“;
        // außerdem Quelle → Spiegeln → Mischer(oben) und Quelle → Mischer(unten) → Ergebnis
        val preset = ExportPreset("", de.photographics.core.export.ExportFormat.JPEG, 90, 0, 50, true, "")
        val nodes = listOf(
            ActionNode(1, ActionStep(ActionCommands.SOURCE)),
            ActionNode(2, ActionStep(ActionCommands.CONDITION, mapOf("test" to "landscape"))),
            ActionNode(3, ActionStep(ActionCommands.EXPORT, mapOf("preset" to preset.encode(), "name" to "quer-{name}"))),
            ActionNode(4, ActionStep(ActionCommands.EXPORT, mapOf("preset" to preset.encode(), "name" to "hoch-{name}"))),
            ActionNode(5, ActionStep(ActionCommands.FLIP, mapOf("dir" to "h"))),
            ActionNode(6, ActionStep(ActionCommands.MIXER, mapOf("blend" to "MULTIPLY", "opacity" to "50"))),
            ActionNode(7, ActionStep(ActionCommands.RESULT)),
        )
        val links = listOf(
            ActionLink(1, 0, 2, 0), ActionLink(2, 0, 3, 0), ActionLink(2, 1, 4, 0),
            ActionLink(1, 0, 5, 0), ActionLink(5, 0, 6, 1), ActionLink(1, 0, 6, 0), ActionLink(6, 0, 7, 0),
        )
        val a = PgAction("Graph", nodes, links)
        assertNull(a.chain())
        val e = Editor(doc(200, 100))
        val host = Host()
        e.grouped("Aktion") { ActionRunner.run(a, e, host) }
        assertEquals(listOf(Triple("quer-bild.jpg", 100, 50)), host.exports)
        // Mischer: zwei Ebenen im offenen Bild, oben Multiplizieren 50 %
        val layers = e.doc.root.children
        assertEquals(2, layers.size)
        assertEquals(de.photographics.core.render.BlendMode.MULTIPLY, layers[1].blendMode)
        assertEquals(0.5f, layers[1].opacity, 1e-4f)
        // Hochformat geht in den Nein-Zweig
        val host2 = Host()
        ActionRunner.run(a, Editor(doc(100, 200)), host2)
        assertEquals("hoch-bild.jpg", host2.exports.single().first)
    }

    @Test
    fun disabledStepsPassThrough() {
        val a = PgAction.empty("x").append(ActionStep(ActionCommands.ROTATE, mapOf("angle" to "90"), enabled = false))
        val e = Editor(doc(30, 10))
        ActionRunner.run(a, e, Host())
        assertEquals(30, e.doc.width)
    }

    @Test
    fun filterStepAndUnknownFilter() {
        val e = Editor(doc(40, 40))
        val a = PgAction.empty("f").append(ActionCommands.filterStep("gaussian-blur", floatArrayOf(2f)))
            .append(ActionStep(ActionCommands.FILTER, mapOf("id" to "gibt-es-nicht")))
        val r = ActionRunner.run(a, e, Host())
        assertEquals(2, r.steps)   // der unbekannte Filter zählt mit, wird aber nur gewarnt
        assertEquals(1, r.warnings.size)
        assertEquals(1, e.history.entries.size)
    }

    @Test
    fun autoToneStretchesChannels() {
        // Graues, kontrastarmes Bild 100..150
        val w = 64; val h = 64
        val px = IntArray(w * h) { i -> val v = 100 + (i % 51); (0xFF shl 24) or (v shl 16) or (v shl 8) or v }
        val d = Document(w, h).also { val l = PixelLayer("B", TileGrid.fromPixels(w, h, px)); it.root.add(l); it.activeLayer = l }
        val lv = ActionCommands.autoLevels(d, perChannel = true, clip = 0f)
        assertNotNull(lv)
        assertEquals(100, lv!!.red!!.inBlack); assertEquals(150, lv.red!!.inWhite)
        assertNull(ActionCommands.autoLevels(doc(8, 8), perChannel = false, clip = 0f)?.takeIf { it.inBlack != 0 || it.inWhite != 255 }?.let { null })
    }

    @Test
    fun appendKeepsResultAtEnd() {
        val a = PgAction.empty("r").append(ActionStep(ActionCommands.RESULT)).append(ActionStep(ActionCommands.FLATTEN))
        assertEquals(listOf(ActionCommands.FLATTEN, ActionCommands.RESULT), a.chain()!!.map { it.step.command })
        assertFalse(a.chain()!!.isEmpty())
    }
}
