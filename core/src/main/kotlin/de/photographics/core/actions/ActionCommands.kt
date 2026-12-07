package de.photographics.core.actions

import de.photographics.core.adjust.Adjustment
import de.photographics.core.adjust.AdjustmentType
import de.photographics.core.adjust.LevelsAdj
import de.photographics.core.adjust.LevelsChannel
import de.photographics.core.color.IccProfiles
import de.photographics.core.color.RenderingIntent
import de.photographics.core.doc.Document
import de.photographics.core.doc.PixelLayer
import de.photographics.core.doc.SmartFilter
import de.photographics.core.doc.SmartLayer
import de.photographics.core.editor.Editor
import de.photographics.core.export.ExportFormat
import de.photographics.core.export.ExportPreset
import de.photographics.core.filters.AdjustmentFilter
import de.photographics.core.filters.FilterCatalog
import de.photographics.core.filters.ImageFilter
import de.photographics.core.filters.ParamKind
import de.photographics.core.image.IntRect
import de.photographics.core.image.ResampleMethod
import de.photographics.core.psd.PsdAdjustments
import de.photographics.core.psd.PsdTaggedBlock
import de.photographics.core.render.BlendMode
import de.photographics.core.render.Compositor
import de.photographics.core.tr
import java.util.Base64
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Ein einstellbarer Wert eines Schritts (für die Knoten-Oberfläche). */
class ActionParam(
    val key: String,
    val label: String,
    val kind: Kind,
    val default: String,
    val min: Float = 0f,
    val max: Float = 0f,
    val decimals: Int = 0,
    /** Für [Kind.CHOICE]: gespeicherter Wert → Beschriftung. */
    val choices: List<Pair<String, String>> = emptyList(),
    /** Nur zeigen, wenn diese Bedingung auf den Schritt zutrifft. */
    val visibleIf: ((ActionStep) -> Boolean)? = null,
) {
    enum class Kind { NUMBER, SWITCH, CHOICE, TEXT, FILTER, EXPORT_PRESET, ADJUSTMENT }
}

/** Was der Gastgeber (Android, GNOME, Stapel) für eine Aktion bereitstellt. */
interface ActionHost {
    /** Name des Ausgangsbildes (für Dateinamen). */
    val sourceName: String
    /** Vorschau: Exporte überspringen, nichts schreiben. */
    val preview: Boolean get() = false
    /** Laufende Nummer im Stapel (für {n}). */
    val index: Int get() = 1
    /** Zusammengefügtes Bild schreiben; [folder] = Parameter des Knotens ("" = Standardordner des Gastgebers). */
    fun export(doc: Document, preset: ExportPreset, folder: String, fileName: String)
    /** Hinweis (Schritt übersprungen o. Ä.). */
    fun warn(msg: String) {}
}

/** Fehler eines Schritts, der die Aktion abbricht. */
class ActionException(msg: String) : Exception(msg)

/**
 * Alle Befehle, die Aktionen kennen: Bezeichnung, Ein-/Ausgänge, Regler und die Ausführung auf
 * einem [Editor] (ein Verlaufsschritt je Befehl). Gemeinsam für Android und GNOME.
 */
object ActionCommands {
    const val SOURCE = "source"
    const val RESULT = "result"
    const val FILTER = "filter"
    const val ADJUST = "adjust"
    const val ADJUSTMENT_LAYER = "adjustment-layer"
    const val SMART_FILTER = "smart-filter"
    const val SMART_OBJECT = "smart-object"
    const val IMAGE_SIZE = "image-size"
    const val CANVAS_SIZE = "canvas-size"
    const val CROP_ASPECT = "crop-aspect"
    const val ROTATE = "rotate"
    const val FLIP = "flip"
    const val FLATTEN = "flatten"
    const val DUPLICATE_LAYER = "duplicate-layer"
    const val NEW_LAYER = "new-layer"
    const val SELECT_ALL = "select-all"
    const val DESELECT = "deselect"
    const val INVERT_SELECTION = "invert-selection"
    const val CONVERT_PROFILE = "convert-profile"
    const val GRAYSCALE = "grayscale"
    const val BIT_DEPTH = "bit-depth"
    const val AUTO_TONE = "auto-tone"
    const val AUTO_CONTRAST = "auto-contrast"
    const val EXPORT = "export"
    const val CONDITION = "condition"
    const val MIXER = "mixer"

    /** Befehle, die sich im Knoteneditor hinzufügen lassen, nach Gruppen. */
    val catalog: List<Pair<String, List<String>>> get() = listOf(
        tr("Bild") to listOf(IMAGE_SIZE, CANVAS_SIZE, CROP_ASPECT, ROTATE, FLIP, CONVERT_PROFILE, GRAYSCALE, BIT_DEPTH),
        tr("Korrekturen") to listOf(AUTO_TONE, AUTO_CONTRAST, ADJUST, ADJUSTMENT_LAYER),
        tr("Filter") to listOf(FILTER, SMART_FILTER, SMART_OBJECT),
        tr("Ebenen") to listOf(FLATTEN, DUPLICATE_LAYER, NEW_LAYER, SELECT_ALL, DESELECT, INVERT_SELECTION),
        tr("Ablauf") to listOf(CONDITION, MIXER),
        tr("Ausgabe") to listOf(EXPORT, RESULT),
    )

    /** Treffer der Knotensuche: Befehl plus Startwerte (z. B. ein bestimmter Filter). */
    data class SearchHit(val title: String, val group: String, val command: String, val extra: Map<String, String> = emptyMap())

