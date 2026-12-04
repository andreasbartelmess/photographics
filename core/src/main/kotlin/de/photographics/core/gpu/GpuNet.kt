package de.photographics.core.gpu

import de.photographics.core.ai.OnnxGraph
import de.photographics.core.gpu.Gles.C
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.ceil
import kotlin.math.sqrt

/**
 * Rechnet ein Faltungsnetz aus einem [OnnxGraph] mit OpenGL ES 3.0 (Fragment-Shader), auf Android
 * und Linux gleich. Gedacht für Hochskalierer wie Real-ESRGAN: Conv (1×1, 3×3), PRelu, LeakyRelu,
 * Add, Mul mit Skalar, Concat, Clip, Resize (nearest) und DepthToSpace.
 *
 * Ein Tensor (C Kanäle, H×W) liegt in einer 2D-Array-Textur: je 4 Kanäle eine Scheibe der Größe
 * W×H; Scheibe s auf Ebene s mod L (L ≤ 4) im Feld s div L, die Felder in einem Raster gx×gy. So
 * schreibt ein Zeichenaufruf bis zu vier Scheiben (16 Kanäle) auf einmal (mehrere Renderziele) und
 * liest jede Eingabe nur einmal. Die Gewichte kommen aus Uniform-Buffern.
 *
 * Verschmolzen wird beim Planen: Aktivierung und folgende Addition gehen in die Faltung, Concat
 * wird nicht kopiert (die Faltung liest die Teile direkt), Mul+Add wird ein Schritt.
 *
 * Alle Aufrufe auf dem Thread, dem der GL-Kontext gehört. [half]: Zwischenergebnisse als 16-Bit-Float
 * (braucht `EXT_color_buffer_half_float`), sonst 32 Bit (`EXT_color_buffer_float`); null = 32 Bit, wenn
 * möglich (x4plus weicht in 16 Bit um bis zu 10/255 ab, in 32 Bit um höchstens 1).
 */
class GpuNet(private val gl: Gles, private val graph: OnnxGraph, half: Boolean? = null) : AutoCloseable {
    private val fmt: Int
    private val fmtType: Int
    private val maxTex = gl.getInteger(C.MAX_TEXTURE_SIZE)
    private val maxUbo = gl.getInteger(C.MAX_UNIFORM_BLOCK_SIZE)
    private val uboAlign = gl.getInteger(C.UNIFORM_BUFFER_OFFSET_ALIGNMENT).coerceAtLeast(16)
    private val maxOut = minOf(gl.getInteger(C.MAX_DRAW_BUFFERS), gl.getInteger(C.MAX_COLOR_ATTACHMENTS), 4).coerceAtLeast(1)
    private val vao = gl.genVertexArray()
    val renderer: String = gl.getString(C.RENDERER).orEmpty()

    init {
        val ext = gl.getString(C.EXTENSIONS).orEmpty()
        val full = "GL_EXT_color_buffer_float" in ext
        val halfOk = full || "GL_EXT_color_buffer_half_float" in ext
        val useHalf = when (half) { null -> !full && halfOk; true -> halfOk.also { if (!it) throw IOException("Keine 16-Bit-Renderziele") }; false -> !full && halfOk }
        if (!useHalf && !full) throw IOException("Grafikkarte kann nicht in Float-Texturen rendern")
        fmt = if (useHalf) C.RGBA16F else C.RGBA32F
        fmtType = if (useHalf) C.HALF_FLOAT else C.FLOAT
    }

    val halfFloat get() = fmt == C.RGBA16F

    /** Grenzen der Grafikkarte (für Meldungen). */
    val limits get() = "UBO ${maxUbo / 1024} KB, Ausrichtung $uboAlign, Renderziele $maxOut, Textur $maxTex"

    // ---------------------------------------------------------------- Planung

    /** Ein Tensor: [layers] Ebenen, je Ebene [slots] Felder in einem Raster [gx]×[gy]. */
    private class Val(val name: String, val c: Int, val h: Int, val w: Int) {
        val slices = (c + 3) / 4
        val layers = minOf(4, slices).coerceAtLeast(1)
        val slots = (slices + layers - 1) / layers
        val gx = ceil(sqrt(slots.toDouble())).toInt().coerceAtLeast(1)
        val gy = (slots + gx - 1) / gx
        val aw = w * gx
        val ah = h * gy
        var uses = 0
        /** Kurzform für Shader-Schlüssel. */
        val geo get() = "$slices/$layers/$gx"
    }

    private sealed class Step(val out: Val) {
        abstract val reads: List<Val>
    }

    private class ConvStep(out: Val, val parts: List<Val>, val k: Int, val weights: Weights, val act: Int, val alpha: Float, val res: Val?) : Step(out) {
        override val reads get() = parts + listOfNotNull(res)
    }

    private class EltStep(out: Val, val a: Val, val sa: Float, val b: Val?, val sb: Float, val lo: Float, val hi: Float) : Step(out) {
        override val reads get() = listOfNotNull(a, b)
    }

