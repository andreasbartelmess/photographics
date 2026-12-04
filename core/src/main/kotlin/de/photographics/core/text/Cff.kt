package de.photographics.core.text

import java.io.IOException

/**
 * CFF-/CFF2-Umrisse (Type-2-Charstrings) einer OpenType-Schrift: globale und lokale Subroutinen,
 * CID-Schriften mit FDSelect, Hints werden überlesen. CFF2 (variable Schriften) in der
 * Grundausprägung: `blend` nimmt die Grundwerte, `vsindex` wird ignoriert.
 */
internal class Cff(private val d: ByteArray, private val off: Int, len: Int, private val cff2: Boolean) {
    private class Index(val count: Int, val offsets: IntArray, val dataStart: Int) {
        fun start(i: Int) = dataStart + offsets[i]
        fun end(i: Int) = dataStart + offsets[i + 1]
    }

    private val charStrings: Index
    private val globalSubrs: Index
    private val localSubrs: Array<Index?>
    private val fdSelect: ((Int) -> Int)?
    private val defaultLocal: Index?

    init {
        if (!cff2) {
            val hdrSize = u8(off + 2)
            var p = off + hdrSize
            val names = index(p); p = end(names, p)
            val topDicts = index(p); p = end(topDicts, p)
            val strings = index(p); p = end(strings, p)
            globalSubrs = index(p)
            val top = dict(topDicts.start(0), topDicts.end(0))
            charStrings = index(off + (top[17]?.get(0)?.toInt() ?: throw IOException("CFF ohne CharStrings")))
            val fdArray = top[1236]?.get(0)?.toInt()
            if (fdArray != null) {
                val fds = index(off + fdArray)
                localSubrs = Array(fds.count) { privateSubrs(dict(fds.start(it), fds.end(it))) }
                fdSelect = fdSelector(off + (top[1237]?.get(0)?.toInt() ?: 0))
                defaultLocal = null
            } else {
                defaultLocal = privateSubrs(top)
                localSubrs = arrayOf(defaultLocal)
                fdSelect = null
            }
        } else {
            val hdrSize = u8(off + 2); val topLen = u16(off + 3)
            val top = dict(off + hdrSize, off + hdrSize + topLen)
            globalSubrs = index2(off + hdrSize + topLen)
            charStrings = index2(off + (top[17]?.get(0)?.toInt() ?: throw IOException("CFF2 ohne CharStrings")))
            val fdArray = top[1236]?.get(0)?.toInt()
            if (fdArray != null) {
                val fds = index2(off + fdArray)
                localSubrs = Array(fds.count) { privateSubrs(dict(fds.start(it), fds.end(it))) }
                fdSelect = top[1237]?.get(0)?.toInt()?.let { fdSelector(off + it) }
            } else {
                localSubrs = arrayOf(null); fdSelect = null
            }
            defaultLocal = localSubrs.firstOrNull()
        }
    }

    private fun u8(o: Int) = d[o].toInt() and 0xFF
    private fun u16(o: Int) = (u8(o) shl 8) or u8(o + 1)
    private fun u32(o: Int) = (u16(o) shl 16) or u16(o + 2)
    private fun offN(o: Int, n: Int): Int { var v = 0; for (i in 0 until n) v = (v shl 8) or u8(o + i); return v }

    private fun index(p: Int): Index {
        val count = u16(p)
        if (count == 0) return Index(0, IntArray(1), p + 2)
        val os = u8(p + 2)
        val offs = IntArray(count + 1) { offN(p + 3 + it * os, os) - 1 }
        return Index(count, offs, p + 3 + (count + 1) * os)
    }

    private fun index2(p: Int): Index {
        val count = u32(p)
        if (count == 0) return Index(0, IntArray(1), p + 4)
        val os = u8(p + 4)
        val offs = IntArray(count + 1) { offN(p + 5 + it * os, os) - 1 }
        return Index(count, offs, p + 5 + (count + 1) * os)
    }

    private fun end(i: Index, p: Int) = if (i.count == 0) p + (if (cff2) 4 else 2) else i.dataStart + i.offsets[i.count]

    /** DICT lesen: Operator (12 x → 1200 + x) → Operanden. */
    private fun dict(s: Int, e: Int): Map<Int, DoubleArray> {
        val m = HashMap<Int, DoubleArray>()
        val ops = ArrayList<Double>()
        var p = s
        while (p < e) {
            val b = u8(p)
            when {
                b <= 21 -> {
                    val op = if (b == 12) { p++; 1200 + u8(p) } else b
                    p++
                    m[op] = ops.toDoubleArray(); ops.clear()
                }
                b == 28 -> { ops += u16(p + 1).toShort().toDouble(); p += 3 }
                b == 29 -> { ops += u32(p + 1).toDouble(); p += 5 }
                b == 30 -> { val (v, n) = real(p + 1); ops += v; p = n }
                b in 32..246 -> { ops += (b - 139).toDouble(); p++ }
                b in 247..250 -> { ops += ((b - 247) * 256 + u8(p + 1) + 108).toDouble(); p += 2 }
                b in 251..254 -> { ops += (-(b - 251) * 256 - u8(p + 1) - 108).toDouble(); p += 2 }
                else -> p++
            }
        }
        return m
    }

