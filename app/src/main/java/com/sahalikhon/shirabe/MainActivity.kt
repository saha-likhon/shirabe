package com.sahalikhon.shirabe

import android.Manifest
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.content.res.Resources
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import com.sahalikhon.shirabe.data.Song
import com.sahalikhon.shirabe.ui.AppViewModel
import com.sahalikhon.shirabe.ui.screens.ShirabeRoot
import com.sahalikhon.shirabe.ui.theme.ShirabeTheme
import java.util.Locale

class MainActivity : ComponentActivity() {

    private var viewModelRef: AppViewModel? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        requestNotificationPermission()
        setContent {
            val vm: AppViewModel = viewModel()
            viewModelRef = vm
            val prefs by vm.prefs.collectAsState()
            val baseContext = LocalContext.current
            val localizedContext = remember(baseContext, prefs.language) {
                localized(baseContext, prefs.language)
            }
            CompositionLocalProvider(
                LocalContext provides localizedContext,
                LocalConfiguration provides localizedContext.resources.configuration,
            ) {
                ShirabeTheme(prefs = prefs) {
                    ShirabeRoot(vm)
                }
            }
        }
        handleIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        val vm = viewModelRef ?: return
        if (intent == null) return
        intent.getStringExtra("screen")?.let { vm.navigate(it) }
        val videoId = when (intent.action) {
            Intent.ACTION_VIEW -> intent.data?.let { uri ->
                uri.getQueryParameter("v")
                    ?: uri.lastPathSegment?.takeIf { uri.host?.contains("youtu.be") == true }
            }
            Intent.ACTION_SEND -> intent.getStringExtra(Intent.EXTRA_TEXT)?.let { text ->
                Regex("""(?:v=|youtu\.be/|shorts/)([A-Za-z0-9_-]{11})""")
                    .find(text)?.groupValues?.get(1)
            }
            else -> null
        }
        if (!videoId.isNullOrBlank()) {
            vm.playSong(Song(id = videoId, title = "Shared song", artist = ""))
        }
    }

    private fun requestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS,
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1001)
        }
    }

    private fun localized(base: Context, language: String): Context {
        val locale = Locale.forLanguageTag(language)
        Locale.setDefault(locale)
        val config = Configuration(base.resources.configuration)
        config.setLocale(locale)
        // NOT createConfigurationContext() directly: that returns a plain
        // ContextImpl whose base chain no longer reaches this Activity,
        // so anything that walks LocalContext to find the Activity
        // (rememberLauncherForActivityResult in Settings export/import)
        // crashes. The wrapper keeps baseContext = Activity.
        return LocalizedContextWrapper(base, config)
    }
}

/**
 * Locale override that keeps the Activity in the base-context chain:
 * resources/configuration come from a configuration context, everything
 * else (startActivity, findActivity walks, theme) delegates to [base].
 */
class LocalizedContextWrapper(
    base: Context,
    config: Configuration,
) : ContextWrapper(base) {
    private val localized: Context = base.createConfigurationContext(config)

    override fun getResources(): Resources = localized.resources

    override fun getAssets(): android.content.res.AssetManager =
        localized.resources.assets
}
