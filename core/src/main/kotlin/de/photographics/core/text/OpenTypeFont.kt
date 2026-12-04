package de.photographics.core.text

import java.io.IOException

/**
 * OpenType-Schrift (TrueType- oder CFF-Umrisse, auch aus Sammlungen .ttc/.otc), ohne Abhängigkeiten
 * gelesen. Liefert, was der Textsatz braucht: Zeichen → Glyphe (cmap), Vorschübe und Metriken,
 * Unterstreichung, Hoch-/Tiefstellung (OS/2), Unterschneidung (GPOS „kern“ oder alte kern-Tabelle),
 * Ersetzungen für OpenType-Funktionen (GSUB: Ligaturen, Kapitälchen, Ziffernformen …) und Umrisse.
 *
 * Variable Schriften werden in ihrer Grundausprägung gelesen (benannte Instanzen siehe [instances]).
 */
class OpenTypeFont private constructor(private val d: ByteArray, private val base: Int) {
    private val tables = HashMap<String, Pair<Int, Int>>()

    val unitsPerEm: Int
    val numGlyphs: Int
    val ascender: Int
    val descender: Int
    val lineGap: Int
    private val numHMetrics: Int
    private val locFormat: Int

    /** Namen aus der name-Tabelle. */
    val family: String
    val subfamily: String
    val fullName: String
    val postScriptName: String
    /** Typografische Familie/Schnitt (IDs 16/17), falls vorhanden. */
    val typoFamily: String
    val typoSubfamily: String

    val weight: Int
    val widthClass: Int
    val italic: Boolean
    val italicAngle: Double
    val capHeight: Int
    val xHeight: Int
    val underlinePosition: Int
    val underlineThickness: Int
    val strikeoutPosition: Int
    val strikeoutSize: Int
    val typoAscender: Int
    val typoDescender: Int
    val typoLineGap: Int
    val winAscent: Int
    val winDescent: Int
    val superSize: Int
    val superOffsetY: Int
    val subSize: Int
    val subOffsetY: Int

    private val cmap: Cmap
    private val cff: Cff?
    private val glyfOff: Int
    private val locaOff: Int
    private val hmtxOff: Int

