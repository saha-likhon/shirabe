package app.bbmplay

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.text.font.*
import androidx.compose.ui.unit.*
import app.bbmplay.audio.*
import app.bbmplay.data.*
import app.bbmplay.ui.*
import kotlinx.coroutines.*
import kotlinx.serialization.encodeToString
import org.junit.Test
import java.io.File

/** Draws the app's pages into pictures, with real music, so that every size can be looked at. SHOT=name,name picks some. */
class Shots {
    /** Pretends to play, silently and as fast as asked. */
    class Mute : Engine { override var listener: Engine.Listener? = null; private var p: Playable? = null; private var on = false; var at = 0L
        override val playing get() = on; override val waiting = false; override val positionMs get() = at; override val durationMs get() = (p?.track?.seconds ?: 0).takeIf { it > 0 }?.times(1000L) ?: 215_000L; override val bufferedMs get() = durationMs; override val format get() = "OPUS 48 kHz • output 48 kHz 16-bit"
        override fun load(p: Playable?, startMs: Long, play: Boolean) { this.p = p; on = play; if (at == 0L) at = startMs; listener?.changed() }; override fun next(p: Playable?) {}; override fun play() { on = true; listener?.changed() }; override fun pause() { on = false; listener?.changed() }; override fun seek(ms: Long) { at = ms }; override fun volume(v: Float) {}; override fun sound(s: SoundSettings) {}; override fun level(track: Track, lufs: Double?) {}; override fun release() {} }
    class Fake(override val form: Form, override val dir: File, val mute: Mute = Mute()) : Platform { override val version = "1.0.5"; override val cache = File(dir, "cache"); override val country = "IN"; override val language = "en"; override val hasVoice get() = form != Form.Desk
        override fun font(weight: FontWeight) = androidx.compose.ui.text.platform.Font("font/figtree_${weight.weight}.ttf", weight); override fun engine(cache: SongCache, key: (Track) -> String): Engine = mute; override fun badge() = Badge; override fun open(url: String) {}; override fun share(title: String, text: String) {}; override fun copy(text: String) {}; override fun pickText(done: (String) -> Unit) {}; override fun saveText(name: String, text: String, done: (Boolean) -> Unit) {}
        override suspend fun ownMusic(folders: List<String>) = emptyList<Track>(); override suspend fun store(song: File, t: Track, codec: String) = ""; override fun remove(file: String) {}; override fun secret(key: String): String? = null; override fun secret(key: String, value: String?) {}; override fun licences() = File("../licences/LICENCES.txt").takeIf { it.exists() }?.readText().orEmpty() }
    companion object { val out = File(System.getenv("SHOTS") ?: "build/shots").apply { mkdirs() }
        fun t(id: String, n: String, a: String, s: Int, art: String) = Track(id, n, listOf(Ref(a)), null, art, s) }

