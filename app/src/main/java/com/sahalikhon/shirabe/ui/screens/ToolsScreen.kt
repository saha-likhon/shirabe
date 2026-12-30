package com.sahalikhon.shirabe.ui.screens

import android.app.Activity
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.key
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.QueueMusic
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.IosShare
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Lyrics
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.Create
import androidx.compose.material.icons.filled.Insights
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Equalizer
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.ImportExport
import androidx.compose.material.icons.filled.Album
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.IconButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.sahalikhon.shirabe.data.AccentChoice
import com.sahalikhon.shirabe.data.Song
import com.sahalikhon.shirabe.features.CollectionExport
import com.sahalikhon.shirabe.features.DuplicateFinder
import com.sahalikhon.shirabe.features.DuplicateGroup
import com.sahalikhon.shirabe.features.DuplicateReviewList
import com.sahalikhon.shirabe.features.FolderBrowse
import com.sahalikhon.shirabe.features.hasDeviceMusicPermission
import com.sahalikhon.shirabe.features.FolderBrowseList
import com.sahalikhon.shirabe.features.LinkDownloads
import com.sahalikhon.shirabe.features.LocalMetadata
import com.sahalikhon.shirabe.features.LocalMetadataEditor
import com.sahalikhon.shirabe.features.LocalBottomChromeInset
import com.sahalikhon.shirabe.features.LyricsProviderPrioritySection
import com.sahalikhon.shirabe.features.M3u8
import com.sahalikhon.shirabe.features.MetadataEditDialog
import com.sahalikhon.shirabe.features.MusicFolder
import com.sahalikhon.shirabe.features.PasteLinkBar
import com.sahalikhon.shirabe.features.RewindRecapSection
import com.sahalikhon.shirabe.features.ShirabeBackup
import com.sahalikhon.shirabe.features.SmartPlaylist
import com.sahalikhon.shirabe.features.SmartPlaylists
import com.sahalikhon.shirabe.features.SmartPlaylistsSection
import com.sahalikhon.shirabe.ui.AppViewModel
import com.sahalikhon.shirabe.ui.Screen
import com.sahalikhon.shirabe.ui.theme.BebasNeue
import kotlinx.coroutines.launch

