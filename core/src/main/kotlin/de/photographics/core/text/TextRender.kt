package de.photographics.core.text

import de.photographics.core.image.Affine
import de.photographics.core.image.IntRect
import de.photographics.core.image.TileGrid
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Zeichnet einen [TextLayout] mit der Lage [transform] (Textkoordinaten → Dokument) in ein
 * ARGB-Raster der Dokumentgröße. Jede Glyphe wird einzeln gerastert und mit „Normal“ gemischt.
 */
object TextRender {
    fun render(layout: TextLayout, transform: Affine, antiAlias: TextAntiAlias, docW: Int, docH: Int, warp: TextWarp? = null): TileGrid {
        val grid = TileGrid(docW, docH)
        val clip = IntRect.ofSize(docW, docH)
        val warpFn = warp?.takeIf { it.style != TextWarp.Style.NONE }?.let { TextWarper(it, layout.psBounds) }
        for (g in layout.glyphs) {
            val path = g.font.outline(g.gid)
            if (path.isEmpty) continue
            val local = Affine(g.sx, 0.0, g.shear * g.sy, -g.sy, g.x, g.y)
            val src = if (warpFn != null) warpFn.apply(path, local) else path
            val m = if (warpFn != null) transform else local.then(transform)
            val cov = coverage(src, m, clip, g.embolden * transform.scale) ?: continue
            blend(grid, cov, g.color, antiAlias)
        }
        for (d in layout.decorations) {
            val p = GlyphPath().apply {
                val h = d.thickness / 2
                moveTo(d.x0, d.y - h); lineTo(d.x1, d.y - h); lineTo(d.x1, d.y + h); lineTo(d.x0, d.y + h); close()
            }
            val src = warpFn?.apply(p, Affine.IDENTITY) ?: p
            val cov = GlyphRaster.rasterize(src, transform, clip) ?: continue
            blend(grid, cov, d.color, antiAlias)
        }
        grid.compact()
        return grid
    }

    /** Deckung, bei Faux-Fett um [bold] Pixel verbreitert (Höchstwert verschobener Kopien). */
    private fun coverage(path: GlyphPath, m: Affine, clip: IntRect, bold: Double): GlyphRaster.Coverage? {
        val base = GlyphRaster.rasterize(path, m, clip) ?: return null
        if (bold < 0.25) return base
        val r = bold / 2
        val offs = listOf(-r to 0.0, r to 0.0, 0.0 to -r, 0.0 to r, -r * 0.7 to -r * 0.7, r * 0.7 to r * 0.7, -r * 0.7 to r * 0.7, r * 0.7 to -r * 0.7)
        val covs = offs.mapNotNull { (dx, dy) -> GlyphRaster.rasterize(path, m.then(Affine.translate(dx, dy)), clip) } + base
        var area = covs[0].area
        for (c in covs) area = area.union(c.area)
        val out = FloatArray(area.width * area.height)
        for (c in covs) {
            val a = c.area
            for (y in 0 until a.height) for (x in 0 until a.width) {
                val o = (a.top - area.top + y) * area.width + (a.left - area.left + x)
                out[o] = max(out[o], c.values[y * a.width + x])
            }
        }
        return GlyphRaster.Coverage(area, out)
    }

    private fun blend(grid: TileGrid, cov: GlyphRaster.Coverage, color: Int, aa: TextAntiAlias) {
        val a = cov.area
        val px = IntArray(a.width * a.height)
        grid.readRect(a, px)
        val ca = (color ushr 24) / 255f
        val cr = (color shr 16) and 0xFF; val cg = (color shr 8) and 0xFF; val cb = color and 0xFF
        for (i in px.indices) {
            var c = cov.values[i]
            if (c <= 0f) continue
            c = when (aa) {
                TextAntiAlias.NONE -> if (c >= 0.5f) 1f else 0f
                TextAntiAlias.STRONG -> c.toDouble().pow(0.75).toFloat()
                TextAntiAlias.CRISP -> ((c - 0.5f) * 1.15f + 0.5f).coerceIn(0f, 1f)
                else -> c
            }
            val sa = c * ca
            if (sa <= 0f) continue
            val d = px[i]
            val da = (d ushr 24) / 255f
            val oa = sa + da * (1 - sa)
            if (oa <= 0f) continue
            val dr = (d shr 16) and 0xFF; val dg = (d shr 8) and 0xFF; val db = d and 0xFF
            val k = da * (1 - sa)
            val r = ((cr * sa + dr * k) / oa).roundToInt().coerceIn(0, 255)
            val g = ((cg * sa + dg * k) / oa).roundToInt().coerceIn(0, 255)
            val b = ((cb * sa + db * k) / oa).roundToInt().coerceIn(0, 255)
            px[i] = ((oa * 255f).roundToInt().coerceIn(0, 255) shl 24) or (r shl 16) or (g shl 8) or b
        }
        grid.writeRect(a, px)
    }
}