    private class ResizeStep(out: Val, val src: Val, val sy: Float, val sx: Float) : Step(out) {
        override val reads get() = listOf(src)
    }

    private class D2SStep(out: Val, val src: Val, val r: Int, val crd: Boolean) : Step(out) {
        override val reads get() = listOf(src)
    }

    private class Plan(val input: Val, val steps: List<Step>, val output: Val)

    private val plans = HashMap<Long, Plan>()

    /**
     * Gewichte einer Faltung im Uniform-Buffer [ubo]: je Ausgabescheibe ein Block aus [vec4s]
     * vec4 (auf [stride] vec4 aufgefüllt, damit Gruppen ausgerichtet beginnen); ein Zeichenaufruf
     * rechnet [m] Scheiben (aufeinanderfolgende Ebenen eines Felds).
     */
    private class Weights(val ubo: Int, val vec4s: Int, val stride: Int, val m: Int)

    /** Gewichte je Faltungsknoten (unabhängig von der Kachelgröße). */
    private val weightTex = HashMap<OnnxGraph.Node, Weights>()

    private companion object {
        const val ACT_NONE = 0
        const val ACT_PRELU = 1
        const val ACT_LEAKY = 2
    }

    /** Ausgabegröße (Breite, Höhe) für eine Eingabe [w]×[h]. */
    fun outputSize(w: Int, h: Int): Pair<Int, Int> = plan(w, h).output.let { it.w to it.h }

    /** Plant das Netz für [w]×[h] (wirft, wenn es etwas enthält, das hier nicht geht). */
    private fun plan(w: Int, h: Int): Plan = plans.getOrPut((w.toLong() shl 32) or h.toLong()) { buildPlan(w, h) }

