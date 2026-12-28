package com.sahalikhon.shirabe.features

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.text.TextPaint
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.sqlite.db.SimpleSQLiteQuery
import com.sahalikhon.shirabe.data.db.PlayEventEntity
import com.sahalikhon.shirabe.data.db.ShirabeDb
import com.sahalikhon.shirabe.ui.theme.Accent
import com.sahalikhon.shirabe.ui.theme.BgDark
import com.sahalikhon.shirabe.ui.theme.TextDark
import com.sahalikhon.shirabe.ui.theme.TextDarkSecondary
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Feature 13: Rewind recap.
 *
 * Monthly / yearly top songs, top artists and total listening time,
 * aggregated from the local `play_events` table (Db.kt) — nothing
 * leaves the device except the card the user explicitly shares.
 *
 * The DAO only exposes all-time top lists and since-timestamp totals,
 * and Db.kt is outside this feature's edit scope, so [RewindRepo]
 * reads the period's rows with one bound raw query through Room's
 * open helper and aggregates in [RewindCalculator] (pure, so it can
 * also be fed events from anywhere else). If a ranged DAO query is
 * added later, only [RewindRepo] changes.
 *
 * Seeded rows (pre-stats history summarised into one row per song,
 * stamped with lastPlayedAt) are excluded by default: their
 * timestamp is not when those plays happened, so counting them
 * would dump a whole history into one month. Pass
 * includeSeeded = true to count them anyway.
 */

enum class RewindPeriod(val label: String) {
    MONTH("This month"),
    YEAR("This year"),
}

data class RewindTopSong(
    val songId: String,
    val title: String,
    val artist: String,
    val plays: Int,
    val listenedSec: Long,
)

data class RewindTopArtist(
    val artist: String,
    val plays: Int,
    val listenedSec: Long,
)

data class RewindRecap(
    val period: RewindPeriod,
    /** "December 2026" or "2026". */
    val periodLabel: String,
    val fromMs: Long,
    val untilMs: Long,
    val totalPlays: Int,
    val totalListenedSec: Long,
    val uniqueSongs: Int,
    val uniqueArtists: Int,
    val topSongs: List<RewindTopSong>,
    val topArtists: List<RewindTopArtist>,
    /** Day with the most listening, e.g. "Sat, 20 Dec", if any. */
    val busiestDayLabel: String?,
    val busiestDayListenedSec: Long,
) {
    val isEmpty: Boolean get() = totalPlays == 0
}

object RewindCalculator {

    /** [fromMs, untilMs) bounds of the calendar period containing
     *  [nowMs], in the device time zone. */
    fun periodBounds(
        period: RewindPeriod,
        nowMs: Long = System.currentTimeMillis(),
    ): Pair<Long, Long> {
        val cal = Calendar.getInstance().apply { timeInMillis = nowMs }
        cal.set(Calendar.HOUR_OF_DAY, 0)
        cal.set(Calendar.MINUTE, 0)
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)
        when (period) {
            RewindPeriod.MONTH -> cal.set(Calendar.DAY_OF_MONTH, 1)
            RewindPeriod.YEAR -> cal.set(Calendar.DAY_OF_YEAR, 1)
        }
        val from = cal.timeInMillis
        when (period) {
            RewindPeriod.MONTH -> cal.add(Calendar.MONTH, 1)
            RewindPeriod.YEAR -> cal.add(Calendar.YEAR, 1)
        }
        return from to cal.timeInMillis
    }

    fun periodLabel(period: RewindPeriod, nowMs: Long): String {
        val pattern = when (period) {
            RewindPeriod.MONTH -> "MMMM yyyy"
            RewindPeriod.YEAR -> "yyyy"
        }
        return SimpleDateFormat(pattern, Locale.ENGLISH)
            .format(java.util.Date(nowMs))
    }

    fun fromEvents(
        events: List<PlayEventEntity>,
        period: RewindPeriod,
        nowMs: Long = System.currentTimeMillis(),
        includeSeeded: Boolean = false,
        topLimit: Int = 5,
    ): RewindRecap {
        val (fromMs, untilMs) = periodBounds(period, nowMs)
        val inPeriod = events.filter { event ->
            event.startedAt in (fromMs until untilMs) &&
                (includeSeeded || !event.seeded)
        }
        val topSongs = inPeriod
            .groupBy { it.songId }
            .map { (songId, rows) ->
                // Title/artist from the most recent row: metadata can
                // be cleaned up between plays of the same song.
                val latest = rows.maxByOrNull { it.startedAt } ?: rows.first()
                RewindTopSong(
                    songId = songId,
                    title = latest.title,
                    artist = latest.artist,
                    plays = rows.sumOf { it.plays },
                    listenedSec = rows.sumOf { it.listenedSec.toLong() },
                )
            }
            .sortedWith(
                compareByDescending<RewindTopSong> { it.plays }
                    .thenByDescending { it.listenedSec },
            )
            .take(topLimit)
        val topArtists = inPeriod
            .filter { it.artist.isNotBlank() }
            .groupBy { it.artist }
            .map { (artist, rows) ->
                RewindTopArtist(
                    artist = artist,
                    plays = rows.sumOf { it.plays },
                    listenedSec = rows.sumOf { it.listenedSec.toLong() },
                )
            }
            .sortedWith(
                compareByDescending<RewindTopArtist> { it.plays }
                    .thenByDescending { it.listenedSec },
            )
            .take(topLimit)
        val dayFormat = SimpleDateFormat("yyyy-MM-dd", Locale.ENGLISH)
        val busiest = inPeriod
            .groupBy { dayFormat.format(java.util.Date(it.startedAt)) }
            .mapValues { (_, rows) -> rows.sumOf { it.listenedSec.toLong() } }
            .maxByOrNull { it.value }
        return RewindRecap(
            period = period,
            periodLabel = periodLabel(period, nowMs),
            fromMs = fromMs,
            untilMs = untilMs,
            totalPlays = inPeriod.sumOf { it.plays },
            totalListenedSec = inPeriod.sumOf { it.listenedSec.toLong() },
            uniqueSongs = inPeriod.map { it.songId }.distinct().size,
            uniqueArtists = inPeriod.map { it.artist }
                .filter { it.isNotBlank() }.distinct().size,
            topSongs = topSongs,
            topArtists = topArtists,
            busiestDayLabel = busiest?.let { (day, _) ->
                val parsed = dayFormat.parse(day)
                if (parsed == null) {
                    day
                } else {
                    SimpleDateFormat("EEE, d MMM", Locale.ENGLISH).format(parsed)
                }
            },
            busiestDayListenedSec = busiest?.value ?: 0L,
        )
    }
}

