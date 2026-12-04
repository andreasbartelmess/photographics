package de.photographics.core.text

/**
 * Gemeinsame Teile von GPOS und GSUB: Schrift-/Sprachsystem (latn, sonst DFLT), Funktionen und
 * Lookups, Abdeckungs- und Klassentabellen.
 */
internal abstract class OtTable(protected val f: OpenTypeFont, protected val base: Int) {
    /** Funktion → Lookup-Indizes (für das gewählte Schriftsystem). */
    val featureLookups = HashMap<String, MutableList<Int>>()

    init {
        val scripts = base + f.u16(base + 4)
        val features = base + f.u16(base + 6)
        val n = f.u16(scripts)
        var chosen = -1
        for (pref in listOf("latn", "DFLT", "cyrl", "grek")) {
            for (i in 0 until n) if (tag(scripts + 2 + i * 6) == pref) { chosen = scripts + f.u16(scripts + 2 + i * 6 + 4); break }
            if (chosen >= 0) break
        }
        if (chosen < 0 && n > 0) chosen = scripts + f.u16(scripts + 2 + 4)
        if (chosen >= 0) {
            val defLs = f.u16(chosen)
            val ls = if (defLs != 0) chosen + defLs else {
                // Kein Standard: erstes Sprachsystem
                if (f.u16(chosen + 2) > 0) chosen + f.u16(chosen + 4 + 4) else -1
            }
            if (ls >= 0) {
                val req = f.u16(ls + 2)
                val cnt = f.u16(ls + 4)
                val idx = (0 until cnt).map { f.u16(ls + 6 + it * 2) } + listOfNotNull(req.takeIf { it != 0xFFFF })
                for (fi in idx) {
                    val r = features + 2 + fi * 6
                    val t = tag(r)
                    val fo = features + f.u16(r + 4)
                    val lc = f.u16(fo + 2)
                    val list = featureLookups.getOrPut(t) { ArrayList() }
                    for (k in 0 until lc) list += f.u16(fo + 4 + k * 2)
                }
            }
        }
    }

    protected fun tag(o: Int) = String(charArrayOf(f.u8(o).toChar(), f.u8(o + 1).toChar(), f.u8(o + 2).toChar(), f.u8(o + 3).toChar()))

    protected val lookupList get() = base + f.u16(base + 8)

    private val lookupCache = HashMap<Int, Triple<Int, Int, List<Int>>>()

    /** (Typ, Flags, Unteroffsets) eines Lookups; Erweiterungen (GSUB 7, GPOS 9) aufgelöst. */
    protected fun lookup(i: Int, extType: Int): Triple<Int, Int, List<Int>> = lookupCache.getOrPut(i) {
        val ll = lookupList
        val lo = ll + f.u16(ll + 2 + i * 2)
        val type = f.u16(lo); val flags = f.u16(lo + 2); val n = f.u16(lo + 4)
        var real = type
        val subs = ArrayList<Int>(n)
        for (k in 0 until n) {
            var so = lo + f.u16(lo + 6 + k * 2)
            if (type == extType) { real = f.u16(so + 2); so += f.u32(so + 4).toInt() }
            subs += so
        }
        Triple(real, flags, subs)
    }

    val lookupCount get() = f.u16(lookupList)

    /** Index in der Abdeckung oder −1. */
    fun coverage(o: Int, g: Int): Int {
        when (f.u16(o)) {
            1 -> {
                var lo = 0; var hi = f.u16(o + 2) - 1
                while (lo <= hi) { val m = (lo + hi) ushr 1; val v = f.u16(o + 4 + m * 2); if (v < g) lo = m + 1 else if (v > g) hi = m - 1 else return m }
            }
            2 -> {
                var lo = 0; var hi = f.u16(o + 2) - 1
                while (lo <= hi) {
                    val m = (lo + hi) ushr 1; val r = o + 4 + m * 6
                    val s = f.u16(r); val e = f.u16(r + 2)
                    if (g < s) hi = m - 1 else if (g > e) lo = m + 1 else return f.u16(r + 4) + g - s
                }
            }
        }
        return -1
    }

