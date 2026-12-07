package de.photographics.core.actions

import de.photographics.core.adjust.BrightnessContrastAdj
import de.photographics.core.adjust.CurvesAdj
import de.photographics.core.adjust.HueSaturationAdj
import de.photographics.core.adjust.InvertAdj
import de.photographics.core.adjust.LevelsAdj
import de.photographics.core.adjust.LevelsChannel
import de.photographics.core.adjust.PosterizeAdj
import de.photographics.core.adjust.ThresholdAdj
import de.photographics.core.export.ExportFormat
import de.photographics.core.export.ExportPreset
import de.photographics.core.image.ResampleMethod
import de.photographics.core.psd.BinaryReader
import de.photographics.core.psd.BinaryWriter
import de.photographics.core.psd.PsdDescriptor
import de.photographics.core.psd.PsdDescriptor.EnumRef
import de.photographics.core.psd.PsdDescriptor.EnumValue
import de.photographics.core.psd.PsdDescriptor.Reference
import de.photographics.core.psd.PsdDescriptor.UnitFloat
import de.photographics.core.psd.PsdFormatException
import de.photographics.core.tr
import java.util.Base64
import kotlin.math.roundToInt

/**
 * Photoshop-Aktionsdateien (.atn, Version 16): lesen, schreiben und in photographics-Aktionen
 * übersetzen. Bekannte Ereignisse (Gaußscher Weichzeichner, Bildgröße, Tonwertkorrektur …) werden
 * zu Schritten; alle anderen bleiben als „Photoshop-Schritt“ roh erhalten und werden beim Export
 * unverändert zurückgeschrieben.
 */
object Atn {
    /** Ein aufgezeichnetes Ereignis. [eventId]: Char-ID („GsnB“) oder String-ID („smartSharpen“). */
    class Event(
        val eventId: String,
        val stringId: Boolean,
        val name: String,
        val descriptor: PsdDescriptor?,
        val enabled: Boolean = true,
        val dialog: Boolean = false,
        val dialogOptions: Int = 0,
        val expanded: Boolean = false,
        /** Rohdaten des Descriptors (für unverändertes Zurückschreiben). */
        val raw: ByteArray? = null,
    )

    /** [rawName]: Name wie in der Datei (bei Photoshops eigenen Sätzen mit „$$$/…=“-Vorspann). */
    class AtnAction(val name: String, val events: List<Event>, val fKey: Int = 0, val shift: Boolean = false, val command: Boolean = false, val color: Int = 0,
        val rawName: String = name, val expanded: Boolean = false)
    class AtnSet(val name: String, val actions: List<AtnAction>, val rawName: String = name, val expanded: Boolean = false)

    /** Photoshops lokalisierte Namen („$$$/Presets/…=Default Actions“) → angezeigter Teil. */
    private fun display(s: String) = if (s.startsWith("$$$/") && '=' in s) s.substringAfter('=') else s

    // ------------------------------------------------------------ Lesen

    fun read(bytes: ByteArray): AtnSet {
        val r = BinaryReader(bytes)
        val version = r.i32()
        if (version != 16) throw PsdFormatException(tr("Aktionsdatei Version {0} wird nicht unterstützt.", version))
        val setName = r.unicode()
        val setOpen = r.u8() != 0
        val n = r.i32()
        val actions = List(n) {
            val fKey = r.u16(); val shift = r.u8() != 0; val cmd = r.u8() != 0; val color = r.u16()
            val name = r.unicode()
            val open = r.u8() != 0
            val m = r.i32()
            AtnAction(display(name), List(m) { readEvent(r) }, fKey, shift, cmd, color, name, open)
        }
        return AtnSet(display(setName), actions, setName, setOpen)
    }

    private fun readEvent(r: BinaryReader): Event {
        val expanded = r.u8() != 0; val enabled = r.u8() != 0; val dialog = r.u8() != 0; val dlgOpt = r.u8()
        val kind = r.ascii(4)
        val (id, isString) = if (kind == "TEXT") r.ascii(r.i32()) to true else r.ascii(4) to false
        val name = r.ascii(r.i32())
        val has = r.i32()
        var desc: PsdDescriptor? = null
        var raw: ByteArray? = null
        if (has != 0) {
            val start = r.pos
            desc = PsdDescriptor.read(r)
            raw = bytesBetween(r, start)
        }
        return Event(id, isString, name, desc, enabled, dialog, dlgOpt, expanded, raw)
    }