/** Loads period rows from play_events and aggregates them. */
class RewindRepo(context: Context) {
    private val appContext = context.applicationContext

    suspend fun recap(
        period: RewindPeriod,
        nowMs: Long = System.currentTimeMillis(),
        includeSeeded: Boolean = false,
        topLimit: Int = 5,
    ): RewindRecap = withContext(Dispatchers.IO) {
        val (fromMs, untilMs) = RewindCalculator.periodBounds(period, nowMs)
        val events = runCatching { loadEvents(fromMs, untilMs) }
            .getOrDefault(emptyList())
        RewindCalculator.fromEvents(events, period, nowMs, includeSeeded, topLimit)
    }

    private fun loadEvents(fromMs: Long, untilMs: Long): List<PlayEventEntity> {
        val db = ShirabeDb.get(appContext).openHelper.readableDatabase
        val query = SimpleSQLiteQuery(
            "SELECT songId, title, artist, startedAt, listenedSec, " +
                "plays, seeded FROM play_events " +
                "WHERE startedAt >= ? AND startedAt < ? " +
                "ORDER BY startedAt ASC",
            arrayOf<Any>(fromMs, untilMs),
        )
        val events = mutableListOf<PlayEventEntity>()
        db.query(query).use { cursor ->
            val songIdCol = cursor.getColumnIndexOrThrow("songId")
            val titleCol = cursor.getColumnIndexOrThrow("title")
            val artistCol = cursor.getColumnIndexOrThrow("artist")
            val startedCol = cursor.getColumnIndexOrThrow("startedAt")
            val listenedCol = cursor.getColumnIndexOrThrow("listenedSec")
            val playsCol = cursor.getColumnIndexOrThrow("plays")
            val seededCol = cursor.getColumnIndexOrThrow("seeded")
            while (cursor.moveToNext()) {
                events += PlayEventEntity(
                    songId = cursor.getString(songIdCol).orEmpty(),
                    title = cursor.getString(titleCol).orEmpty(),
                    artist = cursor.getString(artistCol).orEmpty(),
                    startedAt = cursor.getLong(startedCol),
                    listenedSec = cursor.getInt(listenedCol),
                    plays = cursor.getInt(playsCol),
                    seeded = cursor.getInt(seededCol) != 0,
                )
            }
        }
        return events
    }
}

/** "3 h 25 min", "42 min", "38 sec" — recap-friendly durations. */
fun formatListeningTime(totalSec: Long): String {
    if (totalSec < 60) return "$totalSec sec"
    val minutes = totalSec / 60
    if (minutes < 60) return "$minutes min"
    val hours = minutes / 60
    val restMinutes = minutes % 60
    return if (restMinutes == 0L) "$hours h" else "$hours h $restMinutes min"
}

