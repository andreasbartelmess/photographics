package de.photographics.core.psd

import de.photographics.core.doc.SmartFilter
import de.photographics.core.doc.SmartFilters
import de.photographics.core.filters.FilterCatalog
import de.photographics.core.render.BlendMode
import de.photographics.core.tr
import kotlin.math.roundToInt

/**
 * Smartfilter im Photoshop-Format („filterFX“ im Smartobjekt-Block „SoLd“), damit Photoshop sie als
 * bearbeitbare Smartfilter zeigt – und umgekehrt Photoshops Smartfilter in photographics bearbeitbar sind.
 * Format, Kennungen, Werttypen und Einheiten aus Dateien von Photoshop 2026 übernommen.
 * Nur Filter mit Photoshop-Gegenstück; sonst null (die Ebene bleibt dann gerastert).
 */
object PsdPsSmartFilters {
    private class Mapping(
        val id: String,
        val code: String,
        val toPs: (List<Float>) -> List<Pair<String, Any>>,
        val fromPs: (PsdDescriptor) -> List<Float>?,
        /** Photoshops „filterID“; bei Kennungen aus vier Zeichen deren Zahlwert, sonst feste Nummer. */
        val filterId: Int? = null,
        /** Filter ohne Einstellungen (Photoshop schreibt dann kein „Fltr“). */
        val noOptions: Boolean = false,
    )

    private fun px(v: Float) = PsdDescriptor.UnitFloat("#Pxl", v.toDouble())
    private fun pct(v: Float) = PsdDescriptor.UnitFloat("#Prc", v.toDouble())
    private fun num(d: PsdDescriptor, k: String): Float? = d.double(k)?.toFloat()
    private fun ints(v: List<Float>, from: Int, n: Int) = List(n) { v[from + it].roundToInt() }
    private val PRESET = "presetKind" to PsdDescriptor.EnumValue("presetKindType", "presetKindCustom")
    private val COMPOSITE = PsdDescriptor.EnumRef("Chnl", "Chnl", "Cmps")
    /** Farbbereiche der Selektiven Farbkorrektur in der Reihenfolge von [de.photographics.core.adjust.SelectiveColorAdj.RANGES]. */
    private val SELECTIVE = listOf("Rds ", "Ylws", "Grns", "Cyns", "Bls ", "Mgnt", "Whts", "Ntrl", "Blks")

