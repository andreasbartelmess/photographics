package de.photographics.core.psd

import de.photographics.core.adjust.GradientColorStop
import de.photographics.core.adjust.GradientMapAdj
import de.photographics.core.adjust.GradientMethod
import de.photographics.core.adjust.GradientOpacityStop
import de.photographics.core.doc.GradientFill
import de.photographics.core.doc.GradientShape
import kotlin.math.roundToInt

/** Verlaufsfüllung (Block „GdFl“, Descriptor) lesen und schreiben. */
object PsdFill {
    fun readGradient(data: ByteArray): GradientFill? {
        val d = PsdDescriptor.readVersioned(data) ?: return null
        val gr = d.descriptor("Grad") ?: return null
        val stops = (gr["Clrs"] as? List<*>)?.mapNotNull { (it as? PsdDescriptor) }?.map { s ->
            val c = s.descriptor("Clr ")
            GradientColorStop(s.int("Lctn") ?: 0, s.int("Mdpn") ?: 50, c?.let { PsdEffects.color(it) and 0xFFFFFF } ?: 0)
        } ?: return null
        val opac = (gr["Trns"] as? List<*>)?.mapNotNull { (it as? PsdDescriptor) }?.map { s ->
            GradientOpacityStop(s.int("Lctn") ?: 0, s.int("Mdpn") ?: 50, (s.double("Opct") ?: 100.0).roundToInt())
        } ?: listOf(GradientOpacityStop(0, 50, 100), GradientOpacityStop(4096, 50, 100))
        val method = (d["gradientsInterpolationMethod"] as? PsdDescriptor.EnumValue)?.let { e ->
            when (e.value) { "Perc", "perceptual" -> GradientMethod.PERCEPTUAL; "Lnr ", "linear" -> GradientMethod.LINEAR; "Smoo", "smooth" -> GradientMethod.SMOOTH
                "GIMs", "stripes" -> GradientMethod.STRIPES; else -> GradientMethod.CLASSIC }
        } ?: GradientMethod.CLASSIC
        val adj = GradientMapAdj(stops, opac, method, (gr.double("Intr") ?: 4096.0).roundToInt().coerceIn(0, 4096),
            reverse = d.bool("Rvrs") ?: false, dither = d.bool("Dthr") ?: false, name = gr.string("Nm  ") ?: "")
        val off = d.descriptor("Ofst")
        return GradientFill(adj, GradientShape.fromPsKey((d["Type"] as? PsdDescriptor.EnumValue)?.value ?: "Lnr "),
            d.double("Angl") ?: 0.0, d.double("Scl ") ?: 100.0, off?.double("Hrzn") ?: 0.0, off?.double("Vrtc") ?: 0.0,
            d.bool("Algn") ?: true)
    }

    fun writeGradient(f: GradientFill): ByteArray {
        val g = f.gradient
        val d = PsdDescriptor()
        d["gradientsInterpolationMethod"] = PsdDescriptor.EnumValue("gradientInterpolationMethodType", g.method.psKey)
        d["Angl"] = PsdDescriptor.UnitFloat("#Ang", f.angle)
        d["Type"] = PsdDescriptor.EnumValue("GrdT", f.shape.psKey)
        if (g.reverse) d["Rvrs"] = true
        if (g.dither) d["Dthr"] = true
        if (!f.alignWithLayer) d["Algn"] = false
        d["Scl "] = PsdDescriptor.UnitFloat("#Prc", f.scale)
        d["Ofst"] = PsdDescriptor("Pnt ").apply {
            this["Hrzn"] = PsdDescriptor.UnitFloat("#Prc", f.offsetX); this["Vrtc"] = PsdDescriptor.UnitFloat("#Prc", f.offsetY)
        }
        d["Grad"] = PsdDescriptor("Grdn").apply {
            this["Nm  "] = g.name
            this["GrdF"] = PsdDescriptor.EnumValue("GrdF", "CstS")
            this["Intr"] = g.smoothness.toDouble()
            this["Clrs"] = g.stops.sortedBy { it.location }.map { s ->
                PsdDescriptor("Clrt").apply {
                    this["Clr "] = PsdDescriptor("RGBC").apply {
                        this["Rd  "] = ((s.color shr 16) and 0xFF).toDouble(); this["Grn "] = ((s.color shr 8) and 0xFF).toDouble(); this["Bl  "] = (s.color and 0xFF).toDouble()
                    }
                    this["Type"] = PsdDescriptor.EnumValue("Clry", "UsrS")
                    this["Lctn"] = s.location; this["Mdpn"] = s.midpoint
                }
            }
            this["Trns"] = g.opacityStops.sortedBy { it.location }.map { s ->
                PsdDescriptor("TrnS").apply { this["Opct"] = PsdDescriptor.UnitFloat("#Prc", s.opacity.toDouble()); this["Lctn"] = s.location; this["Mdpn"] = s.midpoint }
            }
        }
        return PsdDescriptor.writeVersioned(d)
    }
}