    /**
     * Knotensuche wie in Blender/Resolve: findet Befehle und – direkt – einzelne Filter und
     * Korrekturen (der Knoten entsteht mit diesem Filter/dieser Korrektur). Groß-/Kleinschreibung
     * und Umlaute egal; Befehle zuerst, dann Wortanfänge vor Treffern mitten im Wort.
     */
    fun search(query: String, hasSource: Boolean): List<SearchHit> {
        fun norm(t: String) = t.lowercase().replace("ä", "a").replace("ö", "o").replace("ü", "u").replace("ß", "ss")
        val q = norm(query.trim())
        if (q.isEmpty()) return emptyList()
        fun score(t: String): Int? { val n = norm(t); val i = n.indexOf(q); return when { i < 0 -> null; i == 0 -> 0; n[i - 1] == ' ' || n[i - 1] == '-' -> 1; else -> 2 } }
        val hits = ArrayList<Pair<Int, SearchHit>>()
        for ((group, cmds) in catalog) for (c in cmds) {
            if (c == SOURCE && hasSource) continue
            (score(title(c)) ?: score(c))?.let { hits += it to SearchHit(title(c), group, c) }
        }
        for (f in FilterCatalog.specs) score(f.label)?.let { hits += it + 10 to SearchHit(f.label, title(FILTER), FILTER, mapOf("id" to f.id)) }
        for (t in AdjustmentType.entries) score(t.label)?.let { hits += it + 20 to SearchHit(t.label, title(ADJUST), ADJUST, mapOf("type" to t.name)) }
        return hits.sortedBy { it.first }.map { it.second }
    }

    fun inputs(s: ActionStep): Int = when (s.command) { SOURCE -> 0; MIXER -> 2; else -> 1 }
    fun outputs(s: ActionStep): Int = when (s.command) { RESULT -> 0; CONDITION -> 2; else -> 1 }

    /** Beschriftung der Ausgänge (nur wo es mehrere gibt). */
    fun outputLabels(s: ActionStep): List<String> = if (s.command == CONDITION) listOf(tr("Ja"), tr("Nein")) else emptyList()
    fun inputLabels(s: ActionStep): List<String> = if (s.command == MIXER) listOf(tr("Unten"), tr("Oben")) else emptyList()

    fun title(command: String): String = when (command) {
        SOURCE -> tr("Bild")
        RESULT -> tr("Ergebnis ins Bild")
        FILTER -> tr("Filter")
        ADJUST -> tr("Korrektur")
        ADJUSTMENT_LAYER -> tr("Einstellungsebene")
        SMART_FILTER -> tr("Smartfilter")
        SMART_OBJECT -> tr("In Smartobjekt konvertieren")
        IMAGE_SIZE -> tr("Bildgröße")
        CANVAS_SIZE -> tr("Arbeitsfläche")
        CROP_ASPECT -> tr("Auf Seitenverhältnis zuschneiden")
        ROTATE -> tr("Drehen")
        FLIP -> tr("Spiegeln")
        FLATTEN -> tr("Auf Hintergrundebene reduzieren")
        DUPLICATE_LAYER -> tr("Ebene duplizieren")
        NEW_LAYER -> tr("Neue Ebene")
        SELECT_ALL -> tr("Alles auswählen")
        DESELECT -> tr("Auswahl aufheben")
        INVERT_SELECTION -> tr("Auswahl umkehren")
        CONVERT_PROFILE -> tr("In Profil umwandeln")
        GRAYSCALE -> tr("Graustufen")
        BIT_DEPTH -> tr("Farbtiefe")
        AUTO_TONE -> tr("Auto-Farbton")
        AUTO_CONTRAST -> tr("Auto-Kontrast")
        EXPORT -> tr("Exportieren")
        CONDITION -> tr("Bedingung")
        MIXER -> tr("Ebenenmischer")
        else -> command
    }

    /** Name des Schritts (Filter und Korrekturen mit ihrem eigenen Namen). */
    fun label(s: ActionStep): String = when (s.command) {
        FILTER, SMART_FILTER -> FilterCatalog.byId(s.str("id"))?.label?.let { if (s.command == SMART_FILTER) tr("Smartfilter: {0}", it) else it } ?: title(s.command)
        ADJUST, ADJUSTMENT_LAYER -> adjustmentType(s)?.label?.let { if (s.command == ADJUSTMENT_LAYER) tr("Einstellungsebene: {0}", it) else it } ?: title(s.command)
        else -> title(s.command)
    }

    /** Knotentitel: Filter und Korrekturen mit eigenem Namen, ohne Vorspann. */
    fun nodeTitle(s: ActionStep): String = when (s.command) {
        FILTER, SMART_FILTER -> FilterCatalog.byId(s.str("id"))?.label ?: title(s.command)
        ADJUST, ADJUSTMENT_LAYER -> adjustmentType(s)?.label ?: title(s.command)
        else -> title(s.command)
    }

    /** Knapp für Listen („Arbeitsfläche 4 : 5“, „Unscharf maskieren“, „JPEG · 1080 px“). */
    fun brief(s: ActionStep): String = when (s.command) {
        FILTER, ADJUST -> label(s)
        SMART_FILTER, ADJUSTMENT_LAYER -> label(s)
        EXPORT, CONDITION, MIXER -> title(s.command) + " (" + summary(s) + ")"
        else -> summary(s).takeIf { it.isNotBlank() }?.let { title(s.command) + " " + it } ?: title(s.command)
    }

    private fun num(v: Float, dec: Int = 1): String = if (v == v.roundToInt().toFloat()) v.roundToInt().toString() else String.format(Locale.getDefault(), "%.${dec}f", v)

