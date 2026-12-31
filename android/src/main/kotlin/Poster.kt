package app.bbmplay

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.core.content.FileProvider
import java.io.File
import java.io.FileOutputStream
import java.net.URL
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Lyrics share poster, as in the normal Shirabe: a real PNG picture in one of
 * the three picked styles, shared through the system chooser. The picture also
 * lands in Pictures/Shirabe on Android 10+; older phones share from cache.
 */
internal fun shareLyricsPoster(
    c: Context, scope: CoroutineScope,
    title: String, artist: String, art: String?, lines: List<String>, style: String,
    say: (String) -> Unit,
) {
    scope.launch {
        val uri = withContext(Dispatchers.IO) {
            runCatching {
                val bmp = drawPoster(c, title, artist, fetchArt(art), lines, style)
                savePoster(c, bmp)
            }.getOrNull()
        }
        if (uri == null) { say("The poster could not be made"); return@launch }
        val send = Intent(Intent.ACTION_SEND).setType("image/png")
            .putExtra(Intent.EXTRA_STREAM, uri)
            .putExtra(Intent.EXTRA_TEXT, "$title — $artist\n— via Shirabe")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { c.startActivity(Intent.createChooser(send, title).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            .onFailure { say("No app to share the poster with") }
    }
}

private fun fetchArt(art: String?): Bitmap? {
    if (art.isNullOrBlank() || !art.startsWith("http")) return null
    return runCatching {
        val conn = URL(art).openConnection().apply { connectTimeout = 5000; readTimeout = 5000 }
        // A cover is a picture, not a download: anything past 8 MB is refused
        // while it arrives, before it can fill memory.
        val cap = 8 * 1024 * 1024; val out = java.io.ByteArrayOutputStream(); conn.getInputStream().use { input -> val buf = ByteArray(8192); while (true) { val k = input.read(buf); if (k < 0) break; if (out.size() + k > cap) return null; out.write(buf, 0, k) } }; val bytes = out.toByteArray(); val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }; BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds); var sample = 1; while (bounds.outWidth / sample > 900 || bounds.outHeight / sample > 900) sample *= 2; BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
    }.getOrNull()
}

private data class Palette(
    val bg: Int, val text: Int, val dim: Int, val brand: Int,
    val footerBand: Int? = null, val footerText: Int = text, val footerDim: Int = dim,
)

private fun palette(style: String): Palette = when (style) {
    "VermilionSerif" -> Palette(
        bg = 0xFFBE3A22.toInt(), text = 0xFFFFFBF5.toInt(),
        dim = 0xFFFFD9C4.toInt(), brand = 0xFFFFF3E0.toInt(),
    )
    "MarigoldTicket" -> Palette(
        bg = 0xFFFFC02E.toInt(), text = 0xFF17130A.toInt(),
        dim = 0xFF5C4A12.toInt(), brand = 0xFF17130A.toInt(),
        footerBand = 0xFF17130A.toInt(),
        footerText = 0xFFFFFFFF.toInt(), footerDim = 0xFFE8E2D4.toInt(),
    )
    else -> Palette( // CobaltSheet
        bg = 0xFFEEF1F6.toInt(), text = 0xFF141A2E.toInt(),
        dim = 0xFF5B6B82.toInt(), brand = 0xFF2447D6.toInt(),
        footerBand = 0xFF2447D6.toInt(),
        footerText = 0xFFFFFFFF.toInt(), footerDim = 0xFFC7D8F5.toInt(),
    )
}

