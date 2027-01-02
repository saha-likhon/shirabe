package app.bbmplay.data

import kotlinx.coroutines.*
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.util.BitSet

/**
 * Songs on their way and songs already here. A song is fetched in pieces, first those that are played next, so that
 * skipping forward doesn't wait for what lies between. A finished one plays again without the network.
 */
class SongCache(private val dir: File, private val scope: CoroutineScope, private val limit: () -> Long) {
    companion object { const val PIECE = 256 * 1024 }
    private val open = HashMap<String, Entry>()
    init { dir.mkdirs() } // .part files stay: an interrupted download resumes from its saved pieces

    private fun name(key: String) = java.security.MessageDigest.getInstance("SHA-1").digest(key.toByteArray()).joinToString("") { "%02x".format(it) }.take(24)
    private fun filesOf(key: String) = listOf(File(dir, name(key)), File(dir, name(key) + ".part"), File(dir, name(key) + ".have"))
    /** Caller holds [open]. A retired entry's files go only once its last reader
     *  has dropped it; until then it stays the one live entry for its key, so no
     *  second entry ever opens the same .part beside a reader. */
    private fun completeRetirement(e: Entry): Boolean {
        if (!e.finishDelete()) return false
        if (open[e.key] === e) open.remove(e.key)
        return true
    }
    /** The finished song under [key], if it is here. The caller plays the file
     *  itself, outside an entry, so the entry is held for [holdMs] (the song's
     *  length, from the caller): clear, trim and forget cannot delete the file
     *  from under the player, and a forget during the hold deletes it at the end. */
    fun finished(key: String, holdMs: Long = 2 * 3_600_000L): File? = synchronized(open) {
        val f = File(dir, name(key)).takeIf { it.length() > 0 } ?: return@synchronized null
        val e = open[key] ?: Entry(key, "", emptyMap()).also { open[key] = it }
        // Entry init may have dropped a truncated finished file to resume its
        // pieces; never hand that path out as a complete song.
        if (e.retired || !e.complete || f.length() <= 0 || (e.length > 0 && f.length() != e.length)) return@synchronized null
        e.hold(); e.touched = System.currentTimeMillis()
        scope.launch { delay(holdMs.coerceIn(0, 12 * 3_600_000L)); e.drop() }
        f.also { it.setLastModified(System.currentTimeMillis()) }
    }
    /** Drop a finished/part entry so a retry cannot replay stale bytes. A held
     *  entry is retired, not deleted: its files go when the last reader drops it. */
    fun forget(key: String) { synchronized(open) {
        val e = open[key]
        if (e == null) filesOf(key).forEach { it.delete() }
        else { e.retire(); completeRetirement(e) }
    } }
    val size: Long get() = dir.listFiles()?.sumOf { it.length() } ?: 0
    /** What is being heard or downloaded right now stays; the rest is retired. */
    fun clear() { val kept = synchronized(open) {
        open.values.toList().forEach { e -> if (!e.held) { e.retire(); completeRetirement(e) } }
        open.keys.mapTo(HashSet()) { name(it) }
    }; dir.listFiles()?.forEach { if (it.name.removeSuffix(".part").removeSuffix(".have") !in kept) it.delete() } }
    internal fun trim() {
        val all = dir.listFiles() ?: return
        // Only finished songs are ever trimmed; a .part/.have belongs to a fetch
        // still arriving (or one that will resume) and is never taken here.
        val files = all.filter { !it.name.endsWith(".part") && !it.name.endsWith(".have") }.sortedBy { it.lastModified() }
        var over = all.sumOf { it.length() } - limit()
        if (over <= 0) return
        synchronized(open) {
            val active = open.values.associateBy { name(it.key) }
            for (f in files.dropLast(3)) {
                if (over <= 0) break
                val entry = active[f.name]
                val bytes = f.length()
                if (entry != null) {
                    if (entry.held || !entry.complete || entry.retired) continue
                    entry.retire()
                    if (completeRetirement(entry)) over -= bytes
                } else if (f.delete()) over -= bytes
            }
        }
    }