    private val MAPPINGS = listOf(
        Mapping("gaussian-blur", "GsnB", { v -> listOf("Rds " to px(v[0])) }, { d -> num(d, "Rds ")?.let { listOf(it) } }),
        Mapping("unsharp-mask", "UnsM", { v -> listOf("Amnt" to pct(v[0]), "Rds " to px(v[1]), "Thsh" to v[2].toInt()) },
            { d -> listOf(num(d, "Amnt") ?: return@Mapping null, num(d, "Rds ") ?: return@Mapping null, num(d, "Thsh") ?: 0f) }),
        Mapping("add-noise", "AdNs", { v ->
            listOf("Dstr" to PsdDescriptor.EnumValue("Dstr", if (v[1] >= 0.5f) "Gsn " else "Unfr"), "Nose" to pct(v[0]), "Mnch" to (v[2] >= 0.5f))
        }, { d ->
            val gauss = (d["Dstr"] as? PsdDescriptor.EnumValue)?.value != "Unfr"
            listOf(num(d, "Nose") ?: return@Mapping null, if (gauss) 1f else 0f, if (d.bool("Mnch") == true) 1f else 0f)
        }),
        Mapping("median", "Mdn ", { v -> listOf("Rds " to px(v[0])) }, { d -> num(d, "Rds ")?.let { listOf(it) } }),
        Mapping("high-pass", "HghP", { v -> listOf("Rds " to px(v[0])) }, { d -> num(d, "Rds ")?.let { listOf(it) } }),
        Mapping("motion-blur", "MtnB", { v -> listOf("Angl" to v[0].toInt(), "Dstn" to px(v[1])) },
            { d -> listOf(num(d, "Angl") ?: return@Mapping null, num(d, "Dstn") ?: return@Mapping null) }),
        Mapping("dust-scratches", "DstS", { v -> listOf("Rds " to v[0].toInt(), "Thsh" to v[1].toInt()) },
            { d -> listOf(num(d, "Rds ") ?: return@Mapping null, num(d, "Thsh") ?: 0f) }),
        Mapping("radial-blur", "RdlB", { v ->
            listOf("Amnt" to v[0].toInt(), "BlrM" to PsdDescriptor.EnumValue("BlrM", if (v[1] >= 0.5f) "Zm  " else "Spn "), "BlrQ" to PsdDescriptor.EnumValue("BlrQ", "Gd  "))
        }, { d -> listOf(num(d, "Amnt") ?: return@Mapping null, if ((d["BlrM"] as? PsdDescriptor.EnumValue)?.value == "Zm  ") 1f else 0f) }),
        Mapping("twirl", "Twrl", { v -> listOf("Angl" to v[0].toInt()) }, { d -> num(d, "Angl")?.let { listOf(it) } }),
        Mapping("mosaic", "Msc ", { v -> listOf("ClSz" to px(v[0])) }, { d -> num(d, "ClSz")?.let { listOf(it) } }),
        Mapping("emboss", "Embs", { v -> listOf("Angl" to v[0].toInt(), "Hght" to v[1].toInt(), "Amnt" to v[2].toInt()) },
            { d -> listOf(num(d, "Angl") ?: return@Mapping null, num(d, "Hght") ?: return@Mapping null, num(d, "Amnt") ?: return@Mapping null) }),
        Mapping("find-edges", "FndE", { emptyList() }, { emptyList() }, noOptions = true),
        // Bild › Korrekturen › Umkehren auf einem Smartobjekt: Smartfilter „Invr“ ohne Parameter
        Mapping("adjust:INVERT", "Invr", { emptyList() }, { emptyList() }, noOptions = true),
        // Farbton/Sättigung: nur der Gesamtbereich („Hst2“); Färben mit Farbton 0..360
        Mapping("adjust:HUE_SATURATION", "HStr", { v ->
            val colorize = v[3] >= 0.5f
            val hue = v[0].toInt().let { if (colorize) ((it % 360) + 360) % 360 else it }
            listOf(
                "presetKind" to PsdDescriptor.EnumValue("presetKindType", "presetKindCustom"),
                "Clrz" to colorize,
                "Adjs" to listOf(PsdDescriptor("Hst2").also { a -> a["H   "] = hue; a["Strt"] = v[1].toInt(); a["Lght"] = v[2].toInt() }),
            )
        }, { d ->
            val adjs = d["Adjs"] as? List<*> ?: return@Mapping null
            val master = adjs.firstOrNull { (it as? PsdDescriptor)?.classId == "Hst2" } as? PsdDescriptor ?: return@Mapping null
            // Einzelne Farbbereiche („LclR“ …) mit Wirkung kann der Filter nicht abbilden
            if (adjs.any { a -> a is PsdDescriptor && a !== master && listOf("H   ", "Strt", "Lght").any { (a.int(it) ?: 0) != 0 } }) return@Mapping null
            listOf((master.int("H   ") ?: 0).toFloat(), (master.int("Strt") ?: 0).toFloat(), (master.int("Lght") ?: 0).toFloat(), if (d.bool("Clrz") == true) 1f else 0f)
        }),
        // Weitere Korrekturen als Smartfilter (Format aus Photoshop-2026-Dateien, ~/vm-tools/pg/so/make3.jsx).
        // Werte = Reglerwerte der Korrektur (params()), wie beim Filter „adjust:<Typ>“.
        Mapping("adjust:BRIGHTNESS_CONTRAST", "BrgC", { v -> listOf("Brgh" to v[0].roundToInt(), "Cntr" to v[1].roundToInt(), "useLegacy" to (v[2] >= 0.5f)) },
            { d -> listOf((d.int("Brgh") ?: 0).toFloat(), (d.int("Cntr") ?: 0).toFloat(), if (d.bool("useLegacy") == true) 1f else 0f) }),
        Mapping("adjust:EXPOSURE", "Exps", { v -> listOf(PRESET, "Exps" to v[0].toDouble(), "Ofst" to v[1].toDouble(), "gammaCorrection" to v[2].toDouble()) },
            { d -> listOf(num(d, "Exps") ?: 0f, num(d, "Ofst") ?: 0f, num(d, "gammaCorrection") ?: 1f) }),
        Mapping("adjust:VIBRANCE", "vibrance", { v -> listOf("vibrance" to v[0].roundToInt(), "Strt" to v[1].roundToInt()) },
            { d -> listOf((d.int("vibrance") ?: 0).toFloat(), (d.int("Strt") ?: 0).toFloat()) }, filterId = 10),
        Mapping("adjust:POSTERIZE", "Pstr", { v -> listOf("Lvls" to v[0].roundToInt()) }, { d -> listOf((d.int("Lvls") ?: 4).toFloat()) }),
        Mapping("adjust:THRESHOLD", "Thrs", { v -> listOf("Lvl " to v[0].roundToInt()) }, { d -> listOf((d.int("Lvl ") ?: 128).toFloat()) }),
        Mapping("adjust:COLOR_BALANCE", "ClrB", { v ->
            listOf("ShdL" to ints(v, 0, 3), "MdtL" to ints(v, 3, 3), "HghL" to ints(v, 6, 3), "PrsL" to (v[9] >= 0.5f))
        }, { d ->
            fun l(k: String) = (d[k] as? List<*>)?.map { (it as? Number)?.toFloat() ?: 0f }?.takeIf { it.size == 3 } ?: listOf(0f, 0f, 0f)
            l("ShdL") + l("MdtL") + l("HghL") + listOf(if (d.bool("PrsL") != false) 1f else 0f)
        }),
        Mapping("adjust:BLACK_WHITE", "BanW", { v ->
            val rgb = FloatArray(3).also { de.photographics.core.image.Colors.hslToRgb(v[7], v[8] / 100f, 0.5f, it) }
            listOf(PRESET, "Rd  " to v[0].roundToInt(), "Yllw" to v[1].roundToInt(), "Grn " to v[2].roundToInt(), "Cyn " to v[3].roundToInt(),
                "Bl  " to v[4].roundToInt(), "Mgnt" to v[5].roundToInt(), "useTint" to (v[6] >= 0.5f),
                "tintColor" to PsdDescriptor("RGBC").also { c -> c["Rd  "] = rgb[0] * 255.0; c["Grn "] = rgb[1] * 255.0; c["Bl  "] = rgb[2] * 255.0 })
        }, { d ->
            val tc = d.descriptor("tintColor")
            val t = tc?.let { de.photographics.core.adjust.BlackWhiteAdj.tintFromRgb(it.double("Rd  ") ?: 0.0, it.double("Grn ") ?: 0.0, it.double("Bl  ") ?: 0.0) }
            listOf((d.int("Rd  ") ?: 40).toFloat(), (d.int("Yllw") ?: 60).toFloat(), (d.int("Grn ") ?: 40).toFloat(), (d.int("Cyn ") ?: 60).toFloat(),
                (d.int("Bl  ") ?: 20).toFloat(), (d.int("Mgnt") ?: 80).toFloat(), if (d.bool("useTint") == true) 1f else 0f,
                (t?.first ?: 35).toFloat(), (t?.second ?: 25).toFloat())
        }),
        Mapping("adjust:PHOTO_FILTER", "photoFilter", { v ->
            val c = de.photographics.core.adjust.PhotoFilterAdj(v[0], saturation = v.getOrNull(3) ?: 85f, lightness = v.getOrNull(4) ?: 55f).color
            listOf("Clr " to rgb(c), "Dnst" to v[1].roundToInt(), "PrsL" to (v[2] >= 0.5f))
        }, { d ->
            val c = d.descriptor("Clr ") ?: return@Mapping null
            val argb = when (c.classId) {
                "RGBC" -> argb(c, 0)
                "LbCl" -> ColorConvert.labToRgb(((c.double("Lmnc") ?: 0.0) * 255 / 100).roundToInt().coerceIn(0, 255),
                    ((c.double("A   ") ?: 0.0) + 128).roundToInt().coerceIn(0, 255), ((c.double("B   ") ?: 0.0) + 128).roundToInt().coerceIn(0, 255))
                else -> return@Mapping null
            }
            val f = de.photographics.core.adjust.PhotoFilterAdj.withColor(((argb shr 16) and 0xFF) / 255f, ((argb shr 8) and 0xFF) / 255f, (argb and 0xFF) / 255f,
                d.int("Dnst") ?: 25, d.bool("PrsL") != false)
            f.params().map { it.value }
        }, filterId = 11),
        Mapping("adjust:CHANNEL_MIXER", "ChnM", { v ->
            fun row(o: Int) = PsdDescriptor("ChMx").also { r -> listOf("Rd  ", "Grn ", "Bl  ", "Cnst").forEachIndexed { i, k -> r[k] = pct(v[o * 4 + i]) } }
            listOf(PRESET) + (if (v[12] >= 0.5f) listOf("Mnch" to true, "Gry " to row(0)) else listOf("Rd  " to row(0), "Grn " to row(1), "Bl  " to row(2)))
        }, { d ->
            val mono = d.bool("Mnch") == true
            fun row(k: String, def: Int) = d.descriptor(k)?.let { r -> listOf("Rd  ", "Grn ", "Bl  ", "Cnst").map { num(r, it) ?: 0f } }
                ?: List(4) { if (it == def) 100f else 0f }
            if (mono) { val g = row("Gry ", 0); g + g + g + listOf(1f) } else row("Rd  ", 0) + row("Grn ", 1) + row("Bl  ", 2) + listOf(0f)
        }),
        Mapping("adjust:SELECTIVE_COLOR", "SlcC", { v ->
            val list = SELECTIVE.indices.mapNotNull { r ->
                val vals = (0 until 4).map { v[r * 4 + it] }
                if (vals.all { it == 0f }) null else PsdDescriptor("ClrC").also { c ->
                    c["Clrs"] = PsdDescriptor.EnumValue("Clrs", SELECTIVE[r])
                    listOf("Cyn ", "Mgnt", "Ylw ", "Blck").forEachIndexed { i, k -> c[k] = pct(vals[i]) }
                }
            }
            listOf(PRESET, "Mthd" to PsdDescriptor.EnumValue("CrcM", if (v[36] >= 0.5f) "Absl" else "Rltv"), "ClrC" to list)
        }, { d ->
            val out = MutableList(37) { 0f }
            for (c in (d["ClrC"] as? List<*>).orEmpty()) {
                val e = c as? PsdDescriptor ?: continue
                val r = SELECTIVE.indexOf((e["Clrs"] as? PsdDescriptor.EnumValue)?.value ?: continue).takeIf { it >= 0 } ?: return@Mapping null
                listOf("Cyn ", "Mgnt", "Ylw ", "Blck").forEachIndexed { i, k -> out[r * 4 + i] = num(e, k) ?: 0f }
            }
            out[36] = if ((d["Mthd"] as? PsdDescriptor.EnumValue)?.value == "Absl") 1f else 0f
            out
        }),
        // Tonwertkorrektur: nur der RGB-Kanal (der Filter kennt keine Einzelkanäle)
        Mapping("adjust:LEVELS", "Lvls", { v ->
            listOf(PRESET, "Adjs" to listOf(PsdDescriptor("LvlA").also { a ->
                a["Chnl"] = COMPOSITE; a["Inpt"] = listOf(v[0].roundToInt(), v[2].roundToInt()); a["Gmm "] = v[1].toDouble()
                a["Otpt"] = listOf(v[3].roundToInt(), v[4].roundToInt())
            }))
        }, { d ->
            val adjs = (d["Adjs"] as? List<*>).orEmpty().filterIsInstance<PsdDescriptor>()
            var res = listOf(0f, 1f, 255f, 0f, 255f)
            for (a in adjs) {
                val inp = (a["Inpt"] as? List<*>)?.map { (it as Number).toFloat() } ?: listOf(0f, 255f)
                val outp = (a["Otpt"] as? List<*>)?.map { (it as Number).toFloat() } ?: listOf(0f, 255f)
                val vals = listOf(inp[0], (a.double("Gmm ") ?: 1.0).toFloat(), inp[1], outp[0], outp[1])
                if ((a["Chnl"] as? PsdDescriptor.EnumRef)?.value == "Cmps") res = vals
                else if (vals != listOf(0f, 1f, 255f, 0f, 255f)) return@Mapping null
            }
            res
        }),
        // Gradationskurven: nur die Gesamtkurve mit Punkten bei 0/64/128/192/255 (so legt der Filter sie an)
        Mapping("adjust:CURVES", "Crvs", { v ->
            val pts = listOf(0f to 0f, 64f to v[0], 128f to v[1], 192f to v[2], 255f to 255f)
            listOf(PRESET, "Adjs" to listOf(PsdDescriptor("CrvA").also { a ->
                a["Chnl"] = COMPOSITE
                a["Crv "] = pts.map { (x, y) -> PsdDescriptor("Pnt ").also { p -> p["Hrzn"] = x.toDouble(); p["Vrtc"] = y.roundToInt().toDouble() } }
            }))
        }, { d ->
            var res: List<Float>? = listOf(64f, 128f, 192f)
            for (a in (d["Adjs"] as? List<*>).orEmpty().filterIsInstance<PsdDescriptor>()) {
                val pts = (a["Crv "] as? List<*>).orEmpty().filterIsInstance<PsdDescriptor>().map { (it.double("Hrzn") ?: 0.0) to (it.double("Vrtc") ?: 0.0) }
                val identity = pts.all { (x, y) -> x == y }
                if ((a["Chnl"] as? PsdDescriptor.EnumRef)?.value == "Cmps") {
                    res = if (identity) listOf(64f, 128f, 192f)
                    else if (pts.map { it.first } == listOf(0.0, 64.0, 128.0, 192.0, 255.0) && pts[0].second == 0.0 && pts[4].second == 255.0)
                        listOf(pts[1].second.toFloat(), pts[2].second.toFloat(), pts[3].second.toFloat()) else null
                } else if (!identity) return@Mapping null
            }
            res
        }),
        Mapping("surface-blur", "surfaceBlur", { v -> listOf("Rds " to px(v[0]), "Thsh" to v[1].toInt()) },
            { d -> listOf(num(d, "Rds ") ?: return@Mapping null, num(d, "Thsh") ?: return@Mapping null) }, filterId = 645),
        Mapping("smart-sharpen", "smartSharpen", { v ->
            listOf("Amnt" to pct(v[0]), "Rds " to px(v[1]), "noiseReduction" to pct(v[2]), "blur" to PsdDescriptor.EnumValue("blurType", "GsnB"))
        }, { d -> listOf(num(d, "Amnt") ?: return@Mapping null, num(d, "Rds ") ?: return@Mapping null, num(d, "noiseReduction") ?: 0f) }, filterId = 641),
    )
    private val BY_ID = MAPPINGS.associateBy { it.id }
    private val BY_CODE = MAPPINGS.associateBy { it.code }
    private val BY_FILTER_ID by lazy { MAPPINGS.associateBy { it.filterId ?: fourCc(it.code) } }

