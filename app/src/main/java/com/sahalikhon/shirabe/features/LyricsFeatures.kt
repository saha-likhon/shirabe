package com.sahalikhon.shirabe.features

import android.annotation.SuppressLint

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.LinearGradient
import android.graphics.Path
import android.graphics.Shader
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import androidx.annotation.RequiresApi
import android.provider.MediaStore
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import androidx.core.content.res.ResourcesCompat
import coil.compose.AsyncImage
import com.sahalikhon.shirabe.R
import com.sahalikhon.shirabe.data.Lyrics
import com.sahalikhon.shirabe.data.Song
import com.sahalikhon.shirabe.ui.theme.Accent
import com.sahalikhon.shirabe.ui.theme.BgDark
import com.sahalikhon.shirabe.ui.theme.TextDark
import com.sahalikhon.shirabe.ui.theme.BebasNeue
import com.sahalikhon.shirabe.ui.theme.HindSiliguri
import com.sahalikhon.shirabe.ui.theme.TextDarkSecondary
import com.sahalikhon.shirabe.ui.theme.hasBengali
import java.io.File
import java.io.FileOutputStream
import java.net.URL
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

enum class ShareCardStyle(val label: String, val wallpaper: String? = null) {
    Artwork("Artwork"), Olive("Olive"), Lime("Lime"),
    Midnight("Midnight", "wallpapers/midnight_olive.png"),
    Aurora("Aurora", "wallpapers/aurora_lime.png"),
    Sunset("Sunset", "wallpapers/sunset_glow.png"),
    Ocean("Ocean", "wallpapers/ocean_deep.png"),
    Violet("Violet", "wallpapers/violet_dusk.png"),
    Golden("Golden", "wallpapers/golden_hour.png"),
    CobaltSheet("Cobalt Sheet"),
    VermilionSerif("Vermilion Serif"),
    MarigoldTicket("Marigold Ticket"),
}

/** Claude designs 2/3/4 picked by Saha (Lime Liner dropped):
 *  Cobalt Sheet white + cobalt footer, Vermilion Serif red +
 *  italic serif cream, Marigold Ticket yellow + black strip.
 *  Bengali lines stay Hind Siliguri in every style. */
private data class CardPalette(
    val bg: Int, val text: Int, val dim: Int, val brand: Int,
    val rule: Int, val footerBand: Int? = null,
    val footerText: Int = text, val footerDim: Int = dim,
)

