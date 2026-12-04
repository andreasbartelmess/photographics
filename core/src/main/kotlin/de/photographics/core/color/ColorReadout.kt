package de.photographics.core.color

import de.photographics.core.tr
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Anzeigearten des Info-Bedienfelds wie in Photoshop (Info-Bedienfeldoptionen): Werte einer Farbe
 * aus dem Dokument (8 Bit, 0xRRGGBB in Dokument-RGB).
 * - RGB: die Dokumentwerte selbst.
 * - HSB: aus den Dokumentwerten (Farbton in Grad, Sättigung/Helligkeit in %).
 * - Lab: über das Dokumentprofil in den Profilverbindungsraum (D50, relativ farbmetrisch), ganzzahlig.
 * - Web: Hexadezimal.
 */
enum class ReadoutMode(val label: String) {
    RGB(tr("RGB-Farbe")), HSB(tr("HSB-Farbe")), LAB(tr("Lab-Farbe")), WEB(tr("Web-Farbe"));

    /** Kanalnamen und Werte; [rgb2] ≠ null: Nachher-Wert (Photoshop zeigt „vorher/nachher“). */
    fun format(rgb: Int, profile: IccProfile?, rgb2: Int? = null): List<Pair<String, String>> {
        val a = values(rgb, profile); val b = rgb2?.let { values(it, profile) }
        return names().mapIndexed { i, n -> n to (if (b == null || b[i] == a[i]) a[i] else "${a[i]}/${b[i]}") }
    }

    fun names(): List<String> = when (this) {
        RGB -> listOf("R", "G", "B"); HSB -> listOf("H", "S", "B"); LAB -> listOf("L", "a", "b"); WEB -> listOf("#")
    }

    private fun values(rgb: Int, profile: IccProfile?): List<String> {
        val r = (rgb shr 16) and 0xFF; val g = (rgb shr 8) and 0xFF; val bl = rgb and 0xFF
        return when (this) {
            RGB -> listOf("$r", "$g", "$bl")
            HSB -> hsb(r, g, bl).let { listOf("${it[0]}°", "${it[1]} %", "${it[2]} %") }
            LAB -> lab(rgb, profile).map { "${it.roundToInt()}" }
            WEB -> listOf("%02X%02X%02X".format(r, g, bl))
        }
    }

    companion object {
        /** Photoshops HSB: Farbton, Sättigung und Helligkeit ganzzahlig gerundet. */
        fun hsb(r: Int, g: Int, b: Int): IntArray {
            val mx = max(r, max(g, b)); val mn = min(r, min(g, b)); val d = mx - mn
            val h = when {
                d == 0 -> 0.0
                mx == r -> 60.0 * (((g - b).toDouble() / d) % 6.0)
                mx == g -> 60.0 * ((b - r).toDouble() / d + 2.0)
                else -> 60.0 * ((r - g).toDouble() / d + 4.0)
            }.let { if (it < 0) it + 360.0 else it }
            val s = if (mx == 0) 0.0 else d.toDouble() / mx
            return intArrayOf(h.roundToInt() % 360, (s * 100).roundToInt(), (mx / 2.55).roundToInt())
        }

        private val pcsCache = HashMap<IccProfile, ColorFn>()

        /** Lab (D50) einer Dokumentfarbe; ohne Profil sRGB. */
        fun lab(rgb: Int, profile: IccProfile?): DoubleArray {
            val p = profile ?: IccProfiles.sRGB
            val fn = synchronized(pcsCache) { pcsCache.getOrPut(p) { p.toPcs(RenderingIntent.RELATIVE) } }
            val xyz = DoubleArray(3)
            synchronized(fn) { fn.apply(doubleArrayOf(((rgb shr 16) and 0xFF) / 255.0, ((rgb shr 8) and 0xFF) / 255.0, (rgb and 0xFF) / 255.0), xyz) }
            val lab = DoubleArray(3)
            Pcs.xyzToLab(xyz[0], xyz[1], xyz[2], lab)
            return lab
        }
    }
}