    init {
        if (base + 12 > d.size) throw IOException("Schrift zu kurz")
        val n = u16(base + 4)
        for (i in 0 until n) {
            val r = base + 12 + i * 16
            val tag = String(d, r, 4, Charsets.ISO_8859_1)
            val off = u32(r + 8).toInt(); val len = u32(r + 12).toInt()
            if (off >= 0 && off + len <= d.size) tables[tag] = off to len
        }
        val head = t("head") ?: throw IOException("Schrift ohne head")
        unitsPerEm = u16(head + 18).coerceAtLeast(16)
        locFormat = s16(head + 50)
        numGlyphs = t("maxp")?.let { u16(it + 4) } ?: 0
        val hhea = t("hhea") ?: throw IOException("Schrift ohne hhea")
        ascender = s16(hhea + 4); descender = s16(hhea + 6); lineGap = s16(hhea + 8)
        numHMetrics = u16(hhea + 34).coerceAtLeast(1)
        hmtxOff = t("hmtx") ?: throw IOException("Schrift ohne hmtx")

        val names = readNames()
        family = names[1] ?: names[16] ?: "Unbekannt"
        subfamily = names[2] ?: names[17] ?: "Regular"
        fullName = names[4] ?: "$family $subfamily"
        postScriptName = names[6] ?: fullName.replace(" ", "")
        typoFamily = names[16] ?: family
        typoSubfamily = names[17] ?: subfamily

        val os2 = t("OS/2")
        weight = os2?.let { u16(it + 4) } ?: if ("bold" in subfamily.lowercase()) 700 else 400
        widthClass = os2?.let { u16(it + 6) } ?: 5
        val fsSel = os2?.let { u16(it + 62) } ?: 0
        val post = t("post")
        italicAngle = post?.let { s32(it + 4) / 65536.0 } ?: 0.0
        italic = (fsSel and 1) != 0 || (fsSel and 0x200) != 0 || italicAngle != 0.0 ||
            subfamily.lowercase().let { "italic" in it || "oblique" in it || "kursiv" in it }
        underlinePosition = post?.let { s16(it + 8) } ?: -unitsPerEm / 10
        underlineThickness = post?.let { s16(it + 10) }?.takeIf { it > 0 } ?: (unitsPerEm / 20)
        subSize = os2?.let { s16(it + 12) }?.takeIf { it > 0 } ?: (unitsPerEm * 0.65).toInt()
        subOffsetY = os2?.let { s16(it + 16) } ?: (unitsPerEm * 0.14).toInt()
        superSize = os2?.let { s16(it + 20) }?.takeIf { it > 0 } ?: (unitsPerEm * 0.65).toInt()
        superOffsetY = os2?.let { s16(it + 24) } ?: (unitsPerEm * 0.48).toInt()
        strikeoutSize = os2?.let { s16(it + 26) }?.takeIf { it > 0 } ?: underlineThickness
        strikeoutPosition = os2?.let { s16(it + 28) }?.takeIf { it > 0 } ?: (unitsPerEm * 0.26).toInt()
        val ver = os2?.let { u16(it) } ?: 0
        val len = os2?.let { tables["OS/2"]!!.second } ?: 0
        typoAscender = if (len >= 78) s16(os2!! + 68) else ascender
        typoDescender = if (len >= 78) s16(os2!! + 70) else descender
        typoLineGap = if (len >= 78) s16(os2!! + 72) else lineGap
        winAscent = if (len >= 78) u16(os2!! + 74) else ascender
        winDescent = if (len >= 78) u16(os2!! + 76) else -descender
        xHeight = if (ver >= 2 && len >= 90) s16(os2!! + 86) else (unitsPerEm * 0.5).toInt()
        capHeight = if (ver >= 2 && len >= 90) s16(os2!! + 88) else (unitsPerEm * 0.7).toInt()

        cmap = Cmap(this)
        cff = (t("CFF ") ?: t("CFF2"))?.let { off -> Cff(d, off, tables["CFF "]?.second ?: tables["CFF2"]!!.second, cff2 = tables["CFF "] == null) }
        glyfOff = t("glyf") ?: -1
        locaOff = t("loca") ?: -1
        if (cff == null && (glyfOff < 0 || locaOff < 0)) throw IOException("Schrift ohne Umrisse (nur Bitmaps?)")
    }

    // ---------------------------------------------------------------- Lesen

    internal fun t(tag: String): Int? = tables[tag]?.first
    internal fun tableLen(tag: String): Int = tables[tag]?.second ?: 0
    internal fun u8(o: Int) = d[o].toInt() and 0xFF
    internal fun u16(o: Int) = ((d[o].toInt() and 0xFF) shl 8) or (d[o + 1].toInt() and 0xFF)
    internal fun s16(o: Int) = u16(o).toShort().toInt()
    internal fun u32(o: Int) = (u16(o).toLong() shl 16) or u16(o + 2).toLong()
    internal fun s32(o: Int) = (u16(o) shl 16) or u16(o + 2)

    private fun readNames(): Map<Int, String> {
        val n = t("name") ?: return emptyMap()
        val count = u16(n + 2); val strings = n + u16(n + 4)
        val best = HashMap<Int, Pair<Int, String>>()
        for (i in 0 until count) {
            val r = n + 6 + i * 12
            val pid = u16(r); val eid = u16(r + 2); val lang = u16(r + 4); val id = u16(r + 6)
            val len = u16(r + 8); val off = strings + u16(r + 10)
            if (off + len > d.size) continue
            val score = when {
                pid == 3 && lang == 0x409 -> 4
                pid == 3 && (lang and 0xFF) == 0x09 -> 3
                pid == 0 -> 2
                pid == 3 -> 1
                pid == 1 && eid == 0 && lang == 0 -> 1
                else -> 0
            }
            if (score == 0) continue
            val s = if (pid == 1) String(d, off, len, Charsets.ISO_8859_1) else String(d, off, len, Charsets.UTF_16BE)
            if ((best[id]?.first ?: -1) < score) best[id] = score to s.trim()
        }
        return best.mapValues { it.value.second }
    }