    /** Photoshops Füllmethoden-Kennungen (stringID) in Smartfilter-Fülloptionen. */
    private val BLEND = mapOf(
        BlendMode.NORMAL to "normal", BlendMode.DISSOLVE to "dissolve", BlendMode.DARKEN to "darken", BlendMode.MULTIPLY to "multiply",
        BlendMode.COLOR_BURN to "colorBurn", BlendMode.LINEAR_BURN to "linearBurn", BlendMode.DARKER_COLOR to "darkerColor",
        BlendMode.LIGHTEN to "lighten", BlendMode.SCREEN to "screen", BlendMode.COLOR_DODGE to "colorDodge", BlendMode.LINEAR_DODGE to "linearDodge",
        BlendMode.LIGHTER_COLOR to "lighterColor", BlendMode.OVERLAY to "overlay", BlendMode.SOFT_LIGHT to "softLight", BlendMode.HARD_LIGHT to "hardLight",
        BlendMode.VIVID_LIGHT to "vividLight", BlendMode.LINEAR_LIGHT to "linearLight", BlendMode.PIN_LIGHT to "pinLight", BlendMode.HARD_MIX to "hardMix",
        BlendMode.DIFFERENCE to "difference", BlendMode.EXCLUSION to "exclusion", BlendMode.SUBTRACT to "subtract", BlendMode.DIVIDE to "divide",
        BlendMode.HUE to "hue", BlendMode.SATURATION to "saturation", BlendMode.COLOR to "color", BlendMode.LUMINOSITY to "luminosity",
    )
    /** Ältere Dateien schreiben teils die kurzen Kennungen (charID). */
    private val BLEND_CHAR = mapOf(
        "Nrml" to BlendMode.NORMAL, "Dslv" to BlendMode.DISSOLVE, "Drkn" to BlendMode.DARKEN, "Mltp" to BlendMode.MULTIPLY, "CBrn" to BlendMode.COLOR_BURN,
        "Lghn" to BlendMode.LIGHTEN, "Scrn" to BlendMode.SCREEN, "CDdg" to BlendMode.COLOR_DODGE, "Ovrl" to BlendMode.OVERLAY, "SftL" to BlendMode.SOFT_LIGHT,
        "HrdL" to BlendMode.HARD_LIGHT, "Dfrn" to BlendMode.DIFFERENCE, "Xclu" to BlendMode.EXCLUSION, "H   " to BlendMode.HUE, "Strt" to BlendMode.SATURATION,
        "Clr " to BlendMode.COLOR, "Lmns" to BlendMode.LUMINOSITY,
    )