/**
 * Tools hub (Library > Tools): paste-a-link download, smart playlists,
 * folder browse, duplicate review, backup/restore, M3U8 import/export,
 * collection export, Rewind, lyrics provider priority and local
 * metadata editing. All heavy work runs in [rememberCoroutineScope]
 * jobs; results are reported in-line, never silently dropped.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ToolsScreen(vm: AppViewModel) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val deviceSongs by vm.deviceSongs.collectAsState()
    val liked by vm.liked.collectAsState()
    val history by vm.history.collectAsState()
    val downloaded by vm.downloaded.collectAsState()

    var linkBusy by remember { mutableStateOf(false) }
    var linkStatus by remember { mutableStateOf<String?>(null) }

    var smartPlaylists by remember { mutableStateOf<List<SmartPlaylist>>(emptyList()) }
    var smartLoading by remember { mutableStateOf(true) }

    var folders by remember { mutableStateOf<List<MusicFolder>>(emptyList()) }
    var foldersLoading by remember { mutableStateOf(true) }

    var duplicateGroups by remember { mutableStateOf<List<DuplicateGroup>?>(null) }
    var duplicateScanning by remember { mutableStateOf(false) }

    var status by remember { mutableStateOf<String?>(null) }
    var busyLabel by remember { mutableStateOf<String?>(null) }

    // Metadata editing state (picker -> dialog -> optional consent).
    var editQuery by remember { mutableStateOf("") }
    var editSong by remember { mutableStateOf<Song?>(null) }
    var editInitial by remember { mutableStateOf<LocalMetadata?>(null) }
    var editSaving by remember { mutableStateOf(false) }
    var editResult by remember { mutableStateOf<String?>(null) }
    var pendingEdit by remember { mutableStateOf<Pair<Song, LocalMetadata>?>(null) }
    var consentSender by remember {
        mutableStateOf<android.content.IntentSender?>(null)
    }

    fun saveMetadata(song: Song, metadata: LocalMetadata) {
        editSaving = true
        scope.launch {
            val result = runCatching {
                LocalMetadataEditor.write(context, song, metadata)
            }.getOrNull()
            editSaving = false
            when {
                result == null -> editResult = "Edit failed. Please try again."
                result.consentIntentSender != null -> {
                    // Android wants the user's consent for this file;
                    // remember the edit and retry after RESULT_OK.
                    pendingEdit = song to metadata
                    editResult = result.message
                    consentSender = result.consentIntentSender
                }
                else -> {
                    editResult = result.message
                    if (result.updated) vm.scanDeviceSongs(force = true)
                }
            }
        }
    }

    val consentLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult(),
    ) { activityResult ->
        val pending = pendingEdit
        pendingEdit = null
        if (activityResult.resultCode == Activity.RESULT_OK && pending != null) {
            saveMetadata(pending.first, pending.second)
        } else if (pending != null) {
            editResult = "Permission was not granted, so the edit was not saved."
        }
    }

    // When a consent sender arrives, launch it straight away.
    LaunchedEffect(consentSender) {
        val sender = consentSender ?: return@LaunchedEffect
        consentSender = null
        runCatching {
            consentLauncher.launch(IntentSenderRequest.Builder(sender).build())
        }.onFailure {
            editResult = "Android could not show the permission request."
            pendingEdit = null
        }
    }

    val backupExportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(ShirabeBackup.MIME_TYPE),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        busyLabel = "Exporting backup..."
        scope.launch {
            val ok = runCatching { ShirabeBackup.exportToUri(context, uri) }
                .getOrDefault(false)
            busyLabel = null
            status = if (ok) {
                "Backup exported. It holds your library, playlists and " +
                    "settings (no sign-in cookie)."
            } else {
                "Backup export failed. Try another location."
            }
        }
    }
    val backupImportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        busyLabel = "Importing backup..."
        scope.launch {
            val summary = runCatching {
                ShirabeBackup.importFromUri(context, uri)
            }.getOrNull()
            busyLabel = null
            status = if (summary == null) {
                "That file could not be read as a Shirabe backup."
            } else {
                buildString {
                    append(
                        "Backup merged: ${summary.songs} songs, " +
                            "${summary.favorites} favorites, " +
                            "${summary.playlists} playlists, " +
                            "${summary.albums} albums, " +
                            "${summary.artists} artists.",
                    )
                    if (summary.playlistsSkippedAsDuplicates > 0) {
                        append(
                            " ${summary.playlistsSkippedAsDuplicates} " +
                                "duplicate playlists skipped.",
                        )
                    }
                    if (summary.settingsApplied) append(" Settings applied.")
                    summary.warnings.forEach { append(" $it") }
                }
            }
        }
    }

    // Songs an M3U8 / collection export can carry: device songs plus
    // the library (liked, history, downloaded), de-duplicated.
    fun exportableSongs(): List<Song> =
        (deviceSongs + liked.map { it.toSong() } +
            history.map { it.toSong() } + downloaded.map { it.toSong() })
            .distinctBy { it.id }

    val m3u8ExportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(M3u8.MIME_TYPE),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val songs = exportableSongs()
        busyLabel = "Exporting playlist..."
        scope.launch {
            val ok = runCatching {
                M3u8.exportToUri(context, uri, songs, "Shirabe Library")
            }.getOrDefault(false)
            busyLabel = null
            status = when {
                songs.isEmpty() ->
                    "Nothing to export: your library is empty."
                ok ->
                    "Exported ${songs.size} songs as an M3U8 playlist."
                else ->
                "Playlist export failed. Try another location."
            }
        }
    }
    val m3u8ImportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        busyLabel = "Importing playlist..."
        scope.launch {
            val result = runCatching {
                M3u8.importFromUri(context, uri, "Imported playlist")
            }.getOrNull()
            busyLabel = null
            status = result?.message
                ?: "That playlist file could not be imported."
        }
    }

    val collectionExportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        runCatching {
            context.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or
                    Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
            )
        }
        val songs = exportableSongs()
        val downloadPaths = downloaded.associate { it.id to it.downloadPath }
        busyLabel = "Copying collection..."
        scope.launch {
            val result = runCatching {
                CollectionExport.exportToTree(
                    context = context,
                    treeUri = uri,
                    songs = songs,
                    downloadPathFor = { song -> downloadPaths[song.id] },
                    onProgress = { done, total, title ->
                        if (title.isNotBlank()) {
                            busyLabel = "Copying $done of $total: $title"
                        }
                    },
                )
            }.getOrNull()
            busyLabel = null
            status = result?.message
                ?: "Collection export failed. Try another folder."
        }
    }

    LaunchedEffect(Unit) {
        vm.scanDeviceSongs()
        smartLoading = true
        smartPlaylists = runCatching { SmartPlaylists.load(context) }
            .getOrDefault(emptyList())
        smartLoading = false
        foldersLoading = false
    }
    // Folder browse includes SAF-folder songs (vm.deviceSongs) as
    // extraSongs, and reloads when that list arrives/changes.
    LaunchedEffect(deviceSongs) {
        foldersLoading = true
        folders = runCatching {
            FolderBrowse.load(context, extraSongs = deviceSongs)
        }.getOrDefault(emptyList())
        foldersLoading = false
    }

    // Atelier navigation: hub (hero + 3x3 grid + theme packs, one
    // screen) -> section page (Download/Library/Create/Stats tabs)
    // -> tool page. No long scroll: every grid item and tab opens
    // its own page, back returns to the section or the hub.
    var page by rememberSaveable { mutableStateOf("hub") }
    var toolFromSection by rememberSaveable { mutableStateOf(false) }
    val toolGroup = mapOf(
        "Download" to "Download",
        "Playlists" to "Library", "Folders" to "Library",
        "Duplicates" to "Library", "Edit" to "Library",
        "Backup" to "Create", "Export" to "Create", "Lyrics" to "Create",
        "Rewind" to "Stats",
        "Sound" to "Sound",
        "Import" to "Discover", "Movie" to "Discover",
        "Server" to "Discover", "Concerts" to "Discover",
    )
    val currentGroup = when {
        page.startsWith("section:") -> page.removePrefix("section:")
        page.startsWith("tool:") -> toolGroup[page.removePrefix("tool:")]
        else -> null
    }
    val goBack: () -> Unit = {
        page = if (page.startsWith("tool:") && toolFromSection &&
            currentGroup != null
        ) {
            "section:$currentGroup"
        } else {
            "hub"
        }
    }
    BackHandler(enabled = page != "hub") { goBack() }

    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            colors = androidx.compose.material3.TopAppBarDefaults.topAppBarColors(
                containerColor = androidx.compose.ui.graphics.Color.Transparent,
            ),
            windowInsets = androidx.compose.foundation.layout.WindowInsets(0, 0, 0, 0),
            title = {
                Text(
                    when {
                        page == "hub" -> "Atelier"
                        page.startsWith("section:") ->
                            page.removePrefix("section:")
                        else -> page.removePrefix("tool:")
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.ExtraBold,
                )
            },
            navigationIcon = {
                if (page != "hub") {
                    IconButton(onClick = goBack) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back to Atelier",
                        )
                    }
                }
            },
        )
        Row(
            Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            listOf("Download", "Library", "Create", "Discover", "Sound", "Stats").forEach { tab ->
                FilterChip(
                    selected = currentGroup == tab,
                    onClick = { page = "section:$tab" },
                    label = { Text(tab) },
                )
            }
        }
        if (busyLabel != null || status != null) {
            Card(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
            ) {
                Row(
                    Modifier.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (busyLabel != null) CircularProgressIndicator()
                    Text(
                        busyLabel ?: status.orEmpty(),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
        }
        // Hub fits one screen (no scroll); every other page keeps
        // its OWN scroll position, keyed by page, so returning to
        // a section/tool never inherits another page's offset.
        val pageScroll = key(page) {
            rememberSaveable(page, saver = ScrollState.Saver) {
                ScrollState(0)
            }
        }
        // Always scrollable: the hub now carries the look-and-feel
        // card too, and the bottom inset keeps the last card clear
        // of the floating mini-player/nav glass.
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(pageScroll)
                .padding(
                    bottom = 32.dp + LocalBottomChromeInset.current,
                ),
        ) {
            if (page == "hub") {
                AtelierHero(
                    deviceCount = deviceSongs.size,
                    downloadedCount = downloaded.size,
                    likedCount = liked.size,
                )
                AtelierQuickGrid { label ->
                    toolFromSection = false
                    page = "tool:$label"
                }
                Card(
                    onClick = { vm.go(Screen.Downloads) },
                    shape = RoundedCornerShape(
                        topStart = 20.dp, topEnd = 8.dp,
                        bottomEnd = 20.dp, bottomStart = 8.dp,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 2.dp),
                ) {
                    Row(
                        Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Icon(
                            Icons.Filled.CloudDownload,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                        Column(Modifier.weight(1f)) {
                            Text(
                                "Downloads",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                "${downloaded.size} downloaded · " +
                                    "progress, pause and resume",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme
                                    .onSurfaceVariant,
                            )
                        }
                    }
                }
            Card(
                onClick = {
                    toolFromSection = false
                    page = "tool:Sound"
                },
                shape = RoundedCornerShape(
                    topStart = 20.dp, topEnd = 8.dp,
                    bottomEnd = 20.dp, bottomStart = 8.dp,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 2.dp),
            ) {
                Row(
                    Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Icon(
                        Icons.Filled.GraphicEq,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                    )
                    Column(Modifier.weight(1f)) {
                        Text(
                            "Sound Lab",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            "Car EQ · AutoEq correction · parametric EQ · " +
                                "8D, slowed, sing-along · night volume · USB DAC",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            Card(
                onClick = {
                    toolFromSection = false
                    page = "section:Discover"
                },
                shape = RoundedCornerShape(
                    topStart = 20.dp, topEnd = 8.dp,
                    bottomEnd = 20.dp, bottomStart = 8.dp,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 2.dp),
            ) {
                Row(
                    Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Icon(
                        Icons.Filled.ImportExport,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                    )
                    Column(Modifier.weight(1f)) {
                        Text(
                            "Import, movie, server & concerts",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            "Import playlists (Spotify, Apple, Deezer, " +
                                "Tidal, JioSaavn, CSV) · movie " +
                                "soundtracks · your Navidrome server · " +
                                "FLAC live concerts",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            ToolsSectionTitle("Theme packs")
            val atelierPrefs by vm.prefs.collectAsState()
            Row(
                Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                listOf(
                    Triple(AccentChoice.MONOCHROME, "Monochrome", Color(0xFFE4E5E7)),
                    Triple(AccentChoice.LIME, "Olive", Color(0xFFD7FA77)),
                    Triple(AccentChoice.SAPPHIRE, "Sapphire Night", Color(0xFF8EBBFF)),
                    Triple(AccentChoice.AMETHYST, "Amethyst Smoke", Color(0xFFCDB4FF)),
                    Triple(AccentChoice.SOLAR, "Solar Flare", Color(0xFFFF9A4D)),
                    Triple(AccentChoice.INDIGO, "Indigo Wave", Color(0xFF93A5FF)),
                    Triple(AccentChoice.MORNYE_GREEN, "Mornye Green", Color(0xFF9FD67A)),
                    Triple(AccentChoice.GRAPHITE, "AMOLED Graphite", Color(0xFFC9CBC9)),
                    Triple(AccentChoice.MIDNIGHT_ICE, "Midnight Ice", Color(0xFFA8D8FF)),
                    Triple(AccentChoice.TEAL_LAGOON, "Teal Lagoon", Color(0xFF7FD1C8)),
                    Triple(AccentChoice.POOKIE, "Pookie", Color(0xFFFFB3D1)),
                    Triple(AccentChoice.DOCTOR_DOOM, "Doctor Doom", Color(0xFF7FB069)),
                ).forEach { (choice, name, colour) ->
                    val selected = atelierPrefs.accentChoice == choice
                    Column(
                        Modifier
                            .clip(RoundedCornerShape(16.dp))
                            .background(colour.copy(alpha = 0.22f))
                            .border(
                                width = if (selected) 2.dp else 1.dp,
                                color = if (selected) {
                                    MaterialTheme.colorScheme.onSurface
                                } else {
                                    MaterialTheme.colorScheme.outlineVariant
                                },
                                shape = RoundedCornerShape(16.dp),
                            )
                            .clickable {
                                vm.updateSettings { it.setAccentChoice(choice) }
                            }
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Box(
                            Modifier.size(24.dp).clip(CircleShape).background(colour),
                        )
                        Text(
                            name,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }
            ToolsSectionTitle("Look and feel")
            Card(
                onClick = { vm.go(Screen.Settings) },
                shape = RoundedCornerShape(
                    topStart = 20.dp, topEnd = 8.dp,
                    bottomEnd = 20.dp, bottomStart = 8.dp,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 2.dp),
            ) {
                Row(
                    Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Icon(
                        Icons.Filled.AutoAwesome,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                    )
                    Column(Modifier.weight(1f)) {
                        Text(
                            "Glass, cover colour and fonts",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            "Frosted glass blur, cover-colour theming " +
                                "and font choice live in " +
                                "Settings > Appearance. Search " +
                                "settings to jump straight there.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme
                                .onSurfaceVariant,
                        )
                    }
                }
            }
            }
            if (page == "section:Sound") {
                AtelierGroupHeader(
                    Icons.Filled.GraphicEq,
                    "Sound",
                    "Sound Lab, equalizer and visualizer",
                )
                Spacer(Modifier.height(12.dp))
                listOf(
                    Triple(
                        "Sound Lab",
                        Icons.Filled.GraphicEq,
                        "Master preset, lossless, night volume, " +
                            "AutoEq, car EQ and USB DAC",
                    ),
                    Triple(
                        "Equalizer",
                        Icons.Filled.Equalizer,
                        "Bands, presets and the full Sound Lab",
                    ),
                    Triple(
                        "Visualizer",
                        Icons.Filled.BarChart,
                        "Style, colour, floating wave and " +
                            "lock-screen wave (Settings > Visualizer)",
                    ),
                ).forEach { (label, icon, subtitle) ->
                    Card(
                        onClick = {
                            when (label) {
                                "Sound Lab" -> {
                                    toolFromSection = true
                                    page = "tool:Sound"
                                }
                                "Equalizer" -> vm.go(Screen.Equalizer)
                                else -> vm.go(Screen.Settings)
                            }
                        },
                        shape = RoundedCornerShape(
                            topStart = 20.dp, topEnd = 8.dp,
                            bottomEnd = 20.dp, bottomStart = 8.dp,
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 5.dp),
                    ) {
                        Row(
                            Modifier.padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement =
                                Arrangement.spacedBy(14.dp),
                        ) {
                            Box(
                                Modifier
                                    .size(44.dp)
                                    .clip(CircleShape)
                                    .background(
                                        MaterialTheme.colorScheme
                                            .primaryContainer,
                                    ),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    icon,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme
                                        .onPrimaryContainer,
                                    modifier = Modifier.size(22.dp),
                                )
                            }
                            Column {
                                Text(
                                    label,
                                    style = MaterialTheme.typography
                                        .titleSmall,
                                    fontWeight = FontWeight.Bold,
                                )
                                Text(
                                    subtitle,
                                    style = MaterialTheme.typography
                                        .bodySmall,
                                    color = MaterialTheme.colorScheme
                                        .onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
            if (page == "section:Library" || page == "section:Create" ||
                page == "section:Stats" || page == "section:Discover"
            ) {
                val sectionTools = when (currentGroup) {
                    "Library" -> listOf(
                        Triple("Playlists", Icons.Filled.QueueMusic, "Smart playlists from your library"),
                        Triple("Folders", Icons.Filled.Folder, "Browse folders on this device"),
                        Triple("Duplicates", Icons.Filled.ContentCopy, "Find copies of the same song"),
                        Triple("Edit", Icons.Filled.Edit, "Edit title, artist and album"),
                    )
                    "Create" -> listOf(
                        Triple("Backup", Icons.Filled.Backup, "Back up and restore your library"),
                        Triple("Export", Icons.Filled.IosShare, "M3U8 playlists and collection export"),
                        Triple("Lyrics", Icons.Filled.Lyrics, "Lyrics provider priority"),
                    )
                    "Discover" -> listOf(
                        Triple("Import", Icons.Filled.ImportExport, "Spotify, Apple, Deezer, Tidal, JioSaavn or CSV playlist"),
                        Triple("Movie", Icons.Filled.Movie, "Find a film's soundtrack songs"),
                        Triple("Server", Icons.Filled.Dns, "Your Navidrome / Subsonic server"),
                        Triple("Concerts", Icons.Filled.Album, "FLAC live concerts (Internet Archive)"),
                    )
                    else -> listOf(
                        Triple("Rewind", Icons.Filled.History, "Your listening, recapped"),
                    )
                }
                AtelierGroupHeader(
                    when (currentGroup) {
                        "Library" -> Icons.Filled.LibraryMusic
                        "Create" -> Icons.Filled.Create
                        "Discover" -> Icons.Filled.Movie
                        else -> Icons.Filled.Insights
                    },
                    currentGroup.orEmpty(),
                    when (currentGroup) {
                        "Library" -> "Organize what is already yours"
                        "Create" -> "Back up, export and make it yours"
                        "Discover" -> "Bring music in from everywhere"
                        else -> "Your listening, recapped"
                    },
                )
                Spacer(Modifier.height(12.dp))
                sectionTools.forEach { (label, icon, subtitle) ->
                    Card(
                        onClick = {
                            toolFromSection = true
                            page = "tool:$label"
                        },
                        shape = RoundedCornerShape(
                            topStart = 20.dp, topEnd = 8.dp,
                            bottomEnd = 20.dp, bottomStart = 8.dp,
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 5.dp),
                    ) {
                        Row(
                            Modifier.padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            Box(
                                Modifier
                                    .size(44.dp)
                                    .clip(CircleShape)
                                    .background(
                                        MaterialTheme.colorScheme.primaryContainer,
                                    ),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    icon,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme
                                        .onPrimaryContainer,
                                    modifier = Modifier.size(22.dp),
                                )
                            }
                            Column {
                                Text(
                                    label,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                )
                                Text(
                                    subtitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme
                                        .onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
                if (currentGroup == "Stats") {
                    Card(
                        onClick = { vm.go(Screen.Stats) },
                        shape = RoundedCornerShape(
                            topStart = 20.dp, topEnd = 8.dp,
                            bottomEnd = 20.dp, bottomStart = 8.dp,
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 5.dp),
                    ) {
                        Row(
                            Modifier.padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            Box(
                                Modifier
                                    .size(44.dp)
                                    .clip(CircleShape)
                                    .background(
                                        MaterialTheme.colorScheme.primaryContainer,
                                    ),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    Icons.Filled.BarChart,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme
                                        .onPrimaryContainer,
                                    modifier = Modifier.size(22.dp),
                                )
                            }
                            Column {
                                Text(
                                    "Listening stats",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                )
                                Text(
                                    "Plays, time and top songs",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme
                                        .onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
            if (page == "section:Download" || page == "tool:Download") {
            ToolsSectionTitle("Download from a link")
            PasteLinkBar(
                busy = linkBusy,
                statusMessage = linkStatus,
                onDownloadLink = { input ->
                    linkBusy = true
                    linkStatus = "Opening link..."
                    scope.launch {
                        val result = runCatching {
                            LinkDownloads.downloadFromLink(
                                context = context,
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
            }
            if (page == "tool:Playlists") {
            ToolsSectionTitle("Smart playlists")
            if (smartLoading) {
                ToolsLoadingRow("Loading smart playlists...")
            } else {
                SmartPlaylistsSection(
                    playlists = smartPlaylists,
                    onPlaylistClick = { playlist ->
                        if (playlist.songs.isEmpty()) {
                            status = "\"${playlist.title}\" is empty for now."
                        } else {
                            vm.playSongs(playlist.songs, 0)
                        }
                    },
                )
            }
            }
            if (page == "tool:Folders") {
            ToolsSectionTitle("Folders on this device")
            if (foldersLoading) {
                ToolsLoadingRow("Loading folders...")
            } else {
                // FolderBrowseList is a LazyColumn: give it a bounded
                // height inside this scrolling hub.
                FolderBrowseList(
                    folders = folders,
                    modifier = Modifier.heightIn(max = 420.dp),
                    onSongClick = { song -> vm.playSongs(listOf(song), 0) },
                    onPlayFolder = { folder ->
                        if (folder.songs.isNotEmpty()) {
                            vm.playSongs(folder.songs, 0)
                        }
                    },
                )
            }
            }
            if (page == "tool:Duplicates") {
            ToolsSectionTitle("Duplicate songs")
            Text(
                "Find copies of the same song on this device. Review " +
                    "only: Shirabe never deletes anything here.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
            Spacer(Modifier.height(8.dp))
            var duplicateMessage by remember {
                mutableStateOf<String?>(null)
            }
            if (duplicateMessage != null) {
                Text(
                    duplicateMessage.orEmpty(),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
                Spacer(Modifier.height(8.dp))
            }
            Button(
                onClick = {
                    if (!hasDeviceMusicPermission(context)) {
                        // Without audio access a scan would find
                        // nothing and falsely report "no duplicates".
                        duplicateMessage =
                            "Allow audio access in Library first: " +
                                "without it Shirabe cannot see songs " +
                                "on this device to compare."
                        duplicateGroups = null
                        return@Button
                    }
                    duplicateMessage = null
                    duplicateScanning = true
                    scope.launch {
                        duplicateGroups = runCatching {
                            DuplicateFinder.scan(context)
                        }.getOrDefault(emptyList())
                        duplicateScanning = false
                    }
                },
                enabled = !duplicateScanning,
                modifier = Modifier.padding(horizontal = 16.dp),
            ) {
                Text(
                    when {
                        duplicateScanning -> "Scanning..."
                        duplicateGroups == null -> "Scan for duplicates"
                        else -> "Scan again"
                    },
                )
            }
            val groups = duplicateGroups
            if (groups != null) {
                DuplicateReviewList(
                    groups = groups,
                    modifier = Modifier.heightIn(max = 420.dp),
                    onSongClick = { song -> vm.playSongs(listOf(song), 0) },
                )
            }
            }
            if (page == "tool:Edit") {
            ToolsSectionTitle("Edit song details")
            Text(
                "Pick a song from this device to edit its title, " +
                    "artist and album in the device library.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = editQuery,
                onValueChange = { editQuery = it },
                label = { Text("Search device songs") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
            )
            val editableSongs = deviceSongs
                .filter { LocalMetadataEditor.isEditable(it) }
                .filter { song ->
                    editQuery.isBlank() ||
                        song.title.contains(editQuery, ignoreCase = true) ||
                        song.artist.contains(editQuery, ignoreCase = true)
                }
            if (editableSongs.isEmpty()) {
                Text(
                    "No editable device songs found. Allow audio " +
                        "access in Library first.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(16.dp),
                )
            } else {
                LazyColumn(Modifier.heightIn(max = 300.dp)) {
                    items(editableSongs.take(200), key = { it.id }) { song ->
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .clickable {
                                    editResult = null
                                    scope.launch {
                                        editInitial = runCatching {
                                            LocalMetadataEditor.read(context, song)
                                        }.getOrNull() ?: LocalMetadata(
                                            title = song.title,
                                            artist = song.artist,
                                            album = song.album.orEmpty(),
                                        )
                                        editSong = song
                                    }
                                }
                                .padding(horizontal = 16.dp, vertical = 10.dp),
                        ) {
                            Text(
                                song.title,
                                style = MaterialTheme.typography.bodyLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                song.artist,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        HorizontalDivider(
                            color = MaterialTheme.colorScheme.outlineVariant,
                            modifier = Modifier.padding(horizontal = 16.dp),
                        )
                    }
                }
            }
            }
            if (page == "tool:Backup") {
            ToolsSectionTitle("Backup and restore")
            Text(
                "Export your library, playlists and settings to a JSON " +
                    "file, or merge a backup back in. Importing never " +
                    "deletes what is already here.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
            Spacer(Modifier.height(8.dp))
            Row(
                Modifier.padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(
                    onClick = {
                        backupExportLauncher.launch(ShirabeBackup.SUGGESTED_FILE_NAME)
                    },
                ) { Text("Export backup") }
                OutlinedButton(
                    onClick = {
                        backupImportLauncher.launch(arrayOf("application/json", "*/*"))
                    },
                ) { Text("Import backup") }
            }
            }
            if (page == "tool:Export") {
            ToolsSectionTitle("Playlists (M3U8)")
            Text(
                "Export your library as an M3U8 playlist other players " +
                    "can open, or import one as a new playlist.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
            Spacer(Modifier.height(8.dp))
            Row(
                Modifier.padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(
                    onClick = {
                        if (exportableSongs().isEmpty()) {
                            status = "Nothing to export yet: your " +
                                "library is empty, so no playlist " +
                                "file was created."
                        } else {
                            m3u8ExportLauncher.launch(
                                "shirabe-library.m3u8",
                            )
                        }
                    },
                ) { Text("Export M3U8") }
                OutlinedButton(
                    onClick = {
                        m3u8ImportLauncher.launch(
                            arrayOf(M3u8.MIME_TYPE, "audio/mpegurl", "*/*"),
                        )
                    },
                ) { Text("Import M3U8") }
            }

            ToolsSectionTitle("Export collection to a folder")
            Text(
                "Copy device and downloaded songs into Artist/Album " +
                    "folders you pick, with a playlist file, ready to " +
                    "move to another phone or computer.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
            Spacer(Modifier.height(8.dp))
            Button(
                onClick = { collectionExportLauncher.launch(null) },
                modifier = Modifier.padding(horizontal = 16.dp),
            ) { Text("Choose folder and export") }
            }
            if (page == "tool:Lyrics") {
            ToolsSectionTitle("Lyrics providers")
            LyricsProviderPrioritySection(
                modifier = Modifier.padding(horizontal = 16.dp),
                // Reordering refetches the current song at once
                // instead of silently keeping cached lyrics.
                onPriorityChanged = {
                    vm.loadLyrics(forceRefresh = true)
                },
            )
            }
            if (page == "tool:Sound") {
            Column(Modifier.padding(horizontal = 16.dp)) {
                SoundLabSection(vm)
            }
            }
            if (page == "tool:Import") {
            ToolsSectionTitle("Import a playlist")
            PlaylistImportSection(vm)
            }
            if (page == "tool:Movie") {
            ToolsSectionTitle("Movie soundtrack")
            MovieSoundtrackSection(vm)
            }
            if (page == "tool:Server") {
            ToolsSectionTitle("Navidrome / Subsonic server")
            SubsonicSection(vm)
            }
            if (page == "tool:Concerts") {
            ToolsSectionTitle("FLAC live concerts")
            ArchiveConcertsSection(vm)
            }
            if (page == "tool:Rewind") {
            ToolsSectionTitle("Rewind recap")
            RewindRecapSection(
                modifier = Modifier.padding(horizontal = 16.dp),
            )
            }
        }
    }

    val songToEdit = editSong
    val initial = editInitial
    if (songToEdit != null && initial != null) {
        MetadataEditDialog(
            song = songToEdit,
            initial = initial,
            onDismiss = {
                editSong = null
                editInitial = null
                editResult = null
                pendingEdit = null
            },
            onSave = { metadata -> saveMetadata(songToEdit, metadata) },
            saving = editSaving,
            resultMessage = editResult,
        )
    }
}

