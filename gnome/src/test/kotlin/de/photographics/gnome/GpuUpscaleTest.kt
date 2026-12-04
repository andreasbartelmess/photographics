package de.photographics.gnome

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.TensorInfo
import de.photographics.core.ai.GpuUpscaler
import de.photographics.core.ai.OnnxGraph
import de.photographics.core.gpu.GpuNet
import de.photographics.core.image.TileGrid
import de.photographics.gnome.ai.AiModel
import de.photographics.gnome.ai.AiModelManager
import de.photographics.gnome.ai.OnnxUpscaler
import de.photographics.gpu.HeadlessEgl
import de.photographics.gpu.LwjglGles
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * PG_UPSCALE_BENCH=1 (Modelle installiert): KI-Hochskalierung auf der Grafikkarte gegen ONNX Runtime –
 * eine 128er-Kachel pixelweise, dann die Laufzeit eines ganzen Bildes (PG_UPSCALE_W, Standard 800).
 */
class GpuUpscaleTest {
    private fun testImage(w: Int, h: Int) = IntArray(w * h) { i ->
        val x = i % w; val y = i / w
        val v = ((x * 7 + y * 13) xor (x * y)) and 255
        (0xFF shl 24) or ((x * 255 / w) shl 16) or (v shl 8) or (y * 255 / h)
    }

    @Test fun gpuMatchesOnnxRuntime() {
        assumeTrue(System.getenv("PG_UPSCALE_BENCH") == "1")
        val n = 128
        val px = testImage(n, n)
        for (m in listOf(AiModel.ESRGAN_GENERAL, AiModel.ESRGAN_PLUS)) {
            val f = AiModelManager.modelFile(m) ?: continue
            // ONNX Runtime
            val s = AiModelManager.session(m)
            val input = s.inputInfo.entries.first()
            val fb = FloatBuffer.allocate(3 * n * n)
            for (c in 0..2) for (i in 0 until n * n) fb.put(((px[i] shr (16 - 8 * c)) and 0xFF) / 255f)
            fb.rewind()
            val ref = OnnxTensor.createTensor(AiModelManager.environment, fb, longArrayOf(1, 3, n.toLong(), n.toLong())).use { t ->
                s.run(mapOf(input.key to t)).use { r -> val o = (r[0] as OnnxTensor); val b = o.floatBuffer; FloatArray(b.remaining()).also { b.get(it) } }
            }
            // Grafikkarte, 32 und 16 Bit
            val graph = OnnxGraph.load(f)
            for ((half, tex) in listOf(false to false, true to false)) {
                val egl = HeadlessEgl.open()
                assumeTrue("kein EGL", egl != null)
                egl!!.use {
                    val net = runCatching { GpuNet(LwjglGles(), graph, half) }.getOrElse { println("GPU ${m.id} half=$half: $it"); null } ?: return@use
                    if (tex) return@use
                    net.use {
                        val (ow, oh) = net.outputSize(n, n)
                        val inBuf = ByteBuffer.allocateDirect(n * n * 4).order(ByteOrder.nativeOrder())
                        for (c in px) { inBuf.put((c shr 16).toByte()); inBuf.put((c shr 8).toByte()); inBuf.put(c.toByte()); inBuf.put(0) }
                        val out = ByteBuffer.allocateDirect(ow * oh * 4).order(ByteOrder.nativeOrder())
                        val t0 = System.nanoTime()
                        net.run(inBuf, n, n, out)
                        val ms = (System.nanoTime() - t0) / 1_000_000
                        var sum = 0.0; var max = 0
                        val on = ow * oh
                        for (i in 0 until on) for (c in 0..2) {
                            val r = (ref[c * on + i] * 255f).roundToInt().coerceIn(0, 255)
                            val g = out.get(i * 4 + c).toInt() and 0xFF
                            val d = abs(r - g); sum += d; if (d > max) max = d
                        }
                        val mean = sum / (on * 3)
                        println("GPU ${m.id} ${if (net.halfFloat) "16" else "32"} Bit${if (tex) ", Gewichte als Textur" else ""} (${net.renderer}): ${ow}x$oh in $ms ms (mit Shaderbau, ${net.lastDraws} Pässe, ${net.limits}), Abweichung zu ORT mittel ${"%.3f".format(mean)}, max $max")
                        assertTrue("${m.id}: mittlere Abweichung $mean", mean < 0.6)
                        assertTrue("${m.id}: maximale Abweichung $max", max <= 24)
                    }
                }
            }
        }
    }

