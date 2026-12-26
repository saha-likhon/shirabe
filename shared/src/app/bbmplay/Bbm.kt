package app.bbmplay

import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontWeight
import app.bbmplay.audio.*
import app.bbmplay.data.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import java.io.File

/** A fold across the screen ([level]) or from top to bottom, from [from] to [to]. */
data class Fold(val level: Boolean, val from: Int, val to: Int)

enum class Form { Phone, Desk, Tv }

/** What only the platform itself can do. */
interface Platform {
    val form: Form
    val version: String
    val dir: File
    val cache: File
    val country: String
    val language: String
    val hasVoice: Boolean get() = false
    /** Whether this device can blur what lies behind a pane. */
    val blurs: Boolean get() = true
    fun font(weight: FontWeight): Font
    fun engine(cache: SongCache, key: (Track) -> String): Engine
    fun metered(): Boolean = false
    fun open(url: String)
    fun share(title: String, text: String)
    fun copy(text: String)
    fun pickText(done: (String) -> Unit)
    fun saveText(name: String, text: String, done: (Boolean) -> Unit)
    fun pickFolder(done: (String) -> Unit) {}
    fun listen(done: (String) -> Unit) {}
    /** The music files on this device. */
    suspend fun ownMusic(folders: List<String>): List<Track>
    /** Puts a finished song where the user keeps music, with its names and picture inside; returns the place. */
    suspend fun store(song: File, t: Track, codec: String): String
    fun remove(file: String)
    suspend fun second(id: String): List<Stream> = emptyList()
    fun secret(key: String): String?
    fun secret(key: String, value: String?)
    /** Installs or opens a new version that has been fetched and checked. */
    fun install(file: File) {}
    /** The name of the file for this device in a release, or null when it updates another way. */
    fun updateFile(names: List<String>): String? = null
    fun tick() {}
    /** The app's mark, as a picture. */
    fun badge(): androidx.compose.ui.graphics.ImageBitmap
    /** A small player that stays above other apps. */
    val floats: Boolean get() = false
    fun float() {}
    /** Whether the song's picture is really there. */
    fun hasArt(t: Track): Boolean = t.art != null
    fun licences(): String
    fun soft(b: coil3.request.ImageRequest.Builder): coil3.request.ImageRequest.Builder = b
    /** Whether lossless music can go past the system's mixer to a USB DAC. */
    val exact: Boolean get() = false
}

