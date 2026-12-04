package de.photographics.core.psd

import de.photographics.core.adjust.Adjustment
import de.photographics.core.adjust.BlackWhiteAdj
import de.photographics.core.adjust.BrightnessContrastAdj
import de.photographics.core.adjust.ChannelMixerAdj
import de.photographics.core.adjust.SelectiveColorAdj
import de.photographics.core.adjust.ColorBalanceAdj
import de.photographics.core.adjust.ColorLookupAdj
import de.photographics.core.adjust.GradientColorStop
import de.photographics.core.adjust.GradientMapAdj
import de.photographics.core.adjust.GradientMethod
import de.photographics.core.adjust.GradientOpacityStop
import de.photographics.core.color.Lut3D
import de.photographics.core.adjust.CurvesAdj
import de.photographics.core.adjust.ExposureAdj
import de.photographics.core.adjust.HueSaturationAdj
import de.photographics.core.adjust.HueRange
import de.photographics.core.adjust.LevelsChannel
import de.photographics.core.adjust.InvertAdj
import de.photographics.core.adjust.LevelsAdj
import de.photographics.core.adjust.PhotoFilterAdj
import de.photographics.core.adjust.PosterizeAdj
import de.photographics.core.adjust.ThresholdAdj
import de.photographics.core.adjust.VibranceAdj
import de.photographics.core.image.Colors
import kotlin.math.roundToInt

/** Einstellungsebenen im PSD-Format (Blöcke levl, curv, hue2, brit/CgEd, expA, vibA, blnc, blwh, phfl, nvrt, post, thrs). */
object PsdAdjustments {
    val KEYS = setOf("levl", "curv", "hue2", "hue ", "brit", "CgEd", "expA", "vibA", "blnc", "blwh", "phfl", "nvrt", "post", "thrs", "clrL", "mixr", "selc", "grdm")

    fun read(blocks: Map<String, PsdTaggedBlock>): Adjustment? = runCatching { readUnsafe(blocks) }.getOrNull()