private fun cardPalette(style: ShareCardStyle): CardPalette = when (style) {
    ShareCardStyle.CobaltSheet -> CardPalette(
        bg = 0xFFEEF1F6.toInt(), text = 0xFF141A2E.toInt(),
        dim = 0xFF5B6B82.toInt(), brand = 0xFF2447D6.toInt(),
        rule = 0xFFFFFFFF.toInt(), footerBand = 0xFF2447D6.toInt(),
        footerText = 0xFFFFFFFF.toInt(), footerDim = 0xFFC7D8F5.toInt(),
    )
    ShareCardStyle.VermilionSerif -> CardPalette(
        bg = 0xFFBE3A22.toInt(), text = 0xFFFFFBF5.toInt(),
        dim = 0xFFFFD9C4.toInt(), brand = 0xFFFFF3E0.toInt(),
        rule = 0xFFFFF3E0.toInt(),
    )
    ShareCardStyle.MarigoldTicket -> CardPalette(
        bg = 0xFFFFC02E.toInt(), text = 0xFF17130A.toInt(),
        dim = 0xFF5C4A12.toInt(), brand = 0xFF17130A.toInt(),
        rule = 0xFFFFC02E.toInt(), footerBand = 0xFF17130A.toInt(),
        footerText = 0xFFFFFFFF.toInt(), footerDim = 0xFFE8E2D4.toInt(),
    )
    ShareCardStyle.Lime -> CardPalette(
        bg = CARD_ACCENT, text = CARD_ON_ACCENT,
        dim = 0xFF3E4A24.toInt(), brand = CARD_ON_ACCENT,
        rule = CARD_ON_ACCENT,
    )
    else -> CardPalette(
        bg = CARD_BG, text = CARD_TEXT, dim = CARD_SECONDARY,
        brand = CARD_ACCENT, rule = CARD_ACCENT,
    )
}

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
    var cardStyle by remember { mutableStateOf(ShareCardStyle.Artwork) }
    val selectedLines = lines.filterIndexed { index, _ -> index in selected }

    // Bounded height + scrollable body + sticky button row: the
    // preview/list used to push Share/Text buttons off the bottom
    // of the dialog where they could not be seen or tapped.
    Column(modifier = modifier.fillMaxWidth().heightIn(max = 640.dp)) {
      Column(
        Modifier
            .weight(1f, fill = false)
            .verticalScroll(rememberScrollState()),
      ) {
        Text(
            "Tap up to $MAX_SHARE_LINES lines to put on the card.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(12.dp))

        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ShareCardStyle.entries.forEach { style ->
                FilterChip(
                    selected = cardStyle == style,
                    onClick = { cardStyle = style },
                    label = { Text(style.label) },
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        // Premium preview, mirroring the rendered bitmap.
        val palette = cardPalette(cardStyle)
        val previewText = Color(palette.text)
        val previewDim = Color(palette.dim)
        // Wallpaper preview parity: the same bundled wallpaper the
        // renderer draws, with the same dark overlay.
        val wallpaperBitmap = remember(cardStyle) {
            cardStyle.wallpaper?.let { path ->
                runCatching {
                    context.assets.open(path).use {
                        BitmapFactory.decodeStream(it)
                    }
                }.getOrNull()
            }
        }
        Box(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(20.dp))
                .background(Color(palette.bg)),
        ) {
            if (wallpaperBitmap != null) {
                androidx.compose.foundation.Image(
                    bitmap = wallpaperBitmap.asImageBitmap(),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.matchParentSize(),
                )
                Box(
                    Modifier.matchParentSize()
                        .background(Color.Black.copy(alpha = 0.4f)),
                )
            }
            if (cardStyle == ShareCardStyle.Artwork && !song.artworkUrl.isNullOrBlank()) {
                AsyncImage(
                    model = song.artworkUrl,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    alpha = 0.38f,
                    modifier = Modifier.matchParentSize(),
                )
                Box(Modifier.matchParentSize().background(Color.Black.copy(alpha = 0.45f)))
            }
            Column(Modifier.padding(22.dp)) {
                // Vermilion render centres brand + lyrics; mirror
                // that in the preview so it matches the shared card.
                val vermilion = cardStyle == ShareCardStyle.VermilionSerif
                Text(
                    "SHIRABE  •  LYRICS",
                    color = Color(palette.brand),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    textAlign = if (vermilion) TextAlign.Center else null,
                    modifier = if (vermilion) {
                        Modifier.fillMaxWidth()
                    } else {
                        Modifier
                    },
                )
                Spacer(Modifier.height(10.dp))
                if (selectedLines.isEmpty()) {
                    Text(
                        "Your chosen lines will appear here.",
                        color = previewDim,
                        style = MaterialTheme.typography.titleMedium,
                    )
                } else {
                    selectedLines.forEach { line ->
                        Text(
                            line,
                            color = previewText,
                            fontFamily = when {
                                line.hasBengali() -> HindSiliguri
                                cardStyle == ShareCardStyle.VermilionSerif ->
                                    FontFamily.Serif
                                cardStyle == ShareCardStyle.CobaltSheet ||
                                    cardStyle == ShareCardStyle.MarigoldTicket ->
                                    FontFamily.SansSerif
                                else -> BebasNeue
                            },
                            fontStyle = if (!line.hasBengali() &&
                                cardStyle == ShareCardStyle.VermilionSerif
                            ) FontStyle.Italic else FontStyle.Normal,
                            fontSize = if (line.hasBengali()) 24.sp else 30.sp,
                            lineHeight = if (line.hasBengali()) 32.sp else 32.sp,
                            fontWeight = FontWeight.Bold,
                            textAlign = if (vermilion) {
                                TextAlign.Center
                            } else {
                                null
                            },
                            modifier = Modifier
                                .padding(vertical = 2.dp)
                                .then(
                                    if (vermilion) {
                                        Modifier.fillMaxWidth()
                                    } else {
                                        Modifier
                                    },
                                ),
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                if (cardStyle == ShareCardStyle.VermilionSerif) {
                    // Mirror the rendered card: round thumbnail
                    // centred ABOVE the title, never under it.
                    Column(
                        Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        if (!song.artworkUrl.isNullOrBlank()) {
                            AsyncImage(
                                model = song.artworkUrl,
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(56.dp)
                                    .clip(CircleShape),
                            )
                            Spacer(Modifier.height(8.dp))
                        }
                        Text(
                            song.title,
                            color = Color(palette.footerText),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = androidx.compose.ui.text.style
                                .TextOverflow.Ellipsis,
                        )
                        Text(
                            song.artist,
                            color = Color(palette.footerDim),
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 1,
                            overflow = androidx.compose.ui.text.style
                                .TextOverflow.Ellipsis,
                        )
                    }
                } else Row(
                    Modifier.fillMaxWidth()
                        .then(
                            if (palette.footerBand != null) {
                                Modifier.clip(RoundedCornerShape(12.dp))
                                    .background(Color(palette.footerBand))
                                    .padding(12.dp)
                            } else Modifier
                        ),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            song.title,
                            color = if (palette.footerBand != null) {
                                Color(palette.footerText)
                            } else Color(palette.brand),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = androidx.compose.ui.text.style
                                .TextOverflow.Ellipsis,
                        )
                        Text(
                            song.artist,
                            color = if (palette.footerBand != null) {
                                Color(palette.footerDim)
                            } else previewDim,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 1,
                            overflow = androidx.compose.ui.text.style
                                .TextOverflow.Ellipsis,
                        )
                    }
                    if (!song.artworkUrl.isNullOrBlank()) {
                        AsyncImage(
                            model = song.artworkUrl,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(48.dp)
                                .clip(RoundedCornerShape(10.dp)),
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(12.dp))

        if (lines.isEmpty()) {
            Text("No lyrics to share for this song yet.")
            return@LyricsSharePicker
        }

        LazyColumn(
            Modifier
                .fillMaxWidth()
                .height(190.dp),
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
      }
        Spacer(Modifier.height(12.dp))
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Button(
                enabled = selectedLines.isNotEmpty() && !sharing,
                // Explicit colours in every theme pack/design:
                // onPrimary text on primary, and a readable
                // disabled state instead of M3's 38%-alpha text.
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                    disabledContainerColor =
                        MaterialTheme.colorScheme.surfaceVariant,
                    disabledContentColor =
                        MaterialTheme.colorScheme.onSurfaceVariant,
                ),
                onClick = {
                    sharing = true
                    scope.launch {
                        // Wallpaper and artwork are separate: the
                        // wallpaper is the background, the artwork
                        // is the footer thumbnail. Passing one as
                        // the other put the wallpaper in the thumb.
                        val wallpaper = withContext(Dispatchers.IO) {
                            cardStyle.wallpaper?.let { path ->
                                runCatching {
                                    context.assets.open(path).use {
                                        BitmapFactory.decodeStream(it)
                                    }
                                }.getOrNull()
                            }
                        }
                        val artwork = withContext(Dispatchers.IO) {
                            loadArtworkBitmap(song.artworkUrl)
                        }
                        val bitmap = withContext(Dispatchers.Default) {
                            renderLyricsShareCard(
                                context, song, selectedLines, cardStyle,
                                artwork, wallpaper = wallpaper,
                            )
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
                colors = ButtonDefaults.outlinedButtonColors(
                    contentColor = MaterialTheme.colorScheme.primary,
                    disabledContentColor =
                        MaterialTheme.colorScheme.onSurfaceVariant,
                ),
                border = BorderStroke(
                    1.dp,
                    if (selectedLines.isNotEmpty()) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.outline
                    },
                ),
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
/**
 * Mixed Bengali+Latin line: base paint is Hind Siliguri (covers
 * both scripts); Latin/digit runs get Bebas Neue spans so the
 * English words keep the card's display look. API 28+ only
 * (TypefaceSpan(Typeface)); older versions render the whole line
 * in Hind, which is correct, just less Bebas.
 */
@RequiresApi(Build.VERSION_CODES.P)
private fun mixedScriptText(line: String, latinTypeface: Typeface): CharSequence {
    val spannable = android.text.SpannableString(line)
    var runStart = -1
    fun flush(end: Int) {
        if (runStart >= 0 && end > runStart) {
            spannable.setSpan(
                android.text.style.TypefaceSpan(latinTypeface),
                runStart, end,
                android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE,
            )
        }
        runStart = -1
    }
    line.forEachIndexed { index, ch ->
        val latin = ch in 'A'..'Z' || ch in 'a'..'z' ||
            ch in '0'..'9' || ch == '\'' || ch == '&'
        if (latin) {
            if (runStart < 0) runStart = index
        } else if (ch != ' ') {
            flush(index)
        }
    }
    flush(line.length)
    return spannable
}

fun loadArtworkBitmap(url: String?): Bitmap? {
    if (url.isNullOrBlank()) return null
    return runCatching {
        URL(url).openStream().use { BitmapFactory.decodeStream(it) }
    }.getOrNull()
}

fun renderLyricsShareCard(
    context: Context,
    song: Song,
    selectedLines: List<String>,
    style: ShareCardStyle = ShareCardStyle.Artwork,
    artwork: Bitmap? = null,
    widthPx: Int = 1080,
    wallpaper: Bitmap? = null,
): Bitmap {
    val lines = selectedLines.map { it.trim() }.filter { it.isNotEmpty() }
        .ifEmpty { listOf(song.title) }
    val padding = widthPx * 0.085f
    val contentWidth = (widthPx - padding * 2).toInt()

    val lineGap = widthPx * 0.022f
    val headerHeight = widthPx * 0.16f
    // Vermilion stacks its round thumbnail above the title, so
    // its footer is taller; the other styles sit text beside
    // the thumbnail and keep the compact footer.
    val footerHeight = if (style == ShareCardStyle.VermilionSerif &&
        artwork != null
    ) {
        widthPx * 0.36f
    } else {
        widthPx * 0.20f
    }
    // Long lines wrap: shrink the lyric font until the card fits a
    // sane height, and let the height grow to fit what remains.
    // (Previously height was capped at 1.5x width, so long lines
    // ran over the footer.)
    var lineLayouts: List<StaticLayout> = emptyList()
    var lyricsHeight = 0f
    val hindTypeface = ResourcesCompat.getFont(
        context, R.font.hind_siliguri_bold,
    ) ?: Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    val bebasTypeface = ResourcesCompat.getFont(context, R.font.bebas_neue)
        ?: Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    val palette = cardPalette(style)
    val serifTypeface = Typeface.create(
        Typeface.SERIF, Typeface.BOLD_ITALIC,
    )
    val jakartaTypeface = ResourcesCompat.getFont(
        context, R.font.jakarta_extrabold,
    ) ?: bebasTypeface
    for (scale in listOf(0.068f, 0.060f, 0.052f, 0.046f, 0.040f, 0.034f)) {
        // Per line, not per card: Bengali lines in Hind Siliguri,
        // English lines in Bebas Neue, mixed lines get both via
        // typeface spans (Bebas has no Bengali glyphs).
        lineLayouts = lines.map { line ->
            val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = palette.text
                textSize = widthPx * scale
                typeface = when {
                    line.hasBengali() -> hindTypeface
                    style == ShareCardStyle.VermilionSerif -> serifTypeface
                    style == ShareCardStyle.CobaltSheet ||
                        style == ShareCardStyle.MarigoldTicket -> jakartaTypeface
                    else -> bebasTypeface
                }
            }
            val text: CharSequence = if (line.hasBengali() &&
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.P
            ) {
                mixedScriptText(line, when (style) { ShareCardStyle.VermilionSerif -> serifTypeface; ShareCardStyle.CobaltSheet, ShareCardStyle.MarigoldTicket -> jakartaTypeface; else -> bebasTypeface })
            } else {
                line
            }
            StaticLayout.Builder
                .obtain(text, 0, text.length, paint, contentWidth)
                .setAlignment(if (style == ShareCardStyle.VermilionSerif) Layout.Alignment.ALIGN_CENTER else Layout.Alignment.ALIGN_NORMAL)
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
    drawShareCardBackground(canvas, widthPx, heightPx, style, artwork, wallpaper)

    val brandPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = palette.brand
        textSize = widthPx * 0.034f
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        letterSpacing = 0.28f
    }
    if (style == ShareCardStyle.MarigoldTicket) {
        // Top-left on the yellow panel: the bottom-left corner
        // is the thumbnail, and the brand used to sit on it.
        canvas.drawText("SHIRABE  •  LYRICS", padding, padding + brandPaint.textSize, brandPaint)
    } else if (style == ShareCardStyle.VermilionSerif) {
        brandPaint.typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
        val brand = "SHIRABE  •  LYRICS"
        canvas.drawText(brand, (widthPx - brandPaint.measureText(brand)) / 2f, padding + brandPaint.textSize, brandPaint)
    } else {
        canvas.drawText("SHIRABE  •  LYRICS", padding, padding + brandPaint.textSize, brandPaint)
    }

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
        color = palette.rule
        strokeWidth = widthPx * 0.006f
    }
    if (style == ShareCardStyle.VermilionSerif && artwork != null) {
        // Centred rule in the clear gap between the round
        // thumbnail (ends height-0.175W) and the title.
        val ruleY = heightPx - widthPx * 0.15f
        canvas.drawLine(
            (widthPx - widthPx * 0.14f) / 2f, ruleY,
            (widthPx + widthPx * 0.14f) / 2f, ruleY,
            rulePaint,
        )
    } else {
        canvas.drawLine(
            padding,
            footerTop,
            padding + widthPx * 0.14f,
            footerTop,
            rulePaint,
        )
    }
    // Album-art thumbnail, bottom-right, rounded. Footer text
    // gets only the width left of it, so a long title ellipsizes
    // instead of running underneath the thumbnail.
    val thumbSize = if (artwork != null) widthPx * 0.16f else 0f
    val footerTextWidth = if (style == ShareCardStyle.VermilionSerif) {
        // Stacked layout: title gets the full width below the
        // thumbnail instead of the width left beside it.
        contentWidth.toFloat()
    } else {
        contentWidth.toFloat() -
            if (thumbSize > 0f) thumbSize + widthPx * 0.04f else 0f
    }
    if (artwork != null) {
        val thumb = thumbSize
        val left = when (style) {
            ShareCardStyle.MarigoldTicket -> padding
            ShareCardStyle.VermilionSerif -> (widthPx - thumb) / 2f
            else -> widthPx - padding - thumb
        }
        val top = if (style == ShareCardStyle.VermilionSerif) {
            heightPx - footerHeight + widthPx * 0.025f
        } else {
            heightPx - footerHeight + widthPx * 0.02f
        }
        canvas.save()
        val clip = Path().apply {
            if (style == ShareCardStyle.VermilionSerif) addCircle(left + thumb / 2f, top + thumb / 2f, thumb / 2f, Path.Direction.CW) else addRoundRect(RectF(left, top, left + thumb, top + thumb), widthPx * 0.03f, widthPx * 0.03f, Path.Direction.CW)
        }
        canvas.clipPath(clip)
        canvas.drawBitmap(artwork, null, RectF(left, top, left + thumb, top + thumb), Paint(Paint.FILTER_BITMAP_FLAG))
        canvas.restore()
    }
    val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = palette.footerText
        textSize = widthPx * 0.042f
        typeface = if (song.title.hasBengali()) {
            ResourcesCompat.getFont(context, R.font.hind_siliguri_bold)
                ?: Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        } else {
            ResourcesCompat.getFont(context, R.font.jakarta_extrabold)
                ?: Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
    }
    val footerTextX = if (style == ShareCardStyle.MarigoldTicket && thumbSize > 0f) {
        padding + thumbSize + widthPx * 0.04f
    } else padding
    if (style == ShareCardStyle.VermilionSerif) {
        titlePaint.textAlign = Paint.Align.CENTER
    }
    drawEllipsized(
        canvas,
        song.title,
        if (style == ShareCardStyle.VermilionSerif) widthPx / 2f else footerTextX,
        if (style == ShareCardStyle.VermilionSerif && artwork != null) {
            // Below the round thumbnail (bottom height-0.175W)
            // with a clear gap; previously this baseline sat
            // inside the thumbnail and the title overlapped it.
            heightPx - widthPx * 0.095f
        } else {
            footerTop + widthPx * 0.075f
        },
        footerTextWidth,
        titlePaint,
    )
    if (song.artist.isNotBlank()) {
        val artistPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = palette.footerDim
            typeface = if (song.artist.hasBengali()) {
                ResourcesCompat.getFont(context, R.font.hind_siliguri_semibold)
                    ?: Typeface.DEFAULT
            } else {
                ResourcesCompat.getFont(context, R.font.jakarta_bold)
                    ?: Typeface.DEFAULT
            }
            textSize = widthPx * 0.036f
        }
        if (style == ShareCardStyle.VermilionSerif) {
            artistPaint.textAlign = Paint.Align.CENTER
        }
        drawEllipsized(
            canvas,
            song.artist,
            if (style == ShareCardStyle.VermilionSerif) widthPx / 2f else footerTextX,
            if (style == ShareCardStyle.VermilionSerif && artwork != null) {
                heightPx - widthPx * 0.045f
            } else {
                footerTop + widthPx * 0.128f
            },
            footerTextWidth,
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

internal fun drawShareCardBackground(
    canvas: Canvas, widthPx: Int, heightPx: Int,
    style: ShareCardStyle, artwork: Bitmap?,
    wallpaper: Bitmap? = null,
) {
    if (style.wallpaper != null) {
        // Bundled wallpaper backgrounds (assets/wallpapers), passed
        // separately from the footer artwork thumbnail.
        val bg = wallpaper
        if (bg != null) {
            val scale = maxOf(widthPx.toFloat() / bg.width, heightPx.toFloat() / bg.height)
            val w = bg.width * scale; val h = bg.height * scale
            canvas.drawBitmap(bg, null, RectF((widthPx - w) / 2f, (heightPx - h) / 2f, (widthPx + w) / 2f, (heightPx + h) / 2f), Paint(Paint.FILTER_BITMAP_FLAG))
            canvas.drawRect(0f, 0f, widthPx.toFloat(), heightPx.toFloat(), Paint().apply { color = 0x66000000 })
            return
        }
    }
    val palette = cardPalette(style)
    if (style == ShareCardStyle.CobaltSheet ||
        style == ShareCardStyle.VermilionSerif ||
        style == ShareCardStyle.MarigoldTicket
    ) {
        if (style == ShareCardStyle.MarigoldTicket) {
            canvas.drawColor(0xFF17130A.toInt())
            canvas.drawRoundRect(
                RectF(0f, 0f, widthPx.toFloat(), heightPx - widthPx * 0.20f),
                widthPx * 0.045f, widthPx * 0.045f,
                Paint(Paint.ANTI_ALIAS_FLAG).apply { color = palette.bg },
            )
            canvas.drawRect(0f, 0f, widthPx.toFloat(), widthPx * 0.045f, Paint().apply { color = palette.bg })
        } else {
            canvas.drawColor(palette.bg)
        }
        if (style == ShareCardStyle.VermilionSerif) {
            val glow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = 0xFFFFF3E0.toInt(); alpha = 30
            }
            canvas.drawCircle(widthPx * 0.92f, heightPx * 0.04f, widthPx * 0.42f, glow)
        }
        palette.footerBand?.let { band ->
            val bandTop = heightPx - widthPx * 0.20f
            canvas.drawRect(
                0f, bandTop, widthPx.toFloat(), heightPx.toFloat(),
                Paint().apply { color = band },
            )
        }
        return
    }
    if (style == ShareCardStyle.Lime) {
        canvas.drawColor(CARD_ACCENT)
        val glow = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt(); alpha = 36 }
        canvas.drawCircle(widthPx * 0.92f, heightPx * 0.04f, widthPx * 0.42f, glow)
        return
    }
    if (style == ShareCardStyle.Artwork && artwork != null) {
        canvas.drawColor(CARD_BG)
        // Blurred artwork: downscale hard, draw back up with filtering.
        val tiny = Bitmap.createScaledBitmap(artwork, 24, 24, true)
        val scale = maxOf(widthPx.toFloat() / tiny.width, heightPx.toFloat() / tiny.height)
        val w = tiny.width * scale; val h = tiny.height * scale
        canvas.drawBitmap(
            tiny, null,
            RectF((widthPx - w) / 2f, (heightPx - h) / 2f, (widthPx + w) / 2f, (heightPx + h) / 2f),
            Paint(Paint.FILTER_BITMAP_FLAG),
        )
        val shade = Paint().apply {
            shader = LinearGradient(
                0f, 0f, 0f, heightPx.toFloat(),
                0xB310110F.toInt(), 0xE610110F.toInt(), Shader.TileMode.CLAMP,
            )
        }
        canvas.drawRect(0f, 0f, widthPx.toFloat(), heightPx.toFloat(), shade)
        val bar = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = CARD_ACCENT }
        canvas.drawRoundRect(RectF(0f, 0f, widthPx * 0.014f, heightPx.toFloat()), widthPx * 0.007f, widthPx * 0.007f, bar)
        return
    }
    drawCardBackground(canvas, widthPx, heightPx)
}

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

@SuppressLint("MissingPermission") // own MediaStore insert (API 29+ needs no permission)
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