    fun classOf(o: Int, g: Int): Int {
        when (f.u16(o)) {
            1 -> { val s = f.u16(o + 2); val n = f.u16(o + 4); if (g >= s && g < s + n) return f.u16(o + 6 + (g - s) * 2) }
            2 -> {
                var lo = 0; var hi = f.u16(o + 2) - 1
                while (lo <= hi) {
                    val m = (lo + hi) ushr 1; val r = o + 4 + m * 6
                    val s = f.u16(r); val e = f.u16(r + 2)
                    if (g < s) hi = m - 1 else if (g > e) lo = m + 1 else return f.u16(r + 4)
                }
            }
        }
        return 0
    }
}

/** Unterschneidung aus GPOS (Paar-Lookups der Funktion „kern“), Werte der Lookups addiert. */
internal class PairKerning(private val gpos: Gpos, private val lookups: List<List<Int>>) {
    private val cache = HashMap<Long, Int>()
    fun get(l: Int, r: Int): Int = cache.getOrPut((l.toLong() shl 32) or r.toLong()) {
        var sum = 0
        for (subs in lookups) for (s in subs) { val v = gpos.pair(s, l, r); if (v != null) { sum += v; break } }
        sum
    }
}

internal class Gpos(f: OpenTypeFont) : OtTable(f, f.t("GPOS") ?: throw IllegalStateException("kein GPOS")) {
    fun kerning(): PairKerning? {
        val ls = featureLookups["kern"] ?: return null
        val pairLookups = ls.distinct().sorted().mapNotNull { i -> lookup(i, 9).takeIf { it.first == 2 }?.third }
        if (pairLookups.isEmpty()) return null
        return PairKerning(this, pairLookups)
    }

    private fun vrSize(vf: Int) = Integer.bitCount(vf and 0xFF) * 2

    /** XAdvance (und XPlacement) im ersten Wert eines Paares. */
    private fun xAdv(o: Int, vf: Int): Int {
        var p = o; var v = 0
        if (vf and 1 != 0) { p += 2 }
        if (vf and 2 != 0) p += 2
        if (vf and 4 != 0) v += f.s16(p)
        return v
    }

    /** Wert für das Paar (l, r) in Unterabschnitt [s] oder null, wenn er das Paar nicht kennt. */
    fun pair(s: Int, l: Int, r: Int): Int? {
        val fmt = f.u16(s)
        val ci = coverage(s + f.u16(s + 2), l)
        if (ci < 0) return null
        val vf1 = f.u16(s + 4); val vf2 = f.u16(s + 6)
        val rec = vrSize(vf1) + vrSize(vf2)
        if (fmt == 1) {
            val ps = s + f.u16(s + 10 + ci * 2)
            var lo = 0; var hi = f.u16(ps) - 1
            while (lo <= hi) {
                val m = (lo + hi) ushr 1
                val ro = ps + 2 + m * (2 + rec)
                val g = f.u16(ro)
                if (g < r) lo = m + 1 else if (g > r) hi = m - 1 else return xAdv(ro + 2, vf1)
            }
            return null
        }
        if (fmt == 2) {
            val c1 = classOf(s + f.u16(s + 8), l); val c2 = classOf(s + f.u16(s + 10), r)
            val n1 = f.u16(s + 12); val n2 = f.u16(s + 14)
            if (c1 >= n1 || c2 >= n2) return null
            return xAdv(s + 16 + (c1 * n2 + c2) * rec, vf1)
        }
        return null
    }
}

/** Ersetzungen (GSUB): Lookup-Typen 1–7, Kontexte in Format 1–3. */
internal class Gsub(f: OpenTypeFont, base: Int) : OtTable(f, base) {
    val features: Set<String> get() = featureLookups.keys

    private class Buf(val g: ArrayList<Int>, val c: ArrayList<Int>)

    fun apply(run: GlyphRun, feats: Set<String>): GlyphRun {
        val lookups = feats.flatMap { featureLookups[it] ?: emptyList() }.distinct().sorted()
        if (lookups.isEmpty()) return run
        val b = Buf(ArrayList(run.glyphs.toList()), ArrayList(run.clusters.toList()))
        for (li in lookups) {
            var i = 0
            while (i < b.g.size) i = applyAt(b, li, i, 0) ?: (i + 1)
        }
        return GlyphRun(b.g.toIntArray(), b.c.toIntArray())
    }

