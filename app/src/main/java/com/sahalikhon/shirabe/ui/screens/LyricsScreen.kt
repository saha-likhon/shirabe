package com.sahalikhon.shirabe.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.sahalikhon.shirabe.ui.AppViewModel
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
    val listState = rememberLazyListState()

    LaunchedEffect(song?.id) {
        if (song != null) vm.loadLyrics()
    }

    Column(Modifier.fillMaxSize()) {
        ScreenTopBar(song?.let { "Lyrics — ${it.title}" } ?: "Lyrics", vm)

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
                        onClick = { vm.loadLyrics() },
                    ) { Text("Retry") }
                }
            }
            current.synced && current.lines.isNotEmpty() -> {
                val lines = current.lines
                val currentIndex = lines.indexOfLast { it.timeMs <= positionMs }
                LaunchedEffect(currentIndex) {
                    if (currentIndex >= 0) {
                        val target = (currentIndex - 2).coerceAtLeast(0)
                        runCatching { listState.animateScrollToItem(target) }
                    }
                }
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 24.dp),
                ) {
                    item { Spacer(Modifier.height(24.dp)) }
                    itemsIndexed(lines) { index, line ->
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
                            val fraction = ((positionMs - line.timeMs).toFloat() / spanMs)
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
                        Text(
                            text = text,
                            style = if (isCurrent) MaterialTheme.typography.headlineSmall
                            else MaterialTheme.typography.titleMedium,
                            fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal,
                            color = if (isCurrent) primary
                            else dim.copy(alpha = alpha),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { vm.seekTo(line.timeMs) }
                                .padding(vertical = 10.dp),
                        )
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
                    Text(
                        current.plain ?: current.lines.joinToString("\n") { it.text },
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Spacer(Modifier.height(48.dp))
                }
            }
        }
    }
}
