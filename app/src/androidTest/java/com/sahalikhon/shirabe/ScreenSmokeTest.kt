package com.sahalikhon.shirabe

import android.app.Application
import android.content.ContextWrapper
import android.content.res.Configuration
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.sahalikhon.shirabe.data.Settings
import com.sahalikhon.shirabe.ui.AppViewModel
import com.sahalikhon.shirabe.ui.Screen
import com.sahalikhon.shirabe.ui.screens.ShirabeRoot
import com.sahalikhon.shirabe.ui.theme.ShirabeTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Smoke test: opens every screen and asserts it composes without
 * crashing (the Settings crash shipped because no test ever opened
 * Settings). Network/player may fail in the test environment — that is
 * fine, screens must still render their empty/error states.
 *
 * Run on a device/emulator: ./gradlew connectedDebugAndroidTest
 * Compile-only (no device): ./gradlew assembleDebugAndroidTest
 * CI currently runs assembleDebug only, so this does NOT run in CI yet.
 */
@RunWith(AndroidJUnit4::class)
class ScreenSmokeTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun everyScreenOpens() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val vm = AppViewModel(app)
        composeRule.setContent {
            ShirabeTheme(prefs = Settings.Prefs()) {
                ShirabeRoot(vm)
            }
        }
        val screens: List<Screen> = listOf(
            Screen.Home,
            Screen.Search,
            Screen.Library,
            Screen.Playlists,
            Screen.PlaylistDetail(1L),
            Screen.AlbumDetail("MPREb_smoke"),
            Screen.ArtistDetail("UCsmoke"),
            Screen.Downloads,
            Screen.Settings, // export/import launchers need the Activity
            Screen.Equalizer,
            Screen.NowPlaying,
            Screen.Lyrics,
            Screen.SignIn, // WebView last: it starts a network load
        )
        for (screen in screens) {
            composeRule.runOnUiThread { vm.goRoot(screen) }
            composeRule.waitForIdle()
            assertEquals(screen, vm.screen.value)
        }
    }

    /** Regression: locale wrapper must keep the Activity in the chain. */
    @Test
    fun localizedWrapperKeepsActivityChain() {
        val activity = composeRule.activity
        val config = Configuration(activity.resources.configuration)
        val wrapper = LocalizedContextWrapper(activity, config)
        var context: android.content.Context = wrapper
        var found: ComponentActivity? = null
        while (context is ContextWrapper) {
            if (context is ComponentActivity) {
                found = context
                break
            }
            context = context.baseContext
        }
        assertSame(activity, found)
    }
}