    fun get(key: String, url: String, headers: Map<String, String> = emptyMap()): Entry = synchronized(open) {
        open.values.filter { it.idle && !it.retired }.sortedBy { it.touched }.dropLast(4).forEach { it.close(); open.remove(it.key) }
        val old = open[key]
        if (old != null) {
            // Held — even retired or failed — it is the only live entry for this
            // key; a fresh one would open the same .part beside its reader.
            if (old.held) return@synchronized old.also { it.touched = System.currentTimeMillis() }
            if (old.retired) completeRetirement(old)
            else if (old.usable) return@synchronized old.also { it.touched = System.currentTimeMillis() }
            else { old.close(); open.remove(key) }
        }
        Entry(key, url, headers).also { open[key] = it }
    }

    inner class Entry(val key: String, private val url: String, private val headers: Map<String, String>) {
        private val done = File(dir, name(key)); private val part = File(dir, name(key) + ".part"); private val sidecar = File(dir, name(key) + ".have")
        private val lock = Object(); private val have = BitSet()
        private var file: RandomAccessFile? = null; private var pieces = -1; private var want = 0; private var readers = 0; private var closed = false
        @Volatile var retired = false; private set
        private var deleted = false
        @Volatile var length = -1L; private set
        @Volatile var error: IOException? = null; private set
        @Volatile var touched = System.currentTimeMillis()
        /** Bytes that are here. */
        val got: Long get() = synchronized(lock) { if (length <= 0) 0 else minOf(length, have.cardinality().toLong() * PIECE) }
        /** While this is set nothing more is fetched; what is here stays. */
        @Volatile var halted = false
        val usable: Boolean get() = synchronized(lock) { !closed && error == null }
        val held: Boolean get() = synchronized(lock) { readers > 0 }
        val idle: Boolean get() = synchronized(lock) { readers == 0 && (complete || System.currentTimeMillis() - touched > 30_000) }
        val complete: Boolean get() = synchronized(lock) { pieces >= 0 && have.cardinality() == pieces }
        /** How far it can play on from [from] without the network, in bytes. */
        fun readyFrom(from: Long): Long = synchronized(lock) { if (pieces < 0) 0 else minOf(length, have.nextClearBit((from / PIECE).toInt()).toLong() * PIECE) }
        private val job: Job

        init {
            // Resume: a previous run may have left pieces plus a sidecar
            // (total length + which pieces are here). A size change on the
            // next response still fails loudly in piece(), never mixes bytes.
            val saved = runCatching {
                val b = sidecar.readBytes(); if (b.size < 8) null else {
                    val total = java.nio.ByteBuffer.wrap(b, 0, 8).long
                    if (total <= 0 || total > Int.MAX_VALUE.toLong() * PIECE) null else total to BitSet.valueOf(b.copyOfRange(8, b.size))
                }
            }.getOrNull()
            // A finished file the sidecar disagrees with is an interrupted
            // copy, not a song: drop it and resume the pieces instead.
            if (done.length() > 0 && (saved == null || saved.first == done.length())) { length = done.length(); pieces = count(length); have.set(0, pieces); if (saved != null) sidecar.delete(); file = RandomAccessFile(done, "r"); job = Job().apply { complete() } }
            else {
                if (done.exists()) done.delete()
                val resume = saved?.takeIf { part.exists() }
                if (resume != null) { length = resume.first; pieces = count(resume.first); have.or(resume.second); if (have.length() > pieces) have.clear(pieces, have.length()) }
                file = RandomAccessFile(part, "rw").apply {
                    if (resume == null) setLength(0)
                    else {
                        // The sidecar may claim pieces a truncated .part no
                        // longer holds; fetching the rest around them would
                        // rename a zero-filled hole as a complete song.
                        if (length() > resume.first) setLength(resume.first)
                        val onDisk = length()
                        for (i in 0 until pieces) if (have[i] && minOf(resume.first, (i + 1L) * PIECE) > onDisk) have.clear(i)
                    }
                }
                job = scope.launch(Dispatchers.IO) {
                    try { fetch() }
                    catch (e: CancellationException) { throw e }
                    catch (e: Exception) {
                        synchronized(lock) { error = e as? IOException ?: IOException("Unable to cache this track", e); lock.notifyAll() }
                    }
                }
            }
        }
        private fun count(l: Long) = ((l + PIECE - 1) / PIECE).toInt()
        /** Caller holds [lock]. */
        private fun saveSidecar() { if (length > 0) runCatching { sidecar.writeBytes(java.nio.ByteBuffer.allocate(8).putLong(length).array() + have.toByteArray()) } }

        /** Every claimed piece is really on disk. A .part cut short under its
         *  sidecar loses the pieces past the cut, so they are fetched again
         *  instead of the hole being renamed as a complete, zero-filled song. */
        private fun wholeOnDisk(): Boolean = synchronized(lock) {
            if (closed) return@synchronized true
            if (length <= 0) return@synchronized false
            val onDisk = runCatching { file?.length() ?: 0L }.getOrDefault(0L)
            if (onDisk > length) runCatching { file?.setLength(length) }
            if (onDisk >= length) return@synchronized true
            for (i in 0 until pieces) if (have[i] && minOf(length, (i + 1L) * PIECE) > onDisk) have.clear(i)
            saveSidecar(); false
        }

        private suspend fun fetch() {
            var fails = 0
            while (currentCoroutineContext().isActive) {
                if (halted) { delay(150); continue }
                val i = synchronized(lock) { if (pieces < 0) 0 else { var n = have.nextClearBit(want); if (n >= pieces) n = have.nextClearBit(0); if (n >= pieces) -1 else n } }
                if (i < 0) { if (wholeOnDisk()) break else continue }
                // Several pieces in one go while they are missing in a row.
                val span = synchronized(lock) { if (pieces < 0) 2 else { val e = have.nextSetBit(i).let { if (it < 0) pieces else it }; (e - i).coerceIn(1, 4) } }
                try { piece(i, span); fails = 0 } catch (e: CancellationException) { throw e } catch (e: IOException) {
                    if (++fails >= 4 || (e as? HttpError)?.code in listOf(401, 403, 404, 410, 429)) { synchronized(lock) { error = e; lock.notifyAll() }; return }
                    delay(400L * fails * fails)
                }
            }
            // Windows lets no one rename a file that is open: it is closed, put in its place and opened again. Whoever reads waits at the lock for that moment.
            synchronized(lock) { if (!closed) { file?.close(); try { if (!part.renameTo(done)) { part.copyTo(done, true); part.delete() }; if (done.length() != length) throw IOException("The song arrived incomplete"); sidecar.delete() } catch (e: IOException) { done.delete(); error = e }; file = RandomAccessFile(if (done.exists()) done else part, "r"); lock.notifyAll() } }
            trim()
        }
        // Some servers cap ranges below PIECE. Only release a piece to readers
        // once its last byte has arrived, even across several short responses.
        private var partialEnd = 0L
        private suspend fun piece(i: Int, span: Int) = runInterruptible(Dispatchers.IO) {
            val base = i.toLong() * PIECE
            val from = if (partialEnd in base until base + PIECE) partialEnd else base
            val req = Request.Builder().url(url).header("User-Agent", Net.BROWSER).apply { headers.forEach { (k, v) -> header(k, v) } }.header("Range", "bytes=$from-${base + span.toLong() * PIECE - 1}").build()
            Net.media.newCall(req).execute().use { r ->
                if (!r.isSuccessful) throw HttpError(r.code, url)
                val whole = r.code == 200
                val range = r.header("Content-Range").orEmpty().substringAfter("bytes ", "")
                val total = if (whole) r.body.contentLength() else range.substringAfter('/').toLongOrNull() ?: -1L
                if (total <= 0 || total > Int.MAX_VALUE.toLong() * PIECE) throw IOException("Invalid song size")
                val last = if (whole) total - 1 else range.substringAfter('-').substringBefore('/').toLongOrNull() ?: -1L
                if (!whole && (r.code != 206 || range.substringBefore('-').toLongOrNull() != from || last !in from until total))
                    throw IOException("Unexpected audio range")
                synchronized(lock) {
                    if (length >= 0 && length != total) throw IOException("The song size changed during transfer")
                    pieces = count(total)
                    length = total
                    saveSidecar()
                    lock.notifyAll()
                }
                val input = r.body.byteStream(); val buf = ByteArray(PIECE)
                var offset = if (whole) 0L else from
                while (offset <= last) {
                    // Halted (Wi-Fi-only download on mobile data): stop between
                    // pieces, not after the whole span; partialEnd resumes it.
                    if (halted) return@runInterruptible
                    val at = (offset / PIECE).toInt()
                    val pieceEnd = minOf(total, (at + 1L) * PIECE)
                    val need = (minOf(pieceEnd, last + 1) - offset).toInt(); var n = 0
                    while (n < need) { val k = input.read(buf, n, need - n); if (k < 0) throw IOException("The line dropped"); n += k }
                    synchronized(lock) {
                        if (closed) return@runInterruptible
                        file!!.seek(offset)
                        file!!.write(buf, 0, need)
                        offset += need
                        partialEnd = offset
                        // On disk before the sidecar claims it, so a crash
                        // cannot leave a claimed piece of zeros behind.
                        if (offset == pieceEnd) { file!!.fd.sync(); have.set(at); saveSidecar(); lock.notifyAll() }
                    }
                    // The listener jumped somewhere else: go there first.
                    if (!whole && synchronized(lock) { want !in i..at + 4 && !have[want] }) return@runInterruptible
                }
            }
        }
        /** Waits until the song's size is known. */
        fun size(): Long { synchronized(lock) { val until = System.currentTimeMillis() + 25_000; while (length < 0 && error == null && !closed) { val w = until - System.currentTimeMillis(); if (w <= 0) throw IOException("No answer"); lock.wait(w) }; if (length < 0) error?.let { throw it }; return length } }
        /** Reads up to [n] bytes at [at], waiting for them; -1 at the end. */
        fun read(at: Long, b: ByteArray, off: Int, n: Int): Int {
            if (size() <= at) return -1
            synchronized(lock) {
                touched = System.currentTimeMillis(); val i = (at / PIECE).toInt(); want = i
                val until = System.currentTimeMillis() + 30_000
                while (!have[i]) { error?.let { throw it }; if (closed) throw IOException("Closed"); val w = until - System.currentTimeMillis(); if (w <= 0) throw IOException("The network is too slow"); lock.wait(w) }
                val end = minOf(length, have.nextClearBit(i).toLong() * PIECE); val k = minOf(n.toLong(), end - at).toInt()
                file!!.seek(at); file!!.readFully(b, off, k); return k
            }
        }
        fun hold() = synchronized(lock) { readers++; touched = System.currentTimeMillis() }
        fun drop() {
            val last = synchronized(lock) { if (readers > 0) readers--; touched = System.currentTimeMillis(); retired && readers == 0 }
            // Outside [lock]: retirement takes [open] first, as everywhere else.
            if (last) synchronized(open) { completeRetirement(this) }
        }
        /** No more fetching or reading; the files go when the last reader drops. */
        fun retire() { job.cancel(); synchronized(lock) { retired = true; closed = true; lock.notifyAll() } }
        /** Deletes the files if retired and unread. Caller holds [open]. */
        fun finishDelete(): Boolean = synchronized(lock) {
            if (!retired || readers > 0 || deleted) return@synchronized false
            deleted = true; closed = true; runCatching { file?.close() }; file = null
            done.delete(); part.delete(); sidecar.delete(); lock.notifyAll(); true
        }
        /** Waits for the whole song. */
        suspend fun whole(progress: (Float) -> Unit): File { while (!complete || length <= 0 || done.length() != length) { if (synchronized(lock) { closed }) throw IOException("Download closed"); error?.let { throw it }; progress(synchronized(lock) { if (pieces <= 0) 0f else have.cardinality().toFloat() / pieces }); delay(200) }; return done }
        fun close() { job.cancel(); synchronized(lock) { if (closed) return; closed = true; saveSidecar(); runCatching { file?.close() }; lock.notifyAll() } } // part + sidecar stay, so the next try resumes
    }
}