    /** Werte kurz („lange Kante 2048 px“, „Radius 4 px“). */
    fun summary(s: ActionStep): String = when (s.command) {
        FILTER, SMART_FILTER -> FilterCatalog.byId(s.str("id"))?.let { spec ->
            spec.params.withIndex().take(3).joinToString(" · ") { (i, p) ->
                val v = s.num("v$i", p.default)
                when (p.kind) {
                    ParamKind.SWITCH -> p.label + (if (v >= 0.5f) " ✓" else " –")
                    ParamKind.CHOICE -> p.choices.getOrNull(v.roundToInt()) ?: ""
                    else -> p.label.substringBefore(" (") + " " + num(v)
                }
            }
        } ?: tr("Unbekannter Filter „{0}“", s.str("id"))
        IMAGE_SIZE -> when (s.str("mode", "longedge")) {
            "longedge" -> tr("Lange Kante {0} px", s.int("value", 2048))
            "shortedge" -> tr("Kurze Kante {0} px", s.int("value", 1080))
            "percent" -> tr("{0} %", num(s.num("value", 50f)))
            "width" -> tr("Breite {0} px", s.int("value", 1920))
            "height" -> tr("Höhe {0} px", s.int("value", 1080))
            else -> "${s.int("w", 1000)} × ${s.int("h", 1000)} px"
        } + if (s.bool("noUpscale", true)) "" else " · " + tr("auch vergrößern")
        CANVAS_SIZE -> when (s.str("mode", "border")) {
            "border" -> tr("Rand {0} px", s.int("value", 40))
            "percent" -> tr("Rand {0} %", num(s.num("value", 5f)))
            "aspect" -> tr("Auf {0} : {1} erweitern", num(s.num("w", 4f)), num(s.num("h", 5f)))
            else -> "${s.int("w", 1000)} × ${s.int("h", 1000)} px"
        }
        CROP_ASPECT -> "${num(s.num("w", 4f))} : ${num(s.num("h", 5f))}" + if (s.bool("orient", true)) " · " + tr("an Ausrichtung anpassen") else ""
        ROTATE -> tr("{0}°", num(s.num("angle", 90f)))
        FLIP -> if (s.str("dir", "h") == "h") tr("Horizontal") else tr("Vertikal")
        NEW_LAYER -> s.str("name")
        CONVERT_PROFILE -> profileBuiltin(s)?.label ?: s.str("profile")
        BIT_DEPTH -> tr("{0} Bit", s.int("depth", 8))
        EXPORT -> preset(s).let { p -> p.format.label + " · " + (if (p.longEdge > 0) tr("{0} px", p.longEdge) else tr("{0} %", p.percent)) + p.suffix.takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty() + (if (s.str("folder").isNotBlank()) " · " + s.str("folder").substringAfterLast('/') else "") }
        CONDITION -> conditionText(s)
        MIXER -> BlendMode.entries.firstOrNull { it.name == s.str("blend", "NORMAL") }?.label.orEmpty() + " · " + num(s.num("opacity", 100f)) + " %"
        ADJUSTMENT_LAYER -> tr("Einstellungsebene · {0} %", num(s.num("opacity", 100f)))
        SMART_OBJECT, SOURCE -> ""
        RESULT -> tr("wird zum offenen Bild")
        else -> ""
    }

    // ------------------------------------------------------------ Regler

    private val anchorChoices get() = listOf(
        "0,0" to tr("Oben links"), "0.5,0" to tr("Oben"), "1,0" to tr("Oben rechts"),
        "0,0.5" to tr("Links"), "0.5,0.5" to tr("Mitte"), "1,0.5" to tr("Rechts"),
        "0,1" to tr("Unten links"), "0.5,1" to tr("Unten"), "1,1" to tr("Unten rechts"),
    )

    private val conditionTests get() = listOf(
        "landscape" to tr("Querformat"), "portrait" to tr("Hochformat"), "square" to tr("Quadratisch"),
        "longer" to tr("Lange Kante größer als"), "shorter" to tr("Lange Kante kleiner als"),
        "alpha" to tr("Hat Transparenz"), "gray" to tr("Graustufenbild"), "name" to tr("Dateiname enthält"),
    )

    fun conditionText(s: ActionStep): String {
        val t = s.str("test", "landscape")
        val lbl = conditionTests.firstOrNull { it.first == t }?.second ?: t
        return when (t) { "longer", "shorter" -> "$lbl ${s.int("value", 2000)} px"; "name" -> "$lbl „${s.str("text")}“"; else -> lbl }
    }

