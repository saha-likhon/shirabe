package com.sahalikhon.shirabe.ui.screens

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.sp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.sahalikhon.shirabe.R
import com.sahalikhon.shirabe.data.DeviceMusic
import androidx.core.content.ContextCompat
import com.sahalikhon.shirabe.data.MusicSourceChoice
import com.sahalikhon.shirabe.features.ShirabeExpressive
import com.sahalikhon.shirabe.ui.AppViewModel
import com.sahalikhon.shirabe.ui.theme.BebasNeue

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
            "automatically while you use them (the main ones are " +
            "in the \"Who Shirabe talks to online\" card below; " +
            "Settings has the fuller details). " +
            "There are no ads. Anonymous usage stats are on by " +
            "default and can be turned off in Settings, where exactly " +
            "what is sent is listed. Signing in " +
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
            "on this device. What leaves the phone is requests to " +
            "the online services behind the features you use — " +
            "the cards below name the main ones, and Settings " +
            "describes them in fuller detail.",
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
            "GitHub (update check). Album-art image servers. No ads.",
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
                shape = RoundedCornerShape(28.dp),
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
                            tint = Color(0xFF171F0B),
                            modifier = Modifier
                                .size(44.dp)
                                .clip(CircleShape)
                                .background(Color(0xFFD7FA77))
                                .padding(10.dp),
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
            title.uppercase(),
            fontFamily = BebasNeue,
            fontSize = 44.sp,
            lineHeight = 44.sp,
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

/** Permission/source ticket row: lime circle icon, Allow/Allowed pill. */
@Composable
private fun TicketCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    allowed: Boolean,
    onAllow: () -> Unit,
) {
    Card(
        shape = ShirabeExpressive.cardShape,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier
                    .size(46.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary)
                    .padding(11.dp),
            )
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.width(10.dp))
            Surface(
                shape = CircleShape,
                color = if (allowed) {
                    MaterialTheme.colorScheme.primaryContainer
                } else {
                    MaterialTheme.colorScheme.surfaceContainerHighest
                },
                modifier = Modifier.clickable { onAllow() },
            ) {
                Text(
                    if (allowed) "Allowed" else "Allow",
                    style = MaterialTheme.typography.labelLarge,
                    color = if (allowed) {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                )
            }
        }
    }
}

