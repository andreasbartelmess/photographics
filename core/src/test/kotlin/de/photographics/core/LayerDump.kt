package de.photographics.core

import de.photographics.core.doc.AdjustmentLayer
import de.photographics.core.doc.GroupLayer
import de.photographics.core.doc.Layer
import de.photographics.core.psd.PsdReader
import org.junit.Test
import java.io.File

/** PG_DUMP_PSD=datei.psd: Ebenenbaum mit Art, Modus, Deckkraft, Maske, Einstellung ausgeben (Diagnose). */
class LayerDump {
    @Test
    fun dump() {
        val f = System.getenv("PG_DUMP_PSD") ?: return
        val doc = PsdReader.read(java.io.RandomAccessFile(f, "r").use { it.channel.map(java.nio.channels.FileChannel.MapMode.READ_ONLY, 0, it.length()) })
        println("DUMP ${doc.width}x${doc.height} depth ${doc.bitDepth} gray ${doc.grayMode != null}")
        fun walk(l: Layer, d: Int) {
            val extra = (l as? AdjustmentLayer)?.adjustment?.toString()?.take(400) ?: (l as? de.photographics.core.doc.FillLayer)?.fill?.let { f -> if (f is de.photographics.core.doc.Fill.Gradient) f.g.copy(gradient = f.g.gradient.copy(stops = emptyList())).toString() else f.toString() } ?: ""
            println("DUMP " + "  ".repeat(d) + "${l::class.simpleName} '${l.name}' vis=${l.visible} ${l.blendMode} op=${l.opacity} fill=${l.fillOpacity} clip=${l.clipped} mask=${l.mask != null} blendIf=${l.blendRanges?.isDefault == false} $extra")
            l.vectorMask?.let { vm -> println("DUMP " + "  ".repeat(d + 1) + "vmask inv=${vm.invert} on=${vm.enabled} linked=${vm.linked} full=${vm.startFull} ops=${vm.path.subpaths.map { it.op }} " + vm.path.subpaths.joinToString(" | ") { sp -> sp.anchors.joinToString(" ") { "(%.2f,%.2f)".format(it.x, it.y) } }) }
            System.getenv("PG_DUMP_BLOCK")?.let { key ->
                l.preservedBlocks.firstOrNull { it.key == key }?.let { b ->
                    fun show(v: Any?, ind: String) {
                        when (v) {
                            is de.photographics.core.psd.PsdDescriptor -> { println("DUMP $ind<${v.classId}>"); for ((k, x) in v.items) { println("DUMP $ind  $k:"); show(x, "$ind    ") } }
                            is List<*> -> v.forEachIndexed { i, x -> println("DUMP $ind[$i]"); show(x, "$ind  ") }
                            else -> println("DUMP $ind$v")
                        }
                    }
                    val raw = if (b.data.size > 8 && String(b.data, 0, 4, Charsets.ISO_8859_1) == "soLD") b.data.copyOfRange(8, b.data.size) else b.data
                    show(de.photographics.core.psd.PsdDescriptor.readVersioned(raw), "      ")
                }
            }
            if (l is GroupLayer) for (c in l.children.reversed()) walk(c, d + 1)
        }
        for (c in doc.root.children.reversed()) walk(c, 0)
        // PG_DUMP_RESAVE=ziel.psd: unverändert mit photographics speichern (Gegenprobe in Photoshop)
        System.getenv("PG_DUMP_RESAVE")?.let { File(it).writeBytes(de.photographics.core.psd.PsdWriter.write(doc)) }
    }
}
