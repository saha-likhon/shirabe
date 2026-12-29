package com.sahalikhon.shirabe.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import kotlinx.coroutines.*
import java.io.File
import javax.swing.JFileChooser

// Shirabe desktop (Windows/Linux) — separate build from the Android app.
// Phase 1: local library + playback. Online InnerTube port is phase 2
// (see DESKTOP_PLAN.md). Design tokens match the Android olive/lime theme.
private val Bg = Color(0xFF10110F)
private val Surface = Color(0xFF20221E)
private val Lime = Color(0xFFD7FA77)
private val OnAccent = Color(0xFF171F0B)
private val TextMain = Color(0xFFF4F5EF)
private val TextDim = Color(0xFFADB0A7)

data class Track(val file: File) {
    val title: String get() = file.nameWithoutExtension
}

private val audioExt = setOf("mp3", "m4a", "aac", "wav", "flac", "ogg", "opus")

fun scanFolder(root: File): List<Track> =
    root.walkTopDown()
        .filter { it.isFile && it.extension.lowercase() in audioExt }
        .map(::Track)
        .sortedBy { it.title.lowercase() }
        .toList()

fun main() = application {
    val player = remember { DesktopPlayer() }
    Window(
        onCloseRequest = { player.dispose(); exitApplication() },
        title = "Shirabe",
        state = rememberWindowState(width = 1100.dp, height = 720.dp),
    ) {
        MaterialTheme(
            colorScheme = darkColorScheme(
                primary = Lime, onPrimary = OnAccent,
                background = Bg, surface = Surface,
                onBackground = TextMain, onSurface = TextMain,
            )
        ) { App(player) }
    }
}

@Composable
private fun App(player: DesktopPlayer) {
    var tracks by remember { mutableStateOf<List<Track>>(emptyList()) }
    var folderName by remember { mutableStateOf<String?>(null) }
    var current by remember { mutableStateOf(-1) }
    var playing by remember { mutableStateOf(false) }
    var position by remember { mutableStateOf(0.0) } // seconds
    var duration by remember { mutableStateOf(0.0) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) {
        while (true) {
            position = player.positionSec()
            duration = player.durationSec()
            playing = player.isPlaying()
            if (player.consumeEnded() && current + 1 < tracks.size) {
                current += 1
                player.play(tracks[current].file)
            }
            delay(250)
        }
    }

    fun playIndex(i: Int) {
        if (i in tracks.indices) {
            current = i
            player.play(tracks[i].file)
        }
    }

    Row(Modifier.fillMaxSize().background(Bg)) {
        // Sidebar
        Column(
            Modifier.width(230.dp).fillMaxHeight().background(Surface).padding(20.dp)
        ) {
            Text("Shirabe", color = Lime, fontSize = 28.sp, fontWeight = FontWeight.Bold)
            Text("Your melody, your way.", color = TextDim, fontSize = 13.sp)
            Spacer(Modifier.height(28.dp))
            Button(
                onClick = {
                    scope.launch(Dispatchers.IO) {
                        val chooser = JFileChooser().apply {
                            fileSelectionMode = JFileChooser.DIRECTORIES_ONLY
                            dialogTitle = "Choose your music folder"
                        }
                        if (chooser.showOpenDialog(null) == JFileChooser.APPROVE_OPTION) {
                            val dir = chooser.selectedFile
                            val found = scanFolder(dir)
                            withContext(Dispatchers.Main) {
                                tracks = found
                                folderName = dir.name
                                current = -1
                            }
                        }
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = Lime, contentColor = OnAccent),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(Icons.Filled.FolderOpen, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("Open music folder")
            }
            Spacer(Modifier.height(16.dp))
            Text(
                folderName?.let { "$it · ${tracks.size} songs" }
                    ?: "No folder yet.\nOnline streaming comes in the next desktop phase.",
                color = TextDim, fontSize = 13.sp,
            )
            Spacer(Modifier.weight(1f))
            Text("Desktop 0.1.0 · GPL-3.0", color = TextDim, fontSize = 12.sp)
        }

        // Main column: list + player bar
        Column(Modifier.weight(1f).fillMaxHeight()) {
            LazyColumn(
                Modifier.weight(1f).fillMaxWidth().padding(horizontal = 20.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                itemsIndexed(tracks) { i, track ->
                    val active = i == current
                    Row(
                        Modifier.fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(if (active) Lime.copy(alpha = 0.18f) else Surface)
                            .clickable { playIndex(i) }
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            if (active && playing) Icons.Filled.GraphicEq else Icons.Filled.MusicNote,
                            contentDescription = null,
                            tint = if (active) Lime else TextDim,
                        )
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                track.title,
                                color = if (active) Lime else TextMain,
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                                maxLines = 1,
                            )
                            Text(track.file.parentFile?.name ?: "", color = TextDim, fontSize = 12.sp, maxLines = 1)
                        }
                        Text(track.file.extension.uppercase(), color = TextDim, fontSize = 11.sp)
                    }
                }
            }

            // Player bar
            Column(Modifier.fillMaxWidth().background(Surface).padding(horizontal = 20.dp, vertical = 12.dp)) {
                Text(
                    tracks.getOrNull(current)?.title ?: "Nothing playing",
                    color = TextMain, fontWeight = FontWeight.Bold, maxLines = 1,
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(fmt(position), color = TextDim, fontSize = 12.sp)
                    Slider(
                        value = if (duration > 0) (position / duration).toFloat() else 0f,
                        onValueChange = { if (duration > 0) player.seek(it * duration) },
                        modifier = Modifier.weight(1f).padding(horizontal = 12.dp),
                        colors = SliderDefaults.colors(
                            thumbColor = Lime, activeTrackColor = Lime,
                            inactiveTrackColor = TextDim.copy(alpha = 0.4f),
                        ),
                    )
                    Text(fmt(duration), color = TextDim, fontSize = 12.sp)
                }
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = { playIndex(current - 1) }) {
                        Icon(Icons.Filled.SkipPrevious, contentDescription = "Previous", tint = TextMain)
                    }
                    Button(
                        onClick = {
                            if (current < 0 && tracks.isNotEmpty()) playIndex(0)
                            else player.toggle()
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = Lime, contentColor = OnAccent),
                        shape = RoundedCornerShape(50),
                        modifier = Modifier.size(56.dp),
                        contentPadding = PaddingValues(0.dp),
                    ) {
                        Icon(
                            if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                            contentDescription = if (playing) "Pause" else "Play",
                        )
                    }
                    IconButton(onClick = { playIndex(current + 1) }) {
                        Icon(Icons.Filled.SkipNext, contentDescription = "Next", tint = TextMain)
                    }
                }
            }
        }
    }
}

private fun fmt(sec: Double): String {
    if (sec.isNaN() || sec < 0) return "0:00"
    val s = sec.toInt()
    return "%d:%02d".format(s / 60, s % 60)
}
