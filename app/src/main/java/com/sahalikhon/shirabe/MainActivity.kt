package com.sahalikhon.shirabe

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.collectAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.activity.viewModels
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import com.sahalikhon.shirabe.data.AppForeground
import com.sahalikhon.shirabe.data.CrashLog
import com.sahalikhon.shirabe.data.Settings
import com.sahalikhon.shirabe.data.Song
import com.sahalikhon.shirabe.features.rememberCoverColor
import com.sahalikhon.shirabe.ui.AppViewModel
import com.sahalikhon.shirabe.ui.screens.ShirabeRoot
import com.sahalikhon.shirabe.ui.theme.ShirabeTheme

open class MainActivity : ComponentActivity() {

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
        // No blocking read before the first frame: the old
        // runBlocking(300ms) settings read delayed the first
        // frame and showed a blank white window on cold start.
        // The window splash (theme background + icon) covers the
        // gap, then Compose shows a branded loading state until
        // prefs arrive; the system theme is the default until then.
        setContent {
            val vm: AppViewModel = viewModelRef
            val prefs by vm.prefs.collectAsState()
            val prefsLoaded by vm.prefsLoaded.collectAsState()
            val themePrefs = prefs
            // English-only (Bengali removed 2026-12-27): no locale wrapper,
            // so LocalContext remains this Activity for launcher-result walks.
            // Cover-colour theming: only extracted while the
            // opt-in toggle is on, so the default theme is free.
            val currentSong by vm.currentSong.collectAsState()
            val coverColor = rememberCoverColor(
                artworkUrl = currentSong?.artworkUrl,
                enabled = themePrefs.coverColorTheme,
            )
            ShirabeTheme(prefs = themePrefs, coverColor = coverColor) {
                var showCrash by remember {
                    mutableStateOf(
                        CrashLog.hasPendingCrash(this@MainActivity),
                    )
                }
                if (showCrash) {
                    CrashScreen(
                        log = CrashLog.lastEntry(this@MainActivity)
                            ?: "No crash log found.",
                        onContinue = {
                            CrashLog.clearPending(this@MainActivity)
                            showCrash = false
                        },
                    )
                } else {
                    ShirabeRoot(vm)
                }
            }
        }
        // Only on a fresh start: on rotation/process recreation the
        // same intent would replay a shared song / shortcut route.
        if (savedInstanceState == null) runCatching { handleIntent(intent) }
    }

    override fun onStart() { super.onStart(); AppForeground.isForeground = true }
    override fun onStop() { AppForeground.isForeground = false; super.onStop() }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        runCatching { handleIntent(intent) }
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


@Composable
private fun CrashScreen(log: String, onContinue: () -> Unit) {
    val context = LocalContext.current
    Column(
        modifier = Modifier.fillMaxSize().padding(20.dp),
    ) {
        Text(
            "Shirabe crashed last time",
            style = MaterialTheme.typography.headlineSmall,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            "Log saved to Downloads/Shirabe-crash.txt",
            style = MaterialTheme.typography.bodyMedium,
        )
        Spacer(Modifier.height(12.dp))
        Text(
            log,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = {
                val clipboard = context.getSystemService(
                    android.content.ClipboardManager::class.java,
                )
                clipboard?.setPrimaryClip(
                    android.content.ClipData.newPlainText("Shirabe crash", log),
                )
            }) { Text("Copy log") }
            Button(onClick = {
                val intent = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, log)
                }
                runCatching {
                    context.startActivity(
                        Intent.createChooser(intent, "Share crash log"),
                    )
                }
            }) { Text("Share log") }
            Button(onClick = onContinue) { Text("Continue") }
        }
    }
}
