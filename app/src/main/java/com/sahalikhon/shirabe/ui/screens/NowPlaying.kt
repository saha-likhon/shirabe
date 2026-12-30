package com.sahalikhon.shirabe.ui.screens

import androidx.compose.foundation.background
import android.annotation.SuppressLint
import androidx.compose.animation.core.animateFloatAsState
import android.content.Intent
import android.net.Uri
import android.provider.Settings as AndroidSettings
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Equalizer
import androidx.compose.material.icons.filled.Lyrics
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.OndemandVideo
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.AssistChip
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.withFrameMillis
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.draw.scale
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.Player
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import com.sahalikhon.shirabe.R
import com.sahalikhon.shirabe.data.LocalAudioInfo
import com.sahalikhon.shirabe.data.PlayerDesign
import com.sahalikhon.shirabe.data.Song
import com.sahalikhon.shirabe.features.AnimatedLikeButton
import com.sahalikhon.shirabe.features.PlayingIndicator
import com.sahalikhon.shirabe.features.ShirabeExpressive
import com.sahalikhon.shirabe.features.WaveformSeekBar
import com.sahalikhon.shirabe.features.rememberWaveformPeaks
import com.sahalikhon.shirabe.ui.AppViewModel
import com.sahalikhon.shirabe.ui.Screen
import kotlinx.coroutines.delay

/**
 * Now Playing: artwork (or video), title/artist with lyrics + like,
 * seek slider, a horizontally scrollable chip row (Up Next, -10s/+10s,
 * Speed, Pitch -/value/+, Reverse), transport, and the bottom
 * visualizer when not in video mode. Video toggle, download, EQ and
 * the sleep timer stay reachable from the top bar / overflow menu.
 */
