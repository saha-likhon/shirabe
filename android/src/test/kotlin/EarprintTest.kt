package app.bbmplay

import app.bbmplay.data.Earprint
import app.bbmplay.data.EarprintSignature
import org.junit.Assert.*
import org.junit.Test

/** Earprint: signature shape from raw PCM, and reading a saved answer. */
class EarprintTest {
    @Test fun signatureFromTone() {
        // Twelve seconds of a 440 Hz tone as 16 kHz 16-bit mono PCM.
        val pcm = ByteArray(16000 * 12 * 2)
        for (i in 0 until 16000 * 12) {
            val v = (kotlin.math.sin(2 * Math.PI * 440 * i / 16000.0) * 12000).toInt()
            pcm[i * 2] = (v and 0xff).toByte(); pcm[i * 2 + 1] = ((v ushr 8) and 0xff).toByte()
        }
        val sig = EarprintSignature.fromI16(pcm)
        assertTrue(sig.startsWith("data:audio/vnd.shazam.sig;base64,"))
        assertTrue(sig.length > 100)
    }

    @Test fun parsesAnswer() {
        val answer = """{"track":{"title":"Bhalobasha","subtitle":"Arijit Singh",
          "images":{"coverart":"https://example.com/a.jpg","coverarthq":"https://example.com/b.jpg"},
          "genres":{"primary":"Pop"},
          "sections":[{"type":"SONG","metadata":[{"title":"Album","text":"Prem"}]}],
          "hub":{"options":[{"type":"video","actions":[{"uri":"https://www.youtube.com/watch?v=abcDEF123_-"}]}]}}}"""
        val m = Earprint.parse(answer)
        assertNotNull(m)
        assertEquals("Bhalobasha", m!!.title)
        assertEquals("Arijit Singh", m.artist)
        assertEquals("Prem", m.album)
        assertEquals("https://example.com/b.jpg", m.art)
        assertEquals("abcDEF123_-", m.videoId)
    }

    @Test fun noTrackIsNoMatch() {
        assertNull(Earprint.parse("""{"matches":[]}"""))
        assertNull(Earprint.parse("not json"))
    }
}