    private fun buildPlan(w: Int, h: Int): Plan {
        val inits = graph.initializers
        val inputName = graph.inputs.singleOrNull() ?: throw IOException("Netz mit ${graph.inputs.size} Eingängen")
        val input = Val(inputName, 3, h, w)
        val vals = HashMap<String, Val>().apply { put(inputName, input) }
        val concats = HashMap<String, List<Val>>()
        val consumers = HashMap<String, MutableList<OnnxGraph.Node>>()
        for (n in graph.nodes) for (i in n.inputs) if (i.isNotEmpty()) consumers.getOrPut(i) { ArrayList() } += n
        for (o in graph.outputs) consumers.getOrPut(o) { ArrayList() }
        val skip = HashSet<OnnxGraph.Node>()
        val steps = ArrayList<Step>()

        fun v(name: String): Val = vals[name] ?: throw IOException("Netz: $name unbekannt oder nicht unterstützt (Concat außerhalb einer Faltung?)")
        fun parts(name: String): List<Val> = concats[name] ?: listOf(v(name))
        fun single(name: String): OnnxGraph.Node? {
            if (name in graph.outputs) return null
            return consumers[name]?.singleOrNull()
        }
        fun scalar(name: String): Float? = inits[name]?.data?.takeIf { it.size == 1 }?.get(0)

        for (n in graph.nodes) {
            if (n in skip) continue
            when (n.op) {
                "Conv" -> {
                    val wt = inits[n.inputs[1]] ?: throw IOException("Conv ohne Gewichte")
                    val d = wt.dims
                    if (d.size != 4 || d[2] != d[3] || (d[2] != 1 && d[2] != 3)) throw IOException("Conv ${d.toList()} nicht unterstützt")
                    val k = d[2]
                    if (n.int("group", 1) != 1L) throw IOException("Conv mit Gruppen")
                    if (n.ints("strides").any { it != 1L } || n.ints("dilations").any { it != 1L }) throw IOException("Conv mit Schritt/Dilatation")
                    val pads = n.ints("pads")
                    if (pads.any { it != (k / 2).toLong() } || (pads.isEmpty() && k != 1 && n.string("auto_pad", "NOTSET") != "SAME_UPPER")) throw IOException("Conv mit Rand ${pads.toList()}")
                    val ps = parts(n.inputs[0])
                    if (ps.sumOf { it.c } != d[1]) throw IOException("Conv: ${ps.sumOf { it.c }} Eingangskanäle statt ${d[1]}")
                    val src = ps[0]
                    var cur = n.outputs[0]
                    var act = ACT_NONE; var alpha = 0f; var slope: FloatArray? = null
                    single(cur)?.let { a ->
                        if (a.inputs[0] != cur) return@let
                        if (a.op == "LeakyRelu") { act = ACT_LEAKY; alpha = a.float("alpha", 0.01f); skip += a; cur = a.outputs[0] }
                        else if (a.op == "PRelu") {
                            val s = inits[a.inputs[1]]?.data ?: return@let
                            slope = if (s.size == 1) FloatArray(d[0]) { s[0] } else if (s.size == d[0]) s else return@let
                            act = ACT_PRELU; skip += a; cur = a.outputs[0]
                        }
                    }
                    var res: Val? = null
                    single(cur)?.let { a ->
                        if (a.op != "Add" || a.inputs.size != 2) return@let
                        val other = if (a.inputs[0] == cur) a.inputs[1] else a.inputs[0]
                        val ov = vals[other] ?: return@let
                        if (ov.c != d[0] || ov.w != src.w || ov.h != src.h) return@let
                        res = ov; skip += a; cur = a.outputs[0]
                    }
                    val out = Val(cur, d[0], src.h, src.w)
                    val bias = n.inputs.getOrNull(2)?.let { inits[it]?.data }
                    val tex = weightTex.getOrPut(n) { uploadWeights(wt, ps, bias, slope) }
                    vals[cur] = out
                    steps += ConvStep(out, ps, k, tex, act, alpha, res)
                }
                "Concat" -> {
                    if (n.int("axis", 1) != 1L) throw IOException("Concat nicht über Kanäle")
                    val ps = n.inputs.flatMap { parts(it) }
                    if (ps.any { it.w != ps[0].w || it.h != ps[0].h }) throw IOException("Concat mit verschiedenen Größen")
                    concats[n.outputs[0]] = ps
                }
                "Mul", "Add" -> {
                    val a0 = n.inputs[0]; val a1 = n.inputs[1]
                    if (n.op == "Mul") {
                        val (x, s) = scalar(a1)?.let { a0 to it } ?: scalar(a0)?.let { a1 to it } ?: throw IOException("Mul nur mit Skalar")
                        val xv = v(x)
                        val next = single(n.outputs[0])
                        val nb = next?.takeIf { it.op == "Add" }?.let { add -> (if (add.inputs[0] == n.outputs[0]) add.inputs[1] else add.inputs[0]).let { vals[it] } }
                        if (next != null && nb != null && nb.c == xv.c && nb.w == xv.w && nb.h == xv.h) {
                            skip += next
                            val out = Val(next.outputs[0], xv.c, xv.h, xv.w)
                            vals[out.name] = out; steps += EltStep(out, xv, s, nb, 1f, -1e30f, 1e30f)
                        } else {
                            val out = Val(n.outputs[0], xv.c, xv.h, xv.w)
                            vals[out.name] = out; steps += EltStep(out, xv, s, null, 0f, -1e30f, 1e30f)
                        }
                    } else {
                        val sa = scalar(a1); val sb = scalar(a0)
                        if (sa != null || sb != null) throw IOException("Add mit Skalar nicht unterstützt")
                        val x = v(a0); val y = v(a1)
                        if (x.c != y.c || x.w != y.w || x.h != y.h) throw IOException("Add mit Broadcast nicht unterstützt")
                        val out = Val(n.outputs[0], x.c, x.h, x.w)
                        vals[out.name] = out; steps += EltStep(out, x, 1f, y, 1f, -1e30f, 1e30f)
                    }
                }
                "Clip" -> {
                    val x = v(n.inputs[0])
                    val lo = n.inputs.getOrNull(1)?.takeIf { it.isNotEmpty() }?.let { scalar(it) } ?: n.attrs["min"]?.f ?: -1e30f
                    val hi = n.inputs.getOrNull(2)?.takeIf { it.isNotEmpty() }?.let { scalar(it) } ?: n.attrs["max"]?.f ?: 1e30f
                    val out = Val(n.outputs[0], x.c, x.h, x.w)
                    vals[out.name] = out; steps += EltStep(out, x, 1f, null, 0f, lo, hi)
                }
                "LeakyRelu", "PRelu" -> throw IOException("${n.op} ohne vorherige Faltung nicht unterstützt")
                "Resize", "Upsample" -> {
                    val x = v(n.inputs[0])
                    if (n.string("mode", "nearest") != "nearest") throw IOException("Resize ${n.string("mode", "")} nicht unterstützt")
                    val ct = n.string("coordinate_transformation_mode", "half_pixel")
                    val nm = n.string("nearest_mode", "round_prefer_floor")
                    val scales = (if (n.op == "Upsample") n.inputs.getOrNull(1) else n.inputs.getOrNull(2))?.takeIf { it.isNotEmpty() }?.let { inits[it]?.data }
                    val sizes = n.inputs.getOrNull(3)?.takeIf { it.isNotEmpty() }?.let { inits[it]?.data }
                    val (oh, ow) = when {
                        scales != null && scales.size == 4 -> (x.h * scales[2]).toInt() to (x.w * scales[3]).toInt()
                        sizes != null && sizes.size == 4 -> sizes[2].toInt() to sizes[3].toInt()
                        else -> throw IOException("Resize ohne Faktoren")
                    }
                    if (oh % x.h != 0 || ow % x.w != 0) throw IOException("Resize nur mit ganzzahligem Faktor")
                    // Bei ganzzahligem Faktor ergeben asymmetric/floor und half_pixel/round_prefer_floor dasselbe
                    if (ct !in setOf("asymmetric", "half_pixel", "pytorch_half_pixel") || nm !in setOf("floor", "round_prefer_floor", "round_prefer_ceil")) throw IOException("Resize $ct/$nm nicht unterstützt")
                    val out = Val(n.outputs[0], x.c, oh, ow)
                    vals[out.name] = out; steps += ResizeStep(out, x, (oh / x.h).toFloat(), (ow / x.w).toFloat())
                }
                "DepthToSpace" -> {
                    val x = v(n.inputs[0]); val r = n.int("blocksize", 0).toInt()
                    if (r < 1 || x.c % (r * r) != 0) throw IOException("DepthToSpace $r")
                    val out = Val(n.outputs[0], x.c / (r * r), x.h * r, x.w * r)
                    vals[out.name] = out; steps += D2SStep(out, x, r, n.string("mode", "DCR") == "CRD")
                }
                "Identity" -> vals[n.outputs[0]] = v(n.inputs[0])
                else -> throw IOException("Operation ${n.op} nicht unterstützt")
            }
        }
        val output = v(graph.outputs.single())
        if (output.c != 3 && output.c != 4) throw IOException("Netz liefert ${output.c} Kanäle")
        for (s in steps) {
            if (s.out.aw > maxTex || s.out.ah > maxTex) throw IOException("Kachel zu groß für die Grafikkarte (${s.out.aw}×${s.out.ah} > $maxTex)")
            for (r in s.reads) r.uses++
        }
        output.uses++
        return Plan(input, steps, output)
    }