    fun params(s: ActionStep): List<ActionParam> = when (s.command) {
        FILTER, SMART_FILTER -> listOf(ActionParam("id", tr("Filter"), ActionParam.Kind.FILTER, "gaussian-blur")) +
            (FilterCatalog.byId(s.str("id"))?.params?.mapIndexed { i, p ->
                when (p.kind) {
                    ParamKind.SWITCH -> ActionParam("v$i", p.label, ActionParam.Kind.SWITCH, ActionStep.fmt(p.default))
                    ParamKind.CHOICE -> ActionParam("v$i", p.label, ActionParam.Kind.CHOICE, ActionStep.fmt(p.default), choices = p.choices.mapIndexed { k, c -> k.toString() to c })
                    else -> ActionParam("v$i", p.label, ActionParam.Kind.NUMBER, ActionStep.fmt(p.default), p.min, p.max, p.decimals)
                }
            } ?: emptyList())
        ADJUST -> listOf(ActionParam("type", tr("Korrektur"), ActionParam.Kind.ADJUSTMENT, AdjustmentType.CURVES.name))
        ADJUSTMENT_LAYER -> listOf(
            ActionParam("type", tr("Korrektur"), ActionParam.Kind.ADJUSTMENT, AdjustmentType.CURVES.name),
            ActionParam("opacity", tr("Deckkraft (%)"), ActionParam.Kind.NUMBER, "100", 0f, 100f),
            ActionParam("blend", tr("Modus"), ActionParam.Kind.CHOICE, "NORMAL", choices = BlendMode.entries.map { it.name to it.label }),
        )
        IMAGE_SIZE -> listOf(
            ActionParam("mode", tr("Größe nach"), ActionParam.Kind.CHOICE, "longedge", choices = listOf(
                "longedge" to tr("Lange Kante"), "shortedge" to tr("Kurze Kante"), "width" to tr("Breite"), "height" to tr("Höhe"),
                "percent" to tr("Prozent"), "exact" to tr("Breite × Höhe"))),
            ActionParam("value", tr("Pixel"), ActionParam.Kind.NUMBER, "2048", 1f, 60000f, visibleIf = { it.str("mode", "longedge") in setOf("longedge", "shortedge", "width", "height") }),
            ActionParam("value", tr("Prozent"), ActionParam.Kind.NUMBER, "50", 1f, 1000f, 1, visibleIf = { it.str("mode") == "percent" }),
            ActionParam("w", tr("Breite (px)"), ActionParam.Kind.NUMBER, "1920", 1f, 60000f, visibleIf = { it.str("mode") == "exact" }),
            ActionParam("h", tr("Höhe (px)"), ActionParam.Kind.NUMBER, "1080", 1f, 60000f, visibleIf = { it.str("mode") == "exact" }),
            ActionParam("noUpscale", tr("Nie vergrößern"), ActionParam.Kind.SWITCH, "1"),
            ActionParam("method", tr("Interpolation"), ActionParam.Kind.CHOICE, ResampleMethod.BICUBIC.name, choices = ResampleMethod.entries.map { it.name to it.label }),
        )
        CANVAS_SIZE -> listOf(
            ActionParam("mode", tr("Erweitern um"), ActionParam.Kind.CHOICE, "border", choices = listOf(
                "border" to tr("Rand in Pixel"), "percent" to tr("Rand in Prozent"), "aspect" to tr("Seitenverhältnis"), "exact" to tr("Feste Größe"))),
            ActionParam("value", tr("Rand (px)"), ActionParam.Kind.NUMBER, "40", 0f, 20000f, visibleIf = { it.str("mode", "border") == "border" }),
            ActionParam("value", tr("Rand (% der langen Kante)"), ActionParam.Kind.NUMBER, "5", 0f, 100f, 1, visibleIf = { it.str("mode") == "percent" }),
            ActionParam("w", tr("Breite (px)"), ActionParam.Kind.NUMBER, "2000", 1f, 60000f, visibleIf = { it.str("mode") == "exact" }),
            ActionParam("h", tr("Höhe (px)"), ActionParam.Kind.NUMBER, "2000", 1f, 60000f, visibleIf = { it.str("mode") == "exact" }),
            ActionParam("w", tr("Breite"), ActionParam.Kind.NUMBER, "4", 0.1f, 100f, 1, visibleIf = { it.str("mode") == "aspect" }),
            ActionParam("h", tr("Höhe"), ActionParam.Kind.NUMBER, "5", 0.1f, 100f, 1, visibleIf = { it.str("mode") == "aspect" }),
            ActionParam("anchor", tr("Anker"), ActionParam.Kind.CHOICE, "0.5,0.5", choices = anchorChoices),
            ActionParam("color", tr("Farbe"), ActionParam.Kind.CHOICE, "white", choices = listOf("white" to tr("Weiß"), "black" to tr("Schwarz"), "transparent" to tr("Transparent"))),
        )
        CROP_ASPECT -> listOf(
            ActionParam("w", tr("Breite"), ActionParam.Kind.NUMBER, "4", 0.1f, 100f, 1),
            ActionParam("h", tr("Höhe"), ActionParam.Kind.NUMBER, "5", 0.1f, 100f, 1),
            ActionParam("orient", tr("An Ausrichtung anpassen"), ActionParam.Kind.SWITCH, "1"),
            ActionParam("anchor", tr("Anker"), ActionParam.Kind.CHOICE, "0.5,0.5", choices = anchorChoices),
        )
        ROTATE -> listOf(ActionParam("angle", tr("Winkel (°, im Uhrzeigersinn)"), ActionParam.Kind.NUMBER, "90", -359.9f, 359.9f, 1))
        FLIP -> listOf(ActionParam("dir", tr("Richtung"), ActionParam.Kind.CHOICE, "h", choices = listOf("h" to tr("Horizontal"), "v" to tr("Vertikal"))))
        NEW_LAYER -> listOf(ActionParam("name", tr("Name"), ActionParam.Kind.TEXT, ""))
        CONVERT_PROFILE -> listOf(
            ActionParam("profile", tr("Zielprofil"), ActionParam.Kind.CHOICE, IccProfiles.Builtin.SRGB.name, choices = IccProfiles.Builtin.entries.map { it.name to it.label }),
            ActionParam("intent", tr("Rendering Intent"), ActionParam.Kind.CHOICE, RenderingIntent.RELATIVE.name, choices = RenderingIntent.entries.map { it.name to it.label }),
            ActionParam("bpc", tr("Tiefenkompensierung"), ActionParam.Kind.SWITCH, "1"),
        )
        BIT_DEPTH -> listOf(ActionParam("depth", tr("Farbtiefe"), ActionParam.Kind.CHOICE, "8", choices = listOf("8" to tr("8 Bit"), "16" to tr("16 Bit"))))
        AUTO_TONE, AUTO_CONTRAST -> listOf(ActionParam("clip", tr("Beschneiden (%)"), ActionParam.Kind.NUMBER, "0.1", 0f, 9.9f, 2))
        EXPORT -> listOf(
            ActionParam("preset", tr("Vorgabe"), ActionParam.Kind.EXPORT_PRESET, defaultPreset.encode()),
            ActionParam("folder", tr("Ordner (leer = neben dem Bild)"), ActionParam.Kind.TEXT, ""),
            ActionParam("name", tr("Dateiname"), ActionParam.Kind.TEXT, "{name}"),
        )
        CONDITION -> listOf(
            ActionParam("test", tr("Wenn"), ActionParam.Kind.CHOICE, "landscape", choices = conditionTests),
            ActionParam("value", tr("Pixel"), ActionParam.Kind.NUMBER, "2000", 1f, 60000f, visibleIf = { it.str("test") in setOf("longer", "shorter") }),
            ActionParam("text", tr("Text"), ActionParam.Kind.TEXT, "", visibleIf = { it.str("test") == "name" }),
        )
        MIXER -> listOf(
            ActionParam("blend", tr("Modus (oben)"), ActionParam.Kind.CHOICE, "NORMAL", choices = BlendMode.entries.map { it.name to it.label }),
            ActionParam("opacity", tr("Deckkraft oben (%)"), ActionParam.Kind.NUMBER, "100", 0f, 100f),
            ActionParam("layers", tr("Als Ebenen behalten"), ActionParam.Kind.SWITCH, "1"),
        )
        else -> emptyList()
    }

