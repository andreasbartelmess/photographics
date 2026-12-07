package de.photographics.core.actions

import de.photographics.core.adjust.BlackWhiteAdj
import de.photographics.core.adjust.CurvesAdj
import de.photographics.core.export.ExportFormat
import de.photographics.core.export.ExportPreset
import de.photographics.core.tr

/** Mitgelieferte Aktionen – als Beispiele für Ketten, Verzweigungen, Bedingungen und den Mischer. */
object ActionDefaults {
    private fun export(p: ExportPreset, name: String = "{name}") =
        ActionStep(ActionCommands.EXPORT, mapOf("preset" to p.encode(), "folder" to "", "name" to name))

    fun sets(): List<ActionSet> {
        val web = ExportPreset("", ExportFormat.JPEG, 85, 2048, 100, true, "_web")
        val insta = ExportPreset("", ExportFormat.JPEG, 90, 1080, 100, true, "_insta")
        val full = ExportPreset("", ExportFormat.JPEG, 95, 0, 100, true, "")

        val webExport = PgAction.empty(tr("Web-Export (2048 px)")).append(export(web)).copy(color = 5)

        val instagram = PgAction.empty(tr("Instagram 4:5 mit Rand"))
            .append(ActionStep(ActionCommands.CANVAS_SIZE, mapOf("mode" to "aspect", "w" to "4", "h" to "5", "anchor" to "0.5,0.5", "color" to "white")))
            .append(ActionStep(ActionCommands.CANVAS_SIZE, mapOf("mode" to "percent", "value" to "3", "anchor" to "0.5,0.5", "color" to "white")))
            .append(export(insta)).copy(color = 6)

        val sharpen = PgAction.empty(tr("Für den Bildschirm schärfen"))
            .append(ActionCommands.filterStep("unsharp-mask", floatArrayOf(80f, 0.8f, 2f)))
            .append(ActionStep(ActionCommands.RESULT))

        val bw = PgAction.empty(tr("Schwarzweiß mit Kontrast"))
            .append(ActionCommands.withAdjustment(ActionStep(ActionCommands.ADJUSTMENT_LAYER, mapOf("opacity" to "100", "blend" to "NORMAL")), BlackWhiteAdj()))
            .append(ActionCommands.withAdjustment(ActionStep(ActionCommands.ADJUSTMENT_LAYER, mapOf("opacity" to "100", "blend" to "NORMAL")),
                CurvesAdj(master = listOf(0 to 0, 64 to 52, 192 to 206, 255 to 255))))
            .append(ActionStep(ActionCommands.RESULT)).copy(nonDestructive = true)

        // Orton: weichgezeichnete Kopie im Modus Negativ multiplizieren über dem Original
        val g = PgAction.NODE_GAP
        val orton = PgAction(tr("Orton-Effekt (Glühen)"), listOf(
            ActionNode(1, ActionStep(ActionCommands.SOURCE), 0f, 0f),
            ActionNode(2, ActionCommands.filterStep("gaussian-blur", floatArrayOf(18f)), g, -110f),
            ActionNode(3, ActionStep(ActionCommands.MIXER, mapOf("blend" to "SCREEN", "opacity" to "55", "layers" to "1")), 2 * g, 0f),
            ActionNode(4, ActionStep(ActionCommands.RESULT), 3 * g, 0f),
        ), listOf(ActionLink(1, 0, 2, 0), ActionLink(2, 0, 3, 1), ActionLink(1, 0, 3, 0), ActionLink(3, 0, 4, 0)), color = 3)

        // Stapel: Querformate und Hochformate mit eigenem Namen, zusätzlich immer eine Web-Fassung
        val split = PgAction(tr("Hoch-/Querformat getrennt exportieren"), listOf(
            ActionNode(1, ActionStep(ActionCommands.SOURCE), 0f, 0f),
            ActionNode(2, ActionStep(ActionCommands.CONDITION, mapOf("test" to "landscape")), g, -60f),
            ActionNode(3, export(full, "{name}_quer"), 2 * g, -140f),
            ActionNode(4, export(full, "{name}_hoch"), 2 * g, 20f),
            ActionNode(5, export(web), g, 140f),
        ), listOf(ActionLink(1, 0, 2, 0), ActionLink(2, 0, 3, 0), ActionLink(2, 1, 4, 0), ActionLink(1, 0, 5, 0)), color = 4)

        return listOf(ActionSet(tr("Standardaktionen"), listOf(webExport, instagram, sharpen, bw, orton, split)))
    }
}