    private fun fourCc(code: String): Int = code.fold(0) { acc, c -> (acc shl 8) or (c.code and 0xFF) }

    private fun rgb(c: Int) = PsdDescriptor("RGBC").also { d ->
        d["Rd  "] = ((c shr 16) and 0xFF).toDouble(); d["Grn "] = ((c shr 8) and 0xFF).toDouble(); d["Bl  "] = (c and 0xFF).toDouble()
    }

    private fun argb(d: PsdDescriptor?, fallback: Int): Int = if (d == null) fallback else
        (0xFF shl 24) or ((d.double("Rd  ") ?: 0.0).roundToInt().coerceIn(0, 255) shl 16) or
            ((d.double("Grn ") ?: 0.0).roundToInt().coerceIn(0, 255) shl 8) or (d.double("Bl  ") ?: 0.0).roundToInt().coerceIn(0, 255)

    private fun entry(f: SmartFilter, name: String, hasOptions: Boolean, fg: PsdDescriptor, bg: PsdDescriptor, fltr: PsdDescriptor?, filterId: Int) =
        PsdDescriptor("filterFX").also { e ->
            e["Nm  "] = name
            e["blendOptions"] = PsdDescriptor("blendOptions").also { b ->
                b["Opct"] = PsdDescriptor.UnitFloat("#Prc", (f.opacity * 100.0))
                b["Md  "] = PsdDescriptor.EnumValue("BlnM", BLEND.getValue(f.blendMode))
            }
            e["enab"] = f.enabled
            e["hasoptions"] = hasOptions
            e["FrgC"] = fg
            e["BckC"] = bg
            if (fltr != null) e["Fltr"] = fltr
            e["filterID"] = filterId
        }

