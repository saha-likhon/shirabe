package com.sahalikhon.shirabe

import android.app.Application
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
 * CI compiles this (assembleDebugAndroidTest) but does not run it:
 * no emulator in CI, so a screen that only crashes at runtime on a
 * phone still needs the device run.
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
            Screen.Tools, // Atelier hub + Sound tab
            Screen.Stats,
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

}