    private fun readUnsafe(b: Map<String, PsdTaggedBlock>): Adjustment? {
        b["CgEd"]?.let { blk ->
            val d = PsdDescriptor.readVersioned(blk.data) ?: return@let
            return BrightnessContrastAdj(d.int("Brgh") ?: 0, d.int("Cntr") ?: 0, d.bool("useLegacy") ?: false)
        }
        // Nur „brit“ (sehr alte Dateien): immer das frühere Verfahren
        b["brit"]?.let { blk -> val r = BinaryReader(blk.data); return BrightnessContrastAdj(r.i16(), r.i16(), legacy = true) }
        b["levl"]?.let { blk ->
            val r = BinaryReader(blk.data); r.u16()
            // Datensatz 0 = RGB, 1..3 = Rot, Grün, Blau (je Eingabe Schwarz/Weiß, Ausgabe Schwarz/Weiß, Gamma·100)
            val ch = List(4) { runCatching {
                val inLo = r.u16(); val inHi = r.u16(); val outLo = r.u16(); val outHi = r.u16(); val gamma = r.u16()
                LevelsChannel(inLo, inHi, gamma / 100f, outLo, outHi)
            }.getOrNull() }
            val c0 = ch[0] ?: LevelsChannel()
            fun opt(c: LevelsChannel?) = c?.takeUnless { it.isIdentity }
            return LevelsAdj(c0.inBlack, c0.inWhite, c0.gamma, c0.outBlack, c0.outWhite, opt(ch[1]), opt(ch[2]), opt(ch[3]))
        }
        b["curv"]?.let { blk ->
            val r = BinaryReader(blk.data)
            val isMap = r.u8() != 0
            r.u16() // Version
            val bits = r.i32()
            val curves = arrayOfNulls<List<Pair<Int, Int>>>(4)
            for (i in 0 until 32) {
                if (bits and (1 shl i) == 0) continue
                val curve = if (isMap) {
                    val map = r.bytes(256)
                    // Abbildungskurve in Stützpunkte umwandeln (jeder 16. Wert)
                    (0..255 step 15).map { it to (map[it].toInt() and 0xFF) }
                } else {
                    val n = r.u16()
                    List(n) { val out = r.u16(); val inp = r.u16(); inp to out }
                }
                if (i < 4) curves[i] = curve
            }
            return CurvesAdj(curves[0] ?: listOf(0 to 0, 255 to 255), curves[1], curves[2], curves[3])
        }
        (b["hue2"] ?: b["hue "])?.let { blk ->
            val r = BinaryReader(blk.data); r.u16()
            val colorize = r.u8() != 0; r.u8()
            val cHue = r.i16(); val cSat = r.i16(); val cLight = r.i16()
            val mHue = r.i16(); val mSat = r.i16(); val mLight = r.i16()
            // Sechs Farbbereiche: Grenzen (Anfang Übergang, Anfang voll, Ende voll, Ende Übergang), Werte
            val ranges = runCatching {
                List(6) { HueRange(r.i16(), r.i16(), r.i16(), r.i16(), r.i16(), r.i16(), r.i16()) }
            }.getOrNull()?.takeIf { rs -> rs.all { x -> listOf(x.b1, x.b2, x.b3, x.b4).all { it in 0..360 } } } ?: HueRange.DEFAULTS
            return if (colorize) HueSaturationAdj(cHue, cSat, cLight, colorize = true, ranges = ranges)
            else HueSaturationAdj(mHue, mSat, mLight, false, ranges)
        }
        b["expA"]?.let { blk -> val r = BinaryReader(blk.data); r.u16(); return ExposureAdj(r.f32(), r.f32(), r.f32()) }
        b["vibA"]?.let { blk ->
            val d = PsdDescriptor.readVersioned(blk.data) ?: return@let
            return VibranceAdj(d.int("vibrance") ?: 0, d.int("Strt") ?: 0)
        }
        b["blnc"]?.let { blk ->
            val r = BinaryReader(blk.data)
            val sh = List(3) { r.i16() }; val mid = List(3) { r.i16() }; val hi = List(3) { r.i16() }
            val keep = if (r.remaining > 0) r.u8() != 0 else true
            return ColorBalanceAdj(sh, mid, hi, keep)
        }
        b["blwh"]?.let { blk ->
            val d = PsdDescriptor.readVersioned(blk.data) ?: return@let
            val tintColor = d.descriptor("tintColor")
            var hue = 35; var sat = 25
            if (tintColor != null) {
                val t = BlackWhiteAdj.tintFromRgb(tintColor.double("Rd  ") ?: 0.0, tintColor.double("Grn ") ?: 0.0, tintColor.double("Bl  ") ?: 0.0)
                hue = t.first; sat = t.second
            }
            return BlackWhiteAdj(
                d.int("Rd  ") ?: 40, d.int("Yllw") ?: 60, d.int("Grn ") ?: 40, d.int("Cyn ") ?: 60, d.int("Bl  ") ?: 20, d.int("Mgnt") ?: 80,
                d.bool("useTint") ?: false, hue, sat,
            )
        }
        b["phfl"]?.let { blk ->
            val r = BinaryReader(blk.data)
            val version = r.u16()
            var rgb: FloatArray? = null
            if (version == 3) {
                val x = r.i32() / 100.0; val y = r.i32() / 100.0; val z = r.i32() / 100.0
                rgb = srgbFromXyz(x, y, z)
            } else {
                val space = r.u16(); val c1 = r.u16(); val c2 = r.u16(); val c3 = r.u16(); r.u16()
                if (space == 0) rgb = floatArrayOf(c1 / 65535f, c2 / 65535f, c3 / 65535f)
            }
            val density = r.i32()
            val keep = r.u8() != 0
            return rgb?.let { PhotoFilterAdj.withColor(it[0], it[1], it[2], density, keep) } ?: PhotoFilterAdj(density = density, preserveLuminosity = keep)
        }
        if (b.containsKey("nvrt")) return InvertAdj
        b["post"]?.let { blk -> return PosterizeAdj(BinaryReader(blk.data).u16().coerceIn(2, 255)) }
        b["thrs"]?.let { blk -> return ThresholdAdj(BinaryReader(blk.data).u16().coerceIn(1, 255)) }
        b["grdm"]?.let { blk -> return readGradientMap(blk.data) }
        b["clrL"]?.let { blk -> return readColorLookup(blk.data) }
        // Kanalmixer: Version, Monochrom, 4 Ausgabekanäle × (R, G, B, K, Konstante) – nur RGB genutzt
        b["mixr"]?.let { blk ->
            val r = BinaryReader(blk.data); r.u16()
            val mono = r.u16() != 0
            val rows = List(3) { val v = List(5) { r.i16() }; listOf(v[0], v[1], v[2], v[4]) }
            return ChannelMixerAdj(rows, mono)
        }
        // Selektive Farbkorrektur: Version, Methode (1 = absolut), 10 × (C, M, Y, K), der erste reserviert
        b["selc"]?.let { blk ->
            val r = BinaryReader(blk.data); r.u16()
            val absolute = r.u16() == 1
            repeat(4) { r.i16() }
            return SelectiveColorAdj(List(9) { List(4) { r.i16() } }, absolute)
        }
        return null
    }

