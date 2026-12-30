package com.sahalikhon.shirabe.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.sahalikhon.shirabe.data.db.ShirabeDb
import com.sahalikhon.shirabe.data.db.SongEntity
import com.sahalikhon.shirabe.data.innertube.InnerTube
import com.sahalikhon.shirabe.data.innertube.StreamResult
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.delay

/**
 * Offline downloads: audio files in app-private storage, progress exposed
 * as a StateFlow for the Downloads screen. Pause stops the transfer and
 * keeps the partial file; starting again resumes with an HTTP Range
 * request when the server allows it.
 *
 * v1.1 additions:
 * - A foreground [DownloadService] runs while a transfer is actually
 *   moving, so backgrounding the app does not kill downloads.
 * - Pending downloads persist to filesDir/pending_downloads.json, so
 *   [resumePending] can restart them after process death (call it once
 *   on app launch). Entries are removed on success, failure, pause,
 *   cancel and delete — pause/cancel are user intent and must not
 *   auto-resume.
 * - A `<song>.audio.meta` sidecar records the partial file's total
 *   size. If a resume finds the server total has changed (different
 *   encode/format), it restarts from zero instead of splicing the tail
 *   of one format onto the head of another.
 * - When InnerTube cannot resolve a downloadable stream (null/HLS),
 *   JioSaavn is tried as a fallback if the user enabled it.
 */
object DownloadManager {

    data class Progress(
        val songId: String,
        val percent: Int,
        val state: String, // "Downloading", "Paused", "Failed"
        val title: String = "",
    )

    private val _progress = MutableStateFlow<Map<String, Progress>>(emptyMap())
    val progress: StateFlow<Map<String, Progress>> = _progress.asStateFlow()

    /** Guards jobs/paused/cancelled/active: pause, cancel, queue and
     *  UI calls arrive on different threads and must agree. */
    private val registryLock = Any()
    private val jobs = mutableMapOf<String, Job>()
    private val paused = mutableSetOf<String>()
    /** Cancelled in this process: a queued/retry/resume call must
     *  not resurrect the song; only an explicit new download (or a
     *  fresh album/playlist Download action) clears this. */
    private val cancelled = mutableSetOf<String>()
    private val active =
        mutableMapOf<String, kotlinx.coroutines.Deferred<Boolean>>()

    fun isPausedOrCancelled(songId: String): Boolean =
        synchronized(registryLock) { songId in paused || songId in cancelled }

    /** A fresh user Download-all/album action may retry songs that
     *  were paused/cancelled in an earlier queue. Called once at
     *  queue start, never by the retry pass. */
    fun prepareQueue(songs: List<Song>) {
        synchronized(registryLock) {
            songs.forEach { paused.remove(it.id); cancelled.remove(it.id) }
        }
    }
    // Short read timeout: a throttled/stalled googlevideo drip must
    // fail fast so the retry loop can re-resolve and resume, instead
    // of sitting at 1% forever (Saha phone bug, Dec 28).
    private val http = OkHttpClient.Builder().dns(DohDns)
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    /**
     * App context captured by [download]/[resumePending]: [pause] has
     * no Context of its own but must clear the pending entry.
     */
    @Volatile private var appContext: Context? = null

    // For Wi-Fi-waiting downloads: remembered so a connectivity
    // callback can resume them without the UI being alive.
    @Volatile private var resumeInnerTube: InnerTube? = null
    @Volatile private var resumeSettings: Settings? = null
    @Volatile private var connectivityCallbackRegistered = false
    private val resumeScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Guards pending_downloads.json read-modify-write cycles. */
    private val pendingLock = Any()

    private fun dir(context: Context): File =
        File(context.filesDir, "downloads").apply { mkdirs() }

    private fun fileFor(context: Context, songId: String): File =
        // Song ids come from links/search: never let one escape downloads/.
        File(dir(context), songId.replace(Regex("[^A-Za-z0-9_-]"), "_") + ".audio")

    /** Sidecar holding the partial file's expected total byte count. */
    private fun metaFor(context: Context, songId: String): File =
        File(dir(context), fileFor(context, songId).name + ".meta")

    fun storageUsed(context: Context): Long =
        dir(context).listFiles()?.sumOf { it.length() } ?: 0L

