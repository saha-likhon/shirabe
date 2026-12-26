package app.bbmplay

import app.bbmplay.audio.Repeat
import app.bbmplay.ui.resolveArt
import com.sun.jna.platform.win32.User32
import com.sun.jna.platform.win32.WinUser
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import org.freedesktop.dbus.annotations.DBusInterfaceName
import org.freedesktop.dbus.annotations.DBusMemberName
import org.freedesktop.dbus.connections.impl.DBusConnectionBuilder
import org.freedesktop.dbus.interfaces.DBusInterface
import org.freedesktop.dbus.interfaces.Properties
import org.freedesktop.dbus.types.Variant

/** The keys on keyboards and headsets: play, pause, next, previous. */
object MediaKeys {
    fun start(app: Bbm) { Thread({ runCatching { if (Desk.windows) windows(app) else linux(app) } }, "media-keys").apply { isDaemon = true; start() } }
    private fun on(app: Bbm, f: () -> Unit) { app.scope.launch { f() } }

    private fun windows(app: Bbm) {
        val u = User32.INSTANCE; val keys = listOf(0xB3 to { app.player.toggle() }, 0xB0 to { app.player.next() }, 0xB1 to { app.player.previous() }, 0xB2 to { app.player.pause() })
        keys.forEachIndexed { i, (k, _) -> u.RegisterHotKey(null, i + 1, 0x4000, k) }
        val m = WinUser.MSG(); while (u.GetMessage(m, null, 0, 0) > 0) if (m.message == 0x0312) keys.getOrNull(m.wParam.toInt() - 1)?.let { on(app, it.second) }
    }

    /** Linux desktops show the song and its cover in their own controls through this. */
    @DBusInterfaceName("org.mpris.MediaPlayer2") interface Root : DBusInterface { @DBusMemberName("Raise") fun raise(); @DBusMemberName("Quit") fun quit() }
    @Suppress("FunctionName") @DBusInterfaceName("org.mpris.MediaPlayer2.Player") interface Play : DBusInterface { fun Next(); fun Previous(); fun Pause(); fun PlayPause(); fun Stop(); fun Play(); fun Seek(x: Long); fun OpenUri(u: String) }
    class Mpris(private val app: Bbm) : Root, Play, Properties {
        override fun getObjectPath() = "/org/mpris/MediaPlayer2"; override fun isRemote() = false
        override fun raise() {}; override fun quit() {}
        override fun Next() = on(app) { app.player.next() }; override fun Previous() = on(app) { app.player.previous() }; override fun Pause() = on(app) { app.player.pause() }; override fun PlayPause() = on(app) { app.player.toggle() }; override fun Stop() = on(app) { app.player.pause() }; override fun Play() = on(app) { app.player.resume() }
        override fun Seek(x: Long) = on(app) { app.player.seek((app.player.positionMs + x / 1000).coerceAtLeast(0)) }; override fun OpenUri(u: String) = on(app) { app.link(u) }
        fun values(i: String): Map<String, Variant<*>> = if (i.endsWith(".Player")) { val q = app.player.queue.value; val s = app.player.state.value; val t = q.current
            mapOf("PlaybackStatus" to Variant(if (t == null) "Stopped" else if (s.playing) "Playing" else "Paused"), "LoopStatus" to Variant(when (q.repeat) { Repeat.Off -> "None"; Repeat.All -> "Playlist"; Repeat.One -> "Track" }), "Shuffle" to Variant(q.shuffled), "Rate" to Variant(1.0), "MinimumRate" to Variant(1.0), "MaximumRate" to Variant(1.0), "Volume" to Variant(app.library.data.value.settings.volume.toDouble()), "Position" to Variant(app.player.positionMs * 1000),
                "CanGoNext" to Variant(true), "CanGoPrevious" to Variant(true), "CanPlay" to Variant(t != null), "CanPause" to Variant(true), "CanSeek" to Variant(true), "CanControl" to Variant(true),
                "Metadata" to Variant(if (t == null) emptyMap() else buildMap<String, Variant<*>> { put("mpris:trackid", Variant(org.freedesktop.dbus.DBusPath("/app/bbmplay/track/${q.index}"))); put("xesam:title", Variant(t.title)); put("xesam:artist", Variant(t.artists.map { it.name }, "as")); t.album?.let { put("xesam:album", Variant(it.name)) }; put("mpris:length", Variant(app.player.durationMs * 1000)); resolveArt(app, t.art, 544)?.let { put("mpris:artUrl", Variant(it)) } }, "a{sv}")) }
            else mapOf("CanQuit" to Variant(false), "CanRaise" to Variant(false), "HasTrackList" to Variant(false), "Identity" to Variant("BBM-play"), "DesktopEntry" to Variant("bbm-play"), "SupportedUriSchemes" to Variant(listOf("https"), "as"), "SupportedMimeTypes" to Variant(emptyList<String>(), "as"))
        @Suppress("UNCHECKED_CAST") override fun <A : Any?> Get(i: String, n: String): A = values(i)[n]!! as A
        override fun <A : Any?> Set(i: String, n: String, v: A) { val x = (v as? Variant<*>)?.value ?: v; when (n) { "Volume" -> on(app) { app.player.volume((x as Double).toFloat().coerceIn(0f, 1f)) }; "Shuffle" -> on(app) { if (x != app.player.queue.value.shuffled) app.player.toggleShuffle() } } }
        override fun GetAll(i: String) = values(i)
    }
    private fun linux(app: Bbm) {
        val c = DBusConnectionBuilder.forSessionBus().build(); val m = Mpris(app); c.exportObject("/org/mpris/MediaPlayer2", m); c.requestBusName("org.mpris.MediaPlayer2.bbmplay")
        app.scope.launch(Dispatchers.IO) { combine(app.player.queue, app.player.state) { q, s -> Triple(q.current, s.playing, q.shuffled to q.repeat) }.distinctUntilChanged().collect { runCatching { c.sendMessage(Properties.PropertiesChanged("/org/mpris/MediaPlayer2", "org.mpris.MediaPlayer2.Player", m.values("org.mpris.MediaPlayer2.Player") - "Position", emptyList())) } } }
    }
}
