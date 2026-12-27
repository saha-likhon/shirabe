package app.bbmplay

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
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

/** The app that runs. */
internal var main: Desk? = null
@OptIn(ExperimentalComposeUiApi::class)
fun main(args: Array<String>) {
    System.setProperty("skiko.vsync.enabled", "true"); /* Room for a whole page of covers on the graphics chip: with less it lets go of pictures that are still in sight and sends them again and again. */ System.setProperty("skiko.gpu.resourceCacheLimit", "${512L shl 20}"); System.setProperty("awt.application.name", "1-wave"); System.setProperty("sun.awt.X11.XWMClass", "1-wave")
    runCatching { val f = Class.forName("sun.awt.X11.XToolkit").getDeclaredField("awtAppClassName"); f.isAccessible = true; f.set(null, "1-wave") }
    val desk = Desk(); desk.dir.mkdirs(); val word = File(desk.dir, "open.txt")
    // A second start hands its link over and leaves.
    val lock = runCatching { RandomAccessFile(File(desk.dir, "running"), "rw").channel.tryLock() }.getOrNull()
    if (lock == null) { word.writeText(args.joinToString(" ").ifEmpty { "show" }); return }
    word.delete(); if (args.isNotEmpty()) word.writeText(args.joinToString(" "))
    main = desk; val app = runBlocking(Dispatchers.Main) { Bbm(desk) }; desk.said = { app.say(it) }
    Runtime.getRuntime().addShutdownHook(Thread { app.library.save() })
    if (Desk.windows) runCatching { com.sun.jna.NativeLibrary.getInstance("shell32").getFunction("SetCurrentProcessExplicitAppUserModelID").invokeInt(arrayOf(com.sun.jna.WString("xskysharma.1wave"))) }
    pictures(desk, 160L shl 20); MediaKeys.start(app)
    application(exitProcessOnExit = true) {
        val box = remember { java.util.prefs.Preferences.userRoot().node("1-wave") }; val st = rememberWindowState(width = box.getInt("mw", 1320).coerceIn(560, 4000).dp, height = box.getInt("mh", 860).coerceIn(560, 3000).dp, position = WindowPosition(Alignment.Center)); var shown by remember { mutableStateOf(true) }; var small by desk::small; val q by app.player.queue.collectAsState(); val s by app.player.state.collectAsState(); val tray = rememberTrayState()
        val title = q.current?.takeIf { s.playing }?.let { "${it.title} • ${it.artist}" } ?: "1-wave"; var life by remember { mutableIntStateOf(0) }; val falls = remember { ArrayDeque<Long>() }
        fun quit() { app.library.save(); exitApplication() }; fun front() { shown = true; small = false; st.isMinimized = false; desk.window?.toFront() }
        LaunchedEffect(Unit) { desk.notes = { a, b -> tray.sendNotification(Notification(a, b)) }; snapshotFlow { st.size to st.placement }.collectLatest { (z, p) -> delay(600); if (p == WindowPlacement.Floating && z.isSpecified) { box.putInt("mw", z.width.value.toInt()); box.putInt("mh", z.height.value.toInt()) } } }
        // The large window makes room for the small one, and waits in the taskbar.
        val sc = rememberCoroutineScope(); fun leave(then: () -> Unit) { if (app.leaving) return; app.leaving = true; sc.launch { delay(140); then() } }
        // Hidden for a while, the app hands back the memory of its pictures; they are read from the disk again when it returns.
        LaunchedEffect(shown) { if (shown) app.leaving = false else { delay(20_000); forgetPictures(coil3.PlatformContext.INSTANCE); System.gc() } }
        LaunchedEffect(small) { if (small && shown) st.isMinimized = true }
        // A fault in one picture must never end the music: it is written down, and the window is drawn anew from the start page.
        val guard = remember { WindowExceptionHandlerFactory { w -> WindowExceptionHandler { e -> runCatching { File(desk.dir, "faults.txt").let { f -> if (f.length() > 200_000) f.delete(); f.appendText("${java.time.Instant.now()} ${desk.version}\n${e.stackTraceToString()}\n") } }; e.printStackTrace(); val now = System.currentTimeMillis(); falls.addLast(now); while (falls.isNotEmpty() && now - falls.first() > 20_000) falls.removeFirst(); if (falls.size > 4) { app.library.save(); w.dispose(); throw e }; app.nav.fresh(); life++ } } }
        CompositionLocalProvider(LocalWindowExceptionHandlerFactory provides guard) { key(life) {
            Window({ leave { if ((s.playing || small) && (isTraySupported || small)) shown = false else quit() } }, st, shown, title, Mark) {
                LaunchedEffect(Unit) { desk.window = window; MediaKeys.raise = { front() }; MediaKeys.quit = { quit() }; if (life == 0) MediaKeys.panel(app, window); window.minimumSize = java.awt.Dimension(420, 560); dark(window); while (true) { if (word.exists()) { val t = runCatching { word.readText() }.getOrDefault(""); word.delete(); front(); if (t.isNotBlank() && t != "show") app.link(t) }; delay(700) } }
                BbmApp(app)
            }
            if (small) Floating(app, title, { small = false; if (!shown && !isTraySupported) front() }) { front(); if (q.current != null) app.nav.show() } } }
        if (isTraySupported) Tray(Mark, tray, title, onAction = { front() }) { Item("Open") { front() }; Item("Small window") { small = true }; Separator(); Item(if (s.playing) "Pause" else "Play") { app.player.toggle() }; Item("Next") { app.player.next() }; Item("Previous") { app.player.previous() }; Separator(); Item("Quit") { quit() } }
    }
}

