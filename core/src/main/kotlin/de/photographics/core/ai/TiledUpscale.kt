package de.photographics.core.ai

import de.photographics.core.image.IntRect
import de.photographics.core.image.Resample
import de.photographics.core.image.ResampleMethod
import de.photographics.core.image.TileGrid
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Hochskalieren in Kacheln mit Überlappung: jede Kachel geht durch [infer] (Modellmaßstab), wird auf
 * den Zielmaßstab gebracht und in Leserichtung eingesetzt – an ihrem linken und oberen Rand, wo sie
 * bereits geschriebene Nachbarn überlappt, weich über die Überlappung eingeblendet. So braucht es
 * außer einer Kachel keinen Zwischenspeicher in Zielgröße. Die Transparenz kommt aus einer
 * klassischen Lanczos-Vergrößerung (die Netze kennen nur RGB); deckende Ebenen sparen sie sich.
 */
object TiledUpscale {
    /**
     * [infer]: ARGB-Pixel einer Kachel (Breite, Höhe, Zielbreite, Zielhöhe) → ARGB-Ergebnis in Zielgröße.
     * [tile]/[overlap] in Eingabepixeln; Kacheln am Rand werden ins Bild geschoben, kleine Bilder
     * gehen als eine Kachel in Bildgröße durch.
     */
    fun run(
        src: TileGrid, targetW: Int, targetH: Int, tile: Int, overlap: Int,
        onProgress: (Float) -> Unit, infer: (IntArray, Int, Int, Int, Int) -> IntArray,
    ): TileGrid {
        val w = src.width; val h = src.height
        val tw = min(tile, w); val th = min(tile, h)
        val ovX = if (tw < w) min(overlap, tw / 4) else 0
        val ovY = if (th < h) min(overlap, th / 4) else 0
        val stepX = tw - 2 * ovX; val stepY = th - 2 * ovY
        val sx = targetW.toDouble() / w; val sy = targetH.toDouble() / h
        val opaque = !src.extendsBeyondCanvas && isOpaque(src)
        val out = if (opaque) TileGrid(targetW, targetH) else Resample.resizeGrid(src, targetW, targetH, ResampleMethod.LANCZOS)

        val tilesX = if (tw >= w) 1 else max(1, ceil((w - 2.0 * ovX) / stepX).toInt())
        val tilesY = if (th >= h) 1 else max(1, ceil((h - 2.0 * ovY) / stepY).toInt())
        val total = tilesX * tilesY
        var done = 0
        val dw = max(1, (tw * sx).roundToInt()); val dh = max(1, (th * sy).roundToInt())
        // Einblenden über die ganze Überlappung (2·ov) in Zielpixeln
        val fadeX = FloatArray(dw) { ((it + 0.5) / max(1.0, 2 * ovX * sx)).coerceIn(0.0, 1.0).toFloat() }
        val fadeY = FloatArray(dh) { ((it + 0.5) / max(1.0, 2 * ovY * sy)).coerceIn(0.0, 1.0).toFloat() }
        val inPx = IntArray(tw * th)
        val old = IntArray(dw * dh)

        for (ty in 0 until tilesY) {
            val y0 = min(max(0, h - th), ty * stepY)
            val oy = (y0 * sy).roundToInt()
            for (tx in 0 until tilesX) {
                val x0 = min(max(0, w - tw), tx * stepX)
                src.readRect(IntRect(x0, y0, x0 + tw, y0 + th), inPx)
                val scaled = infer(inPx, tw, th, dw, dh)
                val ox = (x0 * sx).roundToInt()
                val rw = min(dw, targetW - ox); val rh = min(dh, targetH - oy)
                if (rw <= 0 || rh <= 0) continue
                val rect = IntRect(ox, oy, ox + rw, oy + rh)
                val blendX = x0 > 0; val blendY = y0 > 0
                if (!opaque || blendX || blendY) out.readRect(rect, old)
                for (j in 0 until rh) {
                    val fy = if (blendY) fadeY[j] else 1f
                    for (i in 0 until rw) {
                        val f = if (blendX) fy * fadeX[i] else fy
                        val n = scaled[j * dw + i]; val o = old[j * rw + i]
                        val a = if (opaque) 0xFF000000.toInt() else (o and 0xFF000000.toInt())
                        old[j * rw + i] = if (f >= 1f) a or (n and 0xFFFFFF) else {
                            val g = 1f - f
                            val r = (((o shr 16) and 0xFF) * g + ((n shr 16) and 0xFF) * f + 0.5f).toInt()
                            val gg = (((o shr 8) and 0xFF) * g + ((n shr 8) and 0xFF) * f + 0.5f).toInt()
                            val b = ((o and 0xFF) * g + (n and 0xFF) * f + 0.5f).toInt()
                            a or (r shl 16) or (gg shl 8) or b
                        }
                    }
                }
                out.writeRect(rect, old)
                done++
                onProgress(done.toFloat() / total)
            }
        }
        out.compact()
        return out
    }

    private fun isOpaque(g: TileGrid): Boolean {
        val row = IntArray(g.width)
        for (y in 0 until g.height) {
            g.readRect(IntRect(0, y, g.width, y + 1), row)
            for (c in row) if ((c ushr 24) != 0xFF) return false
        }
        return true
    }
}
