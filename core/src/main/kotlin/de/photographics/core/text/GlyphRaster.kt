package de.photographics.core.text

import de.photographics.core.image.Affine
import de.photographics.core.image.IntRect
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Rastert Glyphenumrisse mit exakter Flächenabdeckung je Pixel (vorzeichenbehaftete Flächen
 * aufsummiert, wie font-rs): kantenscharf und ohne Unterabtastung, auch bei kleinen Größen.
 */
object GlyphRaster {
    /** Deckung 0..1 im Bereich [area] (Zeilen nacheinander, Breite area.width). */
    class Coverage(val area: IntRect, val values: FloatArray)

    /**
     * Umriss [path] (Schrifteinheiten, y nach oben) mit [m] in Pixel abbilden und rastern.
     * [clip]: nur dieser Bereich (z. B. die Dokumentfläche). Null, wenn nichts sichtbar ist.
     */
    fun rasterize(path: GlyphPath, m: Affine, clip: IntRect, tolerance: Double = 0.2): Coverage? {
        val lines = flatten(path, m, tolerance)
        if (lines.isEmpty()) return null
        var x0 = Double.MAX_VALUE; var y0 = Double.MAX_VALUE; var x1 = -Double.MAX_VALUE; var y1 = -Double.MAX_VALUE
        for (i in lines.indices step 2) {
            val x = lines[i]; val y = lines[i + 1]
            if (x < x0) x0 = x; if (x > x1) x1 = x; if (y < y0) y0 = y; if (y > y1) y1 = y
        }
        val full = IntRect(floor(x0).toInt(), floor(y0).toInt(), ceil(x1).toInt() + 1, ceil(y1).toInt() + 1)
        val area = full.intersect(clip)
        if (area.isEmpty) return null
        // In x über den ganzen Umriss rechnen (Beiträge links vom Ausschnitt wirken nach rechts)
        val w = full.width + 2; val h = area.height
        val acc = FloatArray(w * h)
        val ox = full.left.toDouble(); val oy = area.top.toDouble()
        var i = 0
        while (i < lines.size) {
            val ax = lines[i]; val ay = lines[i + 1]
            val bx = lines[i + 2]; val by = lines[i + 3]
            i += 4
            line(acc, w, h, ax - ox, ay - oy, bx - ox, by - oy)
        }
        val out = FloatArray(area.width * h)
        val sx = area.left - full.left
        for (y in 0 until h) {
            var s = 0f
            val r = y * w
            for (x in 0 until sx) s += acc[r + x]
            for (x in 0 until area.width) {
                s += acc[r + sx + x]
                out[y * area.width + x] = min(1f, abs(s))
            }
        }
        return Coverage(area, out)
    }