    /**
     * Gewichte einer Faltung als Uniform-Buffer: Block der Ausgabescheibe o, darin je Eingabescheibe
     * g und Abgriff t vier vec4 (Spalten einer 4×4-Matrix: vec4 n = Gewichte der Ausgabekanäle
     * 4o..4o+3 für Eingabekanal 4g+n), danach Bias und PRelu-Steigung.
     */
    private fun uploadWeights(wt: OnnxGraph.Tensor, parts: List<Val>, bias: FloatArray?, slope: FloatArray?): Weights {
        val data = wt.data ?: throw IOException("Gewichte nicht als Float")
        val cout = wt.dims[0]; val cin = wt.dims[1]; val k = wt.dims[2]; val kk = k * k
        val layout = Val("", cout, 1, 1)
        val outSlices = layout.slots * layout.layers
        val g = parts.sumOf { it.slices }
        val width = g * kk * 4 + 2
        val alignV = uboAlign / 16
        val stride = (width + alignV - 1) / alignV * alignV
        val m = (layout.layers downTo 1).firstOrNull { layout.layers % it == 0 && it <= maxOut && it * stride * 16 <= maxUbo }
            ?: throw IOException("Faltung zu groß für Uniform-Buffer (${width * 16} > $maxUbo Bytes)")
        val buf = ByteBuffer.allocateDirect(stride * outSlices * 16).order(ByteOrder.nativeOrder())
        val fb = buf.asFloatBuffer()
        val chSlice = IntArray(cin); val chComp = IntArray(cin)
        var ci = 0; var sliceBase = 0
        for (p in parts) {
            for (c in 0 until p.c) { chSlice[ci] = sliceBase + c / 4; chComp[ci] = c % 4; ci++ }
            sliceBase += p.slices
        }
        for (o in 0 until layout.slices) {
            val row = o * stride * 4
            for (c in 0 until cin) for (t in 0 until kk) {
                val col = ((chSlice[c] * kk + t) * 4 + chComp[c]) * 4
                for (j in 0..3) {
                    val oc = o * 4 + j
                    if (oc < cout) fb.put(row + col + j, data[((oc * cin + c) * kk) + t])
                }
            }
            for (j in 0..3) {
                val oc = o * 4 + j
                if (oc >= cout) continue
                fb.put(row + (g * kk * 4) * 4 + j, bias?.get(oc) ?: 0f)
                fb.put(row + (g * kk * 4 + 1) * 4 + j, slope?.get(oc) ?: 0f)
            }
        }
        buf.position(0)
        val id = gl.genBuffer()
        gl.bindBuffer(C.UNIFORM_BUFFER, id)
        gl.bufferData(C.UNIFORM_BUFFER, buf, C.STATIC_DRAW)
        gl.bindBuffer(C.UNIFORM_BUFFER, 0)
        return Weights(id, width, stride, m)
    }

    // ---------------------------------------------------------------- Puffer

    /** Array-Textur eines Tensors; Framebuffer je (erste Ebene, Anzahl) bei Bedarf. */
    private inner class Buf(val tex: Int, val w: Int, val h: Int, val layers: Int, val format: Int) {
        private val fbos = HashMap<Int, Int>()
        fun fbo(first: Int, n: Int): Int = fbos.getOrPut(first * 8 + n) {
            val id = gl.genFramebuffer()
            gl.bindFramebuffer(C.FRAMEBUFFER, id)
            for (i in 0 until n) gl.framebufferTextureLayer(C.FRAMEBUFFER, C.COLOR_ATTACHMENT0 + i, tex, 0, first + i)
            gl.drawBuffers(IntArray(n) { C.COLOR_ATTACHMENT0 + it })
            val st = gl.checkFramebufferStatus(C.FRAMEBUFFER)
            if (st != C.FRAMEBUFFER_COMPLETE) throw IOException("Renderziel unvollständig (0x${Integer.toHexString(st)}, $w×$h×$layers)")
            id
        }
        fun dispose() { for (f in fbos.values) gl.deleteFramebuffer(f); gl.deleteTexture(tex) }
    }