private fun drawPoster(
    c: Context, title: String, artist: String, art: Bitmap?, lines: List<String>, style: String,
): Bitmap {
    val p = palette(style)
    val vermilion = style == "VermilionSerif"
    val w = 1080; val h = 1350
    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val cv = Canvas(bmp)
    cv.drawColor(p.bg)
    val pad = 84f
    val footerH = 250f
    p.footerBand?.let {
        cv.drawRect(0f, h - footerH, w.toFloat(), h.toFloat(), Paint().apply { color = it })
    }

    // Bengali words in Hind Siliguri, bundled with the app; English keeps
    // the poster's own face.
    val bengali = (lines + title + artist).any { t -> t.any { it.code in 0x0980..0x09FF } }
    val hind = if (bengali) runCatching { androidx.core.content.res.ResourcesCompat.getFont(c, R.font.hind_siliguri_medium) }.getOrNull() else null
    fun paint(color: Int, size: Float, bold: Boolean = false, serif: Boolean = false) =
        TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color; textSize = size
            typeface = when {
                hind != null -> if (bold) Typeface.create(hind, Typeface.BOLD) else hind
                serif -> Typeface.create(Typeface.SERIF, if (bold) Typeface.BOLD_ITALIC else Typeface.ITALIC)
                bold -> Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                else -> Typeface.SANS_SERIF
            }
        }

    fun block(
        text: String, tp: TextPaint, x: Float, y: Float, width: Int,
        center: Boolean = false,
    ): Float {
        val layout = StaticLayout.Builder.obtain(text, 0, text.length, tp, width)
            .setAlignment(if (center) Layout.Alignment.ALIGN_CENTER else Layout.Alignment.ALIGN_NORMAL)
            .setLineSpacing(0f, 1.18f).build()
        cv.save(); cv.translate(x, y); layout.draw(cv); cv.restore()
        return y + layout.height
    }

    // Brand line at the top.
    val brandPaint = paint(p.brand, 44f, bold = true, serif = vermilion)
    if (vermilion) {
        val bw = brandPaint.measureText("Shirabe")
        cv.drawText("Shirabe", (w - bw) / 2f, pad + 44f, brandPaint)
    } else {
        cv.drawText("Shirabe", pad, pad + 44f, brandPaint)
    }

    // Lyrics in the middle.
    val body = lines.filter { it.isNotBlank() }.take(8).joinToString("\n")
    val lyricPaint = paint(p.text, 58f, bold = !vermilion, serif = vermilion)
    val lyricWidth = (w - 2 * pad).toInt()
    val top = pad + 150f
    val room = h - footerH - top - 40f
    var probe = StaticLayout.Builder.obtain(body, 0, body.length, lyricPaint, lyricWidth)
        .setLineSpacing(0f, 1.18f).build()
    // Eight chosen lines, some wrapping: shrink the words to fit the room
    // rather than letting them run into the footer.
    if (probe.height > room) {
        lyricPaint.textSize *= room / probe.height
        probe = StaticLayout.Builder.obtain(body, 0, body.length, lyricPaint, lyricWidth)
            .setLineSpacing(0f, 1.18f).build()
    }
    val y = top + maxOf(0f, (room - probe.height) / 2f)
    block(body, lyricPaint, pad, y, lyricWidth, center = vermilion)

    // Footer: artwork, title, artist.
    val fy = h - footerH
    val thumb = 150f
    var tx = pad
    if (art != null) {
        val ty = fy + (footerH - thumb) / 2f
        val path = Path().apply {
            if (vermilion) addCircle(w / 2f, fy - 30f, thumb / 2f, Path.Direction.CW)
            else addRoundRect(RectF(pad, ty, pad + thumb, ty + thumb), 28f, 28f, Path.Direction.CW)
        }
        cv.save(); cv.clipPath(path)
        if (vermilion) {
            cv.drawBitmap(art, null, RectF(w / 2f - thumb / 2f, fy - 30f - thumb / 2f, w / 2f + thumb / 2f, fy - 30f + thumb / 2f), Paint(Paint.FILTER_BITMAP_FLAG))
        } else {
            cv.drawBitmap(art, null, RectF(pad, ty, pad + thumb, ty + thumb), Paint(Paint.FILTER_BITMAP_FLAG))
        }
        cv.restore()
        if (!vermilion) tx = pad + thumb + 36f
    }
    val titlePaint = paint(p.footerText, 50f, bold = true, serif = vermilion)
    val artistPaint = paint(p.footerDim, 42f, serif = vermilion)
    if (vermilion) {
        block(title, titlePaint, pad, fy + 70f, lyricWidth, center = true)
        block(artist, artistPaint, pad, fy + 145f, lyricWidth, center = true)
    } else {
        block(title, titlePaint, tx, fy + 62f, (w - tx - pad).toInt())
        block(artist, artistPaint, tx, fy + 138f, (w - tx - pad).toInt())
    }
    return bmp
}

private fun savePoster(c: Context, bmp: Bitmap): Uri? {
    val name = "shirabe-lyrics-${System.currentTimeMillis()}.png"
    if (Build.VERSION.SDK_INT >= 29) {
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, name)
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/Shirabe")
        }
        val uri = c.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
        if (uri != null) {
            c.contentResolver.openOutputStream(uri)?.use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            return uri
        }
    }
    val dir = File(c.cacheDir, "shared_cards").apply { mkdirs() }
    val file = File(dir, name)
    FileOutputStream(file).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    return FileProvider.getUriForFile(c, "${c.packageName}.files", file)
}
