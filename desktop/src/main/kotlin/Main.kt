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
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.*
import androidx.compose.foundation.window.WindowDraggableArea
import app.bbmplay.ui.*
import kotlinx.coroutines.*
import java.io.File
import java.io.RandomAccessFile

object Mark : Painter() { override val intrinsicSize = Size(256f, 256f); override fun DrawScope.onDraw() = logo() }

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
    MediaKeys.start(app)
    application(exitProcessOnExit = true) {
        val st = rememberWindowState(width = 1320.dp, height = 860.dp, position = WindowPosition(Alignment.Center)); var shown by remember { mutableStateOf(true) }; var small by remember { mutableStateOf(false) }; val q by app.player.queue.collectAsState(); val s by app.player.state.collectAsState()
        val title = q.current?.takeIf { s.playing }?.let { "${it.title} • ${it.artist}" } ?: "BBM-play"
        fun quit() { app.library.save(); exitApplication() }
        Window({ if (s.playing && isTraySupported) shown = false else quit() }, st, shown && !small, title, Mark) {
            LaunchedEffect(Unit) { desk.window = window; window.minimumSize = java.awt.Dimension(420, 560); dark(window); while (true) { if (word.exists()) { val t = runCatching { word.readText() }.getOrDefault(""); word.delete(); shown = true; small = false; window.toFront(); if (t.isNotBlank() && t != "show") app.link(t) }; delay(700) } }
            BbmApp(app)
        }
        if (small) Window({ small = false }, rememberWindowState(width = 380.dp, height = 132.dp, position = WindowPosition(Alignment.BottomEnd)), title = title, icon = Mark, undecorated = true, transparent = true, alwaysOnTop = true, resizable = false) { WindowDraggableArea { SmallPlayer(app) { small = false } } }
        if (isTraySupported) Tray(Mark, tooltip = title, onAction = { shown = true; small = false }) { Item("Open") { shown = true; small = false }; Item("Small window") { small = true }; Separator(); Item(if (s.playing) "Pause" else "Play") { app.player.toggle() }; Item("Next") { app.player.next() }; Item("Previous") { app.player.previous() }; Separator(); Item("Quit") { quit() } }
    }
}

/** A dark title bar on Windows 10 and 11, to match the page. */
private fun dark(w: java.awt.Window) { if (!Desk.windows) return
    runCatching { val on = com.sun.jna.ptr.IntByReference(1); val h = com.sun.jna.platform.win32.WinDef.HWND(com.sun.jna.Native.getComponentPointer(w)); com.sun.jna.NativeLibrary.getInstance("dwmapi").getFunction("DwmSetWindowAttribute").invokeInt(arrayOf(h, 20, on.pointer, 4)) } }
