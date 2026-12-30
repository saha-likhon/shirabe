package app.bbmplay.data

import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonPrimitive

/** SponsorBlock skip segments, as in the normal version. Best-effort only. */
object Sponsor {
    data class Segment(val startSec: Double, val endSec: Double, val category: String)
    private val CATEGORIES = setOf("sponsor", "intro", "outro", "selfpromo", "music_offtopic")
    private val cache = object : LinkedHashMap<String, List<Segment>>(16, 0.75f, true) {
        override fun removeEldestEntry(e: MutableMap.MutableEntry<String, List<Segment>>?) = size > 100
    }
    suspend fun segments(videoId: String): List<Segment> {
        val id = videoId.trim(); if (id.isEmpty()) return emptyList()
        synchronized(cache) { cache[id] }?.let { return it }
        val fetched = try {
            val url = "https://sponsor.ajay.app/api/skipSegments?videoID=${Net.enc(id)}&categories=%5B%22sponsor%22%2C%22intro%22%2C%22outro%22%2C%22selfpromo%22%2C%22music_offtopic%22%5D"
            val r = Net.json(url, mapOf("User-Agent" to "Shirabe (https://github.com/saha-likhon/shirabe)"), tries = 1)
            (r as? JsonArray)?.mapNotNull { el ->
                val o = el as? JsonObject ?: return@mapNotNull null
                if (o["actionType"]?.jsonPrimitive?.content != "skip") return@mapNotNull null
                val range = o["segment"] as? JsonArray ?: return@mapNotNull null
                val start = range.getOrNull(0)?.jsonPrimitive?.doubleOrNull ?: return@mapNotNull null
                val end = range.getOrNull(1)?.jsonPrimitive?.doubleOrNull ?: return@mapNotNull null
                val cat = o["category"]?.jsonPrimitive?.content?.takeIf { it in CATEGORIES } ?: return@mapNotNull null
                if (start < 0 || end <= start) null else Segment(start, end, cat)
            }?.sortedBy { it.startSec } ?: emptyList()
        } catch (e: CancellationException) { throw e } catch (_: Exception) { return emptyList() }
        synchronized(cache) { cache[id] = fetched }; return fetched
    }
}