    private fun bytesBetween(r: BinaryReader, start: Int): ByteArray {
        val end = r.pos
        r.seek(start)
        return r.bytes(end - start)
    }

    // ------------------------------------------------------------ Schreiben

    fun write(set: AtnSet): ByteArray {
        val w = BinaryWriter()
        w.i32(16)
        w.unicode(set.rawName)
        w.u8(if (set.expanded) 1 else 0)
        w.i32(set.actions.size)
        for (a in set.actions) {
            w.u16(a.fKey); w.u8(if (a.shift) 1 else 0); w.u8(if (a.command) 1 else 0); w.u16(a.color)
            w.unicode(a.rawName)
            w.u8(if (a.expanded) 1 else 0)
            w.i32(a.events.size)
            for (e in a.events) {
                w.u8(if (e.expanded) 1 else 0); w.u8(if (e.enabled) 1 else 0); w.u8(if (e.dialog) 1 else 0); w.u8(e.dialogOptions)
                if (e.stringId) { w.ascii("TEXT"); w.i32(e.eventId.length); w.ascii(e.eventId) } else { w.ascii("long"); w.ascii(e.eventId.padEnd(4)) }
                w.i32(e.name.length); w.ascii(e.name)
                when {
                    e.raw != null -> { w.i32(-1); w.bytes(e.raw) }
                    e.descriptor != null -> { w.i32(-1); PsdDescriptor.write(w, e.descriptor, terminatedName = true) }
                    else -> w.i32(0)
                }
            }
        }
        return w.toByteArray()
    }

    // ------------------------------------------------------------ Übersetzen

    /** Ergebnis der Übersetzung: Aktionssatz und Namen der Photoshop-Schritte, die hier nichts tun. */
    class Imported(val set: ActionSet, val unsupported: List<String>)

    fun import(atn: AtnSet): Imported {
        val unsupported = LinkedHashSet<String>()
        val actions = atn.actions.map { a ->
            val steps = a.events.map { e ->
                toStep(e) ?: run { unsupported += e.name.ifBlank { e.eventId }; psStep(e) }
            }
            PgAction(a.name, color = atnColorToOurs(a.color)).withChain(steps)
        }
        return Imported(ActionSet(atn.name, actions), unsupported.toList())
    }

    /** Ergebnis des Exports und Schritte, die Photoshop nicht kennt (wurden ausgelassen). */
    class Exported(val bytes: ByteArray, val skipped: List<String>)

    fun export(set: ActionSet): Exported {
        val skipped = LinkedHashSet<String>()
        val actions = set.actions.map { a ->
            // Graphen: Knoten in Abspielreihenfolge (Verzweigungen kann Photoshop nicht)
            val nodes = a.chain() ?: ActionRunner.order(a).drop(1).also { if (it.isNotEmpty()) skipped += tr("Verzweigungen in „{0}“ (als Kette geschrieben)", a.name) }
            val events = nodes.mapNotNull { n -> fromStep(n.step).also { if (it == null && n.step.command !in setOf(ActionCommands.RESULT, ActionCommands.SOURCE)) skipped += n.step.label } }
            AtnAction(a.name, events, color = ourColorToAtn(a.color))
        }
        return Exported(write(AtnSet(set.name, actions)), skipped.toList())
    }

    // Photoshop-Farben: 0 keine, 1 Rot, 2 Orange, 3 Gelb, 4 Grün, 5 Blau, 6 Violett, 7 Grau (wie [PgAction.COLORS])
    private fun atnColorToOurs(c: Int) = c.coerceIn(0, 7)
    private fun ourColorToAtn(c: Int) = c.coerceIn(0, 7)

    const val PS_EVENT = "ps-event"

