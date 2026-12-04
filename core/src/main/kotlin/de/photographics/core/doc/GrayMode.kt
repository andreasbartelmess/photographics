package de.photographics.core.doc

import de.photographics.core.color.IccProfile
import de.photographics.core.color.IccProfiles
import de.photographics.core.color.RenderingIntent
import de.photographics.core.tr

/**
 * Graustufen-Dokument (Photoshop: Bild › Modus › Graustufen). Die Pixel bleiben intern RGB mit R = G = B –
 * der Grauwert steht unverändert in allen drei Kanälen –, angezeigt über [rgbEquivalent]: ein RGB-Profil mit der
 * Tonwertkurve des Graustufenprofils, Weiß D50. Ein neutrales RGB-Pixel ergibt darin dasselbe Grau wie der
 * Grauwert im Graustufenprofil. Beim Speichern als PSD wird wieder ein Kanal geschrieben; farbige Pixel
 * (z. B. nachträglich gemalt) werden farbmetrisch über die Helligkeit Y umgerechnet.
 *
 * [profile] = eingebettetes Graustufenprofil der Quelldatei (null = Datei ohne Profil; angezeigt wie bisher
 * mit der sRGB-Kurve, gespeichert wieder ohne Profil).
 */
class GrayMode(val profile: IccProfile?) {
    init { require(profile == null || profile.isGray) { "kein Graustufenprofil" } }

    /** Grauwert (0..1) → Helligkeit Y (0..1, relativ zum Weiß des Profils). */
    private val trc: (Double) -> Double = if (profile == null) ::srgbToLinear else {
        val fn = profile.toPcs(RenderingIntent.RELATIVE)
        val inp = DoubleArray(1); val out = DoubleArray(3)
        val white = run { inp[0] = 1.0; fn.apply(inp, out); out[1].takeIf { it > 0 } ?: 1.0 }
        val f: (Double) -> Double = { v -> synchronized(inp) { inp[0] = v; fn.apply(inp, out); out[1] / white } }
        f
    }

    /** Anzeige-/Arbeitsprofil des Dokuments (siehe Klassenbeschreibung). */
    val rgbEquivalent: IccProfile by lazy {
        val name = profile?.description ?: tr("Graustufen (sRGB-Kurve)")
        IccProfile(IccProfiles.rgbProfile(tr("{0} (als RGB)", name), SRGB_PRIMARIES, D50_XY, IccProfiles.Tone.Function(trc)))
    }

    /** Helligkeitsanteile von R, G, B im gleichwertigen RGB-Profil (Zeile Y der Matrix, Summe 1). */
    private val weights: DoubleArray by lazy {
        val m = IccProfiles.rgbToXyzD50(SRGB_PRIMARIES, D50_XY)
        doubleArrayOf(m[3], m[4], m[5]).let { w -> val s = w.sum(); DoubleArray(3) { w[it] / s } }
    }

    /** 16-Bit-Grauwert → linear (Tabelle). */
    private val lin: FloatArray by lazy { FloatArray(65536) { trc(it / 65535.0).toFloat() } }

    /** Y (0..65535 quantisiert) → 16-Bit-Grauwert, monoton aus [lin] gewonnen. */
    private val inv: CharArray by lazy {
        val t = CharArray(65536)
        var g = 0
        for (q in 0..65535) {
            val y = q / 65535f
            while (g < 65535 && (lin[g] + lin[g + 1]) / 2 < y) g++
            t[q] = g.toChar()
        }
        t
    }

    /** Grauwert eines 16-Bit-RGB-Pixels (neutrale Pixel unverändert). */
    fun gray16(r: Int, g: Int, b: Int): Int {
        if (r == g && g == b) return r
        val y = weights[0] * lin[r] + weights[1] * lin[g] + weights[2] * lin[b]
        return inv[(y * 65535 + 0.5).toInt().coerceIn(0, 65535)].code
    }

    /** Grauwert eines 8-Bit-ARGB-Pixels (0..255). */
    fun gray8(argb: Int): Int {
        val r = (argb ushr 16) and 0xFF; val g = (argb ushr 8) and 0xFF; val b = argb and 0xFF
        if (r == g && g == b) return r
        return (gray16(r * 257, g * 257, b * 257) + 128) / 257
    }

    /** Pixel in Grau umrechnen (Deckkraft bleibt), z. B. beim Umwandeln eines RGB-Dokuments. */
    fun toGrayArgb(argb: Int): Int { val v = gray8(argb); return (argb and 0xFF000000.toInt()) or (v * 0x010101) }

    companion object {
        val SRGB_PRIMARIES = doubleArrayOf(0.64, 0.33, 0.30, 0.60, 0.15, 0.06)
        val D50_XY = doubleArrayOf(0.3457, 0.3585)
        private fun srgbToLinear(v: Double) = if (v <= 0.04045) v / 12.92 else Math.pow((v + 0.055) / 1.055, 2.4)
    }
}