    /** Kacheln (256, Überlappung 24) gegen eine einzige Kachel: Nähte dürfen nicht auffallen. */
    @Test fun tilingHasNoSeams() {
        assumeTrue(System.getenv("PG_UPSCALE_BENCH") == "1")
        val w = 700; val h = 500
        // ruhiger Verlauf mit Kanten, damit Nähte auffallen würden
        val px = IntArray(w * h) { i -> val x = i % w; val y = i / w
            val v = (128 + 100 * kotlin.math.sin(x / 23.0) * kotlin.math.cos(y / 31.0)).toInt().coerceIn(0, 255)
            val e = if ((x / 90 + y / 70) % 2 == 0) 40 else 0
            (0xFF shl 24) or ((v + e).coerceAtMost(255) shl 16) or (v shl 8) or (255 - v) }
        val src = TileGrid.fromPixels(w, h, px)
        for (m in listOf(AiModel.ESRGAN_GENERAL, AiModel.ESRGAN_PLUS)) {
            val f = AiModelManager.modelFile(m) ?: continue
            val open = { HeadlessEgl.open()?.let { LwjglGles() to it } }
            val one = GpuUpscaler(f, open, tile = 1024).upscale(src, w * 4, h * 4)
            val tiled = GpuUpscaler(f, open, tile = 256, overlap = (System.getenv("PG_OV") ?: "24").toInt()).upscale(src, w * 4, h * 4)
            val r = de.photographics.core.image.IntRect(0, 0, w * 4, h * 4)
            val a = IntArray(w * h * 16); val b = IntArray(a.size)
            one.readRect(r, a); tiled.readRect(r, b)
            var sum = 0.0; var max = 0
            for (i in a.indices) for (sh in intArrayOf(16, 8, 0)) { val d = abs(((a[i] shr sh) and 255) - ((b[i] shr sh) and 255)); sum += d; if (d > max) max = d }
            val mean = sum / (a.size * 3)
            println("NAHT ${m.id}: Kacheln gegen eine Kachel mittel ${"%.3f".format(mean)}, max $max")
            assertTrue("${m.id}: mittlere Abweichung $mean", mean < 0.3)
        }
    }

