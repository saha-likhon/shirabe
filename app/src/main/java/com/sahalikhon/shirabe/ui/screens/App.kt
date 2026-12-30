package com.sahalikhon.shirabe.ui.screens

import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.draw.drawBehind
import androidx.compose.foundation.layout.navigationBarsPadding
import android.app.Activity
import android.content.Intent
import android.speech.RecognizerIntent
import android.widget.Toast
import android.net.Uri
import android.provider.Settings as AndroidSettings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Shape
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.PlaylistPlay
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.Sort
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import coil.compose.AsyncImage
import com.sahalikhon.shirabe.BuildConfig
import com.sahalikhon.shirabe.R
import com.sahalikhon.shirabe.data.AlbumItem
import com.sahalikhon.shirabe.data.ArtistItem
import com.sahalikhon.shirabe.data.DeviceMusic
import com.sahalikhon.shirabe.data.SongSort
import com.sahalikhon.shirabe.data.sortSongs
import com.sahalikhon.shirabe.data.LocalAudioInfo
import com.sahalikhon.shirabe.data.DownloadManager
import com.sahalikhon.shirabe.data.MusicSourceChoice
import com.sahalikhon.shirabe.data.Shelf
import com.sahalikhon.shirabe.data.Song
import com.sahalikhon.shirabe.data.db.PlaylistEntity
import com.sahalikhon.shirabe.features.AdaptiveContent
import com.sahalikhon.shirabe.features.AnimatedLikeButton
import com.sahalikhon.shirabe.features.HomeNowPlayingCard
import com.sahalikhon.shirabe.features.LocalBottomChromeInset
import com.sahalikhon.shirabe.features.LocalHazeState
import com.sahalikhon.shirabe.features.frostedGlass
import com.sahalikhon.shirabe.features.AdaptiveTwoPane
import com.sahalikhon.shirabe.features.ConcertInfoSection
import com.sahalikhon.shirabe.features.ConcertRepo
import com.sahalikhon.shirabe.features.LinkDownloads
import com.sahalikhon.shirabe.features.PasteLinkBar
import com.sahalikhon.shirabe.features.PlayingIndicator
import com.sahalikhon.shirabe.features.ShirabeExpressive
import com.sahalikhon.shirabe.ui.theme.BebasNeue
import com.sahalikhon.shirabe.ui.AppViewModel
import com.sahalikhon.shirabe.ui.Screen
import com.sahalikhon.shirabe.widget.ShirabeWidgetProvider
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import java.util.Calendar
import kotlinx.coroutines.launch

fun formatDuration(sec: Int): String {
    if (sec <= 0) return ""
    val m = sec / 60
    val s = sec % 60
    return "%d:%02d".format(m, s)
}

fun formatMs(ms: Long): String = formatDuration((ms / 1000).toInt()).ifEmpty { "0:00" }

