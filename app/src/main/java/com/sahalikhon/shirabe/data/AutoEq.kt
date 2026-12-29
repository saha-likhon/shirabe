package com.sahalikhon.shirabe.data

import android.content.Context
import java.io.File
import java.net.URLEncoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Headphone correction profiles from AutoEq by Jaakko Pasanen
 * (MIT License; full text in assets/licenses/AutoEq-MIT.txt,
 * source https://github.com/jaakkopasanen/AutoEq).
 *
 * Bundled: a searchable index of the oratory1990 + crinacle result
 * sets (assets/autoeq_index.txt, ~2,800 models) and full parametric
 * profiles for 22 popular models (assets/autoeq_popular.txt) so
 * correction works offline. Any other indexed model is fetched on
 * demand from the free AutoEq GitHub repository (raw file) and
 * cached on device; the chosen profile is also stored in Settings,
 * so it keeps working without a network afterwards.
 */
object AutoEq {

    data class Entry(
        val name: String,
        val source: String,
        /** Path under results/<source>/, e.g. "over-ear/Sennheiser HD 650". */
        val path: String,
        /** Bundled serialized profile, null when fetch-on-demand. */
        val bundledProfile: String? = null,
    )

    @Volatile private var indexCache: List<Entry>? = null
    @Volatile private var popularCache: List<Entry>? = null

    private val client = OkHttpClient.Builder().dns(DohDns).build()

    /** Popular models with bundled offline profiles. */
    fun popular(context: Context): List<Entry> {
        popularCache?.let { return it }
        val entries = runCatching {
            context.assets.open("autoeq_popular.txt").bufferedReader().useLines { lines ->
                lines.filter { it.isNotBlank() && !it.startsWith("#") }
                    .mapNotNull { line ->
                        val p = line.split('|')
                        if (p.size != 5) return@mapNotNull null
                        Entry(
                            name = p[0],
                            source = p[1],
                            path = "${p[2]}/${p[0]}",
                            bundledProfile = "${p[3]}|${p[4]}",
                        )
                    }.toList()
            }
        }.getOrDefault(emptyList())
        popularCache = entries
        return entries
    }

    /** Full bundled index (popular models first when searching). */
    fun index(context: Context): List<Entry> {
        indexCache?.let { return it }
        val entries = runCatching {
            context.assets.open("autoeq_index.txt").bufferedReader().useLines { lines ->
                lines.filter { it.isNotBlank() && !it.startsWith("#") }
                    .mapNotNull { line ->
                        val p = line.split('|')
                        if (p.size != 3) return@mapNotNull null
                        Entry(name = p[0], source = p[1], path = p[2])
                    }.toList()
            }
        }.getOrDefault(emptyList())
        indexCache = entries
        return entries
    }

    fun search(context: Context, query: String, limit: Int = 40): List<Entry> {
        val q = query.trim().lowercase()
        val popular = popular(context)
        if (q.isBlank()) return popular
        val popularKeys = popular.map { "${it.source}/${it.path}" }.toSet()
        val fromPopular = popular.filter { it.name.lowercase().contains(q) }
        val fromIndex = index(context).asSequence()
            .filter { "${it.source}/${it.path}" !in popularKeys }
            .filter { it.name.lowercase().contains(q) }
            .take(limit)
            .toList()
        return (fromPopular + fromIndex).take(limit)
    }

    /**
     * Serialized profile for [entry]: bundled first, then the
     * on-device cache, then a one-time fetch from the AutoEq
     * repository. Null when unavailable (e.g. offline, uncached).
     */
    suspend fun profile(context: Context, entry: Entry): String? {
        entry.bundledProfile?.let { return it }
        val cacheFile = File(
            File(context.cacheDir, "autoeq").apply { mkdirs() },
            (entry.source + "_" + entry.path).replace(Regex("[^A-Za-z0-9]+"), "_") + ".txt",
        )
        runCatching {
            if (cacheFile.exists()) {
                val cached = cacheFile.readText().trim()
                if (cached.isNotBlank()) return cached
            }
        }
        val fetched = withContext(Dispatchers.IO) {
            runCatching {
                val encodedPath = ("results/${entry.source}/${entry.path}/" +
                    "${entry.name} ParametricEQ.txt")
                    .split('/')
                    .joinToString("/") {
                        URLEncoder.encode(it, "UTF-8").replace("+", "%20")
                    }
                val request = Request.Builder()
                    .url(
                        "https://raw.githubusercontent.com/" +
                            "jaakkopasanen/AutoEq/master/$encodedPath",
                    )
                    .header("User-Agent", "Shirabe (Android music player)")
                    .build()
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) return@use null
                    response.body?.string()
                }
            }.getOrNull()
        } ?: return null
        val serialized = serializeParametricEq(fetched) ?: return null
        runCatching { cacheFile.writeText(serialized) }
        return serialized
    }

    /** EqualizerAPO ParametricEQ.txt -> "preamp|TYPE:fc:gain:Q;...". */
    fun serializeParametricEq(text: String): String? {
        val preamp = Regex("""Preamp:\s*(-?[\d.]+)""")
            .find(text)?.groupValues?.get(1) ?: "0"
        val filters = Regex(
            """Filter \d+: ON (\w+) Fc ([\d.]+) Hz Gain (-?[\d.]+) dB Q ([\d.]+)""",
        ).findAll(text).map { m ->
            val (type, fc, gain, q) = m.destructured
            "$type:$fc:$gain:$q"
        }.toList()
        if (filters.isEmpty()) return null
        return "$preamp|${filters.joinToString(";")}"
    }
}