    /** Lässt sich [sf] vollständig als Photoshop-Smartfilter speichern? (Filtermaske über „FEid“.) */
    fun representable(sf: SmartFilters): Boolean =
        sf.filters.isNotEmpty() && sf.filters.all {
            it.blendMode in BLEND && (it.gallery?.let(PsdPsGallery::representable) ?: (it.filterId in BY_ID))
        }

    /** „filterFX“-Descriptor für „SoLd“, null = nicht darstellbar. */
    fun write(sf: SmartFilters): PsdDescriptor? {
        if (!representable(sf)) return null
        val list = sf.filters.map { f ->
            f.gallery?.let { g ->
                val name = tr("Filtergalerie")
                return@map entry(f, name + "...", true, rgb(f.galleryFg), rgb(f.galleryBg), PsdPsGallery.write(g, name)!!, fourCc("GEfc"))
            }
            val m = BY_ID.getValue(f.filterId)
            val spec = FilterCatalog.byId(f.filterId)!!
            val values = List(spec.params.size) { i -> f.values.getOrNull(i) ?: spec.params[i].default }
            entry(f, if (m.noOptions) spec.label else spec.label + "...", !m.noOptions, rgb(0xFF000000.toInt()), rgb(0xFFFFFFFF.toInt()),
                if (m.noOptions) null else PsdDescriptor(m.code, spec.label).also { d -> for ((k, v) in m.toPs(values)) d[k] = v },
                m.filterId ?: fourCc(m.code))
        }
        return PsdDescriptor("filterFXStyle").also { d ->
            d["enab"] = sf.visible
            d["validAtPosition"] = true
            d["filterMaskEnable"] = sf.mask?.enabled ?: true
            d["filterMaskLinked"] = sf.mask?.linked ?: false
            d["filterMaskExtendWithWhite"] = true
            d["filterFXList"] = list
        }
    }