    private val pool = HashMap<List<Int>, ArrayDeque<Buf>>()
    private val all = ArrayList<Buf>()

    private fun acquire(w: Int, h: Int, layers: Int, format: Int): Buf {
        pool[listOf(w, h, layers, format)]?.removeFirstOrNull()?.let { return it }
        val tex = gl.genTexture()
        gl.bindTexture(C.TEXTURE_2D_ARRAY, tex)
        gl.texParameteri(C.TEXTURE_2D_ARRAY, C.TEXTURE_MIN_FILTER, C.NEAREST)
        gl.texParameteri(C.TEXTURE_2D_ARRAY, C.TEXTURE_MAG_FILTER, C.NEAREST)
        gl.texParameteri(C.TEXTURE_2D_ARRAY, C.TEXTURE_WRAP_S, C.CLAMP_TO_EDGE)
        gl.texParameteri(C.TEXTURE_2D_ARRAY, C.TEXTURE_WRAP_T, C.CLAMP_TO_EDGE)
        val type = if (format == C.RGBA8) C.UNSIGNED_BYTE else fmtType
        gl.texImage3D(C.TEXTURE_2D_ARRAY, 0, format, w, h, layers, C.RGBA, type, null)
        return Buf(tex, w, h, layers, format).also { all += it }
    }

    private fun acquire(v: Val, format: Int = fmt) = acquire(v.aw, v.ah, v.layers, format)

    private fun release(b: Buf) { pool.getOrPut(listOf(b.w, b.h, b.layers, b.format)) { ArrayDeque() }.addLast(b) }

    // ---------------------------------------------------------------- Shader

    private class Prog(val id: Int, private val gl: Gles) {
        var block = -2
        private val loc = HashMap<String, Int>()
        fun u(name: String) = loc.getOrPut(name) { gl.getUniformLocation(id, name) }
    }

    private val programs = HashMap<String, Prog>()

    private fun program(key: String, src: () -> String): Prog = programs.getOrPut(key) {
        fun compile(type: Int, s: String): Int {
            val sh = gl.createShader(type)
            gl.shaderSource(sh, s); gl.compileShader(sh)
            if (!gl.getShaderCompiled(sh)) throw IOException("Shader ($key): " + gl.getShaderInfoLog(sh))
            return sh
        }
        val vs = compile(C.VERTEX_SHADER, Shaders.vertex)
        val fs = compile(C.FRAGMENT_SHADER, src())
        val p = gl.createProgram()
        gl.attachShader(p, vs); gl.attachShader(p, fs); gl.linkProgram(p)
        gl.deleteShader(vs); gl.deleteShader(fs)
        if (!gl.getProgramLinked(p)) throw IOException("Programm ($key): " + gl.getProgramInfoLog(p))
        Prog(p, gl)
    }

    private fun head(outs: Int) = buildString {
        append("#version 300 es\nprecision highp float;\nprecision highp int;\nprecision highp sampler2DArray;\n")
        for (i in 0 until outs) append("layout(location = $i) out vec4 o$i;\n")
    }

    /** GLSL-Ausdruck: Texel der Scheibe [s] eines Tensors (Sampler [t], Geometrie [v]) an Feldposition [q] mit Feldgröße [size]. */
    private fun fetch(t: String, v: Val, s: String, q: String, size: String) =
        "texelFetch($t, ivec3($q + ivec2((($s) / ${v.layers} % ${v.gx}) * $size.x, (($s) / ${v.layers} / ${v.gx}) * $size.y), ($s) % ${v.layers}), 0)"

    /** Kopf für Schritte über den ganzen Atlas: Feld j und Position p darin. */
    private val locateAll = """
        uniform ivec2 uSize;
        int slot; ivec2 p;
        void locate(int gx) {
            ivec2 a = ivec2(gl_FragCoord.xy);
            int sx = a.x / uSize.x; int sy = a.y / uSize.y;
            slot = sy * gx + sx;
            p = a - ivec2(sx * uSize.x, sy * uSize.y);
        }
    """.trimIndent()

