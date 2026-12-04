package de.photographics.core.text

import de.photographics.core.image.Affine
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin

/**
 * Text verkrümmen: verbiegt Umrisse in Textkoordinaten über den Grenzen [bounds] des Satzes.
 * Die Stile folgen Photoshops Hüllen (Bogen, Wulst, Flagge …); Biegung und Verzerrung −1…1.
 * Abgeglichen mit Photoshop 2026 (Punktraster, Biegung 50 %): Bogen exakt, die übrigen Stile als
 * geschlossene Formeln aus den Messungen; Muschel und Wirbel nur angenähert.
 */
class TextWarper(private val w: TextWarp, bounds: DoubleArray) {
    private val cx = (bounds[0] + bounds[2]) / 2
    private val cy = (bounds[1] + bounds[3]) / 2
    private val hw = max(1.0, (bounds[2] - bounds[0]) / 2)
    private val hh = max(1.0, (bounds[3] - bounds[1]) / 2)
    private val maxSeg = max(1.0, hw / 48)

    /** Umriss mit [local] in Textkoordinaten bringen, flach machen, verkrümmen. */
    fun apply(path: GlyphPath, local: Affine): GlyphPath {
        val segs = GlyphRaster.flatten(path, local, 0.1)
        val out = GlyphPath()
        var lastX = Double.NaN; var lastY = Double.NaN
        var i = 0
        while (i < segs.size) {
            val ax = segs[i]; val ay = segs[i + 1]; val bx = segs[i + 2]; val by = segs[i + 3]
            i += 4
            if (ax != lastX || ay != lastY) { val (x, y) = map(ax, ay); out.moveTo(x, y) }
            // Lange Strecken unterteilen, damit gerade Kanten mitgebogen werden
            val n = max(1, (hypot(bx - ax, by - ay) / maxSeg).toInt())
            for (k in 1..n) { val t = k.toDouble() / n; val (x, y) = map(ax + (bx - ax) * t, ay + (by - ay) * t); out.lineTo(x, y) }
            lastX = bx; lastY = by
        }
        out.close()
        return out
    }

    fun map(x: Double, y: Double): Pair<Double, Double> {
        // Senkrechte Verkrümmung: Achsen tauschen
        if (w.vertical) { val (a, b) = mapH(y - cy + cx, x - cx + cy, hh, hw); return (b - cy + cx) to (a - cx + cy) }
        return mapH(x, y, hw, hh)
    }

    private fun mapH(x: Double, y: Double, hw: Double, hh: Double): Pair<Double, Double> {
        val u = (x - cx) / hw; val v = (y - cy) / hh
        val b = w.bend.toDouble()
        // Verschiebung in Einheiten der halben Breite/Höhe (gemessen an Photoshop 2026, Biegung 50 %,
        // Punktraster auf Smartobjekt; ~/vm-tools/text/warpgrid.jsx)
        var du = 0.0; var dv = 0.0
        val bow = u * (1 - u * u)          // ungerade Kubik: 0 an Mitte und Rändern
        val hump = 1 - u * u               // Bogenform
        val pinch = 0.18 * b * bow         // leichte waagerechte Raffung der Bogenstile
        var nx = x; var ny = y
        when (w.style) {
            TextWarp.Style.NONE -> {}
            TextWarp.Style.ARC -> {
                // Unterkante (b > 0) bzw. Oberkante (b < 0) wird ein Kreisbogen durch ihre Ecken,
                // Winkel ±|b|·90°; darüber konzentrische Kreise im gleichen radialen Abstand
                if (abs(b) > 1e-4) {
                    val th = abs(b) * PI / 2
                    val rb = hw / sin(th)
                    val a = u * th
                    if (b > 0) {
                        val ccy = cy + hh + rb * cos(th); val r = rb + (cy + hh - y)
                        nx = cx + r * sin(a); ny = ccy - r * cos(a)
                    } else {
                        val ccy = cy - hh - rb * cos(th); val r = rb + (y - (cy - hh))
                        nx = cx + r * sin(a); ny = ccy + r * cos(a)
                    }
                }
            }
            TextWarp.Style.ARC_LOWER -> { dv = b * hump * (v + 1); du = pinch * (v + 1) / 2 }
            TextWarp.Style.ARC_UPPER -> { dv = -b * hump * (1 - v); du = pinch * (1 - v) / 2 }
            TextWarp.Style.ARCH -> { dv = -2 * b * hump; du = pinch }
            TextWarp.Style.BULGE -> { dv = 2 * b * v * hump; du = pinch }
            TextWarp.Style.SHELL_LOWER, TextWarp.Style.SHELL_UPPER -> {
                // Näherung: die freie Kante wird zum Bogen, Ecken wandern nach außen und zur festen Kante
                val t = if (w.style == TextWarp.Style.SHELL_LOWER) (v + 1) / 2 else (1 - v) / 2
                val sgn = if (w.style == TextWarp.Style.SHELL_LOWER) 1.0 else -1.0
                du = 1.14 * b * u * t * t
                dv = sgn * 2 * b * t * t * (hump - 0.55 * u * u)
            }
            TextWarp.Style.FLAG -> dv = 3 * b * bow
            TextWarp.Style.WAVE -> dv = -1.5 * b * bow * (1 - v * v)
            TextWarp.Style.FISH -> dv = -3 * b * bow * v
            TextWarp.Style.RISE -> { val t = (u + 1) / 2; dv = 4 * b * (1 - (3 * t * t - 2 * t * t * t)) }
            TextWarp.Style.FISHEYE -> { du = 0.75 * b * bow * (1 - v * v); dv = 0.75 * b * v * (1 - v * v) * hump }
            TextWarp.Style.INFLATE -> { du = 0.5 * b * u * (1 - v * v); dv = 0.5 * b * v * hump }
            TextWarp.Style.SQUEEZE -> { du = -0.5 * b * u * (1 - v * v); dv = 0.5 * b * v * hump }
            TextWarp.Style.TWIST -> {
                // Näherung (Photoshop dreht in der Mitte stärker, am Rand nicht)
                val k = 0.5 * b * (1 - u * u) * (1 - v * v)
                du = k * v * 2; dv = -k * u * 2
            }
        }
        nx += du * hw; ny += dv * hh
        // Verzerrung: perspektivisch zur einen Seite größer
        val hd = w.horizontalDistortion.toDouble(); val vd = w.verticalDistortion.toDouble()
        if (hd != 0.0) ny = cy + (ny - cy) * (1 + hd * u)
        if (vd != 0.0) nx = cx + (nx - cx) * (1 + vd * v)
        return nx to ny
    }
}