    /** Lookup [li] an Stelle [i] anwenden: nächste Stelle oder null (nichts passiert). */
    private fun applyAt(b: Buf, li: Int, i: Int, depth: Int): Int? {
        if (depth > 6 || li >= lookupCount) return null
        val (type, _, subs) = lookup(li, 7)
        for (s in subs) {
            val r = when (type) {
                1 -> single(b, s, i)
                2 -> multiple(b, s, i)
                3 -> alternate(b, s, i)
                4 -> ligature(b, s, i)
                5 -> context(b, s, i, depth, chain = false)
                6 -> context(b, s, i, depth, chain = true)
                else -> null
            }
            if (r != null) return r
        }
        return null
    }

    private fun single(b: Buf, s: Int, i: Int): Int? {
        val g = b.g[i]
        val ci = coverage(s + f.u16(s + 2), g); if (ci < 0) return null
        b.g[i] = if (f.u16(s) == 1) (g + f.s16(s + 4)) and 0xFFFF else f.u16(s + 6 + ci * 2)
        return i + 1
    }

    private fun multiple(b: Buf, s: Int, i: Int): Int? {
        val ci = coverage(s + f.u16(s + 2), b.g[i]); if (ci < 0) return null
        val seq = s + f.u16(s + 6 + ci * 2)
        val n = f.u16(seq)
        val cl = b.c[i]
        b.g.removeAt(i); b.c.removeAt(i)
        for (k in 0 until n) { b.g.add(i + k, f.u16(seq + 2 + k * 2)); b.c.add(i + k, cl) }
        return i + n
    }

    private fun alternate(b: Buf, s: Int, i: Int): Int? {
        val ci = coverage(s + f.u16(s + 2), b.g[i]); if (ci < 0) return null
        val set = s + f.u16(s + 6 + ci * 2)
        if (f.u16(set) == 0) return null
        b.g[i] = f.u16(set + 2)
        return i + 1
    }

    private fun ligature(b: Buf, s: Int, i: Int): Int? {
        val ci = coverage(s + f.u16(s + 2), b.g[i]); if (ci < 0) return null
        val set = s + f.u16(s + 6 + ci * 2)
        val n = f.u16(set)
        for (k in 0 until n) {
            val lig = set + f.u16(set + 2 + k * 2)
            val glyph = f.u16(lig); val comps = f.u16(lig + 2)
            if (i + comps > b.g.size) continue
            var ok = true
            for (c in 1 until comps) if (b.g[i + c] != f.u16(lig + 4 + (c - 1) * 2)) { ok = false; break }
            if (!ok) continue
            b.g[i] = glyph
            for (c in 1 until comps) { b.g.removeAt(i + 1); b.c.removeAt(i + 1) }
            return i + 1
        }
        return null
    }

