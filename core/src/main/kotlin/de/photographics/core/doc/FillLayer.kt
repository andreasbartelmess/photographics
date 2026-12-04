package de.photographics.core.doc

import de.photographics.core.adjust.GradientMapAdj
import de.photographics.core.image.IntRect
import de.photographics.core.image.TileGrid
import de.photographics.core.tr
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

/** Verlaufsart einer Verlaufsfüllung (Photoshop-Kennung im Descriptor „GrdT“). */
enum class GradientShape(val psKey: String, val label: String) {
    LINEAR("Lnr ", tr("Linear")), RADIAL("Rdl ", tr("Radial")), ANGLE("Angl", tr("Winkel")),
    REFLECTED("Rflc", tr("Reflektiert")), DIAMOND("Dmnd", tr("Raute"));

    companion object { fun fromPsKey(k: String) = entries.firstOrNull { it.psKey == k } ?: LINEAR }
}

/**
 * Verlaufsfüllung: Farben/Deckkraft und Interpolation wie [GradientMapAdj], dazu Art, Winkel (Grad, gegen den
 * Uhrzeigersinn), Skalierung (%), Versatz der Mitte (% der Breite/Höhe; positiv = rechts/unten).
 */
data class GradientFill(
    val gradient: GradientMapAdj = GradientMapAdj(),
    val shape: GradientShape = GradientShape.LINEAR,
    val angle: Double = 90.0,
    val scale: Double = 100.0,
    val offsetX: Double = 0.0,
    val offsetY: Double = 0.0,
    val alignWithLayer: Boolean = true,
)

/** Inhalt einer Füllebene. */
sealed class Fill {
    data class Solid(val color: Int) : Fill()
    data class Gradient(val g: GradientFill) : Fill()
}

/**
 * Füllebene (Photoshop: Volltonfarbe, Verlauf): füllt immer die ganze Arbeitsfläche, Maske begrenzt.
 * Verlaufsgeometrie gegen Photoshop 2026 vermessen (~/vm-tools/pg/fill): Länge = Sehne durch die Mitte des
 * Rechtecks in Verlaufsrichtung × Skalierung; Radial/Reflektiert/Raute: halbe Sehne als Radius; Winkel: im
 * Uhrzeigersinn ab der Verlaufsrichtung; Pixel (x, y) über ihren Index gegen die Mitte (B/2, H/2) gerechnet.
 * Ab ~400 px höchstens 1–3 Stufen; bei sehr kleinen Bildern weicht Photoshop um Bruchteile eines Pixels ab
 * (bis 9 Stufen bei 160 × 120, Ursache offen, vermutlich gerundete Endpunkte). Fehlt „Angl“ im Descriptor, gilt 0°.
 */
class FillLayer(name: String, fill: Fill, width: Int, height: Int) : RasterLayer(name) {
    var fill: Fill = fill
        set(v) { field = v; cache = null }
    var docWidth = width
        set(v) { field = v; cache = null }
    var docHeight = height
        set(v) { field = v; cache = null }

    @Volatile private var cache: TileGrid? = null
    fun invalidate() { cache = null }

    override val raster: TileGrid
        get() = cache ?: render().also { cache = it }

    /**
     * Füllung nach einer Dokumenttransformation [m] (alte → neue Pixelkoordinaten, neue Größe [nw] × [nh]):
     * Winkel und Versatz folgen wie in Photoshop (90° im UZS: −90°, Versatz (x, y) → (−y, x); horizontal
     * spiegeln: 180° − Winkel, −x), „Umkehren“ und Skalierung bleiben.
     */
    fun mappedFill(m: de.photographics.core.image.Affine, nw: Int, nh: Int): Fill {
        val f = fill as? Fill.Gradient ?: return fill
        val g = f.g
        val a = Math.toRadians(g.angle)
        val dx = m.a * kotlin.math.cos(a) + m.c * -kotlin.math.sin(a)
        val dy = m.b * kotlin.math.cos(a) + m.d * -kotlin.math.sin(a)
        var na = Math.toDegrees(atan2(-dy, dx))
        na = Math.round(na * 1e9) / 1e9
        val cx = docWidth / 2.0 + g.offsetX * docWidth / 100.0; val cy = docHeight / 2.0 + g.offsetY * docHeight / 100.0
        val ox = (m.mapX(cx, cy) - nw / 2.0) / nw * 100.0; val oy = (m.mapY(cx, cy) - nh / 2.0) / nh * 100.0
        return Fill.Gradient(g.copy(angle = na, offsetX = Math.round(ox * 1e9) / 1e9, offsetY = Math.round(oy * 1e9) / 1e9))
    }

    override fun deepCopy(): FillLayer = FillLayer(tr("{0} Kopie", name), fill, docWidth, docHeight).also { copyPropsTo(it) }

    private fun render(): TileGrid {
        val w = docWidth; val h = docHeight
        val f = fill
        if (f is Fill.Solid) return TileGrid(w, h, f.color or (0xFF shl 24))
        val g = (f as Fill.Gradient).g
        val out = TileGrid(w, h)
        val table = table(g.gradient)
        val a = Math.toRadians(g.angle)
        val ca = cos(a); val sa = sin(a)
        // Halbe Sehne durch die Mitte in Verlaufsrichtung
        val half = minOf(if (abs(ca) > 1e-12) w / 2.0 / abs(ca) else Double.MAX_VALUE, if (abs(sa) > 1e-12) h / 2.0 / abs(sa) else Double.MAX_VALUE)
        val r = half * g.scale / 100.0
        val cx = w / 2.0 + g.offsetX * w / 100.0; val cy = h / 2.0 + g.offsetY * h / 100.0
        val rev = g.gradient.reverse
        val band = maxOf(1, 262_144 / maxOf(1, w))
        var y0 = 0
        while (y0 < h) {
            val rect = IntRect(0, y0, w, minOf(h, y0 + band))
            val px = IntArray(rect.width * rect.height)
            var i = 0
            for (y in rect.top until rect.bottom) {
                val dy = y - cy
                for (x in 0 until w) {
                    val dx = x - cx
                    var t = when (g.shape) {
                        GradientShape.LINEAR -> 0.5 + (dx * ca - dy * sa) / (2 * r)
                        GradientShape.RADIAL -> hypot(dx, dy) / r
                        GradientShape.REFLECTED -> abs(dx * ca - dy * sa) / r
                        GradientShape.DIAMOND -> (abs(dx * ca - dy * sa) + abs(dx * sa + dy * ca)) / r
                        GradientShape.ANGLE -> {
                            val phi = Math.toDegrees(atan2(-dy, dx))
                            (((g.angle - phi) / 360.0) % 1.0 + 1.0) % 1.0
                        }
                    }
                    t = t.coerceIn(0.0, 1.0)
                    if (rev) t = 1 - t
                    px[i++] = table[(t * 4096).roundToInt()]
                }
            }
            out.writeRect(rect, px)
            y0 = rect.bottom
        }
        out.compact()
        return out
    }

    companion object {
        /** ARGB je Lage 0..4096 (ohne Umkehren). */
        fun table(gr: GradientMapAdj): IntArray {
            val g = gr.copy(reverse = false)
            return IntArray(4097) { k ->
                val t = k / 4096.0
                val a = (g.opacityAt(t) * 255).roundToInt().coerceIn(0, 255)
                (a shl 24) or g.colorAt(t)
            }
        }
    }
}
