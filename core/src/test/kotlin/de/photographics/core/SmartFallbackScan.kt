package de.photographics.core

import de.photographics.core.doc.SmartLayer
import de.photographics.core.psd.PsdDescriptor
import de.photographics.core.psd.PsdLinked
import de.photographics.core.psd.PsdPsSmartFilters
import de.photographics.core.psd.PsdReader
import org.junit.Test
import java.io.File

/** PG_SMART_SCAN=liste.txt: je Photoshop-Smartobjekt, das gerastert bleibt, der Grund (Diagnose für B2). */
class SmartFallbackScan {
    @Test
    fun scan() {
        val list = System.getenv("PG_SMART_SCAN") ?: return
        PsdReader.imageDecoder = { data ->
            javax.imageio.ImageIO.read(java.io.ByteArrayInputStream(data))?.let { bi ->
                val px = IntArray(bi.width * bi.height); bi.getRGB(0, 0, bi.width, bi.height, px, 0, bi.width)
                de.photographics.core.image.TileGrid.fromPixels(bi.width, bi.height, px)
            }
        }
        for (path in File(list).readLines().filter { it.isNotBlank() }) {
            try {
                val bytes = java.io.RandomAccessFile(path, "r").use { it.channel.map(java.nio.channels.FileChannel.MapMode.READ_ONLY, 0, it.length()) }
                val doc = PsdReader.read(bytes.duplicate())
                val linked = doc.preservedGlobalBlocks.filter { it.key in PsdLinked.GLOBAL_KEYS }
                    .flatMap { runCatching { PsdLinked.readEntries(it.data) }.getOrDefault(emptyList()) }.associateBy { it.uuid }
                val smart = doc.allLayers().count { it is SmartLayer }
                for (l in doc.allLayers()) {
                    if (l is SmartLayer) { println("SMART ${File(path).name} | ${l.name} | Smartobjekt, Filter ${l.smartFilters.filters.map { it.filterId }}, warp=${l.warp != null}"); continue }
                    val sold = l.preservedBlocks.firstOrNull { it.key == "SoLd" } ?: l.preservedBlocks.firstOrNull { it.key == "SoLE" || it.key == "PlLd" } ?: continue
                    val p = PsdLinked.readPlaced(sold.data)
                    val why = mutableListOf<String>()
                    if (p == null) why += "SoLd unlesbar (${sold.key})"
                    else {
                        if (p.warped) {
                            val d = de.photographics.core.psd.BinaryReader(sold.data).let { r -> r.ascii(4); r.i32(); r.i32(); PsdDescriptor.read(r) }
                            val w = d.descriptor("warp")
                            val na = (d["nonAffineTransform"] as? List<*>)?.map { (it as Number).toDouble() }
                            val tr = (d["Trnf"] as? List<*>)?.map { (it as Number).toDouble() }
                            val env = w?.descriptor("customEnvelopeWarp")
                            val mp = env?.get("meshPoints") as? PsdDescriptor.ObjectArray
                            val hx = (mp?.items?.get("Hrzn") as? PsdDescriptor.UnitFloats)?.values
                            val vy = (mp?.items?.get("Vrtc") as? PsdDescriptor.UnitFloats)?.values
                            val bd = w?.descriptor("bounds")
                            val bl = bd?.double("Left") ?: 0.0; val bt = bd?.double("Top ") ?: 0.0; val br = bd?.double("Rght") ?: 1.0; val bb = bd?.double("Btom") ?: 1.0
                            // Abweichung vom unverformten Gitter (gleichmäßig 0, 1/3, 2/3, 1) in Pixeln der Quelle
                            var dev = 0.0
                            if (hx != null && vy != null) for (k in hx.indices) {
                                val i = k % 4; val j = k / 4
                                dev = maxOf(dev, kotlin.math.abs(hx[k] - (bl + (br - bl) * i / 3)), kotlin.math.abs(vy[k] - (bt + (bb - bt) * j / 3)))
                            }
                            val mesh = "n=${hx?.size} bounds=[${bl.toInt()},${bt.toInt()},${br.toInt()},${bb.toInt()}] maxAbw=${"%.2f".format(dev)}"
                            why += "verkrümmt style=${(w?.get("warpStyle") as? PsdDescriptor.EnumValue)?.value} value=${w?.get("warpValue")} env=[$mesh] uOrder=${w?.get("uOrder")} vOrder=${w?.get("vOrder")} " +
                                "trnf=${tr?.map { Math.round(it) }} nonAff=${na?.map { Math.round(it) }} keys=${w?.items?.keys}"
                        }
                        val e = linked[p.uuid]
                        if (e == null) why += "Datei fehlt" else {
                            if (e.kind != "liFD") why += "Eintrag ${e.kind} '${e.name}'"
                            else if (e.data != null && !(e.data!!.size >= 4 && String(e.data!!, 0, 4, Charsets.ISO_8859_1) == "8BPS")) why += "Bild ${e.fileType.trim()} '${e.name}'"
                        }
                        p.filterFX?.let { fx ->
                            if (PsdPsSmartFilters.read(fx) == null) {
                                val names = (fx["filterFXList"] as? List<*>)?.mapNotNull { (it as? PsdDescriptor)?.let { d -> (d["filterID"] ?: d.string("Nm  ")).toString() + "/" + (d["Fltr"] as? PsdDescriptor)?.classId } }
                                why += "Filter $names"
                            }
                        }
                    }
                    println("SMART ${File(path).name} | ${l.name} | ${why.joinToString("; ").ifEmpty { "?" }}")
                }
                println("SMART ${File(path).name}: $smart nachgebildet")
            } catch (e: Throwable) { println("SMART FEHLER ${File(path).name}: ${e.message}") }
            System.gc()
        }
    }
}