    /** Photoshops „filterFX“ als unsere Smartfilter; null = mindestens ein Filter ohne Gegenstück. */
    fun read(d: PsdDescriptor): SmartFilters? {
        val list = d["filterFXList"] as? List<*> ?: return null
        val filters = list.map { item ->
            val e = item as? PsdDescriptor ?: return null
            val fl = e.descriptor("Fltr")
            val bo = e.descriptor("blendOptions")
            val mode = (bo?.get("Md  ") as? PsdDescriptor.EnumValue)?.value?.let { v -> BLEND.entries.firstOrNull { it.value == v }?.key ?: BLEND_CHAR[v] } ?: BlendMode.NORMAL
            val opacity = ((bo?.double("Opct") ?: 100.0) / 100.0).toFloat().coerceIn(0f, 1f)
            if (fl?.classId == "GEfc") {
                val g = PsdPsGallery.read(fl) ?: return null
                return@map SmartFilter(SmartFilter.GALLERY_ID, gallery = g, galleryFg = argb(e.descriptor("FrgC"), 0xFF000000.toInt()),
                    galleryBg = argb(e.descriptor("BckC"), 0xFFFFFFFF.toInt()), enabled = e.bool("enab") != false, blendMode = mode, opacity = opacity)
            }
            val m = (if (fl != null) BY_CODE[fl.classId] else BY_FILTER_ID[e.int("filterID")]?.takeIf { it.noOptions }) ?: return null
            val values = if (fl != null) m.fromPs(fl) ?: return null else emptyList()
            SmartFilter(m.id, values, enabled = e.bool("enab") != false, blendMode = mode, opacity = opacity)
        }
        return SmartFilters(filters, visible = d.bool("enab") != false)
    }
}
