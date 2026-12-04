package de.photographics.core.selection

import de.photographics.core.ai.SubjectSelect
import de.photographics.core.image.IntRect
import de.photographics.core.image.TileGrid
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Auswählen und maskieren (Photoshop: Kante verbessern). Regler wie dort: [radius] Breite des
 * Kantenbereichs, in dem neu entschieden wird (Pixel); [smartRadius] passt sie an harte und weiche
 * Kanten an; [smooth] 0…100 glättet den Umriss; [feather] Pixel weiche Kante; [contrast] 0…100 %
 * härtet weiche Übergänge; [shiftEdge] −100…100 % verschiebt den Rand nach innen/außen.
 * [decontaminate]/[decontaminateAmount] (0…100 %): Randfarben durch Motivfarben ersetzen (nur für
 * Ausgaben als neue Ebene).
 */
data class RefineParams(
    val radius: Float = 0f,
    val smartRadius: Boolean = false,
    val smooth: Int = 0,
    val feather: Float = 0f,
    val contrast: Int = 0,
    val shiftEdge: Int = 0,
    val decontaminate: Boolean = false,
    val decontaminateAmount: Int = 100,
)

object RefineEdge {
    /** Ergebnis in Arbeitsauflösung: Maske 0…1 und (bei Dekontamination) bereinigte Farben. */
    class Result(val w: Int, val h: Int, val step: Int, val alpha: FloatArray, val colors: IntArray?)

    /**
     * Verfeinert die Auswahlmaske [sel] mit dem sichtbaren Bild ([render] wie
     * Compositor.renderArgbSampled). Gerechnet wird mit höchstens [maxSide] Pixeln Kantenlänge.
     */
    fun refine(sel: Selection, docW: Int, docH: Int, render: (IntRect, Int) -> IntArray, p: RefineParams, maxSide: Int = 3072): Result {
        var step = 1
        while (max(docW, docH) / step > maxSide) step *= 2
        val w = (docW + step - 1) / step; val h = (docH + step - 1) / step
        val img = render(IntRect(0, 0, w, h), step)
        // Maske in Arbeitsauflösung (Flächenmittel)
        var a = FloatArray(w * h)
        val row = IntArray(docW)
        val acc = FloatArray(w)
        for (y in 0 until h) {
            acc.fill(0f); var n = 0
            for (yy in y * step until min(docH, (y + 1) * step)) {
                sel.mask.readRect(IntRect(0, yy, docW, yy + 1), row); n++
                for (x in 0 until docW) acc[x / step] += row[x] / 255f
            }
            for (x in 0 until w) { val cnt = n * (min(docW, (x + 1) * step) - x * step); a[y * w + x] = if (cnt > 0) acc[x] / cnt else 0f }
        }
        val scale = 1f / step
        // 1. Kante verbessern: im Kantenband mit farbgeführtem Filter neu entscheiden
        val r = p.radius * scale
        if (r >= 1f) {
            val band = edgeBand(a, w, h, r, p.smartRadius, img)
            val refined = colorGuided(img, a, w, h, max(1, (r / 2).roundToInt()), 4e-3f)
            for (i in a.indices) if (band[i] > 0f) a[i] = a[i] * (1 - band[i]) + refined[i] * band[i]
        }
        // 2. Abrunden: Umriss weichzeichnen und wieder schärfen
        if (p.smooth > 0) {
            val s = p.smooth / 100f * 6f * sqrt(scale).coerceAtLeast(0.5f)
            val b = gaussian(a, w, h, s)
            for (i in a.indices) a[i] = ((b[i] - 0.5f) * 3f + 0.5f).coerceIn(0f, 1f).let { v -> if (a[i] in 0.02f..0.98f) a[i] * 0.3f + v * 0.7f else v }
        }
        // 3. Weiche Kante
        if (p.feather > 0f) a = gaussian(a, w, h, p.feather * scale / 2f)
        // 4. Kontrast: weiche Übergänge härten (100 % ≈ harte Kante)
        if (p.contrast > 0) {
            val k = 1f + p.contrast / 100f * 20f
            for (i in a.indices) a[i] = ((a[i] - 0.5f) * k + 0.5f).coerceIn(0f, 1f)
        }
        // 5. Kante verschieben: über einen weichen Übergang die Schwelle versetzen
        if (p.shiftEdge != 0) {
            val sh = p.shiftEdge / 100f
            val b = gaussian(a, w, h, max(1f, 4f * scale * 2))
            for (i in a.indices) {
                val v = (b[i] + sh * 0.5f).coerceIn(0f, 1f)
                a[i] = if (sh > 0) max(a[i], ((v - 0.5f) * 4f + 0.5f).coerceIn(0f, 1f)) else min(a[i], ((v - 0.5f) * 4f + 0.5f).coerceIn(0f, 1f))
            }
        }
        val colors = if (p.decontaminate) decontaminate(img, a, w, h, p.decontaminateAmount / 100f) else null
        return Result(w, h, step, a, colors)
    }

