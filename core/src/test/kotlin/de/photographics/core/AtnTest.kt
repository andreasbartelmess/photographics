package de.photographics.core

import de.photographics.core.actions.ActionCommands
import de.photographics.core.actions.ActionSet
import de.photographics.core.actions.ActionStep
import de.photographics.core.actions.Atn
import de.photographics.core.actions.PgAction
import de.photographics.core.adjust.CurvesAdj
import de.photographics.core.adjust.LevelsAdj
import de.photographics.core.adjust.LevelsChannel
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class AtnTest {
    @Test
    fun ourStepsSurviveAtnRoundTrip() {
        val steps = listOf(
            ActionCommands.filterStep("gaussian-blur", floatArrayOf(4.5f)),
            ActionCommands.filterStep("unsharp-mask", floatArrayOf(120f, 1.2f, 3f)),
            ActionStep(ActionCommands.IMAGE_SIZE, mapOf("mode" to "percent", "value" to "50", "method" to "BICUBIC", "noUpscale" to "0")),
            ActionStep(ActionCommands.CANVAS_SIZE, mapOf("mode" to "border", "value" to "20", "anchor" to "0.5,0.5", "color" to "black")),
            ActionStep(ActionCommands.ROTATE, mapOf("angle" to "90")),
            ActionStep(ActionCommands.FLIP, mapOf("dir" to "v")),
            ActionStep(ActionCommands.FLATTEN),
            ActionStep(ActionCommands.SELECT_ALL),
            ActionStep(ActionCommands.GRAYSCALE),
            ActionCommands.adjustStep(LevelsAdj(inBlack = 10, inWhite = 240, gamma = 1.2f, red = LevelsChannel(5, 250))),
            ActionCommands.adjustStep(CurvesAdj(master = listOf(0 to 0, 128 to 150, 255 to 255))),
            ActionStep(ActionCommands.AUTO_CONTRAST),
        )
        val set = ActionSet("Test", listOf(PgAction.empty("Alles").let { a -> steps.fold(a) { acc, s -> acc.append(s) } }))
        val ex = Atn.export(set)
        assertTrue(ex.skipped.toString(), ex.skipped.isEmpty())
        val back = Atn.import(Atn.read(ex.bytes))
        assertTrue(back.unsupported.toString(), back.unsupported.isEmpty())
        val got = back.set.actions.single().chain()!!.map { it.step }
        assertEquals(steps.map { it.command }, got.map { it.command })
        assertEquals("4.5", got[0].str("v0"))
        assertEquals("120", got[1].str("v0")); assertEquals("1.2", got[1].str("v1"))
        assertEquals("20", got[3].str("value")); assertEquals("black", got[3].str("color"))
        assertEquals("v", got[5].str("dir"))
        assertEquals(ActionCommands.adjustment(steps[9]), ActionCommands.adjustment(got[9]))
        assertEquals(ActionCommands.adjustment(steps[10]), ActionCommands.adjustment(got[10]))
    }

    @Test
    fun unknownPhotoshopStepsAreKeptRaw() {
        // Photoshops eigene Aktionsdateien (nicht im Repo): PG_ATN_DIR=<Ordner mit .atn>
        val dir = System.getenv("PG_ATN_DIR")?.let(::File) ?: return
        val files = dir.listFiles { f -> f.extension == "atn" }.orEmpty()
        assertTrue(files.isNotEmpty())
        for (f in files) {
            val bytes = f.readBytes()
            val atn = Atn.read(bytes)
            // Lesen + Schreiben ist verlustfrei
            assertArrayEquals(f.name, bytes, Atn.write(atn))
            val imp = Atn.import(atn)
            println("${f.name}: ${atn.actions.size} Aktionen, ${atn.actions.sumOf { it.events.size }} Schritte, nicht umgesetzt: ${imp.unsupported.size}")
            // Übersetzt und zurück: rohe Photoshop-Schritte bleiben gleich
            val again = Atn.read(Atn.export(imp.set).bytes)
            for ((a, b) in atn.actions.zip(again.actions)) {
                val raw = a.events.filter { Atn.toStep(it) == null }
                val rawBack = b.events.filter { e -> raw.any { it.eventId == e.eventId } }
                assertEquals(raw.map { it.eventId }, rawBack.map { it.eventId })
                for ((x, y) in raw.zip(rawBack)) assertArrayEquals(x.raw ?: ByteArray(0), y.raw ?: ByteArray(0))
            }
        }
    }
}