// App-internal Media3 unstable API use; opt-in declared below, lint detector does not accept it.
@SuppressLint("UnsafeOptInUsageError")
@OptIn(ExperimentalMaterial3Api::class, androidx.media3.common.util.UnstableApi::class)
@Composable
fun NowPlayingScreen(vm: AppViewModel, embedded: Boolean = false) {
    val song by vm.currentSong.collectAsState()
    val isPlaying by vm.isPlaying.collectAsState()
    val shuffle by vm.shuffle.collectAsState()
    val repeatMode by vm.repeatMode.collectAsState()
    val videoMode by vm.videoMode.collectAsState()
    val likedIds by vm.likedIds.collectAsState()
    val queue by vm.queue.collectAsState()
    val queueIndex by vm.queueIndex.collectAsState()
    val speed by vm.speed.collectAsState()
    val pitch by vm.pitch.collectAsState()
    val reverse by vm.reverse.collectAsState()
    val sleepMinutes by vm.sleepMinutes.collectAsState()
    val prefs by vm.prefs.collectAsState()
    val similarSongs by vm.similarSongs.collectAsState()
    val similarLoading by vm.similarLoading.collectAsState()

    var showQueue by remember { mutableStateOf(false) }
    var showSimilar by remember { mutableStateOf(false) }
    var showBookmarks by remember { mutableStateOf(false) }
    var showQueueHistory by remember { mutableStateOf(false) }
    val bookmarks by vm.bookmarks.collectAsState()
    val queueHistory by vm.queueHistory.collectAsState()
    val abStartMs by vm.abStartMs.collectAsState()
    val abEndMs by vm.abEndMs.collectAsState()
    val context = LocalContext.current
    var speedMenu by remember { mutableStateOf(false) }
    var overflowMenu by remember { mutableStateOf(false) }

    val current = song
    val shareCurrent: () -> Unit = {
        val target = current
        if (target != null) {
            vm.notify("Finding a share link…")
            vm.shareSongLink(target) { link ->
                if (link == null) {
                    vm.notify("No share link for device songs")
                } else {
                    runCatching {
                        context.startActivity(
                            Intent.createChooser(
                                Intent(Intent.ACTION_SEND)
                                    .setType("text/plain")
                                    .putExtra(
                                        Intent.EXTRA_TEXT,
                                        "${target.title} — " +
                                            "${target.artist}\n$link",
                                    ),
                                "Share song link",
                            ),
                        )
                    }
                }
            }
        }
    }
    // Soft wash of the artwork behind the whole player: a tiny
    // decode scaled up is blurred enough on every Android version.
    if (!embedded && current != null) {
        AsyncImage(
            model = coil.request.ImageRequest.Builder(context)
                .data(current.artworkUrl).size(24).build(),
            contentDescription = null,
            contentScale = androidx.compose.ui.layout.ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
        androidx.compose.foundation.layout.Box(
            Modifier.fillMaxSize().background(
                androidx.compose.ui.graphics.Brush.verticalGradient(
                    listOf(
                        MaterialTheme.colorScheme.background.copy(alpha = 0.62f),
                        MaterialTheme.colorScheme.background.copy(alpha = 0.94f),
                    ),
                ),
            ),
        )
    }
    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            colors = androidx.compose.material3.TopAppBarDefaults.topAppBarColors(
                containerColor = androidx.compose.ui.graphics.Color.Transparent,
            ),
            windowInsets = androidx.compose.foundation.layout.WindowInsets(0, 0, 0, 0),
            title = {
                Column(
                    Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        "PLAYING FROM",
                        style = MaterialTheme.typography.labelSmall,
                        letterSpacing = 2.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        current?.album?.takeIf { it.isNotBlank() }
                            ?: current?.artist
                            ?: stringResource(R.string.now_playing),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            },
            navigationIcon = {
                // In the tablet two-pane layout this is a side pane,
                // not a pushed screen: no back chevron.
                if (!embedded) FilledIconButton(
                    onClick = { vm.back() },
                    shape = CircleShape,
                    colors = IconButtonDefaults.filledIconButtonColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainer,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                    ),
                ) {
                    Icon(
                        Icons.Filled.KeyboardArrowDown,
                        contentDescription = "Back",
                    )
                }
            },
            actions = {
                Box {
                    FilledIconButton(
                        onClick = { overflowMenu = true },
                        shape = CircleShape,
                        colors = IconButtonDefaults.filledIconButtonColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainer,
                            contentColor = MaterialTheme.colorScheme.onSurface,
                        ),
                    ) {
                        Icon(Icons.Filled.MoreVert, contentDescription = "More")
                    }
                    DropdownMenu(
                        expanded = overflowMenu,
                        onDismissRequest = { overflowMenu = false },
                    ) {
                        // Device songs have no video stream and are
                        // already on the phone: hide both for them.
                        if (current != null && !current.isLocal) {
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        if (videoMode) "Video: On"
                                        else "Video: Off",
                                    )
                                },
                                leadingIcon = {
                                    Icon(
                                        Icons.Filled.OndemandVideo,
                                        contentDescription = null,
                                    )
                                },
                                trailingIcon = if (videoMode) {
                                    {
                                        Icon(
                                            Icons.Filled.Check,
                                            contentDescription = "On",
                                        )
                                    }
                                } else {
                                    null
                                },
                                onClick = {
                                    overflowMenu = false
                                    vm.toggleVideoMode()
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("Download") },
                                leadingIcon = {
                                    Icon(
                                        Icons.Filled.Download,
                                        contentDescription = null,
                                    )
                                },
                                onClick = {
                                    overflowMenu = false
                                    vm.download(current)
                                },
                            )
                        }
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.equalizer)) },
                            leadingIcon = {
                                Icon(Icons.Filled.Equalizer, contentDescription = null)
                            },
                            onClick = {
                                overflowMenu = false
                                vm.go(Screen.Equalizer)
                            },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.lyrics)) },
                            leadingIcon = {
                                Icon(Icons.Filled.Lyrics, contentDescription = null)
                            },
                            onClick = {
                                overflowMenu = false
                                vm.go(Screen.Lyrics)
                            },
                        )
                        DropdownMenuItem(
                            text = { Text("Share song link") },
                            leadingIcon = {
                                Icon(Icons.Filled.Share, contentDescription = null)
                            },
                            onClick = {
                                overflowMenu = false
                                shareCurrent()
                            },
                        )
                        DropdownMenuItem(
                            text = {
                                Text(
                                    "Player design: " + when (prefs.playerDesign) {
                                        PlayerDesign.CLASSIC -> "Classic"
                                        PlayerDesign.VINYL -> "Vinyl"
                                        PlayerDesign.MINIMAL -> "Minimal"
                                    } + " (tap to change)",
                                )
                            },
                            leadingIcon = {
                                Icon(Icons.Filled.Palette, contentDescription = null)
                            },
                            onClick = {
                                val nextDesign = when (prefs.playerDesign) {
                                    PlayerDesign.CLASSIC -> PlayerDesign.VINYL
                                    PlayerDesign.VINYL -> PlayerDesign.MINIMAL
                                    PlayerDesign.MINIMAL -> PlayerDesign.CLASSIC
                                }
                                vm.updateSettings { it.setPlayerDesign(nextDesign) }
                                overflowMenu = false
                            },
                        )
                        DropdownMenuItem(
                            text = {
                                Text(
                                    if (prefs.floatingMiniPlayer) {
                                        "Floating mini player: On"
                                    } else {
                                        "Floating mini player: Off"
                                    },
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    Icons.Filled.OndemandVideo,
                                    contentDescription = null,
                                )
                            },
                            trailingIcon = if (prefs.floatingMiniPlayer) {
                                {
                                    Icon(
                                        Icons.Filled.Check,
                                        contentDescription = "On",
                                    )
                                }
                            } else {
                                null
                            },
                            onClick = {
                                val turnOn = !prefs.floatingMiniPlayer
                                vm.updateSettings {
                                    it.setFloatingMiniPlayer(turnOn)
                                }
                                overflowMenu = false
                                if (turnOn &&
                                    !AndroidSettings.canDrawOverlays(context)
                                ) {
                                    vm.notify(
                                        "Allow Shirabe to display over " +
                                            "other apps for the floating player",
                                    )
                                    runCatching {
                                        context.startActivity(
                                            Intent(
                                                AndroidSettings
                                                    .ACTION_MANAGE_OVERLAY_PERMISSION,
                                                Uri.parse(
                                                    "package:${context.packageName}",
                                                ),
                                            ),
                                        )
                                    }
                                }
                            },
                        )
                        listOf(0, 5, 10, 15, 30, 45, 60).forEach { minutes ->
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        if (minutes == 0) "Sleep timer: Off"
                                        else "Sleep timer: $minutes minutes",
                                    )
                                },
                                trailingIcon = if (minutes == sleepMinutes) {
                                    {
                                        Icon(
                                            Icons.Filled.Check,
                                            contentDescription = "Selected",
                                        )
                                    }
                                } else {
                                    null
                                },
                                onClick = {
                                    vm.sleepTimer(minutes)
                                    overflowMenu = false
                                },
                            )
                        }
                    }
                }
            },
        )

        if (current == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("Nothing is playing yet.")
            }
            return@Column
        }

        if (showQueue) {
            // Visible queue list: tap to jump, arrows reorder,
            // X removes, current song highlighted + auto-scrolled.
            val queueListState = rememberLazyListState()
            LaunchedEffect(showQueue, queueIndex) {
                if (showQueue && queueIndex in queue.indices) {
                    runCatching {
                        queueListState.animateScrollToItem(queueIndex)
                    }
                }
            }
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    stringResource(R.string.queue) +
                        " (${queue.size})",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                )
                if (queueIndex >= 0 && queueIndex < queue.lastIndex) {
                    androidx.compose.material3.TextButton(
                        onClick = { vm.clearUpcomingQueue() },
                    ) { Text("Clear upcoming") }
                }
            }
            if (queue.isEmpty()) {
                Text(
                    "Queue is empty. Play a song or add songs " +
                        "with Add to queue.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
            }
            LazyColumn(Modifier.weight(1f), state = queueListState) {
                itemsIndexed(queue, key = { index, s -> "$index-${s.id}" }) { index, item ->
                    ListItem(
                        modifier = Modifier.clickable { vm.jumpToQueue(index) },
                        leadingContent = {
                            AsyncImage(
                                model = item.artworkUrl,
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(RoundedCornerShape(6.dp)),
                            )
                        },
                        headlineContent = {
                            Text(
                                item.title,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                fontWeight = if (index == queueIndex) FontWeight.Bold
                                else FontWeight.Normal,
                                color = if (index == queueIndex) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurface,
                            )
                        },
                        supportingContent = {
                            Text(
                                if (index == queueIndex) {
                                    "Now playing • ${item.artist}"
                                } else {
                                    item.artist
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                        trailingContent = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (index == queueIndex) {
                                    PlayingIndicator(isPlaying = isPlaying)
                                    Spacer(Modifier.width(4.dp))
                                }
                                IconButton(
                                    enabled = index > 0,
                                    onClick = { vm.moveQueue(index, index - 1) },
                                ) { Icon(Icons.Filled.ArrowUpward, contentDescription = "Move up") }
                                IconButton(
                                    enabled = index < queue.lastIndex,
                                    onClick = { vm.moveQueue(index, index + 1) },
                                ) { Icon(Icons.Filled.ArrowDownward, contentDescription = "Move down") }
                                IconButton(onClick = { vm.removeFromQueue(index) }) {
                                    Icon(Icons.Filled.Close, contentDescription = "Remove")
                                }
                            }
                        },
                    )
                }
            }
        } else if (showSimilar) {
            // Same slot as the queue (fixed layout): artwork returns
            // when the chip is toggled off or a song is picked.
            Text(
                stringResource(R.string.more_like_this),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
            LazyColumn(Modifier.weight(1f)) {
                if (similarLoading) {
                    item {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            CircularProgressIndicator(Modifier.size(20.dp))
                            Text(
                                stringResource(R.string.finding_similar),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                } else if (similarSongs.isEmpty()) {
                    item {
                        Text(
                            stringResource(R.string.no_similar_songs),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                        )
                    }
                }
                itemsIndexed(
                    similarSongs, key = { index, s -> "$index-${s.id}" },
                ) { _, item ->
                    ListItem(
                        modifier = Modifier.clickable {
                            showSimilar = false
                            vm.playSong(item)
                        },
                        leadingContent = {
                            AsyncImage(
                                model = item.artworkUrl,
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(RoundedCornerShape(6.dp)),
                            )
                        },
                        headlineContent = {
                            Text(
                                item.title,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                        supportingContent = {
                            Text(item.artist, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        },
                    )
                }
            }
        } else if (showBookmarks) {
            Text(
                "Bookmarks",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
            LazyColumn(Modifier.weight(1f)) {
                if (bookmarks.isEmpty()) {
                    item {
                        Text(
                            "No bookmarks yet. Tap Bookmark while a song " +
                                "plays to save that moment.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(
                                horizontal = 16.dp, vertical = 12.dp,
                            ),
                        )
                    }
                }
                items(
                    bookmarks,
                    key = { "${it.songId}-${it.positionMs}-${it.createdAtMs}" },
                ) { bookmark ->
                    ListItem(
                        modifier = Modifier.clickable {
                            showBookmarks = false
                            vm.jumpToBookmark(bookmark)
                        },
                        leadingContent = {
                            AsyncImage(
                                model = bookmark.artworkUrl,
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(RoundedCornerShape(6.dp)),
                            )
                        },
                        headlineContent = {
                            Text(
                                bookmark.title,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                        supportingContent = {
                            Text(
                                "${bookmark.artist} • at " +
                                    formatMs(bookmark.positionMs),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                        trailingContent = {
                            IconButton(
                                onClick = { vm.removeBookmark(bookmark) },
                            ) {
                                Icon(
                                    Icons.Filled.Delete,
                                    contentDescription = "Delete bookmark",
                                )
                            }
                        },
                    )
                }
            }
        } else if (showQueueHistory) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "Queue history",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                )
                if (queueHistory.isNotEmpty()) {
                    AssistChip(
                        shape = ShirabeExpressive.pillShape,
                        onClick = { vm.clearQueueHistory() },
                        label = { Text("Clear") },
                    )
                }
            }
            LazyColumn(Modifier.weight(1f)) {
                if (queueHistory.isEmpty()) {
                    item {
                        Text(
                            "Queues you play (albums, playlists, lists) " +
                                "will appear here so you can replay them.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(
                                horizontal = 16.dp, vertical = 12.dp,
                            ),
                        )
                    }
                }
                itemsIndexed(
                    queueHistory,
                    key = { index, entry -> "$index-${entry.playedAtMs}" },
                ) { _, entry ->
                    val headline = entry.headline
                    ListItem(
                        modifier = Modifier.clickable {
                            showQueueHistory = false
                            vm.replayQueue(entry)
                        },
                        leadingContent = {
                            AsyncImage(
                                model = headline?.artworkUrl,
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(RoundedCornerShape(6.dp)),
                            )
                        },
                        headlineContent = {
                            Text(
                                headline?.title ?: "Queue",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                        supportingContent = {
                            Text(
                                "${entry.songs.size} songs • " +
                                    java.text.SimpleDateFormat(
                                        "d MMM, h:mm a",
                                        java.util.Locale.ENGLISH,
                                    ).format(java.util.Date(entry.playedAtMs)),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                    )
                }
            }
        } else {
            Column(
                Modifier
                    .weight(1f)
                    .padding(horizontal = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Spacer(Modifier.height(8.dp))
                // Cover swipe: drag left for next, right for previous.
                val coverSwipe = Modifier.pointerInput(current.id) {
                    var totalDrag = 0f
                    detectHorizontalDragGestures(
                        onDragStart = { totalDrag = 0f },
                        onDragEnd = {
                            when {
                                totalDrag < -90f -> vm.next()
                                totalDrag > 90f -> vm.prev()
                            }
                        },
                        onHorizontalDrag = { change, dragAmount ->
                            totalDrag += dragAmount
                            change.consume()
                        },
                    )
                }
                Box(
                    Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center,
                ) {
                    if (videoMode) {
                        AndroidView(
                            factory = { ctx ->
                                PlayerView(ctx).apply {
                                    player = vm.controller
                                    useController = false
                                }
                            },
                            update = { view -> view.player = vm.controller },
                            modifier = Modifier
                                .fillMaxSize()
                                .clip(RoundedCornerShape(16.dp)),
                        )
                    } else {
                        when (prefs.playerDesign) {
                            PlayerDesign.CLASSIC -> AsyncImage(
                                model = current.artworkUrl,
                                contentDescription = "Album cover. " +
                                    "Swipe left or right to change song.",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .then(coverSwipe)
                                    // M3 Expressive hero silhouette.
                                    .clip(ShirabeExpressive.heroShape),
                            )
                            PlayerDesign.VINYL -> AsyncImage(
                                model = current.artworkUrl,
                                contentDescription = "Album cover. " +
                                    "Swipe left or right to change song.",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .fillMaxWidth(0.86f)
                                    .aspectRatio(1f)
                                    .then(coverSwipe)
                                    .clip(CircleShape),
                            )
                            PlayerDesign.MINIMAL -> AsyncImage(
                                model = current.artworkUrl,
                                contentDescription = "Album cover. " +
                                    "Swipe left or right to change song.",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(190.dp)
                                    .then(coverSwipe)
                                    .clip(RoundedCornerShape(12.dp)),
                            )
                        }
                    }
                }
                if (!videoMode) {
                    Text(
                        "Swipe the cover for next / previous",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                Spacer(Modifier.height(16.dp))
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(
                        Modifier.weight(1f).height(84.dp),
                        horizontalAlignment = if (
                            prefs.playerDesign == PlayerDesign.VINYL
                        ) {
                            Alignment.CenterHorizontally
                        } else {
                            Alignment.Start
                        },
                    ) {
                        Text(
                            current.title,
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = if (
                                prefs.playerDesign == PlayerDesign.VINYL
                            ) {
                                TextAlign.Center
                            } else {
                                TextAlign.Start
                            },
                        )
                        Text(
                            current.artist,
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = if (
                                prefs.playerDesign == PlayerDesign.VINYL
                            ) {
                                TextAlign.Center
                            } else {
                                TextAlign.Start
                            },
                        )
                    }
                    // Local file facts: codec, bit depth, sample rate.
                    val localUri = current.localContentUri()
                    var audioInfo by remember(current.id) {
                        mutableStateOf<LocalAudioInfo.Info?>(null)
                    }
                    LaunchedEffect(current.id, localUri) {
                        audioInfo = if (localUri != null) {
                            runCatching {
                                LocalAudioInfo.probe(context, localUri)
                            }.getOrNull()
                        } else {
                            null
                        }
                    }
                    val infoLabel = audioInfo?.label()
                        ?: current.format?.takeIf { current.isLocal }
                    if (infoLabel != null) {
                        Text(
                            infoLabel + if (prefs.losslessMode || prefs.masterBypass) {
                                " · untouched"
                            } else {
                                ""
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    val liked = current.id in likedIds
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        shape = RoundedCornerShape(14.dp),
                    ) {
                        AnimatedLikeButton(
                            liked = liked,
                            onClick = { vm.toggleLikeCurrent() },
                            burstKey = current.id,
                        )
                    }
                }
            }
        }

        Column(Modifier.padding(horizontal = 24.dp)) {
            SeekSection(vm, current)
            Spacer(Modifier.height(8.dp))

            // Chip row: Up Next / seek steps / speed / pitch / reverse.
            Row(
                Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(end = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilterChip(
                    shape = ShirabeExpressive.pillShape,
                    selected = showQueue,
                    onClick = {
                        showQueue = !showQueue
                        if (showQueue) {
                            showSimilar = false
                            showBookmarks = false
                            showQueueHistory = false
                        }
                    },
                    label = { Text(stringResource(R.string.up_next, queue.size)) },
                )
                FilterChip(
                    shape = ShirabeExpressive.pillShape,
                    selected = showSimilar,
                    onClick = {
                        if (showSimilar) {
                            showSimilar = false
                        } else {
                            showSimilar = true
                            showQueue = false
                            showBookmarks = false
                            showQueueHistory = false
                            vm.loadSimilar()
                        }
                    },
                    label = { Text(stringResource(R.string.more_like_this)) },
                )
                AssistChip(
                    shape = ShirabeExpressive.pillShape,
                    onClick = { vm.seekBy(-10_000L) },
                    label = { Text("-10s") },
                )
                AssistChip(
                    shape = ShirabeExpressive.pillShape,
                    onClick = { vm.seekBy(10_000L) },
                    label = { Text("+10s") },
                )
                Box {
                    FilterChip(
                        shape = ShirabeExpressive.pillShape,
                        selected = speed != 1f,
                        onClick = { speedMenu = true },
                        label = {
                            Text(stringResource(R.string.speed_label, formatSpeed(speed)))
                        },
                    )
                    DropdownMenu(expanded = speedMenu, onDismissRequest = { speedMenu = false }) {
                        listOf(0.25f, 0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f)
                            .forEach { option ->
                                DropdownMenuItem(
                                    text = { Text("${formatSpeed(option)}x") },
                                    onClick = {
                                        vm.setSpeed(option)
                                        speedMenu = false
                                    },
                                )
                            }
                    }
                }
                AssistChip(
                    shape = ShirabeExpressive.pillShape,
                    onClick = { vm.setPitch(pitch - 1) },
                    label = { Text("${stringResource(R.string.pitch_label)} -") },
                )
                FilterChip(
                    shape = ShirabeExpressive.pillShape,
                    selected = pitch != 0,
                    onClick = { vm.setPitch(0) },
                    label = {
                        Text(
                            "${stringResource(R.string.pitch_label)} " +
                                if (pitch > 0) "+$pitch" else "$pitch",
                        )
                    },
                )
                AssistChip(
                    shape = ShirabeExpressive.pillShape,
                    onClick = { vm.setPitch(pitch + 1) },
                    label = { Text("${stringResource(R.string.pitch_label)} +") },
                )
                FilterChip(
                    shape = ShirabeExpressive.pillShape,
                    selected = reverse,
                    onClick = { vm.setReverse(!reverse) },
                    label = { Text(stringResource(R.string.reverse)) },
                )
                FilterChip(
                    shape = ShirabeExpressive.pillShape,
                    selected = abStartMs != null,
                    onClick = { vm.cycleAbRepeat() },
                    label = {
                        Text(
                            when {
                                abStartMs == null -> "A-B repeat"
                                abEndMs == null ->
                                    "A ${formatMs(abStartMs ?: 0L)} • set B"
                                else -> "A-B ${formatMs(abStartMs ?: 0L)}–" +
                                    "${formatMs(abEndMs ?: 0L)} • tap to clear"
                            },
                        )
                    },
                )
                AssistChip(
                    shape = ShirabeExpressive.pillShape,
                    onClick = { vm.addBookmark() },
                    label = { Text("Bookmark") },
                    leadingIcon = {
                        Icon(
                            Icons.Filled.Bookmark,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                    },
                )
                FilterChip(
                    shape = ShirabeExpressive.pillShape,
                    selected = showBookmarks,
                    onClick = {
                        showBookmarks = !showBookmarks
                        if (showBookmarks) {
                            showQueue = false
                            showSimilar = false
                            showQueueHistory = false
                            vm.refreshBookmarks()
                        }
                    },
                    label = { Text("Bookmarks (${bookmarks.size})") },
                )
                FilterChip(
                    shape = ShirabeExpressive.pillShape,
                    selected = showQueueHistory,
                    onClick = {
                        showQueueHistory = !showQueueHistory
                        if (showQueueHistory) {
                            showQueue = false
                            showSimilar = false
                            showBookmarks = false
                            vm.refreshQueueHistory()
                        }
                    },
                    label = { Text("Queue history") },
                    leadingIcon = {
                        Icon(
                            Icons.Filled.History,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                    },
                )
                AssistChip(
                    shape = ShirabeExpressive.pillShape,
                    onClick = {
                        val nextDesign = when (prefs.playerDesign) {
                            PlayerDesign.CLASSIC -> PlayerDesign.VINYL
                            PlayerDesign.VINYL -> PlayerDesign.MINIMAL
                            PlayerDesign.MINIMAL -> PlayerDesign.CLASSIC
                        }
                        vm.updateSettings { it.setPlayerDesign(nextDesign) }
                    },
                    label = {
                        Text(
                            "Design: " + when (prefs.playerDesign) {
                                PlayerDesign.CLASSIC -> "Classic"
                                PlayerDesign.VINYL -> "Vinyl"
                                PlayerDesign.MINIMAL -> "Minimal"
                            },
                        )
                    },
                )
            }
            Spacer(Modifier.height(8.dp))

            // Sound modes + night volume + master, one tap each.
            Row(
                Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(end = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                listOf(
                    "SLOWED" to "Slowed + reverb",
                    "SPED" to "Sped up",
                    "EIGHT_D" to "8D",
                    "SING_ALONG" to "Sing-along",
                ).forEach { (key, label) ->
                    FilterChip(
                        shape = ShirabeExpressive.pillShape,
                        selected = prefs.soundMode == key,
                        onClick = {
                            vm.setSoundMode(
                                if (prefs.soundMode == key) "NONE" else key,
                            )
                        },
                        label = { Text(label) },
                    )
                }
                FilterChip(
                    shape = ShirabeExpressive.pillShape,
                    selected = prefs.nightEnabled,
                    onClick = {
                        vm.updateSettings {
                            it.setNightEnabled(!prefs.nightEnabled)
                        }
                    },
                    label = { Text("Night ${prefs.nightVolumePct}%") },
                )
                FilterChip(
                    shape = ShirabeExpressive.pillShape,
                    selected = prefs.masterBypass,
                    onClick = {
                        vm.updateSettings {
                            it.setMasterBypass(!prefs.masterBypass)
                        }
                    },
                    label = { Text("Master") },
                )
            }
            if (prefs.nightEnabled) {
                var nightPct by remember(prefs.nightVolumePct) {
                    mutableFloatStateOf(prefs.nightVolumePct.toFloat())
                }
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "Night volume ${nightPct.toInt()}%",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Slider(
                        value = nightPct,
                        onValueChange = { nightPct = it },
                        onValueChangeFinished = {
                            vm.updateSettings {
                                it.setNightVolumePct(nightPct.toInt())
                            }
                        },
                        valueRange = 1f..100f,
                        steps = 98,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            Spacer(Modifier.height(4.dp))

            // Transport: shuffle / previous / play / next / repeat.
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                IconButton(onClick = { vm.setShuffle(!shuffle) }) {
                    Icon(
                        Icons.Filled.Shuffle,
                        contentDescription = "Shuffle",
                        tint = if (shuffle) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                FilledIconButton(
                    onClick = { vm.prev() },
                    shape = CircleShape,
                    colors = IconButtonDefaults.filledIconButtonColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainer,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                    ),
                    modifier = Modifier.size(56.dp),
                ) {
                    Icon(
                        Icons.Filled.SkipPrevious,
                        contentDescription = "Previous",
                        modifier = Modifier.size(32.dp),
                    )
                }
                val playScale by animateFloatAsState(
                    targetValue = if (isPlaying) 1f else 0.92f,
                    animationSpec = ShirabeExpressive.springSpec(),
                    label = "playButtonScale",
                )
                FilledIconButton(
                    onClick = { vm.togglePlay() },
                    shape = CircleShape,
                    colors = IconButtonDefaults.filledIconButtonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                    ),
                    modifier = Modifier
                        .size(68.dp)
                        .scale(playScale)
                ) {
                    Icon(
                        if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                        contentDescription = if (isPlaying) "Pause" else "Play",
                        modifier = Modifier.size(40.dp),
                    )
                }
                FilledIconButton(
                    onClick = { vm.next() },
                    shape = CircleShape,
                    colors = IconButtonDefaults.filledIconButtonColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainer,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                    ),
                    modifier = Modifier.size(56.dp),
                ) {
                    Icon(
                        Icons.Filled.SkipNext,
                        contentDescription = "Next",
                        modifier = Modifier.size(32.dp),
                    )
                }
                IconButton(onClick = { vm.cycleRepeat() }) {
                    Icon(
                        if (repeatMode == Player.REPEAT_MODE_ONE) Icons.Filled.RepeatOne
                        else Icons.Filled.Repeat,
                        contentDescription = "Repeat",
                        tint = if (repeatMode != Player.REPEAT_MODE_OFF) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }
            }
            if (sleepMinutes > 0) {
                Text(
                    "Sleep timer: pauses in $sleepMinutes min",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Spacer(Modifier.height(12.dp))
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val ink = MaterialTheme.colorScheme.onSurface
                Row(
                    Modifier
                        .weight(1f)
                        .clip(CircleShape)
                        .background(ink.copy(alpha = 0.08f))
                        .padding(4.dp),
                ) {
                    val tabs = listOf<Pair<String, () -> Unit>>(
                        "Player" to {},
                        stringResource(R.string.lyrics) to { vm.go(Screen.Lyrics) },
                        "Up next" to { showQueue = true },
                    )
                    tabs.forEachIndexed { index, (label, open) ->
                        Text(
                            label,
                            style = MaterialTheme.typography.labelLarge,
                            textAlign = TextAlign.Center,
                            maxLines = 1,
                            modifier = Modifier
                                .weight(1f)
                                .clip(CircleShape)
                                .background(ink.copy(alpha = if (index == 0) 0.14f else 0f))
                                .clickable(onClick = open)
                                .padding(vertical = 10.dp),
                        )
                    }
                }
                IconButton(onClick = { shareCurrent() }) {
                    Icon(Icons.Filled.Share, contentDescription = "Share")
                }
            }
            // Raised well clear of the bottom visualizer + nav bar
            // on every phone (Saha, 2026-12-30: buttons had sunk
            // into the bars). Cover Box above is weight(1f), so
            // this reserve lifts the row without pushing content
            // off-screen.
            Spacer(Modifier.height(88.dp))
            Spacer(Modifier.navigationBarsPadding())
        }
        // No reserved visualizer strip here: the full-screen
        // overlay at the app root draws over this screen too.
    }
}

/** "1", "0.25", "1.5" — no trailing zeros for the speed chip/menu. */
private fun formatSpeed(speed: Float): String =
    if (speed % 1f == 0f) speed.toInt().toString()
    else speed.toString().trimEnd('0').trimEnd('.')

/**
 * Seek bar, isolated so position updates (500 ms poll + frame
 * interpolation) and scrub drags recompose only this section, never
 * the artwork/title/transport above it (phone-reported flicker).
 * Displayed position is interpolated between polls while playing so
 * the thumb moves smoothly; seeking happens once, on release, and
 * the target stays displayed until the player catches up so the
 * thumb does not snap back. Time labels are fixed-width tabular
 * figures: no layout shift while scrubbing.
 */
@Composable
private fun SeekSection(vm: AppViewModel, song: Song) {
    // Waveform peaks for local/downloaded songs; null (online) keeps
    // the plain slider inside WaveformSeekBar.
    val peaks = rememberWaveformPeaks(song)
    val positionMs by vm.positionMs.collectAsState()
    val durationMs by vm.durationMs.collectAsState()
    val isPlaying by vm.isPlaying.collectAsState()
    val speed by vm.speed.collectAsState()
    var scrubbing by remember { mutableStateOf(false) }
    var scrubValue by remember { mutableFloatStateOf(0f) }
    var pendingSeekMs by remember { mutableLongStateOf(-1L) }
    var displayMs by remember { mutableLongStateOf(0L) }

    val duration = durationMs.coerceAtLeast(1L)

    LaunchedEffect(pendingSeekMs) {
        if (pendingSeekMs >= 0L) {
            delay(1_500L)
            pendingSeekMs = -1L
        }
    }
    LaunchedEffect(positionMs) {
        if (pendingSeekMs >= 0L &&
            kotlin.math.abs(positionMs - pendingSeekMs) < 1_500L
        ) {
            pendingSeekMs = -1L
        }
    }
    LaunchedEffect(positionMs, isPlaying, scrubbing, pendingSeekMs, speed) {
        if (scrubbing) return@LaunchedEffect
        if (pendingSeekMs >= 0L) {
            displayMs = pendingSeekMs
            return@LaunchedEffect
        }
        displayMs = positionMs
        if (!isPlaying) return@LaunchedEffect
        val anchorPos = positionMs
        var anchorFrame = -1L
        while (true) {
            withFrameMillis { frame ->
                if (anchorFrame < 0L) anchorFrame = frame
                // Speed-aware: at 2x the thumb moves twice as fast.
                displayMs = (anchorPos +
                    ((frame - anchorFrame) * speed).toLong())
                    .coerceIn(0L, duration)
            }
        }
    }

    val shownMs = if (scrubbing) (scrubValue * duration).toLong() else displayMs
    WaveformSeekBar(
        // Unknown duration (stream not ready): seeking is meaningless.
        enabled = durationMs > 0L,
        progress = if (durationMs <= 0L) {
            0f
        } else if (scrubbing) {
            scrubValue
        } else {
            (displayMs.toFloat() / duration.toFloat()).coerceIn(0f, 1f)
        },
        peaks = peaks,
        onScrubChange = { fraction ->
            if (fraction != null) {
                scrubbing = true
                scrubValue = fraction
            } else {
                scrubbing = false
            }
        },
        onSeek = { fraction ->
            // Seek once, on release, exactly as the old slider did;
            // the target stays displayed until the player catches up.
            val target = (fraction * duration).toLong()
            pendingSeekMs = target
            displayMs = target
            vm.seekTo(target)
        },
    )
    Row(Modifier.fillMaxWidth()) {
        Text(
            formatMs(shownMs),
            style = MaterialTheme.typography.bodySmall.copy(
                fontFeatureSettings = "tnum",
            ),
            modifier = Modifier.width(56.dp),
        )
        Spacer(Modifier.weight(1f))
        Text(
            formatMs(durationMs),
            style = MaterialTheme.typography.bodySmall.copy(
                fontFeatureSettings = "tnum",
            ),
            textAlign = TextAlign.End,
            modifier = Modifier.width(56.dp),
        )
    }
}
