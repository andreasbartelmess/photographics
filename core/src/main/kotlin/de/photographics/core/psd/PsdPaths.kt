package de.photographics.core.psd

import de.photographics.core.vector.Anchor
import de.photographics.core.vector.PathOp
import de.photographics.core.vector.ShapeStroke
import de.photographics.core.vector.SubPath
import de.photographics.core.vector.VectorPath

/**
 * Photoshop-Pfaddatensätze (je 26 Byte): gesicherte Pfade (Bildressourcen 2000–2997, Arbeitspfad
 * 1025) und Vektormasken von Formebenen (Block „vmsk“). Koordinaten als 8.24-Festkomma relativ zu
 * Dokumentbreite und -höhe, jeweils y vor x.
 */
object PsdPaths {
    const val WORK_PATH = 1025
    const val FIRST_SAVED = 2000
    const val LAST_SAVED = 2997
    /** Beschneidungspfad: Pascal-Name des Pfads, Kurvennäherung 16.16, Füllregel (Photoshop 2026: 1). */
    const val CLIPPING_PATH = 2999

    fun readClippingPath(data: ByteArray): Pair<String, Float>? = runCatching {
        val r = BinaryReader(data)
        val name = r.pascal(1)
        name to (if (r.remaining >= 4) r.i32() / 65536f else 0f)
    }.getOrNull()

    fun clippingPath(name: String, flatness: Float): ByteArray = BinaryWriter().also {
        it.pascal(name, 1); it.i32(Math.round(flatness * 65536.0).toInt()); it.u16(1)
    }.toByteArray()

    fun decode(data: ByteArray, w: Int, h: Int): VectorPath {
        val r = BinaryReader(data)
        val subs = ArrayList<SubPath>()
        var cur: ArrayList<Anchor>? = null
        var closed = false
        var op = PathOp.ADD
        var remaining = 0
        fun fix() = r.i32() / 16777216.0
        while (r.pos + 26 <= data.size) {
            val start = r.pos
            when (val sel = r.u16()) {
                0, 3 -> {
                    cur?.let { if (it.isNotEmpty()) subs += SubPath(it, closed, op) }
                    // Längendatensatz: Anzahl, Pfadvorgang (Photoshop: 0 = ausschließen, 1 = kombinieren,
                    // 2 = subtrahieren, 3 = Schnittmenge; ältere Dateien 0xFFFF = kombinieren)
                    remaining = r.u16(); closed = sel == 0; cur = ArrayList()
                    op = r.i16().let { if (it < 0) PathOp.ADD else PathOp.ofPsd(it) }
                }
                1, 2, 4, 5 -> {
                    val iy = fix() * h; val ix = fix() * w
                    val ay = fix() * h; val ax = fix() * w
                    val oy = fix() * h; val ox = fix() * w
                    if (remaining > 0) { cur?.add(Anchor(ax, ay, ix, iy, ox, oy, smooth = sel == 1 || sel == 4)); remaining-- }
                }
                else -> {}
            }
            r.pos = start + 26
        }
        cur?.let { if (it.isNotEmpty()) subs += SubPath(it, closed, op) }
        return VectorPath(subs)
    }

    /** Anfangsfüllregel (Datensatz 8): true = Füllung beginnt mit allen Pixeln. */
    fun initialFillAll(data: ByteArray): Boolean {
        var pos = 0
        while (pos + 26 <= data.size) {
            val sel = ((data[pos].toInt() and 0xFF) shl 8) or (data[pos + 1].toInt() and 0xFF)
            if (sel == 8) return (((data[pos + 2].toInt() and 0xFF) shl 8) or (data[pos + 3].toInt() and 0xFF)) == 1
            pos += 26
        }
        return false
    }

    fun encode(p: VectorPath, w: Int, h: Int, startFull: Boolean = false): ByteArray {
        val b = BinaryWriter()
        // Füllregel- und Anfangsfüllregel-Datensatz am Anfang (wie Photoshop 2026)
        b.u16(6); b.zeros(24)
        b.u16(8); b.u16(if (startFull) 1 else 0); b.zeros(22)
        fun fix(v: Double, size: Int) = Math.round(v / size * 16777216.0).toInt()
        var index = 0
        for (s in p.subpaths) {
            if (s.anchors.isEmpty()) continue
            // Längendatensatz wie Photoshop: Anzahl, Pfadvorgang, 1, 6 × 0, Nummer des Teilpfads
            b.u16(if (s.closed) 0 else 3); b.u16(s.anchors.size); b.u16(s.op.psd); b.u16(1); b.zeros(6); b.u16(index++); b.zeros(10)
            for (a in s.anchors) {
                b.u16(if (s.closed) (if (a.smooth) 1 else 2) else (if (a.smooth) 4 else 5))
                b.i32(fix(a.inY, h)); b.i32(fix(a.inX, w))
                b.i32(fix(a.y, h)); b.i32(fix(a.x, w))
                b.i32(fix(a.outY, h)); b.i32(fix(a.outX, w))
            }
        }
        return b.toByteArray()
    }