    // ---------------------------------------------------------------- Glyphen und Metriken

    /** Glyphe für einen Unicode-Codepunkt (0 = .notdef). */
    fun glyph(cp: Int): Int = cmap.lookup(cp)

    /** Variante für Codepunkt + Variationsselektor (Format 14), sonst [glyph]. */
    fun hasGlyph(cp: Int) = glyph(cp) != 0

    /** Vorschub in Schrifteinheiten. */
    fun advance(gid: Int): Int {
        val i = if (gid < numHMetrics) gid else numHMetrics - 1
        return u16(hmtxOff + i * 4)
    }

    /** Linker Seitenabstand in Schrifteinheiten. */
    fun leftSideBearing(gid: Int): Int =
        if (gid < numHMetrics) s16(hmtxOff + gid * 4 + 2) else s16(hmtxOff + numHMetrics * 4 + (gid - numHMetrics) * 2)

    /** Umriss der Glyphe in Schrifteinheiten (y nach oben). */
    fun outline(gid: Int): GlyphPath {
        val p = GlyphPath()
        if (gid < 0 || gid >= numGlyphs) return p
        if (cff != null) cff.outline(gid, p) else glyfOutline(gid, p, 1.0, 0.0, 0.0, 1.0, 0.0, 0.0, 0)
        return p
    }

    private fun glyfOutline(gid: Int, p: GlyphPath, a: Double, b: Double, c: Double, dd: Double, e: Double, f: Double, depth: Int) {
        if (depth > 8) return
        val start = if (locFormat == 0) u16(locaOff + gid * 2) * 2L else u32(locaOff + gid * 4)
        val end = if (locFormat == 0) u16(locaOff + gid * 2 + 2) * 2L else u32(locaOff + gid * 4 + 4)
        if (end <= start) return
        val g = glyfOff + start.toInt()
        val nc = s16(g)
        if (nc >= 0) simpleGlyph(g, nc, p, a, b, c, dd, e, f) else compositeGlyph(g, p, a, b, c, dd, e, f, depth)
    }

    private fun simpleGlyph(g: Int, nc: Int, p: GlyphPath, a: Double, b: Double, c: Double, dd: Double, e: Double, f: Double) {
        if (nc == 0) return
        val ends = IntArray(nc) { u16(g + 10 + it * 2) }
        val np = ends[nc - 1] + 1
        var o = g + 10 + nc * 2
        val insLen = u16(o); o += 2 + insLen
        val flags = IntArray(np)
        var i = 0
        while (i < np) {
            val fl = u8(o++); flags[i++] = fl
            if (fl and 8 != 0) { var r = u8(o++); while (r-- > 0 && i < np) flags[i++] = fl }
        }
        val xs = IntArray(np); val ys = IntArray(np)
        var v = 0
        for (k in 0 until np) {
            val fl = flags[k]
            if (fl and 2 != 0) { val dx = u8(o++); v += if (fl and 16 != 0) dx else -dx }
            else if (fl and 16 == 0) { v += s16(o); o += 2 }
            xs[k] = v
        }
        v = 0
        for (k in 0 until np) {
            val fl = flags[k]
            if (fl and 4 != 0) { val dy = u8(o++); v += if (fl and 32 != 0) dy else -dy }
            else if (fl and 32 == 0) { v += s16(o); o += 2 }
            ys[k] = v
        }
        fun mx(k: Int) = a * xs[k] + c * ys[k] + e
        fun my(k: Int) = b * xs[k] + dd * ys[k] + f
        var s = 0
        for (ci in 0 until nc) {
            val en = ends[ci]
            val n = en - s + 1
            if (n <= 0) { s = en + 1; continue }
            fun on(k: Int) = flags[s + k] and 1 != 0
            // Startpunkt: erster Punkt auf der Kurve, sonst der letzte, sonst Mitte zwischen beiden
            val sx: Double; val sy: Double; val from: Int; val to: Int
            when {
                on(0) -> { sx = mx(s); sy = my(s); from = 1; to = n }
                on(n - 1) -> { sx = mx(s + n - 1); sy = my(s + n - 1); from = 0; to = n - 1 }
                else -> { sx = (mx(s) + mx(s + n - 1)) / 2; sy = (my(s) + my(s + n - 1)) / 2; from = 0; to = n }
            }
            p.moveTo(sx, sy)
            var hasCtrl = false; var cx = 0.0; var cy = 0.0
            for (k in from until to) {
                val x = mx(s + k); val y = my(s + k)
                if (on(k)) {
                    if (hasCtrl) { p.quadTo(cx, cy, x, y); hasCtrl = false } else p.lineTo(x, y)
                } else {
                    if (hasCtrl) p.quadTo(cx, cy, (cx + x) / 2, (cy + y) / 2)
                    cx = x; cy = y; hasCtrl = true
                }
            }
            if (hasCtrl) p.quadTo(cx, cy, sx, sy)
            p.close()
            s = en + 1
        }
    }

