package de.photographics.core.render

import de.photographics.core.doc.LayerEffects
import de.photographics.core.psd.PsdEffects
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EffectNoiseTest {
    @Test fun noiseIsStableAcrossTilesAndOnlyLowersOpacity() {
        val w = 64; val h = 32
        val full = FloatArray(w * h) { 0.8f }
        Effects.noise(full, w, h, 0.5, 100, 200, 1, 11)
        // dieselben Pixel als zwei Kacheln gerechnet
        val left = FloatArray(32 * h) { 0.8f }; Effects.noise(left, 32, h, 0.5, 100, 200, 1, 11)
        val right = FloatArray(32 * h) { 0.8f }; Effects.noise(right, 32, h, 0.5, 132, 200, 1, 11)
        for (y in 0 until h) for (x in 0 until w) {
            val v = if (x < 32) left[y * 32 + x] else right[y * 32 + x - 32]
            assertEquals(full[y * w + x], v, 0f)
        }
        assertTrue(full.all { it in 0.4f..0.8f })
        val mean = full.average()
        assertEquals(0.8 * (1 - 0.25), mean, 0.02) // Mittel: Deckung × (1 − Stärke/2)
    }

    @Test fun noiseSurvivesWriteAndRead() {
        val fx = LayerEffects(dropShadows = listOf(LayerEffects.Shadow(0, 0.6f, BlendMode.NORMAL, 90.0, true, 6.0, 0.0, 6.0, noise = 0.14)),
            outerGlow = LayerEffects.Glow(0xFFFFBE, 0.75f, BlendMode.SCREEN, 0.0, 5.0, noise = 0.3))
        val back = PsdEffects.parse(listOf(PsdEffects.toBlock(fx)))!!
        assertEquals(0.14, back.dropShadows.single().noise, 1e-6)
        assertEquals(0.3, back.outerGlow!!.noise, 1e-6)
    }
}