/**
 * Self-contained Rewind section: period toggle, recap, share button.
 * Drop it into Stats/Library; it loads its own data.
 */
@Composable
fun RewindRecapSection(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val repo = remember(context) { RewindRepo(context) }
    var period by remember { mutableStateOf(RewindPeriod.MONTH) }
    var recap by remember { mutableStateOf<RewindRecap?>(null) }
    var loading by remember { mutableStateOf(true) }

    LaunchedEffect(period) {
        loading = true
        recap = runCatching { repo.recap(period) }.getOrNull()
        loading = false
    }

    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "Rewind",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                RewindPeriod.entries.forEach { candidate ->
                    FilterChip(
                        selected = period == candidate,
                        onClick = { period = candidate },
                        label = { Text(candidate.label) },
                    )
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        when {
            loading && recap == null -> Box(
                Modifier
                    .fillMaxWidth()
                    .padding(vertical = 24.dp),
                contentAlignment = Alignment.Center,
            ) { CircularProgressIndicator() }
            recap == null -> Text(
                "Rewind is unavailable right now.",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            else -> RewindRecapCard(recap = recap!!)
        }
    }
}

/** Olive-lime recap card with its share button. Stateless: the
 *  caller owns loading, so this also works with a recap built from
 *  [RewindCalculator] directly. */
@Composable
fun RewindRecapCard(recap: RewindRecap, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var sharing by remember { mutableStateOf(false) }

    Column(modifier = modifier.fillMaxWidth()) {
        Box(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(20.dp))
                .background(BgDark)
                .padding(20.dp),
        ) {
            Column {
                Text(
                    "SHIRABE REWIND",
                    color = Accent,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    recap.periodLabel,
                    color = TextDark,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                )
                Spacer(Modifier.height(14.dp))
                if (recap.isEmpty) {
                    Text(
                        "No plays recorded in this period yet. " +
                            "Play some music and your Rewind will grow here.",
                        color = TextDarkSecondary,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                } else {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        RewindStat(
                            formatListeningTime(recap.totalListenedSec),
                            "listened",
                        )
                        RewindStat("${recap.totalPlays}", "plays")
                        RewindStat("${recap.uniqueSongs}", "songs")
                        RewindStat("${recap.uniqueArtists}", "artists")
                    }
                    if (recap.topSongs.isNotEmpty()) {
                        Spacer(Modifier.height(16.dp))
                        Text(
                            "TOP SONGS",
                            color = Accent,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                        )
                        recap.topSongs.forEachIndexed { index, song ->
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 3.dp),
                            ) {
                                Text(
                                    "${index + 1}. ",
                                    color = Accent,
                                    fontWeight = FontWeight.Bold,
                                )
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        song.title,
                                        color = TextDark,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                    )
                                    if (song.artist.isNotBlank()) {
                                        Text(
                                            song.artist,
                                            color = TextDarkSecondary,
                                            style = MaterialTheme.typography.bodySmall,
                                            maxLines = 1,
                                        )
                                    }
                                }
                                Text(
                                    "${song.plays} plays",
                                    color = TextDarkSecondary,
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                        }
                    }
                    if (recap.topArtists.isNotEmpty()) {
                        Spacer(Modifier.height(14.dp))
                        Text(
                            "TOP ARTISTS",
                            color = Accent,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                        )
                        recap.topArtists.forEachIndexed { index, artist ->
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 3.dp),
                            ) {
                                Text(
                                    "${index + 1}. ",
                                    color = Accent,
                                    fontWeight = FontWeight.Bold,
                                )
                                Text(
                                    artist.artist,
                                    color = TextDark,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    modifier = Modifier.weight(1f),
                                )
                                Text(
                                    "${artist.plays} plays",
                                    color = TextDarkSecondary,
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                        }
                    }
                    recap.busiestDayLabel?.let { day ->
                        Spacer(Modifier.height(14.dp))
                        Text(
                            "Busiest day: $day · " +
                                formatListeningTime(recap.busiestDayListenedSec),
                            color = TextDarkSecondary,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
        }
        if (!recap.isEmpty) {
            Spacer(Modifier.height(12.dp))
            Button(
                enabled = !sharing,
                onClick = {
                    sharing = true
                    scope.launch {
                        val bitmap = withContext(Dispatchers.Default) {
                            renderRewindCard(recap)
                        }
                        shareBitmapCard(
                            context = context,
                            bitmap = bitmap,
                            fileName = "shirabe-rewind-" +
                                recap.periodLabel.replace(' ', '-').lowercase(),
                            chooserTitle = "Share Rewind",
                            textFallback = rewindShareText(recap),
                        )
                        sharing = false
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(Icons.Filled.Share, contentDescription = null)
                Text(if (sharing) "  Preparing…" else "  Share Rewind card")
            }
        }
    }
}

@Composable
private fun RewindStat(value: String, label: String) {
    Column {
        Text(
            value,
            color = Accent,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
        )
        Text(
            label,
            color = TextDarkSecondary,
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

fun rewindShareText(recap: RewindRecap): String = buildString {
    appendLine("My Shirabe Rewind · ${recap.periodLabel}")
    appendLine(
        "${formatListeningTime(recap.totalListenedSec)} listened · " +
            "${recap.totalPlays} plays · ${recap.uniqueSongs} songs",
    )
    recap.topSongs.firstOrNull()?.let {
        appendLine("Top song: ${it.title} — ${it.artist}")
    }
    recap.topArtists.firstOrNull()?.let {
        appendLine("Top artist: ${it.artist}")
    }
    append("via Shirabe")
}

/** 1080x1350 olive-lime Rewind card bitmap for sharing. */
fun renderRewindCard(recap: RewindRecap, widthPx: Int = 1080): Bitmap {
    val heightPx = (widthPx * 1.25f).toInt()
    val padding = widthPx * 0.085f
    val contentWidth = widthPx - padding * 2
    val bitmap = Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    drawCardBackground(canvas, widthPx, heightPx)

    fun paint(color: Int, sizeRatio: Float, bold: Boolean = false) =
        TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            textSize = widthPx * sizeRatio
            if (bold) typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }

    var y = padding + widthPx * 0.04f
    val brand = paint(CARD_ACCENT, 0.034f, bold = true).apply {
        letterSpacing = 0.28f
    }
    canvas.drawText("SHIRABE REWIND", padding, y, brand)
    y += widthPx * 0.085f
    drawEllipsized(
        canvas, recap.periodLabel, padding, y, contentWidth,
        paint(CARD_TEXT, 0.062f, bold = true),
    )
    y += widthPx * 0.075f
    drawEllipsized(
        canvas,
        "${formatListeningTime(recap.totalListenedSec)} listened · " +
            "${recap.totalPlays} plays",
        padding, y, contentWidth,
        paint(CARD_ACCENT, 0.04f, bold = true),
    )
    y += widthPx * 0.055f
    drawEllipsized(
        canvas,
        "${recap.uniqueSongs} songs · ${recap.uniqueArtists} artists",
        padding, y, contentWidth,
        paint(CARD_SECONDARY, 0.036f),
    )

    fun section(title: String, rows: List<Pair<String, String>>) {
        if (rows.isEmpty()) return
        y += widthPx * 0.085f
        val heading = paint(CARD_ACCENT, 0.032f, bold = true).apply {
            letterSpacing = 0.22f
        }
        canvas.drawText(title, padding, y, heading)
        rows.take(5).forEachIndexed { index, (name, detail) ->
            y += widthPx * 0.062f
            val rankPaint = paint(CARD_ACCENT, 0.04f, bold = true)
            canvas.drawText("${index + 1}.", padding, y, rankPaint)
            val nameX = padding + widthPx * 0.07f
            val detailPaint = paint(CARD_SECONDARY, 0.034f)
            val detailWidth = detailPaint.measureText(detail)
            drawEllipsized(
                canvas, name, nameX, y,
                contentWidth - widthPx * 0.07f - detailWidth - widthPx * 0.03f,
                paint(CARD_TEXT, 0.042f, bold = true),
            )
            canvas.drawText(
                detail,
                widthPx - padding - detailWidth,
                y,
                detailPaint,
            )
        }
    }

    section(
        "TOP SONGS",
        recap.topSongs.map { song ->
            val name = if (song.artist.isBlank()) {
                song.title
            } else {
                "${song.title} — ${song.artist}"
            }
            name to "${song.plays} plays"
        },
    )
    section(
        "TOP ARTISTS",
        recap.topArtists.map { it.artist to "${it.plays} plays" },
    )

    recap.busiestDayLabel?.let { day ->
        y += widthPx * 0.09f
        if (y < heightPx - padding) {
            drawEllipsized(
                canvas,
                "Busiest day: $day · " +
                    formatListeningTime(recap.busiestDayListenedSec),
                padding, y, contentWidth,
                paint(CARD_SECONDARY, 0.036f),
            )
        }
    }
    return bitmap
}