    /** Strecken (ax, ay, bx, by hintereinander) des abgebildeten, geschlossenen Umrisses. */
    fun flatten(path: GlyphPath, m: Affine, tol: Double): DoubleArray {
        val out = DoubleArrayBuilder()
        var cx = 0.0; var cy = 0.0; var sx = 0.0; var sy = 0.0
        var pi = 0
        fun seg(x: Double, y: Double) { out.add(cx, cy, x, y); cx = x; cy = y }
        for (op in path.ops) {
            when (op) {
                GlyphPath.M -> {
                    if (cx != sx || cy != sy) seg(sx, sy)
                    val x = path.pts[pi++]; val y = path.pts[pi++]
                    cx = m.mapX(x, y); cy = m.mapY(x, y); sx = cx; sy = cy
                }
                GlyphPath.L -> { val x = path.pts[pi++]; val y = path.pts[pi++]; seg(m.mapX(x, y), m.mapY(x, y)) }
                GlyphPath.Q -> {
                    val qx = path.pts[pi++]; val qy = path.pts[pi++]; val x = path.pts[pi++]; val y = path.pts[pi++]
                    val c1x = m.mapX(qx, qy); val c1y = m.mapY(qx, qy); val ex = m.mapX(x, y); val ey = m.mapY(x, y)
                    val ddx = cx - 2 * c1x + ex; val ddy = cy - 2 * c1y + ey
                    val n = ceil(sqrt(sqrt(ddx * ddx + ddy * ddy) / (4 * tol))).toInt().coerceIn(1, 100)
                    val x0 = cx; val y0 = cy
                    for (k in 1..n) {
                        val t = k.toDouble() / n; val u = 1 - t
                        seg(u * u * x0 + 2 * u * t * c1x + t * t * ex, u * u * y0 + 2 * u * t * c1y + t * t * ey)
                    }
                }
                GlyphPath.C -> {
                    val ax = path.pts[pi++]; val ay = path.pts[pi++]; val bx = path.pts[pi++]; val by = path.pts[pi++]
                    val x = path.pts[pi++]; val y = path.pts[pi++]
                    val c1x = m.mapX(ax, ay); val c1y = m.mapY(ax, ay); val c2x = m.mapX(bx, by); val c2y = m.mapY(bx, by)
                    val ex = m.mapX(x, y); val ey = m.mapY(x, y)
                    val d1 = abs(cx - 2 * c1x + c2x) + abs(cy - 2 * c1y + c2y)
                    val d2 = abs(c1x - 2 * c2x + ex) + abs(c1y - 2 * c2y + ey)
                    val n = ceil(sqrt(max(d1, d2) * 0.75 / tol)).toInt().coerceIn(1, 100)
                    val x0 = cx; val y0 = cy
                    for (k in 1..n) {
                        val t = k.toDouble() / n; val u = 1 - t
                        val a = u * u * u; val b = 3 * u * u * t; val c = 3 * u * t * t; val d = t * t * t
                        seg(a * x0 + b * c1x + c * c2x + d * ex, a * y0 + b * c1y + c * c2y + d * ey)
                    }
                }
                GlyphPath.Z -> { if (cx != sx || cy != sy) seg(sx, sy) }
            }
        }
        if (cx != sx || cy != sy) seg(sx, sy)
        return out.toArray()
    }

    /** Beitrag einer Strecke zur Flächensumme (font-rs „draw_line“). */
    private fun line(a: FloatArray, w: Int, h: Int, ax: Double, ay: Double, bx: Double, by: Double) {
        if (abs(ay - by) <= 1e-9) return
        val dir: Float; val x0: Double; val y0: Double; val x1: Double; val y1: Double
        if (ay < by) { dir = 1f; x0 = ax; y0 = ay; x1 = bx; y1 = by } else { dir = -1f; x0 = bx; y0 = by; x1 = ax; y1 = ay }
        val dxdy = (x1 - x0) / (y1 - y0)
        var x = x0
        if (y0 < 0) x -= y0 * dxdy
        val ys = max(0, floor(y0).toInt())
        val ye = min(h, ceil(y1).toInt())
        for (y in ys until ye) {
            val ls = y * w
            val dy = min((y + 1).toDouble(), y1) - max(y.toDouble(), y0)
            val xn = x + dxdy * dy
            val d = (dy * dir).toFloat()
            val l = min(x, xn); val r = max(x, xn)
            val lf = floor(l); val li = lf.toInt().coerceIn(0, w - 2)
            val rc = ceil(r); val ri = rc.toInt().coerceIn(0, w - 1)
            if (ri <= li + 1) {
                val xmf = (0.5 * (x + xn) - lf).toFloat()
                a[ls + li] += d - d * xmf
                a[ls + li + 1] += d * xmf
            } else {
                val s = (1.0 / (r - l)).toFloat()
                val x0f = (l - lf).toFloat()
                val a0 = 0.5f * s * (1f - x0f) * (1f - x0f)
                val x1f = (r - rc + 1.0).toFloat()
                val am = 0.5f * s * x1f * x1f
                a[ls + li] += d * a0
                if (ri == li + 2) a[ls + li + 1] += d * (1f - a0 - am)
                else {
                    val a1 = s * (1.5f - x0f)
                    a[ls + li + 1] += d * (a1 - a0)
                    for (xi in li + 2 until ri - 1) a[ls + xi] += d * s
                    val a2 = a1 + (ri - li - 3) * s
                    a[ls + ri - 1] += d * (1f - a2 - am)
                }
                a[ls + ri] += d * am
            }
            x = xn
        }
    }

    private class DoubleArrayBuilder {
        private var a = DoubleArray(256); private var n = 0
        fun add(p: Double, q: Double, r: Double, s: Double) {
            if (n + 4 > a.size) a = a.copyOf(a.size * 2)
            a[n++] = p; a[n++] = q; a[n++] = r; a[n++] = s
        }
        fun toArray() = a.copyOf(n)
    }
}