/** The small player's own window: always on top, any size, taken by any edge. It clings to the rims of the screen and remembers its place, size and pin. */
@Composable private fun Floating(app: Bbm, title: String, close: () -> Unit, large: () -> Unit) { val box = remember { java.util.prefs.Preferences.userRoot().node("1-wave") }; val shapes = listOf(DpSize(400.dp, 96.dp), DpSize(470.dp, 206.dp), DpSize(340.dp, 340.dp), DpSize(360.dp, 680.dp)); var pin by remember { mutableStateOf(box.getBoolean("pin", true)) }
    val st = rememberWindowState(size = DpSize(box.getInt("w", 470).coerceIn(200, 1600).dp, box.getInt("h", 206).coerceIn(80, 1400).dp), position = box.getInt("x", Int.MIN_VALUE).let { if (it == Int.MIN_VALUE) WindowPosition(Alignment.BottomEnd) else WindowPosition(it.dp, box.getInt("y", 0).dp) })
    Window(close, st, title = title, icon = Mark, undecorated = true, transparent = true, alwaysOnTop = pin, resizable = true) {
        fun bounds(): java.awt.Rectangle { val g = window.graphicsConfiguration; val i = java.awt.Toolkit.getDefaultToolkit().getScreenInsets(g); return g.bounds.let { java.awt.Rectangle(it.x + i.left, it.y + i.top, it.width - i.left - i.right, it.height - i.top - i.bottom) } }
        // Close to a rim it slides against it; beyond the screen it comes back.
        fun keep() { val b = bounds(); val w = window.width; val h = window.height; val near = 26; var x = window.x; var y = window.y; if (x < b.x + near) x = b.x; if (x + w > b.x + b.width - near) x = maxOf(b.x, b.x + b.width - w); if (y < b.y + near) y = b.y; if (y + h > b.y + b.height - near) y = maxOf(b.y, b.y + b.height - h); if (x != window.x || y != window.y) st.position = WindowPosition(x.dp, y.dp); box.putInt("x", x); box.putInt("y", y); box.putInt("w", w); box.putInt("h", h) }
        LaunchedEffect(Unit) { window.minimumSize = java.awt.Dimension(200, 80); snapshotFlow { st.position to st.size }.collectLatest { delay(280); keep() } }
        val sc = rememberCoroutineScope()
        /** The next shape, growing towards the middle of the screen. */
        fun turn() { val now = shapes.indices.minByOrNull { kotlin.math.abs(shapes[it].width.value - window.width) + kotlin.math.abs(shapes[it].height.value - window.height) } ?: 0; val to = shapes[(now + 1) % shapes.size]; val b = bounds(); val w0 = window.width; val h0 = window.height; val x0 = window.x; val y0 = window.y; val right = x0 + w0 / 2 > b.x + b.width / 2; val low = y0 + h0 / 2 > b.y + b.height / 2
            sc.launch { androidx.compose.animation.core.animate(0f, 1f, animationSpec = androidx.compose.animation.core.tween(240)) { k, _ -> val w = (w0 + (to.width.value - w0) * k).toInt(); val h = (h0 + (to.height.value - h0) * k).toInt(); st.size = DpSize(w.dp, h.dp); st.position = WindowPosition((if (right) x0 + w0 - w else x0).dp, (if (low) y0 + h0 - h else y0).dp) } } }
        WindowDraggableArea(Modifier.fillMaxSize()) { SmallPlayer(app, pin, { pin = !pin; box.putBoolean("pin", pin) }, { turn() }, close, large) } } }

/** A dark title bar on Windows 10 and 11, to match the page. */
private fun dark(w: java.awt.Window) { if (!Desk.windows) return
    runCatching { val on = com.sun.jna.ptr.IntByReference(1); val h = com.sun.jna.platform.win32.WinDef.HWND(com.sun.jna.Native.getComponentPointer(w)); com.sun.jna.NativeLibrary.getInstance("dwmapi").getFunction("DwmSetWindowAttribute").invokeInt(arrayOf(h, 20, on.pointer, 4)) } }