    private fun real(p0: Int): Pair<Double, Int> {
        val sb = StringBuilder(); var p = p0
        while (true) {
            val b = u8(p++)
            for (nib in intArrayOf(b shr 4, b and 15)) {
                when (nib) {
                    in 0..9 -> sb.append(nib); 0xA -> sb.append('.'); 0xB -> sb.append('E'); 0xC -> sb.append("E-"); 0xE -> sb.append('-')
                    0xF -> return (sb.toString().toDoubleOrNull() ?: 0.0) to p
                }
            }
        }
    }

    private fun privateSubrs(top: Map<Int, DoubleArray>): Index? {
        val pr = top[18] ?: return null
        if (pr.size < 2) return null
        val size = pr[0].toInt(); val po = off + pr[1].toInt()
        val priv = dict(po, po + size)
        val subrs = priv[19]?.get(0)?.toInt() ?: return null
        return if (cff2) index2(po + subrs) else index(po + subrs)
    }

    private fun fdSelector(p: Int): (Int) -> Int {
        return when (u8(p)) {
            0 -> { g -> u8(p + 1 + g) }
            3 -> {
                val n = u16(p + 1)
                val r = { g: Int ->
                    var res = 0
                    for (i in 0 until n) {
                        val first = u16(p + 3 + i * 3)
                        val next = u16(p + 3 + (i + 1) * 3)
                        if (g >= first && g < next) { res = u8(p + 3 + i * 3 + 2); break }
                    }
                    res
                }
                r
            }
            4 -> {
                val n = u32(p + 1)
                val r = { g: Int ->
                    var res = 0
                    for (i in 0 until n) {
                        val first = u32(p + 5 + i * 6)
                        val next = u32(p + 5 + (i + 1) * 6)
                        if (g >= first && g < next) { res = u16(p + 5 + i * 6 + 4); break }
                    }
                    res
                }
                r
            }
            else -> { _ -> 0 }
        }
    }

    private fun bias(n: Int) = if (n < 1240) 107 else if (n < 33900) 1131 else 32768

    fun outline(gid: Int, out: GlyphPath) {
        if (gid >= charStrings.count) return
        val local = fdSelect?.let { localSubrs.getOrNull(it(gid)) } ?: defaultLocal
        Interp(out, local).run(charStrings.start(gid), charStrings.end(gid), 0)
        out.close()
    }

