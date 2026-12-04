package de.photographics.core.ai

import de.photographics.core.editor.Upscaler
import de.photographics.core.gpu.Gles
import de.photographics.core.gpu.GpuNet
import de.photographics.core.image.TileGrid
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * KI-Hochskalierung auf der Grafikkarte ([GpuNet]) für Android und Linux. [open] legt auf dem
 * rechnenden Thread einen GL-Kontext ohne Fenster an (null = keiner verfügbar); er wird am Ende
 * wieder freigegeben. Wirft bei allem, was die Grafikkarte nicht kann – der Aufrufer nimmt dann
 * den Prozessor (ONNX Runtime).
 */
class GpuUpscaler(
    private val modelFile: File,
    private val open: () -> Pair<Gles, AutoCloseable>?,
    private val tile: Int = 512,
    private val overlap: Int = 24,
    private val onProgress: (Float) -> Unit = {},
) : Upscaler {
    /** Grafikkarte der letzten Rechnung (für Meldungen und Messungen). */
    var renderer: String? = null
        private set

    /** Reine Rechenzeit auf der Grafikkarte (mit Hoch- und Zurückladen) der letzten Rechnung, ns. */
    var gpuNanos = 0L
        private set

    override fun upscale(src: TileGrid, targetW: Int, targetH: Int): TileGrid {
        val graph = graphs.getOrPut(modelFile.canonicalPath) { OnnxGraph.load(modelFile) }
        gpuNanos = 0L
        val (gl, ctx) = open() ?: throw IOException("kein OpenGL-ES-3-Kontext")
        try {
            GpuNet(gl, graph).use { net ->
                renderer = net.renderer
                val tw = minOf(tile, src.width); val th = minOf(tile, src.height)
                val (ow, oh) = net.outputSize(tw, th)
                val scale = ow / tw
                if (scale < 1 || ow != tw * scale || oh != th * scale) throw IOException("Netz skaliert nicht ganzzahlig ($tw×$th → $ow×$oh)")
                val inBuf = ByteBuffer.allocateDirect(tw * th * 4).order(ByteOrder.nativeOrder())
                var outBuf = ByteBuffer.allocateDirect(4).order(ByteOrder.nativeOrder())
                return TiledUpscale.run(src, targetW, targetH, tile, overlap, onProgress) { px, w, h, dw, dh ->
                    if (outBuf.capacity() < dw * dh * 4) outBuf = ByteBuffer.allocateDirect(dw * dh * 4).order(ByteOrder.nativeOrder())
                    inBuf.clear()
                    for (i in 0 until w * h) {
                        val c = px[i]
                        inBuf.put((c shr 16).toByte()); inBuf.put((c shr 8).toByte()); inBuf.put(c.toByte()); inBuf.put(0)
                    }
                    val t0 = System.nanoTime()
                    net.run(inBuf, w, h, outBuf, dw, dh)
                    gpuNanos += System.nanoTime() - t0
                    IntArray(dw * dh) { i ->
                        val r = outBuf.get(i * 4).toInt() and 0xFF; val g = outBuf.get(i * 4 + 1).toInt() and 0xFF; val b = outBuf.get(i * 4 + 2).toInt() and 0xFF
                        (0xFF shl 24) or (r shl 16) or (g shl 8) or b
                    }
                }
            }
        } finally { runCatching { ctx.close() } }
    }

    companion object {
        /** Geladene Graphen (die Gewichte von x4plus sind 67 MB – nur einmal lesen). */
        private val graphs = java.util.Collections.synchronizedMap(object : LinkedHashMap<String, OnnxGraph>(4, 0.75f, true) {
            override fun removeEldestEntry(e: MutableMap.MutableEntry<String, OnnxGraph>?) = size > 1
        })

        /** Speicher freigeben (z. B. wenn Android knapp wird). */
        fun clearCache() = graphs.clear()

        /**
         * Kachelgröße und Überlappung je Modell (Eingabepixel). x4plus sieht weit über den Rand
         * (gemessen: Überlappung 24 → Nähte bis 17/255, 40 → 12, Mittel 0,2 → 0,1) und braucht je
         * Kachel viel Grafikspeicher (Zwischenergebnisse in vierfacher Größe, 64 Kanäle). Größere
         * Kacheln sind dort langsamer (RX 6750 XT: 384er 40 s, 256er 31 s für 3 MP – der Arbeitssatz
         * passt dann nicht mehr in den Cache).
         */
        fun tiling(model: AiModel, mobile: Boolean): Pair<Int, Int> = when (model) {
            AiModel.ESRGAN_PLUS -> (if (mobile) 192 else 256) to 32
            else -> (if (mobile) 384 else 512) to 24
        }

        /**
         * Für die Plattformen: auf der Grafikkarte hochskalieren und bei jedem Fehler (kein Treiber,
         * zu wenig Speicher, unbekannte Operation) null liefern – dann rechnet ONNX Runtime.
         */
        fun tryUpscale(
            model: AiModel, file: File?, mobile: Boolean, open: () -> Pair<Gles, AutoCloseable>?,
            src: TileGrid, targetW: Int, targetH: Int, onProgress: (Float) -> Unit,
        ): TileGrid? {
            if (file == null) return null
            val (tile, ov) = tiling(model, mobile)
            return try {
                val up = GpuUpscaler(file, open, tile, ov, onProgress)
                val t0 = System.nanoTime()
                up.upscale(src, targetW, targetH).also {
                    println("KI-Hochskalierung auf der Grafikkarte (${up.renderer}): ${src.width}×${src.height} → $targetW×$targetH in ${(System.nanoTime() - t0) / 1_000_000} ms")
                }
            } catch (t: Throwable) {
                if (t is OutOfMemoryError) clearCache()
                System.err.println("KI-Hochskalierung auf der Grafikkarte nicht möglich, der Prozessor übernimmt: $t")
                null
            }
        }
    }
}
