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
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.core.content.ContextCompat
import androidx.activity.viewModels
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import com.sahalikhon.shirabe.data.CrashLog
import com.sahalikhon.shirabe.data.Song
import com.sahalikhon.shirabe.ui.AppViewModel
import com.sahalikhon.shirabe.ui.screens.ShirabeRoot
import com.sahalikhon.shirabe.ui.theme.ShirabeTheme

class MainActivity : ComponentActivity() {

    private val viewModelRef: AppViewModel by viewModels()
    private var notificationAsked = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        CrashLog.install(this)
        enableEdgeToEdge()
        // Ask for notifications only after onboarding is accepted, so
        // the first thing a new user sees is the Welcome screen, not a
        // permission dialog.
        lifecycleScope.launch {
            combine(viewModelRef.prefsLoaded, viewModelRef.prefs) { loaded, prefs ->
                loaded && prefs.onboardingAccepted
            }.collect { ready ->
                // (flow errors are contained in Settings/ViewModel)
                if (ready && !notificationAsked) {
                    notificationAsked = true
                    requestNotificationPermission()
                }
            }
        }
        resetLauncherIcon()
        setContent {
            val vm: AppViewModel = viewModelRef
            val prefs by vm.prefs.collectAsState()
            // English-only (Bengali removed 2026-12-27): no locale wrapper,
            // so LocalContext remains this Activity for launcher-result walks.
            ShirabeTheme(prefs = prefs) {
                ShirabeRoot(vm)
            }
        }
        // Only on a fresh start: on rotation/process recreation the
        // same intent would replay a shared song / shortcut route.
        if (savedInstanceState == null) runCatching { handleIntent(intent) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        runCatching { handleIntent(intent) }
    }

    /**
     * Companion/launcher-icon picker removed (2026-12-27): restore the
     * default launcher component in case a companion-coloured alias was
     * enabled by an older build. Aliases stay in the manifest (disabled)
     * so an upgraded install never loses its launcher entry.
     */
    private fun resetLauncherIcon() {
        runCatching {
            packageManager.setComponentEnabledSetting(
                ComponentName(this, packageName + ".MainActivity"),
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                PackageManager.DONT_KILL_APP,
            )
            listOf("Mint", "Lavender", "Starlight", "Rose").forEach { name ->
                packageManager.setComponentEnabledSetting(
                    ComponentName(this, packageName + ".MainActivity" + name),
                    PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                    PackageManager.DONT_KILL_APP,
                )
            }
        }
    }

    private fun handleIntent(intent: Intent?) {
        val vm = viewModelRef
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
        if (!videoId.isNullOrBlank() &&
            videoId.matches(Regex("[A-Za-z0-9_-]{11}"))
        ) {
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
