package de.photographics.core

import de.photographics.core.actions.ActionCommands
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ActionSearchTest {
    @Test fun findsFiltersAndAdjustmentsDirectly() {
        val usm = ActionCommands.search("unscharf", hasSource = true).first { it.command == ActionCommands.FILTER }
        val step = ActionCommands.create(usm.command, usm.extra)
        assertEquals(usm.extra["id"], step.str("id"))
        assertTrue(step.params.keys.any { it.startsWith("v") })   // Regler des gewählten Filters mit Standardwerten
        // Umlaute egal, Befehle vor Filtern
        val weich = ActionCommands.search("weichzeichner", hasSource = true)
        assertTrue(weich.isNotEmpty() && weich.all { it.title.lowercase().contains("weichzeichn") })
        val kurven = ActionCommands.search("gradation", hasSource = true).first()
        assertEquals(ActionCommands.ADJUST, kurven.command)
        assertTrue(ActionCommands.search("Bildgroesse".replace("oe", "ö"), true).first().command == ActionCommands.IMAGE_SIZE)
        assertTrue(ActionCommands.search("", true).isEmpty())
        assertTrue(ActionCommands.search("bild", hasSource = true).none { it.command == ActionCommands.SOURCE })
    }
}