    /** Maske in Dokumentgröße (bilinear aus der Arbeitsauflösung). */
    fun toSelection(res: Result, docW: Int, docH: Int): Selection {
        val grid = TileGrid(docW, docH)
        val row = IntArray(docW)
        val w = res.w; val h = res.h
        for (y in 0 until docH) {
            val fy = ((y + 0.5f) / res.step - 0.5f).coerceIn(0f, (h - 1).toFloat()); val y0 = fy.toInt(); val y1 = min(h - 1, y0 + 1); val ty = fy - y0
            var any = false
            for (x in 0 until docW) {
                val fx = ((x + 0.5f) / res.step - 0.5f).coerceIn(0f, (w - 1).toFloat()); val x0 = fx.toInt(); val x1 = min(w - 1, x0 + 1); val tx = fx - x0
                val v = (res.alpha[y0 * w + x0] * (1 - tx) + res.alpha[y0 * w + x1] * tx) * (1 - ty) + (res.alpha[y1 * w + x0] * (1 - tx) + res.alpha[y1 * w + x1] * tx) * ty
                row[x] = (v * 255f + 0.5f).toInt().coerceIn(0, 255); if (row[x] != 0) any = true
            }
            if (any) grid.writeRect(IntRect(0, y, docW, y + 1), row)
        }
        grid.compact()
        return Selection(grid, Selection.outlinesOf(grid))
    }

    /**
     * Gewicht 0…1 des Kantenbereichs: Abstand zur 50-%-Kante ≤ [r]. Smarter Radius: in ruhigen
     * Bildbereichen (harte Kanten) schmaler, in unruhigen (Haare, Fell) voll.
     */
    private fun edgeBand(a: FloatArray, w: Int, h: Int, r: Float, smart: Boolean, img: IntArray): FloatArray {
        val bin = FloatArray(a.size) { if (a[it] >= 0.5f) 1f else 0f }
        val b = SubjectSelectBox.box(bin, w, h, max(1, r.roundToInt()))
        val band = FloatArray(a.size) { i -> val v = b[i]; if (v > 0.001f && v < 0.999f) 1f else if (a[i] in 0.02f..0.98f) 1f else 0f }
        if (!smart) return band
        // Bildunruhe: Varianz der Helligkeit im Fenster
        val lum = FloatArray(a.size) { i -> val c = img[i]; (((c shr 16) and 255) * 0.299f + ((c shr 8) and 255) * 0.587f + (c and 255) * 0.114f) / 255f }
        val m = SubjectSelectBox.box(lum, w, h, 3)
        val m2 = SubjectSelectBox.box(FloatArray(a.size) { lum[it] * lum[it] }, w, h, 3)
        for (i in band.indices) if (band[i] > 0f) {
            val sd = sqrt(max(0f, m2[i] - m[i] * m[i]))
            // ruhig (sd < 0,02) → nur schmaler Saum um die Kante
            val near = abs(b[i] - 0.5f) < 0.5f * min(1f, 3f / r)
            band[i] = if (near) 1f else (sd / 0.06f).coerceIn(0f, 1f)
        }
        return band
    }

    /** Guided Filter mit Farbführung (je Kanal gemittelt – einfache, robuste Variante). */
    private fun colorGuided(img: IntArray, p: FloatArray, w: Int, h: Int, r: Int, eps: Float): FloatArray {
        val out = FloatArray(p.size)
        for (sh in intArrayOf(16, 8, 0)) {
            val I = FloatArray(p.size) { ((img[it] shr sh) and 255) / 255f }
            val q = SubjectSelect.guidedFilter(I, p, w, h, r, eps)
            for (i in out.indices) out[i] += q[i] / 3f
        }
        return out
    }