    private fun compositeGlyph(g0: Int, p: GlyphPath, a: Double, b: Double, c: Double, dd: Double, e: Double, f: Double, depth: Int) {
        var o = g0 + 10
        while (true) {
            val fl = u16(o); val gi = u16(o + 2); o += 4
            val dx: Double; val dy: Double
            if (fl and 1 != 0) { dx = s16(o).toDouble(); dy = s16(o + 2).toDouble(); o += 4 }
            else { dx = d[o].toDouble(); dy = d[o + 1].toDouble(); o += 2 }
            var xa = 1.0; var xb = 0.0; var ya = 0.0; var yb = 1.0
            fun f2(o: Int) = s16(o) / 16384.0
            when {
                fl and 8 != 0 -> { xa = f2(o); yb = xa; o += 2 }
                fl and 0x40 != 0 -> { xa = f2(o); yb = f2(o + 2); o += 4 }
                fl and 0x80 != 0 -> { xa = f2(o); xb = f2(o + 2); ya = f2(o + 4); yb = f2(o + 6); o += 8 }
            }
            // Nur Verschiebungen als xy-Werte (Punktangleichung ist selten und hier nicht nötig)
            val tx = if (fl and 2 != 0) dx else 0.0; val ty = if (fl and 2 != 0) dy else 0.0
            // Komponente: erst eigene Matrix (xa, xb, ya, yb, tx, ty), dann die äußere
            val na = a * xa + c * xb; val nb = b * xa + dd * xb
            val nc = a * ya + c * yb; val nd = b * ya + dd * yb
            val ne = a * tx + c * ty + e; val nf = b * tx + dd * ty + f
            glyfOutline(gi, p, na, nb, nc, nd, ne, nf, depth + 1)
            if (fl and 0x20 == 0) break
        }
    }

    // ---------------------------------------------------------------- Layout-Tabellen

    private val gposKern: PairKerning? by lazy { runCatching { Gpos(this).kerning() }.getOrNull() }
    private val kernTable: Map<Long, Int>? by lazy { runCatching { legacyKern() }.getOrNull() }
    private val gsub: Gsub? by lazy { runCatching { t("GSUB")?.let { Gsub(this, it) } }.getOrNull() }

    /** Unterschneidung zwischen zwei Glyphen in Schrifteinheiten (Vorschub der ersten). */
    fun kerning(left: Int, right: Int): Int {
        gposKern?.let { return it.get(left, right) }
        return kernTable?.get((left.toLong() shl 32) or right.toLong()) ?: 0
    }

    val hasKerning get() = gposKern != null || !kernTable.isNullOrEmpty()

    /** OpenType-Funktionen der Schrift (GSUB), z. B. "liga", "smcp". */
    val gsubFeatures: Set<String> get() = gsub?.features ?: emptySet()

    /** Glyphenfolge mit den OpenType-Funktionen [features] umformen (Länge kann sich ändern). */
    fun substitute(glyphs: GlyphRun, features: Set<String>): GlyphRun = gsub?.apply(glyphs, features) ?: glyphs