@Composable
fun OnboardingScreen(vm: AppViewModel) {
    val context = LocalContext.current
    var step by rememberSaveable { mutableIntStateOf(0) }
    // Back from source-choice returns to the terms step, not exit.
    BackHandler(enabled = step == 1) { step = 0 }

    // Ticket states: Allow marks the ticket, the big Continue pill
    // finishes onboarding with the chosen source.
    var musicAllowed by rememberSaveable {
        mutableStateOf(DeviceMusic.hasPermission(context))
    }
    var notificationsAllowed by rememberSaveable {
        mutableStateOf(
            Build.VERSION.SDK_INT < 33 ||
                ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.POST_NOTIFICATIONS,
                ) == PackageManager.PERMISSION_GRANTED,
        )
    }
    var folderUri by rememberSaveable { mutableStateOf("") }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted -> musicAllowed = granted }
    val notificationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted -> notificationsAllowed = granted }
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
            folderUri = uri.toString()
        }
    }
    val finish: () -> Unit = {
        when {
            folderUri.isNotBlank() -> vm.completeOnboarding(
                MusicSourceChoice.FOLDER,
                folderUri = folderUri,
            )
            musicAllowed -> vm.completeOnboarding(
                MusicSourceChoice.ALL_AUDIO,
                granted = true,
            )
            else -> vm.completeOnboarding(MusicSourceChoice.SKIPPED)
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .systemBarsPadding(),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = 20.dp, end = 8.dp, top = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "Step ${step + 1} of 2",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            if (step == 1) {
                TextButton(
                    onClick = {
                        vm.completeOnboarding(MusicSourceChoice.SKIPPED)
                    },
                ) {
                    Text("Skip")
                }
            }
        }
        // Wavy expressive progress (own design, olive-lime identity)
        Canvas(
            Modifier
                .fillMaxWidth()
                .height(28.dp)
                .padding(horizontal = 20.dp),
        ) {
            val path = Path()
            val steps = 40
            for (i in 0..steps) {
                val x = size.width * i / steps
                val y = size.height / 2 +
                    kotlin.math.sin(i * 0.9f) * size.height * 0.28f
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            drawPath(path, Color(0xFF454C38), style = Stroke(width = 6f))
            val done = if (step == 0) 0.5f else 1f
            val donePath = Path()
            val doneSteps = (steps * done).toInt()
            for (i in 0..doneSteps) {
                val x = size.width * i / steps
                val y = size.height / 2 +
                    kotlin.math.sin(i * 0.9f) * size.height * 0.28f
                if (i == 0) donePath.moveTo(x, y) else donePath.lineTo(x, y)
            }
            drawPath(donePath, Color(0xFFD7FA77), style = Stroke(width = 8f))
        }
        LazyColumn(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 20.dp),
        ) {
            item {
                Spacer(Modifier.height(28.dp))
                if (step == 0) {
                    OnboardingHeader(
                        title = "Welcome to Shirabe",
                        subtitle = "Your music, tuned to you.\n" +
                            "A minute of plain talk before the first song.",
                    )
                    Spacer(Modifier.height(24.dp))
                    TermsCards()
                    Spacer(Modifier.height(12.dp))
                    Text(
                        "You can read all of this again anytime in Settings > About.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else {
                    val accentColor = MaterialTheme.colorScheme.primary
                    Text(
                        buildAnnotatedString {
                            append("ONE TAP\nTO HEAR\n")
                            withStyle(SpanStyle(color = accentColor)) {
                                append("EVERYTHING")
                            }
                        },
                        fontFamily = BebasNeue,
                        fontSize = 64.sp,
                        lineHeight = 62.sp,
                    )
                    Spacer(Modifier.height(12.dp))
                    Text(
                        "Shirabe needs a few permissions to find " +
                            "your music and keep it playing. Pick a " +
                            "source now, change your mind whenever — " +
                            "the same choice lives in Settings > Library.",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(24.dp))
                    TicketCard(
                        icon = Icons.Filled.LibraryMusic,
                        title = "Music & audio",
                        subtitle = "Scan your songs — every song on " +
                            "this phone and SD card, automatically",
                        allowed = musicAllowed,
                        onAllow = {
                            if (!musicAllowed) {
                                permissionLauncher.launch(
                                    DeviceMusic.permission,
                                )
                            }
                        },
                    )
                    Spacer(Modifier.height(12.dp))
                    TicketCard(
                        icon = Icons.Filled.Notifications,
                        title = "Notifications",
                        subtitle = "Playback controls where you can reach them",
                        allowed = notificationsAllowed,
                        onAllow = {
                            if (!notificationsAllowed &&
                                Build.VERSION.SDK_INT >= 33
                            ) {
                                notificationLauncher.launch(
                                    Manifest.permission.POST_NOTIFICATIONS,
                                )
                            }
                        },
                    )
                    Spacer(Modifier.height(12.dp))
                    TicketCard(
                        icon = Icons.Filled.Folder,
                        title = "Folders",
                        subtitle = "Pick your folders — only the songs " +
                            "inside them will show up",
                        allowed = folderUri.isNotBlank(),
                        onAllow = { folderLauncher.launch(null) },
                    )
                }
                Spacer(Modifier.height(28.dp))
            }
        }
        // Sticky bottom action: always reachable without scrolling
        // through every card first.
        Column(Modifier.padding(horizontal = 20.dp, vertical = 12.dp)) {
            Button(
                onClick = { if (step == 0) step = 1 else finish() },
                shape = RoundedCornerShape(999.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(58.dp),
            ) {
                Text(
                    "Continue",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                )
                Spacer(Modifier.width(8.dp))
                Icon(
                    Icons.AutoMirrored.Filled.ArrowForward,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                )
            }
            if (step == 1) {
                Spacer(Modifier.height(8.dp))
                Text(
                    "You can change these later in Settings",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}
