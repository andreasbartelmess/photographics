package de.photographics.core.ai

import de.photographics.core.image.IntRect
import de.photographics.core.image.TileGrid
import de.photographics.core.selection.Selection
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Segmentierungsmodell der Plattform (ONNX): RGB-Bild der Größe [size]×[size] → Wahrscheinlichkeit
 * 0…1 je Pixel (gleiche Größe). [size] gibt das Modell vor (BiRefNet: 1024).
 */
interface Segmenter {
    val size: Int
    fun segment(rgb: IntArray): FloatArray
}

/**
 * Motiv auswählen (Photoshop: Auswahl › Motiv) und ähnliche Masken-Auswahlen (Himmel): das
 * sichtbare Bild verkleinert durch ein Segmentierungsmodell, die grobe Maske mit einem Guided
 * Filter an den Kanten des Bildes ausgerichtet (Haare, feine Ränder) und auf volle Größe gebracht.
 */
object SubjectSelect {
    /**
     * [render]: (Rechteck in verkleinerten Koordinaten, Schritt) → ARGB des sichtbaren Bildes
     * (wie Compositor.renderArgbSampled). Ergebnis: weiche Auswahl in Dokumentgröße.
     */
    fun select(docW: Int, docH: Int, render: (IntRect, Int) -> IntArray, seg: Segmenter, guideSide: Int = 2048): Selection {
        // Führungsbild: höchstens [guideSide] auf der langen Seite
        var step = 1
        while (max(docW, docH) / step > guideSide) step *= 2
        val gw = (docW + step - 1) / step; val gh = (docH + step - 1) / step
        val guide = render(IntRect(0, 0, gw, gh), step)
        // Modelleingabe: auf das Quadrat gestaucht (wie beim Training)
        val n = seg.size
        val input = resizeArgb(guide, gw, gh, n, n)
        val prob = seg.segment(input)
        // Zurück auf Führungsgröße, dann an den Bildkanten ausrichten
        val coarse = resizeFloat(prob, n, n, gw, gh)
        val lum = FloatArray(gw * gh) { i -> val c = guide[i]; (((c shr 16) and 255) * 0.299f + ((c shr 8) and 255) * 0.587f + (c and 255) * 0.114f) / 255f }
        val r = max(2, (max(gw, gh) / 512f * 3).roundToInt())
        val refined = guidedFilter(lum, coarse, gw, gh, r, 1e-3f)
        // Auf Dokumentgröße (bilinear) als Maske 0…255
        val mask = TileGrid(docW, docH)
        val row = IntArray(docW)
        val sx = gw.toFloat() / docW; val sy = gh.toFloat() / docH
        for (y in 0 until docH) {
            val fy = ((y + 0.5f) * sy - 0.5f).coerceIn(0f, (gh - 1).toFloat())
            val y0 = fy.toInt(); val y1 = min(gh - 1, y0 + 1); val ty = fy - y0
            var any = false
            for (x in 0 until docW) {
                val fx = ((x + 0.5f) * sx - 0.5f).coerceIn(0f, (gw - 1).toFloat())
                val x0 = fx.toInt(); val x1 = min(gw - 1, x0 + 1); val tx = fx - x0
                val v = (refined[y0 * gw + x0] * (1 - tx) + refined[y0 * gw + x1] * tx) * (1 - ty) + (refined[y1 * gw + x0] * (1 - tx) + refined[y1 * gw + x1] * tx) * ty
                val m = (v * 255f + 0.5f).toInt().coerceIn(0, 255)
                row[x] = m; if (m != 0) any = true
            }
            if (any) mask.writeRect(IntRect(0, y, docW, y + 1), row)
        }
        mask.compact()
        return Selection(mask, Selection.outlinesOf(mask))
    }

    /** Guided Filter (He et al. 2010) mit Graustufen-Führung [I] auf die Maske [p]. */
    fun guidedFilter(I: FloatArray, p: FloatArray, w: Int, h: Int, r: Int, eps: Float): FloatArray {
        val n = w * h
        val meanI = box(I, w, h, r); val meanP = box(p, w, h, r)
        val ip = FloatArray(n) { I[it] * p[it] }; val ii = FloatArray(n) { I[it] * I[it] }
        val corrIp = box(ip, w, h, r); val corrI = box(ii, w, h, r)
        val a = FloatArray(n); val b = FloatArray(n)
        for (i in 0 until n) {
            val varI = corrI[i] - meanI[i] * meanI[i]
            val cov = corrIp[i] - meanI[i] * meanP[i]
            a[i] = cov / (varI + eps); b[i] = meanP[i] - a[i] * meanI[i]
        }
        val ma = box(a, w, h, r); val mb = box(b, w, h, r)
        return FloatArray(n) { (ma[it] * I[it] + mb[it]).coerceIn(0f, 1f) }
    }

