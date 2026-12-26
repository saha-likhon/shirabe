package app.bbmplay

import android.graphics.Bitmap
import android.view.KeyEvent
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.*
import app.bbmplay.data.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/** The app on a phone or a television: every page opens, Back leads home, and a remote reaches everything. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp-xhdpi")
class WalkTest {
    // The simulator can't blur, and must meet its native side on this thread first; a TV has no touch.
    init { Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888).copyPixelsToBuffer(java.nio.ByteBuffer.allocateDirect(16)); androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().setInTouchMode(!BuildConfig.TV) }
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val app get() = (rule.activity.application as BbmApplication).bbm
    private fun pass(ms: Long) { rule.mainClock.autoAdvance = false; rule.mainClock.advanceTimeBy(ms); Thread.sleep(60) }
    private fun snap(n: String) { val v = rule.activity.window.decorView; val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888); v.draw(android.graphics.Canvas(b)); File(System.getProperty("java.io.tmpdir"), "bbm-android-$n.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 90, it) } }
    private fun key(k: Int, n: Int = 1) = repeat(n) { rule.runOnUiThread { rule.activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, k)); rule.activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, k)) }; pass(400) }
    private fun focused() = rule.onAllNodes(isFocused()).fetchSemanticsNodes().lastOrNull()?.config?.let { c -> (c.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.ContentDescription)?.firstOrNull() ?: c.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.Text)?.firstOrNull()?.text) }

    @Test fun everyPageAndHome() {
        app.library.settings { it.copy(glass = false) }; pass(1500); snap("home-${app.platform.form}")
        for (p in listOf(Page.Explore, Page.Search, Page.Mine, Page.Studio, Page.SettingsPage, Page.Rotation, Page.RadioPage, Page.ConcertsPage, Page.Mine2("liked"), Page.Licences)) { rule.runOnUiThread { app.nav.go(p) }; pass(900) }
        var n = 0; while (app.nav.canBack && n++ < 30) { rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }; pass(500) }
        assertEquals(Page.Home, app.nav.current.page); assertTrue("$n", n < 25)
    }
    @Test @Config(qualifiers = "w960dp-h540dp-land-television-xhdpi-keyshidden-dpad") fun aRemoteIsEnough() {
        Assume.assumeTrue(app.platform.form == Form.Tv);  pass(2500); println("first: ${focused()}"); snap("tv")
        key(KeyEvent.KEYCODE_DPAD_LEFT, 2); println("rail: ${focused()}"); key(KeyEvent.KEYCODE_DPAD_DOWN); println("down: ${focused()}"); val was = focused(); key(KeyEvent.KEYCODE_DPAD_CENTER); pass(1500); println("opened ${app.nav.current.page}, on ${focused()}"); assertNotEquals(Page.Home, app.nav.current.page); assertNotNull(was)
        key(KeyEvent.KEYCODE_DPAD_RIGHT); println("page: ${focused()}"); key(KeyEvent.KEYCODE_DPAD_DOWN); println("page: ${focused()}"); snap("tv2"); key(KeyEvent.KEYCODE_BACK); pass(800); assertEquals(Page.Home, app.nav.current.page); println("home again: ${focused()}"); assertNotNull(focused())
    }
}
