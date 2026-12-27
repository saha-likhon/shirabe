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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.sahalikhon.shirabe.ui.AppViewModel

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
                        Text(
                            text = line.text.ifBlank { "♪" },
                            style = if (isCurrent) MaterialTheme.typography.headlineSmall
                            else MaterialTheme.typography.titleMedium,
                            fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal,
                            color = if (isCurrent) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant,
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