    /**
     * Farbtabelle: Version (u16 = 1), dann Descriptor (Version 16) mit der eingebetteten LUT-Datei
     * („LUT3DFileData“) und ihrem Format. Nicht unterstützte Arten (z. B. abstrakte ICC-Profile)
     * liefern null – der Block bleibt dann unverändert erhalten.
     */
    private fun readColorLookup(data: ByteArray): Adjustment? {
        if (data.size < 6) return null
        val d = PsdDescriptor.readVersioned(data.copyOfRange(2, data.size)) ?: return null
        val file = (d["LUT3DFileData"] as? PsdDescriptor.RawData)?.bytes ?: return null
        val format = (d["LUTFormat"] as? PsdDescriptor.EnumValue)?.value ?: "LUTFormatCUBE"
        val name = d.string("Nm  ")?.takeIf { it.isNotBlank() } ?: d.string("LUT3DFileName")?.substringBeforeLast('.') ?: "Farbtabelle"
        val is3dl = format.contains("3DL", ignoreCase = true)
        if (!is3dl && !format.contains("CUBE", ignoreCase = true)) return null
        val lut = runCatching { if (is3dl) Lut3D.parse3dl(String(file, Charsets.UTF_8), name) else Lut3D.parseCube(String(file, Charsets.UTF_8), name) }
            .getOrNull() ?: return null
        return ColorLookupAdj(name, lut, file, if (is3dl) "3DL" else "CUBE")
    }

    /**
     * Verlaufsumsetzung „grdm“: Version (1 oder 3), Umkehren, Dithern, ab Version 3 Methode (4 Zeichen), Name (Unicode),
     * Farbunterbrechungen (Lage, Mittelpunkt, Farbraum + 4 Werte, 2 Füllbytes), Deckkraftunterbrechungen,
     * dann 40 Bytes Verlaufseinstellungen (darin die Glättung „Interpolation“ 0..4096).
     */
    private fun readGradientMap(data: ByteArray): GradientMapAdj {
        val r = BinaryReader(data)
        val version = r.u16()
        val reverse = r.u8() != 0; val dither = r.u8() != 0
        val method = if (version >= 3) GradientMethod.fromPsKey(r.ascii(4)) else GradientMethod.CLASSIC
        val name = r.unicode()
        val stops = List(r.u16()) {
            val loc = r.i32(); val mid = r.i32(); val space = r.u16()
            val c = IntArray(4) { r.u16() }; r.u16()
            GradientColorStop(loc, mid, colorStructToRgb(space, c))
        }
        val opacity = List(r.u16()) { GradientOpacityStop(r.i32(), r.i32(), (r.u16() * 100 + 127) / 255) }
        val smooth = runCatching { r.u16(); r.u16() }.getOrDefault(4096)
        return GradientMapAdj(stops, opacity, method, smooth.coerceIn(0, 4096), reverse, dither, name)
    }

