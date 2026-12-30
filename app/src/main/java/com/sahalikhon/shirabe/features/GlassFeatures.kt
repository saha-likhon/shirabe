package com.sahalikhon.shirabe.features

import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.foundation.background
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.util.LruCache
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.ImageLoader
import coil.compose.AsyncImage
import coil.request.ImageRequest
import coil.request.SuccessResult
import com.sahalikhon.shirabe.data.Song
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeStyle
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeEffect
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Frosted-glass (Haze), cover-colour theming, the animated like
 * button and the Home now-playing card.
 *
 * Haze is pinned to the 1.7.x line on purpose: Haze 2.x is built
 * with Kotlin 2.4 / Compose 1.12+, newer than this project's
 * Kotlin 2.3.20, so its metadata would not compile here. 1.7.3
 * gives the same real backdrop blur (hazeSource + hazeEffect)
 * with a tinted fallback where blur is unavailable.
 */

/** Backdrop source shared by the mini-player and navigation bar. */
val LocalHazeState = compositionLocalOf<HazeState?> { null }

/**
 * Height of the floating bottom chrome (mini-player + nav) that
 * overlays screen content. Scrollable screens add this as bottom
 * content padding so their last items stay reachable above the
 * glass instead of hiding behind it.
 */
val LocalBottomChromeInset = compositionLocalOf { 0.dp }

/**
 * Real frosted-glass backdrop blur for a surface that overlays
 * content registered with `hazeSource`. When disabled (or no
 * source is provided) the surface keeps its plain tinted
 * background, and Haze itself falls back to [tint] at high alpha
 * on devices where blur cannot run.
 */
fun Modifier.frostedGlass(
    state: HazeState?,
    enabled: Boolean,
    tint: Color,
): Modifier {
    if (!enabled || state == null) return this
    return this.hazeEffect(
        state = state,
        style = HazeStyle(
            backgroundColor = tint,
            tints = listOf(HazeTint(tint.copy(alpha = 0.55f))),
            blurRadius = 24.dp,
            noiseFactor = 0.06f,
            fallbackTint = HazeTint(tint.copy(alpha = 0.92f)),
        ),
    )
}

// ------------------------------------------------------------------
// Cover-colour extraction (manual, no Palette dependency)
// ------------------------------------------------------------------

private object CoverColorCache {
    private val cache = LruCache<String, Int>(48)

    @Synchronized
    fun get(url: String): Int? = cache.get(url)

    @Synchronized
    fun put(url: String, argb: Int) {
        cache.put(url, argb)
    }
}

/**
 * Dominant saturated colour of [artworkUrl], or null when disabled,
 * missing, or the artwork cannot be loaded. Loads a tiny copy
 * through Coil (shared cache with the UI images), then buckets
 * pixels by hue weighted by saturation so a colourful cover tints
 * the app with its main colour, not its average grey.
 */
@Composable
fun rememberCoverColor(artworkUrl: String?, enabled: Boolean): Color? {
    val context = LocalContext.current
    var color by remember { mutableStateOf<Color?>(null) }
    LaunchedEffect(artworkUrl, enabled) {
        if (!enabled || artworkUrl.isNullOrBlank()) {
            color = null
            return@LaunchedEffect
        }
        CoverColorCache.get(artworkUrl)?.let {
            color = Color(it)
            return@LaunchedEffect
        }
        val extracted = withContext(Dispatchers.IO) {
            runCatching {
                val request = ImageRequest.Builder(context)
                    .data(artworkUrl)
                    .size(96)
                    .allowHardware(false)
                    .build()
                val result = ImageLoader(context).execute(request)
                val bitmap = ((result as? SuccessResult)?.drawable
                    as? BitmapDrawable)?.bitmap ?: return@runCatching null
                dominantColor(bitmap)
            }.getOrNull()
        }
        if (extracted != null) {
            CoverColorCache.put(artworkUrl, extracted)
            color = Color(extracted)
        }
        // On failure keep the previous colour: a flaky artwork load
        // must not flash the whole theme back and forth.
    }
    return if (enabled) color else null
}