    /** Gauß-Näherung über drei Kastenfilter (schnell auch bei großen Radien). */
    private fun gaussian(src: FloatArray, w: Int, h: Int, sigma: Float): FloatArray {
        if (sigma < 0.3f) return src.copyOf()
        val r = ((sqrt(4f * sigma * sigma + 1f) - 1f) / 2f).roundToInt().coerceAtLeast(1)
        return SubjectSelectBox.box(SubjectSelectBox.box(SubjectSelectBox.box(src, w, h, r), w, h, r), w, h, r)
    }

    /**
     * Farben dekontaminieren: im halbtransparenten Rand die Farbe durch die des nahen Motivinneren
     * ersetzen (aus deckenden Pixeln nach außen weitergegeben), Anteil [amount].
     */
    private fun decontaminate(img: IntArray, a: FloatArray, w: Int, h: Int, amount: Float): IntArray {
        val n = a.size
        val r = FloatArray(n); val g = FloatArray(n); val b = FloatArray(n); val wt = FloatArray(n)
        for (i in 0 until n) if (a[i] > 0.95f) { val c = img[i]; r[i] = ((c shr 16) and 255).toFloat(); g[i] = ((c shr 8) and 255).toFloat(); b[i] = (c and 255).toFloat(); wt[i] = 1f }
        // Mehrstufig weichzeichnen und normieren → Motivfarben wandern in den Rand
        var rr = r; var gg = g; var bb = b; var ww = wt
        for (s in intArrayOf(2, 4, 8, 16)) {
            val br = SubjectSelectBox.box(rr, w, h, s); val bg = SubjectSelectBox.box(gg, w, h, s); val bbb = SubjectSelectBox.box(bb, w, h, s); val bw = SubjectSelectBox.box(ww, w, h, s)
            for (i in 0 until n) if (ww[i] < 0.999f && bw[i] > 1e-4f) { val f = 1f / bw[i]; rr[i] = br[i] * f; gg[i] = bg[i] * f; bb[i] = bbb[i] * f; ww[i] = 1f }
            rr = rr.copyOf(); gg = gg.copyOf(); bb = bb.copyOf(); ww = ww.copyOf()
        }
        return IntArray(n) { i ->
            val c = img[i]
            val m = if (a[i] > 0.95f || ww[i] <= 0f) 0f else amount * (1f - a[i]).coerceIn(0f, 1f)
            fun mix(o: Int, t: Float) = (o * (1 - m) + t * m).roundToInt().coerceIn(0, 255)
            (0xFF shl 24) or (mix((c shr 16) and 255, rr[i]) shl 16) or (mix((c shr 8) and 255, gg[i]) shl 8) or mix(c and 255, bb[i])
        }
    }
}

/** Zugang zum Kastenfilter der Motivauswahl. */
internal object SubjectSelectBox {
    fun box(src: FloatArray, w: Int, h: Int, r: Int): FloatArray {
        val tmp = FloatArray(w * h); val out = FloatArray(w * h)
        for (y in 0 until h) {
            var s = 0.0; val o = y * w
            for (x in 0..min(r, w - 1)) s += src[o + x]
            for (x in 0 until w) {
                val l = x - r; val rr = x + r
                tmp[o + x] = (s / (min(w - 1, rr) - max(0, l) + 1)).toFloat()
                if (rr + 1 < w) s += src[o + rr + 1]; if (l >= 0) s -= src[o + l]
            }
        }
        for (x in 0 until w) {
            var s = 0.0
            for (y in 0..min(r, h - 1)) s += tmp[y * w + x]
            for (y in 0 until h) {
                val t = y - r; val bb = y + r
                out[y * w + x] = (s / (min(h - 1, bb) - max(0, t) + 1)).toFloat()
                if (bb + 1 < h) s += tmp[(bb + 1) * w + x]; if (t >= 0) s -= tmp[t * w + x]
            }
        }
        return out
    }
}