    /** Neuer Schritt mit allen Standardwerten. */
    fun create(command: String, extra: Map<String, String> = emptyMap()): ActionStep {
        var s = ActionStep(command, extra)
        // Zweimal: die Regler eines Filters hängen vom gewählten Filter ab
        repeat(2) { for (p in params(s)) if (p.key !in s.params && (p.visibleIf?.invoke(s) != false)) s = s.copy(params = s.params + (p.key to p.default)) }
        if (command == ADJUST || command == ADJUSTMENT_LAYER) s = withAdjustment(s, AdjustmentType.valueOf(s.str("type", AdjustmentType.CURVES.name)).createDefault())
        return s
    }

    /** Beim Wechsel eines Auswahlwerts: Werte, die zum neuen Stand gehören, auf Standard setzen. */
    fun reset(s: ActionStep, changedKey: String): ActionStep {
        if ((s.command == FILTER || s.command == SMART_FILTER) && changedKey == "id")
            return create(s.command, mapOf("id" to s.str("id"))).copy(enabled = s.enabled, dialog = s.dialog)
        if ((s.command == ADJUST || s.command == ADJUSTMENT_LAYER) && changedKey == "type")
            return withAdjustment(s, AdjustmentType.valueOf(s.str("type")).createDefault())
        if (changedKey == "mode" || changedKey == "test") {
            var r = s.copy(params = s.params - "value" - "w" - "h")
            for (p in params(r)) if (p.key in setOf("value", "w", "h") && p.visibleIf?.invoke(r) != false) r = r.with(p.key, p.default)
            return r
        }
        return s
    }

    // ------------------------------------------------------------ Korrekturen (ganze Daten)

    fun adjustmentType(s: ActionStep): AdjustmentType? = AdjustmentType.entries.firstOrNull { it.name == s.str("type") }

    /** Korrektur mit allen Daten (Kurvenpunkte, Kanäle …) über das PSD-Format. */
    fun adjustment(s: ActionStep): Adjustment? {
        val data = s.str("data")
        val fromData = if (data.isNotEmpty()) runCatching {
            val blocks = data.split(';').filter { it.contains(':') }.associate { part ->
                val k = part.substringBefore(':')
                k to PsdTaggedBlock("8BIM", k, Base64.getDecoder().decode(part.substringAfter(':')))
            }
            PsdAdjustments.read(blocks)
        }.getOrNull() else null
        return fromData ?: adjustmentType(s)?.createDefault()
    }

    fun withAdjustment(s: ActionStep, a: Adjustment): ActionStep {
        val data = runCatching { PsdAdjustments.write(a).joinToString(";") { (k, b) -> k + ":" + Base64.getEncoder().encodeToString(b) } }.getOrDefault("")
        return s.copy(params = s.params + mapOf("type" to a.type.name, "data" to data))
    }

    // ------------------------------------------------------------ Export

    val defaultPreset: ExportPreset get() = ExportPreset("", ExportFormat.JPEG, 90, 2048, 100, true, "_web")

    fun preset(s: ActionStep): ExportPreset = ExportPreset.decode(s.str("preset")) ?: ExportPreset.decode(s.str("preset").replace("\\t", "\t")) ?: defaultPreset

    /** Dateiname ohne Endung: {name}, {n}, {w}, {h}, {date}. */
    fun fileName(s: ActionStep, doc: Document, host: ActionHost): String {
        val date = java.time.LocalDate.now().toString()
        val base = host.sourceName.substringBeforeLast('.').ifBlank { tr("Unbenannt") }
        val pattern = s.str("name", "{name}").ifBlank { "{name}" }
        val name = pattern.replace("{name}", base).replace("{n}", host.index.toString().padStart(3, '0'))
            .replace("{w}", doc.width.toString()).replace("{h}", doc.height.toString()).replace("{date}", date)
        // Keine Pfadtrenner aus Vorlagen
        return name.replace('/', '_').replace('\\', '_')
    }

