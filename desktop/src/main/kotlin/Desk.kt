package app.bbmplay

import androidx.compose.ui.text.platform.Font
import androidx.compose.ui.text.font.FontWeight
import app.bbmplay.audio.*
import app.bbmplay.data.*
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import java.awt.*
import java.awt.datatransfer.StringSelection
import java.io.File

/** Windows and Linux. */
class Desk(override val dir: File = home(), override val cache: File = cacheHome()) : Platform {
    companion object {
        val windows = System.getProperty("os.name").startsWith("Windows")
        private val user = System.getProperty("user.home")
        fun home() = if (windows) File(System.getenv("APPDATA") ?: user, "BBM-play") else File(System.getenv("XDG_DATA_HOME")?.ifEmpty { null } ?: "$user/.local/share", "bbm-play")
        fun cacheHome() = if (windows) File(System.getenv("LOCALAPPDATA") ?: user, "BBM-play/cache") else File(System.getenv("XDG_CACHE_HOME")?.ifEmpty { null } ?: "$user/.cache", "bbm-play")
        /** Files that travel with the app. */
        val parts: File? = System.getProperty("bbmplay.parts")?.let(::File)?.takeIf { it.isDirectory }
        val ffmpeg: String = parts?.let { File(it, if (windows) "ffmpeg.exe" else "ffmpeg") }?.takeIf { it.exists() }?.path ?: "ffmpeg"
    }
    override val form get() = Form.Desk
    override val version: String = System.getProperty("bbmplay.version") ?: "1.0.0"
    override val country: String get() = java.util.Locale.getDefault().country.ifEmpty { "US" }
    override val language: String get() = java.util.Locale.getDefault().language.ifEmpty { "en" }
    var window: Frame? = null
    override fun font(weight: FontWeight) = Font("font/figtree_${weight.weight}.ttf", weight)
    override fun engine(cache: SongCache, key: (Track) -> String): Engine = FfmpegEngine(ffmpeg, cache, key)
    override fun open(url: String) { runCatching { if (windows) ProcessBuilder("rundll32", "url.dll,FileProtocolHandler", url).start() else ProcessBuilder("xdg-open", url).start() } }
    override fun share(title: String, text: String) { copy(text.lines().last()); said?.invoke("Link copied") }
    var said: ((String) -> Unit)? = null
    override fun copy(text: String) { runCatching { Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(text), null) } }
    private fun ask(title: String, mode: Int, name: String? = null): File? { val d = FileDialog(window, title, mode); d.file = name; d.isVisible = true; return d.file?.let { File(d.directory, it) } }
    override fun pickText(done: (String) -> Unit) { ask("Open", FileDialog.LOAD)?.let { f -> if (f.length() < 64 shl 20) runCatching { f.readText() }.onSuccess(done) } }
    override fun saveText(name: String, text: String, done: (Boolean) -> Unit) { val f = ask("Save", FileDialog.SAVE, name) ?: return; done(runCatching { f.writeText(text) }.isSuccess) }
    override fun pickFolder(done: (String) -> Unit) { val c = javax.swing.JFileChooser(music()).apply { fileSelectionMode = javax.swing.JFileChooser.DIRECTORIES_ONLY; dialogTitle = "A folder with music" }; if (c.showOpenDialog(window) == javax.swing.JFileChooser.APPROVE_OPTION) done(c.selectedFile.path) }
    private fun music(): File { if (!windows) runCatching { ProcessBuilder("xdg-user-dir", "MUSIC").start().inputStream.bufferedReader().readText().trim().ifEmpty { null }?.let { val f = File(it); if (f.path != user) return f } }; return File(user, "Music") }

    // ---- own files
    @Serializable private data class Seen(val at: Long, val track: Track)
    private val sound = setOf("flac", "mp3", "m4a", "opus", "ogg", "oga", "wav", "aiff", "aif", "aac", "wma", "ape", "wv", "alac", "mka", "dsf", "dff")
    override suspend fun ownMusic(folders: List<String>): List<Track> = withContext(Dispatchers.IO) {
        val book = File(cache, "own.json"); val known = runCatching { json.decodeFromString<Map<String, Seen>>(book.readText()) }.getOrDefault(emptyMap())
        val files = (listOf(music()) + folders.map(::File)).distinct().filter { it.isDirectory }.flatMap { r -> r.walkTopDown().maxDepth(12).onEnter { !it.name.startsWith(".") }.filter { it.isFile && it.extension.lowercase() in sound }.take(50_000).toList() }.distinctBy { it.path }
        val gate = Semaphore(maxOf(2, Runtime.getRuntime().availableProcessors() - 1)); File(cache, "covers").mkdirs()
        val out = files.map { f -> async { known[f.path]?.takeIf { it.at == f.lastModified() } ?: gate.withPermit { runCatching { Seen(f.lastModified(), read(f)) }.getOrNull() } } }.awaitAll()
        val now = files.zip(out).mapNotNull { (f, s) -> s?.let { f.path to it } }.toMap(); runCatching { cache.mkdirs(); book.writeText(json.encodeToString(now)) }
        now.values.sortedByDescending { it.at }.map { it.track }
    }
    internal fun read(f: File): Track {
        val pic = File(cache, "covers/${Integer.toHexString(f.path.hashCode())}${f.length().toString(16)}.jpg")
        val p = ProcessBuilder(ffmpeg, "-hide_banner", "-nostdin", "-y", "-i", f.path, "-map", "0:v:0?", "-frames:v", "1", "-vf", "scale='min(700,iw)':-2", "-q:v", "3", "-f", "image2", "-update", "1", pic.path).redirectErrorStream(true).start(); val text = p.inputStream.bufferedReader().readText(); p.waitFor()
        val tags = HashMap<String, String>(); text.lineSequence().takeWhile { !it.startsWith("Output") && !it.startsWith("Stream mapping") }.forEach { l -> Regex("^\\s+([A-Za-z_ ]+?)\\s*: (.+)$").find(l)?.let { tags.putIfAbsent(it.groupValues[1].lowercase(), it.groupValues[2].trim()) } }
        val a = Regex("Audio: (\\S+?),? .*?(\\d+) Hz").find(text) ?: throw java.io.IOException("no sound"); val line = text.lineSequence().first { "Audio:" in it }; val codec = a.groupValues[1].lowercase().trimEnd(','); val hz = a.groupValues[2].toInt()
        val d = Regex("Duration: (\\d+):(\\d+):(\\d+)").find(text)?.destructured?.let { (h, m, s) -> h.toInt() * 3600 + m.toInt() * 60 + s.toInt() } ?: 0
        val name = when { codec.startsWith("pcm") -> if (f.extension.startsWith("aif", true)) "AIFF" else "WAV"; codec == "vorbis" -> "Ogg"; else -> codec.uppercase() }
        val bits = if ("(24 bit)" in line || "pcm_s24" in line) " 24-bit" else if (name in listOf("FLAC", "ALAC", "WAV", "AIFF")) " 16-bit" else ""
        val kb = Regex("(\\d+) kb/s").find(line)?.groupValues?.get(1)
        val near = f.parentFile.listFiles { x -> x.extension.lowercase() in listOf("jpg", "jpeg", "png") }?.minByOrNull { if (Regex("cover|folder|front", RegexOption.IGNORE_CASE).containsMatchIn(it.name)) 0 else 1 }
        val guess = f.nameWithoutExtension.replace(Regex("^\\d{1,3}[ .-]+"), "").split(" - ", limit = 2)
        return Track(f.path, tags["title"] ?: guess.last(), listOfNotNull((tags["artist"] ?: tags["album_artist"] ?: guess.takeIf { it.size == 2 }?.first())?.let { Ref(it) }), tags["album"]?.let { Ref(it) }, (pic.takeIf { it.length() > 0 } ?: near)?.toURI()?.toString(), d, source = Source.File,
            quality = "$name$bits " + if (bits.isNotEmpty()) "%s kHz".format((hz / 1000.0).toString().removeSuffix(".0")) else kb?.let { "$it kbps" }.orEmpty(), year = tags["date"]?.take(4))
    }
    override suspend fun store(song: File, t: Track, codec: String): String {
        val lyrics = withTimeoutOrNull(8000) { runCatching { LyricsFinder.find(t) }.getOrNull() }
        return withContext(Dispatchers.IO) {
            val to = File(music(), "BBM-play").apply { mkdirs() }; var out = File(to, "${Tagger.name(t)}.${Tagger.extension(codec)}"); var n = 2; while (out.exists()) out = File(to, "${Tagger.name(t)} (${n++}).${Tagger.extension(codec)}")
            val cover = t.art?.takeIf { it.startsWith("http") }?.let { runCatching { Net.media.newCall(Net.request(YtMusic.sized(it, 800))).execute().use { r -> if (r.isSuccessful) r.body.bytes() else null } }.getOrNull() }?.takeIf { it.size > 3 && it[0] == 0xFF.toByte() && it[1] == 0xD8.toByte() }
            fun run(a: List<String>) = ProcessBuilder(listOf(ffmpeg, "-nostdin") + a).redirectErrorStream(true).start().let { p -> p.inputStream.readBytes(); p.waitFor() == 0 }
            if (!Tagger.write(song, out, t, codec, cover, lyrics, File(cache, "tags-${System.nanoTime()}"), ::run) && !Tagger.write(song, out, t, codec, null, null, File(cache, "tags-${System.nanoTime()}"), ::run)) throw java.io.IOException("The file couldn't be written")
            cache.listFiles { f -> f.name.startsWith("tags-") }?.forEach { it.deleteRecursively() }; out.path
        }
    }
    override fun remove(file: String) { val f = File(file); if (f.parentFile?.name == "BBM-play") f.delete() }

    // ---- the second reader
    private val once = Mutex()
    override suspend fun second(id: String): List<Stream> = withContext(Dispatchers.IO) {
        val exe = once.withLock { reader() } ?: return@withContext emptyList()
        val p = ProcessBuilder(exe.path, "--dump-single-json", "--no-playlist", "--no-warnings", "https://www.youtube.com/watch?v=$id").redirectError(ProcessBuilder.Redirect.DISCARD).start()
        val out = try { runInterruptible { p.inputStream.bufferedReader().readText() } } finally { p.destroy() }
        parseReader(out)
    }
    private fun reader(): File? {
        val f = File(dir, "reader/" + if (windows) "yt-dlp.exe" else "yt-dlp"); if (f.exists() && System.currentTimeMillis() - f.lastModified() < 7 * 86_400_000L) return f
        val arm = System.getProperty("os.arch") in listOf("aarch64", "arm64"); val name = if (windows) (if (arm) "yt-dlp_arm64.exe" else "yt-dlp.exe") else if (arm) "yt-dlp_linux_aarch64" else "yt-dlp_linux"; val at = "https://github.com/yt-dlp/yt-dlp/releases/latest/download/"
        return runCatching {
            fun get(u: String) = Net.media.newCall(Net.request(u)).execute().use { r -> if (!r.isSuccessful) throw HttpError(r.code, u); r.body.bytes() }
            val want = String(get(at + "SHA2-256SUMS")).lines().first { it.endsWith("  $name") }.substringBefore(' '); val b = get(at + name)
            if (java.security.MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) } != want) throw java.io.IOException("damaged")
            f.parentFile.mkdirs(); val n = File(f.path + ".new"); n.writeBytes(b); n.setExecutable(true); f.delete(); n.renameTo(f); f
        }.getOrElse { f.takeIf { it.exists() } }
    }

    private val secrets = File(dir, "private.json")
    private fun all() = runCatching { json.decodeFromString<Map<String, String>>(secrets.readText()) }.getOrDefault(emptyMap())
    override fun secret(key: String) = all()[key]
    override fun secret(key: String, value: String?) { dir.mkdirs(); if (!secrets.exists()) { secrets.createNewFile(); secrets.setReadable(false, false); secrets.setReadable(true, true); secrets.setWritable(false, false); secrets.setWritable(true, true) }; secrets.writeText(json.encodeToString(if (value == null) all() - key else all() + (key to value))) }

    // ---- updates
    private val image = System.getenv("APPIMAGE")
    override fun updateFile(names: List<String>): String? { val arm = System.getProperty("os.arch") in listOf("aarch64", "arm64")
        return names.firstOrNull { n -> when { windows -> n.endsWith("-Setup.exe") && ("ARM64" in n) == arm; image != null -> n.endsWith(".AppImage"); else -> n.endsWith(".deb") } } }
    override fun install(file: File) {
        when {
            windows -> { ProcessBuilder(file.path, "/SILENT", "/SUPPRESSMSGBOXES", "/NORESTART", "/RELAUNCH=1").start(); kotlin.system.exitProcess(0) }
            image != null -> { val t = File(image); val n = File("$image.new"); file.copyTo(n, true); n.setExecutable(true); if (n.renameTo(t)) { ProcessBuilder(t.path).start(); kotlin.system.exitProcess(0) } }
            else -> Thread({ val ok = runCatching { ProcessBuilder("pkexec", "apt-get", "install", "-y", file.path).inheritIO().start().waitFor() == 0 }.getOrDefault(false); if (ok) { ProcessBuilder("/opt/bbm-play/bin/BBM-play").start(); kotlin.system.exitProcess(0) } else open(file.parent) }, "update").start()
        }
    }
    override fun licences() = (parts?.let { File(it, "LICENCES.txt") }?.takeIf { it.exists() } ?: File("licences/LICENCES.txt")).let { runCatching { it.readText() }.getOrDefault("The texts are in the folder of the app.") }
}