    /**
     * Public entry: runs the transfer in the manager's own scope so
     * leaving the Tools/Search screen (rememberCoroutineScope
     * cancellation) cannot kill a download mid-flight. Pause still
     * cancels the registered internal job.
     */
    suspend fun download(
        context: Context,
        song: Song,
        innerTube: InnerTube,
        settings: Settings,
        userInitiated: Boolean = false,
    ): Boolean {
        // Atomic claim: duplicate calls join the same transfer
        // instead of racing the same file or reporting failure.
        val deferred = synchronized(registryLock) {
            if (userInitiated) {
                paused.remove(song.id)
                cancelled.remove(song.id)
            } else if (song.id in paused || song.id in cancelled) {
                // Settle a stale Queued row instead of leaving it
                // spinning forever with no job behind it.
                if (song.id in paused) {
                    setProgress(
                        song.id,
                        _progress.value[song.id]?.percent ?: 0,
                        "Paused",
                        song.title,
                    )
                } else {
                    _progress.update { it - song.id }
                }
                return false
            }
            active[song.id] ?: resumeScope.async {
                downloadInternal(context, song, innerTube, settings)
            }.also { created ->
                active[song.id] = created
                created.invokeOnCompletion {
                    synchronized(registryLock) {
                        if (active[song.id] === created) {
                            active.remove(song.id)
                        }
                    }
                }
            }
        }
        return try {
            deferred.await()
        } catch (e: CancellationException) {
            // Pause/cancel of THIS song is a normal false result,
            // never a queue-aborting exception. Only propagate when
            // the calling coroutine itself was cancelled.
            if (isPausedOrCancelled(song.id) ||
                currentCoroutineContext()[Job]?.isActive == true
            ) {
                false
            } else {
                throw e
            }
        }
    }