    /** Unbekanntes Ereignis roh als Schritt (tut beim Abspielen nichts, bleibt aber erhalten). */
    private fun psStep(e: Event): ActionStep = ActionStep(PS_EVENT, buildMap {
        put("event", e.eventId); put("string", if (e.stringId) "1" else "0"); put("name", e.name)
        e.raw?.let { put("data", Base64.getEncoder().encodeToString(it)) }
    }, e.enabled, e.dialog)

    private fun ActionStep.on(e: Event) = copy(enabled = e.enabled, dialog = e.dialog)

    private fun PsdDescriptor.unit(key: String): Double? = (this[key] as? UnitFloat)?.value ?: double(key)
    private fun PsdDescriptor.unitOf(key: String): String? = (this[key] as? UnitFloat)?.unit
    private fun PsdDescriptor.enumValue(key: String): String? = (this[key] as? EnumValue)?.value
    private fun PsdDescriptor.targetsDocument(): Boolean = when (val t = this["null"]) {
        is Reference -> t.parts.any { it.classId == "Dcmn" }
        is EnumRef -> t.classId == "Dcmn"
        null -> true
        else -> false
    }

    /** Neuere Photoshop-Versionen schreiben String-IDs statt der Char-IDs. */
    private val ALIASES = mapOf(
        "gaussianBlur" to "GsnB", "unsharpMask" to "UnsM", "highPass" to "HghP", "median" to "Mdn ", "motionBlur" to "MtnB",
        "addNoise" to "AdNs", "dustAndScratches" to "DstS", "imageSize" to "ImgS", "canvasSize" to "CnvS", "rotateEventEnum" to "Rtte",
        "flip" to "Flip", "flattenImage" to "FltI", "duplicate" to "Dplc", "set" to "setd", "inverse" to "Invs", "convertMode" to "CnvM",
        "levels" to "Lvls", "curves" to "Crvs", "brightnessEvent" to "BrgC", "invert" to "Invr", "thresholdClassEvent" to "Thrs",
        "posterization" to "Pstr", "desaturate" to "Dstt", "autoColor" to "AtCl",
    )