/** The app's parts, once per process. */
class Bbm(val platform: Platform) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate + CoroutineExceptionHandler { _, e -> e.printStackTrace() })
    init { Net.cacheDir = platform.cache }
    val library = Library(platform.dir, scope)
    private var serverFor: Triple<String, String, String>? = null; private var serverNow: Server? = null
    fun server(): Server? {
        val s = library.data.value.settings; val p = platform.secret("server") ?: return null; if (s.serverHost.isBlank()) return null
        val k = Triple(s.serverHost, s.serverUser, p); if (k != serverFor) { serverFor = k; serverNow = Server(s.serverHost, s.serverUser, p) }
        return serverNow
    }
    val songs = SongCache(File(platform.cache, "songs"), scope) { library.data.value.settings.cacheMb.toLong() shl 20 }
    val streams = Streams(library, songs, platform::metered, platform::second, ::server)
    val engine = platform.engine(songs, streams::key)
    val player = Player(engine, scope, library, streams::of)
    val downloads = Downloads(this)
    val updates = Updates(this)
    val nav = Nav()
    /** Where a folding phone bends while it stands half open, in pixels of the window; null when it lies flat. */
    var fold by mutableStateOf<Fold?>(null)
    val toasts = mutableStateListOf<Pair<Long, String>>()
    fun say(text: String) { val k = System.nanoTime(); if (toasts.lastOrNull()?.second == text) return; toasts += k to text; scope.launch { delay(2600); toasts.removeAll { it.first == k } } }
    /** Own music, read once and again on request. */
    var own by mutableStateOf<List<Track>?>(null)
    fun readOwn() { scope.launch { own = runCatching { platform.ownMusic(library.data.value.settings.musicFolders) }.getOrElse { emptyList() }.map(::detailed) } }
    private fun detailed(t: Track) = library.data.value.details[t.id]?.let { d -> t.copy(artists = t.artists.ifEmpty { d.artists }, album = t.album ?: d.album, art = d.art ?: t.art) } ?: t
    val verse = Verse(this)

    init {
        library.data.value.settings.let { YtMusic.region = it.region ?: platform.country; YtMusic.language = it.language ?: platform.language }
        scope.launch { delay(3000); downloads.resume() }
        scope.launch { delay(4000); if (library.data.value.settings.updates) updates.look(quiet = true) }
    }
    init { scope.launch { player.queue.map { it.current }.distinctUntilChangedBy { it?.id }.collectLatest { t -> if (t == null || t.source != Source.File || !library.data.value.settings.findCovers || t.id in library.data.value.details) return@collectLatest; delay(1500)
        val art = withContext(Dispatchers.IO) { platform.hasArt(t) }; if (art && t.artists.isNotEmpty()) return@collectLatest
        val f = try { YtMusic.sure(t) } catch (e: CancellationException) { throw e } catch (_: Exception) { return@collectLatest }
        val d = Track(t.id, t.title, f?.artists.orEmpty(), f?.album, f?.art.takeIf { !art }, t.seconds, source = Source.File); library.detail(d); if (f != null) { player.better(detailed(t)); own = own?.map { if (it.id == t.id) detailed(it) else it } } } } }
    fun link(text: String): Boolean {
        val t = text.trim()
        Import.youtubeVideo(t)?.let { id -> scope.launch { runCatching { YtMusic.track(id) }.getOrNull()?.let { player.playRadio(it) } ?: say("This link can't be opened") }; return true }
        Import.youtubeList(t)?.let { nav.go(Page.Opened(Card(Kind.Playlist, "VL${it.removePrefix("VL")}", "Playlist"))); return true }
        Regex("music\\.youtube\\.com/(browse|channel)/([\\w-]+)").find(t)?.let { m -> val id = m.groupValues[2]; nav.go(if (id.startsWith("UC")) Page.ArtistPage(id, "") else Page.Opened(Card(Kind.Album, id, "Album"))); return true }
        // One song from another service plays at once, found again among the app's own sources; a list goes to the page that brings it in.
        Import.service(t)?.let { l -> if (Regex("/(track|song)/|[?&]i=\\d").containsMatchIn(l)) { say("Looking for this song…"); scope.launch { try { val w = Import.read(l).wanted.first(); YtMusic.match(w.title, w.artist, w.seconds)?.let { player.playRadio(it) } ?: say("“${w.title}” wasn't found") } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { say(app.bbmplay.ui.plain(e)) } } } else nav.go(Page.ImportPage(l)); return true }
        return false
    }
    fun open(c: Card) = nav.go(if (c.kind == Kind.Artist) Page.ArtistPage(c.id, c.title, c.art) else Page.Opened(c))
}

/** The line being sung, for places outside the app: lock screen, notification, taskbar. Null when the song has no timed words. */
class Verse(app: Bbm) { private val _line = MutableStateFlow<String?>(null); val line: StateFlow<String?> = _line
    init { if (app.platform.form != Form.Tv) app.scope.launch { combine(app.player.queue.map { it.current }.distinctUntilChangedBy { it?.id }, app.library.data.map { it.settings.lockLyrics }.distinctUntilChanged()) { t, on -> t.takeIf { on } }.collectLatest { t -> _line.value = null; if (t == null || t.live) return@collectLatest
        app.player.state.first { it.playing }; val l = try { LyricsFinder.find(t) } catch (e: CancellationException) { throw e } catch (_: Exception) { null }?.takeIf { it.synced } ?: return@collectLatest
        while (true) { val at = app.player.positionMs + app.library.data.value.settings.lyricsOffset + 200; _line.value = l.lines.lastOrNull { it.start <= at }?.text.orEmpty(); delay(if (app.player.state.value.playing) 250 else 900) } } } } }

sealed interface Page {
    data object Home : Page; data object Explore : Page; data object Search : Page; data object Mine : Page
    data class Opened(val card: Card) : Page
    data class ArtistPage(val id: String, val name: String, val art: String? = null) : Page
    data class Listing(val title: String, val more: More) : Page
    data class Mine2(val what: String) : Page
    data class OwnList(val id: String) : Page
    data object RadioPage : Page; data object ConcertsPage : Page; data object Studio : Page; data object Rotation : Page; data object SettingsPage : Page
    data object Licences : Page
    data object About : Page
    data class ImportPage(val link: String = "") : Page
}
val Tabs = listOf(Page.Home, Page.Explore, Page.Mine, Page.Search)

