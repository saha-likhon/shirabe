package com.sahalikhon.shirabe.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.QueueMusic
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.sahalikhon.shirabe.data.ArchiveConcerts
import com.sahalikhon.shirabe.data.MovieSoundtrack
import com.sahalikhon.shirabe.data.PlaylistImport
import com.sahalikhon.shirabe.data.Song
import com.sahalikhon.shirabe.data.Subsonic
import com.sahalikhon.shirabe.ui.AppViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Batch 3 Atelier tools (v1.2.0): playlist import (16), movie
 * soundtrack (17), Navidrome/Subsonic server (18) and FLAC live
 * concerts (19). Each section is self-contained: clear status and
 * error text, progress while matching, and Play / Queue / Save /
 * Download actions on the resulting songs.
 */

@Composable
private fun Batch3Status(text: String?, busy: Boolean) {
    if (text.isNullOrBlank() && !busy) return
    Row(
        Modifier.fillMaxWidth().padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (busy) {
            CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
        }
        Text(
            text.orEmpty(),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun Batch3SongList(
    vm: AppViewModel,
    songs: List<Song>,
    playlistName: String,
    showDownload: Boolean = false,
) {
    if (songs.isEmpty()) return
    Row(
        Modifier.fillMaxWidth().padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Button(onClick = { vm.playSongs(songs, 0) }) {
            Icon(Icons.Filled.PlayArrow, contentDescription = null)
            Spacer(Modifier.width(6.dp))
            Text("Play all (${songs.size})")
        }
        OutlinedButton(
            onClick = { vm.saveSongsAsPlaylist(playlistName, songs) },
        ) {
            Icon(Icons.Filled.QueueMusic, contentDescription = null)
            Spacer(Modifier.width(6.dp))
            Text("Save playlist")
        }
    }
    LazyColumn(Modifier.heightIn(max = 460.dp)) {
        itemsIndexed(songs, key = { index, s -> "$index-${s.id}" }) { index, song ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable { vm.playSongs(songs, index) }
                    .padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                AsyncImage(
                    model = song.artworkUrl,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(46.dp)
                        .clip(RoundedCornerShape(8.dp)),
                )
                Column(Modifier.weight(1f)) {
                    Text(
                        song.title,
                        style = MaterialTheme.typography.bodyLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        listOf(song.artist, song.format.orEmpty())
                            .filter { it.isNotBlank() }
                            .joinToString(" • "),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                IconButton(onClick = { vm.addToQueue(song) }) {
                    Icon(
                        Icons.Filled.QueueMusic,
                        contentDescription = "Add to queue",
                    )
                }
                if (showDownload) {
                    IconButton(onClick = { vm.download(song) }) {
                        Icon(
                            Icons.Filled.Download,
                            contentDescription = "Download",
                        )
                    }
                }
            }
            HorizontalDivider(
                color = MaterialTheme.colorScheme.outlineVariant,
            )
        }
    }
}

// ---- Feature 16: playlist import -----------------------------------

@Composable
fun PlaylistImportSection(vm: AppViewModel) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var link by rememberSaveable { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }
    var matched by remember { mutableStateOf<List<Song>>(emptyList()) }
    var playlistName by remember { mutableStateOf("Imported playlist") }
    var job by remember { mutableStateOf<Job?>(null) }

    fun runImport(fetch: suspend () -> PlaylistImport.ImportedPlaylist) {
        job?.cancel()
        busy = true
        matched = emptyList()
        status = "Reading playlist..."
        job = scope.launch {
            try {
                val imported = fetch()
                playlistName = imported.name
                status = "Found ${imported.tracks.size} tracks in " +
                    "\"${imported.name}\" (${imported.source}). Matching..."
                val result = PlaylistImport.matchTracks(
                    vm.repo.innerTube, imported.tracks,
                ) { done, total, title ->
                    status = if (title.isBlank()) {
                        "Matching finished."
                    } else {
                        "Matching ${done + 1} of $total: $title"
                    }
                }
                matched = result.matched
                status = buildString {
                    append(
                        "Matched ${result.matched.size} of " +
                            "${imported.tracks.size} songs.",
                    )
                    if (result.unmatched.isNotEmpty()) {
                        append(
                            " Not found: " + result.unmatched
                                .take(8)
                                .joinToString("; ") {
                                    if (it.artist.isBlank()) {
                                        it.title
                                    } else {
                                        "${it.title} — ${it.artist}"
                                    }
                                },
                        )
                        if (result.unmatched.size > 8) {
                            append(" (+${result.unmatched.size - 8} more)")
                        }
                        append(".")
                    }
                    if (result.matched.isNotEmpty()) {
                        append(" Play them or save as a playlist below.")
                    }
                }
            } catch (error: PlaylistImport.ImportException) {
                status = error.message
            } catch (error: Exception) {
                if (error is kotlinx.coroutines.CancellationException) {
                    status = "Import cancelled."
                } else {
                    status = "Import failed: ${error.message ?: "unknown error"}"
                }
            } finally {
                busy = false
            }
        }
    }

    val csvLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        runImport {
            val text = withContext(Dispatchers.IO) {
                context.contentResolver.openInputStream(uri)
                    ?.bufferedReader(Charsets.UTF_8)?.use { reader ->
                        // Cap CSV size (10M chars is far beyond any
                        // real playlist) so a huge file cannot OOM.
                        val chars = CharArray(10_000_001)
                        var read = 0
                        while (read < chars.size) {
                            val n = reader.read(chars, read, chars.size - read)
                            if (n < 0) break
                            read += n
                        }
                        if (read > 10_000_000) {
                            throw PlaylistImport.ImportException(
                                "That CSV file is too large.",
                            )
                        }
                        String(chars, 0, read)
                    }
            } ?: throw PlaylistImport.ImportException(
                "That file could not be read.",
            )
            val tracks = PlaylistImport.parseCsv(text)
            if (tracks.isEmpty()) {
                throw PlaylistImport.ImportException(
                    "No songs found in that CSV. It needs title and " +
                        "artist columns (or \"Artist - Title\" rows).",
                )
            }
            PlaylistImport.ImportedPlaylist(
                name = "Imported from CSV",
                source = "CSV",
                tracks = tracks,
            )
        }
    }

    Column(Modifier.padding(horizontal = 16.dp)) {
        Text(
            "Paste a public playlist or album link from Spotify, " +
                "Apple Music, Deezer, Tidal or JioSaavn. Shirabe " +
                "reads the track list and matches each song here. " +
                "Private playlists cannot be read — make it public " +
                "first, or import a CSV file.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(10.dp))
        OutlinedTextField(
            value = link,
            onValueChange = { link = it },
            label = { Text("Playlist link") },
            placeholder = { Text("https://open.spotify.com/playlist/...") },
            singleLine = false,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = {
                    runImport { PlaylistImport.fetchFromLink(link) }
                },
                enabled = !busy && link.isNotBlank(),
            ) { Text("Import link") }
            OutlinedButton(
                onClick = {
                    csvLauncher.launch(
                        arrayOf("text/csv", "text/comma-separated-values", "*/*"),
                    )
                },
                enabled = !busy,
            ) { Text("Import CSV file") }
            if (busy) {
                OutlinedButton(onClick = { job?.cancel() }) {
                    Text("Cancel")
                }
            }
        }
        Text(
            "CSV format: a header row with title,artist columns " +
                "(album and duration optional), or simple " +
                "\"Artist - Title\" rows.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 8.dp),
        )
        Batch3Status(status, busy)
        Batch3SongList(vm, matched, playlistName)
    }
}

// ---- Feature 17: movie soundtrack -----------------------------------

@Composable
fun MovieSoundtrackSection(vm: AppViewModel) {
    val scope = rememberCoroutineScope()
    var movie by rememberSaveable { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }
    var songs by remember { mutableStateOf<List<Song>>(emptyList()) }
    var albumTitle by remember { mutableStateOf<String?>(null) }
    var job by remember { mutableStateOf<Job?>(null) }

    Column(Modifier.padding(horizontal = 16.dp)) {
        Text(
            "Type a movie name and Shirabe finds its soundtrack " +
                "songs. Play them, queue them, or save the whole " +
                "soundtrack as a playlist.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(10.dp))
        // Pill search, same shape language as Home search.
        Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surfaceContainer,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                Modifier.padding(start = 16.dp, end = 6.dp, top = 2.dp, bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    Icons.Filled.Movie,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = movie,
                    onValueChange = { movie = it },
                    placeholder = { Text("Movie name, e.g. Dune") },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                IconButton(
                    onClick = {
                        job?.cancel()
                        busy = true
                        songs = emptyList()
                        albumTitle = null
                        job = scope.launch {
                            try {
                                val result = MovieSoundtrack.search(
                                    vm.repo.innerTube, movie,
                                ) { status = it }
                                songs = result.songs
                                albumTitle = result.albumTitle
                                status = when {
                                    result.songs.isEmpty() ->
                                        "No soundtrack songs found for " +
                                            "\"${result.movie}\". Try the " +
                                            "exact film title."
                                    result.albumTitle != null ->
                                        "Soundtrack: ${result.albumTitle} — " +
                                            "${result.songs.size} songs ready."
                                    else ->
                                        "${result.songs.size} soundtrack " +
                                            "songs found for ${result.movie}."
                                }
                                if (result.unmatchedTitles.isNotEmpty()) {
                                    status += " Not matched: " +
                                        result.unmatchedTitles
                                            .take(5)
                                            .joinToString("; ") + "."
                                }
                            } catch (error: Exception) {
                                status = if (
                                    error is kotlinx.coroutines
                                        .CancellationException
                                ) {
                                    "Search cancelled."
                                } else {
                                    "Soundtrack search failed: " +
                                        (error.message ?: "unknown error")
                                }
                            } finally {
                                busy = false
                            }
                        }
                    },
                    enabled = !busy && movie.isNotBlank(),
                ) {
                    Icon(Icons.Filled.Search, contentDescription = "Find soundtrack")
                }
            }
        }
        Batch3Status(status, busy)
        Batch3SongList(
            vm, songs,
            playlistName = albumTitle ?: "$movie soundtrack",
        )
    }
}

// ---- Feature 18: Navidrome / Subsonic --------------------------------

@Composable
fun SubsonicSection(vm: AppViewModel) {
    val prefs by vm.prefs.collectAsState()
    val scope = rememberCoroutineScope()
    var url by rememberSaveable(prefs.subsonicUrl) {
        mutableStateOf(prefs.subsonicUrl)
    }
    var user by rememberSaveable(prefs.subsonicUser) {
        mutableStateOf(prefs.subsonicUser)
    }
    var password by rememberSaveable { mutableStateOf("") }
    var query by rememberSaveable { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }
    var songs by remember { mutableStateOf<List<Song>>(emptyList()) }
    var albums by remember {
        mutableStateOf<List<Subsonic.Album>>(emptyList())
    }
    var listTitle by remember { mutableStateOf("Server songs") }

    fun server(): Subsonic.Server = Subsonic.Server(
        baseUrl = url.trim().trimEnd('/'),
        user = user.trim(),
        // Blank field keeps the saved password.
        password = password.ifEmpty { prefs.subsonicPassword },
    )

    fun save() {
        vm.updateSettings {
            it.setSubsonic(url, user, password.ifEmpty { prefs.subsonicPassword })
        }
    }

    Column(Modifier.padding(horizontal = 16.dp)) {
        Text(
            "Connect your own Navidrome or Subsonic server and " +
                "play your collection inside Shirabe. The password " +
                "stays on this phone and is only sent to your " +
                "server as a salted token. An https:// address is " +
                "required (Android blocks plain http).",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(10.dp))
        OutlinedTextField(
            value = url,
            onValueChange = { url = it },
            label = { Text("Server address") },
            placeholder = { Text("https://music.example.com") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = user,
            onValueChange = { user = it },
            label = { Text("Username") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = password,
            onValueChange = { password = it },
            label = {
                Text(
                    if (prefs.subsonicPassword.isNotEmpty()) {
                        "Password (saved — leave blank to keep)"
                    } else {
                        "Password"
                    },
                )
            },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = {
                    save()
                    busy = true
                    status = "Testing connection..."
                    scope.launch {
                        status = try {
                            Subsonic.ping(server())
                        } catch (error: Subsonic.SubsonicException) {
                            error.message
                        } catch (error: Exception) {
                            "Connection failed: ${error.message}"
                        } finally {
                            busy = false
                        }
                    }
                },
                enabled = !busy,
            ) { Text("Save & test connection") }
            OutlinedButton(
                onClick = {
                    save()
                    busy = true
                    status = "Loading newest albums..."
                    scope.launch {
                        try {
                            albums = Subsonic.newestAlbums(server())
                            songs = emptyList()
                            status = if (albums.isEmpty()) {
                                "No albums on this server yet."
                            } else {
                                "${albums.size} newest albums. Tap one " +
                                    "to see its songs."
                            }
                        } catch (error: Exception) {
                            status = error.message
                                ?: "Could not load albums."
                        } finally {
                            busy = false
                        }
                    }
                },
                enabled = !busy,
            ) { Text("Browse albums") }
        }
        Spacer(Modifier.height(12.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                label = { Text("Search your server") },
                singleLine = true,
                modifier = Modifier.weight(1f),
            )
            Button(
                onClick = {
                    save()
                    busy = true
                    status = "Searching your server..."
                    scope.launch {
                        try {
                            val result = Subsonic.search(server(), query)
                            songs = result.songs
                            albums = result.albums
                            listTitle = "Server: $query"
                            status = "${result.songs.size} songs, " +
                                "${result.albums.size} albums found."
                        } catch (error: Exception) {
                            status = error.message
                                ?: "Server search failed."
                        } finally {
                            busy = false
                        }
                    }
                },
                enabled = !busy && query.isNotBlank(),
            ) { Text("Search") }
        }
        Batch3Status(status, busy)
        if (albums.isNotEmpty()) {
            Text(
                "Albums",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(vertical = 6.dp),
            )
            LazyColumn(Modifier.heightIn(max = 320.dp)) {
                itemsIndexed(
                    albums, key = { index, a -> "$index-${a.id}" },
                ) { _, album ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable {
                                busy = true
                                status = "Loading ${album.title}..."
                                scope.launch {
                                    try {
                                        songs = Subsonic.albumSongs(
                                            server(), album.id,
                                        )
                                        listTitle = album.title
                                        status = "${songs.size} songs " +
                                            "in ${album.title}."
                                    } catch (error: Exception) {
                                        status = error.message
                                            ?: "Could not load album."
                                    } finally {
                                        busy = false
                                    }
                                }
                            }
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        AsyncImage(
                            model = Subsonic.coverUrl(
                                server(), album.coverArtId,
                            ),
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(46.dp)
                                .clip(RoundedCornerShape(8.dp)),
                        )
                        Column(Modifier.weight(1f)) {
                            Text(
                                album.title,
                                style = MaterialTheme.typography.bodyLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                listOf(
                                    album.artist,
                                    album.year.orEmpty(),
                                    if (album.songCount > 0) {
                                        "${album.songCount} songs"
                                    } else {
                                        ""
                                    },
                                ).filter { it.isNotBlank() }
                                    .joinToString(" • "),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme
                                    .onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant,
                    )
                }
            }
        }
        Batch3SongList(vm, songs, listTitle, showDownload = true)
    }
}

// ---- Feature 19: FLAC live concerts ----------------------------------

@Composable
fun ArchiveConcertsSection(vm: AppViewModel) {
    val scope = rememberCoroutineScope()
    var query by rememberSaveable { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }
    var concerts by remember {
        mutableStateOf<List<ArchiveConcerts.Concert>>(emptyList())
    }
    var songs by remember { mutableStateOf<List<Song>>(emptyList()) }
    var listTitle by remember { mutableStateOf("Live concert") }
    var job by remember { mutableStateOf<Job?>(null) }

    fun search() {
        job?.cancel()
        busy = true
        songs = emptyList()
        status = if (query.isBlank()) {
            "Loading popular live concerts..."
        } else {
            "Searching live concerts..."
        }
        job = scope.launch {
            try {
                concerts = ArchiveConcerts.search(query)
                status = if (concerts.isEmpty()) {
                    "No live concerts found. Try an artist name, " +
                        "for example \"Grateful Dead\"."
                } else {
                    "${concerts.size} concerts from the Internet " +
                        "Archive Live Music collection. Tap one for " +
                        "its FLAC tracks."
                }
            } catch (error: Exception) {
                status = error.message
                    ?: "Concert search failed. Check your connection."
            } finally {
                busy = false
            }
        }
    }

    Column(Modifier.padding(horizontal = 16.dp)) {
        Text(
            "Free live concert recordings in FLAC from the " +
                "Internet Archive's Live Music collection. Stream " +
                "them here or download tracks for offline listening. " +
                "FLAC files are large, so downloads can take a while.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(10.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                label = { Text("Artist or concert") },
                placeholder = { Text("e.g. Grateful Dead") },
                singleLine = true,
                modifier = Modifier.weight(1f),
            )
            Button(onClick = { search() }, enabled = !busy) {
                Text("Search")
            }
        }
        OutlinedButton(
            onClick = {
                query = ""
                search()
            },
            enabled = !busy,
            modifier = Modifier.padding(top = 8.dp),
        ) { Text("Browse popular concerts") }
        Batch3Status(status, busy)
        if (concerts.isNotEmpty() && songs.isEmpty()) {
            LazyColumn(Modifier.heightIn(max = 460.dp)) {
                itemsIndexed(
                    concerts, key = { index, c -> "$index-${c.identifier}" },
                ) { _, concert ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable {
                                busy = true
                                status = "Loading tracks..."
                                scope.launch {
                                    try {
                                        songs = ArchiveConcerts.tracks(
                                            concert,
                                        )
                                        listTitle = concert.title
                                        status = if (songs.isEmpty()) {
                                            "No audio files in this " +
                                                "concert recording."
                                        } else {
                                            "${songs.size} tracks " +
                                                "(${songs.first().format}) " +
                                                "ready to play or download."
                                        }
                                    } catch (error: Exception) {
                                        status = error.message
                                            ?: "Could not load tracks."
                                    } finally {
                                        busy = false
                                    }
                                }
                            }
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        AsyncImage(
                            model = concert.artworkUrl,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(46.dp)
                                .clip(RoundedCornerShape(8.dp)),
                        )
                        Column(Modifier.weight(1f)) {
                            Text(
                                concert.title,
                                style = MaterialTheme.typography.bodyLarge,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                listOf(
                                    concert.creator,
                                    concert.date.orEmpty(),
                                ).filter { it.isNotBlank() }
                                    .joinToString(" • "),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme
                                    .onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant,
                    )
                }
            }
        }
        if (songs.isNotEmpty()) {
            OutlinedButton(
                onClick = { songs = emptyList() },
                modifier = Modifier.padding(top = 4.dp),
            ) {
                Icon(Icons.Filled.Close, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text("Back to concerts")
            }
        }
        Batch3SongList(vm, songs, listTitle, showDownload = true)
    }
}