@Composable
private fun ToolsSectionTitle(title: String) {
    Row(
        Modifier.padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            Modifier
                .size(width = 4.dp, height = 22.dp)
                .clip(RoundedCornerShape(50))
                .background(MaterialTheme.colorScheme.primary),
        )
        Text(
            title,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.ExtraBold,
        )
    }
}

@Composable
private fun AtelierHero(deviceCount: Int, downloadedCount: Int, likedCount: Int) {
    val primary = MaterialTheme.colorScheme.primary
    val surface = MaterialTheme.colorScheme.surfaceVariant
    Box(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .clip(RoundedCornerShape(topStart = 32.dp, topEnd = 12.dp, bottomEnd = 32.dp, bottomStart = 12.dp))
            .background(
                Brush.linearGradient(
                    listOf(primary.copy(alpha = 0.85f), surface, surface),
                ),
            )
            .padding(horizontal = 18.dp, vertical = 12.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(Icons.Filled.AutoAwesome, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
                Text(
                    "YOUR MUSIC WORKSHOP",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }
            Text(
                "ATELIER",
                fontFamily = BebasNeue,
                style = MaterialTheme.typography.displaySmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                "Download, organize, create and recap — two taps away.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AtelierStatPill("$deviceCount on device")
                AtelierStatPill("$downloadedCount downloaded")
                AtelierStatPill("$likedCount liked")
            }
        }
    }
}

@Composable
private fun AtelierStatPill(text: String) {
    Box(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.75f))
            .padding(horizontal = 10.dp, vertical = 5.dp),
    ) {
        Text(text, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
    }
}