    // ------------------------------------------------------------ Ausführen

    /** Bedingung für [doc] prüfen. */
    fun test(s: ActionStep, doc: Document, host: ActionHost): Boolean {
        val long = max(doc.width, doc.height)
        return when (s.str("test", "landscape")) {
            "landscape" -> doc.width > doc.height
            "portrait" -> doc.height > doc.width
            "square" -> doc.width == doc.height
            "longer" -> long > s.int("value", 2000)
            "shorter" -> long < s.int("value", 2000)
            "gray" -> doc.grayMode != null
            "name" -> s.str("text").isNotEmpty() && host.sourceName.contains(s.str("text"), ignoreCase = true)
            "alpha" -> hasTransparency(doc)
            else -> false
        }
    }

    private fun hasTransparency(doc: Document): Boolean {
        val step = max(1, max(doc.width, doc.height) / 512)
        val w = (doc.width + step - 1) / step; val h = (doc.height + step - 1) / step
        Compositor.prepare(doc, step)
        val px = Compositor.renderArgbSampled(doc, IntRect(0, 0, w, h), step)
        return px.any { (it ushr 24) < 255 }
    }

    private fun anchor(s: ActionStep): Pair<Float, Float> = s.str("anchor", "0.5,0.5").split(',').let { (it.getOrNull(0)?.toFloatOrNull() ?: 0.5f) to (it.getOrNull(1)?.toFloatOrNull() ?: 0.5f) }

    private fun profileBuiltin(s: ActionStep) = IccProfiles.Builtin.entries.firstOrNull { it.name == s.str("profile") }

    /** Filterwerte eines Schritts in Reglerreihenfolge. */
    fun filterValues(s: ActionStep): FloatArray? {
        val spec = FilterCatalog.byId(s.str("id")) ?: return null
        return FloatArray(spec.params.size) { i -> s.num("v$i", spec.params[i].default) }
    }

    /** Filter direkt auf die aktive Pixelebene (wie Photoshop: sonst Fehler). */
    private fun applyFilter(e: Editor, f: ImageFilter, label: String) {
        val (tx, _) = e.previewFilter(f) ?: throw ActionException(tr("„{0}“ braucht eine aktive Pixelebene.", label))
        e.commitFilter(tx, label)
    }

