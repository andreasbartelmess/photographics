package de.photographics.core.adjust

import de.photographics.core.tr
import kotlin.math.cbrt
import kotlin.math.pow
import kotlin.math.roundToInt

/** Interpolationsmethode eines Verlaufs (Photoshop 2022+; Kennung im PSD-Block „grdm“ ab Version 3). */
enum class GradientMethod(val psKey: String, val label: String) {
    PERCEPTUAL("Perc", tr("Perzeptiv")),
    LINEAR("Lnr ", tr("Linear")),
    CLASSIC("Gcls", tr("Klassisch")),
    SMOOTH("Smoo", tr("Glatt")),
    STRIPES("GIMs", tr("Streifen"));

    companion object { fun fromPsKey(k: String) = entries.firstOrNull { it.psKey == k } ?: CLASSIC }
}

/** Farbunterbrechung: Lage 0..4096, Mittelpunkt 0..100 % (zum Abschnitt, der hier endet), Farbe RGB. */
data class GradientColorStop(val location: Int, val midpoint: Int, val color: Int)

/** Deckkraftunterbrechung (für die Verlaufsumsetzung ohne Wirkung, wird aber gespeichert). */
data class GradientOpacityStop(val location: Int, val midpoint: Int, val opacity: Int)

/**
 * Verlaufsumsetzung (Photoshop: Gradient Map): Helligkeit 0,30·R + 0,59·G + 0,11·B wählt die Farbe im Verlauf.
 * Gegen Photoshop 2026 vermessen (~/vm-tools/pg/gm):
 * - Mittelpunkt: stückweise linear (bei m % des Abschnitts die halbe Mischung).
 * - Klassisch/Linear/Perzeptiv: kubische Hermite-Kurve je Kanal über alle Unterbrechungen, gleichmäßig
 *   parametrisiert (jeder Abschnitt Länge 1). Tangente auf jeder Seite = (1 − s)·eigene Differenz +
 *   s·Mittel der Nachbardifferenzen, außerhalb der Enden Differenz 0; s = Glättung (0..1).
 *   Klassisch rechnet in den sRGB-Werten, Linear im linearen Licht, Perzeptiv in Oklab.
 *   Zwei Unterbrechungen, Glättung 100 %: Gewicht (t + smoothstep(t)) / 2.
 *   Klassisch und Perzeptiv begrenzen jeden Kanal auf den Bereich der beiden Unterbrechungen des Abschnitts
 *   (damit bleibt Perzeptiv auch bei kräftigen Farben exakt). Linear mit Glättung und ≥ 3 Unterbrechungen weicht
 *   an Unterbrechungen, an denen ein Kanal umkehrt, um einige Stufen ab (Photoshops Verfahren dort unbekannt).
 * - Glatt: Oklab mit fester Gewichtskurve je Abschnitt (Glättung ohne Wirkung; mit zwei Unterbrechungen
 *   exakt, mit mehr weicht Photoshop über die Abschnitte hinweg leicht ab).
 * - Streifen: Farbe einer Unterbrechung bis zur nächsten.
 * Verbleibende Farben außerhalb von sRGB werden kanalweise begrenzt.
 */
