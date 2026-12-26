package app.bbmplay

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.*
import androidx.compose.foundation.window.WindowDraggableArea
import app.bbmplay.ui.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.collectLatest
import java.io.File
import java.io.RandomAccessFile

/** The badge, smooth at every size. */
val Badge: androidx.compose.ui.graphics.ImageBitmap by lazy { org.jetbrains.skia.Image.makeFromEncoded(Desk::class.java.getResourceAsStream("/raw/badge.webp")!!.use { it.readBytes() }).toComposeImageBitmap() }
object Mark : Painter() { override val intrinsicSize = Size(256f, 256f); override fun DrawScope.onDraw() = drawImage(Badge, dstSize = IntSize(size.width.toInt(), size.height.toInt()), filterQuality = androidx.compose.ui.graphics.FilterQuality.High) }

fun main(args: Array<String>) {
    System.setProperty("skiko.vsync.enabled", "true"); System.setProperty("awt.application.name", "BBM-play"); System.setProperty("sun.awt.X11.XWMClass", "bbm-play")
    runCatching { val f = Class.forName("sun.awt.X11.XToolkit").getDeclaredField("awtAppClassName"); f.isAccessible = true; f.set(null, "bbm-play") }
    val desk = Desk(); desk.dir.mkdirs(); val word = File(desk.dir, "open.txt")
    // A second start hands its link over and leaves.
    val lock = runCatching { RandomAccessFile(File(desk.dir, "running"), "rw").channel.tryLock() }.getOrNull()
    if (lock == null) { word.writeText(args.joinToString(" ").ifEmpty { "show" }); return }
    word.delete(); if (args.isNotEmpty()) word.writeText(args.joinToString(" "))
    val app = runBlocking(Dispatchers.Main) { Bbm(desk) }; desk.said = { app.say(it) }
    Runtime.getRuntime().addShutdownHook(Thread { app.library.save() })
    if (Desk.windows) runCatching { com.sun.jna.NativeLibrary.getInstance("shell32").getFunction("SetCurrentProcessExplicitAppUserModelID").invokeInt(arrayOf(com.sun.jna.WString("xskysharma.BBMplay"))) }
    MediaKeys.start(app)
    application(exitProcessOnExit = true) {
        val st = rememberWindowState(width = 1320.dp, height = 860.dp, position = WindowPosition(Alignment.Center)); var shown by remember { mutableStateOf(true) }; var small by desk::small; val q by app.player.queue.collectAsState(); val s by app.player.state.collectAsState()
        val title = q.current?.takeIf { s.playing }?.let { "${it.title} • ${it.artist}" } ?: "BBM-play"
        fun quit() { app.library.save(); exitApplication() }
        Window({ if (s.playing && isTraySupported) shown = false else quit() }, st, shown && !small, title, Mark) {
            LaunchedEffect(Unit) { desk.window = window; MediaKeys.raise = { shown = true; small = false; window.toFront() }; MediaKeys.quit = { quit() }; MediaKeys.panel(app, window); window.minimumSize = java.awt.Dimension(420, 560); dark(window); while (true) { if (word.exists()) { val t = runCatching { word.readText() }.getOrDefault(""); word.delete(); shown = true; small = false; window.toFront(); if (t.isNotBlank() && t != "show") app.link(t) }; delay(700) } }
            BbmApp(app)
        }
        if (small) Floating(app, title) { small = false }
        if (isTraySupported) Tray(Mark, tooltip = title, onAction = { shown = true; small = false }) { Item("Open") { shown = true; small = false }; Item("Small window") { small = true }; Separator(); Item(if (s.playing) "Pause" else "Play") { app.player.toggle() }; Item("Next") { app.player.next() }; Item("Previous") { app.player.previous() }; Separator(); Item("Quit") { quit() } }
    }
}

/** The small player: a strip, a card or a picture, always on top. It goes where it is put, stays on the screen, and remembers both. */
@Composable private fun Floating(app: Bbm, title: String, large: () -> Unit) { val box = remember { java.util.prefs.Preferences.userRoot().node("bbm-play") }; var size by remember { mutableIntStateOf(box.getInt("size", 1).coerceIn(0, 2)) }; val sizes = listOf(DpSize(372.dp, 92.dp), DpSize(412.dp, 162.dp), DpSize(312.dp, 312.dp))
    val st = rememberWindowState(size = sizes[size], position = box.getInt("x", Int.MIN_VALUE).let { if (it == Int.MIN_VALUE) WindowPosition(Alignment.BottomEnd) else WindowPosition(it.dp, box.getInt("y", 0).dp) })
    Window(large, st, title = title, icon = Mark, undecorated = true, transparent = true, alwaysOnTop = true, resizable = false) {
        fun keep() { val g = window.graphicsConfiguration; val b = g.bounds; val i = java.awt.Toolkit.getDefaultToolkit().getScreenInsets(g); val x = window.x.coerceIn(b.x + i.left, maxOf(b.x + i.left, b.x + b.width - i.right - window.width)); val y = window.y.coerceIn(b.y + i.top, maxOf(b.y + i.top, b.y + b.height - i.bottom - window.height)); if (x != window.x || y != window.y) st.position = WindowPosition(x.dp, y.dp); box.putInt("x", x); box.putInt("y", y) }
        LaunchedEffect(Unit) { snapshotFlow { st.position to st.size }.collectLatest { delay(350); keep() } }
        // It grows towards the middle of the screen, never over the edge.
        WindowDraggableArea { SmallPlayer(app, size, { val n = (size + 1) % 3; val g = window.graphicsConfiguration.bounds; val dx = (sizes[size].width - sizes[n].width).value.toInt(); val dy = (sizes[size].height - sizes[n].height).value.toInt(); val x = if (window.x + window.width / 2 > g.x + g.width / 2) window.x + dx else window.x; val y = if (window.y + window.height / 2 > g.y + g.height / 2) window.y + dy else window.y; size = n; box.putInt("size", n); st.size = sizes[n]; st.position = WindowPosition(x.dp, y.dp) }, large) } } }

/** A dark title bar on Windows 10 and 11, to match the page. */
private fun dark(w: java.awt.Window) { if (!Desk.windows) return
    runCatching { val on = com.sun.jna.ptr.IntByReference(1); val h = com.sun.jna.platform.win32.WinDef.HWND(com.sun.jna.Native.getComponentPointer(w)); com.sun.jna.NativeLibrary.getInstance("dwmapi").getFunction("DwmSetWindowAttribute").invokeInt(arrayOf(h, 20, on.pointer, 4)) } }