    private fun legacyKern(): Map<Long, Int>? {
        val k = t("kern") ?: return null
        if (u16(k) != 0) return null
        val n = u16(k + 2)
        var o = k + 4
        val m = HashMap<Long, Int>()
        repeat(n) {
            val len = u16(o + 2); val cov = u16(o + 4)
            if ((cov ushr 8) == 0 && (cov and 1) != 0) {
                val pairs = u16(o + 6)
                for (i in 0 until pairs) {
                    val r = o + 14 + i * 6
                    m[(u16(r).toLong() shl 32) or u16(r + 2).toLong()] = s16(r + 4)
                }
            }
            o += len
        }
        return m
    }

    /** Benannte Instanzen einer variablen Schrift (fvar): Name → Achsenwerte. */
    val instances: List<String> by lazy {
        val fv = t("fvar") ?: return@lazy emptyList()
        val axesOff = fv + u16(fv + 4); val axisCount = u16(fv + 8); val axisSize = u16(fv + 10)
        val count = u16(fv + 12); val instSize = u16(fv + 14)
        val names = readNameIds()
        (0 until count).mapNotNull { i -> names[u16(axesOff + axisCount * axisSize + i * instSize)] }
    }

    private fun readNameIds(): Map<Int, String> = readNames()

    companion object {
        /** Alle Schriften einer Datei (bei Sammlungen mehrere). */
        fun load(bytes: ByteArray): List<OpenTypeFont> {
            if (bytes.size < 12) throw IOException("Keine Schriftdatei")
            val tag = String(bytes, 0, 4, Charsets.ISO_8859_1)
            if (tag == "ttcf") {
                val n = ((bytes[8].toInt() and 0xFF) shl 24) or ((bytes[9].toInt() and 0xFF) shl 16) or ((bytes[10].toInt() and 0xFF) shl 8) or (bytes[11].toInt() and 0xFF)
                return (0 until n.coerceAtMost(256)).mapNotNull { i ->
                    val r = 12 + i * 4
                    val off = ((bytes[r].toInt() and 0xFF) shl 24) or ((bytes[r + 1].toInt() and 0xFF) shl 16) or ((bytes[r + 2].toInt() and 0xFF) shl 8) or (bytes[r + 3].toInt() and 0xFF)
                    runCatching { OpenTypeFont(bytes, off) }.getOrNull()
                }
            }
            val v = ((bytes[0].toInt() and 0xFF) shl 24) or ((bytes[1].toInt() and 0xFF) shl 16) or ((bytes[2].toInt() and 0xFF) shl 8) or (bytes[3].toInt() and 0xFF)
            if (v != 0x00010000 && tag != "OTTO" && tag != "true") throw IOException("Keine OpenType-Schrift ($tag)")
            return listOf(OpenTypeFont(bytes, 0))
        }
    }
}

/** Umriss in Schrifteinheiten: Befehle M/L/Q/C/Z mit Koordinaten. */
class GlyphPath {
    val ops = ArrayList<Byte>()
    val pts = ArrayList<Double>()
    private var open = false
    fun moveTo(x: Double, y: Double) { if (open) close(); ops += M; pts += x; pts += y; open = true }
    fun lineTo(x: Double, y: Double) { ops += L; pts += x; pts += y }
    fun quadTo(cx: Double, cy: Double, x: Double, y: Double) { ops += Q; pts += cx; pts += cy; pts += x; pts += y }
    fun cubicTo(c1x: Double, c1y: Double, c2x: Double, c2y: Double, x: Double, y: Double) { ops += C; pts += c1x; pts += c1y; pts += c2x; pts += c2y; pts += x; pts += y }
    fun close() { if (open) { ops += Z; open = false } }
    val isEmpty get() = ops.isEmpty()

    /** Grenzen der Stützpunkte (xMin, yMin, xMax, yMax) oder null. */
    fun bounds(): DoubleArray? {
        if (pts.isEmpty()) return null
        var a = Double.MAX_VALUE; var b = Double.MAX_VALUE; var c = -Double.MAX_VALUE; var e = -Double.MAX_VALUE
        for (i in 0 until pts.size step 2) { val x = pts[i]; val y = pts[i + 1]; if (x < a) a = x; if (y < b) b = y; if (x > c) c = x; if (y > e) e = y }
        return doubleArrayOf(a, b, c, e)
    }

