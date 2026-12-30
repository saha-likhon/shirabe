package com.sahalikhon.shirabe

import com.sahalikhon.shirabe.player.AndroidFftBands
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AndroidFftBandsTest {
    @Test
    fun silenceIsFlat() {
        val out = FloatArray(32) { 1f }
        AndroidFftBands.compute(ByteArray(1024), 44_100_000, out)
        out.forEach { assertEquals(0f, it, 0.001f) }
    }

    @Test
    fun bassBinDrivesBassBandNotTreble() {
        val fft = ByteArray(1024)
        // ~60 Hz at 44.1 kHz / 1024 capture = bin 1-2; use bin 2.
        fft[4] = 100
        fft[5] = 60
        val out = FloatArray(32)
        AndroidFftBands.compute(fft, 44_100_000, out)
        assertTrue("bass band rises", out.max() > 0.5f)
        assertTrue("treble stays quiet", out[31] < 0.05f)
    }

    @Test
    fun badInputNeverCrashes() {
        val out = FloatArray(32)
        AndroidFftBands.compute(ByteArray(0), 0, out)
        AndroidFftBands.compute(ByteArray(7), -1, out)
        out.forEach { assertTrue(it in 0f..1f) }
    }
}