private fun dominantColor(source: Bitmap): Int? {
    val bitmap = Bitmap.createScaledBitmap(source, 48, 48, true)
    val pixels = IntArray(48 * 48)
    bitmap.getPixels(pixels, 0, 48, 0, 0, 48, 48)
    if (bitmap !== source) bitmap.recycle()

    val buckets = 24
    val weight = DoubleArray(buckets)
    val red = DoubleArray(buckets)
    val green = DoubleArray(buckets)
    val blue = DoubleArray(buckets)
    var greyR = 0.0
    var greyG = 0.0
    var greyB = 0.0
    var greyCount = 0
    val hsv = FloatArray(3)
    for (pixel in pixels) {
        if (android.graphics.Color.alpha(pixel) < 128) continue
        val r = android.graphics.Color.red(pixel)
        val g = android.graphics.Color.green(pixel)
        val b = android.graphics.Color.blue(pixel)
        android.graphics.Color.RGBToHSV(r, g, b, hsv)
        val saturation = hsv[1]
        val value = hsv[2]
        if (saturation < 0.18f || value < 0.08f || value > 0.97f) {
            greyR += r
            greyG += g
            greyB += b
            greyCount++
            continue
        }
        val bucket = ((hsv[0] / 360f) * buckets).toInt()
            .coerceIn(0, buckets - 1)
        val w = saturation.toDouble() * (0.35 + value)
        weight[bucket] += w
        red[bucket] += r * w
        green[bucket] += g * w
        blue[bucket] += b * w
    }
    var best = -1
    var bestWeight = 0.0
    for (i in 0 until buckets) {
        if (weight[i] > bestWeight) {
            bestWeight = weight[i]
            best = i
        }
    }
    if (best >= 0 && bestWeight > 0.0) {
        return android.graphics.Color.rgb(
            (red[best] / bestWeight).toInt().coerceIn(0, 255),
            (green[best] / bestWeight).toInt().coerceIn(0, 255),
            (blue[best] / bestWeight).toInt().coerceIn(0, 255),
        )
    }
    // Greyscale cover: fall back to its average tone.
    if (greyCount == 0) return null
    return android.graphics.Color.rgb(
        (greyR / greyCount).toInt().coerceIn(0, 255),
        (greyG / greyCount).toInt().coerceIn(0, 255),
        (greyB / greyCount).toInt().coerceIn(0, 255),
    )
}

// ------------------------------------------------------------------
// Animated like button
// ------------------------------------------------------------------

/**
 * Heart with a restrained burst (expanding ring + dots) and a
 * springy scale when a song becomes liked. [burstKey] identifies
 * the song so a recycled list row never bursts for a song that was
 * already liked when it scrolled into view.
 */
@Composable
fun AnimatedLikeButton(
    liked: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    burstKey: Any? = null,
    iconSize: Dp = 24.dp,
) {
    var burst by remember(burstKey) { mutableIntStateOf(0) }
    var previous by remember(burstKey) { mutableStateOf(liked) }
    LaunchedEffect(liked, burstKey) {
        if (liked && !previous) burst++
        previous = liked
    }
    val scale by androidx.compose.animation.core.animateFloatAsState(
        targetValue = if (liked) 1f else 0.92f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium,
        ),
        label = "likeScale",
    )
    Box(modifier, contentAlignment = Alignment.Center) {
        if (burst > 0) {
            key(burst) { LikeBurst() }
        }
        IconButton(onClick = onClick) {
            Icon(
                if (liked) {
                    Icons.Filled.Favorite
                } else {
                    Icons.Filled.FavoriteBorder
                },
                contentDescription = if (liked) "Unlike" else "Like",
                tint = if (liked) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                modifier = Modifier.size(iconSize).scale(scale),
            )
        }
    }
}

