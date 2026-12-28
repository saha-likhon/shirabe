package com.sahalikhon.shirabe.features

import android.os.Build
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.sahalikhon.shirabe.data.Song
import com.sahalikhon.shirabe.ui.theme.Accent
import com.sahalikhon.shirabe.ui.theme.OnAccent

/**
 * Composables for feature group A. All colors come from the app's
 * olive-lime MaterialTheme (ui/theme) with the lime [Accent] reserved
 * for small badges, so light/dark/AMOLED all stay correct.
 */

internal fun formatDuration(totalSec: Int): String {
    if (totalSec <= 0) return "--:--"
    val minutes = totalSec / 60
    val seconds = totalSec % 60
    return "%d:%02d".format(minutes, seconds)
}

@Composable
private fun AccentBadge(text: String) {
    Surface(color = Accent, shape = RoundedCornerShape(50)) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = OnAccent,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
        )
    }
}

@Composable
private fun SongRow(
    title: String,
    subtitle: String,
    trailing: String? = null,
    badge: String? = null,
    onClick: (() -> Unit)? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable { onClick() } else Modifier)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = Icons.Filled.MusicNote,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(22.dp),
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (badge != null) {
            Spacer(Modifier.width(8.dp))
            AccentBadge(badge)
        }
        if (trailing != null) {
            Spacer(Modifier.width(8.dp))
            Text(
                text = trailing,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

// ---------------------------------------------------------------------
// 4. Duplicate review (report only; nothing is deleted here)
// ---------------------------------------------------------------------

@Composable
fun DuplicateReviewList(
    groups: List<DuplicateGroup>,
    modifier: Modifier = Modifier,
    onSongClick: (Song) -> Unit = {},
) {
    if (groups.isEmpty()) {
        Column(modifier.padding(24.dp)) {
            Text(
                text = "No duplicates found",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = "Songs on this device with the same title, " +
                    "artist and length will appear here for review.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        return
    }
    val totalWasted = groups.sumOf { it.wastedBytes }
    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Column {
                Text(
                    text = "${groups.size} duplicate groups",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = "About ${formatBytes(totalWasted)} could be " +
                        "freed. Review only: Shirabe does not delete " +
                        "anything here. Remove extra copies with your " +
                        "file manager if you want.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        items(groups, key = { group ->
            group.songs.joinToString("|") { it.song.id }
        }) { group ->
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant,
                ),
                shape = RoundedCornerShape(16.dp),
            ) {
                Column(Modifier.padding(vertical = 8.dp)) {
                    Row(
                        modifier = Modifier.padding(
                            horizontal = 16.dp,
                            vertical = 6.dp,
                        ),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Filled.ContentCopy,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp),
                        )
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = group.title,
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = "${group.artist} · " +
                                    "${group.songs.size} copies · " +
                                    "wastes ${formatBytes(group.wastedBytes)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        AccentBadge(group.confidence.label)
                    }
                    group.songs.forEach { info ->
                        SongRow(
                            title = info.displayName.ifBlank { info.song.title },
                            subtitle = listOf(
                                info.relativePath.trim('/').ifBlank { "Internal storage" },
                                formatBytes(info.sizeBytes),
                            ).joinToString(" · "),
                            trailing = formatDuration(info.song.durationSec),
                            badge = if (info.song.id == group.suggestedKeepId) {
                                "Keep"
                            } else {
                                null
                            },
                            onClick = { onSongClick(info.song) },
                        )
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------------
// 8. Folder browse (expandable folder rows)
// ---------------------------------------------------------------------

@Composable
fun FolderBrowseList(
    folders: List<MusicFolder>,
    modifier: Modifier = Modifier,
    onSongClick: (Song) -> Unit = {},
    onPlayFolder: (MusicFolder) -> Unit = {},
) {
    if (folders.isEmpty()) {
        Column(modifier.padding(24.dp)) {
            Text(
                text = "No folders with music",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = "Allow audio access and songs on this device " +
                    "will be grouped by their folder here.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        return
    }
    var expandedPath by remember { mutableStateOf<String?>(null) }
    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(vertical = 8.dp),
    ) {
        // Flattened lazy items: expanded folder songs are their own
        // lazy rows, so a folder with thousands of songs does not
        // compose every row at once.
        folders.forEach { folder ->
            val expanded = expandedPath == folder.path
            item(key = "folder:" + folder.path) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            expandedPath =
                                if (expanded) null else folder.path
                        }
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.Filled.Folder,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(26.dp),
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = folder.name,
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = "${folder.path} · " +
                                "${folder.songs.size} songs · " +
                                formatDuration(folder.totalDurationSec),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme
                                .onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    TextButton(onClick = { onPlayFolder(folder) }) {
                        Text("Play")
                    }
                    Icon(
                        imageVector = if (expanded) {
                            Icons.Filled.ExpandLess
                        } else {
                            Icons.Filled.ExpandMore
                        },
                        contentDescription =
                            if (expanded) "Collapse" else "Expand",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (expanded) {
                items(
                    folder.songs,
                    key = { song -> folder.path + "|" + song.id },
                ) { song ->
                    SongRow(
                        title = song.title,
                        subtitle = song.artist,
                        trailing = formatDuration(song.durationSec),
                        onClick = { onSongClick(song) },
                    )
                }
                item(key = "divider:" + folder.path) {
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant,
                        modifier = Modifier.padding(horizontal = 16.dp),
                    )
                }
            }
        }
    }
}

// ---------------------------------------------------------------------
// 7. Smart playlists section
// ---------------------------------------------------------------------

@Composable
fun SmartPlaylistsSection(
    playlists: List<SmartPlaylist>,
    modifier: Modifier = Modifier,
    onPlaylistClick: (SmartPlaylist) -> Unit = {},
) {
    Column(modifier) {
        playlists.forEach { playlist ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onPlaylistClick(playlist) }
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = Icons.Filled.MusicNote,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(24.dp),
                )
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = playlist.title,
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = playlist.subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                AccentBadge("${playlist.songs.size}")
            }
        }
    }
}

// ---------------------------------------------------------------------
// 5. Metadata edit dialog
// ---------------------------------------------------------------------

/**
 * Edit dialog for a local song. The caller loads [initial] with
 * LocalMetadataEditor.read, and on [onSave] calls
 * LocalMetadataEditor.write, showing its result message (including
 * the honest "embedded tags unchanged" note) to the user.
 */
@Composable
fun MetadataEditDialog(
    song: Song,
    initial: LocalMetadata,
    onDismiss: () -> Unit,
    onSave: (LocalMetadata) -> Unit,
    saving: Boolean = false,
    resultMessage: String? = null,
) {
    var title by remember(song.id) { mutableStateOf(initial.title) }
    var artist by remember(song.id) { mutableStateOf(initial.artist) }
    var album by remember(song.id) { mutableStateOf(initial.album) }
    var albumArtist by remember(song.id) {
        mutableStateOf(initial.albumArtist.orEmpty())
    }
    var year by remember(song.id) {
        mutableStateOf(initial.year?.toString().orEmpty())
    }
    var track by remember(song.id) {
        mutableStateOf(initial.track?.toString().orEmpty())
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Edit song details") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Title") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = artist,
                    onValueChange = { artist = it },
                    label = { Text("Artist") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = album,
                    onValueChange = { album = it },
                    label = { Text("Album") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                // MediaStore ALBUM_ARTIST exists only on Android
                // 11+ (API 30); below that the field could not be
                // saved, so hide it instead of silently dropping it.
                if (Build.VERSION.SDK_INT >= 30) {
                    OutlinedTextField(
                        value = albumArtist,
                        onValueChange = { albumArtist = it },
                        label = { Text("Album artist") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = year,
                        onValueChange = { value ->
                            year = value.filter { it.isDigit() }.take(4)
                        },
                        label = { Text("Year") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = track,
                        onValueChange = { value ->
                            track = value.filter { it.isDigit() }.take(3)
                        },
                        label = { Text("Track") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                }
                Text(
                    text = "Saved to the device library only. The " +
                        "file's embedded tags stay unchanged, so a " +
                        "media rescan or another device may show the " +
                        "old values again. Android may also block " +
                        "editing files Shirabe did not create.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (resultMessage != null) {
                    Text(
                        text = resultMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onSave(
                        LocalMetadata(
                            title = title.trim(),
                            artist = artist.trim(),
                            album = album.trim(),
                            albumArtist = albumArtist.trim()
                                .takeIf { it.isNotEmpty() },
                            year = year.toIntOrNull(),
                            track = track.toIntOrNull(),
                        ),
                    )
                },
                enabled = !saving && title.isNotBlank(),
            ) {
                Text(if (saving) "Saving..." else "Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}

// ---------------------------------------------------------------------
// 22. Paste-a-link bar
// ---------------------------------------------------------------------

@Composable
fun PasteLinkBar(
    modifier: Modifier = Modifier,
    busy: Boolean = false,
    statusMessage: String? = null,
    onDownloadLink: (String) -> Unit,
) {
    var input by remember { mutableStateOf("") }
    val parsed = remember(input) { YouTubeLinkParser.parse(input) }
    Column(modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        OutlinedTextField(
            value = input,
            onValueChange = { input = it },
            label = { Text("Paste a YouTube Music link") },
            placeholder = { Text("Album, playlist or song link") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = when {
                    input.isBlank() -> "Album and song links download here."
                    parsed != null -> YouTubeLinkParser.describe(parsed) +
                        " recognized."
                    else -> "That link is not recognized yet."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            Button(
                onClick = { onDownloadLink(input.trim()) },
                enabled = !busy && parsed != null,
            ) {
                Text(if (busy) "Working..." else "Download")
            }
        }
        if (statusMessage != null) {
            Spacer(Modifier.height(6.dp))
            Text(
                text = statusMessage,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
            )
        }
    }
}
