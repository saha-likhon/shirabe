package com.sahalikhon.shirabe.features

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.sahalikhon.shirabe.data.Lyrics
import com.sahalikhon.shirabe.data.Song
import com.sahalikhon.shirabe.ui.theme.Accent
import com.sahalikhon.shirabe.ui.theme.BgDark
import com.sahalikhon.shirabe.ui.theme.TextDark
import com.sahalikhon.shirabe.ui.theme.TextDarkSecondary
import java.io.File
import java.io.FileOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Feature 2: lyrics share card.
 *
 * The user taps up to [MAX_SHARE_LINES] lyric lines, sees an
 * olive-lime preview, and shares a rendered PNG card (song, artist,
 * chosen lines, Shirabe mark) through the system chooser.
 *
 * Sharing route, in order:
 * 1. FileProvider over cacheDir/shared_cards, authority
 *    "<applicationId>.fileprovider". NOTE: the manifest does not
 *    declare that provider yet, so this route only starts working
 *    once the parent adds (and a res/xml/file_paths.xml with
 *    <cache-path name="shared_cards" path="shared_cards/"/>):
 *
 *    <provider
 *        android:name="androidx.core.content.FileProvider"
 *        android:authorities="${applicationId}.fileprovider"
 *        android:exported="false"
 *        android:grantUriPermissions="true">
 *        <meta-data
 *            android:name="android.support.FILE_PROVIDER_PATHS"
 *            android:resource="@xml/file_paths" />
 *    </provider>
 *
 * 2. Until then, MediaStore Pictures/Shirabe (Android 10+, no
 *    permission needed under scoped storage) — the card also lands
 *    in the user's gallery, which is a feature, not a leak: they
 *    pressed Share.
 * 3. Plain-text share, so the button never dead-ends (also the
 *    Android 8/9 path, where MediaStore insert would need a storage
 *    permission the app does not declare).
 */

const val MAX_SHARE_LINES = 8

/** Lyric lines as shareable text rows: synced lines when present,
 *  otherwise the plain text split into non-blank lines. */
fun shareableLyricLines(lyrics: Lyrics): List<String> =
    if (lyrics.lines.isNotEmpty()) {
        lyrics.lines.map { it.text.trim() }.filter { it.isNotEmpty() }
    } else {
        lyrics.plain.orEmpty().lines().map { it.trim() }
            .filter { it.isNotEmpty() }
    }

@Composable
fun LyricsShareDialog(song: Song, lyrics: Lyrics, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Share lyrics") },
        text = {
            LyricsSharePicker(
                song = song,
                lyrics = lyrics,
                onShared = onDismiss,
            )
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        },
    )
}

