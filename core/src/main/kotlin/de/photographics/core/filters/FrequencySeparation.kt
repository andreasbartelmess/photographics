package de.photographics.core.filters

import de.photographics.core.image.IntRect
import de.photographics.core.image.PsGauss
import de.photographics.core.image.TileGrid

/**
 * Frequenztrennung wie in Photoshop: Tiefen = Gaußscher Weichzeichner, Höhen = „Bild anwenden“ mit
 * Subtrahieren, Skalierung 2, Versatz 128 – im Modus „Lineares Licht“ über den Tiefen ergibt das wieder
 * das Original (8 Bit: bis auf ±1 bei ungeraden Unterschieden, wie in Photoshop).
 */
object FrequencySeparation {
    /** Streifenweise, damit auch große Bilder nicht auf einmal im Speicher liegen. */
    fun split(src: TileGrid, area: IntRect, radius: Float): Pair<TileGrid, TileGrid> {
        val low = TileGrid(src.width, src.height)
        val high = TileGrid(src.width, src.height)
        if (area.isEmpty) return low to high
        val margin = (radius * 3).toInt() + 1
        val bandH = maxOf(16, 1_500_000 / maxOf(1, area.width))
        var y = area.top
        while (y < area.bottom) {
            val band = IntRect(area.left, y, area.right, minOf(area.bottom, y + bandH))
            val read = IntRect(band.left, band.top - margin, band.right, band.bottom + margin).intersect(area)
            val px = IntArray(read.width * read.height).also { src.readRect(read, it) }
            val bl = PsGauss.blurArgb(px, read.width, read.height, radius)
            val outL = IntArray(band.width * band.height)
            val outH = IntArray(band.width * band.height)
            val dy = band.top - read.top
            for (row in 0 until band.height) {
                val si = (row + dy) * read.width
                val oi = row * band.width
                for (x in 0 until band.width) {
                    val o = px[si + x]; val b = bl[si + x]
                    outL[oi + x] = b
                    fun ch(s: Int): Int {
                        val d = ((o shr s) and 0xFF) - ((b shr s) and 0xFF)
                        // (Original − Tiefen) / 2 + 128, abgerundet wie Photoshops „Bild anwenden“
                        return Math.floorDiv(d, 2).plus(128).coerceIn(0, 255)
                    }
                    outH[oi + x] = (o and 0xFF000000.toInt()) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
                }
            }
            low.writeRect(band, outL)
            high.writeRect(band, outH)
            y = band.bottom
        }
        return low to high
    }
}
