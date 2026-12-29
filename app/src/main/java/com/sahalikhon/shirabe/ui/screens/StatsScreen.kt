package com.sahalikhon.shirabe.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.sahalikhon.shirabe.R
import com.sahalikhon.shirabe.ui.AppViewModel

/**
 * Your Stats: listening totals computed locally from play_events.
 * Nothing here needs the network; anonymous sharing is separate and
 * controlled in Settings > Anonymous stats.
 */
@Composable
fun StatsScreen(vm: AppViewModel) {
    val stats by vm.playStats.collectAsState()

    Column(Modifier.fillMaxSize()) {
        ScreenTopBar(stringResource(R.string.your_stats), vm)
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(
                    start = 16.dp, end = 16.dp,
                    bottom = com.sahalikhon.shirabe.features
                        .LocalBottomChromeInset.current,
                ),
        ) {
        Text(
            stringResource(R.string.your_stats),
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.ExtraBold,
        )
        Text(
            stringResource(R.string.your_stats_sub),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(16.dp))

        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            StatCard(
                label = stringResource(R.string.stats_total_plays),
                value = stats.totalPlays.toString(),
                modifier = Modifier.weight(1f),
            )
            StatCard(
                label = stringResource(R.string.stats_listening_time),
                value = formatListening(stats.totalListenedSec),
                modifier = Modifier.weight(1f),
            )
        }
        Spacer(Modifier.height(12.dp))
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            StatCard(
                label = stringResource(R.string.stats_last_7_days),
                value = stringResource(
                    R.string.stats_plays_and_time,
                    stats.weekPlays,
                    formatListening(stats.weekListenedSec),
                ),
                modifier = Modifier.weight(1f),
            )
            StatCard(
                label = stringResource(R.string.stats_last_30_days),
                value = stringResource(
                    R.string.stats_plays_and_time,
                    stats.monthPlays,
                    formatListening(stats.monthListenedSec),
                ),
                modifier = Modifier.weight(1f),
            )
        }

        if (stats.totalPlays == 0) {
            Spacer(Modifier.height(24.dp))
            Text(
                stringResource(R.string.stats_empty),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        if (stats.topSongs.isNotEmpty()) {
            // Parent column already pads 16dp: no double padding.
            SectionTitle(
                stringResource(R.string.stats_top_songs),
                horizontalPadding = 0.dp,
            )
            stats.topSongs.forEachIndexed { index, song ->
                StatRow(
                    rank = index + 1,
                    title = song.title.ifBlank { "Unknown" },
                    subtitle = song.artist,
                    trailing = stringResource(
                        R.string.stats_plays_count,
                        song.plays,
                    ),
                )
            }
        }

        if (stats.topArtists.isNotEmpty()) {
            SectionTitle(
                stringResource(R.string.stats_top_artists),
                horizontalPadding = 0.dp,
            )
            stats.topArtists.forEachIndexed { index, artist ->
                StatRow(
                    rank = index + 1,
                    title = artist.artist,
                    subtitle = formatListening(artist.listenedSec),
                    trailing = stringResource(
                        R.string.stats_plays_count,
                        artist.plays,
                    ),
                )
            }
        }

        Spacer(Modifier.height(32.dp))
        }
    }
}

@Composable
private fun StatCard(label: String, value: String, modifier: Modifier = Modifier) {
    Card(
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
        ),
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(
                value,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.ExtraBold,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                label,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun StatRow(rank: Int, title: String, subtitle: String, trailing: String) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            rank.toString(),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary,
            // Fixed rank column so titles align for 1..10.
            modifier = Modifier
                .padding(top = 2.dp)
                .fillMaxWidth(0.08f),
        )
        Column(Modifier.weight(1f)) {
            Text(
                title,
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (subtitle.isNotBlank()) {
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Text(
            trailing,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** 45m / 3h 20m / 2d 4h style, no locale surprises. */
private fun formatListening(totalSec: Long): String {
    if (totalSec < 60) return "${totalSec}s"
    val minutes = totalSec / 60
    if (minutes < 60) return "${minutes}m"
    val hours = minutes / 60
    val restMin = minutes % 60
    if (hours < 24) return if (restMin == 0L) "${hours}h" else "${hours}h ${restMin}m"
    val days = hours / 24
    val restHours = hours % 24
    return if (restHours == 0L) "${days}d" else "${days}d ${restHours}h"
}