    @OptIn(ExperimentalComposeUiApi::class, InternalComposeUiApi::class)
    private suspend fun shoot(name: String, w: Int, h: Int, den: Float, app: Bbm, form: Form, secs: Double, menu: Menu? = null, more: suspend (ImageComposeScene) -> Unit = {}) {
        val sc = ImageComposeScene((w * den).toInt(), (h * den).toInt(), Density(den), coroutineContext = Dispatchers.Main) { BbmApp(app, form, still = true, start = menu) }
        val t0 = System.nanoTime(); while ((System.nanoTime() - t0) / 1e9 < secs) { sc.render(System.nanoTime() - t0); delay(25) }; more(sc)
        File(out, "$name.png").writeBytes(sc.render(System.nanoTime() - t0).encodeToData()!!.bytes); sc.close(); println("shot $name")
    }
    @Test fun all() = runBlocking(Dispatchers.Main) {
        val want = System.getenv("SHOT")?.split(',')?.map { it.trim() }.orEmpty(); fun w(n: String) = want.isEmpty() || want.any { n.startsWith(it) }
        val d = File("build/shots-data-${ProcessHandle.current().pid()}").apply { deleteRecursively(); mkdirs() }; YtMusic.region = "IN"; YtMusic.language = "en"
        fun app(f: Form) = Bbm(Fake(f, File(d, "${f.name}-${System.nanoTime()}")))
        // The songs for the pictures are asked for once and then kept: many quick questions make YouTube suspicious.
        suspend fun songs(q: String): List<Track> { val f = File(out.parentFile, "songs-${q.replace(' ', '-')}.json"); if (!f.exists()) f.writeText(json.encodeToString(withContext(Dispatchers.IO) { YtMusic.search(q, SearchKind.Songs).entries.filterIsInstance<Song>().map { it.track } })); return json.decodeFromString(f.readText()) }
        val top = songs("ap dhillon"); val pop = songs("coldplay"); val mix = top.zip(pop).flatMap { listOf(it.first, it.second) }
        val kept = File(out.parentFile, "albums.json").let { f -> if (!f.exists()) f.writeText(json.encodeToString(withContext(Dispatchers.IO) { YtMusic.search("arijit singh", SearchKind.Albums).entries.filterIsInstance<Tile>().map { it.card }.take(6) })); json.decodeFromString<List<Card>>(f.readText()) }
        fun Bbm.fill() { mix.take(14).reversed().forEach { library.like(it) }; kept.forEach { library.keep(it) }; mix.forEach { library.played(it) }; library.create("Road trip", mix.take(9)); library.create("Late nights", pop.take(8)); library.settings { it.copy(welcomed = true) }; val now = System.currentTimeMillis(); mix.take(16).forEachIndexed { i, x -> repeat(9 - i / 2) { library.listened(x, 180 + 7 * i) } } }
        suspend fun play(a: Bbm, l: List<Track>, at: Long = 62_000, i: Int = 0) { (a.platform as Fake).mute.at = at; a.player.play(l, i, "Road trip"); delay(300); a.platform.mute.let { it.at = at; it.load(Playable(l[i], Stream("x", "Opus", 160)), at, true) } }
        // The player's state is set by hand: nothing is fetched to be heard here.
        for ((f, n, s) in listOf(Triple(Form.Phone, "phone", Triple(412, 915, 2f)), Triple(Form.Desk, "desk", Triple(1320, 860, 1.25f)), Triple(Form.Tv, "tv", Triple(960, 540, 2f)),
            // A closed flip phone, a passport-shaped one, an open fold, a phone on its side, a tablet, a slim window.
            Triple(Form.Phone, "flip", Triple(360, 374, 2f)), Triple(Form.Phone, "pass", Triple(440, 610, 2f)), Triple(Form.Phone, "fold", Triple(750, 830, 1.5f)), Triple(Form.Phone, "side", Triple(915, 412, 1.5f)), Triple(Form.Phone, "tab", Triple(1280, 800, 1.25f)), Triple(Form.Desk, "slim", Triple(560, 720, 1.5f)))) {
            val (ww, hh, den) = s; suspend fun go(k: String, secs: Double = 6.0, menu: Menu? = null, set: suspend (Bbm) -> Unit) { val name = "$n-$k"; if (!w(name)) return; val a = app(f); a.fill(); set(a); shoot(name, ww, hh, den, a, f, secs, menu); a.scope.cancel() }
            go("home", 9.0) { play(it, mix) }; go("explore", 9.0) { it.nav.go(Page.Explore); play(it, mix) }; go("mine") { it.nav.go(Page.Mine); play(it, mix) }; go("search") { it.nav.go(Page.Search) }
            go("album") { it.open(kept[0]); play(it, mix) }; go("artist") { it.nav.go(Page.ArtistPage(pop[0].artists[0].id!!, "Coldplay")); play(it, mix) }
            go("player") { play(it, pop); it.nav.open = true }; go("lyrics") { play(it, pop, 95_000); it.nav.open = true; it.nav.side = "lyrics" }; go("queue") { play(it, mix); it.nav.open = true; it.nav.side = "queue" }
            go("vinyl") { a -> a.library.settings { it.copy(stage = Stage.Vinyl) }; play(a, top); a.nav.open = true }; go("orbit") { a -> a.library.settings { it.copy(stage = Stage.Orbit) }; play(a, mix, i = 2); a.nav.open = true }
            go("studio", 4.0, Menu.StudioMenu) { a -> a.library.sound { it.copy(sliders = Presets.equaliser.getValue("Bollywood"), bass = 0.3f, width = 0.2f) }; play(a, mix) }; go("settings", 4.0) { it.nav.go(Page.SettingsPage); play(it, mix) }; go("about", 5.0) { it.nav.go(Page.About); play(it, mix) }; go("about-dark", 5.0) { a -> a.library.settings { it.copy(look = Look.Dark) }; a.nav.go(Page.About); play(a, mix) }; go("numbers") { it.nav.go(Page.Rotation); play(it, mix) }; go("radio") { it.nav.go(Page.RadioPage); play(it, mix) }; go("concerts", 9.0) { it.nav.go(Page.ConcertsPage); play(it, mix) }; go("light", 9.0) { a -> a.library.settings { it.copy(look = Look.Light) }; play(a, mix) }
            go("menu", 4.0, Menu.ForSong(mix[0])) { play(it, mix) }; go("controls", 4.0, Menu.Controls) { play(it, mix) }; go("spot", 4.0) { play(it, mix); it.nav.spot = true }; go("rest") { play(it, mix); it.player.pause(); it.nav.open = true }; go("bent") { play(it, pop); it.fold = Fold(true, (hh * den * 0.49f).toInt(), (hh * den * 0.51f).toInt()); it.nav.open = true }; go("day-player") { a -> a.library.settings { it.copy(look = Look.Light) }; play(a, mix); a.nav.side = "queue" }
        }
        if (w("smiley")) { val a = app(Form.Phone); val sc = ImageComposeScene(1200, 420, Density(2f), coroutineContext = Dispatchers.Main) { androidx.compose.runtime.CompositionLocalProvider(LocalApp provides a) { BbmTheme(a, Form.Phone, false, null, true) { androidx.compose.foundation.layout.Row { Smiley(180.dp, pose = 0f); Smiley(180.dp, pose = 0.5f); Smiley(180.dp, pose = 1f); Smiley(50.dp, pose = 1f) } } } }; repeat(20) { sc.render(it * 100_000_000L); delay(25) }; File(out, "smiley.png").writeBytes(sc.render(3_000_000_000L).encodeToData()!!.bytes); sc.close(); a.scope.cancel(); println("shot smiley") }
        // The floating player in its three sizes, and Android's floating picture.
        for ((n, z) in listOf(372 to 92, 412 to 162, 312 to 312, 220 to 220).withIndex()) { val name = "float-$n"; if (!w(name)) continue; val a = app(Form.Desk); a.fill(); play(a, mix, i = 2); val sc = ImageComposeScene(z.first * 2, z.second * 2, Density(2f), coroutineContext = Dispatchers.Main) { if (n == 3) FloatingPicture(a) else SmallPlayer(a, n) {} }
            val t0 = System.nanoTime(); while ((System.nanoTime() - t0) / 1e9 < 4) { sc.render(System.nanoTime() - t0); delay(25) }; File(out, "$name.png").writeBytes(sc.render(System.nanoTime() - t0).encodeToData()!!.bytes); sc.close(); a.scope.cancel(); println("shot $name") }
    }
}
