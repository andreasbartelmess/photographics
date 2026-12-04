package de.photographics.core

import de.photographics.core.psd.BinaryReader
import de.photographics.core.psd.PsdDescriptor
import org.junit.Assume.assumeTrue
import org.junit.Test

/** PG_DUMP_TYSH=1: Aufbau der TySh-Blöcke einer Photoshop-Datei ausgeben (Entwicklung). */
class TyShDump {
    @Test fun dump() {
        assumeTrue(System.getenv("PG_DUMP_TYSH") != null)
        val d = System.getenv("PG_DUMP_FILE")?.let { java.io.File(it).readBytes() } ?: javaClass.getResourceAsStream("/psd/text/text72.psd")!!.readBytes()
        var i = 0
        val key = "8BIMTySh".toByteArray()
        while (true) {
            i = indexOf(d, key, i); if (i < 0) break
            val len = ((d[i + 8].toInt() and 255) shl 24) or ((d[i + 9].toInt() and 255) shl 16) or ((d[i + 10].toInt() and 255) shl 8) or (d[i + 11].toInt() and 255)
            val blk = d.copyOfRange(i + 12, i + 12 + len)
            val r = BinaryReader(blk)
            r.u16(); repeat(6) { r.f64() }; r.u16(); r.i32()
            val desc = PsdDescriptor.read(r)
            fun rect(k: String) = (desc[k] as? PsdDescriptor)?.let { d -> listOf("Left", "Top ", "Rght", "Btom").map { (d[it] as? PsdDescriptor.UnitFloat)?.value?.let { v -> "%.2f".format(v) } } }
            println("TySh ${desc.string("Txt ")?.take(12)} bounds=${rect("bounds")} boundingBox=${rect("boundingBox")}")
            val wv = r.u16(); val wd = r.i32()
            val warp = PsdDescriptor.read(r)
            println("  warp v=$wv/$wd class=${warp.classId} items=${warp.items}")
            println("  rest=${blk.size - r.pos} bytes: " + blk.copyOfRange(r.pos, blk.size).joinToString("") { "%02x".format(it) })
            if (desc.string("Txt ")?.startsWith("Ein Absatz") == true) {
                val ed = String((desc["EngineData"] as PsdDescriptor.RawData).bytes, Charsets.ISO_8859_1)
                println(ed.substring(ed.indexOf("/Rendered"), ed.indexOf("/ResourceDict")))
            }
            i += 8
        }
    }
    private fun indexOf(a: ByteArray, b: ByteArray, from: Int): Int {
        outer@ for (i in from..a.size - b.size) { for (j in b.indices) if (a[i + j] != b[j]) continue@outer; return i }
        return -1
    }
}