    /** Ereignis → Schritt (null = hier nicht umsetzbar). */
    fun toStep(e: Event): ActionStep? {
        val d = e.descriptor ?: PsdDescriptor()
        fun filter(id: String, vararg v: Float) = ActionCommands.filterStep(id, v).on(e)
        // Ohne Descriptor zeigt Photoshop den Dialog (Werte stehen nicht in der Aktion)
        val needsValues = setOf("GsnB", "UnsM", "HghP", "Mdn ", "MtnB", "AdNs", "DstS", "ImgS", "CnvS", "Rtte", "Lvls", "Crvs", "BrgC", "Thrs", "Pstr", "CnvM")
        val id = ALIASES[e.eventId] ?: e.eventId
        if (e.descriptor == null && id in needsValues) return null
        return when (id) {
            "GsnB" -> filter("gaussian-blur", (d.unit("Rds ") ?: 4.0).toFloat())
            "UnsM" -> filter("unsharp-mask", (d.unit("Amnt") ?: 80.0).toFloat(), (d.unit("Rds ") ?: 1.0).toFloat(), (d.int("Thsh") ?: 0).toFloat())
            "smartSharpen" -> filter("smart-sharpen", (d.unit("Amnt") ?: 100.0).toFloat(), (d.unit("Rds ") ?: 1.0).toFloat(), (d.unit("noiseReduction") ?: 0.0).toFloat())
            "HghP" -> filter("high-pass", (d.unit("Rds ") ?: 10.0).toFloat())
            "Mdn " -> filter("median", (d.unit("Rds ") ?: 1.0).toFloat())
            "MtnB" -> filter("motion-blur", (d.int("Angl") ?: 0).toFloat(), (d.unit("Dstn") ?: 10.0).toFloat())
            "AdNs" -> filter("add-noise", (d.unit("Nose") ?: d.unit("Amnt") ?: 5.0).toFloat(), if (d.enumValue("Dstr") == "Gsn ") 1f else 0f, if (d.bool("Mnch") == true) 1f else 0f)
            "DstS" -> filter("dust-scratches", (d.unit("Rds ") ?: 1.0).toFloat(), (d.int("Thsh") ?: 0).toFloat())
            "ImgS" -> {
                val wu = d.unitOf("Wdth"); val w = d.unit("Wdth"); val h = d.unit("Hght")
                val method = when (d.enumValue("Intr")) {
                    "Nrst" -> ResampleMethod.NEAREST; "Blnr" -> ResampleMethod.BILINEAR
                    "bicubicSharper" -> ResampleMethod.LANCZOS
                    else -> ResampleMethod.BICUBIC
                }
                val p = when {
                    w == null && h == null -> return null   // nur Auflösung geändert
                    wu == "#Prc" -> mapOf("mode" to "percent", "value" to ActionStep.fmt(w!!.toFloat()))
                    w != null && h != null -> mapOf("mode" to "exact", "w" to w.roundToInt().toString(), "h" to h.roundToInt().toString())
                    w != null -> mapOf("mode" to "width", "value" to w.roundToInt().toString())
                    else -> mapOf("mode" to "height", "value" to h!!.roundToInt().toString())
                }
                if (wu != null && wu != "#Pxl" && wu != "#Prc") return null   // cm/Zoll hängen von der Auflösung ab
                ActionStep(ActionCommands.IMAGE_SIZE, p + mapOf("method" to method.name, "noUpscale" to "0")).on(e)
            }
            "CnvS" -> {
                val rel = d.bool("Rltv") == true
                val w = d.unit("Wdth") ?: 0.0; val h = d.unit("Hght") ?: 0.0
                if ((d.unitOf("Wdth") ?: "#Pxl") != "#Pxl") return null
                val ax = when (d.enumValue("Hrzn")) { "Left" -> "0"; "Rght" -> "1"; else -> "0.5" }
                val ay = when (d.enumValue("Vrtc")) { "Top " -> "0"; "Bttm" -> "1"; else -> "0.5" }
                val color = when (d.enumValue("canvasExtensionColorType")) { "Blck" -> "black"; "BckC", "Wht " -> "white"; "transparent" -> "transparent"; else -> "white" }
                val p = if (rel && w == h && ax == "0.5" && ay == "0.5") mapOf("mode" to "border", "value" to (w / 2).roundToInt().toString())
                    else if (!rel) mapOf("mode" to "exact", "w" to w.roundToInt().toString(), "h" to h.roundToInt().toString())
                    else return null
                ActionStep(ActionCommands.CANVAS_SIZE, p + mapOf("anchor" to "$ax,$ay", "color" to color)).on(e)
            }
            "Rtte" -> if (d.targetsDocument()) ActionStep(ActionCommands.ROTATE, mapOf("angle" to ActionStep.fmt((d.unit("Angl") ?: 90.0).toFloat()))).on(e) else null
            "Flip" -> if (d.targetsDocument()) ActionStep(ActionCommands.FLIP, mapOf("dir" to if (d.enumValue("Axis") == "Vrtc") "v" else "h")).on(e) else null
            "FltI" -> ActionStep(ActionCommands.FLATTEN).on(e)
            "Dplc" -> if ((d["null"] as? Reference)?.parts?.any { it.classId == "Lyr " } == true || d["null"] is EnumRef && (d["null"] as EnumRef).classId == "Lyr ")
                ActionStep(ActionCommands.DUPLICATE_LAYER).on(e) else null
            "setd" -> {
                val ref = d["null"] as? Reference
                val sel = ref?.parts?.any { it.form == "prop" && it.key == "fsel" } == true
                if (!sel) return null
                when (d.enumValue("T   ")) {
                    "Al  " -> ActionStep(ActionCommands.SELECT_ALL).on(e)
                    "None" -> ActionStep(ActionCommands.DESELECT).on(e)
                    else -> null
                }
            }
            "Invs" -> ActionStep(ActionCommands.INVERT_SELECTION).on(e)
            "CnvM" -> if (((d["T   "] as? PsdDescriptor.ClassRef)?.classId ?: d.descriptor("T   ")?.classId) in setOf("Grsc", "Grys")) ActionStep(ActionCommands.GRAYSCALE).on(e) else null
            "convertToProfile" -> {
                val name = d.string("T   ") ?: return null
                val b = de.photographics.core.color.IccProfiles.Builtin.entries.firstOrNull { it.label.equals(name, true) || it.profile.description.equals(name, true) } ?: return null
                val intent = when (d.enumValue("Inte")) { "Img " -> "PERCEPTUAL"; "Grp " -> "SATURATION"; "AClr" -> "ABSOLUTE"; else -> "RELATIVE" }
                ActionStep(ActionCommands.CONVERT_PROFILE, mapOf("profile" to b.name, "intent" to intent, "bpc" to ActionStep.fmt(d.bool("MpBl") != false))).on(e)
            }
            "AtCl" -> ActionStep(ActionCommands.AUTO_TONE).on(e)
            "Lvls" -> when {
                d.bool("Auto") == true || d.bool("autoNeutrals") == true -> ActionStep(ActionCommands.AUTO_TONE).on(e)
                d.bool("autoBlackWhite") == true -> ActionStep(ActionCommands.AUTO_CONTRAST).on(e)
                else -> levels(d)?.let { ActionCommands.adjustStep(it).on(e) }
            }
            "Crvs" -> curves(d)?.let { ActionCommands.adjustStep(it).on(e) }
            "BrgC" -> ActionCommands.adjustStep(BrightnessContrastAdj(d.int("Brgh") ?: 0, d.int("Cntr") ?: 0, d.bool("useLegacy") ?: false)).on(e)
            "Invr" -> ActionCommands.adjustStep(InvertAdj).on(e)
            "Thrs" -> ActionCommands.adjustStep(ThresholdAdj(d.int("Lvl ") ?: 128)).on(e)
            "Pstr" -> ActionCommands.adjustStep(PosterizeAdj(d.int("Lvls") ?: 4)).on(e)
            "Dstt" -> ActionCommands.adjustStep(HueSaturationAdj(saturation = -100)).on(e)
            "save" -> save(d)?.on(e)
            else -> null
        }
    }