    private inner class Interp(val out: GlyphPath, val local: Index?) {
        val stack = DoubleArray(513); var sp = 0
        var x = 0.0; var y = 0.0
        var nStems = 0
        var haveWidth = cff2
        var open = false
        var done = false

        fun move(dx: Double, dy: Double) { x += dx; y += dy; out.moveTo(x, y); open = true }
        fun line(dx: Double, dy: Double) { x += dx; y += dy; out.lineTo(x, y) }
        fun curve(a: Double, b: Double, c: Double, e: Double, f: Double, g: Double) {
            val x1 = x + a; val y1 = y + b; val x2 = x1 + c; val y2 = y1 + e; x = x2 + f; y = y2 + g
            out.cubicTo(x1, y1, x2, y2, x, y)
        }

        /** Breite steht ggf. als erster Operand (nur CFF1): bei ungerader/überzähliger Anzahl entfernen. */
        fun width(expectEven: Boolean, n: Int = -1) {
            if (haveWidth) return
            haveWidth = true
            val extra = if (n >= 0) sp > n else (if (expectEven) sp % 2 == 1 else false)
            if (extra) { for (i in 1 until sp) stack[i - 1] = stack[i]; sp-- }
        }

        fun run(s: Int, e: Int, depth: Int) {
            if (depth > 10) return
            var p = s
            while (p < e && !done) {
                val b = u8(p)
                if (b >= 32 || b == 28) {
                    when {
                        b == 28 -> { push(u16(p + 1).toShort().toDouble()); p += 3 }
                        b <= 246 -> { push((b - 139).toDouble()); p++ }
                        b <= 250 -> { push(((b - 247) * 256 + u8(p + 1) + 108).toDouble()); p += 2 }
                        b <= 254 -> { push((-(b - 251) * 256 - u8(p + 1) - 108).toDouble()); p += 2 }
                        else -> { push(u32(p + 1) / 65536.0); p += 5 }
                    }
                    continue
                }
                p++
                when (b) {
                    1, 3, 18, 23 -> { width(true); nStems += sp / 2; sp = 0 } // hstem, vstem, hstemhm, vstemhm
                    19, 20 -> { width(true); nStems += sp / 2; sp = 0; p += (nStems + 7) / 8 } // hintmask, cntrmask
                    21 -> { width(false, 2); move(stack[0], stack[1]); sp = 0 } // rmoveto
                    22 -> { width(false, 1); move(stack[0], 0.0); sp = 0 } // hmoveto
                    4 -> { width(false, 1); move(0.0, stack[0]); sp = 0 } // vmoveto
                    5 -> { var i = 0; while (i + 1 < sp) { line(stack[i], stack[i + 1]); i += 2 }; sp = 0 }
                    6, 7 -> { var h = b == 6; for (i in 0 until sp) { if (h) line(stack[i], 0.0) else line(0.0, stack[i]); h = !h }; sp = 0 }
                    8 -> { var i = 0; while (i + 5 < sp) { curve(stack[i], stack[i + 1], stack[i + 2], stack[i + 3], stack[i + 4], stack[i + 5]); i += 6 }; sp = 0 }
                    24 -> { var i = 0; while (i + 5 < sp - 2) { curve(stack[i], stack[i + 1], stack[i + 2], stack[i + 3], stack[i + 4], stack[i + 5]); i += 6 }; line(stack[i], stack[i + 1]); sp = 0 } // rcurveline
                    25 -> { var i = 0; while (i + 1 < sp - 6) { line(stack[i], stack[i + 1]); i += 2 }; curve(stack[i], stack[i + 1], stack[i + 2], stack[i + 3], stack[i + 4], stack[i + 5]); sp = 0 } // rlinecurve
                    26 -> { // vvcurveto
                        var i = 0; var dx1 = 0.0
                        if (sp % 2 == 1) { dx1 = stack[0]; i = 1 }
                        while (i + 3 < sp) { curve(dx1, stack[i], stack[i + 1], stack[i + 2], 0.0, stack[i + 3]); dx1 = 0.0; i += 4 }
                        sp = 0
                    }
                    27 -> { // hhcurveto
                        var i = 0; var dy1 = 0.0
                        if (sp % 2 == 1) { dy1 = stack[0]; i = 1 }
                        while (i + 3 < sp) { curve(stack[i], dy1, stack[i + 1], stack[i + 2], stack[i + 3], 0.0); dy1 = 0.0; i += 4 }
                        sp = 0
                    }
                    30, 31 -> { // vhcurveto, hvcurveto
                        var i = 0; var h = b == 31
                        while (i + 3 < sp) {
                            val last = i + 8 > sp
                            val extra = if (last && sp - i == 5) stack[i + 4] else 0.0
                            if (h) curve(stack[i], 0.0, stack[i + 1], stack[i + 2], extra, stack[i + 3])
                            else curve(0.0, stack[i], stack[i + 1], stack[i + 2], stack[i + 3], extra)
                            h = !h; i += 4
                        }
                        sp = 0
                    }
                    10 -> { // callsubr
                        val l = local ?: run { sp = 0; null }
                        if (l != null && sp > 0) { val i = stack[--sp].toInt() + bias(l.count); if (i in 0 until l.count) run(l.start(i), l.end(i), depth + 1) }
                    }
                    29 -> { // callgsubr
                        if (sp > 0) { val i = stack[--sp].toInt() + bias(globalSubrs.count); if (i in 0 until globalSubrs.count) run(globalSubrs.start(i), globalSubrs.end(i), depth + 1) }
                    }
                    11 -> return // return
                    14 -> { if (!cff2) { width(false, 0); done = true; sp = 0 } } // endchar
                    15 -> sp = 0 // vsindex (CFF2)
                    16 -> { // blend (CFF2): n Grundwerte behalten, Deltas verwerfen
                        if (sp > 0) {
                            val n = stack[--sp].toInt()
                            val regions = if (n > 0) ((sp - n) / n).coerceAtLeast(0) else 0
                            sp = (sp - n * regions).coerceAtLeast(0)
                        }
                    }
                    12 -> {
                        val b2 = u8(p++)
                        when (b2) {
                            35 -> { curve(stack[0], stack[1], stack[2], stack[3], stack[4], stack[5]); curve(stack[6], stack[7], stack[8], stack[9], stack[10], stack[11]); sp = 0 } // flex
                            34 -> { val y0 = y; curve(stack[0], 0.0, stack[1], stack[2], stack[3], 0.0); curve(stack[4], 0.0, stack[5], y0 - y, stack[6], 0.0); sp = 0 } // hflex
                            36 -> { val y0 = y; curve(stack[0], stack[1], stack[2], stack[3], stack[4], 0.0); curve(stack[5], 0.0, stack[6], stack[7], stack[8], y0 - (y + stack[7])); sp = 0 } // hflex1
                            37 -> { // flex1
                                val sx = x; val sy = y
                                var dx = 0.0; var dy = 0.0
                                for (i in 0 until 10 step 2) { dx += stack[i]; dy += stack[i + 1] }
                                curve(stack[0], stack[1], stack[2], stack[3], stack[4], stack[5])
                                if (kotlin.math.abs(dx) > kotlin.math.abs(dy)) curve(stack[6], stack[7], stack[8], stack[9], stack[10], sy - (y + stack[7] + stack[9]))
                                else curve(stack[6], stack[7], stack[8], stack[9], sx - (x + stack[6] + stack[8]), stack[10])
                                sp = 0
                            }
                            else -> sp = 0 // Arithmetik und Hints: für Umrisse nicht nötig
                        }
                    }
                    else -> sp = 0
                }
            }
        }

        fun push(v: Double) { if (sp < stack.size) stack[sp++] = v }
    }
}
