package com.sahalikhon.shirabe

import com.sahalikhon.shirabe.player.VisualizerBandMap
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Symmetric eye-like visualizer mapping (Saha, 2026-12-29):
 * vocal/mid centre, higher tones outward, bass at far edges,
 * exact left/right mirror.
 */
class VisualizerBandMapTest {

    private val bars = 32

    @Test
    fun mirrorIsExact() {
        for (i in 0 until bars) {
            assertEquals(
                "display $i must mirror display ${bars - 1 - i}",
                VisualizerBandMap.sourceBandForDisplay(i, bars),
                VisualizerBandMap.sourceBandForDisplay(bars - 1 - i, bars),
            )
            assertEquals(
                VisualizerBandMap.distanceFromCenter(i, bars),
                VisualizerBandMap.distanceFromCenter(bars - 1 - i, bars),
            )
        }
    }

    @Test
    fun centerIsVocalMidBand() {
        // Centre pair = bands 15 (~500 Hz) in the log 40Hz..12kHz
        // layout: voice/pitch energy drives the centre beams.
        assertEquals(15, VisualizerBandMap.sourceBandForDisplay(15, bars))
        assertEquals(15, VisualizerBandMap.sourceBandForDisplay(16, bars))
        assertTrue(VisualizerBandMap.isVocalCenter(15, bars))
        assertTrue(VisualizerBandMap.isVocalCenter(16, bars))
    }

    @Test
    fun bassAtFarEdges() {
        // Outermost bars = sub-bass/bass bands on BOTH sides.
        assertEquals(2, VisualizerBandMap.sourceBandForDisplay(0, bars))
        assertEquals(2, VisualizerBandMap.sourceBandForDisplay(31, bars))
        assertEquals(5, VisualizerBandMap.sourceBandForDisplay(1, bars))
        assertEquals(5, VisualizerBandMap.sourceBandForDisplay(30, bars))
        assertTrue(VisualizerBandMap.isBassEdge(0, bars))
        assertTrue(VisualizerBandMap.isBassEdge(31, bars))
    }

    @Test
    fun tonesRiseMovingOutwardThenBass() {
        // From centre outward the source band rises (higher tones)
        // until the last steps drop to low-mid/bass/sub-bass.
        val outward = (0..15).map { VisualizerBandMap.CENTER_OUT_BANDS[it] }
        for (i in 0 until 11) {
            assertTrue(
                "band must rise outward at step $i",
                outward[i + 1] > outward[i],
            )
        }
        assertTrue(outward[12] < outward[11])
        assertTrue(outward[15] < outward[14])
        assertTrue(outward[15] < outward[13])
    }

    @Test
    fun mapLevelsPutsBassOnEdgesAndVoiceInCenter() {
        val raw = FloatArray(bars)
        raw[2] = 1f // sub-bass hit only
        val out = FloatArray(bars)
        VisualizerBandMap.mapLevels(raw, out)
        assertTrue("left edge pulses", out[0] > 0.5f)
        assertTrue("right edge pulses", out[31] > 0.5f)
        assertTrue("centre stays quiet", out[15] < 0.05f)
        assertEquals(out[0], out[31], 0.0001f)

        raw.fill(0f)
        raw[15] = 1f // vocal/mid only
        VisualizerBandMap.mapLevels(raw, out)
        assertTrue("centre beams rise", out[15] > 0.5f)
        assertTrue("centre beams rise", out[16] > 0.5f)
        assertTrue("edges stay quiet", out[0] < 0.05f)
        assertTrue("edges stay quiet", out[31] < 0.05f)
    }
}