    /** Tonwertkorrektur aus „Adjs“ (Liste von LvlA mit Kanalverweis). */
    private fun levels(d: PsdDescriptor): LevelsAdj? {
        val list = d["Adjs"] as? List<*> ?: return null
        var adj = LevelsAdj()
        for (o in list) {
            val a = o as? PsdDescriptor ?: continue
            val inp = a["Inpt"] as? List<*>; val out = a["Otpt"] as? List<*>
            val ch = LevelsChannel(
                (inp?.getOrNull(0) as? Int) ?: 0, (inp?.getOrNull(1) as? Int) ?: 255, (a.double("Gmm ") ?: 1.0).toFloat(),
                (out?.getOrNull(0) as? Int) ?: 0, (out?.getOrNull(1) as? Int) ?: 255,
            )
            adj = when (channelOf(a["Chnl"])) {
                "Rd  " -> adj.copy(red = ch); "Grn " -> adj.copy(green = ch); "Bl  " -> adj.copy(blue = ch)
                else -> adj.copy(inBlack = ch.inBlack, inWhite = ch.inWhite, gamma = ch.gamma, outBlack = ch.outBlack, outWhite = ch.outWhite)
            }
        }
        return adj
    }

    private fun channelOf(v: Any?): String? = when (v) {
        is EnumRef -> v.value
        is Reference -> v.parts.firstOrNull { it.form == "Enmr" }?.value
        else -> null
    }

    /** Gradationskurven aus „Adjs“ (CrvA mit Punkten „Crv “: Hrzn = Eingabe, Vrtc = Ausgabe). */
    private fun curves(d: PsdDescriptor): CurvesAdj? {
        val list = d["Adjs"] as? List<*> ?: return null
        var adj = CurvesAdj()
        for (o in list) {
            val a = o as? PsdDescriptor ?: continue
            val pts = (a["Crv "] as? List<*>)?.mapNotNull { p -> (p as? PsdDescriptor)?.let { (it.double("Hrzn") ?: 0.0).toFloat() to (it.double("Vrtc") ?: 0.0).toFloat() } } ?: continue
            adj = CurvesSupport.withChannel(adj, channelOf(a["Chnl"]), pts) ?: continue
        }
        return adj
    }