    /** Photoshop-Farbstruktur (Farbraum + 4 × 16 Bit) → RGB; CMYK und Lab vereinfacht (ohne Profil). */
    internal fun colorStructToRgb(space: Int, c: IntArray): Int {
        fun q(v: Double) = (v.coerceIn(0.0, 1.0) * 255.0).roundToInt()
        return when (space) {
            0 -> (q(c[0] / 65535.0) shl 16) or (q(c[1] / 65535.0) shl 8) or q(c[2] / 65535.0)
            1 -> Colors.hsbToRgb(c[0] / 65535f, c[1] / 65535f, c[2] / 65535f) and 0xFFFFFF
            2 -> {
                // Photoshop speichert CMYK invertiert (65535 = keine Farbe)
                val k = c[3] / 65535.0
                val r = q(c[0] / 65535.0 * k); val g = q(c[1] / 65535.0 * k); val b = q(c[2] / 65535.0 * k)
                (r shl 16) or (g shl 8) or b
            }
            7 -> {
                val xyz = DoubleArray(3); de.photographics.core.color.Pcs.labToXyz(c[0] / 100.0, c[1].toShort() / 100.0, c[2].toShort() / 100.0, xyz)
                val lin = doubleArrayOf(3.1339 * xyz[0] - 1.6169 * xyz[1] - 0.4906 * xyz[2], -0.9788 * xyz[0] + 1.9161 * xyz[1] + 0.0335 * xyz[2], 0.0719 * xyz[0] - 0.2290 * xyz[1] + 1.4052 * xyz[2])
                fun e(v: Double) = if (v <= 0.0031308) v * 12.92 else 1.055 * Math.pow(v.coerceAtLeast(0.0), 1 / 2.4) - 0.055
                (q(e(lin[0])) shl 16) or (q(e(lin[1])) shl 8) or q(e(lin[2]))
            }
            8 -> { val v = q(1 - c[0] / 10000.0); v * 0x010101 }
            else -> 0
        }
    }

    private fun writeGradientMap(a: GradientMapAdj): ByteArray {
        val w = BinaryWriter()
        w.u16(3); w.u8(if (a.reverse) 1 else 0); w.u8(if (a.dither) 1 else 0); w.ascii(a.method.psKey)
        w.unicode(a.name)
        w.u16(a.stops.size)
        for (s in a.stops.sortedBy { it.location }) {
            w.i32(s.location); w.i32(s.midpoint); w.u16(0)
            w.u16(((s.color shr 16) and 0xFF) * 257); w.u16(((s.color shr 8) and 0xFF) * 257); w.u16((s.color and 0xFF) * 257); w.u16(0); w.u16(0)
        }
        w.u16(a.opacityStops.size)
        for (s in a.opacityStops.sortedBy { it.location }) { w.i32(s.location); w.i32(s.midpoint); w.u16((s.opacity * 255 + 50) / 100) }
        // Verlaufseinstellungen wie Photoshop 2026 (Erweiterung 2, Glättung, Länge 32, Farbmodell 3, Grenzen 0/100 %)
        w.u16(2); w.u16(a.smoothness); w.u16(32); w.u16(0); w.i32(0); w.u16(0); w.u16(0); w.i32(2048)
        w.u16(3); repeat(4) { w.u16(0) }; repeat(4) { w.u16(0x8000) }; w.i32(0)
        return w.toByteArray()
    }

    private fun writeColorLookup(a: ColorLookupAdj): ByteArray {
        // Eingebaute Looks werden als .cube-Datei eingebettet, damit Photoshop sie ebenfalls lesen kann
        val file = a.fileData ?: a.lut?.toCube() ?: ByteArray(0)
        val is3dl = a.fileData != null && a.fileFormat == "3DL"
        val d = PsdDescriptor("null").apply {
            this["lookupType"] = PsdDescriptor.EnumValue("colorLookupType", "3DLUT")
            this["Nm  "] = a.lutName
            this["Dthr"] = true
            this["LUTFormat"] = PsdDescriptor.EnumValue("LUTFormatType", if (is3dl) "LUTFormat3DL" else "LUTFormatCUBE")
            this["LUT3DFileData"] = PsdDescriptor.RawData(file)
            this["LUT3DFileName"] = a.lutName + if (is3dl) ".3dl" else ".cube"
        }
        val w = BinaryWriter()
        w.u16(1)
        w.bytes(PsdDescriptor.writeVersioned(d))
        return w.toByteArray()
    }