    /** Einen Schritt auf [e] ausführen (nicht für Bedingung und Mischer, siehe [ActionRunner]). */
    fun execute(s: ActionStep, e: Editor, host: ActionHost, nonDestructive: Boolean = false) {
        val doc = e.doc
        when (s.command) {
            SOURCE, RESULT -> {}
            FILTER -> {
                val spec = FilterCatalog.byId(s.str("id")) ?: run { host.warn(tr("Unbekannter Filter „{0}“ übersprungen.", s.str("id"))); return }
                val v = filterValues(s)!!
                val active = doc.activeLayer
                if (nonDestructive || active is SmartLayer) {
                    smartFilter(e, SmartFilter.of(spec.id, v), spec.label)
                } else applyFilter(e, spec.build(v), spec.label)
            }
            SMART_FILTER -> {
                val spec = FilterCatalog.byId(s.str("id")) ?: run { host.warn(tr("Unbekannter Filter „{0}“ übersprungen.", s.str("id"))); return }
                smartFilter(e, SmartFilter.of(spec.id, filterValues(s)!!), spec.label)
            }
            SMART_OBJECT -> {
                val l = doc.activeLayer as? PixelLayer ?: return
                e.convertToSmartObject(l)
            }
            ADJUST -> {
                val a = adjustment(s) ?: return
                if (nonDestructive) e.addAdjustmentLayer(a) else applyFilter(e, AdjustmentFilter(a), a.label)
            }
            ADJUSTMENT_LAYER -> {
                val a = adjustment(s) ?: return
                val l = e.addAdjustmentLayer(a)
                val op = (s.num("opacity", 100f) / 100f).coerceIn(0f, 1f)
                val blend = BlendMode.entries.firstOrNull { it.name == s.str("blend") } ?: BlendMode.NORMAL
                if (op < 1f || blend != BlendMode.NORMAL) { l.opacity = op; l.blendMode = blend }
            }
            IMAGE_SIZE -> {
                val w = doc.width; val h = doc.height
                val noUp = s.bool("noUpscale", true)
                val (nw, nh) = when (s.str("mode", "longedge")) {
                    "exact" -> s.int("w", w) to s.int("h", h)
                    else -> {
                        val k = when (s.str("mode", "longedge")) {
                            "longedge" -> s.num("value", 2048f) / max(w, h)
                            "shortedge" -> s.num("value", 1080f) / min(w, h)
                            "width" -> s.num("value", 1920f) / w
                            "height" -> s.num("value", 1080f) / h
                            else -> s.num("value", 50f) / 100f
                        }.toDouble()
                        max(1, (w * k).roundToInt()) to max(1, (h * k).roundToInt())
                    }
                }
                if (noUp && (nw > w || nh > h)) return
                val m = ResampleMethod.entries.firstOrNull { it.name == s.str("method") } ?: ResampleMethod.BICUBIC
                e.resizeImage(nw, nh, m)
            }
            CANVAS_SIZE -> {
                val (ax, ay) = anchor(s)
                val (nw, nh) = when (s.str("mode", "border")) {
                    "exact" -> s.int("w", doc.width) to s.int("h", doc.height)
                    "percent" -> { val b = (max(doc.width, doc.height) * s.num("value", 5f) / 100f).roundToInt(); doc.width + 2 * b to doc.height + 2 * b }
                    "aspect" -> {
                        val r = s.num("w", 4f) / s.num("h", 5f).coerceAtLeast(0.01f)
                        if (doc.width.toFloat() / doc.height < r) max(doc.width, (doc.height * r).roundToInt()) to doc.height
                        else doc.width to max(doc.height, (doc.width / r).roundToInt())
                    }
                    else -> { val b = s.int("value", 40); doc.width + 2 * b to doc.height + 2 * b }
                }
                val color = when (s.str("color", "white")) { "black" -> 0xFF000000.toInt(); "transparent" -> 0; else -> 0xFFFFFFFF.toInt() }
                e.resizeCanvas(nw, nh, ax, ay, color)
            }
            CROP_ASPECT -> {
                var rw = s.num("w", 4f); var rh = s.num("h", 5f)
                if (rw <= 0f || rh <= 0f) return
                // 4:5 wird bei einem Querformat zu 5:4 (sonst fiele das halbe Bild weg)
                if (s.bool("orient", true) && (rw > rh) != (doc.width > doc.height) && rw != rh && doc.width != doc.height) { val t = rw; rw = rh; rh = t }
                val target = rw / rh
                val cw: Int; val ch: Int
                if (doc.width.toFloat() / doc.height > target) { ch = doc.height; cw = max(1, (doc.height * target).roundToInt()) }
                else { cw = doc.width; ch = max(1, (doc.width / target).roundToInt()) }
                if (cw == doc.width && ch == doc.height) return
                val (ax, ay) = anchor(s)
                val x = ((doc.width - cw) * ax).roundToInt(); val y = ((doc.height - ch) * ay).roundToInt()
                e.crop(IntRect(x, y, x + cw, y + ch))
            }
            ROTATE -> {
                val a = s.num("angle", 90f)
                val norm = ((a % 360f) + 360f) % 360f
                when {
                    norm == 90f -> e.rotate(true)
                    norm == 270f -> e.rotate(false)
                    norm == 180f -> { e.grouped(tr("Drehen")) { e.rotate(true); e.rotate(true) } }
                    norm != 0f -> e.rotateArbitrary(a.toDouble())
                }
            }
            FLIP -> e.flip(s.str("dir", "h") == "h")
            FLATTEN -> e.flatten()
            DUPLICATE_LAYER -> e.duplicateLayer()
            NEW_LAYER -> if (s.str("name").isNotBlank()) e.addLayer(s.str("name")) else e.addLayer()
            SELECT_ALL -> e.selectAll()
            DESELECT -> e.deselect()
            INVERT_SELECTION -> e.invertSelection()
            CONVERT_PROFILE -> {
                val p = profileBuiltin(s) ?: return
                if (doc.grayMode != null) { host.warn(tr("„In Profil umwandeln“ übersprungen: Graustufenbild.")); return }
                e.convertToProfile(p.profile, RenderingIntent.entries.firstOrNull { it.name == s.str("intent") } ?: RenderingIntent.RELATIVE, s.bool("bpc", true))
            }
            GRAYSCALE -> if (doc.grayMode == null) e.convertToGrayscale(null, RenderingIntent.RELATIVE, true)
            BIT_DEPTH -> e.setBitDepth(s.int("depth", 8))
            AUTO_TONE, AUTO_CONTRAST -> {
                val a = autoLevels(doc, s.command == AUTO_TONE, s.num("clip", 0.1f) / 100f) ?: return
                if (nonDestructive) e.addAdjustmentLayer(a) else applyFilter(e, AdjustmentFilter(a), title(s.command))
            }
            EXPORT -> if (!host.preview) host.export(doc, preset(s), s.str("folder"), fileName(s, doc, host))
            else -> host.warn(tr("Unbekannter Schritt „{0}“ übersprungen.", s.command))
        }
    }

    /** Filter als Smartfilter: aktive Pixelebene vorher in ein Smartobjekt umwandeln. */
    private fun smartFilter(e: Editor, f: SmartFilter, label: String) {
        val l = when (val a = e.doc.activeLayer) {
            is SmartLayer -> a
            is PixelLayer -> e.convertToSmartObject(a)
            else -> null
        } ?: throw ActionException(tr("„{0}“ braucht eine aktive Pixelebene oder ein Smartobjekt.", label))
        e.addSmartFilter(l, f)
    }

    // ------------------------------------------------------------ Aufzeichnen
    // Konkrete Bearbeitungen als allgemeine Schritte, damit eine Aktion auch zu anderen Bildern passt

    /** Bildgröße: bei gleichem Seitenverhältnis als „lange Kante“, sonst feste Größe. */
    fun recordImageSize(w: Int, h: Int, nw: Int, nh: Int, method: ResampleMethod): ActionStep {
        val sameAspect = kotlin.math.abs(nw.toDouble() / nh - w.toDouble() / h) < 1.5 / min(nw, nh)
        val base = if (sameAspect) mapOf("mode" to "longedge", "value" to max(nw, nh).toString(), "noUpscale" to "0")
            else mapOf("mode" to "exact", "w" to nw.toString(), "h" to nh.toString(), "noUpscale" to "0")
        return ActionStep(IMAGE_SIZE, base + ("method" to method.name))
    }

