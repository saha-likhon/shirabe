package com.sahalikhon.shirabe.features

import com.sahalikhon.shirabe.data.DohDns

import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.sahalikhon.shirabe.data.LyricLine
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Feature 14: lyrics translation + romanization.
 *
 * Primary: Google Translate's unofficial "gtx" endpoint
 * (translate.googleapis.com/translate_a/single?client=gtx&dt=t&dt=rm),
 * free and key-less. Verified live 2026-12-28:
 * - Bengali "আমি তোমায় ভালোবাসি" -> "i love you",
 *   romanization "ami tomay bhalobashi", detected source "bn".
 * - Japanese "夜に駆ける" -> "run into the night",
 *   romanization "Yoru ni kakeru", detected source "ja".
 * One earlier probe from the same shared IP answered 429
 * ("automated queries"), so requests are concurrency-capped,
 * retried once after a pause, and every result is cached in a file
 * under filesDir/lyrics_translations so a song is only ever
 * translated once per target language.
 *
 * Fallback: MyMemory (api.mymemory.translated.net), also key-less
 * but with a small daily quota — the probe IP had already exhausted
 * it (429 + quota warning, which is detected and rejected, never
 * shown as a translation). It has no romanization and needs a known
 * source language, so it only helps when gtx detected one earlier
 * or the caller passes sourceLang.
 *
 * LibreTranslate's public instance now requires an API key
 * (verified: 400 "Visit portal.libretranslate.com to get an API
 * key"), so it is not used.
 *
 * Lines are translated one by one (unique lines only) because the
 * endpoint does not preserve line breaks reliably in batch mode,
 * and per-line results stay aligned with the karaoke timings.
 * Lines that are already plain ASCII are skipped when the target is
 * English (translation = the line itself, no romanization needed).
 */

data class TranslatedLyricLine(
    val original: String,
    /** Null when translation failed for this line. */
    val translated: String?,
    /** Latin-script reading of the original, when the endpoint
     *  provides one (Bengali, Japanese, Korean, Hindi, ...). */
    val romanized: String?,
)

data class LyricsTranslation(
    val lines: List<TranslatedLyricLine>,
    /** Detected (or requested) source language code, e.g. "bn". */
    val sourceLang: String?,
    val targetLang: String,
    val fromCache: Boolean,
) {
    val hasAnyTranslation: Boolean
        get() = lines.any { !it.translated.isNullOrBlank() }
    val hasAnyRomanization: Boolean
        get() = lines.any { !it.romanized.isNullOrBlank() }
}

/** Target languages offered by [LyricsTranslationControls]. */
val LYRICS_TRANSLATION_TARGETS: List<Pair<String, String>> = listOf(
    "en" to "English",
    "bn" to "Bengali",
    "hi" to "Hindi",
    "es" to "Spanish",
    "pt" to "Portuguese",
    "fr" to "French",
    "de" to "German",
    "ja" to "Japanese",
    "ko" to "Korean",
    "ar" to "Arabic",
    "id" to "Indonesian",
    "tr" to "Turkish",
)

class LyricsTranslator(context: Context) {
    private val appContext = context.applicationContext
    private val http = OkHttpClient.Builder().dns(DohDns)
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .build()
    private val json = Json { ignoreUnknownKeys = true }

    /**
     * Translate [lines] into [targetLang] (ISO code), detecting the
     * source unless [sourceLang] is given. Returns null only when
     * there is nothing to translate; individual failed lines come
     * back with translated = null so the UI can still show the rest.
     */
    suspend fun translate(
        lines: List<String>,
        targetLang: String = "en",
        sourceLang: String = "auto",
    ): LyricsTranslation? {
        val cleaned = lines.map { it.trim() }
        if (cleaned.all { it.isEmpty() }) return null
        readCache(cleaned, targetLang, sourceLang)?.let { return it }

        val unique = cleaned.filter { it.isNotEmpty() }.distinct()
        // Detect the source language up front (one gtx probe, reused
        // as that line's result) so the MyMemory fallback can be
        // given a real source language when gtx later fails/429s.
        // Without this, sourceLang="auto" made MyMemory unreachable.
        var detectedFromProbe: String? = null
        var probeResult: Pair<String, LineResult?>? = null
        if (sourceLang == "auto") {
            val probeLine = unique.firstOrNull {
                needsNetwork(it, targetLang)
            }
            if (probeLine != null) {
                val probed = withContext(Dispatchers.IO) {
                    gtx(probeLine, targetLang, sourceLang)
                }
                if (probed != null) {
                    detectedFromProbe = probed.sourceLang
                    probeResult = probeLine to probed
                }
            }
        }
        val fallbackSource = sourceLang.takeIf { it != "auto" }
            ?: detectedFromProbe
        val results = coroutineScope {
            val gate = Semaphore(MAX_CONCURRENT)
            unique.map { line ->
                async(Dispatchers.IO) {
                    gate.withPermit {
                        line to if (probeResult?.first == line) {
                            probeResult.second
                        } else {
                            translateLine(
                                line,
                                targetLang,
                                sourceLang,
                                fallbackSource,
                            )
                        }
                    }
                }
            }.awaitAll().toMap()
        }
        val detectedSource = results.values
            .firstNotNullOfOrNull { it?.sourceLang }
            ?: sourceLang.takeIf { it != "auto" }
        val translated = LyricsTranslation(
            lines = cleaned.map { line ->
                val result = results[line]
                TranslatedLyricLine(
                    original = line,
                    translated = result?.translated,
                    romanized = result?.romanized,
                )
            },
            sourceLang = detectedSource,
            targetLang = targetLang,
            fromCache = false,
        )
        // Only cache a substantially complete result: caching a
        // rate-limited half-empty answer would poison the song
        // forever. A later retry can still fill the gaps.
        val attempted = unique.count { needsNetwork(it, targetLang) }
        val succeeded = unique.count { results[it]?.translated != null }
        if (attempted == 0 || succeeded * 2 >= attempted) {
            writeCache(cleaned, targetLang, sourceLang, translated)
        }
        return translated
    }

    private data class LineResult(
        val translated: String?,
        val romanized: String?,
        val sourceLang: String?,
    )

    private suspend fun translateLine(
        line: String,
        targetLang: String,
        sourceLang: String,
        detectedSource: String? = null,
    ): LineResult? {
        if (!needsNetwork(line, targetLang)) {
            return LineResult(translated = line, romanized = null, sourceLang = null)
        }
        gtx(line, targetLang, sourceLang)?.let { return it }
        // One polite retry: the endpoint rate-limits bursts with 429.
        delay(RETRY_DELAY_MS)
        gtx(line, targetLang, sourceLang)?.let { return it }
        val knownSource = sourceLang.takeIf { it != "auto" }
            ?: detectedSource?.takeIf { it.isNotBlank() }
            ?: return null
        return myMemory(line, targetLang, knownSource)
    }

    /** ASCII-only lines need no network when translating to English. */
    private fun needsNetwork(line: String, targetLang: String): Boolean {
        if (line.isBlank()) return false
        if (targetLang == "en" && line.all { it.code < 128 }) return false
        return true
    }

    private fun gtx(
        line: String,
        targetLang: String,
        sourceLang: String,
    ): LineResult? = try {
        val url = "https://translate.googleapis.com/translate_a/single"
            .toHttpUrl().newBuilder()
            .addQueryParameter("client", "gtx")
            .addQueryParameter("sl", sourceLang)
            .addQueryParameter("tl", targetLang)
            .addQueryParameter("dt", "t")
            .addQueryParameter("dt", "rm")
            .addQueryParameter("q", line)
            .build()
        val body = getBody(url.toString()) ?: return null
        // Shape: [[["translated","original",...],
        //          [null,null,null,"romanization"]], null, "bn", ...]
        val root = json.parseToJsonElement(body) as? JsonArray
            ?: return null
        val segments = root.getOrNull(0) as? JsonArray
            ?: return null
        val translated = StringBuilder()
        val romanized = StringBuilder()
        segments.forEach { segment ->
            val parts = segment as? JsonArray ?: return@forEach
            (parts.getOrNull(0) as? JsonPrimitive)?.contentOrNull
                ?.let { translated.append(it) }
            // Romanization segment is [null,null,null,"..."] in
            // most responses, but some languages put the reading
            // at index 2; accept either (never index 0/1, which
            // are translated/original text).
            val reading = (parts.getOrNull(3) as? JsonPrimitive)
                ?.contentOrNull?.takeIf { it.isNotBlank() }
                ?: (parts.getOrNull(2) as? JsonPrimitive)
                    ?.contentOrNull?.takeIf { it.isNotBlank() }
            reading?.let { romanized.append(it) }
        }
        val translatedText = translated.toString().trim()
            .takeIf { it.isNotEmpty() } ?: return null
        LineResult(
            translated = translatedText,
            romanized = romanized.toString().trim()
                .takeIf { it.isNotEmpty() && !it.equals(line, ignoreCase = true) },
            sourceLang = (root.getOrNull(2) as? JsonPrimitive)?.contentOrNull,
        )
    } catch (error: CancellationException) {
        throw error
    } catch (_: Exception) {
        null
    }

    private fun myMemory(
        line: String,
        targetLang: String,
        sourceLang: String,
    ): LineResult? = try {
        val url = "https://api.mymemory.translated.net/get"
            .toHttpUrl().newBuilder()
            .addQueryParameter("q", line)
            .addQueryParameter("langpair", "$sourceLang|$targetLang")
            .build()
        val body = getBody(url.toString()) ?: return null
        val obj = json.parseToJsonElement(body).jsonObject
        val status = (obj["responseStatus"] as? JsonPrimitive)
            ?.contentOrNull?.toIntOrNull()
        if (status != 200) return null
        val text = ((obj["responseData"] as? JsonObject)
            ?.get("translatedText") as? JsonPrimitive)?.contentOrNull
            ?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        // Quota exhaustion is reported inside translatedText itself.
        if (text.contains("MYMEMORY WARNING", ignoreCase = true) ||
            text.contains("USED ALL AVAILABLE FREE", ignoreCase = true)
        ) {
            return null
        }
        LineResult(translated = text, romanized = null, sourceLang = sourceLang)
    } catch (error: CancellationException) {
        throw error
    } catch (_: Exception) {
        null
    }

    private fun getBody(url: String): String? {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .build()
        http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return null
            return response.body?.string()
        }
    }

    // ---- File cache ------------------------------------------------------

    private fun cacheFile(
        lines: List<String>,
        targetLang: String,
        sourceLang: String,
    ): File {
        val key = buildString {
            append(sourceLang).append('>').append(targetLang).append('\n')
            lines.forEach { append(it).append('\n') }
        }
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(key.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        val dir = File(appContext.filesDir, "lyrics_translations")
        return File(dir, "$digest.json")
    }

    private suspend fun readCache(
        lines: List<String>,
        targetLang: String,
        sourceLang: String,
    ): LyricsTranslation? = withContext(Dispatchers.IO) {
        runCatching {
            val file = cacheFile(lines, targetLang, sourceLang)
            if (!file.isFile) return@runCatching null
            val obj = json.parseToJsonElement(file.readText()).jsonObject
            val rows = obj["lines"] as? JsonArray ?: return@runCatching null
            if (rows.size != lines.size) return@runCatching null
            LyricsTranslation(
                lines = rows.mapIndexed { index, element ->
                    val row = element as? JsonObject
                    TranslatedLyricLine(
                        original = lines[index],
                        translated = (row?.get("t") as? JsonPrimitive)
                            ?.contentOrNull,
                        romanized = (row?.get("r") as? JsonPrimitive)
                            ?.contentOrNull,
                    )
                },
                sourceLang = (obj["source"] as? JsonPrimitive)?.contentOrNull,
                targetLang = targetLang,
                fromCache = true,
            )
        }.onFailure { if (it is CancellationException) throw it }
            .getOrNull()
    }

    private suspend fun writeCache(
        lines: List<String>,
        targetLang: String,
        sourceLang: String,
        translation: LyricsTranslation,
    ) {
        withContext(Dispatchers.IO) {
            runCatching {
                val file = cacheFile(lines, targetLang, sourceLang)
                file.parentFile?.mkdirs()
                val obj = buildJsonObject {
                    translation.sourceLang?.let { put("source", it) }
                    put("target", targetLang)
                    put(
                        "lines",
                        buildJsonArray {
                            translation.lines.forEach { line ->
                                add(
                                    buildJsonObject {
                                        line.translated?.let { put("t", it) }
                                        line.romanized?.let { put("r", it) }
                                    },
                                )
                            }
                        },
                    )
                }
                // Write-then-rename so a killed process cannot leave
                // a half-written cache entry behind.
                val temp = File(file.parentFile, file.name + ".tmp")
                temp.writeText(obj.toString())
                if (!temp.renameTo(file)) {
                    file.writeText(obj.toString())
                    temp.delete()
                }
            }
        }
    }

    /** Drop every cached translation (Settings "clear cache" hook). */
    suspend fun clearCache() {
        withContext(Dispatchers.IO) {
            runCatching {
                File(appContext.filesDir, "lyrics_translations")
                    .deleteRecursively()
            }
        }
    }

    private companion object {
        const val MAX_CONCURRENT = 3
        const val RETRY_DELAY_MS = 1_200L
        val USER_AGENT =
            "Shirabe/${com.sahalikhon.shirabe.BuildConfig.VERSION_NAME} " +
                "(https://github.com/saha-likhon/shirabe)"
    }
}

/**
 * Toggle row for the lyrics screen: Translation on/off, Romanization
 * on/off, and a horizontally scrolling target-language picker.
 * Stateless — the caller owns the state and the translate call.
 */
@Composable
fun LyricsTranslationControls(
    showTranslation: Boolean,
    showRomanization: Boolean,
    targetLang: String,
    loading: Boolean,
    modifier: Modifier = Modifier,
    onShowTranslationChange: (Boolean) -> Unit,
    onShowRomanizationChange: (Boolean) -> Unit,
    onTargetLangChange: (String) -> Unit,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FilterChip(
                selected = showTranslation,
                onClick = { onShowTranslationChange(!showTranslation) },
                label = { Text("Translation") },
            )
            FilterChip(
                selected = showRomanization,
                onClick = { onShowRomanizationChange(!showRomanization) },
                label = { Text("Romanization") },
            )
            if (loading) {
                CircularProgressIndicator(
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
        }
        if (showTranslation || showRomanization) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(top = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                LYRICS_TRANSLATION_TARGETS.forEach { (code, name) ->
                    FilterChip(
                        selected = targetLang == code,
                        onClick = { onTargetLangChange(code) },
                        label = { Text(name) },
                    )
                }
            }
        }
    }
}

