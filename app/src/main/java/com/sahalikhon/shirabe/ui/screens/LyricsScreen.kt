package com.sahalikhon.shirabe.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.sahalikhon.shirabe.features.activeLyricIndex
import com.sahalikhon.shirabe.features.LyricsShareDialog
import com.sahalikhon.shirabe.features.LyricsTranslation
import com.sahalikhon.shirabe.features.LyricsTranslationControls
import com.sahalikhon.shirabe.features.LyricsTranslator
import com.sahalikhon.shirabe.ui.AppViewModel
import com.sahalikhon.shirabe.ui.theme.HindSiliguri
import com.sahalikhon.shirabe.ui.theme.hasBengali
import kotlin.math.abs

/**
 * Lyrics for the current song: synced lines auto-scroll and highlight with
 * playback position, tapping a line seeks; plain text is the fallback.
 */
@Composable
fun LyricsScreen(vm: AppViewModel) {
    val song by vm.currentSong.collectAsState()
    val lyrics by vm.lyrics.collectAsState()
    val loading by vm.lyricsLoading.collectAsState()
    val positionMs by vm.positionMs.collectAsState()
    val isPlaying by vm.isPlaying.collectAsState()
    val speed by vm.speed.collectAsState()
    val listState = rememberLazyListState()
    // Interpolated position between the 500 ms polls (speed-aware),
    // so the karaoke highlight moves smoothly instead of stepping.
    var displayMs by remember { mutableLongStateOf(0L) }
    LaunchedEffect(positionMs, isPlaying, speed) {
        displayMs = positionMs
        if (!isPlaying) return@LaunchedEffect
        val anchorPos = positionMs
        var anchorFrame = -1L
        while (true) {
            withFrameMillis { frame ->
                if (anchorFrame < 0L) anchorFrame = frame
                displayMs = anchorPos +
                    ((frame - anchorFrame) * speed).toLong()
            }
        }
    }
    // Manual scroll pauses auto-scroll for a few seconds.
    var autoScrollPausedUntil by remember { mutableLongStateOf(0L) }
    var autoScrolling by remember { mutableStateOf(false) }
    LaunchedEffect(listState) {
        snapshotFlow { listState.isScrollInProgress }.collect { scrolling ->
            if (scrolling && !autoScrolling) {
                autoScrollPausedUntil =
                    System.currentTimeMillis() + 5_000L
            }
        }
    }

    LaunchedEffect(song?.id) {
        if (song != null) vm.loadLyrics()
    }

    // Share card + translation/romanization (features 2 and 14).
    // Translation is fetched per lyric line so it stays aligned
    // with the synced karaoke timings; the karaoke text itself is
    // untouched, translated lines render underneath it.
    val context = LocalContext.current
    val translator = remember(context) { LyricsTranslator(context) }
    var showShare by remember { mutableStateOf(false) }
    var showTranslation by remember { mutableStateOf(false) }
    var showRomanization by remember { mutableStateOf(false) }
    var targetLang by remember { mutableStateOf("en") }
    var translation by remember { mutableStateOf<LyricsTranslation?>(null) }
    var translationSongId by remember { mutableStateOf<String?>(null) }
    var translationLoading by remember { mutableStateOf(false) }
    // Never show the previous song's translation under a new song.
    LaunchedEffect(song?.id) {
        translation = null
        translationSongId = null
        translationLoading = false
    }
    LaunchedEffect(
        showTranslation,
        showRomanization,
        targetLang,
        song?.id,
        lyrics,
    ) {
        if (!showTranslation && !showRomanization) {
            translation = null
            translationSongId = null
            return@LaunchedEffect
        }
        val effectSongId = song?.id
        // Clear stale lines before fetching for this song/language.
        translation = null
        translationSongId = null
        val currentLyrics = lyrics ?: return@LaunchedEffect
        val sourceLines = if (currentLyrics.lines.isNotEmpty()) {
            currentLyrics.lines.map { it.text }
        } else {
            currentLyrics.plain.orEmpty().lines()
        }
        if (sourceLines.all { it.isBlank() }) return@LaunchedEffect
        translationLoading = true
        try {
            val result = translator.translate(sourceLines, targetLang)
            translation = result
            translationSongId = effectSongId
        } catch (error: kotlinx.coroutines.CancellationException) {
            throw error
        } catch (_: Exception) {
            translation = null
            translationSongId = effectSongId
        } finally {
            // Only the current song's effect clears its own spinner;
            // a cancelled stale effect must not hide the new one.
            if (translationSongId == effectSongId) {
                translationLoading = false
            }
        }
    }

    Column(Modifier.fillMaxSize()) {
        ScreenTopBar(song?.let { "Lyrics — ${it.title}" } ?: "Lyrics", vm)
        val headerSong = song
        val headerLyrics = lyrics
        if (headerSong != null && headerLyrics != null &&
            (headerLyrics.lines.isNotEmpty() ||
                !headerLyrics.plain.isNullOrBlank())
        ) {
            Column(Modifier.padding(horizontal = 16.dp)) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                ) {
                    OutlinedButton(
                        onClick = { vm.loadLyrics(forceRefresh = true) },
                    ) {
                        Icon(
                            Icons.Filled.Refresh,
                            contentDescription = null,
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("Refresh")
                    }
                    Spacer(Modifier.width(8.dp))
                    OutlinedButton(onClick = { showShare = true }) {
                        Icon(
                            Icons.Filled.Share,
                            contentDescription = null,
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("Share lyrics")
                    }
                }
                LyricsTranslationControls(
                    showTranslation = showTranslation,
                    showRomanization = showRomanization,
                    targetLang = targetLang,
                    loading = translationLoading,
                    onShowTranslationChange = { showTranslation = it },
                    onShowRomanizationChange = { showRomanization = it },
                    onTargetLangChange = { targetLang = it },
                )
                if ((showTranslation || showRomanization) &&
                    !translationLoading && translation != null &&
                    translationSongId == song?.id &&
                    translation?.hasAnyTranslation != true &&
                    translation?.hasAnyRomanization != true
                ) {
                    Text(
                        "Translation is unavailable for these lyrics " +
                            "right now.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }
            }
        }

        val current = lyrics
        when {
            song == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("Play a song first.")
            }
            loading && current == null -> Box(
                Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) { CircularProgressIndicator() }
            current == null || (current.lines.isEmpty() && current.plain.isNullOrBlank()) -> Box(
                Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally) {
                    Text("No lyrics found for this song.")
                    Spacer(Modifier.height(12.dp))
                    androidx.compose.material3.OutlinedButton(
                        onClick = { vm.loadLyrics(forceRefresh = true) },
                    ) { Text("Retry") }
                }
            }
            current.synced && current.lines.isNotEmpty() -> {
                val lines = current.lines
                val lineStarts = remember(lines) { LongArray(lines.size) { lines[it].timeMs } }
    val currentIndex by remember(lines) { derivedStateOf { activeLyricIndex(lineStarts, displayMs) } }
                LaunchedEffect(currentIndex) {
                    if (currentIndex >= 0 &&
                        System.currentTimeMillis() >= autoScrollPausedUntil
                    ) {
                        val target = (currentIndex - 2).coerceAtLeast(0)
                        autoScrolling = true
                        try {
                            listState.animateScrollToItem(target)
                        } catch (_: Exception) {
                            // Interrupted by the user; pause takes over.
                        } finally {
                            autoScrolling = false
                        }
                    }
                }
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 24.dp),
                    contentPadding = androidx.compose.foundation.layout
                        .PaddingValues(
                            bottom = com.sahalikhon.shirabe.features
                                .LocalBottomChromeInset.current,
                        ),
                ) {
                    item { Spacer(Modifier.height(24.dp)) }
                    itemsIndexed(
                        lines,
                        key = { index, line -> "$index-${line.timeMs}" },
                    ) { index, line ->
                        val isCurrent = index == currentIndex
                        // Neighbours fade with distance from the sung line.
                        val distance = if (currentIndex < 0) 3
                        else abs(index - currentIndex)
                        val alpha = when (distance) {
                            0 -> 1f
                            1 -> 0.75f
                            2 -> 0.55f
                            else -> 0.4f
                        }
                        val primary = MaterialTheme.colorScheme.primary
                        val dim = MaterialTheme.colorScheme.onSurfaceVariant
                        val displayText = line.text.ifBlank { "♪" }
                        // Karaoke: words of the current line light up in
                        // step with how far playback is through the line
                        // (position polls every 500 ms, so this advances
                        // in small steps rather than smoothly).
                        val text = if (isCurrent) {
                            val nextTimeMs = lines.getOrNull(index + 1)?.timeMs
                                ?: (line.timeMs + 4_000L)
                            val spanMs = (nextTimeMs - line.timeMs).coerceAtLeast(1L)
                            val fraction = ((displayMs - line.timeMs).toFloat() / spanMs)
                                .coerceIn(0f, 1f)
                            val words = displayText.split(' ')
                            buildAnnotatedString {
                                words.forEachIndexed { wordIndex, word ->
                                    val sung = wordIndex < fraction * words.size
                                    withStyle(
                                        SpanStyle(color = if (sung) primary else dim),
                                    ) { append(word) }
                                    if (wordIndex < words.lastIndex) append(' ')
                                }
                            }
                        } else {
                            AnnotatedString(displayText)
                        }
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .clickable { vm.seekTo(line.timeMs) }
                                .padding(vertical = 10.dp),
                        ) {
                            Text(
                                text = text,
                                // Fixed size/line-height for every line:
                                // the current line must not grow and shove
                                // its neighbours around.
                                style = MaterialTheme.typography.titleLarge.copy(
                                    lineHeight = MaterialTheme.typography
                                        .titleLarge.fontSize * 1.35f,
                                    fontFamily = if (displayText.hasBengali()) {
                                        HindSiliguri
                                    } else {
                                        MaterialTheme.typography.titleLarge.fontFamily
                                    },
                                ),
                                fontWeight = if (isCurrent) {
                                    FontWeight.Bold
                                } else {
                                    FontWeight.Normal
                                },
                                color = if (isCurrent) primary
                                else dim.copy(alpha = alpha),
                            )
                            val translatedLine =
                                translation?.takeIf { translationSongId == song?.id }?.lines?.getOrNull(index)
                            if (showRomanization) {
                                translatedLine?.romanized
                                    ?.takeIf { it.isNotBlank() }
                                    ?.let { romanized ->
                                        Text(
                                            romanized,
                                            style = MaterialTheme.typography
                                                .bodyMedium,
                                            color = dim.copy(alpha = alpha),
                                        )
                                    }
                            }
                            if (showTranslation) {
                                translatedLine?.translated
                                    ?.takeIf {
                                        it.isNotBlank() &&
                                            !it.equals(
                                                line.text.trim(),
                                                ignoreCase = true,
                                            )
                                    }
                                    ?.let { translated ->
                                        Text(
                                            translated,
                                            style = MaterialTheme.typography
                                                .bodyMedium.copy(
                                                    fontFamily = if (translated.hasBengali()) {
                                                        HindSiliguri
                                                    } else {
                                                        MaterialTheme.typography.bodyMedium.fontFamily
                                                    },
                                                ),
                                            color = dim.copy(
                                                alpha = alpha * 0.85f,
                                            ),
                                        )
                                    }
                            }
                        }
                    }
                    item { Spacer(Modifier.height(48.dp)) }
                }
            }
            else -> {
                Column(
                    Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(24.dp),
                ) {
                    val plainLines = (current.plain
                        ?: current.lines.joinToString("\n") { it.text })
                        .lines()
                    if ((showTranslation || showRomanization) &&
                        translation != null &&
                        translationSongId == song?.id
                    ) {
                        plainLines.forEachIndexed { index, plainLine ->
                            if (plainLine.isBlank()) {
                                Spacer(Modifier.height(12.dp))
                            } else {
                                Text(
                                    plainLine,
                                    style = MaterialTheme.typography
                                        .titleMedium.copy(
                                            fontFamily = if (plainLine.hasBengali()) {
                                                HindSiliguri
                                            } else {
                                                MaterialTheme.typography.titleMedium.fontFamily
                                            },
                                        ),
                                )
                                val translatedLine =
                                    translation?.takeIf { translationSongId == song?.id }?.lines?.getOrNull(index)
                                if (showRomanization) {
                                    translatedLine?.romanized
                                        ?.takeIf { it.isNotBlank() }
                                        ?.let { romanized ->
                                            Text(
                                                romanized,
                                                style = MaterialTheme
                                                    .typography.bodyMedium,
                                                color = MaterialTheme
                                                    .colorScheme
                                                    .onSurfaceVariant,
                                            )
                                        }
                                }
                                if (showTranslation) {
                                    translatedLine?.translated
                                        ?.takeIf {
                                            it.isNotBlank() &&
                                                !it.equals(
                                                    plainLine.trim(),
                                                    ignoreCase = true,
                                                )
                                        }
                                        ?.let { translated ->
                                            Text(
                                                translated,
                                                style = MaterialTheme
                                                    .typography.bodyMedium,
                                                color = MaterialTheme
                                                    .colorScheme
                                                    .onSurfaceVariant,
                                            )
                                        }
                                }
                                Spacer(Modifier.height(8.dp))
                            }
                        }
                    } else {
                        Text(
                            plainLines.joinToString("\n"),
                            style = MaterialTheme.typography.titleMedium,
                        )
                    }
                    Spacer(Modifier.height(48.dp))
                }
            }
        }
    }
    if (showShare) {
        val shareSong = song
        val shareLyrics = lyrics
        if (shareSong != null && shareLyrics != null) {
            LyricsShareDialog(
                song = shareSong,
                lyrics = shareLyrics,
                onDismiss = { showShare = false },
            )
        }
    }
}