    /** Arbeitsfläche: rundum gleich erweitert = Rand in Pixel, sonst feste Größe mit Anker. */
    fun recordCanvasSize(w: Int, h: Int, nw: Int, nh: Int, ax: Float, ay: Float, color: Int?): ActionStep {
        val c = when { color == null || (color ushr 24) == 0 -> "transparent"; (color and 0xFFFFFF) == 0 -> "black"; else -> "white" }
        val dw = nw - w; val dh = nh - h
        val border = dw == dh && dw > 0 && dw % 2 == 0 && ax == 0.5f && ay == 0.5f
        val p = if (border) mapOf("mode" to "border", "value" to (dw / 2).toString())
            else mapOf("mode" to "exact", "w" to nw.toString(), "h" to nh.toString())
        return ActionStep(CANVAS_SIZE, p + mapOf("anchor" to "${ActionStep.fmt(ax)},${ActionStep.fmt(ay)}", "color" to c))
    }

    /** Zuschneiden: Seitenverhältnis und Lage des Ausschnitts (passt so zu jeder Bildgröße). */
    fun recordCrop(w: Int, h: Int, r: IntRect): ActionStep {
        val ax = if (w - r.width <= 0) 0.5f else (r.left.toFloat() / (w - r.width)).coerceIn(0f, 1f)
        val ay = if (h - r.height <= 0) 0.5f else (r.top.toFloat() / (h - r.height)).coerceIn(0f, 1f)
        fun q(v: Float) = (kotlin.math.round(v * 2) / 2).coerceIn(0f, 1f)   // 0, ½, 1 wie die Ankerpunkte
        val g = gcd(r.width, r.height).coerceAtLeast(1)
        var rw = r.width / g; var rh = r.height / g
        // Krumme Verhältnisse (1517:1012) auf eine Nachkommastelle kürzen
        if (max(rw, rh) > 50) { rh = 10; rw = (r.width * 10f / r.height).roundToInt() }
        return ActionStep(CROP_ASPECT, mapOf("w" to rw.toString(), "h" to rh.toString(), "orient" to "0", "anchor" to "${ActionStep.fmt(q(ax))},${ActionStep.fmt(q(ay))}"))
    }

    private tailrec fun gcd(a: Int, b: Int): Int = if (b == 0) a else gcd(b, a % b)

    /** Profilumwandlung – nur in mitgelieferte Profile lässt sie sich als Schritt speichern. */
    fun recordConvert(p: de.photographics.core.color.IccProfile, intent: RenderingIntent, bpc: Boolean): ActionStep? {
        val b = IccProfiles.Builtin.entries.firstOrNull { it.profile.bytes.contentEquals(p.bytes) || it.profile.description == p.description } ?: return null
        return ActionStep(CONVERT_PROFILE, mapOf("profile" to b.name, "intent" to intent.name, "bpc" to ActionStep.fmt(bpc)))
    }

    fun adjustmentLayerStep(l: de.photographics.core.doc.AdjustmentLayer): ActionStep =
        withAdjustment(ActionStep(ADJUSTMENT_LAYER, mapOf("opacity" to ActionStep.fmt(l.opacity * 100f), "blend" to l.blendMode.name)), l.adjustment)

    /** Schritt für einen angewendeten Filter aus dem Katalog. */
    fun filterStep(id: String, values: FloatArray): ActionStep =
        ActionStep(FILTER, mapOf("id" to id) + values.mapIndexed { i, v -> "v$i" to ActionStep.fmt(v) })

    /** Schritt für einen neuen Smartfilter (Filtergalerie-Stapel lassen sich nicht abbilden). */
    fun smartFilterStep(f: SmartFilter): ActionStep? = if (f.gallery != null) null
        else ActionStep(SMART_FILTER, mapOf("id" to f.filterId) + f.values.mapIndexed { i, v -> "v$i" to ActionStep.fmt(v) })

    /** Schritt für eine direkt angewendete Korrektur (mit allen Daten). */
    fun adjustStep(a: Adjustment): ActionStep = withAdjustment(ActionStep(ADJUST), a)

    /**
     * Tonwertkorrektur wie Photoshops „Auto-Farbton“ (je Kanal) bzw. „Auto-Kontrast“ (alle Kanäle
     * gemeinsam): die dunkelsten und hellsten [clip] Anteile werden auf Schwarz und Weiß gelegt.
     */
    fun autoLevels(doc: Document, perChannel: Boolean, clip: Float): LevelsAdj? {
        val step = max(1, max(doc.width, doc.height) / 1024)
        val w = (doc.width + step - 1) / step; val h = (doc.height + step - 1) / step
        Compositor.prepare(doc, step)
        val px = Compositor.renderArgbSampled(doc, IntRect(0, 0, w, h), step)
        val hist = Array(3) { IntArray(256) }
        var n = 0
        for (c in px) {
            if ((c ushr 24) == 0) continue
            hist[0][(c shr 16) and 255]++; hist[1][(c shr 8) and 255]++; hist[2][c and 255]++; n++
        }
        if (n == 0) return null
        fun range(hs: IntArray, total: Int): Pair<Int, Int> {
            val cut = (total * clip).toLong()
            var acc = 0L; var lo = 0
            while (lo < 254 && acc + hs[lo] <= cut) { acc += hs[lo]; lo++ }
            acc = 0L; var hi = 255
            while (hi > lo + 1 && acc + hs[hi] <= cut) { acc += hs[hi]; hi-- }
            return lo to hi
        }
        return if (perChannel) {
            val ch = (0..2).map { range(hist[it], n) }.map { (lo, hi) -> LevelsChannel(lo, hi) }
            if (ch.all { it.isIdentity }) null else LevelsAdj(red = ch[0], green = ch[1], blue = ch[2])
        } else {
            val all = IntArray(256) { i -> hist[0][i] + hist[1][i] + hist[2][i] }
            val (lo, hi) = range(all, n * 3)
            if (lo == 0 && hi == 255) null else LevelsAdj(inBlack = lo, inWhite = hi)
        }
    }
}