    /** „Speichern unter“ als JPEG/PNG → Export (Ordner aus dem Pfad, Qualität 0–12 → 1–100). */
    private fun save(d: PsdDescriptor): ActionStep? {
        val fmt = d.descriptor("As  ") ?: return null
        val format = when (fmt.classId) { "JPEG" -> ExportFormat.JPEG; "PNGF" -> ExportFormat.PNG; else -> return null }
        val q = fmt.int("EQlt")?.let { (it.coerceIn(0, 12) * 100 / 12).coerceAtLeast(1) } ?: 90
        val folder = (d["In  "] as? PsdDescriptor.RawData)?.let { aliasPath(it.bytes) }?.let { p -> p.substringBeforeLast('/', "").substringBeforeLast('\\', "") }.orEmpty()
        val preset = ExportPreset("", format, q, 0, 100, false, "")
        return ActionStep(ActionCommands.EXPORT, mapOf("preset" to preset.encode(), "folder" to folder, "name" to "{name}"))
    }

    /** Pfad aus einem Photoshop-Alias (unter Windows UTF-16 im Klartext, auf dem Mac ein Alias-Record). */
    private fun aliasPath(b: ByteArray): String? = runCatching {
        val s = String(b, Charsets.UTF_16LE).trimEnd('\u0000')
        s.takeIf { it.contains(':') || it.startsWith("/") }
    }.getOrNull()