@Composable
fun LyricsSharePicker(
    song: Song,
    lyrics: Lyrics,
    modifier: Modifier = Modifier,
    onShared: () -> Unit = {},
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val lines = remember(song.id, lyrics) { shareableLyricLines(lyrics) }
    var selected by remember(song.id) { mutableStateOf<Set<Int>>(emptySet()) }
    var sharing by remember { mutableStateOf(false) }
    val selectedLines = lines.filterIndexed { index, _ -> index in selected }

    Column(modifier = modifier.fillMaxWidth()) {
        Text(
            "Tap up to $MAX_SHARE_LINES lines to put on the card.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(12.dp))

        // Olive-lime preview, mirroring the rendered bitmap.
        Box(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(BgDark)
                .padding(20.dp),
        ) {
            Column {
                Text(
                    "SHIRABE",
                    color = Accent,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                )
                Spacer(Modifier.height(10.dp))
                if (selectedLines.isEmpty()) {
                    Text(
                        "Your chosen lines will appear here.",
                        color = TextDarkSecondary,
                        style = MaterialTheme.typography.titleMedium,
                    )
                } else {
                    selectedLines.forEach { line ->
                        Text(
                            line,
                            color = TextDark,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(vertical = 2.dp),
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                Text(
                    song.title,
                    color = Accent,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    song.artist,
                    color = TextDarkSecondary,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
        Spacer(Modifier.height(12.dp))

        if (lines.isEmpty()) {
            Text("No lyrics to share for this song yet.")
            return@Column
        }

        LazyColumn(
            Modifier
                .fillMaxWidth()
                .heightIn(max = 280.dp),
        ) {
            itemsIndexed(lines) { index, line ->
                val isSelected = index in selected
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(
                            if (isSelected) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                Color.Transparent
                            },
                        )
                        .clickable {
                            selected = when {
                                isSelected -> selected - index
                                selected.size >= MAX_SHARE_LINES -> selected
                                else -> selected + index
                            }
                        }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (isSelected) {
                        Icon(
                            Icons.Filled.Check,
                            contentDescription = "Selected",
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    }
                    Text(
                        line,
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = if (isSelected) {
                            FontWeight.SemiBold
                        } else {
                            FontWeight.Normal
                        },
                        modifier = Modifier
                            .weight(1f)
                            .padding(start = if (isSelected) 8.dp else 0.dp),
                    )
                }
            }
        }
        Spacer(Modifier.height(12.dp))

        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "${selected.size}/$MAX_SHARE_LINES lines",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (selected.isNotEmpty()) {
                TextButton(onClick = { selected = emptySet() }) {
                    Text("Clear")
                }
            }
        }
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Button(
                enabled = selectedLines.isNotEmpty() && !sharing,
                onClick = {
                    sharing = true
                    scope.launch {
                        val bitmap = withContext(Dispatchers.Default) {
                            renderLyricsShareCard(song, selectedLines)
                        }
                        val shared = shareBitmapCard(
                            context = context,
                            bitmap = bitmap,
                            fileName = "shirabe-lyrics-${System.currentTimeMillis()}",
                            chooserTitle = "Share lyrics card",
                            textFallback = lyricsShareText(song, selectedLines),
                        )
                        sharing = false
                        if (shared) onShared()
                    }
                },
                modifier = Modifier.weight(1f),
            ) {
                Icon(Icons.Filled.Share, contentDescription = null)
                Text(if (sharing) "  Preparing…" else "  Share card")
            }
            OutlinedButton(
                enabled = selectedLines.isNotEmpty(),
                onClick = {
                    if (sharePlainText(
                            context,
                            "Share lyrics",
                            lyricsShareText(song, selectedLines),
                        )
                    ) {
                        onShared()
                    }
                },
            ) { Text("Text only") }
        }
    }
}

fun lyricsShareText(song: Song, selectedLines: List<String>): String =
    buildString {
        selectedLines.forEach { appendLine(it) }
        appendLine()
        append("— ${song.title}")
        if (song.artist.isNotBlank()) append(" · ${song.artist}")
        append("\nvia Shirabe")
    }

/**
 * Render the share card bitmap: near-black olive background, lime
 * accent bar and brand, white lyric lines, song/artist footer.
 * 1080 px wide (social-post friendly); height grows with the lines
 * between 1080 and 1600 px.
 */
fun renderLyricsShareCard(
    song: Song,
    selectedLines: List<String>,
    widthPx: Int = 1080,
): Bitmap {
    val lines = selectedLines.map { it.trim() }.filter { it.isNotEmpty() }
        .ifEmpty { listOf(song.title) }
    val padding = widthPx * 0.085f
    val contentWidth = (widthPx - padding * 2).toInt()

    val lineGap = widthPx * 0.022f
    val headerHeight = widthPx * 0.16f
    val footerHeight = widthPx * 0.20f
    // Long lines wrap: shrink the lyric font until the card fits a
    // sane height, and let the height grow to fit what remains.
    // (Previously height was capped at 1.5x width, so long lines
    // ran over the footer.)
    var lineLayouts: List<StaticLayout> = emptyList()
    var lyricsHeight = 0f
    for (scale in listOf(0.052f, 0.046f, 0.040f, 0.034f, 0.029f)) {
        val lyricPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = CARD_TEXT
            textSize = widthPx * scale
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        lineLayouts = lines.map { line ->
            StaticLayout.Builder
                .obtain(line, 0, line.length, lyricPaint, contentWidth)
                .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                .setLineSpacing(0f, 1.18f)
                .build()
        }
        lyricsHeight = lineLayouts.sumOf { it.height } +
            lineGap * (lineLayouts.size - 1).coerceAtLeast(0)
        if (headerHeight + lyricsHeight + footerHeight <=
            widthPx * 1.9f
        ) {
            break
        }
    }
    val heightPx = (headerHeight + lyricsHeight + footerHeight)
        .toInt().coerceAtLeast(widthPx)

    val bitmap = Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    drawCardBackground(canvas, widthPx, heightPx)

    val brandPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = CARD_ACCENT
        textSize = widthPx * 0.034f
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        letterSpacing = 0.28f
    }
    canvas.drawText("SHIRABE", padding, padding + brandPaint.textSize, brandPaint)

    var y = headerHeight
    lineLayouts.forEach { layout ->
        canvas.save()
        canvas.translate(padding, y)
        layout.draw(canvas)
        canvas.restore()
        y += layout.height + lineGap
    }

    val footerTop = heightPx - footerHeight + widthPx * 0.045f
    val rulePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = CARD_ACCENT
        strokeWidth = widthPx * 0.006f
    }
    canvas.drawLine(
        padding,
        footerTop,
        padding + widthPx * 0.14f,
        footerTop,
        rulePaint,
    )
    val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = CARD_TEXT
        textSize = widthPx * 0.042f
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    drawEllipsized(
        canvas,
        song.title,
        padding,
        footerTop + widthPx * 0.075f,
        contentWidth.toFloat(),
        titlePaint,
    )
    if (song.artist.isNotBlank()) {
        val artistPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = CARD_SECONDARY
            textSize = widthPx * 0.036f
        }
        drawEllipsized(
            canvas,
            song.artist,
            padding,
            footerTop + widthPx * 0.128f,
            contentWidth.toFloat(),
            artistPaint,
        )
    }
    return bitmap
}

// ---- Shared card drawing / sharing helpers (also used by Rewind) -------

internal const val CARD_BG = 0xFF10110F.toInt()
internal const val CARD_SURFACE = 0xFF20221E.toInt()
internal const val CARD_ACCENT = 0xFFD7FA77.toInt()
internal const val CARD_TEXT = 0xFFF4F5EF.toInt()
internal const val CARD_SECONDARY = 0xFFADB0A7.toInt()
internal const val CARD_ON_ACCENT = 0xFF171F0B.toInt()

internal fun drawCardBackground(canvas: Canvas, widthPx: Int, heightPx: Int) {
    canvas.drawColor(CARD_BG)
    // Soft lime glow disc, top-right, kept subtle under the text.
    val glow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = CARD_ACCENT
        alpha = 26
    }
    canvas.drawCircle(
        widthPx * 0.92f,
        heightPx * 0.04f,
        widthPx * 0.42f,
        glow,
    )
    val accentBar = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = CARD_ACCENT }
    canvas.drawRoundRect(
        RectF(0f, 0f, widthPx * 0.014f, heightPx.toFloat()),
        widthPx * 0.007f,
        widthPx * 0.007f,
        accentBar,
    )
}