    /** Vektormaske einer Formebene (Block „vmsk“: Version 3, Flags, Datensätze). */
    fun vectorMask(p: VectorPath, w: Int, h: Int): ByteArray = BinaryWriter().also { it.i32(3); it.i32(0); it.bytes(encode(p, w, h)) }.toByteArray()

    fun readVectorMask(data: ByteArray, w: Int, h: Int): VectorPath? = if (data.size < 8) null else decode(data.copyOfRange(8, data.size), w, h)

    /** Volltonfüllung (Block „SoCo“). */
    fun solidColor(c: Int): ByteArray = PsdDescriptor.writeVersioned(PsdDescriptor().apply {
        this["Clr "] = PsdDescriptor("RGBC").apply {
            this["Rd  "] = ((c shr 16) and 0xFF).toDouble(); this["Grn "] = ((c shr 8) and 0xFF).toDouble(); this["Bl  "] = (c and 0xFF).toDouble()
        }
    })

    fun readSolidColor(data: ByteArray): Int? = PsdDescriptor.readVersioned(data)?.descriptor("Clr ")?.let { PsdEffects.color(it) or 0xFF000000.toInt() }

    /** Konturdaten einer Form (Block „vstk“), wie Photoshop sie für Formebenen schreibt. */
    fun stroke(s: ShapeStroke?, hasFill: Boolean): ByteArray = PsdDescriptor.writeVersioned(PsdDescriptor("strokeStyle").apply {
        val c = s?.color ?: 0xFF000000.toInt()
        this["strokeStyleVersion"] = 2
        this["strokeEnabled"] = s != null && s.width > 0f
        this["fillEnabled"] = hasFill
        this["strokeStyleLineWidth"] = PsdDescriptor.UnitFloat("#Pxl", (s?.width ?: 1f).toDouble())
        this["strokeStyleLineDashOffset"] = PsdDescriptor.UnitFloat("#Pnt", 0.0)
        this["strokeStyleMiterLimit"] = 100.0
        this["strokeStyleLineCapType"] = PsdDescriptor.EnumValue("strokeStyleLineCapType", "strokeStyleButtCap")
        this["strokeStyleLineJoinType"] = PsdDescriptor.EnumValue("strokeStyleLineJoinType", "strokeStyleRoundJoin")
        this["strokeStyleLineAlignment"] = PsdDescriptor.EnumValue("strokeStyleLineAlignment", when (s?.align) {
            ShapeStroke.Align.INSIDE -> "strokeStyleAlignInside"; ShapeStroke.Align.OUTSIDE -> "strokeStyleAlignOutside"; else -> "strokeStyleAlignCenter"
        })
        this["strokeStyleScaleLock"] = false
        this["strokeStyleStrokeAdjust"] = false
        this["strokeStyleLineDashSet"] = emptyList<Any>()
        this["strokeStyleBlendMode"] = PsdDescriptor.EnumValue("BlnM", "Nrml")
        this["strokeStyleOpacity"] = PsdDescriptor.UnitFloat("#Prc", (c ushr 24) * 100.0 / 255.0)
        this["strokeStyleContent"] = PsdDescriptor("solidColorLayer").apply {
            this["Clr "] = PsdDescriptor("RGBC").apply {
                this["Rd  "] = ((c shr 16) and 0xFF).toDouble(); this["Grn "] = ((c shr 8) and 0xFF).toDouble(); this["Bl  "] = (c and 0xFF).toDouble()
            }
        }
        this["strokeStyleResolution"] = 72.0
    })

    /** Kontur und Füllung-an aus „vstk“; null = keine Konturdaten. */
    fun readStroke(data: ByteArray): Pair<ShapeStroke?, Boolean>? {
        val d = PsdDescriptor.readVersioned(data) ?: return null
        val fillOn = d.bool("fillEnabled") ?: true
        if (d.bool("strokeEnabled") != true) return null to fillOn
        val width = d.double("strokeStyleLineWidth")?.toFloat() ?: 1f
        val color = d.descriptor("strokeStyleContent")?.descriptor("Clr ")?.let { PsdEffects.color(it) } ?: 0
        val opacity = d.double("strokeStyleOpacity") ?: 100.0
        val align = when ((d["strokeStyleLineAlignment"] as? PsdDescriptor.EnumValue)?.value) {
            "strokeStyleAlignInside" -> ShapeStroke.Align.INSIDE; "strokeStyleAlignOutside" -> ShapeStroke.Align.OUTSIDE; else -> ShapeStroke.Align.CENTER
        }
        return ShapeStroke(width, ((opacity * 2.55).toInt().coerceIn(0, 255) shl 24) or (color and 0xFFFFFF), align) to fillOn
    }
}
