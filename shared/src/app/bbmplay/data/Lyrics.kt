package app.bbmplay.data

import kotlinx.coroutines.sync.withLock

/** Lyrics from LRCLIB, an open library: word by word where somebody timed the words, else line by line. */
object LyricsFinder {
    private const val HOST = "https://lrclib.net/api"

    private val kept = object : LinkedHashMap<String, java.util.Optional<Lyrics>>(32, 0.75f, true) { override fun removeEldestEntry(e: MutableMap.MutableEntry<String, java.util.Optional<Lyrics>>?) = size > 80 }
    private val one = kotlinx.coroutines.sync.Mutex()
    /** Asked once for each song, however many places show it. */
    suspend fun find(t: Track): Lyrics? = one.withLock { synchronized(kept) { kept[t.id + t.artist] }?.let { return@withLock it.orElse(null) }; val l = beside(t) ?: search(t); synchronized(kept) { kept[t.id + t.artist] = java.util.Optional.ofNullable(l) }; l }
    /** An .lrc file next to the user's own song comes first. */
    private fun beside(t: Track): Lyrics? = if (t.source != Source.File || ':' in t.id.take(9).drop(2)) null else runCatching { java.io.File(t.id.substringBeforeLast('.') + ".lrc").takeIf { it.length() in 1..1_000_000 }?.readText()?.let(::lrc)?.takeIf { it.isNotEmpty() }?.let { l -> Lyrics(l, true, l.any { it.words.isNotEmpty() }, "your file") } }.getOrNull()
    private suspend fun search(t: Track): Lyrics? {
        val title = clean(t.title); val artist = t.artists.firstOrNull()?.name ?: return null
        val exact = try {
            Net.json("$HOST/get?artist_name=${Net.enc(artist)}&track_name=${Net.enc(title)}&duration=${t.seconds}", tries = 2)
        } catch (e: HttpError) { if (e.code == 404) null else throw e }
        read(exact)?.takeIf { it.synced }?.let { return it }
        val near = Net.json("$HOST/search?track_name=${Net.enc(title)}&artist_name=${Net.enc(artist)}", tries = 2).list
            .filter { t.seconds == 0 || kotlin.math.abs((it["duration"].long ?: 0) - t.seconds) <= 4 }
        return near.sortedByDescending { (if (it["hasWordSync"].str == "true") 2 else 0) + (if (it["syncedLyrics"].str != null) 1 else 0) }.firstNotNullOfOrNull(::read) ?: read(exact)
    }

    /** "Song (Official Video)" is still "Song". */
    fun clean(title: String): String = title
        .replace(Regex("\\s*[(\\[](official|lyric|lyrics|audio|video|visualizer|remaster|hd|4k|full)[^)\\]]*[)\\]]", RegexOption.IGNORE_CASE), "")
        .replace(Regex("\\s*[(\\[]?(feat\\.|ft\\.)[^)\\]]*[)\\]]?", RegexOption.IGNORE_CASE), "").trim().ifEmpty { title }

    private fun read(e: kotlinx.serialization.json.JsonElement?): Lyrics? {
        if (e == null) return null
        e["lyricsfile"].str?.let { words(it) }?.takeIf { it.any { l -> l.words.isNotEmpty() } }?.let { return Lyrics(it, true, true, "LRCLIB") }
        e["syncedLyrics"].str?.let { lrc(it) }?.takeIf { it.isNotEmpty() }?.let { return Lyrics(it, true, it.any { l -> l.words.isNotEmpty() }, "LRCLIB") }
        return e["plainLyrics"].str?.takeIf { it.isNotBlank() }?.let { p -> Lyrics(p.lines().map { Line(0, 0, it.trim()) }, false, false, "LRCLIB") }
    }

    private val STAMP = Regex("\\[(\\d+):(\\d{1,2}(?:[.:]\\d+)?)]"); private val WORD = Regex("<(\\d+):(\\d{1,2}(?:\\.\\d+)?)>([^<]*)")
    private fun ms(m: String, s: String) = m.toLong() * 60_000 + (s.replace(':', '.').toDouble() * 1000).toLong()

    /** The common .lrc format, with its extension for single words. */
    fun lrc(text: String): List<Line> {
        val raw = text.lines().flatMap { l ->
            val body = l.replace(STAMP, "").trim()
            STAMP.findAll(l).map { m -> ms(m.groupValues[1], m.groupValues[2]) to body }.toList()
        }.sortedBy { it.first }
        return raw.mapIndexed { i, (at, body) ->
            val end = raw.getOrNull(i + 1)?.first ?: (at + 6_000)
            val w = WORD.findAll(body).map { ms(it.groupValues[1], it.groupValues[2]) to it.groupValues[3] }.toList()
            Line(at, end, body.replace(Regex("<[^>]*>"), "").trim(), w.mapIndexedNotNull { j, (s, t) -> if (t.isBlank()) null else Word(s, w.getOrNull(j + 1)?.first ?: end, t) })
        }
    }

    /** LRCLIB's own file with a time for every word: a small, fixed part of YAML. */
    fun words(text: String): List<Line> {
        val out = mutableListOf<Line>(); var inside = false
        var line: Line? = null; val words = mutableListOf<Word>(); var word: Word? = null
        fun closeWord() { word?.let { words += it }; word = null }
        fun close() { closeWord(); line?.let { out += it.copy(words = words.toList()) }; words.clear(); line = null }
        for (l in text.lines()) {
            if (!inside) { inside = l.startsWith("lines:"); continue }
            if (l.isNotBlank() && !l.startsWith(" ") && !l.startsWith("-")) break
            val indent = l.length - l.trimStart().length; val s = l.trim().removePrefix("- ")
            val key = s.substringBefore(':'); val v = s.substringAfter(':', "").trim()
            if (key == "text") { if (indent == 0) { close(); line = Line(0, 0, unquote(v).trim()) } else { closeWord(); word = Word(0, 0, unquote(v)) } }
            else if (key == "start_ms" || key == "end_ms") {
                val n = v.toLongOrNull() ?: continue; val w = word
                if (w != null && indent > 2) word = if (key == "start_ms") w.copy(start = n) else w.copy(end = n)
                else line = line?.let { if (key == "start_ms") it.copy(start = n) else it.copy(end = n) }
            }
        }
        close()
        return out.map { l -> if (l.end > l.start) l else l.copy(end = l.words.lastOrNull()?.end ?: (l.start + 4000)) }
    }
    private fun unquote(v: String): String = when {
        v.startsWith("\"") -> runCatching { json.decodeFromString<String>(v) }.getOrElse { v.trim('"') }
        v.startsWith("'") -> v.removeSurrounding("'").replace("''", "'")
        else -> v
    }
}