    private fun convSource(s: ConvStep): String {
        val kk = s.k * s.k; val h = s.k / 2
        val g = s.parts.sumOf { it.slices }
        val m = s.weights.m; val st = s.weights.stride
        val b = g * kk * 4
        val sb = StringBuilder(head(m))
        sb.append("""
            uniform ivec2 uSize;
            uniform ivec2 uOrigin;
            uniform int uLayer0;
            uniform float uAlpha;
            layout(std140) uniform W { vec4 w[${m * st}]; };
        """.trimIndent()).append('\n')
        s.parts.indices.forEach { sb.append("uniform sampler2DArray uI$it;\n") }
        if (s.res != null) sb.append("uniform sampler2DArray uR;\n")
        sb.append("void main() {\n    ivec2 p = ivec2(gl_FragCoord.xy) - uOrigin;\n")
        for (j in 0 until m) sb.append("    vec4 a$j = w[${j * st + b}];\n")
        sb.append("""
                for (int t = 0; t < $kk; t++) {
                    ivec2 q = p + ivec2(t % ${s.k} - $h, t / ${s.k} - $h);
                    if (q.x < 0 || q.y < 0 || q.x >= uSize.x || q.y >= uSize.y) continue;
        """.trimIndent()).append('\n')
        var base = 0
        s.parts.forEachIndexed { i, part ->
            sb.append("        for (int s = 0; s < ${part.slices}; s++) {\n")
            sb.append("            vec4 v = ${fetch("uI$i", part, "s", "q", "uSize")};\n")
            sb.append("            int col = (($base + s) * $kk + t) * 4;\n")
            for (j in 0 until m) {
                val o = j * st
                sb.append("            a$j += mat4(w[col + $o], w[col + ${o + 1}], w[col + ${o + 2}], w[col + ${o + 3}]) * v;\n")
            }
            sb.append("        }\n")
            base += part.slices
        }
        sb.append("    }\n")
        for (j in 0 until m) {
            when (s.act) {
                ACT_PRELU -> sb.append("    a$j = max(a$j, 0.0) + w[${j * st + b + 1}] * min(a$j, 0.0);\n")
                ACT_LEAKY -> sb.append("    a$j = max(a$j, 0.0) + uAlpha * min(a$j, 0.0);\n")
            }
            if (s.res != null) sb.append("    a$j += texelFetch(uR, ivec3(ivec2(gl_FragCoord.xy), uLayer0 + $j), 0);\n")
            sb.append("    o$j = a$j;\n")
        }
        sb.append("}\n")
        return sb.toString()
    }

    private fun eltSource(layers: Int) = head(layers) + """
        uniform sampler2DArray uA;
        uniform sampler2DArray uB;
        uniform vec4 uS;
        void main() {
            ivec2 a = ivec2(gl_FragCoord.xy);
    """.trimIndent() + "\n" + (0 until layers).joinToString("\n") { l ->
        "    { vec4 v = uS.x * texelFetch(uA, ivec3(a, $l), 0); if (uS.y != 0.0) v += uS.y * texelFetch(uB, ivec3(a, $l), 0); o$l = clamp(v, vec4(uS.z), vec4(uS.w)); }"
    } + "\n}\n"

    private fun resizeSource(s: ResizeStep) = head(s.out.layers) + locateAll + "\n" + """
        uniform sampler2DArray uI;
        uniform ivec2 uInSize;
        uniform ivec2 uScale;
        void main() {
            locate(${s.out.gx});
            ivec2 q = p / uScale + ivec2((slot % ${s.src.gx}) * uInSize.x, (slot / ${s.src.gx}) * uInSize.y);
    """.trimIndent() + "\n" + (0 until s.out.layers).joinToString("\n") { "    o$it = texelFetch(uI, ivec3(q, $it), 0);" } + "\n}\n"

    private fun d2sSource(s: D2SStep) = head(s.out.layers) + locateAll + "\n" + """
        uniform sampler2DArray uI;
        uniform ivec2 uInSize;
        float ch(int ic, ivec2 q) {
            int sl = ic / 4;
            vec4 v = ${fetch("uI", s.src, "sl", "q", "uInSize")};
            int c = ic - sl * 4;
            return c == 0 ? v.x : c == 1 ? v.y : c == 2 ? v.z : v.w;
        }
        vec4 slice(int os) {
            ivec2 q = p / ${s.r};
            ivec2 ij = p - q * ${s.r};
            vec4 r = vec4(0.0);
            for (int n = 0; n < 4; n++) {
                int c = os * 4 + n;
                if (c >= ${s.out.c}) break;
                int ic = ${if (s.crd) "c * ${s.r * s.r} + ij.y * ${s.r} + ij.x" else "(ij.y * ${s.r} + ij.x) * ${s.out.c} + c"};
                r[n] = ch(ic, q);
            }
            return r;
        }
        void main() {
            locate(${s.out.gx});
    """.trimIndent() + "\n" + (0 until s.out.layers).joinToString("\n") { "    o$it = slice(slot * ${s.out.layers} + $it);" } + "\n}\n"