data class GradientMapAdj(
    val stops: List<GradientColorStop> = listOf(GradientColorStop(0, 50, 0x000000), GradientColorStop(4096, 50, 0xFFFFFF)),
    val opacityStops: List<GradientOpacityStop> = listOf(GradientOpacityStop(0, 50, 100), GradientOpacityStop(4096, 50, 100)),
    val method: GradientMethod = GradientMethod.SMOOTH,
    /** Glättung 0..4096 (Photoshop „Interpolation“, 4096 = 100 %). */
    val smoothness: Int = 4096,
    val reverse: Boolean = false,
    val dither: Boolean = false,
    val name: String = tr("Benutzerdefiniert"),
) : Adjustment() {
    override val type get() = AdjustmentType.GRADIENT_MAP

    override fun params(): List<AdjParam> = listOf(
        AdjParam(tr("Glättung %"), 0f, 100f, smoothness * 100f / 4096f),
        AdjParam(tr("Umkehren"), 0f, 1f, if (reverse) 1f else 0f, kind = AdjParam.Kind.SWITCH),
        AdjParam(tr("Dithern"), 0f, 1f, if (dither) 1f else 0f, kind = AdjParam.Kind.SWITCH),
    )

    override fun withValues(v: FloatArray) = copy(smoothness = (v[0] * 4096f / 100f).roundToInt().coerceIn(0, 4096), reverse = v[1] >= 0.5f, dither = v[2] >= 0.5f)

    /** Farbe (RGB) für die Lage [t] 0..1 im Verlauf. */
    fun colorAt(t: Double): Int {
        val sorted = stops.sortedBy { it.location }
        if (sorted.isEmpty()) return 0
        val v = interpolate(DoubleArray(sorted.size) { sorted[it].location / 4096.0 }, IntArray(sorted.size) { sorted[it].midpoint },
            Array(sorted.size) { toSpace(sorted[it].color) }, t) ?: return sorted[it(sorted.size, t, sorted.map { it.location })].color and 0xFFFFFF
        return fromSpace(v)
    }

    /** Index der Unterbrechung, deren Wert unverändert gilt (vor/an/nach den Enden, Streifen), sonst nicht benutzt. */
    private fun it(n: Int, t: Double, locs: List<Int>): Int {
        val x = locs.map { it / 4096.0 }
        if (n == 1 || t < x[0]) return 0
        if (t == x[0]) return x.indexOfLast { it == x[0] }
        if (t >= x.last()) return n - 1
        var i = 0
        while (i < n - 2 && t >= x[i + 1]) i++
        return i
    }

    /**
     * Gemeinsame Interpolation für Farbe und Deckkraft (Werte schon im Raum der Methode). null = der Wert einer
     * Unterbrechung gilt unverändert (siehe [it]).
     */
    private fun interpolate(x: DoubleArray, mids: IntArray, y: Array<DoubleArray>, t: Double): DoubleArray? {
        if (x.size == 1 || t <= x[0] || t >= x.last()) return null
        var i = 0
        while (i < x.size - 2 && t >= x[i + 1]) i++
        if (method == GradientMethod.STRIPES) return null
        val span = x[i + 1] - x[i]
        var u = if (span <= 0) 1.0 else (t - x[i]) / span
        val m = (mids[i + 1].coerceIn(1, 99)) / 100.0
        u = if (u < m) 0.5 * u / m else 0.5 + 0.5 * (u - m) / (1 - m)
        val dims = y[0].size
        val out = DoubleArray(dims)
        if (method == GradientMethod.SMOOTH) {
            val w = smoothWeight(u)
            for (c in 0 until dims) out[c] = y[i][c] + (y[i + 1][c] - y[i][c]) * w
        } else {
            val s = smoothness.coerceIn(0, 4096) / 4096.0
            val h00 = 2 * u * u * u - 3 * u * u + 1; val h10 = u * u * u - 2 * u * u + u
            val h01 = -2 * u * u * u + 3 * u * u; val h11 = u * u * u - u * u
            for (c in 0 until dims) {
                fun diff(k: Int) = if (k < 0 || k >= y.size - 1) 0.0 else y[k + 1][c] - y[k][c]
                val own = diff(i)
                val t0 = (1 - s) * own + s * (diff(i - 1) + own) / 2
                val t1 = (1 - s) * own + s * (own + diff(i + 1)) / 2
                out[c] = h00 * y[i][c] + h10 * t0 + h01 * y[i + 1][c] + h11 * t1
                // Klassisch und Perzeptiv schießen nicht über die beiden Unterbrechungen des Abschnitts hinaus
                if (method != GradientMethod.LINEAR) out[c] = out[c].coerceIn(minOf(y[i][c], y[i + 1][c]), maxOf(y[i][c], y[i + 1][c]))
            }
        }
        return out
    }

    /**
     * Deckkraft 0..1 an der Lage [t]. Photoshop behandelt die Deckkraft wie einen Grauwert (sRGB): Klassisch
     * interpoliert sie direkt, Linear in Linearlicht Y, Perzeptiv/Glatt in Oklab-L (= ∛Y); heraus kommt bei den
     * beiden letzten Y^0,66 – bei Perzeptiv auch an den Unterbrechungen selbst (30 % → 18 %), bei Glatt nicht.
     * Offen: Glatt mit Mittelpunkt ≠ 50 % (bis 15 Stufen) und mit mehr als 2 Unterbrechungen (bis 7, Photoshop glättet über die Unterbrechung hinweg). Gegen Photoshop 2026 vermessen
     * (~/vm-tools/pg/fill, Aufträge oq/op): höchstens 1 Stufe.
     */
    fun opacityAt(t: Double): Double {
        val o = opacityStops.sortedBy { it.location }
        if (o.isEmpty()) return 1.0
        fun fwd(a: Double) = when (method) {
            GradientMethod.CLASSIC, GradientMethod.STRIPES -> a
            GradientMethod.LINEAR -> decode(a)
            GradientMethod.PERCEPTUAL -> Math.cbrt(decode(a))
            // Glatt: Unterbrechungen bleiben erhalten (kein sRGB-Umweg), Verlauf aber wie Perzeptiv
            GradientMethod.SMOOTH -> Math.pow(a, 1 / (3 * OPACITY_EXP))
        }
        fun back(v: Double) = when (method) {
            GradientMethod.CLASSIC, GradientMethod.STRIPES -> v
            GradientMethod.LINEAR -> Math.pow(v.coerceAtLeast(0.0), OPACITY_EXP)
            GradientMethod.PERCEPTUAL, GradientMethod.SMOOTH -> Math.pow(v.coerceAtLeast(0.0).let { it * it * it }, OPACITY_EXP)
        }
        val ys = Array(o.size) { doubleArrayOf(fwd(o[it].opacity / 100.0)) }
        val v = interpolate(DoubleArray(o.size) { o[it].location / 4096.0 }, IntArray(o.size) { o[it].midpoint }, ys, t)
            ?: ys[it(o.size, t, o.map { it.location })]
        return back(v[0]).coerceIn(0.0, 1.0)
    }

    private fun toSpace(rgb: Int): DoubleArray {
        val r = ((rgb shr 16) and 0xFF) / 255.0; val g = ((rgb shr 8) and 0xFF) / 255.0; val b = (rgb and 0xFF) / 255.0
        return when (method) {
            GradientMethod.CLASSIC, GradientMethod.STRIPES -> doubleArrayOf(r, g, b)
            GradientMethod.LINEAR -> doubleArrayOf(decode(r), decode(g), decode(b))
            GradientMethod.PERCEPTUAL, GradientMethod.SMOOTH -> toOklab(decode(r), decode(g), decode(b))
        }
    }

    private fun fromSpace(v: DoubleArray): Int {
        val lin = when (method) {
            GradientMethod.CLASSIC, GradientMethod.STRIPES -> return pack(v[0], v[1], v[2])
            GradientMethod.LINEAR -> v
            GradientMethod.PERCEPTUAL, GradientMethod.SMOOTH -> fromOklab(v)
        }
        return pack(encode(lin[0]), encode(lin[1]), encode(lin[2]))
    }

    override fun compile(): RgbMap {
        // Lage in 4096 Schritten (wie Photoshops Verlaufslänge): die Helligkeit wird dafür nicht auf ganze Stufen gerundet
        val table = IntArray(4097) { colorAt(if (reverse) 1 - it / 4096.0 else it / 4096.0) }
        // Helligkeit wie Photoshop: 0,30 R + 0,59 G + 0,11 B (Summe der Gewichte 65536)
        return RgbMap { c ->
            val lum = 19661L * ((c shr 16) and 0xFF) + 38666L * ((c shr 8) and 0xFF) + 7209L * (c and 0xFF)
            table[((lum * 4096 + 8_355_840) / 16_711_680).toInt()]
        }
    }

    companion object {
        /** Ausgabe-Exponent der Deckkraft für Linear/Perzeptiv/Glatt (Photoshop, vermessen). */
        private const val OPACITY_EXP = 0.66
        private fun st(vararg c: Pair<Int, Int>) = c.map { GradientColorStop(it.first, 50, it.second) }

        /** Vorgaben (Photoshop „Grundlagen“ und einige Tonungen): Name und Farbunterbrechungen. */
        val PRESETS: List<Pair<String, List<GradientColorStop>>> by lazy { listOf(
            tr("Schwarz, Weiß") to st(0 to 0x000000, 4096 to 0xFFFFFF),
            tr("Weiß, Schwarz") to st(0 to 0xFFFFFF, 4096 to 0x000000),
            tr("Sepia") to st(0 to 0x1A0F05, 2048 to 0x8C6A45, 4096 to 0xF5E9D0),
            tr("Kühles Blau") to st(0 to 0x05101F, 2048 to 0x4A6E93, 4096 to 0xE6F0FA),
            tr("Teal und Orange") to st(0 to 0x0E2A33, 2048 to 0x7A8C88, 4096 to 0xF2C28A),
            tr("Violett, Orange") to st(0 to 0x290A59, 4096 to 0xFF7C00),
            tr("Infrarot") to st(0 to 0x000000, 1365 to 0x6A0DAD, 2731 to 0xFF4500, 4096 to 0xFFFF80),
        ) }

        private fun pack(r: Double, g: Double, b: Double): Int {
            fun q(v: Double) = (v.coerceIn(0.0, 1.0) * 255.0).roundToInt()
            return (q(r) shl 16) or (q(g) shl 8) or q(b)
        }
        private fun decode(v: Double) = if (v <= 0.04045) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4)
        private fun encode(v: Double): Double { val c = v.coerceIn(0.0, 1.0); return if (c <= 0.0031308) c * 12.92 else 1.055 * c.pow(1 / 2.4) - 0.055 }

        private fun toOklab(r: Double, g: Double, b: Double): DoubleArray {
            val l = cbrt(0.4122214708 * r + 0.5363325363 * g + 0.0514459929 * b)
            val m = cbrt(0.2119034982 * r + 0.6806995451 * g + 0.1073969566 * b)
            val s = cbrt(0.0883024619 * r + 0.2817188376 * g + 0.6299787005 * b)
            return doubleArrayOf(0.2104542553 * l + 0.7936177850 * m - 0.0040720468 * s,
                1.9779984951 * l - 2.4285922050 * m + 0.4505937099 * s,
                0.0259040371 * l + 0.7827717662 * m - 0.8086757660 * s)
        }

        private fun fromOklab(v: DoubleArray): DoubleArray {
            val l = (v[0] + 0.3963377774 * v[1] + 0.2158037573 * v[2]).pow(3)
            val m = (v[0] - 0.1055613458 * v[1] - 0.0638541728 * v[2]).pow(3)
            val s = (v[0] - 0.0894841775 * v[1] - 1.2914855480 * v[2]).pow(3)
            return doubleArrayOf(4.0767416621 * l - 3.3077115913 * m + 0.2309699292 * s,
                -1.2684380046 * l + 2.6097574011 * m - 0.3413193965 * s,
                -0.0041960863 * l - 0.7034186147 * m + 1.7076147010 * s)
        }

        /** Gewicht der Methode „Glatt“ im Abschnitt (aus Photoshop-Messungen, ungerades Polynom in 2u − 1). */
        internal fun smoothWeight(u: Double): Double {
            val x = 2 * u - 1; val x2 = x * x
            return (u + x * (0.0204 + x2 * (0.1031 + x2 * (-0.187 + x2 * 0.0641)))).coerceIn(0.0, 1.0)
        }
    }
}