    /** Kontext (Typ 5) und Kettenkontext (Typ 6), Formate 1–3. */
    private fun context(b: Buf, s: Int, i: Int, depth: Int, chain: Boolean): Int? {
        val fmt = f.u16(s)
        val g = b.g
        // Ergebnis: Länge der Eingabe und Offset der Ersetzungsdatensätze (Anzahl, Datensätze)
        var inputLen = 0; var recCount = 0; var recOff = 0
        when (fmt) {
            1 -> {
                val ci = coverage(s + f.u16(s + 2), g[i]); if (ci < 0) return null
                val set = s + f.u16(s + 6 + ci * 2)
                val n = f.u16(set)
                var found = false
                for (k in 0 until n) {
                    var p = set + f.u16(set + 2 + k * 2)
                    if (chain) {
                        val bt = f.u16(p); p += 2
                        if (i - bt < 0) { continue }
                        var ok = true
                        for (q in 0 until bt) if (g[i - 1 - q] != f.u16(p + q * 2)) { ok = false; break }
                        p += bt * 2
                        if (!ok) continue
                    }
                    val ic = f.u16(p); p += 2
                    val rc = if (!chain) { val v = f.u16(p); p += 2; v } else 0
                    if (i + ic > g.size) continue
                    var ok = true
                    for (q in 1 until ic) if (g[i + q] != f.u16(p + (q - 1) * 2)) { ok = false; break }
                    p += (ic - 1) * 2
                    if (!ok) continue
                    var rcount = rc
                    if (chain) {
                        val la = f.u16(p); p += 2
                        if (i + ic + la > g.size) continue
                        for (q in 0 until la) if (g[i + ic + q] != f.u16(p + q * 2)) { ok = false; break }
                        p += la * 2
                        if (!ok) continue
                        rcount = f.u16(p); p += 2
                    }
                    inputLen = ic; recCount = rcount; recOff = p; found = true; break
                }
                if (!found) return null
            }
            2 -> {
                val ci = coverage(s + f.u16(s + 2), g[i]); if (ci < 0) return null
                val btCd = if (chain) s + f.u16(s + 4) else 0
                val inCd = s + f.u16(s + if (chain) 6 else 4)
                val laCd = if (chain) s + f.u16(s + 8) else 0
                val setCnt = if (chain) f.u16(s + 10) else f.u16(s + 6)
                val setsAt = if (chain) s + 12 else s + 8
                val cls = classOf(inCd, g[i])
                if (cls >= setCnt) return null
                val so = f.u16(setsAt + cls * 2); if (so == 0) return null
                val set = s + so
                val n = f.u16(set)
                var found = false
                for (k in 0 until n) {
                    var p = set + f.u16(set + 2 + k * 2)
                    var ok = true
                    if (chain) {
                        val bt = f.u16(p); p += 2
                        if (i - bt < 0) continue
                        for (q in 0 until bt) if (classOf(btCd, g[i - 1 - q]) != f.u16(p + q * 2)) { ok = false; break }
                        p += bt * 2
                        if (!ok) continue
                    }
                    val ic = f.u16(p); p += 2
                    val rc = if (!chain) { val v = f.u16(p); p += 2; v } else 0
                    if (i + ic > g.size) continue
                    for (q in 1 until ic) if (classOf(inCd, g[i + q]) != f.u16(p + (q - 1) * 2)) { ok = false; break }
                    p += (ic - 1) * 2
                    if (!ok) continue
                    var rcount = rc
                    if (chain) {
                        val la = f.u16(p); p += 2
                        if (i + ic + la > g.size) continue
                        for (q in 0 until la) if (classOf(laCd, g[i + ic + q]) != f.u16(p + q * 2)) { ok = false; break }
                        p += la * 2
                        if (!ok) continue
                        rcount = f.u16(p); p += 2
                    }
                    inputLen = ic; recCount = rcount; recOff = p; found = true; break
                }
                if (!found) return null
            }
            3 -> {
                var p = s + 2
                if (chain) {
                    val bt = f.u16(p); p += 2
                    if (i - bt < 0) return null
                    for (q in 0 until bt) if (coverage(s + f.u16(p + q * 2), g[i - 1 - q]) < 0) return null
                    p += bt * 2
                    val ic = f.u16(p); p += 2
                    if (i + ic > g.size) return null
                    for (q in 0 until ic) if (coverage(s + f.u16(p + q * 2), g[i + q]) < 0) return null
                    p += ic * 2
                    val la = f.u16(p); p += 2
                    if (i + ic + la > g.size) return null
                    for (q in 0 until la) if (coverage(s + f.u16(p + q * 2), g[i + ic + q]) < 0) return null
                    p += la * 2
                    inputLen = ic; recCount = f.u16(p); recOff = p + 2
                } else {
                    val ic = f.u16(p); val rc = f.u16(p + 2); p += 4
                    if (i + ic > g.size) return null
                    for (q in 0 until ic) if (coverage(s + f.u16(p + q * 2), g[i + q]) < 0) return null
                    inputLen = ic; recCount = rc; recOff = p + ic * 2
                }
            }
            else -> return null
        }
        // Verschachtelte Lookups an den Positionen innerhalb der Eingabe
        var len = inputLen
        for (k in 0 until recCount) {
            val seqIdx = f.u16(recOff + k * 4); val li = f.u16(recOff + k * 4 + 2)
            if (seqIdx >= len) continue
            val before = g.size
            applyAt(b, li, i + seqIdx, depth + 1)
            len += g.size - before
        }
        return i + len.coerceAtLeast(1)
    }
}