    /** XYZ (D50, 0..100) → sRGB (0..1, mit Gammakurve). */
    private fun srgbFromXyz(x: Double, y: Double, z: Double): FloatArray {
        val r = 3.1339 * x / 100 - 1.6169 * y / 100 - 0.4906 * z / 100
        val g = -0.9788 * x / 100 + 1.9161 * y / 100 + 0.0335 * z / 100
        val bb = 0.0719 * x / 100 - 0.2290 * y / 100 + 1.4052 * z / 100
        fun enc(v: Double): Float { val c = v.coerceIn(0.0, 1.0); return (if (c <= 0.0031308) 12.92 * c else 1.055 * Math.pow(c, 1 / 2.4) - 0.055).toFloat() }
        return floatArrayOf(enc(r), enc(g), enc(bb))
    }

    /** Liefert die zu schreibenden Zusatzblöcke (Schlüssel, Daten). */
    fun write(a: Adjustment): List<Pair<String, ByteArray>> {
        val w = BinaryWriter()
        return when (a) {
            is BrightnessContrastAdj -> {
                w.u16(a.brightness and 0xFFFF); w.u16(a.contrast and 0xFFFF); w.u16(127); w.u8(0); w.u8(0)
                val d = PsdDescriptor("null").apply {
                    this["Vrsn"] = 1; this["Brgh"] = a.brightness; this["Cntr"] = a.contrast; this["means"] = 127
                    this["Lab "] = false; this["useLegacy"] = a.legacy; this["Auto"] = false
                }
                listOf("brit" to w.toByteArray(), "CgEd" to PsdDescriptor.writeVersioned(d))
            }
            is LevelsAdj -> {
                w.u16(2)
                for (i in 0 until 29) {
                    val c = if (i < 4) a.channel(i) else LevelsChannel()
                    w.u16(c.inBlack); w.u16(c.inWhite); w.u16(c.outBlack); w.u16(c.outWhite); w.u16((c.gamma * 100).roundToInt().coerceIn(10, 999))
                }
                listOf("levl" to w.toByteArray())
            }
            is CurvesAdj -> {
                val curves = listOf(a.master, a.red, a.green, a.blue)
                var bits = 0
                curves.forEachIndexed { i, c -> if (c != null) bits = bits or (1 shl i) }
                fun points(c: List<Pair<Int, Int>>) {
                    val pts = c.sortedBy { it.first }
                    w.u16(pts.size)
                    for ((inp, out) in pts) { w.u16(out); w.u16(inp) }
                }
                w.u8(0); w.u16(1); w.i32(bits)
                for (c in curves) if (c != null) points(c)
                // Erweiterung „Crv “ (Version 4) mit denselben Kurven, wie Photoshop sie zusätzlich schreibt
                w.ascii("Crv "); w.u16(4); w.i32(curves.count { it != null })
                curves.forEachIndexed { i, c -> if (c != null) { w.u16(i); points(c) } }
                listOf("curv" to w.toByteArray())
            }
            is HueSaturationAdj -> {
                w.u16(2); w.u8(if (a.colorize) 1 else 0); w.u8(0)
                if (a.colorize) { w.u16(((a.hue + 360) % 360) and 0xFFFF); w.u16(a.saturation.coerceIn(0, 100) and 0xFFFF); w.u16(a.lightness and 0xFFFF); w.zeros(6) }
                else { w.u16(0); w.u16(25); w.u16(0); w.u16(a.hue and 0xFFFF); w.u16(a.saturation and 0xFFFF); w.u16(a.lightness and 0xFFFF) }
                // Sechs Farbbereiche (Rot, Gelb, Grün, Cyan, Blau, Magenta): Grenzen und Werte
                for (x in a.ranges.take(6)) {
                    for (v in intArrayOf(x.b1, x.b2, x.b3, x.b4, x.hue, x.saturation, x.lightness)) w.u16(v and 0xFFFF)
                }
                listOf("hue2" to w.toByteArray())
            }
            is ExposureAdj -> { w.u16(1); w.f32(a.exposure); w.f32(a.offset); w.f32(a.gamma); listOf("expA" to w.toByteArray()) }
            is VibranceAdj -> {
                val d = PsdDescriptor("null").apply { this["vibrance"] = a.vibrance; this["Strt"] = a.saturation }
                listOf("vibA" to PsdDescriptor.writeVersioned(d))
            }
            is ColorBalanceAdj -> {
                for (l in listOf(a.shadows, a.midtones, a.highlights)) l.forEach { w.u16(it and 0xFFFF) }
                w.u8(if (a.preserveLuminosity) 1 else 0); w.u8(0)
                listOf("blnc" to w.toByteArray())
            }
            is BlackWhiteAdj -> {
                val rgb = FloatArray(3); Colors.hslToRgb(a.tintHue.toFloat(), a.tintSaturation / 100f, 0.5f, rgb)
                val d = PsdDescriptor("null").apply {
                    this["Rd  "] = a.red; this["Yllw"] = a.yellow; this["Grn "] = a.green
                    this["Cyn "] = a.cyan; this["Bl  "] = a.blue; this["Mgnt"] = a.magenta
                    this["useTint"] = a.tint
                    this["tintColor"] = PsdDescriptor("RGBC").apply {
                        this["Rd  "] = (rgb[0] * 255.0); this["Grn "] = (rgb[1] * 255.0); this["Bl  "] = (rgb[2] * 255.0)
                    }
                    this["bwPresetKind"] = 1
                    this["blackAndWhitePresetFileName"] = ""
                }
                listOf("blwh" to PsdDescriptor.writeVersioned(d))
            }
            is PhotoFilterAdj -> {
                val c = a.color
                w.u16(2); w.u16(0)
                w.u16(((c shr 16) and 0xFF) * 257); w.u16(((c shr 8) and 0xFF) * 257); w.u16((c and 0xFF) * 257); w.u16(0)
                // Wie Photoshop: nach dem Luminanz-Flag drei Füllbytes (Blocklänge 20) – mit 18 Bytes öffnet Photoshop die Datei nicht
                w.i32(a.density); w.u8(if (a.preserveLuminosity) 1 else 0); w.zeros(3)
                listOf("phfl" to w.toByteArray())
            }
            InvertAdj -> listOf("nvrt" to ByteArray(0))
            is PosterizeAdj -> { w.u16(a.levels); w.u16(0); listOf("post" to w.toByteArray()) }
            is ThresholdAdj -> { w.u16(a.level); w.u16(0); listOf("thrs" to w.toByteArray()) }
            is GradientMapAdj -> listOf("grdm" to writeGradientMap(a))
            is ColorLookupAdj -> listOf("clrL" to writeColorLookup(a))
            is ChannelMixerAdj -> {
                w.u16(1); w.u16(if (a.monochrome) 1 else 0)
                for (o in 0 until 4) {
                    val row = a.rows.getOrNull(o)
                    if (row == null) repeat(5) { w.u16(0) } else { w.u16(row[0] and 0xFFFF); w.u16(row[1] and 0xFFFF); w.u16(row[2] and 0xFFFF); w.u16(0); w.u16(row[3] and 0xFFFF) }
                }
                listOf("mixr" to w.toByteArray())
            }
            is SelectiveColorAdj -> {
                w.u16(1); w.u16(if (a.absolute) 1 else 0)
                repeat(4) { w.u16(0) }
                for (r in a.values) r.forEach { w.u16(it and 0xFFFF) }
                listOf("selc" to w.toByteArray())
            }
        }
    }
}