internal fun drawEllipsized(
    canvas: Canvas,
    text: String,
    x: Float,
    baselineY: Float,
    maxWidth: Float,
    paint: TextPaint,
) {
    val shown = android.text.TextUtils.ellipsize(
        text,
        paint,
        maxWidth,
        android.text.TextUtils.TruncateAt.END,
    ).toString()
    canvas.drawText(shown, x, baselineY, paint)
}

/**
 * Share [bitmap] as a PNG through the system chooser. Tries
 * FileProvider first (works once the manifest declares it — see the
 * file header), then MediaStore on Android 10+, then plain text.
 * Returns true when a chooser was actually started.
 */
fun shareBitmapCard(
    context: Context,
    bitmap: Bitmap,
    fileName: String,
    chooserTitle: String,
    textFallback: String,
): Boolean {
    val uri = fileProviderUri(context, bitmap, fileName)
        ?: mediaStoreUri(context, bitmap, fileName)
    if (uri != null) {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_TEXT, textFallback)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        if (startChooser(context, intent, chooserTitle)) return true
    }
    return sharePlainText(context, chooserTitle, textFallback)
}

fun sharePlainText(context: Context, chooserTitle: String, text: String): Boolean {
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, text)
    }
    return startChooser(context, intent, chooserTitle)
}

private fun startChooser(context: Context, intent: Intent, title: String): Boolean =
    runCatching {
        val chooser = Intent.createChooser(intent, title).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(chooser)
        true
    }.getOrDefault(false)

private fun fileProviderUri(
    context: Context,
    bitmap: Bitmap,
    fileName: String,
): Uri? = runCatching {
    val dir = File(context.cacheDir, "shared_cards").apply { mkdirs() }
    // Keep only the newest few cards; the cache is not an archive.
    dir.listFiles()?.sortedByDescending { it.lastModified() }
        ?.drop(4)?.forEach { it.delete() }
    val file = File(dir, "$fileName.png")
    FileOutputStream(file).use { out ->
        bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
    }
    FileProvider.getUriForFile(
        context,
        "${context.packageName}.fileprovider",
        file,
    )
}.getOrNull()

private fun mediaStoreUri(
    context: Context,
    bitmap: Bitmap,
    fileName: String,
): Uri? {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
    return runCatching {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "$fileName.png")
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/Shirabe")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val uri = resolver.insert(
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            values,
        ) ?: return@runCatching null
        val written = resolver.openOutputStream(uri)?.use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        } ?: false
        if (!written) {
            resolver.delete(uri, null, null)
            return@runCatching null
        }
        values.clear()
        values.put(MediaStore.Images.Media.IS_PENDING, 0)
        resolver.update(uri, values, null, null)
        uri
    }.getOrNull()
}