    /** Schritt → Ereignis (null = Photoshop kennt keinen passenden Befehl). */
    fun fromStep(s: ActionStep): Event? {
        val d = PsdDescriptor("null")
        fun ev(id: String, name: String, string: Boolean = false) = Event(id, string, name, d, s.enabled, s.dialog, if (s.dialog) 2 else 0)
        fun docTarget() = Reference(listOf(Reference.Part("Enmr", "", "Dcmn", "Ordn", "Trgt")))
        fun layerTarget() = Reference(listOf(Reference.Part("Enmr", "", "Lyr ", "Ordn", "Trgt")))
        return when (s.command) {
            Atn.PS_EVENT -> Event(s.str("event"), s.bool("string"), s.str("name"), null, s.enabled, s.dialog, if (s.dialog) 2 else 0,
                raw = s.str("data").takeIf { it.isNotEmpty() }?.let { Base64.getDecoder().decode(it) })
            ActionCommands.FILTER -> {
                val v = ActionCommands.filterValues(s) ?: return null
                when (s.str("id")) {
                    "gaussian-blur" -> { d["Rds "] = UnitFloat("#Pxl", v[0].toDouble()); ev("GsnB", "Gaussian Blur") }
                    "unsharp-mask" -> { d["Amnt"] = UnitFloat("#Prc", v[0].toDouble()); d["Rds "] = UnitFloat("#Pxl", v[1].toDouble()); d["Thsh"] = v[2].roundToInt(); ev("UnsM", "Unsharp Mask") }
                    "high-pass" -> { d["Rds "] = UnitFloat("#Pxl", v[0].toDouble()); ev("HghP", "High Pass") }
                    "median" -> { d["Rds "] = UnitFloat("#Pxl", v[0].toDouble()); ev("Mdn ", "Median") }
                    "motion-blur" -> { d["Angl"] = v[0].roundToInt(); d["Dstn"] = UnitFloat("#Pxl", v[1].toDouble()); ev("MtnB", "Motion Blur") }
                    "dust-scratches" -> { d["Rds "] = v[0].roundToInt(); d["Thsh"] = v[1].roundToInt(); ev("DstS", "Dust & Scratches") }
                    "add-noise" -> { d["Dstr"] = EnumValue("Dstr", if (v[1] >= 0.5f) "Gsn " else "Unfr"); d["Nose"] = UnitFloat("#Prc", v[0].toDouble()); d["Mnch"] = v[2] >= 0.5f; ev("AdNs", "Add Noise") }
                    else -> null
                }
            }
            ActionCommands.IMAGE_SIZE -> when (s.str("mode", "longedge")) {
                "percent" -> { d["Wdth"] = UnitFloat("#Prc", s.num("value", 50f).toDouble()); d["CnsP"] = true; d["Intr"] = EnumValue("Intp", "Bcbc"); ev("ImgS", "Image Size") }
                "exact" -> { d["Wdth"] = UnitFloat("#Pxl", s.num("w").toDouble()); d["Hght"] = UnitFloat("#Pxl", s.num("h").toDouble()); d["Intr"] = EnumValue("Intp", "Bcbc"); ev("ImgS", "Image Size") }
                "width" -> { d["Wdth"] = UnitFloat("#Pxl", s.num("value").toDouble()); d["CnsP"] = true; d["Intr"] = EnumValue("Intp", "Bcbc"); ev("ImgS", "Image Size") }
                "height" -> { d["Hght"] = UnitFloat("#Pxl", s.num("value").toDouble()); d["CnsP"] = true; d["Intr"] = EnumValue("Intp", "Bcbc"); ev("ImgS", "Image Size") }
                // Lange/kurze Kante: Photoshops „Bild einpassen“ ist ein Skript, keine Aktion – nicht abbildbar
                else -> null
            }
            ActionCommands.CANVAS_SIZE -> {
                val (ax, ay) = s.str("anchor", "0.5,0.5").split(',').map { it.toFloatOrNull() ?: 0.5f }.let { it[0] to it.getOrElse(1) { 0.5f } }
                when (s.str("mode", "border")) {
                    "border" -> { d["Rltv"] = true; d["Wdth"] = UnitFloat("#Pxl", s.num("value", 40f) * 2.0); d["Hght"] = UnitFloat("#Pxl", s.num("value", 40f) * 2.0) }
                    "exact" -> { d["Wdth"] = UnitFloat("#Pxl", s.num("w").toDouble()); d["Hght"] = UnitFloat("#Pxl", s.num("h").toDouble()) }
                    else -> return null
                }
                d["Hrzn"] = EnumValue("HrzL", when (ax) { 0f -> "Left"; 1f -> "Rght"; else -> "Cntr" })
                d["Vrtc"] = EnumValue("VrtL", when (ay) { 0f -> "Top "; 1f -> "Bttm"; else -> "Cntr" })
                d["canvasExtensionColorType"] = EnumValue("canvasExtensionColorType", when (s.str("color", "white")) { "black" -> "Blck"; "transparent" -> "transparent"; else -> "Wht " })
                ev("CnvS", "Canvas Size")
            }
            ActionCommands.ROTATE -> { d["null"] = docTarget(); d["Angl"] = UnitFloat("#Ang", s.num("angle", 90f).toDouble()); ev("Rtte", "Rotate") }
            ActionCommands.FLIP -> { d["null"] = docTarget(); d["Axis"] = EnumValue("Ornt", if (s.str("dir", "h") == "h") "Hrzn" else "Vrtc"); ev("Flip", "Flip") }
            ActionCommands.FLATTEN -> Event("FltI", false, "Flatten Image", null, s.enabled, s.dialog)
            ActionCommands.DUPLICATE_LAYER -> { d["null"] = layerTarget(); d["Vrsn"] = 5; ev("Dplc", "Duplicate") }
            ActionCommands.SELECT_ALL, ActionCommands.DESELECT -> {
                d["null"] = Reference(listOf(Reference.Part("prop", "", "Chnl", "fsel")))
                d["T   "] = EnumValue("Ordn", if (s.command == ActionCommands.SELECT_ALL) "Al  " else "None")
                ev("setd", "Set")
            }
            ActionCommands.INVERT_SELECTION -> Event("Invs", false, "Inverse", null, s.enabled, s.dialog)
            ActionCommands.GRAYSCALE -> { d["T   "] = PsdDescriptor.ClassRef("", "Grys"); ev("CnvM", "Convert Mode") }
            ActionCommands.CONVERT_PROFILE -> {
                val b = de.photographics.core.color.IccProfiles.Builtin.entries.firstOrNull { it.name == s.str("profile") } ?: return null
                d["null"] = docTarget(); d["T   "] = b.label
                d["Inte"] = EnumValue("Inte", when (s.str("intent")) { "PERCEPTUAL" -> "Img "; "SATURATION" -> "Grp "; "ABSOLUTE" -> "AClr"; else -> "Clrm" })
                d["MpBl"] = s.bool("bpc", true); d["Dthr"] = true
                ev("convertToProfile", "Convert to Profile", string = true)
            }
            ActionCommands.AUTO_TONE -> { d["Auto"] = true; ev("Lvls", "Levels") }
            ActionCommands.AUTO_CONTRAST -> { d["autoBlackWhite"] = true; ev("Lvls", "Levels") }
            ActionCommands.ADJUST -> when (val a = ActionCommands.adjustment(s)) {
                is BrightnessContrastAdj -> { d["Brgh"] = a.brightness; d["Cntr"] = a.contrast; d["useLegacy"] = a.legacy; ev("BrgC", "Brightness/Contrast") }
                is InvertAdj -> Event("Invr", false, "Invert", null, s.enabled, s.dialog)
                is ThresholdAdj -> { d["Lvl "] = a.level; ev("Thrs", "Threshold") }
                is PosterizeAdj -> { d["Lvls"] = a.levels; ev("Pstr", "Posterize") }
                is LevelsAdj -> {
                    val list = ArrayList<PsdDescriptor>()
                    fun lvl(chan: String, c: LevelsChannel) {
                        if (c.isIdentity) return
                        list += PsdDescriptor("LvlA").apply {
                            this["Chnl"] = if (chan == "Cmps") EnumRef("Chnl", "Chnl", "Cmps") else EnumRef("Chnl", "Chnl", chan)
                            this["Inpt"] = listOf(c.inBlack, c.inWhite); this["Gmm "] = c.gamma.toDouble(); this["Otpt"] = listOf(c.outBlack, c.outWhite)
                        }
                    }
                    lvl("Cmps", a.composite); a.red?.let { lvl("Rd  ", it) }; a.green?.let { lvl("Grn ", it) }; a.blue?.let { lvl("Bl  ", it) }
                    d["presetKind"] = EnumValue("presetKindType", "presetKindCustom"); d["Adjs"] = list
                    ev("Lvls", "Levels")
                }
                is CurvesAdj -> {
                    d["presetKind"] = EnumValue("presetKindType", "presetKindCustom")
                    d["Adjs"] = CurvesSupport.channels(a).map { (chan, pts) ->
                        PsdDescriptor("CrvA").apply {
                            this["Chnl"] = EnumRef("Chnl", "Chnl", chan)
                            this["Crv "] = pts.map { (x, y) -> PsdDescriptor("Pnt ").apply { this["Hrzn"] = x.toDouble(); this["Vrtc"] = y.toDouble() } }
                        }
                    }
                    ev("Crvs", "Curves")
                }
                else -> null
            }
            ActionCommands.EXPORT -> {
                val p = ActionCommands.preset(s)
                if (p.format == ExportFormat.WEBP) return null
                d["As  "] = if (p.format == ExportFormat.JPEG) PsdDescriptor("JPEG").apply { this["EQlt"] = (p.quality * 12 + 50) / 100; this["MttC"] = EnumValue("MttC", "None") }
                    else PsdDescriptor("PNGF").apply { this["PNGI"] = EnumValue("PNGI", "PNGn"); this["Cmpr"] = 6 }
                d["Cpy "] = true
                ev("save", "Save")
            }
            else -> null
        }
    }
}

/** Kanäle einer Gradationskurve in Photoshops Kanal-Kennungen (Cmps, Rd, Grn, Bl). */
internal object CurvesSupport {
    fun channels(a: CurvesAdj): List<Pair<String, List<Pair<Int, Int>>>> = buildList {
        add("Cmps" to a.master)
        a.red?.let { add("Rd  " to it) }; a.green?.let { add("Grn " to it) }; a.blue?.let { add("Bl  " to it) }
    }

    fun withChannel(a: CurvesAdj, chan: String?, pts: List<Pair<Float, Float>>): CurvesAdj? {
        if (pts.size < 2) return null
        val p = pts.map { (x, y) -> x.roundToInt().coerceIn(0, 255) to y.roundToInt().coerceIn(0, 255) }.sortedBy { it.first }.distinctBy { it.first }
        return when (chan) {
            "Rd  " -> a.copy(red = p); "Grn " -> a.copy(green = p); "Bl  " -> a.copy(blue = p)
            null, "Cmps" -> a.copy(master = p)
            else -> null
        }
    }
}