/** Where the user is. Each tab remembers its own way in. */
class Nav {
    class Entry(val page: Page) { val key = "${page::class.simpleName}-${System.nanoTime()}" }
    private val stacks = Tabs.associateWith { mutableStateListOf(Entry(it)) }
    var tab by mutableStateOf<Page>(Page.Home); private set
    var forward by mutableStateOf(true); private set
    /** The player covers the page. */
    var open by mutableStateOf(false)
    var side by mutableStateOf<String?>(null)
    /** A sheet lies over everything. */
    var menu by mutableStateOf(false)
    /** The search that floats over the page in a large window, and words on their way to the search page. */
    var spot by mutableStateOf(false); var ask by mutableStateOf<String?>(null)
    /** On a television: the way to the rail, the page's own focus, and which of the two the remote is in. */
    var rail: (() -> Boolean)? = null; var page: (() -> Boolean)? = null; var railed = false
    /** The page that has just opened takes the remote as soon as it has something to show, unless the user has moved on already. */
    var waits = true; var inPage by mutableStateOf(false)
    val stack get() = stacks.getValue(tab)
    val current get() = stack.last()
    fun go(p: Page) { open = false; spot = false; forward = true; if (p in Tabs) { if (tab == p) while (stack.size > 1) stack.removeAt(stack.lastIndex) else { forward = Tabs.indexOf(p) > Tabs.indexOf(tab); tab = p } } else if (current.page != p) stack += Entry(p) }
    /** From the rail of a television: one place at a time, so that Back never walks through all that was looked at. */
    fun place(p: Page) { if (p in Tabs) go(p) else { open = false; forward = true; tab = Page.Home; while (stack.size > 1) stack.removeAt(stack.lastIndex); stack += Entry(p) } }
    val canBack get() = spot || open || rail != null && inPage || stack.size > 1 || tab != Page.Home
    fun back(): Boolean { forward = false; when { spot -> spot = false; open -> open = false; stack.size > 1 -> stack.removeAt(stack.lastIndex); inPage && rail?.invoke() == true -> {}; tab != Page.Home -> tab = Page.Home; else -> return false }; return true }
}

/** Songs to keep. One after the other, so that YouTube isn't rushed. */
class Downloads(private val app: Bbm) {
    data class Job(val track: Track, val progress: Float = 0f, val failed: String? = null)
    val jobs = mutableStateListOf<Job>()
    /** The song that has just arrived, for a moment. */
    var done by mutableStateOf<Track?>(null); private set
    private var worker: kotlinx.coroutines.Job? = null
    fun has(id: String) = app.library.data.value.downloads.containsKey(id)
    fun add(l: List<Track>) {
        val new = l.filter { !it.live && it.source != Source.File && !has(it.id) && jobs.none { j -> j.track.id == it.id && j.failed == null } }
        if (new.isEmpty()) { app.say("Already on this device"); return }
        jobs.removeAll { j -> new.any { it.id == j.track.id } }; jobs += new.map { Job(it) }
        note(); run()
    }
    /** What was still on its way when the app was closed. */
    fun resume() { val l = app.library.data.value.waiting.filter { !has(it.id) && jobs.none { j -> j.track.id == it.id } }; if (l.isNotEmpty()) { jobs += l.map { Job(it) }; run() } }
    private fun note() = app.library.waiting(jobs.map { it.track })
    fun cancel(id: String) { val first = jobs.firstOrNull()?.track?.id == id; jobs.removeAll { it.track.id == id }; note(); if (first) { worker?.cancel(); worker = null; run() } }
    fun retry() { val l = jobs.toList(); jobs.clear(); jobs += l.map { it.copy(failed = null, progress = 0f) }; run() }
    private fun set(id: String, f: (Job) -> Job) { val i = jobs.indexOfFirst { it.track.id == id }; if (i >= 0) jobs[i] = f(jobs[i]) }
    private fun run() {
        if (worker?.isActive == true) return
        worker = app.scope.launch { var told = false
            while (true) {
                val t = jobs.firstOrNull { it.failed == null }?.track ?: break
                if (app.library.data.value.settings.downloadWifi && app.platform.metered()) { if (!told) { told = true; app.say("Downloads wait for Wi-Fi") }; delay(15_000); continue }
                try {
                    val s = if (t.source == Source.YouTube) Streams.choose(app.streams.options(t.id), app.library.data.value.settings.downloads) else app.streams.of(t)
                    val e = if (s.local) null else app.songs.get("dl:${t.id}", s.url, s.headers)
                    e?.hold(); val f = try { e?.whole { p -> set(t.id) { it.copy(progress = p) } } ?: File(s.url) } finally { e?.drop() }
                    val at = app.platform.store(f, t, s.codec)
                    app.library.downloaded(Downloaded(t, at, f.length(), if (t.lossless) t.quality!! else s.codec, s.kbps, System.currentTimeMillis())); jobs.removeAll { it.track.id == t.id }; note()
                    if (jobs.none { it.failed == null }) { done = t; app.scope.launch { delay(2400); if (done === t) done = null } }
                } catch (e: CancellationException) { throw e } catch (e: Exception) { set(t.id) { it.copy(failed = e.message ?: "Didn't work") }; app.say("“${t.title}” didn't arrive. Try again in Downloads") }
            }
        }
    }
    fun delete(id: String) { app.library.data.value.downloads[id]?.let { app.platform.remove(it.file) }; app.library.forgetDownload(id) }
}