/**
 * Root composable: bottom navigation (Online/Library/Tools/Equalizer), mini
 * player above it, and routing for every [Screen]. The host activity should
 * forward launcher-shortcut extras to [AppViewModel.navigate].
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ShirabeRoot(vm: AppViewModel) {
    val screen by vm.screen.collectAsState()
    val currentSong by vm.currentSong.collectAsState()
    val rootIsPlaying by vm.isPlaying.collectAsState()
    val prefs by vm.prefs.collectAsState()
    val message by vm.message.collectAsState()
    val snackbar = remember { SnackbarHostState() }

    LaunchedEffect(message) {
        val text = message ?: return@LaunchedEffect
        snackbar.showSnackbar(text)
        vm.clearMessage()
    }

    // Widget palette mirrors accent + dynamic color; repaint it
    // whichever screen changed them (Settings or Atelier theme
    // packs), not only from Settings > Appearance.
    val widgetContext = LocalContext.current
    LaunchedEffect(prefs.accentChoice, prefs.dynamicColor) {
        runCatching { ShirabeWidgetProvider.updateAll(widgetContext) }
    }

    // First launch: welcome/terms + music-source choice, once.
    val prefsLoaded by vm.prefsLoaded.collectAsState()
    // What's New: shown once after an update. A fresh install (still
    // on onboarding) marks the version seen silently instead.
    LaunchedEffect(
        prefsLoaded,
        prefs.onboardingAccepted,
        prefs.whatsNewSeenVersion,
    ) {
        if (prefsLoaded && !prefs.onboardingAccepted &&
            prefs.whatsNewSeenVersion != BuildConfig.VERSION_NAME
        ) {
            vm.updateSettings {
                it.setWhatsNewSeenVersion(BuildConfig.VERSION_NAME)
            }
        }
    }
    if (!prefsLoaded) {
        // Branded loading state, never a blank white screen while
        // settings load on cold start.
        Box(
            Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background),
            contentAlignment = Alignment.Center,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Image(
                    painter = painterResource(R.drawable.shirabe_icon),
                    contentDescription = "Shirabe",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(96.dp)
                        .clip(RoundedCornerShape(24.dp)),
                )
                Spacer(Modifier.height(16.dp))
                Text(
                    "Shirabe",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                )
                Spacer(Modifier.height(16.dp))
                CircularProgressIndicator()
            }
        }
        return
    }
    if (!prefs.onboardingAccepted) {
        Box(
            Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background),
        ) {
            OnboardingScreen(vm)
        }
        return
    }

    if (prefs.whatsNewSeenVersion != BuildConfig.VERSION_NAME) {
        WhatsNewDialog(
            onDismiss = {
                vm.updateSettings {
                    it.setWhatsNewSeenVersion(BuildConfig.VERSION_NAME)
                }
            },
        )
    }

    // Ask for music access on app launch too (not only in Library),
    // once per launch, when the chosen source needs it and it is not
    // granted yet. Folder choice and Skip are respected.
    val rootContext = LocalContext.current
    var askedThisLaunch by rememberSaveable { mutableStateOf(false) }
    val launchPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) vm.scanDeviceSongs(force = true)
    }
    LaunchedEffect(prefs.musicSourceChoice) {
        if (!askedThisLaunch &&
            prefs.musicSourceChoice == MusicSourceChoice.ALL_AUDIO &&
            !DeviceMusic.hasPermission(rootContext)
        ) {
            askedThisLaunch = true
            launchPermissionLauncher.launch(DeviceMusic.permission)
        }
    }
    val canGoBack by vm.canGoBack.collectAsState()
    BackHandler(enabled = canGoBack) { vm.back() }

    val showChrome = screen !is Screen.NowPlaying && screen !is Screen.SignIn
    // Tablet / expanded WINDOW width (>= 840dp): list/detail
    // two-pane. Measured from the actual window (BoxWithConstraints),
    // not the physical screen, so split-screen/foldable postures
    // get the layout that fits the space Shirabe really has.
    // Frosted glass: screen content is the Haze backdrop source
    // and the mini-player/nav overlay it, so the blur samples the
    // real scrolling content. Scrollable screens pad their bottom
    // by the measured chrome height (LocalBottomChromeInset) so
    // nothing hides behind the glass.
    val hazeState = rememberHazeState()
    var chromeHeightPx by remember { mutableIntStateOf(0) }
    val density = LocalDensity.current
    val chromeInset = if (showChrome) {
        with(density) { chromeHeightPx.toDp() }
    } else {
        0.dp
    }
    CompositionLocalProvider(
        LocalHazeState provides hazeState,
        LocalBottomChromeInset provides chromeInset,
    ) {
    androidx.compose.foundation.layout.BoxWithConstraints(
        Modifier.fillMaxSize(),
    ) {
    val expandedWidth = maxWidth >= 840.dp
    // Nav bar shrinks while a list scrolls down and grows back on scroll up.
    var navCompact by remember { mutableStateOf(false) }
    val navScroll = remember {
        object : androidx.compose.ui.input.nestedscroll.NestedScrollConnection {
            override fun onPostScroll(
                consumed: androidx.compose.ui.geometry.Offset,
                available: androidx.compose.ui.geometry.Offset,
                source: androidx.compose.ui.input.nestedscroll.NestedScrollSource,
            ): androidx.compose.ui.geometry.Offset {
                if (consumed.y < -4f) navCompact = true
                if (consumed.y > 4f) navCompact = false
                return androidx.compose.ui.geometry.Offset.Zero
            }
        }
    }
    LaunchedEffect(screen) { navCompact = false }
    val navScale by animateFloatAsState(if (navCompact) 0.82f else 1f, label = "navScale")
    val twoPane = expandedWidth && showChrome && currentSong != null
    Box(Modifier.fillMaxSize().auroraBackground().nestedScroll(navScroll)) {
    Scaffold(
        containerColor = Color.Transparent,
        // Transparent has no matching content colour (black by default).
        contentColor = MaterialTheme.colorScheme.onBackground,
            snackbarHost = {
                SnackbarHost(snackbar) { data ->
                    Snackbar(
                        modifier = Modifier.padding(
                            start = 16.dp, end = 16.dp,
                            bottom = chromeInset + 16.dp,
                        ),
                    ) {
                        Text(
                            data.visuals.message,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            },
        ) { padding ->
            Box(
                Modifier
                    .fillMaxSize()
                    .padding(
                        top = padding.calculateTopPadding(),
                        // Two-pane player controls must stay clear
                        // of the nav; single-pane lists use the
                        // bottom inset inside their scroll content.
                        bottom = if (showChrome) chromeInset else 0.dp,
                    )
                    .hazeSource(hazeState),
            ) {
              if (twoPane) {
                AdaptiveTwoPane(
                    modifier = Modifier.fillMaxSize(),
                    primaryWeight = 0.55f,
                    primary = { ScreenContent(vm, screen) },
                    secondary = {
                        NowPlayingScreen(vm, embedded = true)
                    },
                )
              } else {
              AdaptiveContent(Modifier.fillMaxSize()) {
                AnimatedContent(
                    targetState = screen,
                    transitionSpec = {
                        // Fade-only, both directions short: the old
                        // spring fade-in over an instant fade-out
                        // left the outgoing screen ghosting over
                        // Home rows during back transitions.
                        fadeIn(androidx.compose.animation.core.tween(160, delayMillis = 120)) togetherWith
                            fadeOut(androidx.compose.animation.core.tween(120))
                    },
                    label = "screenTransition",
                ) { targetScreen ->
                // Opaque clipped surface per screen: outgoing and
                // incoming screens must never ghost through each other.
                Box(
                    Modifier
                        .fillMaxSize()
                ) {
                when (val s = targetScreen) {
                    Screen.Home -> HomeScreen(vm)
                    Screen.Search -> SearchScreen(vm)
                    Screen.Library -> LibraryScreen(vm)
                    Screen.Playlists -> PlaylistsScreen(vm)
                    is Screen.PlaylistDetail -> PlaylistDetailScreen(vm, s.id)
                    is Screen.AlbumDetail -> AlbumDetailScreen(vm, s.id, s.title, s.params)
                    is Screen.ArtistDetail -> ArtistDetailScreen(vm, s.id, s.name)
                    Screen.NowPlaying -> NowPlayingScreen(vm)
                    Screen.Lyrics -> LyricsScreen(vm)
                    Screen.Equalizer -> EqualizerScreen(vm)
                    Screen.Settings -> SettingsScreen(vm)
                    Screen.SignIn -> SignInScreen(vm)
                    Screen.Downloads -> DownloadsScreen(vm)
                    Screen.Stats -> StatsScreen(vm)
                    Screen.Tools -> ToolsScreen(vm)
                }
                }
                }
              }
              }
            }
        }
        if (showChrome) {
            Column(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .onSizeChanged { chromeHeightPx = it.height },
            ) {
                        if (currentSong != null && !twoPane) {
                            MiniPlayer(vm)
                        }
                        // Scaled in the draw layer only, so lists do not jump.
                        Box(
                            Modifier.graphicsLayer {
                                scaleX = navScale
                                scaleY = navScale
                                transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0.5f, 1f)
                            },
                        ) {
                            FloatingNav(vm, screen, hazeState, prefs.liquidGlass, prefs.frostedGlass)
                        }
            }
        }
        // Full-screen visualizer overlay: drawn over the whole app
        // (content, mini-player and nav) at the root Box level,
        // zero reserved layout space, touches pass through. This
        // replaces the old reserved bottom strip, which left a
        // blank gap above the mini-player while paused.
        // Settings has its own visualizer preview; the root
        // overlay there would duplicate it over the controls.
        if (currentSong != null && screen !is Screen.Settings) {
            FullScreenVisualizerOverlay(prefs, rootIsPlaying)
        }
        }
    }
    }
}

/** What's New cards, shown once per app version after an update. */
@Composable
private fun WhatsNewDialog(onDismiss: () -> Unit) {
    val cards = listOf(
        "Frosted glass blur" to
            "Liquid Glass now blurs the music scrolling behind " +
            "the mini-player and navigation bar for real. Turn it " +
            "on in Settings > Appearance.",
        "Cover colour" to
            "Let the current album cover tint the whole app. " +
            "Off by default; enable Cover colour in " +
            "Settings > Appearance.",
        "Choose your font" to
            "Inter, Plus Jakarta Sans, Hind Siliguri, system, " +
            "serif or monospace — pick in Settings > Appearance " +
            "and the whole app follows.",
        "Search settings" to
            "Type at the top of Settings to jump straight to any " +
            "option, highlighted where it lives.",
        "Seek from Home" to
            "The Home now-playing card shows elapsed and total " +
            "time with a slider you can drag to seek.",
        "A little heart" to
            "Liking a song now answers with a small heart burst, " +
            "in lists and in Now Playing.",
        "Full-screen visualizer" to
            "The wave now rises over the whole screen from the " +
            "bottom edge — soft and see-through so buttons and " +
            "text stay clear, touches pass straight through, and " +
            "it fades away when you pause. No strip, no gap.",
        "Sound Lab" to
            "Equalizer and Atelier > Sound now hold car EQ " +
            "(Android Auto / car Bluetooth, auto on and off), " +
            "AutoEq headphone correction for ~2,800 models, a " +
            "draggable parametric EQ, and bass, clarity, stereo " +
            "width and room controls.",
        "Listening modes" to
            "Slowed + reverb, sped up, 8D and sing-along chips " +
            "in Now Playing and Sound Lab, plus night volume " +
            "down to 1% in 1% steps.",
        "Import playlists" to
            "Atelier > Import brings a public Spotify, Apple " +
            "Music, Deezer, Tidal or JioSaavn playlist — or a CSV " +
            "file — into your library, matched song by song.",
        "Movie soundtracks & concerts" to
            "Atelier > Movie finds a film's soundtrack songs; " +
            "Atelier > Concerts streams and downloads FLAC live " +
            "concerts from the Internet Archive.",
        "Your own server" to
            "Atelier > Server connects your Navidrome/Subsonic " +
            "server: search, browse albums and play your own " +
            "collection inside Shirabe.",
        "Encrypted DNS & tagged downloads" to
            "Settings > Playback can route app lookups through " +
            "Cloudflare or Google encrypted DNS, and downloads " +
            "now carry their cover and lyrics inside the file " +
            "where the format allows.",
        "Master, lossless & USB DAC" to
            "One tap Master preset disables every effect and " +
            "restores your sound after. Lossless untouched path, " +
            "a Library Lossless/FLAC filter with bit depth and " +
            "sample rate, and USB DAC exact output (bit-perfect " +
            "on supported Android 14+ phones).",
    )
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text("What's new in Shirabe ${BuildConfig.VERSION_NAME}")
        },
        text = {
            Column(
                Modifier
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                cards.forEach { (title, body) ->
                    Card(
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme
                                .surfaceContainerHigh,
                        ),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(Modifier.padding(14.dp)) {
                            Text(
                                title,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                body,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme
                                    .onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = onDismiss) { Text("Got it") }
        },
    )
}

/** The routed screen, shared by single-pane and tablet two-pane. */
@Composable
private fun ScreenContent(vm: AppViewModel, screen: Screen) {
    when (val s = screen) {
        Screen.Home -> HomeScreen(vm)
        Screen.Search -> SearchScreen(vm)
        Screen.Library -> LibraryScreen(vm)
        Screen.Playlists -> PlaylistsScreen(vm)
        is Screen.PlaylistDetail -> PlaylistDetailScreen(vm, s.id)
        is Screen.AlbumDetail -> AlbumDetailScreen(vm, s.id, s.title, s.params)
        is Screen.ArtistDetail -> ArtistDetailScreen(vm, s.id, s.name)
        Screen.NowPlaying -> NowPlayingScreen(vm)
        Screen.Lyrics -> LyricsScreen(vm)
        Screen.Equalizer -> EqualizerScreen(vm)
        Screen.Settings -> SettingsScreen(vm)
        Screen.SignIn -> SignInScreen(vm)
        Screen.Downloads -> DownloadsScreen(vm)
        Screen.Stats -> StatsScreen(vm)
        Screen.Tools -> ToolsScreen(vm)
    }
}

/**
 * Liquid Glass surface: translucent tint + a slow animated sheen
 * sweeping across + bright rim border. Previously the toggle only
 * changed alpha 0.98 -> 0.82 over an opaque bar, so nothing visibly
 * moved. Alpha/sheen animate in/out when the toggle flips.
 */
@Composable
private fun Modifier.liquidGlass(enabled: Boolean, shape: Shape): Modifier {
    val glass by animateFloatAsState(
        targetValue = if (enabled) 1f else 0f,
        animationSpec = tween(450),
        label = "liquidGlass",
    )
    val transition = rememberInfiniteTransition(label = "liquidSheen")
    val sheen by transition.animateFloat(
        initialValue = -700f,
        targetValue = 1400f,
        animationSpec = infiniteRepeatable(
            animation = tween(4200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "liquidSheenX",
    )
    val base = MaterialTheme.colorScheme.surfaceContainerLow
    val rim = MaterialTheme.colorScheme.primary
    val alpha = 0.98f - 0.34f * glass
    return this
        .background(
            brush = Brush.linearGradient(
                colors = listOf(
                    base.copy(alpha = alpha),
                    base.copy(alpha = (alpha - 0.14f * glass).coerceAtLeast(0.45f)),
                    rim.copy(alpha = 0.16f * glass),
                    base.copy(alpha = alpha),
                ),
                start = Offset(sheen, 0f),
                end = Offset(sheen + 650f, 320f),
            ),
            shape = shape,
        )
        .border(
            width = 1.dp,
            color = rim.copy(alpha = 0.38f * glass),
            shape = shape,
        )
}

/** Soft colour behind every page: mint at the top, lavender lower down. */
@Composable
private fun Modifier.auroraBackground(): Modifier {
    val ground = MaterialTheme.colorScheme.background
    val strength = if (ground.luminance() > 0.5f) 0.42f else 0.16f
    return background(ground).drawBehind {
        fun light(color: Color, x: Float, y: Float) = drawRect(
            Brush.radialGradient(
                listOf(color.copy(alpha = strength), Color.Transparent),
                center = Offset(size.width * x, size.height * y),
                radius = size.width * 1.1f,
            ),
        )
        light(Color(0xFF8FE3C0), 1f, 0f)
        light(Color(0xFFB4A7FF), 0f, 0.6f)
    }
}

/** Floating pill of pages with search as a round button of its own. */
@Composable
private fun FloatingNav(
    vm: AppViewModel,
    screen: Screen,
    hazeState: dev.chrisbanes.haze.HazeState,
    liquid: Boolean,
    frosted: Boolean,
) {
    val colors = MaterialTheme.colorScheme

    @Composable
    fun Modifier.glass(): Modifier = clip(CircleShape)
        .frostedGlass(hazeState, liquid && frosted, colors.surfaceContainerLow)
        .liquidGlass(liquid, CircleShape)
        .border(1.dp, colors.onSurface.copy(alpha = 0.08f), CircleShape)

    @Composable
    fun Item(icon: ImageVector, label: String, selected: Boolean, to: Screen, modifier: Modifier) {
        Box(
            modifier
                .height(48.dp)
                .clip(CircleShape)
                .background(if (selected) colors.onSurface.copy(alpha = 0.10f) else Color.Transparent)
                .clickable(onClickLabel = label) { vm.goRoot(to) },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                icon,
                contentDescription = label,
                tint = if (selected) colors.onSurface else colors.onSurfaceVariant,
            )
        }
    }

    Row(
        Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(start = 14.dp, end = 14.dp, bottom = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(9.dp),
    ) {
        Row(Modifier.weight(1f).glass().padding(4.dp)) {
            Item(Icons.Filled.Language, stringResource(R.string.nav_online),
                screen is Screen.Home, Screen.Home, Modifier.weight(1f))
            Item(Icons.Filled.LibraryMusic, stringResource(R.string.nav_library),
                screen is Screen.Library || screen is Screen.Playlists ||
                    screen is Screen.PlaylistDetail || screen is Screen.Downloads ||
                    screen is Screen.Stats,
                Screen.Library, Modifier.weight(1f))
            Item(Icons.Filled.AutoAwesome, "Atelier",
                screen is Screen.Tools, Screen.Tools, Modifier.weight(1f))
            Item(Icons.Filled.GraphicEq, stringResource(R.string.nav_equalizer),
                screen is Screen.Equalizer, Screen.Equalizer, Modifier.weight(1f))
        }
        Box(Modifier.glass().padding(4.dp)) {
            Item(Icons.Filled.Search, "Search",
                screen is Screen.Search, Screen.Search, Modifier.width(48.dp))
        }
    }
}

/** Home timeline card; empty until a song is playing. */
@Composable
private fun HomeNowPlayingSection(vm: AppViewModel) {
    // Collect every flow before the early return: conditional
    // hook calls would corrupt the slot table when a song starts.
    val song by vm.currentSong.collectAsState()
    val isPlaying by vm.isPlaying.collectAsState()
    val positionMs by vm.positionMs.collectAsState()
    val durationMs by vm.durationMs.collectAsState()
    val current = song ?: return
    HomeNowPlayingCard(
        song = current,
        isPlaying = isPlaying,
        positionMs = positionMs,
        durationMs = durationMs,
        onTogglePlay = { vm.togglePlay() },
        onSeek = { vm.seekTo(it) },
        onOpen = { vm.go(Screen.NowPlaying) },
        onPrev = { vm.prev() },
        onNext = { vm.next() },
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp),
    )
}

@Composable
private fun MiniPlayer(vm: AppViewModel) {
    val song by vm.currentSong.collectAsState()
    val isPlaying by vm.isPlaying.collectAsState()
    val prefs by vm.prefs.collectAsState()
    val positionMs by vm.positionMs.collectAsState()
    val durationMs by vm.durationMs.collectAsState()
    val likedIds by vm.likedIds.collectAsState()
    val current = song ?: return
    Surface(
        // Liquid Glass mini-player: animated sheen + rim (see
        // Modifier.liquidGlass); surface itself stays transparent.
        color = Color.Transparent,
        // A transparent Surface has no content colour of its own, and a
        // shadow would show through it.
        contentColor = MaterialTheme.colorScheme.onSurface,
        shape = CircleShape,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 6.dp)
            .clip(CircleShape)
            .frostedGlass(
                LocalHazeState.current,
                prefs.liquidGlass && prefs.frostedGlass,
                MaterialTheme.colorScheme.surfaceContainerLow,
            )
            .liquidGlass(prefs.liquidGlass, CircleShape)
            .clickable { vm.go(Screen.NowPlaying) },
    ) {
        Column {
            Row(
                Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AsyncImage(
                    model = current.artworkUrl,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(52.dp)
                        .clip(CircleShape),
                )
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        current.title,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        current.artist,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                IconButton(onClick = { vm.toggleLike(current) }) {
                    Icon(
                        if (current.id in likedIds) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                        contentDescription = "Like",
                    )
                }
                FilledIconButton(
                    onClick = { vm.togglePlay() },
                    shape = CircleShape,
                    colors = IconButtonDefaults.filledIconButtonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                    ),
                    modifier = Modifier.size(48.dp),
                ) {
                    Icon(
                        if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                        contentDescription = if (isPlaying) "Pause" else "Play",
                    )
                }
                IconButton(onClick = { vm.next() }) {
                    Icon(Icons.Filled.SkipNext, contentDescription = "Next")
                }
            }
            LinearProgressIndicator(
                progress = {
                    if (durationMs > 0L) {
                        (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
                    } else {
                        0f
                    }
                },
                color = MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.onSurfaceVariant
                    .copy(alpha = 0.25f),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 32.dp)
                    .height(2.dp),
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScreenTopBar(title: String, vm: AppViewModel, showBack: Boolean? = null) {
    // Default: only show back when there is somewhere to go back to
    // (bottom-nav roots like Equalizer have an empty back stack).
    val canGoBack by vm.canGoBack.collectAsState()
    val effectiveShowBack = showBack ?: canGoBack
    TopAppBar(
        // The app Scaffold already clears the status bar.
        windowInsets = androidx.compose.foundation.layout.WindowInsets(0, 0, 0, 0),
        colors = androidx.compose.material3.TopAppBarDefaults.topAppBarColors(
            containerColor = Color.Transparent,
        ),
        title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.ExtraBold) },
        navigationIcon = {
            if (effectiveShowBack) {
                IconButton(onClick = { vm.back() }) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                }
            }
        },
    )
}

@Composable
fun LoadingOrError(loading: Boolean, error: String?) {
    if (loading) {
        Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
    }
    error?.let {
        Text(
            it,
            color = MaterialTheme.colorScheme.error,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        )
    }
}

/** One track row: artwork, title/artist, duration, like heart, overflow menu. */
@Composable
fun SongRow(
    vm: AppViewModel,
    song: Song,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // derivedStateOf booleans: a row recomposes only when ITS liked /
    // resolving / current / playing state flips, not on every
    // liked-set or song change across the whole list (item 27).
    val likedIdsState = vm.likedIds.collectAsState()
    val liked by remember(song.id, likedIdsState) {
        derivedStateOf { song.id in likedIdsState.value }
    }
    val resolvingSongIdState = vm.resolvingSongId.collectAsState()
    val resolving by remember(song.id, resolvingSongIdState) {
        derivedStateOf { resolvingSongIdState.value == song.id }
    }
    val currentSongState = vm.currentSong.collectAsState()
    val isCurrent by remember(song.id, currentSongState) {
        derivedStateOf { currentSongState.value?.id == song.id }
    }
    val isPlayingState = vm.isPlaying.collectAsState()
    val showPlaying by remember(isCurrent, isPlayingState) {
        derivedStateOf { isCurrent && isPlayingState.value }
    }
    val supportingText = remember(song.artist, song.durationSec, song.format) {
        listOf(
            song.artist,
            formatDuration(song.durationSec),
            song.format?.takeIf { song.isLocal } ?: "",
        )
            .filter { it.isNotBlank() }
            .joinToString(" • ")
    }
    var menuOpen by remember { mutableStateOf(false) }
    var playlistDialog by remember { mutableStateOf(false) }

    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = ShirabeExpressive.cardShape,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
    ) {
    ListItem(
        colors = ListItemDefaults.colors(
            containerColor = Color.Transparent,
        ),
        modifier = Modifier.clickable { onClick() },
        leadingContent = {
            Box(
                Modifier
                    .size(52.dp)
                    .clip(RoundedCornerShape(topStart = 18.dp, topEnd = 8.dp, bottomEnd = 18.dp, bottomStart = 8.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                contentAlignment = Alignment.Center,
            ) {
                if (song.artworkUrl.isNullOrBlank()) {
                    Icon(
                        Icons.Filled.LibraryMusic,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                AsyncImage(
                    model = song.artworkUrl,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(52.dp)
                        .clip(RoundedCornerShape(topStart = 18.dp, topEnd = 8.dp, bottomEnd = 18.dp, bottomStart = 8.dp)),
                )
                if (isCurrent) {
                    // Animated equalizer overlay on the current
                    // song's cover (still bars when paused).
                    Box(
                        Modifier
                            .align(Alignment.BottomEnd)
                            .padding(3.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(
                                MaterialTheme.colorScheme.surface
                                    .copy(alpha = 0.78f),
                            )
                            .padding(horizontal = 4.dp, vertical = 3.dp),
                    ) {
                        PlayingIndicator(isPlaying = showPlaying)
                    }
                }
            }
        },
        headlineContent = {
            Text(
                song.title,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                fontWeight = if (isCurrent) FontWeight.Bold
                else FontWeight.Normal,
                color = if (isCurrent) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.onSurface,
            )
        },
        supportingContent = {
            Text(
                supportingText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
        trailingContent = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (isCurrent) {
                    PlayingIndicator(isPlaying = showPlaying)
                    Spacer(Modifier.width(4.dp))
                }
                if (resolving) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(22.dp),
                        strokeWidth = 2.dp,
                    )
                    Spacer(Modifier.width(4.dp))
                }
                AnimatedLikeButton(
                    liked = liked,
                    onClick = { vm.toggleLike(song) },
                    burstKey = song.id,
                )
                Box {
                    IconButton(onClick = { menuOpen = true }) {
                        Icon(Icons.Filled.MoreVert, contentDescription = "More")
                    }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        DropdownMenuItem(
                            text = { Text("Play next") },
                            leadingIcon = { Icon(Icons.Filled.SkipNext, contentDescription = null) },
                            onClick = { menuOpen = false; vm.playNext(song) },
                        )
                        DropdownMenuItem(
                            text = { Text("Add to queue") },
                            leadingIcon = {
                                Icon(Icons.AutoMirrored.Filled.QueueMusic, contentDescription = null)
                            },
                            onClick = { menuOpen = false; vm.addToQueue(song) },
                        )
                        DropdownMenuItem(
                            text = { Text("Add to playlist") },
                            leadingIcon = {
                                Icon(Icons.AutoMirrored.Filled.PlaylistPlay, contentDescription = null)
                            },
                            onClick = { menuOpen = false; playlistDialog = true },
                        )
                        if (!song.isLocal) DropdownMenuItem(
                            text = { Text("Download") },
                            leadingIcon = { Icon(Icons.Filled.Download, contentDescription = null) },
                            onClick = { menuOpen = false; vm.download(song) },
                        )
                        if (song.albumId != null) {
                            DropdownMenuItem(
                                text = { Text("Go to album") },
                                leadingIcon = { Icon(Icons.Filled.Album, contentDescription = null) },
                                onClick = { menuOpen = false; vm.openAlbum(song.albumId, song.album ?: "") },
                            )
                        }
                        if (song.artistId != null) {
                            DropdownMenuItem(
                                text = { Text("Go to artist") },
                                leadingIcon = { Icon(Icons.Filled.Person, contentDescription = null) },
                                onClick = { menuOpen = false; vm.openArtist(song.artistId, song.artist) },
                            )
                        }
                    }
                }
            }
        },
    )
    }
    if (playlistDialog) {
        AddToPlaylistDialog(vm, song) { playlistDialog = false }
    }
}

@Composable
fun AddToPlaylistDialog(vm: AppViewModel, song: Song, onDismiss: () -> Unit) {
    val playlists by vm.playlists.collectAsState()
    var newName by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add to playlist") },
        text = {
            Column {
                Column(
                    Modifier
                        .heightIn(max = 320.dp)
                        .verticalScroll(rememberScrollState()),
                ) {
                if (playlists.isEmpty()) {
                    Text("No playlists yet — create one below.")
                }
                playlists.forEach { playlist ->
                    ListItem(
                        modifier = Modifier.clickable {
                            vm.addToPlaylist(playlist.id, song)
                            onDismiss()
                        },
                        headlineContent = { Text(playlist.name) },
                        leadingContent = {
                            Icon(Icons.AutoMirrored.Filled.PlaylistPlay, contentDescription = null)
                        },
                    )
                }
                }
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = newName,
                    onValueChange = { newName = it },
                    label = { Text("New playlist name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = newName.isNotBlank(),
                onClick = {
                    vm.createPlaylist(newName, thenAdd = song)
                    onDismiss()
                },
            ) { Text("Create") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
fun AlbumCard(vm: AppViewModel, album: AlbumItem) {
    Card(
        modifier = Modifier
            .width(148.dp)
            .clickable { vm.openAlbum(album.id, album.title, album.params) },
    ) {
        Column {
            AsyncImage(
                model = album.artworkUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(148.dp),
            )
            Column(Modifier.padding(10.dp)) {
                Text(
                    album.title,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    listOf(album.artist, album.year ?: "")
                        .filter { it.isNotBlank() }
                        .joinToString(" • "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
fun ArtistCard(vm: AppViewModel, artist: ArtistItem) {
    Card(
        modifier = Modifier
            .width(128.dp)
            .clickable { vm.openArtist(artist.id, artist.name) },
    ) {
        Column(
            Modifier.padding(10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            AsyncImage(
                model = artist.artworkUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(96.dp)
                    .clip(RoundedCornerShape(48.dp)),
            )
            Spacer(Modifier.height(8.dp))
            Text(
                artist.name,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
fun SectionTitle(
    text: String,
    modifier: Modifier = Modifier,
    horizontalPadding: androidx.compose.ui.unit.Dp = 16.dp,
) {
    Text(
        text,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.Bold,
        modifier = modifier.padding(
            start = horizontalPadding, end = horizontalPadding,
            top = 20.dp, bottom = 8.dp,
        ),
    )
}

@Composable
private fun HomeTile(icon: ImageVector, label: String, modifier: Modifier, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        shadowElevation = 2.dp,
    ) {
        Column(
            Modifier.padding(horizontal = 6.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(icon, contentDescription = null)
            Spacer(Modifier.height(4.dp))
            Text(
                label,
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** A home shelf: horizontal cards for albums/artists, rows for songs. */
@Composable
fun ShelfSection(vm: AppViewModel, shelf: Shelf) {
    if (shelf.songs.isEmpty() && shelf.albums.isEmpty() && shelf.artists.isEmpty()) return
    Column(
        Modifier
            .fillMaxWidth()
            .clipToBounds(),
    ) {
    SectionTitle(shelf.title)
    if (shelf.albums.isNotEmpty()) {
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            itemsIndexed(
                shelf.albums, key = { index, a -> "$index-${a.id}" },
            ) { _, album -> AlbumCard(vm, album) }
        }
    }
    if (shelf.artists.isNotEmpty()) {
        if (shelf.albums.isNotEmpty()) Spacer(Modifier.height(12.dp))
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            itemsIndexed(
                shelf.artists, key = { index, a -> "$index-${a.id}" },
            ) { _, artist -> ArtistCard(vm, artist) }
        }
    }
    if (shelf.songs.isNotEmpty() &&
        (shelf.albums.isNotEmpty() || shelf.artists.isNotEmpty())
    ) {
        Spacer(Modifier.height(8.dp))
    }
    shelf.songs.forEachIndexed { index, song ->
        SongRow(vm, song, onClick = { vm.playSongs(shelf.songs, index) })
    }
    Spacer(Modifier.height(6.dp))
    }
}

/** Grey placeholder shelves while the first home load runs. */
@Composable
fun HomeSkeleton() {
    Column(Modifier.padding(horizontal = 16.dp)) {
        repeat(3) {
            Spacer(Modifier.height(20.dp))
            Box(
                Modifier
                    .width(160.dp)
                    .height(20.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant),
            )
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                repeat(3) {
                    Column {
                        Box(
                            Modifier
                                .size(120.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant),
                        )
                        Spacer(Modifier.height(8.dp))
                        Box(
                            Modifier
                                .width(100.dp)
                                .height(14.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant),
                        )
                    }
                }
            }
        }
    }
}

/**
 * Online tab, Lovable preview layout: time greeting + "Find your
 * sound", settings + Shirabe icon avatar, pill search (opens [Screen.Search]),
 * FEATURED MIX lime card, then chips, sign-in card, Recent rows
 * and clean shelves (Year end bangers, Bangladeshi Music, normal
 * suggestions). Removed 2026-12-30: Trending now / community
 * playlists / Because you listen / More like / Video charts.
 */
@Composable
fun HomeScreen(vm: AppViewModel) {
    val shelves by vm.homeShelves.collectAsState()
    val onlineFavs by vm.likedOnline.collectAsState()
    val history by vm.history.collectAsState()
    val homeLoading by vm.homeLoading.collectAsState()
    val prefs by vm.prefs.collectAsState()
    val guestDismissed = prefs.signInCardDismissed
    val greeting = remember {
        when (Calendar.getInstance().get(Calendar.HOUR_OF_DAY)) {
            in 5..11 -> "Good morning"
            in 12..16 -> "Good afternoon"
            in 17..21 -> "Good evening"
            else -> "Good night"
        }
    }
    // Featured Mix comes from a normal suggestion shelf when one
    // exists, so Year end bangers / Bangladeshi Music keep their
    // own beautiful sections below instead of duplicating.
    val featuredShelf = shelves.firstOrNull {
        it.songs.isNotEmpty() &&
            !it.title.contains("year end", ignoreCase = true) &&
            !it.title.contains("bangers", ignoreCase = true) &&
            !it.title.equals("Bangladeshi Music", ignoreCase = true)
    } ?: shelves.firstOrNull { it.songs.isNotEmpty() }
    val featuredAlbum = if (featuredShelf == null) {
        shelves.firstOrNull { it.albums.isNotEmpty() }?.albums?.firstOrNull()
    } else {
        null
    }
    // Opaque background + clipping: scrolling rows must never
    // ghost over the fixed header/search pill.
    Column(
        Modifier
            .fillMaxSize()
            .clipToBounds(),
    ) {
        Row(
            Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceContainer,
            ) {
                Row(
                    Modifier.padding(start = 5.dp, end = 14.dp, top = 5.dp, bottom = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Image(
                        painter = painterResource(R.drawable.shirabe_icon),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.size(32.dp).clip(CircleShape),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("Shirabe", style = MaterialTheme.typography.titleSmall)
                }
            }
            Spacer(Modifier.weight(1f))
            FilledIconButton(
                onClick = { vm.go(Screen.Settings) },
                shape = CircleShape,
                colors = IconButtonDefaults.filledIconButtonColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainer,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                ),
                modifier = Modifier.size(44.dp),
            ) {
                Icon(
                    Icons.Filled.Settings,
                    contentDescription = stringResource(R.string.nav_settings),
                )
            }
        }
        Text(
            greeting,
            style = MaterialTheme.typography.headlineLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp),
        )
        val homeError by vm.homeError.collectAsState()
        LoadingOrError(loading = false, error = homeError)
        val voiceSearch = rememberVoiceSearch { text ->
            vm.go(Screen.Search); vm.search(text)
        }
        // Search pill lives in the fixed header column, NOT inside
        // the LazyColumn: as a list item it clipped on scroll /
        // state restore. Spacer keeps the original rhythm.
        Spacer(Modifier.height(4.dp))
        Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 16.dp, top = 16.dp)
                        .clickable { vm.go(Screen.Search) },
                ) {
                    Row(
                        Modifier.padding(start = 18.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            Icons.Filled.Search,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(
                            "Songs, artists, albums",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                        Box(
                            Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primary)
                                .clickable { voiceSearch() },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                Icons.Filled.Mic,
                                contentDescription = "Voice search",
                                tint = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
        }
        LazyColumn(
            Modifier
                .weight(1f)
                .clipToBounds(),
            contentPadding = PaddingValues(
                bottom = LocalBottomChromeInset.current,
            ),
        ) {
            item(key = "home-now-playing") {
                HomeNowPlayingSection(vm)
            }
            item(key = "home-tiles") {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 16.dp, top = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    HomeTile(Icons.Filled.LibraryMusic, stringResource(R.string.your_library),
                        Modifier.weight(1f)) { vm.go(Screen.Library) }
                    HomeTile(Icons.AutoMirrored.Filled.QueueMusic, "Playlists",
                        Modifier.weight(1f)) { vm.go(Screen.Playlists) }
                    HomeTile(Icons.Filled.Download, stringResource(R.string.downloads),
                        Modifier.weight(1f)) { vm.go(Screen.Downloads) }
                }
            }
            if (featuredShelf != null || featuredAlbum != null) {
                item(key = "home-featured") {
                    val primary = MaterialTheme.colorScheme.primary
                    val onPrimary = MaterialTheme.colorScheme.onPrimary
                    val title = featuredShelf?.title ?: featuredAlbum?.title ?: ""
                    val info = if (featuredShelf != null) {
                        val totalSec = featuredShelf.songs.sumOf { it.durationSec }
                        val length = when {
                            totalSec <= 0 -> ""
                            totalSec >= 3600 ->
                                " • ${totalSec / 3600} h ${(totalSec % 3600) / 60} min"
                            else -> " • ${totalSec / 60} min"
                        }
                        "${featuredShelf.songs.size} tracks$length"
                    } else {
                        listOfNotNull(
                            featuredAlbum?.artist,
                            featuredAlbum?.year,
                        ).joinToString(" • ")
                    }
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp, end = 16.dp, top = 16.dp)
                            .clip(ShirabeExpressive.cardShape)
                            .background(
                                Brush.linearGradient(
                                    0f to primary,
                                    0.72f to primary.copy(alpha = 0.82f),
                                    1f to MaterialTheme.colorScheme.primaryContainer,
                                ),
                            )
                            .clickable {
                                if (featuredShelf != null) {
                                    vm.playSongs(featuredShelf.songs, 0)
                                } else if (featuredAlbum != null) {
                                    vm.openAlbum(featuredAlbum.id, featuredAlbum.title, featuredAlbum.params)
                                }
                            }
                            .padding(20.dp),
                    ) {
                        Column(Modifier.fillMaxWidth(0.82f)) {
                            Text(
                                "FEATURED MIX",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = onPrimary.copy(alpha = 0.75f),
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                title.uppercase(),
                                fontFamily = BebasNeue,
                                fontSize = 40.sp,
                                lineHeight = 40.sp,
                                color = onPrimary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                info,
                                style = MaterialTheme.typography.bodySmall,
                                color = onPrimary.copy(alpha = 0.8f),
                            )
                        }
                        FilledIconButton(
                            onClick = {
                                if (featuredShelf != null) {
                                    vm.playSongs(featuredShelf.songs, 0)
                                } else if (featuredAlbum != null) {
                                    vm.openAlbum(featuredAlbum.id, featuredAlbum.title, featuredAlbum.params)
                                }
                            },
                            shape = CircleShape,
                            colors = IconButtonDefaults.filledIconButtonColors(
                                containerColor = Color(0xFF171F0B),
                                contentColor = primary,
                            ),
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .size(52.dp),
                        ) {
                            Icon(
                                Icons.Filled.PlayArrow,
                                contentDescription = "Play featured mix",
                                modifier = Modifier.size(28.dp),
                            )
                        }
                    }
                }
            }
            item {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(start = 16.dp, end = 8.dp, top = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    // Movie soundtrack pill (Atelier > Movie).
                    AssistChip(
                        onClick = { vm.go(Screen.Tools) },
                        label = { Text("Movie soundtrack") },
                        leadingIcon = { Icon(Icons.Filled.Movie, contentDescription = null) },
                    )
                    IconButton(
                        onClick = { vm.loadHome() },
                        enabled = !homeLoading,
                    ) {
                        Icon(
                            Icons.Filled.Refresh,
                            contentDescription = stringResource(R.string.refresh),
                        )
                    }
                }
            }
            if (prefs.cookie.isBlank() && !guestDismissed) {
                item {
                    Card(
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.errorContainer,
                            contentColor = MaterialTheme.colorScheme.onErrorContainer,
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp, end = 16.dp, top = 12.dp),
                    ) {
                        Column(Modifier.padding(16.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Filled.Warning, contentDescription = null)
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    stringResource(R.string.sign_in_warning_title),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                            Spacer(Modifier.height(8.dp))
                            Text(
                                stringResource(R.string.sign_in_warning_body),
                                style = MaterialTheme.typography.bodySmall,
                            )
                            Spacer(Modifier.height(12.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(onClick = { vm.go(Screen.SignIn) }) {
                                    Text(stringResource(R.string.sign_in))
                                }
                                TextButton(
                                    onClick = {
                                        vm.updateSettings {
                                            it.setSignInCardDismissed(true)
                                        }
                                    },
                                ) {
                                    Text(stringResource(R.string.browse_as_guest))
                                }
                            }
                        }
                    }
                }
            }
            if (history.isNotEmpty()) {
                item { SectionTitle(stringResource(R.string.recent)) }
                val recent = history.take(10).map { it.toSong() }
                itemsIndexed(
                    recent, key = { index, s -> "recent-$index-${s.id}" },
                ) { index, song ->
                    SongRow(vm, song, onClick = { vm.playSongs(recent, index) })
                }
            }
            // Clean shelves in order; the featured shelf's songs
            // play from the Featured Mix card, its albums/artists
            // still render below. No orphan headers: empty
            // shelves were dropped by HomeCleanup.
            val remainingShelves = shelves.mapNotNull { shelf ->
                when {
                    shelf !== featuredShelf -> shelf
                    shelf.albums.isNotEmpty() || shelf.artists.isNotEmpty() ->
                        shelf.copy(songs = emptyList())
                    else -> null
                }
            }
            if (onlineFavs.isNotEmpty()) {
                item(key = "online-favorites") {
                    ShelfSection(vm, Shelf("Favorites", songs = onlineFavs.map { it.toSong() }))
                }
            }
            remainingShelves.forEachIndexed { shelfIndex, shelf ->
                item(key = "shelf-$shelfIndex-" + shelf.title) {
                    ShelfSection(vm, shelf)
                }
            }
            if (homeLoading && shelves.isEmpty() && history.isEmpty()) {
                item { HomeSkeleton() }
            }
            if (!homeLoading && shelves.isEmpty() && history.isEmpty()) {
                item {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .padding(32.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Icon(
                            Icons.Filled.MusicNote,
                            contentDescription = null,
                            modifier = Modifier.size(56.dp),
                            tint = MaterialTheme.colorScheme.primary,
                        )
                        Spacer(Modifier.height(12.dp))
                        Text(stringResource(R.string.home_empty))
                        Spacer(Modifier.height(12.dp))
                        OutlinedButton(onClick = { vm.loadHome() }) { Text(stringResource(R.string.retry)) }
                    }
                }
            }
            item { Spacer(Modifier.height(24.dp)) }
        }
    }
}


/** Real voice search via the system recognizer (no mic permission:
 *  the recognizer app owns the mic). Returns a launch lambda. */
@Composable
private fun rememberVoiceSearch(onText: (String) -> Unit): () -> Unit {
    val context = LocalContext.current
    fun unavailable() {
        Toast.makeText(
            context,
            "Voice search is not available on this device",
            Toast.LENGTH_SHORT,
        ).show()
    }
    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val text = result.data
                ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                ?.firstOrNull()?.trim().orEmpty()
            if (text.isNotBlank()) {
                onText(text)
            } else {
                Toast.makeText(
                    context,
                    "Did not catch that — try again",
                    Toast.LENGTH_SHORT,
                ).show()
            }
        }
    }
    return {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_PROMPT, "Say a song, artist or album")
        }
        // No recogniser on the device: say so instead of failing silently.
        if (intent.resolveActivity(context.packageManager) == null) {
            unavailable()
        } else {
            runCatching { launcher.launch(intent) }
                .onFailure { unavailable() }
        }
    }
}

@Composable
fun SearchScreen(vm: AppViewModel) {
    var query by rememberSaveable { mutableStateOf("") }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val results by vm.searchResults.collectAsState()
    val suggestions by vm.suggestions.collectAsState()
    val loading by vm.searchLoading.collectAsState()
    val searchError by vm.searchError.collectAsState()
    val searchedQuery by vm.searchedQuery.collectAsState()
    val searchContext = LocalContext.current
    val searchScope = rememberCoroutineScope()
    var linkBusy by remember { mutableStateOf(false) }
    var linkStatus by remember { mutableStateOf<String?>(null) }
    val voiceSearch = rememberVoiceSearch { text -> query = text; vm.search(text) }
    // Voice search from Home runs the search before this screen opens;
    // mirror that query into the box instead of leaving it blank.
    LaunchedEffect(searchedQuery) {
        if (searchedQuery.isNotBlank() && query != searchedQuery) {
            query = searchedQuery
        }
    }

    Column(Modifier.fillMaxSize()) {
        OutlinedTextField(
            value = query,
            onValueChange = {
                query = it
                vm.suggest(it)
            },
            shape = CircleShape,
            colors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                focusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                unfocusedBorderColor = Color.Transparent,
            ),
            placeholder = { Text(stringResource(R.string.search_hint)) },
            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
            trailingIcon = {
                if (query.isNotEmpty()) {
                    IconButton(onClick = { query = ""; vm.clearSearch() }) {
                        Icon(Icons.Filled.Close, contentDescription = "Clear")
                    }
                } else {
                    IconButton(onClick = { voiceSearch() }) {
                        Icon(Icons.Filled.Mic, contentDescription = "Voice search")
                    }
                }
            },
            singleLine = true,
            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                imeAction = androidx.compose.ui.text.input.ImeAction.Search,
            ),
            keyboardActions = androidx.compose.foundation.text.KeyboardActions(
                onSearch = { vm.search(query) },
            ),
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
        )
        PasteLinkBar(
            busy = linkBusy,
            statusMessage = linkStatus,
            onDownloadLink = { input ->
                linkBusy = true
                linkStatus = "Opening link..."
                searchScope.launch {
                    val result = runCatching {
                        LinkDownloads.downloadFromLink(
                            context = searchContext,
                            input = input,
                            innerTube = vm.repo.innerTube,
                            settings = vm.repo.settings,
                            onProgress = { done, total, title ->
                                if (title.isNotBlank()) {
                                    linkStatus =
                                        "Downloading ${done + 1} of $total: $title"
                                }
                            },
                        )
                    }.getOrNull()
                    linkBusy = false
                    linkStatus = result?.message
                        ?: "Download failed. Check your connection and try again."
                }
            },
        )
        if (suggestions.isNotEmpty()) {
            LazyColumn(
                contentPadding = PaddingValues(
                    bottom = LocalBottomChromeInset.current,
                ),
            ) {
                itemsIndexed(
                    suggestions,
                    key = { index, s -> "$index-$s" },
                ) { _, suggestion ->
                    ListItem(
                        modifier = Modifier.clickable {
                            query = suggestion
                            vm.search(suggestion)
                        },
                        headlineContent = { Text(suggestion) },
                        leadingContent = { Icon(Icons.Filled.Search, contentDescription = null) },
                    )
                }
            }
            return@Column
        }
        LoadingOrError(loading = loading, error = searchError)
        TabRow(selectedTabIndex = tab) {
            Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text(stringResource(R.string.songs)) })
            Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text(stringResource(R.string.albums)) })
            Tab(selected = tab == 2, onClick = { tab = 2 }, text = { Text(stringResource(R.string.artists)) })
        }
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                bottom = LocalBottomChromeInset.current,
            ),
        ) {
            val tabEmpty = when (tab) {
                0 -> results.songs.isEmpty()
                1 -> results.albums.isEmpty()
                else -> results.artists.isEmpty()
            }
            if (tabEmpty && searchedQuery.isNotBlank() && !loading &&
                searchError == null
            ) {
                item {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .padding(32.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text("No results for \"$searchedQuery\"")
                        Spacer(Modifier.height(12.dp))
                        OutlinedButton(
                            onClick = { vm.search(searchedQuery) },
                            enabled = !loading,
                        ) {
                            Text(stringResource(R.string.retry))
                        }
                    }
                }
            }
            when (tab) {
                0 -> itemsIndexed(
                    results.songs, key = { index, s -> "$index-${s.id}" },
                ) { index, song ->
                    SongRow(vm, song, onClick = { vm.playSongs(results.songs, index) })
                }
                1 -> itemsIndexed(
                    results.albums, key = { index, a -> "$index-${a.id}" },
                ) { _, album ->
                    ListItem(
                        modifier = Modifier.clickable { vm.openAlbum(album.id, album.title, album.params) },
                        leadingContent = {
                            AsyncImage(
                                model = album.artworkUrl,
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(52.dp)
                                    .clip(RoundedCornerShape(8.dp)),
                            )
                        },
                        headlineContent = {
                            Text(album.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        },
                        supportingContent = {
                            Text(
                                listOf(album.artist, album.year ?: "")
                                    .filter { it.isNotBlank() }
                                    .joinToString(" • "),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                    )
                }
                else -> itemsIndexed(
                    results.artists, key = { index, a -> "$index-${a.id}" },
                ) { _, artist ->
                    ListItem(
                        modifier = Modifier.clickable { vm.openArtist(artist.id, artist.name) },
                        leadingContent = {
                            AsyncImage(
                                model = artist.artworkUrl,
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(52.dp)
                                    .clip(RoundedCornerShape(26.dp)),
                            )
                        },
                        headlineContent = {
                            Text(artist.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        },
                    )
                }
            }
        }
    }
}

/**
 * Library tab: greeting card (+ now playing), Device / Downloads cards,
 * in-library search, All songs / Favorites / Recent filter chips over one
 * song list, then playlists chips, saved albums and followed artists.
 */
@Composable
fun LibraryScreen(vm: AppViewModel) {
    val liked by vm.likedOffline.collectAsState()
    val history by vm.history.collectAsState()
    val downloaded by vm.downloaded.collectAsState()
    val savedAlbums by vm.savedAlbums.collectAsState()
    val followed by vm.followedArtists.collectAsState()
    val currentSong by vm.currentSong.collectAsState()
    val deviceSongs by vm.deviceSongs.collectAsState()
    val deviceLoading by vm.deviceLoading.collectAsState()
    val prefs by vm.prefs.collectAsState()
    val folderMode = prefs.musicSourceChoice == MusicSourceChoice.FOLDER &&
        prefs.onboardingFolderUri.isNotBlank()
    val likedIds by vm.likedIds.collectAsState()
    val ctx0 = LocalContext.current
    val libPrefs = remember { ctx0.getSharedPreferences("library_ui", android.content.Context.MODE_PRIVATE) }
    var query by rememberSaveable { mutableStateOf("") }
    // One clean chip row (no double rows): 0 All songs, 1 Favorites,
    // 2 Recent, 3 Device, 4 Downloads. Persisted across app close;
    // migrates the old "source" value (1 = Device) on first run.
    var tab by rememberSaveable {
        mutableIntStateOf(
            if (libPrefs.contains("tab")) libPrefs.getInt("tab", 0).coerceIn(0, 5)
            else if (libPrefs.getInt("source", 2) == 1) 3 else 0,
        )
    }

    var sort by remember {
        mutableStateOf(SongSort.fromName(libPrefs.getString("sort", null)))
    }
    var showSortDialog by rememberSaveable { mutableStateOf(false) }

    // Offline device music: runtime audio permission, owned by this tab.
    val context = LocalContext.current
    var permissionGranted by remember {
        mutableStateOf(DeviceMusic.hasPermission(context))
    }
    // Per-visit only: a denial must not suppress asking again on the
    // next Library visit (that hid phone songs for good).
    var permissionDenied by rememberSaveable { mutableStateOf(false) }
    // Ask once per activity session (saveable across rotation and
    // tab switches), never on every Library visit.
    var askedThisVisit by rememberSaveable { mutableStateOf(false) }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        permissionGranted = granted
        permissionDenied = !granted
        if (granted) {
            vm.scanDeviceSongs(force = true)
        }
    }
    // Auto-request on opening Library, once per visit, every visit
    // until granted — so offline songs appear without hunting for a
    // button. Folder choice needs no permission; just scan it.
    LaunchedEffect(folderMode) {
        permissionGranted = DeviceMusic.hasPermission(context)
        when {
            folderMode -> vm.scanDeviceSongs()
            permissionGranted -> vm.scanDeviceSongs()
            // Respect onboarding Skip: no auto-nag; Device tab tap asks.
            prefs.musicSourceChoice == MusicSourceChoice.SKIPPED -> Unit
            !askedThisVisit -> {
                askedThisVisit = true
                permissionLauncher.launch(DeviceMusic.permission)
            }
        }
    }
    // Re-check when returning (e.g. after granting in system Settings).
    DisposableEffect(context) {
        val activity = context as? ComponentActivity
        val observer = object : DefaultLifecycleObserver {
            override fun onResume(owner: LifecycleOwner) {
                val granted = DeviceMusic.hasPermission(context)
                if (granted && !permissionGranted) {
                    permissionGranted = true
                    permissionDenied = false
                    vm.scanDeviceSongs(force = true)
                } else {
                    permissionGranted = granted
                }
            }
        }
        activity?.lifecycle?.addObserver(observer)
        onDispose { activity?.lifecycle?.removeObserver(observer) }
    }

    val allSongs = (deviceSongs + (liked + downloaded).map { it.toSong() }).distinctBy { it.id }
    val baseSongs = when (tab) {
        1 -> allSongs.filter { it.id in likedIds }
        2 -> history.filter { it.id.startsWith("local:") || it.downloadPath != null }.map { it.toSong() }.distinctBy { it.id }
        3 -> deviceSongs
        4 -> downloaded.map { it.toSong() }
        // Lossless: FLAC/WAV/ALAC/AIFF device files.
        5 -> deviceSongs.filter { LocalAudioInfo.isLosslessFormat(it.format) }
        else -> allSongs
    }
    val playCounts = remember(liked, history, downloaded) {
        (liked + history + downloaded)
            .groupBy { it.id }
            .mapValues { (_, rows) -> rows.maxOf { it.playCount } }
    }
    val filteredSongs = if (query.isBlank()) {
        baseSongs
    } else {
        baseSongs.filter {
            it.title.contains(query, ignoreCase = true) ||
                it.artist.contains(query, ignoreCase = true) ||
                it.album?.contains(query, ignoreCase = true) == true
        }
    }
    val songs = remember(filteredSongs, sort, playCounts) {
        sortSongs(filteredSongs, sort, playCounts)
    }
    LaunchedEffect(tab) { libPrefs.edit().putInt("tab", tab).apply() }
    val greetingRes = when (remember { Calendar.getInstance().get(Calendar.HOUR_OF_DAY) }) {
        in 5..11 -> R.string.greeting_morning
        in 12..16 -> R.string.greeting_afternoon
        in 17..20 -> R.string.greeting_evening
        else -> R.string.greeting_night
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.padding(start = 16.dp, end = 8.dp, top = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    stringResource(R.string.nav_library),
                    style = MaterialTheme.typography.headlineLarge,
                )
                Text(
                    stringResource(R.string.songs_count, allSongs.size),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            IconButton(onClick = { vm.go(Screen.Settings) }) {
                Icon(
                    Icons.Filled.Settings,
                    contentDescription = stringResource(R.string.nav_settings),
                )
            }
        }
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                bottom = LocalBottomChromeInset.current,
            ),
        ) {
            item {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 16.dp, top = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Card(
                        shape = RoundedCornerShape(20.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainer,
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .clickable {
                                tab = 3
                                if (permissionGranted || folderMode) {
                                    vm.scanDeviceSongs()
                                } else {
                                    permissionLauncher.launch(DeviceMusic.permission)
                                }
                            },
                    ) {
                        Column(Modifier.padding(16.dp)) {
                            Icon(
                                Icons.Filled.PhoneAndroid,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                            )
                            Spacer(Modifier.height(8.dp))
                            Text(
                                stringResource(R.string.device),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                stringResource(R.string.songs_count, deviceSongs.size),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    Card(
                        shape = RoundedCornerShape(20.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainer,
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .clickable { tab = 4 },
                    ) {
                        Column(Modifier.padding(16.dp)) {
                            Icon(
                                Icons.Filled.Download,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                            )
                            Spacer(Modifier.height(8.dp))
                            Text(
                                stringResource(R.string.downloads),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                stringResource(R.string.songs_count, downloaded.size),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
            item {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 16.dp, top = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    listOf<Triple<ImageVector, String, () -> Unit>>(
                        Triple(Icons.Filled.Favorite, "Liked songs") { tab = 1 },
                        Triple(Icons.Filled.LibraryMusic, "Playlists") { vm.go(Screen.Playlists) },
                    ).forEach { (icon, label, open) ->
                        Card(
                            shape = RoundedCornerShape(20.dp),
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.surfaceContainer,
                            ),
                            modifier = Modifier.weight(1f).clickable(onClick = open),
                        ) {
                            Column(Modifier.padding(16.dp)) {
                                Icon(icon, contentDescription = null)
                                Spacer(Modifier.height(8.dp))
                                Text(label, style = MaterialTheme.typography.titleSmall)
                            }
                        }
                    }
                }
            }
            item {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
            shape = CircleShape,
            colors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                focusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                unfocusedBorderColor = Color.Transparent,
            ),
                    placeholder = { Text(stringResource(R.string.library_search_hint)) },
                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                    trailingIcon = {
                        if (query.isNotEmpty()) {
                            IconButton(onClick = { query = "" }) {
                                Icon(Icons.Filled.Close, contentDescription = "Clear")
                            }
                        }
                    },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 16.dp, top = 12.dp),
                )
            }
            item {
                LazyRow(
                    Modifier
                        .fillMaxWidth()
                        .padding(top = 12.dp, bottom = 4.dp),
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    item {
                        FilterChip(
                            selected = tab == 0,
                            onClick = { tab = 0 },
                            label = { Text(stringResource(R.string.all_songs)) },
                        )
                    }
                    item {
                        FilterChip(
                            selected = tab == 1,
                            onClick = { tab = 1 },
                            label = { Text(stringResource(R.string.favorites)) },
                        )
                    }
                    item {
                        FilterChip(
                            selected = tab == 2,
                            onClick = { tab = 2 },
                            label = { Text(stringResource(R.string.recent)) },
                        )
                    }
                    item {
                        FilterChip(
                            selected = tab == 3,
                            onClick = {
                                tab = 3
                                if (permissionGranted || folderMode) {
                                    vm.scanDeviceSongs()
                                } else {
                                    permissionLauncher.launch(DeviceMusic.permission)
                                }
                            },
                            label = { Text(stringResource(R.string.device)) },
                        )
                    }
                    item {
                        FilterChip(
                            selected = tab == 4,
                            onClick = { tab = 4 },
                            label = { Text(stringResource(R.string.downloads)) },
                        )
                    }
                    item {
                        FilterChip(
                            selected = tab == 5,
                            onClick = {
                                tab = 5
                                if (permissionGranted || folderMode) {
                                    vm.scanDeviceSongs()
                                } else {
                                    permissionLauncher.launch(DeviceMusic.permission)
                                }
                            },
                            label = { Text("Lossless / FLAC") },
                        )
                    }
                    if (tab == 3 && (permissionGranted || folderMode)) {
                        item {
                            TextButton(onClick = { vm.scanDeviceSongs(force = true) }) {
                                Text(stringResource(R.string.device_rescan))
                            }
                        }
                    }
                }
            }
            if (!permissionGranted && !folderMode) {
                item {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp, end = 16.dp, top = 12.dp),
                    ) {
                        Column(Modifier.padding(16.dp)) {
                            Text(
                                stringResource(R.string.device_permission_title),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                            )
                            Spacer(Modifier.height(6.dp))
                            Text(
                                stringResource(R.string.device_permission_body),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(Modifier.height(12.dp))
                            if (permissionDenied) {
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    stringResource(R.string.device_permission_denied),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.error,
                                )
                                Spacer(Modifier.height(12.dp))
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
                                    onClick = {
                                        permissionLauncher.launch(DeviceMusic.permission)
                                    },
                                ) {
                                    Text(stringResource(R.string.device_permission_grant))
                                }
                                OutlinedButton(
                                    onClick = {
                                        runCatching {
                                            context.startActivity(
                                                Intent(
                                                    AndroidSettings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                                    Uri.parse("package:" + context.packageName),
                                                ),
                                            )
                                        }
                                    },
                                ) {
                                    Text(stringResource(R.string.open_app_settings))
                                }
                            }
                        }
                    }
                }
            }
            if (songs.isNotEmpty()) {
                item {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp, end = 8.dp, top = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconButton(
                            onClick = { vm.playSongs(songs, 0) },
                        ) {
                            Icon(
                                Icons.Filled.PlayArrow,
                                contentDescription = "Play all",
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        }
                        Text(
                            "Play all (${songs.size} songs)",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.weight(1f),
                        )
                        IconButton(onClick = { showSortDialog = true }) {
                            Icon(
                                Icons.Filled.Sort,
                                contentDescription = "Sort by",
                            )
                        }
                    }
                }
            }
            itemsIndexed(
                songs, key = { index, s -> "lib-$tab-$index-${s.id}" },
            ) { index, song ->
                SongRow(vm, song, onClick = { vm.playSongs(songs, index) })
            }
            val noFoldersChosen = tab == 3 &&
                (prefs.selectedFoldersOnly ||
                    prefs.librarySource ==
                    com.sahalikhon.shirabe.data.LibrarySource.FOLDERS) &&
                prefs.libraryFolders.lines().none { it.isNotBlank() } &&
                prefs.onboardingFolderUri.isBlank()
            if (noFoldersChosen) {
                item {
                    Column(
                        Modifier.padding(32.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            "No folders chosen yet. Pick a folder in " +
                                "Settings > Library to see its songs here.",
                        )
                        Spacer(Modifier.height(12.dp))
                        OutlinedButton(onClick = { vm.go(Screen.Settings) }) {
                            Text(stringResource(R.string.nav_settings))
                        }
                    }
                }
            }
            if (songs.isEmpty() && !noFoldersChosen) {
                item {
                    Column(
                        Modifier.padding(32.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            stringResource(
                                when {
                                    tab == 3 && deviceLoading -> R.string.device_scanning
                                    tab == 3 -> R.string.device_empty
                                    else -> R.string.home_empty
                                },
                            ),
                        )
                        if (tab == 3 && !deviceLoading &&
                            (permissionGranted || folderMode)
                        ) {
                            Spacer(Modifier.height(12.dp))
                            OutlinedButton(
                                onClick = { vm.scanDeviceSongs(force = true) },
                            ) {
                                Text(stringResource(R.string.device_rescan))
                            }
                        }
                    }
                }
            }
            item {
                LazyRow(
                    Modifier
                        .fillMaxWidth()
                        .padding(top = 16.dp),
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                  item {
                    AssistChip(
                        onClick = { vm.go(Screen.Playlists) },
                        label = { Text(stringResource(R.string.playlists)) },
                        leadingIcon = {
                            Icon(Icons.AutoMirrored.Filled.PlaylistPlay, contentDescription = null)
                        },
                    )
                  }
                  item {
                    AssistChip(
                        onClick = { vm.go(Screen.Downloads) },
                        label = { Text(stringResource(R.string.downloads)) },
                        leadingIcon = { Icon(Icons.Filled.Download, contentDescription = null) },
                    )
                  }
                  item {
                    AssistChip(
                        onClick = { vm.go(Screen.Stats) },
                        label = { Text(stringResource(R.string.your_stats)) },
                        leadingIcon = { Icon(Icons.Filled.BarChart, contentDescription = null) },
                    )
                  }
                  item {
                    AssistChip(
                        onClick = { vm.go(Screen.Tools) },
                        label = { Text("Atelier") },
                        leadingIcon = { Icon(Icons.Filled.Build, contentDescription = null) },
                    )
                  }
                }
            }
            if (savedAlbums.isNotEmpty()) {
                item { SectionTitle(stringResource(R.string.saved_albums)) }
                item {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        itemsIndexed(
                            savedAlbums,
                            key = { index, a -> "$index-${a.id}" },
                        ) { _, album ->
                            AlbumCard(
                                vm,
                                AlbumItem(album.id, album.title, album.artist, album.year, album.artworkUrl),
                            )
                        }
                    }
                }
            }
            if (followed.isNotEmpty()) {
                item { SectionTitle(stringResource(R.string.followed_artists)) }
                item {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        itemsIndexed(
                            followed,
                            key = { index, a -> "$index-${a.id}" },
                        ) { _, artist ->
                            ArtistCard(vm, ArtistItem(artist.id, artist.name, artist.artworkUrl))
                        }
                    }
                }
            }
            item { Spacer(Modifier.height(24.dp)) }
        }
    }
    if (showSortDialog) {
        AlertDialog(
            onDismissRequest = { showSortDialog = false },
            title = { Text("Sort by") },
            text = {
                Column {
                    SongSort.entries.forEach { option ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clickable {
                                    sort = option
                                    libPrefs.edit()
                                        .putString("sort", option.name)
                                        .apply()
                                    showSortDialog = false
                                }
                                .padding(vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                option.label,
                                style = MaterialTheme.typography.bodyLarge,
                                color = if (option == sort) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                },
                                modifier = Modifier.weight(1f),
                            )
                            if (option == sort) {
                                Icon(
                                    Icons.Filled.Check,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { showSortDialog = false }) {
                    Text("Cancel")
                }
            },
        )
    }
}

@Composable
fun PlaylistsScreen(vm: AppViewModel) {
    val playlists by vm.playlists.collectAsState()
    var createDialog by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<PlaylistEntity?>(null) }
    var deleteTarget by remember { mutableStateOf<PlaylistEntity?>(null) }

    Column(Modifier.fillMaxSize()) {
        ScreenTopBar(stringResource(R.string.playlists), vm)
        Row(Modifier.padding(horizontal = 16.dp)) {
            Button(onClick = { createDialog = true }) {
                Icon(Icons.Filled.Add, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text("New playlist")
            }
        }
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                bottom = LocalBottomChromeInset.current,
            ),
        ) {
            items(playlists, key = { it.id }) { playlist ->
                ListItem(
                    modifier = Modifier.clickable { vm.go(Screen.PlaylistDetail(playlist.id)) },
                    leadingContent = {
                        Icon(Icons.AutoMirrored.Filled.PlaylistPlay, contentDescription = null)
                    },
                    headlineContent = { Text(playlist.name) },
                    supportingContent = {
                        if (playlist.description.isNotBlank()) Text(playlist.description)
                    },
                    trailingContent = {
                        Row {
                            IconButton(onClick = { renameTarget = playlist }) {
                                Icon(Icons.Filled.Edit, contentDescription = "Rename")
                            }
                            IconButton(onClick = { deleteTarget = playlist }) {
                                Icon(Icons.Filled.Delete, contentDescription = "Delete")
                            }
                        }
                    },
                )
            }
            if (playlists.isEmpty()) {
                item { Text("No playlists yet.", modifier = Modifier.padding(32.dp)) }
            }
        }
    }

    if (createDialog) {
        NameDialog(
            title = "New playlist",
            initial = "",
            confirmLabel = "Create",
            onDismiss = { createDialog = false },
            onConfirm = { name ->
                vm.createPlaylist(name)
                createDialog = false
            },
        )
    }
    renameTarget?.let { playlist ->
        NameDialog(
            title = "Rename playlist",
            initial = playlist.name,
            confirmLabel = "Rename",
            onDismiss = { renameTarget = null },
            onConfirm = { name ->
                vm.renamePlaylist(playlist, name)
                renameTarget = null
            },
        )
    }
    deleteTarget?.let { playlist ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("Delete playlist?") },
            text = { Text("\"${playlist.name}\" will be deleted. The songs stay in your library.") },
            confirmButton = {
                TextButton(onClick = {
                    vm.deletePlaylist(playlist.id)
                    deleteTarget = null
                }) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) { Text("Cancel") }
            },
        )
    }
}

@Composable
fun NameDialog(
    title: String,
    initial: String,
    confirmLabel: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var name by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("Name") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(enabled = name.isNotBlank(), onClick = { onConfirm(name) }) {
                Text(confirmLabel)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
fun PlaylistDetailScreen(vm: AppViewModel, playlistId: Long) {
    val playlists by vm.playlists.collectAsState()
    val playlist = playlists.firstOrNull { it.id == playlistId }
    val entitiesFlow = remember(playlistId) { vm.playlistSongs(playlistId) }
    val entities by entitiesFlow.collectAsState(initial = emptyList())
    val songs = entities.map { it.toSong() }
    var editMode by remember { mutableStateOf(false) }
    val playlistContext = LocalContext.current
    val playlistScope = rememberCoroutineScope()
    var downloadBusy by remember { mutableStateOf(false) }
    var downloadStatus by remember { mutableStateOf<String?>(null) }

    Column(Modifier.fillMaxSize()) {
        ScreenTopBar(playlist?.name ?: "Playlist", vm)
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Button(
                enabled = songs.isNotEmpty(),
                onClick = { vm.playSongs(songs, 0) },
            ) {
                Icon(Icons.Filled.PlayArrow, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text("Play all")
            }
            OutlinedButton(onClick = { editMode = !editMode }) {
                Icon(if (editMode) Icons.Filled.Check else Icons.Filled.Edit, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text(if (editMode) "Done" else "Edit")
            }
            Text(
                "${songs.size} songs",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedButton(
                enabled = songs.isNotEmpty() && !downloadBusy,
                onClick = {
                    downloadBusy = true
                    downloadStatus = "Downloading playlist..."
                    playlistScope.launch {
                        val result = runCatching {
                            LinkDownloads.downloadSongs(
                                context = playlistContext,
                                songs = songs,
                                innerTube = vm.repo.innerTube,
                                settings = vm.repo.settings,
                                onProgress = { done, total, title ->
                                    if (title.isNotBlank()) {
                                        downloadStatus =
                                            "Downloading ${done + 1} " +
                                            "of $total: $title"
                                    }
                                },
                            )
                        }.getOrNull()
                        downloadBusy = false
                        downloadStatus = result?.message
                            ?: "Playlist download failed. " +
                            "Check your connection and try again."
                    }
                },
            ) {
                Icon(Icons.Filled.Download, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text(if (downloadBusy) "Downloading..." else "Download all")
            }
            downloadStatus?.let { statusText ->
                Text(
                    statusText,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
            }
        }
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                bottom = LocalBottomChromeInset.current,
            ),
        ) {
            itemsIndexed(
                songs, key = { index, s -> "$index-${s.id}" },
            ) { index, song ->
                if (editMode) {
                    ListItem(
                        leadingContent = {
                            AsyncImage(
                                model = song.artworkUrl,
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(RoundedCornerShape(8.dp)),
                            )
                        },
                        headlineContent = {
                            Text(song.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        },
                        supportingContent = {
                            Text(song.artist, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        },
                        trailingContent = {
                            Row {
                                IconButton(
                                    enabled = index > 0,
                                    onClick = {
                                        val ids = songs.map { it.id }.toMutableList()
                                        ids.add(index - 1, ids.removeAt(index))
                                        vm.reorderPlaylist(playlistId, ids)
                                    },
                                ) { Icon(Icons.Filled.ArrowUpward, contentDescription = "Move up") }
                                IconButton(
                                    enabled = index < songs.lastIndex,
                                    onClick = {
                                        val ids = songs.map { it.id }.toMutableList()
                                        ids.add(index + 1, ids.removeAt(index))
                                        vm.reorderPlaylist(playlistId, ids)
                                    },
                                ) { Icon(Icons.Filled.ArrowDownward, contentDescription = "Move down") }
                                IconButton(
                                    onClick = { vm.removeFromPlaylist(playlistId, song.id) },
                                ) { Icon(Icons.Filled.Delete, contentDescription = "Remove") }
                            }
                        },
                    )
                } else {
                    SongRow(vm, song, onClick = { vm.playSongs(songs, index) })
                }
            }
            if (songs.isEmpty()) {
                item {
                    Text(
                        "This playlist is empty. Add songs from any song's menu.",
                        modifier = Modifier.padding(32.dp),
                    )
                }
            }
        }
    }
}

@Composable
fun AlbumDetailScreen(
    vm: AppViewModel,
    albumId: String,
    albumTitle: String = "",
    albumParams: String? = null,
) {
    val albumContext = LocalContext.current
    val albumScope = rememberCoroutineScope()
    var albumDownloadBusy by remember { mutableStateOf(false) }
    var albumDownloadStatus by remember { mutableStateOf<String?>(null) }
    val page by vm.albumPage.collectAsState()
    // Id guard + load: back/forward or a stale page for another
    // album must never render here; load this album if needed.
    LaunchedEffect(albumId) {
        if (vm.albumPage.value?.album?.id != albumId) {
            vm.openAlbum(albumId, albumTitle, albumParams, navigate = false)
        }
    }
    val savedAlbums by vm.savedAlbums.collectAsState()
    val saved = savedAlbums.any { it.id == albumId }

    val albumLoading by vm.albumLoading.collectAsState()
    val albumError by vm.albumError.collectAsState()
    Column(Modifier.fillMaxSize()) {
        // Real title immediately from the tapped card; only the
        // error line here — the single spinner is centred below
        // (two spinners showed before).
        ScreenTopBar(
            // Card's playlist/chart name wins over a blank or
            // generic page title; last resort is "Untitled".
            page?.album?.title?.takeIf {
                it.isNotBlank() && it != "Album"
            } ?: albumTitle.ifBlank {
                page?.album?.title?.takeIf { it.isNotBlank() }
                    ?: "Untitled"
            },
            vm,
        )
        LoadingOrError(loading = false, error = albumError)
        val current = page?.takeIf { it.album.id == albumId }
        if (current == null) {
            val loadError = albumError
            val loadingNow = albumLoading
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                if (loadError != null && !loadingNow) {
                    Button(onClick = { vm.openAlbum(albumId, albumTitle, albumParams, navigate = false) }) {
                        Text("Retry")
                    }
                } else {
                    CircularProgressIndicator()
                }
            }
            return@Column
        }
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                bottom = LocalBottomChromeInset.current,
            ),
        ) {
            item {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    AsyncImage(
                        model = current.album.artworkUrl,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(200.dp)
                            .clip(RoundedCornerShape(16.dp)),
                    )
                    Spacer(Modifier.height(12.dp))
                    Text(
                        current.album.title.takeIf {
                            it.isNotBlank() && it != "Album"
                        } ?: albumTitle.ifBlank { "Untitled" },
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        listOf(current.album.artist, current.album.year ?: "")
                            .filter { it.isNotBlank() }
                            .joinToString(" • "),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            enabled = current.songs.isNotEmpty(),
                            onClick = { vm.playSongs(current.songs, 0) },
                        ) {
                            Icon(Icons.Filled.PlayArrow, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("Play all")
                        }
                        OutlinedButton(onClick = { vm.saveAlbum(current.album, !saved) }) {
                            Icon(
                                if (saved) Icons.Filled.Check else Icons.Filled.Add,
                                contentDescription = null,
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(if (saved) "Saved" else "Save album")
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(
                        enabled = current.songs.isNotEmpty() && !albumDownloadBusy,
                        onClick = {
                            albumDownloadBusy = true
                            albumDownloadStatus = "Downloading album..."
                            albumScope.launch {
                                val result = runCatching {
                                    LinkDownloads.downloadAlbum(
                                        context = albumContext,
                                        songs = current.songs,
                                        innerTube = vm.repo.innerTube,
                                        settings = vm.repo.settings,
                                        onProgress = { done, total, title ->
                                            if (title.isNotBlank()) {
                                                albumDownloadStatus =
                                                    "Downloading ${done + 1} " +
                                                    "of $total: $title"
                                            }
                                        },
                                    )
                                }.getOrNull()
                                albumDownloadBusy = false
                                albumDownloadStatus = result?.message
                                    ?: "Album download failed. " +
                                    "Check your connection and try again."
                            }
                        },
                    ) {
                        Icon(Icons.Filled.Download, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text(
                            if (albumDownloadBusy) "Downloading..."
                            else "Download album",
                        )
                    }
                    albumDownloadStatus?.let { statusText ->
                        Spacer(Modifier.height(8.dp))
                        Text(
                            statusText,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            if (current.songs.isEmpty() && !albumLoading) {
                item {
                    Text(
                        "No songs found for this album.",
                        modifier = Modifier.padding(32.dp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            itemsIndexed(
                current.songs, key = { index, s -> "$index-${s.id}" },
            ) { index, song ->
                SongRow(vm, song, onClick = { vm.playSongs(current.songs, index) })
            }
            item { Spacer(Modifier.height(24.dp)) }
        }
    }
}

@Composable
fun ArtistDetailScreen(
    vm: AppViewModel,
    artistId: String,
    artistName: String = "",
) {
    val prefs by vm.prefs.collectAsState()
    val page by vm.artistPage.collectAsState()
    LaunchedEffect(artistId) {
        if (vm.artistPage.value?.artist?.id != artistId) {
            vm.openArtist(artistId, artistName, navigate = false)
        }
    }
    val followed by vm.followedArtists.collectAsState()
    val isFollowing = followed.any { it.id == artistId }

    val artistLoading by vm.artistLoading.collectAsState()
    val artistError by vm.artistError.collectAsState()
    Column(Modifier.fillMaxSize()) {
        ScreenTopBar(
            page?.artist?.name ?: artistName.ifBlank { "Artist" },
            vm,
        )
        LoadingOrError(loading = false, error = artistError)
        val current = page?.takeIf { it.artist.id == artistId }
        if (current == null) {
            val loadError = artistError
            val loadingNow = artistLoading
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                if (loadError != null && !loadingNow) {
                    Button(onClick = { vm.openArtist(artistId, artistName, navigate = false) }) {
                        Text("Retry")
                    }
                } else {
                    CircularProgressIndicator()
                }
            }
            return@Column
        }
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                bottom = LocalBottomChromeInset.current,
            ),
        ) {
            item {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    AsyncImage(
                        model = current.artist.artworkUrl,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(160.dp)
                            .clip(RoundedCornerShape(80.dp)),
                    )
                    Spacer(Modifier.height(12.dp))
                    Text(
                        current.artist.name,
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                    )
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            enabled = current.topSongs.isNotEmpty(),
                            onClick = { vm.playSongs(current.topSongs, 0) },
                        ) {
                            Icon(Icons.Filled.PlayArrow, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("Play top songs")
                        }
                        OutlinedButton(onClick = { vm.followArtist(current.artist, !isFollowing) }) {
                            Icon(
                                if (isFollowing) Icons.Filled.Check else Icons.Filled.Add,
                                contentDescription = null,
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(if (isFollowing) "Following" else "Follow")
                        }
                    }
                }
            }
            item {
                ConcertInfoSection(
                    artistName = current.artist.name,
                    // User-supplied Bandsintown app ID from Settings;
                    // blank = honest browser links only.
                    repo = remember(prefs.bandsintownAppId) {
                        ConcertRepo(
                            bandsintownAppId = prefs.bandsintownAppId,
                        )
                    },
                    showFallbackLinks = true,
                    modifier = Modifier.padding(
                        horizontal = 16.dp,
                        vertical = 8.dp,
                    ),
                )
            }
            if (current.topSongs.isEmpty() && current.albums.isEmpty() &&
                !artistLoading
            ) {
                item {
                    Text(
                        "No songs or albums found for this artist.",
                        modifier = Modifier.padding(32.dp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (current.topSongs.isNotEmpty()) {
                item { SectionTitle("Top songs") }
                itemsIndexed(
                    current.topSongs, key = { index, s -> "$index-${s.id}" },
                ) { index, song ->
                    SongRow(vm, song, onClick = { vm.playSongs(current.topSongs, index) })
                }
            }
            if (current.albums.isNotEmpty()) {
                item { SectionTitle("Albums") }
                item {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        itemsIndexed(
                        current.albums, key = { index, a -> "$index-${a.id}" },
                    ) { _, album -> AlbumCard(vm, album) }
                    }
                }
            }
            item { Spacer(Modifier.height(24.dp)) }
        }
    }
}

@Composable
fun DownloadsScreen(vm: AppViewModel) {
    val downloaded by vm.downloaded.collectAsState()
    val progress by DownloadManager.progress.collectAsState()
    val context = androidx.compose.ui.platform.LocalContext.current
    var storageBytes by remember { mutableStateOf(0L) }
    LaunchedEffect(downloaded.size, progress) {
        storageBytes = runCatching { DownloadManager.storageUsed(context) }.getOrDefault(0L)
    }
    val songs = downloaded.map { it.toSong() }
    var deleteTarget by remember { mutableStateOf<Song?>(null) }

    Column(Modifier.fillMaxSize()) {
        ScreenTopBar(stringResource(R.string.downloads), vm)
        Text(
            "Storage used: ${"%.1f".format(storageBytes / 1024.0 / 1024.0)} MB",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
        )
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                bottom = LocalBottomChromeInset.current,
            ),
        ) {
            if (progress.isNotEmpty()) {
                item { SectionTitle("In progress") }
                items(progress.values.toList(), key = { it.songId }) { item ->
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(item.title.ifBlank { item.songId }, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    "${item.state} • ${item.percent}%",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            when (item.state) {
                                "Downloading", "Queued",
                                "Waiting for Wi-Fi" -> TextButton(
                                    onClick = {
                                        DownloadManager.pause(item.songId)
                                    },
                                ) { Text("Pause") }
                                else -> TextButton(
                                    onClick = {
                                        vm.resumeDownload(item.songId, item.title)
                                    },
                                ) {
                                    Text(
                                        if (item.state.startsWith("Failed")) {
                                            "Retry"
                                        } else {
                                            "Resume"
                                        },
                                    )
                                }
                            }
                            TextButton(onClick = { DownloadManager.cancel(context, item.songId) }) {
                                Text("Cancel")
                            }
                        }
                        LinearProgressIndicator(
                            progress = { (item.percent.toFloat() / 100f).coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
            if (songs.isNotEmpty()) {
                item { SectionTitle("Downloaded") }
                itemsIndexed(
                    songs, key = { index, s -> "$index-${s.id}" },
                ) { index, song ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.weight(1f)) {
                            SongRow(vm, song, onClick = { vm.playSongs(songs, index) })
                        }
                        IconButton(onClick = { deleteTarget = song }) {
                            Icon(Icons.Filled.Delete, contentDescription = "Delete download")
                        }
                    }
                }
            }
            if (songs.isEmpty() && progress.isEmpty()) {
                item {
                    Text(
                        "No downloads yet. Use a song's menu to download it for offline listening.",
                        modifier = Modifier.padding(32.dp),
                    )
                }
            }
        }
    }
    deleteTarget?.let { song ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("Delete download?") },
            text = {
                Text(
                    "\"${song.title}\" will be removed from this phone. " +
                        "You can download it again later.",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    vm.deleteDownload(song)
                    deleteTarget = null
                }) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) {
                    Text("Cancel")
                }
            },
        )
    }
}

/** Settings home; sections live in SettingsSections.kt (same package). */
@Composable
fun SettingsScreen(vm: AppViewModel) {
    SettingsHome(vm)
}