    private suspend fun downloadInternal(
        context: Context,
        song: Song,
        innerTube: InnerTube,
        settings: Settings,
    ): Boolean {
        appContext = context.applicationContext
        if (isPausedOrCancelled(song.id)) {
            if (synchronized(registryLock) { song.id in paused }) {
                setProgress(
                    song.id,
                    _progress.value[song.id]?.percent ?: 0,
                    "Paused",
                    song.title,
                )
            } else {
                _progress.update { it - song.id }
            }
            return false
        }
        val dao0 = ShirabeDb.get(context).dao()
        val existingPath = runCatching { dao0.song(song.id)?.downloadPath }.getOrNull()
        if (!existingPath.isNullOrBlank() && java.io.File(existingPath).exists()) {
            _progress.update { it - song.id }
            withContext(Dispatchers.IO) { removePending(context, song.id) }
            return true
        }
        val prefs = runCatching { settings.current() }.getOrNull()
        resumeInnerTube = innerTube
        resumeSettings = settings
        // Persist BEFORE the Wi-Fi check: a waiting download must
        // survive process death and resume on Wi-Fi / next launch,
        // not vanish because it never got past the gate.
        withContext(Dispatchers.IO) { addPending(context, song) }
        if (prefs?.wifiOnlyDownloads == true && !isWifi(context)) {
            setProgress(song.id, 0, "Waiting for Wi-Fi", song.title)
            ensureConnectivityResume(context)
            return false
        }
        val job = currentCoroutineContext()[Job]
        if (job != null) synchronized(registryLock) { jobs[song.id] = job }
        if (isPausedOrCancelled(song.id)) {
            // Paused/cancelled while waiting at the Wi-Fi gate.
            if (job != null) {
                synchronized(registryLock) { jobs.remove(song.id, job) }
            }
            if (synchronized(registryLock) { song.id in paused }) {
                setProgress(
                    song.id,
                    _progress.value[song.id]?.percent ?: 0,
                    "Paused",
                    song.title,
                )
            } else {
                _progress.update { it - song.id }
            }
            return false
        }
        return try {
            // Up to 3 attempts: googlevideo URLs expire / get
            // throttled; a stall or 403 re-resolves a fresh URL and
            // resumes from the partial file instead of dying at 1%.
            var ok = false
            var lastError = "network error"
            val excludedClients = mutableSetOf<String>()
            for (attempt in 1..5) {
                if (isPausedOrCancelled(song.id)) break
                if (attempt > 1) {
                    innerTube.invalidateStream(song.id)
                    setProgress(
                        song.id,
                        _progress.value[song.id]?.percent ?: 0,
                        "Downloading",
                        song.title,
                    )
                    delay(1500L * attempt)
                }
                setProgress(
                    song.id,
                    _progress.value[song.id]?.percent ?: 0,
                    "Downloading",
                    song.title,
                )
                // Subsonic/Archive songs carry a direct URL.
                val directUrl = if (song.isDirectStream) {
                    DirectStreams.streamUrl(song, settings)
                } else {
                    null
                }
                val stream = try {
                    if (directUrl != null) {
                        null
                    } else {
                        resolveDownloadStream(innerTube, song.id, excludedClients)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    lastError = e.message ?: "stream lookup failed"
                    null
                }
                val hls = stream != null && (stream.url.contains(".m3u8") ||
                    stream.mimeType?.contains("mpegURL") == true)
                val url: String?
                val userAgent: String
                if (directUrl != null) {
                    url = directUrl
                    userAgent = "Mozilla/5.0"
                } else if (stream != null && !hls) {
                    url = stream.url
                    userAgent = stream.userAgent
                } else if (prefs?.jioSaavnFallback ?: true) {
                    url = runCatching { JioSaavn.streamUrl(song) }.getOrNull()
                        ?.takeUnless { it.contains(".m3u8") }
                    userAgent = "Mozilla/5.0"
                } else {
                    url = null
                    userAgent = ""
                }
                if (url == null || !url.startsWith("https://")) {
                    lastError = "no downloadable stream"
                    continue
                }
                val target = fileFor(context, song.id)
                val existing = if (target.exists()) target.length() else 0L
                setProgress(
                    song.id,
                    _progress.value[song.id]?.percent ?: 0,
                    "Downloading",
                    song.title,
                )
                DownloadService.start(context)
                val usedClient = stream?.clientName.orEmpty()
                ok = try {
                    withContext(Dispatchers.IO) {
                        transfer(context, song.id, url, target, existing, userAgent) { percent ->
                            setProgress(song.id, percent, "Downloading")
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    lastError = e.message ?: "transfer failed"
                    // 403/410 from this client: never ask it again
                    // in this download; re-resolve via next client.
                    if (usedClient.isNotBlank() &&
                        (lastError.contains("403") ||
                            lastError.contains("410") ||
                            lastError.contains("expired"))
                    ) {
                        excludedClients += usedClient
                    }
                    false
                }
                if (ok) break
                if (lastError == "network error") {
                    lastError = "connection stalled or was refused"
                }
            }
            val target = fileFor(context, song.id)
            if (ok) {
                // Cover + lyrics into the file (or sidecars).
                // Best-effort: a tagging failure never fails the
                // download itself.
                runCatching { embedDownloadTags(context, song, target) }
                val dao = ShirabeDb.get(context).dao()
                dao.insertSong(SongEntity.from(song))
                dao.song(song.id)?.let { entity ->
                    dao.updateSong(
                        entity.copy(
                            downloadPath = target.absolutePath,
                            downloadedAt = System.currentTimeMillis(),
                        ),
                    )
                }
                runCatching { metaFor(context, song.id).delete() }
                removePendingIfOwner(context, song.id, job)
                _progress.update { it - song.id }
            } else if (isPausedOrCancelled(song.id)) {
                // Pending entry already removed by pause()/cancel().
                if (synchronized(registryLock) { song.id in paused }) {
                    setProgress(song.id, _progress.value[song.id]?.percent ?: 0, "Paused")
                } else {
                    runCatching { target.delete() }
                    runCatching { metaFor(context, song.id).delete() }
                    _progress.update { it - song.id }
                }
            } else {
                setProgress(
                    song.id,
                    _progress.value[song.id]?.percent ?: 0,
                    "Failed: $lastError",
                )
                removePendingIfOwner(context, song.id, job)
            }
            ok
        } catch (e: CancellationException) {
            if (isPausedOrCancelled(song.id)) {
                // Pause/cancel are implemented as cancellation and
                // are authoritative: pause keeps the partial file,
                // cancel deletes it (again here, after the writer
                // has unwound, so it cannot reappear).
                if (synchronized(registryLock) { song.id in paused }) {
                    setProgress(song.id, _progress.value[song.id]?.percent ?: 0, "Paused")
                } else {
                    runCatching { fileFor(context, song.id).delete() }
                    runCatching { metaFor(context, song.id).delete() }
                    _progress.update { it - song.id }
                }
                false
            } else {
                removePendingIfOwner(context, song.id, job)
                _progress.update { it - song.id }
                throw e
            }
        } catch (e: Exception) {
            setProgress(song.id, 0, "Failed")
            removePendingIfOwner(context, song.id, job)
            false
        } finally {
            // Conditional: a cancel+redownload may have registered a
            // newer job for this song; don't unregister that one.
            val noneLeft = synchronized(registryLock) {
                if (job != null) jobs.remove(song.id, job)
                jobs.isEmpty()
            }
            if (noneLeft) DownloadService.stop(context)
        }
    }


    /**
     * Downloadable (progressive, non-HLS) stream. Playback accepts
     * an HLS manifest, downloads cannot — and the first client in
     * the chain often returns HLS only, which used to end the
     * download as "no downloadable stream" while the song played
     * fine (Saha, 2026-12-30). Exclude each HLS-only client and
     * ask the next one until a direct file URL appears.
     */
    private suspend fun resolveDownloadStream(
        innerTube: InnerTube,
        videoId: String,
        alreadyExcluded: Set<String> = emptySet(),
    ): StreamInfo? {
        val excluded = alreadyExcluded.toMutableSet()
        repeat(8) {
            val result = innerTube.streamResult(
                videoId,
                video = false,
                excludeClients = excluded,
                // Never reuse a cached playback URL for a
                // download: it may already be expired (403).
                forceFresh = true,
            )
            val info = (result as? StreamResult.Success)?.info
                ?: return null
            val hls = info.url.contains(".m3u8") ||
                info.mimeType?.contains("mpegURL") == true
            if (!hls) return info
            if (info.clientName.isBlank() ||
                !excluded.add(info.clientName)
            ) {
                return null
            }
        }
        return null
    }

    /**
     * Restart downloads that were pending when the process died.
     * Call once on app launch. Runs sequentially; songs already
     * downloaded (pending entry cleaned up) or already active are
     * skipped. Returns how many downloads were (re)started — note a
     * Wi-Fi-only download blocked by the Wi-Fi check counts as
     * started but stays pending for a later launch.
     *
     * Each download runs in its own child job so pause/cancel of one
     * cannot cancel the rest of the queue (download() registers the
     * calling job as its own).
     */
    suspend fun resumePending(
        context: Context,
        innerTube: InnerTube,
        settings: Settings,
    ): Int {
        appContext = context.applicationContext
        resumeInnerTube = innerTube
        resumeSettings = settings
        ensureConnectivityResume(context)
        val pending = withContext(Dispatchers.IO) { readPending(context) }
        var resumed = 0
        for (song in pending) {
            if (isPausedOrCancelled(song.id)) continue
            if (synchronized(registryLock) { active.containsKey(song.id) }) continue
            val path = runCatching {
                ShirabeDb.get(context).dao().song(song.id)?.downloadPath
            }.getOrNull()
            if (!path.isNullOrBlank() && File(path).exists()) {
                withContext(Dispatchers.IO) { removePending(context, song.id) }
                continue
            }
            resumed++
            supervisorScope {
                launch { download(context, song, innerTube, settings) }.join()
            }
        }
        return resumed
    }

    /**
     * Feature 21: fetch cover + lyrics and embed them into the
     * finished download (MP3/FLAC) or write .lrc/.jpg sidecars.
     * Honours Settings > Playback "Embed cover and lyrics".
     */
    private suspend fun embedDownloadTags(
        context: Context,
        song: Song,
        file: File,
    ) {
        val prefs = runCatching {
            Settings(context).current()
        }.getOrNull()
        if (prefs?.embedDownloadTags == false) return
        val cover = withContext(Dispatchers.IO) {
            val artUrl = httpsOnlyUrl(song.artworkUrl)
                ?: song.artworkUrl?.takeIf {
                    it.startsWith("https://")
                }
            artUrl?.let { url ->
                runCatching {
                    http.newCall(
                        Request.Builder().url(url)
                            .header("User-Agent", "Mozilla/5.0")
                            .build(),
                    ).execute().use { response ->
                        if (!response.isSuccessful) {
                            null
                        } else {
                            val bytes = response.body?.bytes()
                            val mime = response.header("Content-Type")
                                ?.substringBefore(';')?.trim()
                                ?.takeIf { it.startsWith("image/") }
                                ?: "image/jpeg"
                            bytes?.takeIf { it.isNotEmpty() }?.let {
                                it to mime
                            }
                        }
                    }
                }.getOrNull()
            }
        }
        val lyrics = kotlinx.coroutines.withTimeoutOrNull(25_000) {
            runCatching {
                LyricsRepo(ShirabeDb.get(context).dao(), context)
                    .lyrics(song)
            }.getOrNull()
        }
        val tags = TagEmbed.Tags(
            title = song.title,
            artist = song.artist,
            album = song.album,
            coverJpegOrPng = cover?.first,
            coverMime = cover?.second ?: "image/jpeg",
            lyricsPlain = lyrics?.plain?.takeIf { it.isNotBlank() },
            lyricsSyncedLrc = lyrics?.lines
                ?.takeIf { it.isNotEmpty() }
                ?.let { TagEmbed.toLrc(it) },
        )
        withContext(Dispatchers.IO) { TagEmbed.embed(file, tags) }
    }

    /**
     * Chunked Range transfer. A single plain GET to googlevideo is
     * throttled to a drip (the Dec 28 phone bug: stuck at 1%);
     * sequential 1 MiB Range requests are served at full speed,
     * the same approach yt-dlp/Metrolist use. Resumes from the
     * partial file; a changed server total (different encode)
     * restarts from zero instead of splicing formats. Throws
     * IOException on stall/refusal so the caller can re-resolve a
     * fresh URL and retry; returns false only for a clean but
     * incomplete/unknown-total transfer.
     */
    private suspend fun transfer(
        context: Context,
        songId: String,
        url: String,
        target: File,
        existingBytes: Long,
        userAgent: String = "",
        onPercent: (Int) -> Unit,
    ): Boolean {
        val meta = metaFor(context, songId)
        var storedTotal = runCatching {
            meta.takeIf { it.exists() }?.readText()?.trim()?.toLongOrNull()
        }.getOrNull()
        var written = existingBytes
        if (storedTotal != null && written > storedTotal!!) {
            // Partial longer than the recorded total: corrupt.
            runCatching { target.delete() }
            runCatching { meta.delete() }
            storedTotal = null
            written = 0L
        }
        if (storedTotal != null && written == storedTotal && written > 0) {
            onPercent(100)
            return true
        }
        val chunkSize = 1024L * 1024L
        var restarted = false
        while (true) {
            currentCoroutineContext().ensureActive()
            val end = written + chunkSize - 1
            val request = Request.Builder().url(url)
                .header("User-Agent", userAgent.ifBlank { "Mozilla/5.0" })
                .header("Range", "bytes=$written-$end")
                .build()
            val outcome = http.newCall(request).execute().use { response ->
                when {
                    response.code == 416 -> {
                        val rangeTotal = response.header("Content-Range")
                            ?.substringAfter('/', "")?.trim()?.toLongOrNull()
                        val known = storedTotal ?: rangeTotal
                        when {
                            known != null && known > 0 && written == known ->
                                ChunkOutcome.Complete
                            known != null && written > known ->
                                // Longer than the real file: corrupt,
                                // never a false "complete".
                                if (!restarted) ChunkOutcome.Restart
                                else ChunkOutcome.Corrupt
                            known == null && written > 0 ->
                                // Previous 206 range was validated and
                                // filled exactly; start==EOF now.
                                ChunkOutcome.Complete
                            !restarted && written > 0 -> ChunkOutcome.Restart
                            else -> ChunkOutcome.Incomplete
                        }
                    }
                    response.code == 403 || response.code == 410 ->
                        throw IOException("stream link expired (${response.code})")
                    !response.isSuccessful ->
                        throw IOException("server refused download (${response.code})")
                    else -> {
                        val body = response.body
                            ?: throw IOException("empty response")
                        if (response.code == 200 && written > 0) {
                            // Server ignored Range: this body starts
                            // at byte 0, appending would corrupt.
                            if (!restarted) {
                                return@use ChunkOutcome.Restart
                            }
                            // After restart written==0, handled below.
                        }
                        // A 206 without a valid Content-Range
                        // starting exactly at our offset proves
                        // nothing about where these bytes belong:
                        // never append it, never call it complete.
                        val contentRange = response.header("Content-Range")
                        val rangeMatch = contentRange?.let {
                            Regex("""bytes\s+(\d+)-(\d+)/(\d+|\*)""")
                                .find(it.trim())
                        }
                        if (response.code == 206 &&
                            (rangeMatch == null ||
                                rangeMatch.groupValues[1].toLongOrNull() != written)
                        ) {
                            if (!restarted) {
                                return@use ChunkOutcome.Restart
                            }
                            throw IOException(
                                "server sent an invalid range response",
                            )
                        }
                        if (response.code == 200) written = 0L
                        val append = written > 0
                        val rangeEnd = rangeMatch?.groupValues?.get(2)
                            ?.toLongOrNull()
                        val rangeTotal = rangeMatch?.groupValues?.get(3)
                            ?.toLongOrNull()
                        val expectedChunk = if (response.code == 206 &&
                            rangeEnd != null
                        ) {
                            rangeEnd - written + 1
                        } else {
                            -1L
                        }
                        if (expectedChunk == 0L || expectedChunk < -1L) {
                            throw IOException(
                                "server sent an invalid range response",
                            )
                        }
                        // For 206, Content-Length is the CHUNK
                        // length, not the file total.
                        val total = when {
                            rangeTotal != null && rangeTotal > 0 -> rangeTotal
                            response.code == 206 -> storedTotal ?: -1L
                            body.contentLength() > 0 -> body.contentLength()
                            else -> -1L
                        }
                        if (append && storedTotal != null && total > 0 &&
                            total != storedTotal && !restarted
                        ) {
                            return@use ChunkOutcome.Restart
                        }
                        if (total > 0) {
                            storedTotal = total
                            runCatching { meta.writeText(total.toString()) }
                        }
                        var chunkWritten = 0L
                        var overshoot = false
                        body.byteStream().use { input ->
                            java.io.FileOutputStream(target, append).use { output ->
                                val buffer = ByteArray(64 * 1024)
                                while (true) {
                                    currentCoroutineContext().ensureActive()
                                    val read = input.read(buffer)
                                    if (read < 0) break
                                    // More bytes than the range/total
                                    // allows means the partial is
                                    // corrupt; stop instead of
                                    // splicing past the end.
                                    if ((expectedChunk > 0 &&
                                            chunkWritten + read > expectedChunk) ||
                                        (total > 0 &&
                                            written + chunkWritten + read > total)
                                    ) {
                                        overshoot = true
                                        break
                                    }
                                    output.write(buffer, 0, read)
                                    chunkWritten += read
                                    val now = written + chunkWritten
                                    if (total > 0) {
                                        onPercent(
                                            ((now * 100) / total).toInt()
                                                .coerceIn(0, 100),
                                        )
                                    }
                                }
                            }
                        }
                        if (overshoot) {
                            return@use if (!restarted) {
                                ChunkOutcome.Restart
                            } else {
                                ChunkOutcome.Corrupt
                            }
                        }
                        written += chunkWritten
                        when {
                            total > 0 && written == total ->
                                ChunkOutcome.Complete
                            total > 0 && written > total ->
                                if (!restarted) ChunkOutcome.Restart
                                else ChunkOutcome.Corrupt
                            chunkWritten == 0L ->
                                throw IOException("connection stalled")
                            response.code == 200 ->
                                // Whole body read to EOF. With a
                                // known length, short is incomplete;
                                // with unknown length, HTTP EOF
                                // (chunked/close) IS the end.
                                if (total > 0) ChunkOutcome.Incomplete
                                else ChunkOutcome.Complete
                            total <= 0 && expectedChunk > 0 &&
                                chunkWritten < expectedChunk ->
                                // Unknown total + short final range:
                                // EOF reached inside the range. With
                                // a known total this is just a short
                                // chunk and the loop requests more.
                                ChunkOutcome.Complete
                            else -> ChunkOutcome.More
                        }
                    }
                }
            }
            when (outcome) {
                ChunkOutcome.Complete -> {
                    val known = storedTotal
                    if (known != null && known > 0 &&
                        target.length() != known
                    ) {
                        // On-disk size disagrees with the total:
                        // corrupt partial, retry from zero.
                        runCatching { target.delete() }
                        runCatching { meta.delete() }
                        return false
                    }
                    onPercent(100)
                    return target.length() > 0
                }
                ChunkOutcome.Corrupt -> {
                    runCatching { target.delete() }
                    runCatching { meta.delete() }
                    return false
                }
                ChunkOutcome.More -> continue
                ChunkOutcome.Restart -> {
                    restarted = true
                    runCatching { target.delete() }
                    runCatching { meta.delete() }
                    storedTotal = null
                    written = 0L
                    onPercent(0)
                }
                ChunkOutcome.Incomplete -> return false
                ChunkOutcome.UnknownTotal -> {
                    // No Content-Length anywhere: cannot prove the
                    // file is complete, keep partial for retry.
                    return false
                }
            }
        }
    }

    private enum class ChunkOutcome {
        Complete, More, Restart, Incomplete, UnknownTotal, Corrupt,
    }

    fun pause(songId: String) {
        val job = synchronized(registryLock) {
            paused.add(songId)
            cancelled.remove(songId)
            jobs[songId]
        }
        job?.cancel()
        val existing = _progress.value[songId]
        setProgress(songId, existing?.percent ?: 0, "Paused", existing?.title ?: "")
        // Paused is user intent: do not auto-resume on next launch.
        // (The foreground service stops via download()'s finally once
        // the job unwinds, and also stops itself when nothing is in
        // "Downloading" state.)
        appContext?.let { removePending(it, songId) }
    }

    fun cancel(context: Context, songId: String) {
        // Keep the registry entry until the writer unwinds, so a
        // duplicate call joins the dying transfer instead of
        // starting a second writer on the same file. The cancelled
        // mark stops queue/retry/resume resurrecting it meanwhile.
        val job = synchronized(registryLock) {
            paused.remove(songId)
            cancelled.add(songId)
            jobs[songId]
        }
        job?.cancel()
        runCatching { fileFor(context, songId).delete() }
        runCatching { metaFor(context, songId).delete() }
        removePending(context, songId)
        _progress.update { it - songId }
        if (synchronized(registryLock) { jobs.isEmpty() }) {
            DownloadService.stop(context)
        }
    }

    suspend fun delete(context: Context, song: Song) {
        cancel(context, song.id)
        val dao = ShirabeDb.get(context).dao()
        dao.song(song.id)?.let { entity ->
            entity.downloadPath?.let { path -> runCatching { File(path).delete() } }
            dao.updateSong(entity.copy(downloadPath = null, downloadedAt = 0))
        }
    }

    // -- pending_downloads.json -------------------------------------------
    // JsonElement API only: the project has no serialization compiler
    // plugin (same approach as QueueStore).

    private fun pendingFile(context: Context): File =
        File(context.filesDir, "pending_downloads.json")

    private fun readPending(context: Context): List<Song> = synchronized(pendingLock) {
        runCatching {
            val file = pendingFile(context)
            if (!file.exists()) return@runCatching emptyList()
            (Json.parseToJsonElement(file.readText()) as?
                kotlinx.serialization.json.JsonArray).orEmpty()
                .mapNotNull { element ->
                val obj = element as? JsonObject ?: return@mapNotNull null
                val id = obj["id"]?.jsonPrimitive?.contentOrNull
                    ?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                Song(
                    id = id,
                    title = obj["title"]?.jsonPrimitive?.contentOrNull ?: "",
                    artist = obj["artist"]?.jsonPrimitive?.contentOrNull ?: "",
                    album = obj["album"]?.jsonPrimitive?.contentOrNull,
                    durationSec = obj["durationSec"]?.jsonPrimitive?.intOrNull ?: 0,
                    artworkUrl = obj["artworkUrl"]?.jsonPrimitive?.contentOrNull,
                )
            }
        }.getOrDefault(emptyList())
    }

    private fun writePending(context: Context, songs: List<Song>) {
        synchronized(pendingLock) {
            runCatching {
                val json = buildJsonArray {
                    for (song in songs) {
                        add(buildJsonObject {
                            put("id", song.id)
                            put("title", song.title)
                            put("artist", song.artist)
                            song.album?.let { put("album", it) }
                            put("durationSec", song.durationSec)
                            // Subsonic cover URLs carry a token.
                            song.artworkUrl?.takeUnless {
                                song.id.startsWith(
                                    Song.SUBSONIC_ID_PREFIX,
                                )
                            }?.let { put("artworkUrl", it) }
                        })
                    }
                }
                // Write-then-rename so process death mid-write cannot
                // leave a corrupt file that loses every pending entry.
                val file = pendingFile(context)
                val tmp = File(file.parentFile, file.name + ".tmp")
                tmp.writeText(json.toString())
                if (!tmp.renameTo(file)) {
                    file.writeText(json.toString())
                    runCatching { tmp.delete() }
                }
            }
        }
    }

    /** Persist a whole queue up front (album/playlist): every track
     *  survives process death / leaving the page, not just the first. */
    fun enqueuePending(context: Context, songs: List<Song>) {
        appContext = context.applicationContext
        songs.forEach { song ->
            if (isPausedOrCancelled(song.id)) return@forEach
            addPending(context, song)
            if (_progress.value[song.id] == null) {
                setProgress(song.id, 0, "Queued", song.title)
            }
        }
    }

    private fun addPending(context: Context, song: Song) {
        synchronized(pendingLock) {
            val current = readPending(context)
            if (current.none { it.id == song.id }) {
                writePending(context, current + song)
            }
        }
    }

    private fun removePending(context: Context, songId: String) {
        synchronized(pendingLock) {
            val current = readPending(context)
            if (current.any { it.id == songId }) {
                writePending(context, current.filterNot { it.id == songId })
            }
        }
    }

    /**
     * Remove the pending entry unless a newer download for the same
     * song has already taken over (cancel + immediate redownload):
     * that newer job owns the entry now.
     */
    private suspend fun removePendingIfOwner(context: Context, songId: String, job: Job?) {
        withContext(Dispatchers.IO) {
            val current = synchronized(registryLock) { jobs[songId] }
            if (job == null || current == null || current == job) {
                removePending(context, songId)
            }
        }
    }

    private fun setProgress(songId: String, percent: Int, state: String, title: String = "") {
        // A cancelled song's late progress callbacks must not
        // resurrect its row.
        if (state != "Paused" &&
            synchronized(registryLock) { songId in cancelled }
        ) {
            return
        }
        _progress.update {
            val keptTitle = title.ifBlank { it[songId]?.title ?: "" }
            it + (songId to Progress(songId, percent, state, keptTitle))
        }
    }

    /**
     * Resume Wi-Fi-waiting (and any pending) downloads when a Wi-Fi
     * network appears. Registered once; the callback only fires the
     * normal pending-resume path, which re-checks the Wi-Fi setting.
     */
    private fun ensureConnectivityResume(context: Context) {
        if (connectivityCallbackRegistered) return
        val manager = context.getSystemService(ConnectivityManager::class.java)
            ?: return
        connectivityCallbackRegistered = true
        runCatching {
            manager.registerDefaultNetworkCallback(
                object : ConnectivityManager.NetworkCallback() {
                    override fun onCapabilitiesChanged(
                        network: android.net.Network,
                        caps: NetworkCapabilities,
                    ) {
                        if (!caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) {
                            return
                        }
                        val ctx = appContext ?: return
                        val tube = resumeInnerTube ?: return
                        val settings = resumeSettings ?: return
                        if (_progress.value.values.none {
                                it.state == "Waiting for Wi-Fi"
                            }
                        ) {
                            return
                        }
                        resumeScope.launch {
                            runCatching { resumePending(ctx, tube, settings) }
                        }
                    }
                },
            )
        }.onFailure { connectivityCallbackRegistered = false }
    }

    private fun isWifi(context: Context): Boolean {
        val manager = context.getSystemService(ConnectivityManager::class.java) ?: return false
        val network = manager.activeNetwork ?: return false
        val caps = manager.getNetworkCapabilities(network) ?: return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
    }
}