    companion object {
        const val M: Byte = 0; const val L: Byte = 1; const val Q: Byte = 2; const val C: Byte = 3; const val Z: Byte = 4
    }
}

/** Glyphenfolge mit Zuordnung zu den Zeichen (Index des ersten Zeichens je Glyphe). */
class GlyphRun(val glyphs: IntArray, val clusters: IntArray) {
    val size get() = glyphs.size
}

/** Zeichentabelle: Formate 0, 4, 6, 12 (Unicode bevorzugt, Symbolschriften über U+F000). */
private class Cmap(private val f: OpenTypeFont) {
    private var fmt = -1
    private var off = 0
    private var symbol = false

    init {
        f.t("cmap")?.let { c ->
            val n = f.u16(c + 2)
            var best = -1; var bestOff = 0
            for (i in 0 until n) {
                val r = c + 4 + i * 8
                val pid = f.u16(r); val eid = f.u16(r + 2); val o = c + f.u32(r + 4).toInt()
                val format = f.u16(o)
                val score = when {
                    pid == 3 && eid == 10 && format == 12 -> 6
                    pid == 0 && (eid == 4 || eid == 6) && format == 12 -> 5
                    pid == 3 && eid == 1 && format == 4 -> 4
                    pid == 0 && format == 4 -> 3
                    pid == 3 && eid == 0 -> 2
                    pid == 1 && eid == 0 && (format == 0 || format == 6) -> 1
                    else -> 0
                }
                if (score > best && format in setOf(0, 4, 6, 12)) { best = score; bestOff = o; symbol = pid == 3 && eid == 0 }
            }
            if (best >= 0) { off = bestOff; fmt = f.u16(off) }
        }
    }

    fun lookup(cp: Int): Int {
        val g = raw(cp)
        if (g == 0 && symbol && cp < 0x100) return raw(0xF000 + cp)
        return g
    }

    private fun raw(cp: Int): Int = when (fmt) {
        0 -> if (cp in 0..255) f.u8(off + 6 + cp) else 0
        4 -> fmt4(cp)
        6 -> { val first = f.u16(off + 6); val cnt = f.u16(off + 8); if (cp >= first && cp < first + cnt) f.u16(off + 10 + (cp - first) * 2) else 0 }
        12 -> fmt12(cp)
        else -> 0
    }

    private fun fmt4(cp: Int): Int {
        if (cp > 0xFFFF) return 0
        val segX2 = f.u16(off + 6)
        val ends = off + 14; val starts = ends + segX2 + 2; val deltas = starts + segX2; val ranges = deltas + segX2
        var lo = 0; var hi = segX2 / 2 - 1
        while (lo <= hi) {
            val m = (lo + hi) ushr 1
            val end = f.u16(ends + m * 2)
            if (end < cp) { lo = m + 1; continue }
            val start = f.u16(starts + m * 2)
            if (start > cp) { hi = m - 1; continue }
            val ro = f.u16(ranges + m * 2)
            val delta = f.s16(deltas + m * 2)
            if (ro == 0) return (cp + delta) and 0xFFFF
            val gi = f.u16(ranges + m * 2 + ro + (cp - start) * 2)
            return if (gi == 0) 0 else (gi + delta) and 0xFFFF
        }
        return 0
    }

    private fun fmt12(cp: Int): Int {
        val n = f.u32(off + 12).toInt()
        var lo = 0; var hi = n - 1
        while (lo <= hi) {
            val m = (lo + hi) ushr 1
            val r = off + 16 + m * 12
            val s = f.u32(r); val e = f.u32(r + 4)
            when {
                cp < s -> hi = m - 1
                cp > e -> lo = m + 1
                else -> return (f.u32(r + 8) + (cp - s)).toInt()
            }
        }
        return 0
    }
}
