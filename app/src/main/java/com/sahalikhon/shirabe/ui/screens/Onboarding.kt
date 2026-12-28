package com.sahalikhon.shirabe.ui.screens

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.sahalikhon.shirabe.R
import com.sahalikhon.shirabe.data.DeviceMusic
import com.sahalikhon.shirabe.data.MusicSourceChoice
import com.sahalikhon.shirabe.ui.AppViewModel

/**
 * First-launch onboarding (owner request 2026-12-27), in the Figma
 * olive-black + lime identity with Shirabe's own wording: a welcome /
 * terms screen, then a "where do songs come from" choice. The terms
 * cards are reused in Settings > About so they can be re-read.
 */
private data class TermCard(val icon: ImageVector, val heading: String, val body: String)

private val termCards = listOf(
    TermCard(
        Icons.Filled.CloudOff,
        "One library, with or without internet",
        "The songs already on your phone are the heart of Shirabe: " +
            "they play happily with no connection at all. There is also " +
            "an optional Online section (YouTube Music) for discovering " +
            "more — that part needs internet, and it works signed-out " +
            "as a guest. Some features also contact other services " +
            "automatically while you use them (the full list is in " +
            "the \"Who Shirabe talks to online\" card below). " +
            "There are no ads and no personal tracking. " +
            "Anonymous usage stats are on by default (see below) " +
            "and can be turned off anytime in Settings. Signing in " +
            "to YouTube Music is entirely your call: it may go against " +
            "YouTube's Terms of Service, so the choice — and the risk — " +
            "is yours alone.",
    ),
    TermCard(
        Icons.Filled.Lock,
        "What is yours stays yours",
        "Shirabe reads the audio files that already live on your " +
            "phone, purely so it can list them and play them back to " +
            "you. Your songs, playlists, favorites and settings stay " +
            "on this device. What leaves the phone is only what the " +
            "cards below describe: requests to the online services " +
            "you use, and the anonymous usage stats while that " +
            "setting is on.",
    ),
    TermCard(
        Icons.Filled.MusicNote,
        "Permissions, in plain words",
        "Music access is how Shirabe finds the songs on your phone. " +
            "Notifications put the play/pause controls where you can " +
            "reach them. The optional \"display over other apps\" " +
            "permission exists for one thing only — the little " +
            "floating visualizer wave — and it is used only if you " +
            "switch that feature on yourself.",
    ),
    TermCard(
        Icons.Filled.GraphicEq,
        "Sound shaping, on your device",
        "The equalizer and the visualizer run inside Shirabe's own " +
            "audio pipeline, right here on your phone. A word of care: " +
            "very loud volume and extreme bass boosts can damage your " +
            "ears or your speaker. Enjoy it, but listen kindly.",
    ),
    TermCard(
        Icons.Filled.BarChart,
        "Anonymous stats, on by default",
        "To help improve Shirabe, anonymous usage stats are on " +
            "by default. Each play sends: a random install ID, a " +
            "random event ID, the song ID (device songs send the " +
            "word \"local\" instead), the song title and artist " +
            "— including for songs stored on your phone — the " +
            "exact date and time playback started, how many " +
            "seconds you listened, the app version, your Android " +
            "version, and your country (from your phone's locale " +
            "setting). Never your name, email, phone number, or " +
            "file paths. You can turn this off below or anytime " +
            "in Settings > Anonymous stats: turning it off " +
            "deletes anything not yet sent, plays made while it " +
            "is off are never uploaded later, and resetting the " +
            "random ID there also deletes the unsent queue. Your " +
            "own listening stats stay on this phone either way.",
    ),
    TermCard(
        Icons.Filled.CloudOff,
        "Who Shirabe talks to online",
        "YouTube Music (search, home, streaming; a random visitor " +
            "ID, and your sign-in cookie only if you sign in — it " +
            "stays on this phone). JioSaavn fallback (song title " +
            "and artist, when a stream fails; can be turned off). " +
            "SponsorBlock (the video ID, to skip sponsor segments; " +
            "can be turned off). LRCLIB and Lyrics.ovh (song " +
            "title and artist, for lyrics). MusicBrainz and " +
            "ListenBrainz (title and artist, for similar songs), " +
            "and Last.fm only if you add your own API key. " +
            "GitHub (update check). The anonymous stats server " +
            "(only while stats are on). Album-art image servers. " +
            "Nothing else, and no ads or trackers.",
    ),
    TermCard(
        Icons.Filled.Info,
        "The honest small print",
        "Shirabe comes as it is, with no warranty of any kind. You " +
            "are responsible for the files you choose to play and for " +
            "how you use the app. The developer cannot be held liable " +
            "for damage or lost data that comes from using it.",
    ),
    TermCard(
        Icons.Filled.Favorite,
        "Free, open, and yours to tinker with",
        "Shirabe is free and open-source software under the GPL-3.0 " +
            "licence. Use it, study how it works, share it, and make " +
            "it your own — all under that licence. Built with care, " +
            "so your music always has a home.",
    ),
)

