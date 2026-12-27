package com.sahalikhon.shirabe

import android.Manifest
import android.content.Intent
import android.content.ComponentName
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import com.sahalikhon.shirabe.data.Song
import com.sahalikhon.shirabe.ui.AppViewModel
import com.sahalikhon.shirabe.ui.screens.ShirabeRoot
import com.sahalikhon.shirabe.ui.theme.ShirabeTheme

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
            LaunchedEffect(prefs.launcherIcon) { applyLauncherIcon(prefs.launcherIcon) }
            // English-only (Bengali removed 2026-12-27): no locale wrapper,
            // so LocalContext remains this Activity for launcher-result walks.
            ShirabeTheme(prefs = prefs) {
                ShirabeRoot(vm)
            }
        }
        handleIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    /**
     * Launcher-icon picker: enable exactly one MAIN/LAUNCHER component
     * (MainActivity itself for "default", else its activity-alias with a
     * companion-coloured adaptive icon). DONT_KILL_APP keeps us running.
     */
    private fun applyLauncherIcon(choice: String) {
        runCatching {
            val aliases = mapOf(
                "default" to ".MainActivity",
                "mint" to ".MainActivityMint",
                "lavender" to ".MainActivityLavender",
                "starlight" to ".MainActivityStarlight",
                "rose" to ".MainActivityRose",
            )
            val wanted = aliases[choice] ?: ".MainActivity"
            // Enable the wanted component first so the app never has no
            // launcher entry, then disable the rest.
            packageManager.setComponentEnabledSetting(
                ComponentName(this, packageName + wanted),
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                PackageManager.DONT_KILL_APP,
            )
            aliases.values.filter { it != wanted }.forEach { other ->
                packageManager.setComponentEnabledSetting(
                    ComponentName(this, packageName + other),
                    PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                    PackageManager.DONT_KILL_APP,
                )
            }
        }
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

}