@Composable
private fun LikeBurst() {
    val progress = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        progress.animateTo(1f, tween(durationMillis = 480))
    }
    val color = MaterialTheme.colorScheme.primary
    Canvas(Modifier.size(48.dp)) {
        val p = progress.value
        if (p <= 0f || p >= 1f) return@Canvas
        val alpha = (1f - p).coerceIn(0f, 1f)
        val center = Offset(size.width / 2f, size.height / 2f)
        // Expanding ring.
        drawCircle(
            color = color.copy(alpha = alpha * 0.55f),
            radius = size.minDimension * (0.16f + 0.30f * p),
            center = center,
            style = Stroke(width = 2.dp.toPx() * (1f - p * 0.6f)),
        )
        // Eight dots flying outward, shrinking as they fade.
        val distance = size.minDimension * (0.20f + 0.28f * p)
        val dotRadius = 2.6.dp.toPx() * (1f - p * 0.55f)
        for (i in 0 until 8) {
            val angle = (i * 45.0 + 22.5) * Math.PI / 180.0
            drawCircle(
                color = color.copy(alpha = alpha),
                radius = dotRadius,
                center = Offset(
                    center.x + (cos(angle) * distance).toFloat(),
                    center.y + (sin(angle) * distance).toFloat(),
                ),
            )
        }
    }
}

// ------------------------------------------------------------------
// Home now-playing card with timeline seek
// ------------------------------------------------------------------

private fun formatClock(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    return "%d:%02d".format(totalSec / 60, totalSec % 60)
}

/**
 * Home now-playing card: artwork, title/artist, play/pause and a
 * seek slider with elapsed/total time. Dragging scrubs locally
 * and seeks once on release, so the player is not hammered with
 * seek calls mid-drag.
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun HomeNowPlayingCard(
    song: Song,
    isPlaying: Boolean,
    positionMs: Long,
    durationMs: Long,
    onTogglePlay: () -> Unit,
    onSeek: (Long) -> Unit,
    onOpen: () -> Unit,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var scrub by remember(song.id) { mutableStateOf<Float?>(null) }
    val fraction = when {
        scrub != null -> scrub!!
        durationMs > 0L ->
            (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
        else -> 0f
    }
    val shownPositionMs = scrub?.let { (it * durationMs).toLong() }
        ?: positionMs
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = RoundedCornerShape(20.dp),
        modifier = modifier
            .fillMaxWidth()
            .clickable { onOpen() },
    ) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AsyncImage(
                    model = song.artworkUrl,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(56.dp)
                        .clip(
                            RoundedCornerShape(14.dp),
                        ),
                )
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        "NOW PLAYING",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        song.title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        song.artist,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
            Slider(
                value = fraction,
                onValueChange = { scrub = it },
                onValueChangeFinished = {
                    scrub?.let { onSeek((it * durationMs).toLong()) }
                    scrub = null
                },
                enabled = durationMs > 0L,
                thumb = {
                    Box(Modifier.size(12.dp).background(MaterialTheme.colorScheme.onSurface, CircleShape))
                },
                track = {
                    val line = MaterialTheme.colorScheme.onSurface
                    Box(Modifier.fillMaxWidth().height(3.dp).clip(CircleShape).background(line.copy(alpha = 0.18f))) {
                        Box(Modifier.fillMaxWidth(fraction).height(3.dp).background(line))
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            )
            Row(Modifier.fillMaxWidth()) {
                Text(
                    formatClock(shownPositionMs),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    formatClock(durationMs),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(
                    24.dp, Alignment.CenterHorizontally,
                ),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                androidx.compose.material3.IconButton(onClick = onPrev) {
                    Icon(Icons.Filled.SkipPrevious, contentDescription = "Previous")
                }
                FilledIconButton(
                    onClick = onTogglePlay,
                    shape = CircleShape,
                    colors = IconButtonDefaults.filledIconButtonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                    ),
                    modifier = Modifier.size(46.dp),
                ) {
                    Icon(
                        if (isPlaying) {
                            Icons.Filled.Pause
                        } else {
                            Icons.Filled.PlayArrow
                        },
                        contentDescription = if (isPlaying) {
                            "Pause"
                        } else {
                            "Play"
                        },
                    )
                }
                androidx.compose.material3.IconButton(onClick = onNext) {
                    Icon(Icons.Filled.SkipNext, contentDescription = "Next")
                }
            }
        }
    }
}
