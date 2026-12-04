package de.photographics.core.adjust

import kotlin.math.abs
import kotlin.math.cbrt
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Schwarz-, Grau- und Weißpunkt-Pipetten von Tonwertkorrektur und Gradationskurven wie in
 * Photoshop 2026 (nachgemessen 2026-11-26, ~/vm-tools/parity/eyedrop):
 * - Schwarz/Weiß: je Kanal wird der aufgenommene Wert zum Eingabe-Schwarz bzw. -Weiß.
 * - Grau: je Kanal ein Gamma, das den Pixel neutral macht, ohne die Helligkeit zu ändern. Ziel T
 *   mit ln(T) = −(|ln r|·|ln g|·|ln b|)^(1/3) (r, g, b in 0…1); Gamma = ln(v)/ln(T), auf zwei
 *   Stellen gerundet. Tonwerte nutzen es direkt, Kurven als Punkt (255·0,5^Gamma → 127).
 */
object Eyedroppers {
    /** Gammas je Kanal (R, G, B) für den Graupunkt [rgb] (0xRRGGBB). */
    fun grayGammas(rgb: Int): FloatArray {
        val v = intArrayOf((rgb shr 16) and 0xFF, (rgb shr 8) and 0xFF, rgb and 0xFF).map { it.coerceIn(1, 254) / 255.0 }
        val lt = -cbrt(abs(ln(v[0])) * abs(ln(v[1])) * abs(ln(v[2])))
        return FloatArray(3) { c -> ((ln(v[c]) / lt).coerceIn(0.1, 9.99) * 100).roundToInt() / 100f }
    }

    /** Ziel-Helligkeit (0…255) des Graupunkts. */
    fun grayTarget(rgb: Int): Double {
        val v = intArrayOf((rgb shr 16) and 0xFF, (rgb shr 8) and 0xFF, rgb and 0xFF).map { it.coerceIn(1, 254) / 255.0 }
        return 255 * exp(-cbrt(abs(ln(v[0])) * abs(ln(v[1])) * abs(ln(v[2]))))
    }

    private fun ch(rgb: Int, c: Int) = (rgb shr (16 - 8 * c)) and 0xFF

    // ---- Farbton/Sättigung

    /** Pipetten von Farbton/Sättigung: Bereich setzen, erweitern (Umschalt), verkleinern (Alt). */
    enum class HuePick { SET, ADD, SUBTRACT }

    /** HSL-Farbton (Grad) einer Farbe, null bei Grau. */
    fun hueOf(color: Int): Float? {
        val r = ((color shr 16) and 0xFF) / 255f; val g = ((color shr 8) and 0xFF) / 255f; val b = (color and 0xFF) / 255f
        if (maxOf(r, g, b) - minOf(r, g, b) < 1f / 255f) return null
        val out = FloatArray(3); de.photographics.core.image.Colors.rgbToHsl(r, g, b, out); return out[0]
    }

    /** Farbbereich, in dem der Farbton [h] am stärksten wirkt (bei gleichem Gewicht der nähere Mittelpunkt). */
    fun rangeFor(a: HueSaturationAdj, h: Float): Int = a.ranges.indices.maxByOrNull { i ->
        val r = a.ranges[i]; val d = abs(((h - r.center) % 360f + 540f) % 360f - 180f)
        r.weight(h) * 1000f - d
    } ?: 0

    /**
     * Klick mit Pipette ([mode]) oder Bildregler (mode = null) in Farbton/Sättigung wie in Photoshop:
     * Im Bereich „Standard“ ([selected] = -1) und beim Bildregler wird zuerst der passende Farbbereich
     * gewählt, dann die Pipette angewandt. Ergebnis: (gewählter Bereich, Einstellung); null bei Grau.
     */
    fun hueSatPick(a: HueSaturationAdj, selected: Int, color: Int, mode: HuePick?): Pair<Int, HueSaturationAdj>? {
        val h = hueOf(color) ?: return null
        val sel = if (selected < 0 || mode == null) rangeFor(a, h) else selected
        val r = a.ranges[sel]
        val nr = when (mode) {
            HuePick.SET -> HueRange.around(h, r)
            HuePick.ADD -> r.extendTo(h)
            HuePick.SUBTRACT -> r.shrinkFrom(h)
            null -> r
        }
        return sel to (if (nr != r) a.withRange(sel, nr) else a)
    }

