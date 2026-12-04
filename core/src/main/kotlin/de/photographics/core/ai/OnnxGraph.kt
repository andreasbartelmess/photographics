package de.photographics.core.ai

import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Schlanker Leser für ONNX-Modelle (Protobuf), ohne Abhängigkeiten: Knoten, Attribute und
 * Float-Gewichte, auch aus externen Datendateien (`location`/`offset`/`length`). Reicht für die
 * Faltungsnetze, die [de.photographics.core.gpu.GpuNet] auf der Grafikkarte rechnet.
 */
class OnnxGraph(
    val nodes: List<Node>,
    val initializers: Map<String, Tensor>,
    val inputs: List<String>,
    val outputs: List<String>,
) {
    class Tensor(val name: String, val dims: IntArray, val data: FloatArray?) {
        val size get() = dims.fold(1) { a, b -> a * b }
    }

    class Attr(val f: Float? = null, val i: Long? = null, val s: String? = null, val ints: LongArray = LongArray(0), val floats: FloatArray = FloatArray(0), val t: Tensor? = null)

    class Node(val op: String, val inputs: List<String>, val outputs: List<String>, val attrs: Map<String, Attr>) {
        fun int(name: String, def: Long) = attrs[name]?.i ?: def
        fun float(name: String, def: Float) = attrs[name]?.f ?: def
        fun string(name: String, def: String) = attrs[name]?.s ?: def
        fun ints(name: String) = attrs[name]?.ints ?: LongArray(0)
        override fun toString() = "$op(${inputs.joinToString()}) → ${outputs.joinToString()}"
    }

    companion object {
        fun load(file: File): OnnxGraph {
            val bytes = file.readBytes()
            val ext = HashMap<String, RandomAccessFile>()
            try {
                return parse(bytes) { location, offset, length ->
                    val raf = ext.getOrPut(location) {
                        val f = File(file.parentFile, location)
                        if (!f.isFile || f.canonicalFile.parentFile != file.canonicalFile.parentFile) throw IOException("Externe Daten fehlen: $location")
                        RandomAccessFile(f, "r")
                    }
                    val n = if (length >= 0) length else raf.length() - offset
                    ByteArray(n.toInt()).also { raf.seek(offset); raf.readFully(it) }
                }
            } finally { ext.values.forEach { runCatching { it.close() } } }
        }

        /** [external]: (Datei, Versatz, Länge oder −1) → Bytes. */
        fun parse(bytes: ByteArray, external: (String, Long, Long) -> ByteArray): OnnxGraph {
            var graph: Pb? = null
            Pb(bytes).forEach { f, w, p -> if (f == 7 && w == 2) graph = p.sub() else p.skip(w) }
            val g = graph ?: throw IOException("ONNX: kein Graph")
            val nodes = ArrayList<Node>(); val inits = LinkedHashMap<String, Tensor>()
            val ins = ArrayList<String>(); val outs = ArrayList<String>()
            g.forEach { f, w, p ->
                when {
                    f == 1 && w == 2 -> nodes += node(p.sub(), external)
                    f == 5 && w == 2 -> tensor(p.sub(), external).let { inits[it.name] = it }
                    f == 11 && w == 2 -> ins += valueName(p.sub())
                    f == 12 && w == 2 -> outs += valueName(p.sub())
                    else -> p.skip(w)
                }
            }
            // Konstanten-Knoten wie Gewichte behandeln
            val rest = ArrayList<Node>()
            for (n in nodes) {
                val t = n.attrs["value"]?.t
                if (n.op == "Constant" && t != null && n.outputs.size == 1) inits[n.outputs[0]] = Tensor(n.outputs[0], t.dims, t.data) else rest += n
            }
            return OnnxGraph(rest, inits, ins.filter { it !in inits }, outs)
        }

        private fun valueName(p: Pb): String {
            var name = ""
            p.forEach { f, w, q -> if (f == 1 && w == 2) name = q.string() else q.skip(w) }
            return name
        }

        private fun node(p: Pb, external: (String, Long, Long) -> ByteArray): Node {
            val ins = ArrayList<String>(); val outs = ArrayList<String>(); var op = ""
            val attrs = HashMap<String, Attr>()
            p.forEach { f, w, q ->
                when {
                    f == 1 && w == 2 -> ins += q.string()
                    f == 2 && w == 2 -> outs += q.string()
                    f == 4 && w == 2 -> op = q.string()
                    f == 5 && w == 2 -> attr(q.sub(), external).let { attrs[it.first] = it.second }
                    else -> q.skip(w)
                }
            }
            return Node(op, ins, outs, attrs)
        }

        private fun attr(p: Pb, external: (String, Long, Long) -> ByteArray): Pair<String, Attr> {
            var name = ""; var fl: Float? = null; var i: Long? = null; var s: String? = null; var t: Tensor? = null
            val ints = ArrayList<Long>(); val floats = ArrayList<Float>()
            p.forEach { f, w, q ->
                when {
                    f == 1 && w == 2 -> name = q.string()
                    f == 2 && w == 5 -> fl = q.fixed32()
                    f == 3 && w == 0 -> i = q.varint()
                    f == 4 && w == 2 -> s = q.string()
                    f == 5 && w == 2 -> t = tensor(q.sub(), external)
                    f == 7 && w == 5 -> floats += q.fixed32()
                    f == 7 && w == 2 -> q.sub().let { while (it.more()) floats += it.fixed32() }
                    f == 8 && w == 0 -> ints += q.varint()
                    f == 8 && w == 2 -> q.sub().let { while (it.more()) ints += it.varint() }
                    else -> q.skip(w)
                }
            }
            return name to Attr(fl, i, s, ints.toLongArray(), floats.toFloatArray(), t)
        }

        private const val FLOAT = 1
        private const val DOUBLE = 11
        private const val INT64 = 7
        private const val INT32 = 6
        private const val FLOAT16 = 10

        private fun tensor(p: Pb, external: (String, Long, Long) -> ByteArray): Tensor {
            val dims = ArrayList<Int>(); var type = 0; var name = ""; var raw: ByteArray? = null
            val floats = ArrayList<Float>(); val int64 = ArrayList<Long>()
            var location: String? = null; var offset = 0L; var length = -1L
            p.forEach { f, w, q ->
                when {
                    f == 1 && w == 0 -> dims += q.varint().toInt()
                    f == 1 && w == 2 -> q.sub().let { while (it.more()) dims += it.varint().toInt() }
                    f == 2 && w == 0 -> type = q.varint().toInt()
                    f == 4 && w == 5 -> floats += q.fixed32()
                    f == 4 && w == 2 -> q.sub().let { while (it.more()) floats += it.fixed32() }
                    f == 7 && w == 0 -> int64 += q.varint()
                    f == 7 && w == 2 -> q.sub().let { while (it.more()) int64 += it.varint() }
                    f == 8 && w == 2 -> name = q.string()
                    f == 9 && w == 2 -> raw = q.bytes()
                    f == 13 && w == 2 -> {
                        var k = ""; var v = ""
                        q.sub().forEach { ff, ww, qq -> if (ff == 1 && ww == 2) k = qq.string() else if (ff == 2 && ww == 2) v = qq.string() else qq.skip(ww) }
                        when (k) { "location" -> location = v; "offset" -> offset = v.toLong(); "length" -> length = v.toLong() }
                    }
                    else -> q.skip(w)
                }
            }
            val n = dims.fold(1) { a, b -> a * b }
            val bytes = raw ?: location?.let { external(it, offset, length) }
            val data: FloatArray? = when {
                bytes != null -> {
                    val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
                    when (type) {
                        FLOAT -> FloatArray(bytes.size / 4) { bb.getFloat(it * 4) }
                        DOUBLE -> FloatArray(bytes.size / 8) { bb.getDouble(it * 8).toFloat() }
                        INT64 -> FloatArray(bytes.size / 8) { bb.getLong(it * 8).toFloat() }
                        INT32 -> FloatArray(bytes.size / 4) { bb.getInt(it * 4).toFloat() }
                        FLOAT16 -> FloatArray(bytes.size / 2) { halfToFloat(bb.getShort(it * 2).toInt() and 0xFFFF) }
                        else -> null
                    }
                }
                type == FLOAT -> floats.toFloatArray()
                type == INT64 -> FloatArray(int64.size) { int64[it].toFloat() }
                else -> null
            }
            if (data != null && data.size != n && !(dims.isEmpty() && data.size == 1)) throw IOException("ONNX: $name hat ${data.size} statt $n Werte")
            return Tensor(name, dims.toIntArray(), data)
        }

        private fun halfToFloat(h: Int): Float {
            val s = (h shr 15) and 1; val e = (h shr 10) and 0x1F; val m = h and 0x3FF
            val v = when (e) {
                0 -> m / 1024f * 2f.pow(-14)
                31 -> if (m == 0) Float.POSITIVE_INFINITY else Float.NaN
                else -> (1f + m / 1024f) * 2f.pow(e - 15)
            }
            return if (s == 1) -v else v
        }

        private fun Float.pow(e: Int) = Math.pow(this.toDouble(), e.toDouble()).toFloat()
    }

    /** Protobuf-Leser über einen Ausschnitt von [b]. */
    private class Pb(val b: ByteArray, var pos: Int = 0, val end: Int = b.size) {
        fun more() = pos < end
        fun varint(): Long {
            var r = 0L; var s = 0
            while (true) {
                if (pos >= end) throw IOException("ONNX: abgeschnitten")
                val c = b[pos++].toInt() and 0xFF
                r = r or ((c and 0x7F).toLong() shl s); s += 7
                if (c < 0x80) return r
            }
        }
        fun fixed32(): Float {
            val v = (b[pos].toInt() and 0xFF) or ((b[pos + 1].toInt() and 0xFF) shl 8) or ((b[pos + 2].toInt() and 0xFF) shl 16) or ((b[pos + 3].toInt() and 0xFF) shl 24)
            pos += 4
            return java.lang.Float.intBitsToFloat(v)
        }
        fun sub(): Pb { val n = varint().toInt(); val p = Pb(b, pos, pos + n); pos += n; return p }
        fun bytes(): ByteArray { val n = varint().toInt(); return b.copyOfRange(pos, pos + n).also { pos += n } }
        fun string() = String(bytes(), Charsets.UTF_8)
        fun skip(w: Int) {
            when (w) {
                0 -> varint()
                1 -> pos += 8
                2 -> { val n = varint().toInt(); pos += n }
                5 -> pos += 4
                else -> throw IOException("ONNX: Drahttyp $w")
            }
        }
        /** Felder bis zum Ende: (Feldnummer, Drahttyp, dieser Leser an der Stelle des Werts). */
        inline fun forEach(fn: (Int, Int, Pb) -> Unit) {
            while (pos < end) {
                val k = varint()
                fn((k ushr 3).toInt(), (k and 7).toInt(), this)
            }
        }
    }
}
