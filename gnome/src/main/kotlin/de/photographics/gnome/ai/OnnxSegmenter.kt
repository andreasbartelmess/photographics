package de.photographics.gnome.ai

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.TensorInfo
import de.photographics.core.ai.Segmenter
import java.nio.FloatBuffer
import kotlin.math.exp

/** Segmentierung mit ONNX Runtime (BiRefNet, SkySeg: ImageNet-normiertes RGB; Logits oder Wahrscheinlichkeit). */
class OnnxSegmenter(private val manager: AiModelManager, private val model: AiModel) : Segmenter {
    private val session get() = manager.session(model)

    override val size: Int get() = (session.inputInfo.values.first().info as TensorInfo).shape.lastOrNull()?.toInt()?.takeIf { it > 0 } ?: 1024

    override fun segment(rgb: IntArray): FloatArray {
        val s = session; val n = size
        val mean = floatArrayOf(0.485f, 0.456f, 0.406f); val std = floatArrayOf(0.229f, 0.224f, 0.225f)
        val fb = FloatBuffer.allocate(3 * n * n)
        for (c in 0..2) for (i in 0 until n * n) fb.put((((rgb[i] shr (16 - 8 * c)) and 255) / 255f - mean[c]) / std[c])
        fb.rewind()
        return OnnxTensor.createTensor(manager.environment, fb, longArrayOf(1, 3, n.toLong(), n.toLong())).use { t ->
            s.run(mapOf(s.inputInfo.keys.first() to t)).use { r ->
                // Erster Ausgang = Endergebnis (U²-Net liefert zusätzlich Zwischenstufen)
                val o = r[0] as OnnxTensor
                val b = o.floatBuffer
                val out = FloatArray(n * n) { b.get(it) }
                // Logits → Wahrscheinlichkeit (manche Exporte liefern sie schon)
                if (out.any { it < -0.01f || it > 1.01f }) for (i in out.indices) out[i] = 1f / (1f + exp(-out[i]))
                out
            }
        }
    }
}