    /**
     * Bildregler der Gradationskurven: Eingabewert unter dem Zeiger – im RGB-Kanal ([channel] 0)
     * Photoshops Luminanz 0,30·R + 0,59·G + 0,11·B, sonst der Kanalwert.
     */
    fun curveInput(color: Int, channel: Int): Int {
        val r = (color shr 16) and 0xFF; val g = (color shr 8) and 0xFF; val b = color and 0xFF
        return when (channel) { 1 -> r; 2 -> g; 3 -> b; else -> (0.30 * r + 0.59 * g + 0.11 * b).roundToInt() }.coerceIn(0, 255)
    }

    /** Bildregler: Punkt bei [x] anfassen (vorhandener in ±3 oder neu auf der Kurve). Ergebnis: (Punkte, Index). */
    fun curveGrab(points: List<Pair<Int, Int>>, x: Int): Pair<List<Pair<Int, Int>>, Int> {
        val p = points.sortedBy { it.first }.toMutableList()
        var i = p.indexOfFirst { abs(it.first - x) <= 3 }
        if (i < 0) { p += x to CurvesAdj.evaluate(p, x); p.sortBy { it.first }; i = p.indexOfFirst { it.first == x } }
        return p to i
    }

    // ---- Tonwertkorrektur

    fun levelsBlack(a: LevelsAdj, rgb: Int): LevelsAdj {
        var r = a
        for (c in 0..2) r = r.withChannel(c + 1, r.channel(c + 1).copy(inBlack = ch(rgb, c).coerceAtMost(253)).let {
            if (it.inWhite <= it.inBlack + 1) it.copy(inWhite = (it.inBlack + 2).coerceAtMost(255)) else it })
        return r
    }

    fun levelsWhite(a: LevelsAdj, rgb: Int): LevelsAdj {
        var r = a
        for (c in 0..2) r = r.withChannel(c + 1, r.channel(c + 1).copy(inWhite = ch(rgb, c).coerceAtLeast(2)).let {
            if (it.inBlack >= it.inWhite - 1) it.copy(inBlack = (it.inWhite - 2).coerceAtLeast(0)) else it })
        return r
    }

    fun levelsGray(a: LevelsAdj, rgb: Int): LevelsAdj {
        val g = grayGammas(rgb)
        var r = a
        for (c in 0..2) r = r.withChannel(c + 1, r.channel(c + 1).copy(gamma = g[c]))
        return r
    }

    // ---- Gradationskurven

    private fun curve(a: CurvesAdj, c: Int) = when (c) { 0 -> a.red; 1 -> a.green; else -> a.blue } ?: listOf(0 to 0, 255 to 255)
    private fun withCurve(a: CurvesAdj, c: Int, p: List<Pair<Int, Int>>): CurvesAdj {
        val pts = p.sortedBy { it.first }.distinctBy { it.first }
        val id = pts == listOf(0 to 0, 255 to 255)
        return when (c) { 0 -> a.copy(red = pts.takeUnless { id }); 1 -> a.copy(green = pts.takeUnless { id }); else -> a.copy(blue = pts.takeUnless { id }) }
    }

    fun curvesBlack(a: CurvesAdj, rgb: Int): CurvesAdj {
        var r = a
        for (c in 0..2) { val v = ch(rgb, c).coerceAtMost(254); r = withCurve(r, c, curve(r, c).filter { it.first > v } + (v to 0)) }
        return r
    }

    fun curvesWhite(a: CurvesAdj, rgb: Int): CurvesAdj {
        var r = a
        for (c in 0..2) { val v = ch(rgb, c).coerceAtLeast(1); r = withCurve(r, c, curve(r, c).filter { it.first < v } + (v to 255)) }
        return r
    }

    fun curvesGray(a: CurvesAdj, rgb: Int): CurvesAdj {
        val g = grayGammas(rgb)
        var r = a
        for (c in 0..2) {
            if (abs(g[c] - 1f) < 0.005f) continue
            val x = (255 * 0.5.pow(g[c].toDouble())).roundToInt().coerceIn(1, 254)
            // Photoshop setzt einen Punkt bei Ausgabe 127; vorhandene Punkte in der Nähe weichen
            r = withCurve(r, c, curve(r, c).filter { abs(it.first - x) > 3 || it.first == 0 || it.first == 255 } + (x to 127))
        }
        return r
    }
}
