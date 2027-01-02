package app.bbmplay

import app.bbmplay.data.SongCache
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.file.Files

/** Cache retirement: files under a reader are never deleted, and a held key
 *  never gets a second live entry on the same .part. */
class SongCacheTest {
    private fun name(key: String) = java.security.MessageDigest.getInstance("SHA-1")
        .digest(key.toByteArray()).joinToString("") { "%02x".format(it) }.take(24)
    private fun cache(dir: File, limit: Long = 1L shl 28) =
        SongCache(dir, CoroutineScope(Dispatchers.IO)) { limit }
    private fun dir() = Files.createTempDirectory("shirabe-cache").toFile()
    private fun eventually(what: String, ok: () -> Boolean) {
        val until = System.currentTimeMillis() + 5_000
        while (!ok()) { if (System.currentTimeMillis() > until) fail(what); Thread.sleep(20) }
    }

    @Test fun forgetDefersDeletionUntilLastReaderDrops() {
        val d = dir(); val c = cache(d)
        val part = File(d, name("k1") + ".part").apply { writeBytes(ByteArray(1000)) }
        val have = File(d, name("k1") + ".have").apply { writeBytes(ByteArray(16)) }
        val e = c.get("k1", "http://127.0.0.1:1/x")
        e.hold()
        c.forget("k1")
        // Still held: files stay, and get() hands back the same entry, not a
        // second live one opening the same .part.
        assertTrue(part.exists()); assertTrue(have.exists())
        assertSame(e, c.get("k1", "http://127.0.0.1:1/y"))
        assertNull(c.finished("k1"))
        e.drop()
        eventually("retired files deleted after drop") { !part.exists() && !have.exists() }
        val fresh = c.get("k1", "http://127.0.0.1:1/z")
        assertNotSame(e, fresh)
        fresh.close()
    }

    @Test fun finishedFileIsHeldAgainstClearAndForgetWhilePlaying() {
        val d = dir(); val c = cache(d)
        val f = File(d, name("song:Best")).apply { writeBytes(ByteArray(5000)) }
        val other = File(d, name("other:Best")).apply { writeBytes(ByteArray(5000)) }
        assertEquals(f, c.finished("song:Best", holdMs = 400))
        c.clear()
        assertTrue("playing finished file survives clear", f.exists())
        assertFalse("unheld file cleared", other.exists())
        c.forget("song:Best")
        assertTrue("forget defers while the hold lasts", f.exists())
        eventually("deleted once the hold ends") { !f.exists() }
    }

    private fun sidecar(d: File, key: String, total: Long, vararg pieces: Int) {
        val have = java.util.BitSet().apply { pieces.forEach { set(it) } }
        File(d, name(key) + ".have").writeBytes(
            java.nio.ByteBuffer.allocate(8).putLong(total).array() + have.toByteArray())
    }

    @Test fun truncatedPartDoesNotClaimMissingPieces() {
        val d = dir(); val c = cache(d)
        // Sidecar claims both pieces, the .part was cut to 1000 bytes: the
        // claimed pieces must be dropped, not renamed as zero-filled complete.
        File(d, name("cut") + ".part").writeBytes(ByteArray(1000))
        sidecar(d, "cut", SongCache.PIECE * 2L, 0, 1)
        val e = c.get("cut", "http://127.0.0.1:1/x")
        assertFalse(e.complete); assertEquals(0L, e.got)
        assertNull(c.finished("cut"))
        e.close()
    }

    @Test fun truncatedFinishedFileResumesFromPieces() {
        val d = dir(); val c = cache(d)
        File(d, name("half")).writeBytes(ByteArray(1000)) // interrupted copy
        File(d, name("half") + ".part").writeBytes(ByteArray(5000) { 7 })
        sidecar(d, "half", 5000, 0)
        val first = c.finished("half")
        assertTrue("truncated finished file is not handed out", first == null || first.length() == 5000L)
        eventually("pieces renamed to a whole finished file") {
            c.finished("half", holdMs = 100)?.length() == 5000L
        }
    }

    @Test fun trimSkipsHeldFinishedAndActivePartFiles() {
        val d = dir(); val c = cache(d, limit = 10_000)
        val old = System.currentTimeMillis() - 100_000
        val held = File(d, name("held")).apply { writeBytes(ByteArray(6000)); setLastModified(old) }
        val victims = (1..5).map { i ->
            File(d, name("v$i")).apply { writeBytes(ByteArray(6000)); setLastModified(old + i * 1000) }
        }
        // An active fetch's .part/.have are never trimmed.
        val part = File(d, name("fetching") + ".part").apply { writeBytes(ByteArray(6000)); setLastModified(old) }
        val have = File(d, name("fetching") + ".have").apply { writeBytes(ByteArray(16)); setLastModified(old) }
        val fetching = c.get("fetching", "http://127.0.0.1:1/x"); fetching.hold()
        assertEquals(held, c.finished("held", holdMs = 60_000))
        c.trim()
        assertTrue("held finished file not trimmed", held.exists())
        assertTrue(part.exists()); assertTrue(have.exists())
        assertTrue("some unheld finished files trimmed", victims.any { !it.exists() })
        fetching.drop(); fetching.close()
    }
}