    @Test fun bench() {
        assumeTrue(System.getenv("PG_UPSCALE_BENCH") == "1")
        val w = (System.getenv("PG_UPSCALE_W") ?: "800").toInt(); val h = w * 3 / 4
        // Kacheln außerhalb des Heaps wie im Programm (große Ergebnisse)
        de.photographics.core.image.TileMemory.current = de.photographics.core.image.SlabTileMemory(limitBytes = 8L shl 30, newSlab = { b -> java.nio.ByteBuffer.allocateDirect(b) })
        val src = TileGrid.fromPixels(w, h, testImage(w, h))
        val tile = (System.getenv("PG_UPSCALE_TILE") ?: "512").toInt()
        val cpu = System.getenv("PG_UPSCALE_CPU") == "1"
        for (m in listOf(AiModel.ESRGAN_GENERAL, AiModel.ESRGAN_PLUS)) {
            val f = AiModelManager.modelFile(m) ?: continue
            for (scale in listOf(4, 2)) {
                val (tl, ov) = GpuUpscaler.tiling(m, mobile = System.getenv("PG_MOBILE") == "1")
                val up = GpuUpscaler(f, { HeadlessEgl.open()?.let { LwjglGles() to it } }, tile = tl, overlap = ov)
                var t = System.nanoTime()
                val res = up.upscale(src, w * scale, h * scale)
                println("BENCH GPU ${m.id}: ${w}x$h → ${scale}x in ${(System.nanoTime() - t) / 1_000_000} ms, davon Grafikkarte ${up.gpuNanos / 1_000_000} ms (${up.renderer})")
                if (cpu && scale == 4) {
                    t = System.nanoTime()
                    val ref = OnnxUpscaler(AiModelManager, m) {}.upscale(src, w * scale, h * scale)
                    println("BENCH CPU ${m.id}: ${w}x$h → ${scale}x in ${(System.nanoTime() - t) / 1_000_000} ms")
                    val a = IntArray(w * scale * h * scale); val b = IntArray(a.size)
                    val r = de.photographics.core.image.IntRect(0, 0, w * scale, h * scale)
                    res.readRect(r, a); ref.readRect(r, b)
                    var sum = 0.0; var max = 0
                    for (i in a.indices) for (sh in intArrayOf(16, 8, 0)) { val d = abs(((a[i] shr sh) and 255) - ((b[i] shr sh) and 255)); sum += d; if (d > max) max = d }
                    println("BENCH   GPU vs CPU ganzes Bild: mittel ${"%.3f".format(sum / (a.size * 3))}, max $max")
                }
            }
        }
    }

    /**
     * Wie in der App: Anzeige und Hochskalierung teilen sich den Engine-Thread. Danach muss die
     * Anzeige noch stimmen (früher hängte das Schließen des Hochskalier-Kontexts sie ab).
     */
    @Test fun displayStillCorrectAfterUpscale() {
        assumeTrue(System.getenv("PG_UPSCALE_BENCH") == "1")
        val f = AiModelManager.modelFile(AiModel.ESRGAN_GENERAL)
        assumeTrue("Modell fehlt", f != null)
        val w = 240; val h = 160
        fun doc(seed: Int) = de.photographics.core.doc.Document(w, h).also {
            it.root.add(de.photographics.core.doc.PixelLayer("H", TileGrid.fromPixels(w, h, testImage(w, h).map { c -> c xor seed }.toIntArray())))
        }
        fun diff(d: de.photographics.core.doc.Document, gpu: IntArray): Int {
            val r = de.photographics.core.image.IntRect(0, 0, w, h)
            de.photographics.core.render.Compositor.prepare(d, 1, r)
            val cpu = de.photographics.core.render.Compositor.renderArgbSampled(d, r, 1)
            var worst = 0
            for (i in cpu.indices) for (sh in intArrayOf(24, 16, 8, 0)) worst = maxOf(worst, abs(((cpu[i] shr sh) and 0xFF) - ((gpu[i] shr sh) and 0xFF)))
            return worst
        }
        val display = de.photographics.core.gpu.GpuDisplay { HeadlessEgl.open()?.let { LwjglGles() to it } }
        try {
            val r = de.photographics.core.image.IntRect(0, 0, w, h)
            assumeTrue(display.render(doc(0), r, 1) != null)
            repeat(2) {
                val up = GpuUpscaler(f!!, { HeadlessEgl.open()?.let { LwjglGles() to it } }, tile = 128, overlap = 16)
                up.upscale(TileGrid.fromPixels(w, h, testImage(w, h)), w * 4, h * 4)
            }
            val d2 = doc(0x00A5A5A5)
            val after = display.render(d2, r, 1)
            assertTrue("Anzeige abgeschaltet: ${display.broken}", after != null)
            val dd = diff(d2, after!!)
            assertTrue("Anzeige nach Hochskalierung falsch (Abweichung $dd)", dd <= 2)
        } finally { display.close() }
    }
}