    /**
     * Lanczos-3 in einer Richtung ([dir] = 0 waagerecht, 1 senkrecht) von Größe [uIn] auf [uOut];
     * beim Verkleinern wird der Kern um den Faktor gestreckt (wie die CPU-Fassung in Resample).
     */
    private fun lanczosSource(dir: Int, pack: Boolean) = head(1) + """
        uniform sampler2DArray uI;
        uniform ivec2 uIn;
        uniform ivec2 uOut;
        float sinc(float x) { if (abs(x) < 1e-5) return 1.0; float p = 3.14159265358979 * x; return sin(p) / p; }
        void main() {
            ivec2 a = ivec2(gl_FragCoord.xy);
            int n = uIn[$dir]; int m = uOut[$dir];
            float f = float(n) / float(m);
            float s = max(1.0, f);
            float c = (float(a[$dir]) + 0.5) * f - 0.5;
            int i0 = int(ceil(c - 3.0 * s)); int i1 = int(floor(c + 3.0 * s));
            vec4 acc = vec4(0.0); float ws = 0.0;
            for (int i = i0; i <= i1; i++) {
                float x = (float(i) - c) / s;
                if (abs(x) >= 3.0) continue;
                float wt = sinc(x) * sinc(x / 3.0);
                ivec2 q = a; q[$dir] = clamp(i, 0, n - 1);
                acc += wt * texelFetch(uI, ivec3(q, 0), 0);
                ws += wt;
            }
            vec4 v = acc / ws;
            o0 = ${if (pack) "vec4(clamp(v.rgb, 0.0, 1.0), 1.0)" else "v"};
        }
    """.trimIndent()

    private val packSource = head(1) + """
        uniform sampler2DArray uI;
        void main() {
            vec4 v = texelFetch(uI, ivec3(ivec2(gl_FragCoord.xy), 0), 0);
            o0 = vec4(clamp(v.rgb, 0.0, 1.0), 1.0);
        }
    """.trimIndent()

    // ---------------------------------------------------------------- Ausführen

    private fun bind(p: Prog, name: String, unit: Int, tex: Int) {
        gl.activeTexture(C.TEXTURE0 + unit)
        gl.bindTexture(C.TEXTURE_2D_ARRAY, tex)
        gl.uniform1i(p.u(name), unit)
    }

    /** Ganzen Atlas von [target] (alle Ebenen als Renderziele) zeichnen. */
    private fun drawAll(p: Prog, target: Buf) {
        gl.bindFramebuffer(C.FRAMEBUFFER, target.fbo(0, target.layers))
        gl.viewport(0, 0, target.w, target.h)
        gl.uniform4f(p.u("uRect"), 0f, 0f, target.w.toFloat(), target.h.toFloat())
        gl.uniform4f(p.u("uTarget"), target.w.toFloat(), target.h.toFloat(), 0f, 0f)
        gl.drawArrays(C.TRIANGLE_STRIP, 0, 4)
    }

    /** Anzahl Zeichenaufrufe des letzten [run] (für Messungen). */
    var lastDraws = 0
        private set

