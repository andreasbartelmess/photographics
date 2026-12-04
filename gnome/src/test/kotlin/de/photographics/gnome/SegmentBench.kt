package de.photographics.gnome

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import ai.onnxruntime.TensorInfo
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.nio.FloatBuffer

/** PG_SEG_MODEL=modell.onnx PG_SEG_IMAGE=bild.jpg PG_SEG_OUT=maske.png: Segmentierungsmodell ausprobieren (Entwicklung). */
class SegmentBench {
    @Test fun run() {
        val model = System.getenv("PG_SEG_MODEL"); assumeTrue(model != null)
        val img = javax.imageio.ImageIO.read(File(System.getenv("PG_SEG_IMAGE")))
        val env = OrtEnvironment.getEnvironment()
        val opts = OrtSession.SessionOptions().apply { setIntraOpNumThreads(5); setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT) }
        var t = System.nanoTime()
        val s = env.createSession(model, opts)
        println("SEG Sitzung ${(System.nanoTime() - t) / 1_000_000} ms")
        for ((k, v) in s.inputInfo) println("SEG in $k ${(v.info as TensorInfo).shape.toList()} ${(v.info as TensorInfo).type}")
        for ((k, v) in s.outputInfo) println("SEG out $k ${(v.info as TensorInfo).shape.toList()}")
        val n = (System.getenv("PG_SEG_SIZE") ?: "1024").toInt()
        val sc = java.awt.image.BufferedImage(n, n, java.awt.image.BufferedImage.TYPE_INT_RGB)
        sc.createGraphics().apply { setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION, java.awt.RenderingHints.VALUE_INTERPOLATION_BILINEAR); drawImage(img, 0, 0, n, n, null); dispose() }
        val mean = floatArrayOf(0.485f, 0.456f, 0.406f); val std = floatArrayOf(0.229f, 0.224f, 0.225f)
        val fb = FloatBuffer.allocate(3 * n * n)
        for (c in 0..2) for (y in 0 until n) for (x in 0 until n) fb.put((((sc.getRGB(x, y) shr (16 - 8 * c)) and 255) / 255f - mean[c]) / std[c])
        fb.rewind()
        val input = s.inputInfo.keys.first()
        repeat(2) { rep ->
            t = System.nanoTime()
            OnnxTensor.createTensor(env, fb, longArrayOf(1, 3, n.toLong(), n.toLong())).use { inT ->
                s.run(mapOf(input to inT)).use { r ->
                    println("SEG Lauf $rep: ${(System.nanoTime() - t) / 1_000_000} ms")
                    val o = r[r.size() - 1] as OnnxTensor
                    val sh = (o.info as TensorInfo).shape; val ob = o.floatBuffer
                    val oh = sh[sh.size - 2].toInt(); val ow = sh[sh.size - 1].toInt()
                    var mn = Float.MAX_VALUE; var mx = -Float.MAX_VALUE
                    for (i in 0 until ow * oh) { val v = ob.get(i); if (v < mn) mn = v; if (v > mx) mx = v }
                    println("SEG Ausgabe ${sh.toList()} Bereich $mn … $mx")
                    if (rep == 1) System.getenv("PG_SEG_OUT")?.let { out ->
                        val m = java.awt.image.BufferedImage(ow, oh, java.awt.image.BufferedImage.TYPE_BYTE_GRAY)
                        for (y in 0 until oh) for (x in 0 until ow) {
                            val v = ob.get(y * ow + x); val p = if (mn < -0.01f || mx > 1.01f) 1f / (1f + kotlin.math.exp(-v)) else v
                            m.raster.setSample(x, y, 0, (p * 255).toInt().coerceIn(0, 255))
                        }
                        javax.imageio.ImageIO.write(m, "png", File(out))
                    }
                }
            }
        }
    }
}
