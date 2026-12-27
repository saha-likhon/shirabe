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
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Offline downloads: audio files in app-private storage, progress exposed
 * as a StateFlow for the Downloads screen. Pause stops the transfer and
 * keeps the partial file; starting again resumes with an HTTP Range
 * request when the server allows it.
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

    private fun dir(context: Context): File =
        File(context.filesDir, "downloads").apply { mkdirs() }

    private fun fileFor(context: Context, songId: String): File =
        // Song ids come from links/search: never let one escape downloads/.
        File(dir(context), songId.replace(Regex("[^A-Za-z0-9_-]"), "_") + ".audio")

    fun storageUsed(context: Context): Long =
        dir(context).listFiles()?.sumOf { it.length() } ?: 0L

    suspend fun download(
        context: Context,
        song: Song,
        innerTube: InnerTube,
        settings: Settings,
    ): Boolean {
        if (jobs.containsKey(song.id)) return false
        val dao0 = ShirabeDb.get(context).dao()
        val existingPath = runCatching { dao0.song(song.id)?.downloadPath }.getOrNull()
        if (!existingPath.isNullOrBlank() && java.io.File(existingPath).exists()) {
            return true
        }
        val prefs = runCatching { settings.current() }.getOrNull()
        if (prefs?.wifiOnlyDownloads == true && !isWifi(context)) {
            setProgress(song.id, 0, "Waiting for Wi-Fi", song.title)
            return false
        }
        val job = currentCoroutineContext()[Job]
        if (job != null) jobs[song.id] = job
        paused.remove(song.id)
        return try {
            val stream = innerTube.stream(song.id, video = false)
            // An HLS manifest is a playlist, not audio: saving it as
            // .audio would mark a text file as a downloaded song.
            if (stream == null || stream.url.contains(".m3u8") ||
                stream.mimeType?.contains("mpegURL") == true
            ) {
                setProgress(song.id, 0, "Failed", song.title)
                return false
            }
            val target = fileFor(context, song.id)
            val existing = if (target.exists()) target.length() else 0L
            setProgress(song.id, 0, "Downloading", song.title)
            val ok = withContext(Dispatchers.IO) {
                transfer(stream.url, target, existing, stream.userAgent) { percent ->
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
                _progress.update { it - song.id }
            } else if (song.id in paused) {
                setProgress(song.id, _progress.value[song.id]?.percent ?: 0, "Paused")
            } else {
                setProgress(song.id, 0, "Failed")
            }
            ok
        } catch (e: CancellationException) {
            if (song.id in paused) {
                // Pause is implemented as cancellation: keep the partial
                // file and report Paused instead of propagating.
                setProgress(song.id, _progress.value[song.id]?.percent ?: 0, "Paused")
                false
            } else {
                _progress.update { it - song.id }
                throw e
            }
        } catch (e: Exception) {
            setProgress(song.id, 0, "Failed")
            false
        } finally {
            // Conditional: a cancel+redownload may have registered a
            // newer job for this song; don't unregister that one.
            if (job != null) jobs.remove(song.id, job)
        }
    }

    private suspend fun transfer(
        url: String,
        target: File,
        existingBytes: Long,
        // Same UA as the resolving InnerTube client (URL is bound to it).
        userAgent: String = "",
        onPercent: (Int) -> Unit,
    ): Boolean {
        val request = Request.Builder().url(url)
            .header("User-Agent", userAgent.ifBlank { "Mozilla/5.0" })
            .apply {
                if (existingBytes > 0) header("Range", "bytes=$existingBytes-")
            }
            .build()
        http.newCall(request).execute().use { response ->
            if (response.code == 416) return target.length() > 0
            if (!response.isSuccessful) return false
            val body = response.body ?: return false
            val append = existingBytes > 0 && response.code == 206
            val total = body.contentLength().let { len ->
                if (len <= 0) -1 else len + if (append) existingBytes else 0
            }
            var written = if (append) existingBytes else 0L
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
            return target.length() > 0 && (total <= 0 || written >= total)
        }
    }

    fun pause(songId: String) {
        paused.add(songId)
        jobs[songId]?.cancel()
        _progress.value[songId]?.let { setProgress(songId, it.percent, "Paused") }
    }

    fun cancel(context: Context, songId: String) {
        paused.remove(songId)
        jobs[songId]?.cancel()
        jobs.remove(songId)
        runCatching { fileFor(context, songId).delete() }
        _progress.update { it - songId }
    }

    suspend fun delete(context: Context, song: Song) {
        cancel(context, song.id)
        val dao = ShirabeDb.get(context).dao()
        dao.song(song.id)?.let { entity ->
            entity.downloadPath?.let { path -> runCatching { File(path).delete() } }
            dao.updateSong(entity.copy(downloadPath = null, downloadedAt = 0))
        }
    }

    private fun setProgress(songId: String, percent: Int, state: String, title: String = "") {
        _progress.update {
            val keptTitle = title.ifBlank { it[songId]?.title ?: "" }
            it + (songId to Progress(songId, percent, state, keptTitle))
        }
    }

    private fun isWifi(context: Context): Boolean {
        val manager = context.getSystemService(ConnectivityManager::class.java) ?: return false
        val network = manager.activeNetwork ?: return false
        val caps = manager.getNetworkCapabilities(network) ?: return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
    }
}