    /**
     * Eine Kachel rechnen: [rgba] = [w]×[h] Pixel als Bytes R, G, B, A (Zeile 0 oben), Ergebnis
     * ebenso in [out] (Größe aus [outputSize]); die Werte 0…1 des Netzes werden auf 0…255 gerundet.
     */
    fun run(rgba: ByteBuffer, w: Int, h: Int, out: ByteBuffer, outW: Int = -1, outH: Int = -1) {
        val plan = plan(w, h)
        gl.disable(C.BLEND); gl.disable(C.SCISSOR_TEST); gl.disable(C.DEPTH_TEST)
        gl.bindVertexArray(vao)
        val bufs = HashMap<Val, Buf>()
        val left = HashMap<Val, Int>()
        fun use(v: Val) {
            val n = (left[v] ?: v.uses) - 1
            left[v] = n
            if (n == 0) bufs.remove(v)?.let { release(it) }
        }
        val inBuf = acquire(plan.input, C.RGBA8)
        gl.bindTexture(C.TEXTURE_2D_ARRAY, inBuf.tex)
        gl.pixelStorei(C.UNPACK_ALIGNMENT, 4)
        rgba.position(0)
        gl.texSubImage3D(C.TEXTURE_2D_ARRAY, 0, 0, 0, 0, w, h, 1, C.RGBA, C.UNSIGNED_BYTE, rgba)
        bufs[plan.input] = inBuf
        var draws = 0
        try {
            for (s in plan.steps) {
                val target = acquire(s.out)
                when (s) {
                    is ConvStep -> {
                        val wts = s.weights; val m = wts.m
                        val key = "conv:${s.k}:${s.act}:${s.res != null}:$m:${wts.stride}:" + s.parts.joinToString(",") { it.geo }
                        val p = program(key) { convSource(s) }
                        gl.useProgram(p.id)
                        if (p.block == -2) { p.block = gl.getUniformBlockIndex(p.id, "W"); if (p.block != C.INVALID_INDEX) gl.uniformBlockBinding(p.id, p.block, 0) }
                        gl.uniform2i(p.u("uSize"), s.out.w, s.out.h)
                        gl.uniform1f(p.u("uAlpha"), s.alpha)
                        s.parts.forEachIndexed { i, v -> bind(p, "uI$i", 1 + i, bufs.getValue(v).tex) }
                        s.res?.let { bind(p, "uR", 1 + s.parts.size, bufs.getValue(it).tex) }
                        gl.viewport(0, 0, target.w, target.h)
                        gl.uniform4f(p.u("uTarget"), target.w.toFloat(), target.h.toFloat(), 0f, 0f)
                        val L = s.out.layers
                        for (slot in 0 until s.out.slots) {
                            val x0 = (slot % s.out.gx) * s.out.w; val y0 = (slot / s.out.gx) * s.out.h
                            gl.uniform2i(p.u("uOrigin"), x0, y0)
                            gl.uniform4f(p.u("uRect"), x0.toFloat(), y0.toFloat(), (x0 + s.out.w).toFloat(), (y0 + s.out.h).toFloat())
                            var l0 = 0
                            while (l0 < L) {
                                gl.bindFramebuffer(C.FRAMEBUFFER, target.fbo(l0, m))
                                gl.bindBufferRange(C.UNIFORM_BUFFER, 0, wts.ubo, (slot * L + l0) * wts.stride * 16, m * wts.stride * 16)
                                gl.uniform1i(p.u("uLayer0"), l0)
                                gl.drawArrays(C.TRIANGLE_STRIP, 0, 4)
                                draws++
                                l0 += m
                            }
                        }
                    }
                    is EltStep -> {
                        val p = program("elt:${s.out.layers}") { eltSource(s.out.layers) }
                        gl.useProgram(p.id)
                        bind(p, "uA", 0, bufs.getValue(s.a).tex)
                        bind(p, "uB", 1, (s.b?.let { bufs.getValue(it) } ?: bufs.getValue(s.a)).tex)
                        gl.uniform4f(p.u("uS"), s.sa, if (s.b != null) s.sb else 0f, s.lo, s.hi)
                        drawAll(p, target); draws++
                    }
                    is ResizeStep -> {
                        val p = program("resize:${s.out.geo}:${s.src.geo}") { resizeSource(s) }
                        gl.useProgram(p.id)
                        gl.uniform2i(p.u("uSize"), s.out.w, s.out.h)
                        gl.uniform2i(p.u("uInSize"), s.src.w, s.src.h)
                        gl.uniform2i(p.u("uScale"), s.sx.toInt(), s.sy.toInt())
                        bind(p, "uI", 0, bufs.getValue(s.src).tex)
                        drawAll(p, target); draws++
                    }
                    is D2SStep -> {
                        val p = program("d2s:${s.r}:${s.crd}:${s.out.geo}:${s.out.c}:${s.src.geo}") { d2sSource(s) }
                        gl.useProgram(p.id)
                        gl.uniform2i(p.u("uSize"), s.out.w, s.out.h)
                        gl.uniform2i(p.u("uInSize"), s.src.w, s.src.h)
                        bind(p, "uI", 0, bufs.getValue(s.src).tex)
                        drawAll(p, target); draws++
                    }
                }
                bufs[s.out] = target
                for (r in s.reads) use(r)
            }
            // Ergebnis (bei Bedarf mit Lanczos auf [outW]×[outH] gebracht) als RGBA8 zurücklesen
            val res = plan.output
            val tw = if (outW > 0) outW else res.w; val th = if (outH > 0) outH else res.h
            val pack = acquire(tw, th, 1, C.RGBA8)
            if (tw == res.w && th == res.h) {
                val p = program("pack") { packSource }
                gl.useProgram(p.id)
                bind(p, "uI", 0, bufs.getValue(res).tex)
                drawAll(p, pack); draws++
            } else {
                val mid = acquire(tw, res.h, 1, fmt)
                val ph = program("lanczos:0") { lanczosSource(0, false) }
                gl.useProgram(ph.id)
                gl.uniform2i(ph.u("uIn"), res.w, res.h); gl.uniform2i(ph.u("uOut"), tw, res.h)
                bind(ph, "uI", 0, bufs.getValue(res).tex)
                drawAll(ph, mid)
                val pv = program("lanczos:1") { lanczosSource(1, true) }
                gl.useProgram(pv.id)
                gl.uniform2i(pv.u("uIn"), tw, res.h); gl.uniform2i(pv.u("uOut"), tw, th)
                bind(pv, "uI", 0, mid.tex)
                drawAll(pv, pack)
                release(mid)
                draws += 2
            }
            use(res)
            gl.pixelStorei(C.PACK_ALIGNMENT, 4)
            out.position(0)
            gl.readPixels(0, 0, tw, th, C.RGBA, C.UNSIGNED_BYTE, out)
            release(pack)
            val err = gl.getError()
            if (err != C.NO_ERROR) throw IOException("GL-Fehler 0x${Integer.toHexString(err)}")
        } finally {
            for (b in bufs.values) release(b)
            lastDraws = draws
        }
    }

    override fun close() {
        for (b in all) b.dispose()
        all.clear(); pool.clear()
        for (t in weightTex.values) gl.deleteBuffer(t.ubo)
        weightTex.clear()
        for (p in programs.values) gl.deleteProgram(p.id)
        programs.clear()
        plans.clear()
    }
}
