package com.sahalikhon.shirabe.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.sahalikhon.shirabe.data.db.ShirabeDb
import com.sahalikhon.shirabe.data.db.SongEntity
import com.sahalikhon.shirabe.data.innertube.InnerTube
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

    private val jobs = mutableMapOf<String, Job>()
    private val paused = mutableSetOf<String>()
    private val http = OkHttpClient()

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

    suspend fun download(
        context: Context,
        song: Song,
        innerTube: InnerTube,
        settings: Settings,
    ): Boolean {
        appContext = context.applicationContext
        if (jobs.containsKey(song.id)) return false
        val dao0 = ShirabeDb.get(context).dao()
        val existingPath = runCatching { dao0.song(song.id)?.downloadPath }.getOrNull()
        if (!existingPath.isNullOrBlank() && java.io.File(existingPath).exists()) {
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
        if (job != null) jobs[song.id] = job
        paused.remove(song.id)
        return try {
            val stream = try {
                innerTube.stream(song.id, video = false)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
            // An HLS manifest is a playlist, not audio: saving it as
            // .audio would mark a text file as a downloaded song.
            val hls = stream != null && (stream.url.contains(".m3u8") ||
                stream.mimeType?.contains("mpegURL") == true)
            val url: String?
            val userAgent: String
            if (stream != null && !hls) {
                url = stream.url
                userAgent = stream.userAgent
            } else if (prefs?.jioSaavnFallback ?: true) {
                // InnerTube failed or only offered HLS: JioSaavn
                // direct-audio fallback (plain browser UA).
                url = runCatching { JioSaavn.streamUrl(song) }.getOrNull()
                    ?.takeUnless { it.contains(".m3u8") }
                userAgent = "Mozilla/5.0"
            } else {
                url = null
                userAgent = ""
            }
            if (url == null || !url.startsWith("https://")) {
                setProgress(song.id, 0, "Failed", song.title)
                removePendingIfOwner(context, song.id, job)
                return false
            }
            val target = fileFor(context, song.id)
            val existing = if (target.exists()) target.length() else 0L
            setProgress(song.id, 0, "Downloading", song.title)
            // Transfer is about to start: keep it alive in background.
            // Progress is already "Downloading" so the service does
            // not see an idle map and stop itself immediately.
            DownloadService.start(context)
            val ok = withContext(Dispatchers.IO) {
                transfer(context, song.id, url, target, existing, userAgent) { percent ->
                    setProgress(song.id, percent, "Downloading")
                }
            }
            if (ok) {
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
            } else if (song.id in paused) {
                // Pending entry already removed by pause().
                setProgress(song.id, _progress.value[song.id]?.percent ?: 0, "Paused")
            } else {
                setProgress(song.id, 0, "Failed")
                removePendingIfOwner(context, song.id, job)
            }
            ok
        } catch (e: CancellationException) {
            if (song.id in paused) {
                // Pause is implemented as cancellation: keep the partial
                // file and report Paused instead of propagating.
                setProgress(song.id, _progress.value[song.id]?.percent ?: 0, "Paused")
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
            if (job != null) jobs.remove(song.id, job)
            if (jobs.isEmpty()) DownloadService.stop(context)
        }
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
            if (jobs.containsKey(song.id)) continue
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

    private suspend fun transfer(
        context: Context,
        songId: String,
        url: String,
        target: File,
        existingBytes: Long,
        // Same UA as the resolving InnerTube client (URL is bound to it).
        userAgent: String = "",
        onPercent: (Int) -> Unit,
    ): Boolean {
        val meta = metaFor(context, songId)
        var storedTotal = runCatching {
            meta.takeIf { it.exists() }?.readText()?.trim()?.toLongOrNull()
        }.getOrNull()
        var existing = existingBytes
        // At most two attempts: the second is the no-splice restart
        // from zero when the server total no longer matches the
        // partial file's recorded total (different encode/format).
        for (attempt in 0..1) {
            val request = Request.Builder().url(url)
                .header("User-Agent", userAgent.ifBlank { "Mozilla/5.0" })
                .apply {
                    if (existing > 0) header("Range", "bytes=$existing-")
                }
                .build()
            var restartFromZero = false
            val result = http.newCall(request).execute().use { response ->
                if (response.code == 416) {
                    // Range beyond the server's file. Complete ONLY if
                    // the partial length equals a known total (sidecar
                    // meta, or the Content-Range total in this 416).
                    // With no meta we cannot prove completeness — a
                    // truncated partial must restart from zero, never
                    // be marked downloaded.
                    val rangeTotal = response.header("Content-Range")
                        ?.substringAfter('/', "")?.trim()?.toLongOrNull()
                    val knownTotal = storedTotal ?: rangeTotal
                    if (knownTotal != null && knownTotal > 0 &&
                        target.length() == knownTotal
                    ) {
                        return@use true
                    }
                    if (attempt == 0 && existing > 0) {
                        restartFromZero = true
                        return@use false
                    }
                    return@use false
                }
                if (!response.isSuccessful) return@use false
                val body = response.body ?: return@use false
                val append = existing > 0 && response.code == 206
                val total = body.contentLength().let { len ->
                    if (len <= 0) -1 else len + if (append) existing else 0
                }
                if (append && storedTotal != null && total > 0 &&
                    total != storedTotal && attempt == 0
                ) {
                    // This response is the tail of a different encode
                    // than the partial on disk: appending would splice
                    // two formats into one corrupt file. Restart.
                    restartFromZero = true
                    return@use false
                }
                // A 200 (Range ignored) already truncates via
                // append=false; record the (possibly new) total.
                // Unknown total (-1) or a pre-v1.1 partial without a
                // sidecar cannot be splice-checked and proceeds as
                // before, recording the total once known.
                if (total > 0) {
                    storedTotal = total
                    runCatching { meta.writeText(total.toString()) }
                }
                var written = if (append) existing else 0L
                body.byteStream().use { input ->
                    java.io.FileOutputStream(target, append).use { output ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val read = input.read(buffer)
                            if (read < 0) break
                            output.write(buffer, 0, read)
                            written += read
                            if (total > 0) {
                                onPercent(((written * 100) / total).toInt().coerceIn(0, 100))
                            }
                        }
                    }
                }
                // Unknown total (no Content-Length): a cleanly
                // closed but truncated stream is indistinguishable
                // from a complete one, so never mark it complete
                // on length alone. Only a known total (this
                // response or the sidecar from an earlier attempt)
                // that was fully written counts as downloaded;
                // otherwise the partial stays for resume/retry.
                val knownTotal = if (total > 0) total else storedTotal
                target.length() > 0 && knownTotal != null &&
                    knownTotal > 0 && written >= knownTotal
            }
            if (!restartFromZero) return result
            runCatching { target.delete() }
            runCatching { meta.delete() }
            storedTotal = null
            existing = 0L
        }
        return false
    }

    fun pause(songId: String) {
        paused.add(songId)
        jobs[songId]?.cancel()
        _progress.value[songId]?.let { setProgress(songId, it.percent, "Paused") }
        // Paused is user intent: do not auto-resume on next launch.
        // (The foreground service stops via download()'s finally once
        // the job unwinds, and also stops itself when nothing is in
        // "Downloading" state.)
        appContext?.let { removePending(it, songId) }
    }

    fun cancel(context: Context, songId: String) {
        paused.remove(songId)
        jobs[songId]?.cancel()
        jobs.remove(songId)
        runCatching { fileFor(context, songId).delete() }
        runCatching { metaFor(context, songId).delete() }
        removePending(context, songId)
        _progress.update { it - songId }
        if (jobs.isEmpty()) DownloadService.stop(context)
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
                            song.artworkUrl?.let { put("artworkUrl", it) }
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
            val current = jobs[songId]
            if (job == null || current == null || current == job) {
                removePending(context, songId)
            }
        }
    }

    private fun setProgress(songId: String, percent: Int, state: String, title: String = "") {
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