/** New versions, from the app's own releases. */
class Updates(private val app: Bbm) {
    data class Release(val version: String, val notes: String, val file: String, val url: String, val size: Long, val sha: String)
    var found by mutableStateOf<Release?>(null); var progress by mutableStateOf<Float?>(null); var shown by mutableStateOf(false); var note by mutableStateOf<String?>(null)
    suspend fun look(quiet: Boolean) {
        try {
            val r = Net.json("https://api.github.com/repos/$REPO/releases/latest", mapOf("Accept" to "application/vnd.github+json"), tries = 2)
            val v = r["tag_name"].str.orEmpty().trimStart('v'); val names = r["assets"].list.associateBy { it["name"].str.orEmpty() }
            val f = app.platform.updateFile(names.keys.toList())?.let { names[it] }
            if (newer(v, app.platform.version) && f != null && f["digest"].str?.startsWith("sha256:") == true) { found = Release(v, r["body"].str.orEmpty(), f["name"].str!!, f["browser_download_url"].str!!, f["size"].long ?: 0, f["digest"].str!!.removePrefix("sha256:")); shown = true; note = null }
            else note = "You have the newest version"
        } catch (e: CancellationException) { throw e } catch (e: Exception) { if (!quiet) note = if ((e as? HttpError)?.code == 404) "You have the newest version" else "Couldn't look for updates: ${e.message}" }
    }
    fun fetch() {
        val r = found ?: return; if (progress != null) return; progress = 0f
        app.scope.launch {
            try {
                val f = File(app.platform.cache, "update/${r.file}")
                withContext(Dispatchers.IO) {
                    f.parentFile!!.deleteRecursively(); f.parentFile!!.mkdirs(); val md = java.security.MessageDigest.getInstance("SHA-256")
                    Net.media.newCall(Net.request(r.url)).execute().use { x -> if (!x.isSuccessful) throw HttpError(x.code, r.url); val b = ByteArray(1 shl 16); var n = 0L; var last = 0
                        f.outputStream().use { o -> val i = x.body.byteStream(); while (true) { val k = i.read(b); if (k < 0) break; ensureActive(); o.write(b, 0, k); md.update(b, 0, k); n += k; val pc = (n * 200 / r.size.coerceAtLeast(1)).toInt(); if (pc != last) { last = pc; withContext(Dispatchers.Main) { progress = n.toFloat() / r.size } } } } }
                    if (md.digest().joinToString("") { "%02x".format(it) } != r.sha) { f.delete(); throw java.io.IOException("The file arrived damaged") }
                }
                progress = null; app.platform.install(f)
            } catch (e: CancellationException) { throw e } catch (e: Exception) { progress = null; note = "The update didn't arrive: ${e.message}" }
        }
    }
    companion object { const val REPO = "xskysharma/1-wave"
        fun newer(a: String, b: String): Boolean { fun p(v: String) = v.substringBefore('-').split('.').map { it.toIntOrNull() ?: 0 }
            val x = p(a); val y = p(b); for (i in 0 until maxOf(x.size, y.size)) { val d = (x.getOrNull(i) ?: 0) - (y.getOrNull(i) ?: 0); if (d != 0) return d > 0 }; return false } }
}