private data class AtelierAction(val label: String, val icon: ImageVector)

@Composable
private fun AtelierQuickGrid(onTap: (String) -> Unit) {
    val actions = listOf(
        AtelierAction("Download", Icons.Filled.Download),
        AtelierAction("Playlists", Icons.Filled.QueueMusic),
        AtelierAction("Folders", Icons.Filled.Folder),
        AtelierAction("Duplicates", Icons.Filled.ContentCopy),
        AtelierAction("Backup", Icons.Filled.Backup),
        AtelierAction("Export", Icons.Filled.IosShare),
        AtelierAction("Edit", Icons.Filled.Edit),
        AtelierAction("Rewind", Icons.Filled.History),
        AtelierAction("Lyrics", Icons.Filled.Lyrics),
    )
    Column(
        Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        actions.chunked(3).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { action ->
                    Card(
                        onClick = { onTap(action.label) },
                        shape = RoundedCornerShape(topStart = 20.dp, topEnd = 8.dp, bottomEnd = 20.dp, bottomStart = 8.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        Column(
                            Modifier.padding(vertical = 9.dp).fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Box(
                                Modifier
                                    .size(34.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primaryContainer),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    action.icon,
                                    contentDescription = action.label,
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                            Text(
                                action.label,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                            )
                        }
                    }
                }
                repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun AtelierGroupHeader(icon: ImageVector, title: String, subtitle: String) {
    Row(
        Modifier.padding(start = 20.dp, end = 20.dp, top = 28.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            Modifier
                .size(44.dp)
                .clip(RoundedCornerShape(topStart = 16.dp, topEnd = 6.dp, bottomEnd = 16.dp, bottomStart = 6.dp))
                .background(MaterialTheme.colorScheme.primary),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(22.dp))
        }
        Column {
            Text(title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.ExtraBold)
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun ToolsLoadingRow(label: String) {
    Row(
        Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        CircularProgressIndicator()
        Text(label, style = MaterialTheme.typography.bodyMedium)
    }
}
