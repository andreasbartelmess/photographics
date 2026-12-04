package de.photographics.core.doc

/**
 * „Mischen, wenn“ (Fülloptionen) wie Photoshop: je Kanal – Grau, Rot, Grün, Blau – ein Bereich für
 * diese Ebene und einer für die darunterliegenden Pixel. Ein Bereich hat vier Werte 0..255: Schwarz
 * Anfang/Ende und Weiß Anfang/Ende (geteilte Regler mit Alt). Außerhalb wird die Ebene ausgeblendet,
 * in den geteilten Abschnitten linear übergeblendet.
 *
 * Gespeichert wie im PSD (Ebenendatensatz, „Blending ranges“): je Bereich vier Bytes, Reihenfolge
 * Grau diese/darunter, Rot diese/darunter, Grün …, Blau …, weitere Bereiche bleiben roh erhalten.
 *
 * In Photoshop 2026 nachgemessen (~/vm-tools/pg/blendif.jsx): Gewicht im unteren Übergang
 * (v − b0 + 1)/(b1 − b0 + 1), im oberen (w1 − v + 1)/(w1 − w0 + 1); mehrere Kanäle multiplizieren
 * sich; Grau = (19650·R + 38668·G + 7218·B) / 65536, gerundet (≈ 0,30/0,59/0,11; Rot 31,5 rundet ab, Grün 88,5 auf).
 */
class BlendRanges(val raw: ByteArray) {
    /** Bereich [index] (0 = Grau diese Ebene, 1 = Grau darunter, 2 = Rot diese …) als b0, b1, w0, w1. */
    fun range(index: Int): IntArray = IntArray(4) { k -> raw.getOrNull(index * 4 + k)?.toInt()?.and(0xFF) ?: (if (k < 2) 0 else 255) }

    fun withRange(index: Int, v: IntArray): BlendRanges {
        val out = raw.copyOf(maxOf(raw.size, (index + 1) * 4, 40))
        for (i in raw.size until out.size step 4) { out[i] = 0; out[i + 1] = 0; out[i + 2] = 0xFF.toByte(); out[i + 3] = 0xFF.toByte() }
        for (k in 0..3) out[index * 4 + k] = v[k].coerceIn(0, 255).toByte()
        return BlendRanges(out)
    }

    /** Wirkt nichts (alle Bereiche 0, 0, 255, 255)? */
    val isDefault: Boolean get() = (0 until 8).all { range(it).contentEquals(DEFAULT) }

    override fun equals(other: Any?) = other is BlendRanges && raw.contentEquals(other.raw)
    override fun hashCode() = raw.contentHashCode()

    /**
     * Gewicht 0..1 der Ebene für einen Pixel: [src] = Farbe der Ebene, [dst] = Farbe darunter (je 0xRRGGBB).
     */
    fun weight(src: Int, dst: Int): Float {
        var w = 1f
        for ((i, r) in active) {
            w *= ramp(channel(if (i % 2 == 0) src else dst, i / 2), r)
            if (w == 0f) return 0f
        }
        return w
    }

    /** Wirksame Bereiche (Index, Werte) – einmal berechnet. */
    private val active: List<Pair<Int, IntArray>> by lazy { (0 until 8).map { it to range(it) }.filter { !it.second.contentEquals(DEFAULT) } }

    companion object {
        val DEFAULT = intArrayOf(0, 0, 255, 255)
        fun defaults() = BlendRanges(ByteArray(40) { if (it % 4 < 2) 0 else 0xFF.toByte() })

        fun gray(rgb: Int): Int = (19650 * ((rgb shr 16) and 0xFF) + 38668 * ((rgb shr 8) and 0xFF) + 7218 * (rgb and 0xFF) + 32768) shr 16

        private fun channel(rgb: Int, c: Int) = when (c) { 0 -> gray(rgb); 1 -> (rgb shr 16) and 0xFF; 2 -> (rgb shr 8) and 0xFF; else -> rgb and 0xFF }

        fun ramp(v: Int, r: IntArray): Float {
            val (b0, b1, w0, w1) = r.toList()
            if (v < b0 || v > w1) return 0f
            val lo = if (v >= b1) 1f else (v - b0 + 1f) / (b1 - b0 + 1f)
            val hi = if (v <= w0) 1f else (w1 - v + 1f) / (w1 - w0 + 1f)
            return minOf(lo, hi)
        }
    }
}
