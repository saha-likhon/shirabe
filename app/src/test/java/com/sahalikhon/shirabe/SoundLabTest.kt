package com.sahalikhon.shirabe

import com.sahalikhon.shirabe.data.AutoEq
import com.sahalikhon.shirabe.data.LocalAudioInfo
import com.sahalikhon.shirabe.player.PeqBand
import com.sahalikhon.shirabe.player.parseAutoEqProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SoundLabTest {
    @Test fun peqBandRoundTrip() {
        val bands = listOf(
            PeqBand("LSC", 105f, 4.5f, 0.70f),
            PeqBand("PK", 1000f, -2f, 1.25f),
        )
        assertEquals(bands, PeqBand.parse(PeqBand.serializeAll(bands)))
    }

    @Test fun autoEqProfileParses() {
        val serialized = AutoEq.serializeParametricEq(
            """
            Preamp: -6.1 dB
            Filter 1: ON LSC Fc 105 Hz Gain 6.4 dB Q 0.70
            Filter 2: ON PK Fc 8800 Hz Gain 5.1 dB Q 1.42
            """.trimIndent(),
        )
        assertEquals("-6.1|LSC:105:6.4:0.70;PK:8800:5.1:1.42", serialized)
        val (preamp, filters) = parseAutoEqProfile(serialized!!)
        assertEquals(-6.1f, preamp, 0.001f)
        assertEquals(2, filters.size)
        assertEquals("LSC", filters[0].type)
    }

    @Test fun flacStreamInfoParses() {
        val bytes = ByteArray(42)
        "fLaC".toByteArray().copyInto(bytes)
        bytes[7] = 34 // STREAMINFO block length
        val packed = (96000L shl 44) or (1L shl 41) or (23L shl 36)
        for (i in 0 until 8) {
            bytes[18 + i] = (packed shr (56 - i * 8)).toByte()
        }
        assertEquals(Triple(24, 96000, 2), LocalAudioInfo.parseFlacStreamInfo(bytes))
        assertNull(LocalAudioInfo.parseFlacStreamInfo(ByteArray(42)))
    }

    @Test fun losslessFormats() {
        assertEquals(true, LocalAudioInfo.isLosslessFormat("FLAC"))
        assertEquals(false, LocalAudioInfo.isLosslessFormat("MP3"))
        assertEquals("FLAC", LocalAudioInfo.codecForMime("audio/flac", "song.flac"))
    }
}