    /** Mittelwert im Fenster (2r+1)² über Summenbilder, am Rand mit kleinerem Fenster. */
    private fun box(src: FloatArray, w: Int, h: Int, r: Int): FloatArray {
        val tmp = FloatArray(w * h); val out = FloatArray(w * h)
        for (y in 0 until h) {
            var s = 0.0
            val o = y * w
            for (x in 0..min(r, w - 1)) s += src[o + x]
            for (x in 0 until w) {
                val l = x - r; val rr = x + r
                tmp[o + x] = (s / (min(w - 1, rr) - max(0, l) + 1)).toFloat()
                if (rr + 1 < w) s += src[o + rr + 1]
                if (l >= 0) s -= src[o + l]
            }
        }
        for (x in 0 until w) {
            var s = 0.0
            for (y in 0..min(r, h - 1)) s += tmp[y * w + x]
            for (y in 0 until h) {
                val t = y - r; val bb = y + r
                out[y * w + x] = (s / (min(h - 1, bb) - max(0, t) + 1)).toFloat()
                if (bb + 1 < h) s += tmp[(bb + 1) * w + x]
                if (t >= 0) s -= tmp[t * w + x]
            }
        }
        return out
    }

    /** Bilinear verkleinern/vergrößern (Flächenmittel beim Verkleinern über Vorstufen). */
    fun resizeArgb(src: IntArray, w: Int, h: Int, nw: Int, nh: Int): IntArray {
        var cur = src; var cw = w; var ch = h
        // Erst halbieren, bis höchstens doppelt so groß (sonst Treppen/Rauschen)
        while (cw >= nw * 2 && ch >= nh * 2) {
            val hw = cw / 2; val hh = ch / 2
            val next = IntArray(hw * hh)
            for (y in 0 until hh) for (x in 0 until hw) {
                var r = 0; var g = 0; var b = 0
                for (dy in 0..1) for (dx in 0..1) { val c = cur[(y * 2 + dy) * cw + x * 2 + dx]; r += (c shr 16) and 255; g += (c shr 8) and 255; b += c and 255 }
                next[y * hw + x] = (0xFF shl 24) or ((r / 4) shl 16) or ((g / 4) shl 8) or (b / 4)
            }
            cur = next; cw = hw; ch = hh
        }
        val out = IntArray(nw * nh)
        for (y in 0 until nh) {
            val fy = ((y + 0.5f) * ch / nh - 0.5f).coerceIn(0f, (ch - 1).toFloat()); val y0 = fy.toInt(); val y1 = min(ch - 1, y0 + 1); val ty = fy - y0
            for (x in 0 until nw) {
                val fx = ((x + 0.5f) * cw / nw - 0.5f).coerceIn(0f, (cw - 1).toFloat()); val x0 = fx.toInt(); val x1 = min(cw - 1, x0 + 1); val tx = fx - x0
                var v = 0xFF shl 24
                for (sh in intArrayOf(16, 8, 0)) {
                    fun c(i: Int) = (cur[i] shr sh) and 255
                    val a = c(y0 * cw + x0) * (1 - tx) + c(y0 * cw + x1) * tx
                    val b = c(y1 * cw + x0) * (1 - tx) + c(y1 * cw + x1) * tx
                    v = v or ((a * (1 - ty) + b * ty + 0.5f).toInt().coerceIn(0, 255) shl sh)
                }
                out[y * nw + x] = v
            }
        }
        return out
    }

    fun resizeFloat(src: FloatArray, w: Int, h: Int, nw: Int, nh: Int): FloatArray = FloatArray(nw * nh) { i ->
        val x = i % nw; val y = i / nw
        val fx = ((x + 0.5f) * w / nw - 0.5f).coerceIn(0f, (w - 1).toFloat()); val fy = ((y + 0.5f) * h / nh - 0.5f).coerceIn(0f, (h - 1).toFloat())
        val x0 = fx.toInt(); val y0 = fy.toInt(); val x1 = min(w - 1, x0 + 1); val y1 = min(h - 1, y0 + 1); val tx = fx - x0; val ty = fy - y0
        (src[y0 * w + x0] * (1 - tx) + src[y0 * w + x1] * tx) * (1 - ty) + (src[y1 * w + x0] * (1 - tx) + src[y1 * w + x1] * tx) * ty
    }
}