/** The terms cards, shared by onboarding and Settings > About. */
@Composable
fun TermsCards() {
    Column {
        termCards.forEach { card ->
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 12.dp),
            ) {
                Column(Modifier.padding(18.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            card.icon,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(24.dp),
                        )
                        Spacer(Modifier.width(12.dp))
                        Text(
                            card.heading,
                            style = MaterialTheme.typography.titleMedium,
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        card.body,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun OnboardingHeader(title: String, subtitle: String) {
    Column(
        Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Image(
            painter = painterResource(R.drawable.shirabe_icon),
            contentDescription = null,
            modifier = Modifier
                .size(96.dp)
                .clip(CircleShape),
        )
        Spacer(Modifier.height(16.dp))
        Text(
            title,
            style = MaterialTheme.typography.headlineLarge,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            subtitle,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
fun OnboardingScreen(vm: AppViewModel) {
    val context = LocalContext.current
    var step by rememberSaveable { mutableIntStateOf(0) }
    // Back from source-choice returns to the terms step, not exit.
    BackHandler(enabled = step == 1) { step = 0 }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        vm.completeOnboarding(MusicSourceChoice.ALL_AUDIO, granted = granted)
    }
    val folderLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree(),
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION,
                )
            }
            vm.completeOnboarding(
                MusicSourceChoice.FOLDER,
                folderUri = uri.toString(),
            )
        }
    }

    val prefs by vm.prefs.collectAsState()
    Column(
        Modifier
            .fillMaxSize()
            .systemBarsPadding(),
    ) {
    LazyColumn(
        Modifier
            .weight(1f)
            .fillMaxWidth()
            .padding(horizontal = 20.dp),
    ) {
        item {
            Spacer(Modifier.height(36.dp))
            if (step == 0) {
                OnboardingHeader(
                    title = "Welcome to Shirabe",
                    subtitle = "Your music, tuned to you.\n" +
                        "A minute of plain talk before the first song.",
                )
                Spacer(Modifier.height(24.dp))
                TermsCards()
                Card(
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        Modifier.padding(18.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                "Anonymous usage stats",
                                style = MaterialTheme.typography.titleMedium,
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                "On by default, as described above. " +
                                    "Turn it off here or anytime in " +
                                    "Settings > Anonymous stats.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme
                                    .colorScheme.onSurfaceVariant,
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        Switch(
                            checked = prefs.anonymousStats,
                            onCheckedChange = { vm.setAnonymousStats(it) },
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                Text(
                    "You can read all of this again anytime in Settings > About.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
            } else {
                OnboardingHeader(
                    title = "Where should your songs come from?",
                    subtitle = "Pick a source now, change your mind " +
                        "whenever — the same choice lives in " +
                        "Settings > Library.",
                )
                Spacer(Modifier.height(24.dp))
                Card(
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.padding(18.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                Icons.Filled.Folder,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(24.dp),
                            )
                            Spacer(Modifier.width(12.dp))
                            Text(
                                "Just one folder",
                                style = MaterialTheme.typography.titleMedium,
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "Point Shirabe at a single folder and only " +
                                "the songs inside it will show up. " +
                                "Nothing outside it is touched.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                Button(
                    onClick = { folderLauncher.launch(null) },
                    shape = RoundedCornerShape(999.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(54.dp),
                ) {
                    Text(
                        "Choose a folder",
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
                Spacer(Modifier.height(20.dp))
                Card(
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.padding(18.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                Icons.Filled.LibraryMusic,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(24.dp),
                            )
                            Spacer(Modifier.width(12.dp))
                            Text(
                                "Every song on this phone",
                                style = MaterialTheme.typography.titleMedium,
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "Let Shirabe look across your phone and SD " +
                                "card and gather every song it finds, " +
                                "automatically.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                OutlinedButton(
                    onClick = { permissionLauncher.launch(DeviceMusic.permission) },
                    shape = RoundedCornerShape(999.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(54.dp),
                ) {
                    Text(
                        "Allow all audio",
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
                Spacer(Modifier.height(10.dp))
                TextButton(
                    onClick = { vm.completeOnboarding(MusicSourceChoice.SKIPPED) },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        "Skip for now",
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
            }
            Spacer(Modifier.height(36.dp))
        }
    }
    // Sticky bottom action: always reachable without scrolling
    // through every card first.
    Column(Modifier.padding(horizontal = 20.dp, vertical = 12.dp)) {
        if (step == 0) {
            Button(
                onClick = { step = 1 },
                shape = RoundedCornerShape(999.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp),
            ) {
                Text(
                    "Sounds good — start listening",
                    style = MaterialTheme.typography.labelLarge,
                )
            }
        } else {
            TextButton(
                onClick = { vm.completeOnboarding(MusicSourceChoice.SKIPPED) },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    "Skip for now",
                    style = MaterialTheme.typography.labelLarge,
                )
            }
        }
    }
    }
}
