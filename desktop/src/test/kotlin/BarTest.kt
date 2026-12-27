package app.bbmplay

import androidx.compose.ui.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.unit.*
import app.bbmplay.data.*
import app.bbmplay.ui.*
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test
import java.io.File

/** Wherever one presses on the song at the foot, the player opens; only the keys keep their own work. */
class BarTest {
    @OptIn(ExperimentalComposeUiApi::class, InternalComposeUiApi::class)
    private fun on(w: Int, h: Int, density: Float, form: Form, f: suspend (Bbm, suspend (Offset) -> Unit) -> Unit) = runBlocking(Dispatchers.Main) { val d = File("build/bar${System.nanoTime()}").apply { mkdirs() }
        val app = Bbm(Shots.Fake(form, d)); val l = List(5) { Track("s$it", "Song $it", listOf(Ref("Singer")), seconds = 200) }; app.library.settings { it.copy(welcomed = true, updates = false) }; app.player.play(l, 0, "Try")
        val sc = ImageComposeScene(w, h, Density(density), coroutineContext = Dispatchers.Main) { BbmApp(app, form) }; var t = 0L
        suspend fun run(n: Int) = repeat(n) { t += 16_666_667; sc.render(t).close(); delay(4) }
        run(40); f(app) { at -> run(22); sc.sendPointerEvent(PointerEventType.Move, at); run(2); sc.sendPointerEvent(PointerEventType.Press, at); run(2); sc.sendPointerEvent(PointerEventType.Release, at); run(8) }; sc.close(); app.scope.cancel(); d.deleteRecursively(); Unit }
    /** Every place along the bar, one after another. What opens nothing has to be a key. */
    private suspend fun walk(app: Bbm, press: suspend (Offset) -> Unit, step: Float): Pair<Int, Int> { var opened = 0; var all = 0; val b = app.nav.bar!!; var x = b.left + b.height / 2; while (x < b.right - b.height / 3) { app.nav.close(); app.nav.menu = false; press(Offset(x, b.center.y)); all++; if (app.nav.open) opened++; x += step }; return opened to all }
    @Test fun wide() = on(1320, 860, 1f, Form.Desk) { app, press -> val b = app.nav.bar!!; val c = app.nav.thumb!!; press(c.center); assertTrue("the picture", app.nav.open); app.nav.close(); press(Offset(c.right + 60, b.center.y)); assertTrue("the title", app.nav.open); app.nav.close(); press(Offset(b.center.x, b.top + 3)); assertTrue("the rim", app.nav.open); val (o, n) = walk(app, press, b.width / 10); println("wide: $o of $n"); assertTrue("$o of $n", o >= n / 3) }
    @Test fun phone() = on(734, 1600, 2f, Form.Phone) { app, press -> press(app.nav.thumb!!.center); assertTrue("the picture", app.nav.open); app.nav.close(); press(Offset(app.nav.thumb!!.right + 90, app.nav.bar!!.center.y)); assertTrue("the title", app.nav.open) }
}