/**
 * One lyric line with its optional romanization and translation
 * underneath. Drop into the existing synced list (or a plain list)
 * in place of the bare line Text; [translation] is the entry at the
 * same index, or null while loading / when toggles are off.
 */
@Composable
fun TranslatedLyricLineView(
    line: LyricLine,
    translation: TranslatedLyricLine?,
    showTranslation: Boolean,
    showRomanization: Boolean,
    isCurrent: Boolean = false,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
) {
    val primary = MaterialTheme.colorScheme.primary
    val dim = MaterialTheme.colorScheme.onSurfaceVariant
    Column(
        modifier = modifier
            .fillMaxWidth()
            .then(
                if (onClick != null) {
                    Modifier.clickable { onClick() }
                } else {
                    Modifier
                },
            )
            .padding(vertical = 10.dp),
    ) {
        Text(
            text = line.text.ifBlank { "♪" },
            style = MaterialTheme.typography.titleLarge.copy(
                lineHeight = MaterialTheme.typography.titleLarge.fontSize * 1.35f,
            ),
            fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal,
            color = if (isCurrent) primary else dim,
        )
        if (showRomanization) {
            translation?.romanized?.takeIf { it.isNotBlank() }?.let { romanized ->
                Text(
                    text = romanized,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (isCurrent) primary.copy(alpha = 0.85f) else dim,
                )
            }
        }
        if (showTranslation) {
            translation?.translated
                ?.takeIf {
                    it.isNotBlank() &&
                        !it.equals(line.text.trim(), ignoreCase = true)
                }
                ?.let { translated ->
                    Text(
                        text = translated,
                        style = MaterialTheme.typography.bodyMedium,
                        color = dim.copy(alpha = 0.85f),
                    )
                }
        }
    }
}
