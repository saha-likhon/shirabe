package com.sahalikhon.shirabe.features

import com.sahalikhon.shirabe.data.DohDns

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Event
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Feature 17: concert info on the artist page.
 *
 * Honest status, verified live 2026-12-28: none of the three
 * concert APIs is key-less any more.
 * - Bandsintown rest.bandsintown.com/artists/{name}/events with an
 *   unapproved app_id answered 403 ("User is not authorized...").
 *   A real app_id is granted by Bandsintown on request.
 * - Songkick api.songkick.com answered 401 "Invalid or missing
 *   apikey".
 * - Setlist.fm api.setlist.fm answered 403 without an x-api-key
 *   header; keys are free after registration. It mostly lists past
 *   setlists, so only future-dated entries count as concerts here.
 *
 * So [ConcertRepo] takes optional keys (all empty by default),
 * tries each configured source, and returns an empty list when
 * nothing is configured or nothing is found. [ConcertInfoSection]
 * then renders nothing at all — the artist page simply has no
 * concert section, no error, no empty box. Supplying any one key
 * (constructor arguments, e.g. from Settings later) lights the
 * feature up with no other code change. No key is bundled or
 * borrowed from another app.
 *
 * Optionally ([ConcertInfoSection] showFallbackLinks = true) the
 * empty state instead shows "find concerts" links opening the
 * artist search on Bandsintown / Songkick / Setlist.fm in the
 * browser (those pages answered 403/200/202 to a plain probe —
 * 403/202 are their bot walls for non-browser clients; they are
 * normal web pages in a real browser).
 */

data class ConcertEvent(
    val title: String,
    val venue: String,
    val city: String,
    val country: String,
    /** Epoch millis when parseable, else null. */
    val startsAtMs: Long?,
    /** Human date as shown in the UI, e.g. "Sat, 14 Mar 2027". */
    val dateLabel: String,
    /** Ticket / event page, https only. */
    val url: String?,
    /** "Bandsintown", "Songkick" or "Setlist.fm". */
    val source: String,
)

class ConcertRepo(
    private val bandsintownAppId: String = "",
    private val songkickApiKey: String = "",
    private val setlistFmApiKey: String = "",
) {
    private val http = OkHttpClient.Builder().dns(DohDns)
        .connectTimeout(10, TimeUnit.SECONDS)
        // Setlist.fm took ~14 s to answer a probe; give it room.
        .readTimeout(20, TimeUnit.SECONDS)
        .build()
    private val json = Json { ignoreUnknownKeys = true }

    // Per-process cache: artist pages are revisited often, concert
    // listings change slowly. Keyed by lower-cased artist name.
    private val cache = mutableMapOf<String, Pair<Long, List<ConcertEvent>>>()

    val isConfigured: Boolean
        get() = bandsintownAppId.isNotBlank() ||
            songkickApiKey.isNotBlank() ||
            setlistFmApiKey.isNotBlank()

    /**
     * Upcoming concerts for [artistName], soonest first, at most
     * [limit]. Empty when unconfigured, unknown, or offline; never
     * throws (except coroutine cancellation).
     */
    suspend fun upcomingEvents(
        artistName: String,
        limit: Int = 5,
    ): List<ConcertEvent> {
        val artist = artistName.trim()
        if (artist.isBlank() || !isConfigured) return emptyList()
        val cacheKey = artist.lowercase()
        cache[cacheKey]?.let { (fetchedAt, events) ->
            if (System.currentTimeMillis() - fetchedAt < CACHE_TTL_MS) {
                return events.take(limit)
            }
        }
        val events = withContext(Dispatchers.IO) {
            val found = mutableListOf<ConcertEvent>()
            if (bandsintownAppId.isNotBlank()) {
                found += runCatching { bandsintown(artist) }
                    .getOrDefault(emptyList())
            }
            if (found.isEmpty() && songkickApiKey.isNotBlank()) {
                found += runCatching { songkick(artist) }
                    .getOrDefault(emptyList())
            }
            if (found.isEmpty() && setlistFmApiKey.isNotBlank()) {
                found += runCatching { setlistFm(artist) }
                    .getOrDefault(emptyList())
            }
            val now = System.currentTimeMillis()
            found
                .filter { it.startsAtMs == null || it.startsAtMs >= now - DAY_MS }
                .distinctBy { (it.startsAtMs ?: 0L) to it.venue.lowercase() }
                .sortedBy { it.startsAtMs ?: Long.MAX_VALUE }
        }
        cache[cacheKey] = System.currentTimeMillis() to events
        return events.take(limit)
    }

    // ---- Bandsintown -----------------------------------------------------

    private fun bandsintown(artist: String): List<ConcertEvent> {
        val url = "https://rest.bandsintown.com/artists".toHttpUrl()
            .newBuilder()
            .addPathSegment(artist)
            .addPathSegment("events")
            .addQueryParameter("app_id", bandsintownAppId)
            .addQueryParameter("date", "upcoming")
            .build()
        val body = getBody(url.toString()) ?: return emptyList()
        val rows = json.parseToJsonElement(body) as? JsonArray
            ?: return emptyList()
        return rows.mapNotNull { element ->
            val row = element as? JsonObject ?: return@mapNotNull null
            val venue = row["venue"] as? JsonObject
            val startsAt = parseIsoDate(row.str("datetime"))
            ConcertEvent(
                title = row.str("title")
                    ?: venue?.str("name")
                    ?: "Live",
                venue = venue?.str("name").orEmpty(),
                city = venue?.str("city").orEmpty(),
                country = venue?.str("country").orEmpty(),
                startsAtMs = startsAt,
                dateLabel = dateLabel(startsAt, row.str("datetime")),
                url = httpsUrl(row.str("url")),
                source = "Bandsintown",
            )
        }
    }

    // ---- Songkick --------------------------------------------------------

    private fun songkick(artist: String): List<ConcertEvent> {
        val searchUrl = "https://api.songkick.com/api/3.0/search/artists.json"
            .toHttpUrl().newBuilder()
            .addQueryParameter("query", artist)
            .addQueryParameter("apikey", songkickApiKey)
            .build()
        val searchBody = getBody(searchUrl.toString()) ?: return emptyList()
        val artists = (((json.parseToJsonElement(searchBody) as? JsonObject)
            ?.get("resultsPage") as? JsonObject)
            ?.get("results") as? JsonObject)
            ?.get("artist") as? JsonArray ?: return emptyList()
        val artistId = artists.firstNotNullOfOrNull { element ->
            val row = element as? JsonObject ?: return@firstNotNullOfOrNull null
            if (!row.str("displayName").equals(artist, ignoreCase = true)) {
                return@firstNotNullOfOrNull null
            }
            (row["id"] as? JsonPrimitive)?.contentOrNull
        } ?: return emptyList()

        val calendarUrl =
            "https://api.songkick.com/api/3.0/artists/$artistId/calendar.json"
                .toHttpUrl().newBuilder()
                .addQueryParameter("apikey", songkickApiKey)
                .build()
        val body = getBody(calendarUrl.toString()) ?: return emptyList()
        val events = (((json.parseToJsonElement(body) as? JsonObject)
            ?.get("resultsPage") as? JsonObject)
            ?.get("results") as? JsonObject)
            ?.get("event") as? JsonArray ?: return emptyList()
        return events.mapNotNull { element ->
            val row = element as? JsonObject ?: return@mapNotNull null
            val venue = row["venue"] as? JsonObject
            val location = row["location"] as? JsonObject
            val start = row["start"] as? JsonObject
            val startsAt = parseIsoDate(
                start?.str("datetime") ?: start?.str("date"),
            )
            ConcertEvent(
                title = row.str("displayName") ?: "Live",
                venue = venue?.str("displayName").orEmpty(),
                city = location?.str("city").orEmpty(),
                country = "",
                startsAtMs = startsAt,
                dateLabel = dateLabel(startsAt, start?.str("date")),
                url = httpsUrl(row.str("uri")),
                source = "Songkick",
            )
        }
    }

    // ---- Setlist.fm ------------------------------------------------------

    private fun setlistFm(artist: String): List<ConcertEvent> {
        val url = "https://api.setlist.fm/rest/1.0/search/setlists"
            .toHttpUrl().newBuilder()
            .addQueryParameter("artistName", artist)
            .addQueryParameter("p", "1")
            .build()
        val body = getBody(
            url.toString(),
            headers = mapOf(
                "x-api-key" to setlistFmApiKey,
                "Accept" to "application/json",
            ),
        ) ?: return emptyList()
        val rows = (json.parseToJsonElement(body) as? JsonObject)
            ?.get("setlist") as? JsonArray ?: return emptyList()
        return rows.mapNotNull { element ->
            val row = element as? JsonObject ?: return@mapNotNull null
            // Setlist.fm dates are dd-MM-yyyy and mostly in the past;
            // the caller's future filter drops the history.
            val startsAt = runCatching {
                SimpleDateFormat("dd-MM-yyyy", Locale.ENGLISH)
                    .parse(row.str("eventDate").orEmpty())?.time
            }.getOrNull()
            val venue = row["venue"] as? JsonObject
            val city = venue?.get("city") as? JsonObject
            val country = city?.get("country") as? JsonObject
            ConcertEvent(
                title = venue?.str("name") ?: "Live",
                venue = venue?.str("name").orEmpty(),
                city = city?.str("name").orEmpty(),
                country = country?.str("name").orEmpty(),
                startsAtMs = startsAt,
                dateLabel = dateLabel(startsAt, row.str("eventDate")),
                url = httpsUrl(row.str("url")),
                source = "Setlist.fm",
            )
        }
    }

    // ---- Helpers -----------------------------------------------------------

    private fun getBody(
        url: String,
        headers: Map<String, String> = emptyMap(),
    ): String? {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .apply { headers.forEach { (name, value) -> header(name, value) } }
            .build()
        http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return null
            return response.body?.string()
        }
    }

    private fun JsonObject.str(key: String): String? =
        (this[key] as? JsonPrimitive)?.contentOrNull
            ?.takeIf { it.isNotBlank() }

    private fun httpsUrl(raw: String?): String? =
        raw?.trim()?.takeIf { it.startsWith("https://") }

    private fun parseIsoDate(raw: String?): Long? {
        if (raw.isNullOrBlank()) return null
        val patterns = listOf(
            "yyyy-MM-dd'T'HH:mm:ss",
            "yyyy-MM-dd'T'HH:mm:ssXXX",
            "yyyy-MM-dd",
        )
        for (pattern in patterns) {
            val parsed = runCatching {
                SimpleDateFormat(pattern, Locale.ENGLISH).parse(raw)?.time
            }.getOrNull()
            if (parsed != null) return parsed
        }
        return null
    }

    private fun dateLabel(startsAtMs: Long?, fallback: String?): String =
        if (startsAtMs != null) {
            SimpleDateFormat("EEE, d MMM yyyy", Locale.ENGLISH)
                .format(java.util.Date(startsAtMs))
        } else {
            fallback?.take(10).orEmpty()
        }

    private companion object {
        const val CACHE_TTL_MS = 6 * 60 * 60 * 1000L
        const val DAY_MS = 24 * 60 * 60 * 1000L
        val USER_AGENT =
            "Shirabe/${com.sahalikhon.shirabe.BuildConfig.VERSION_NAME} " +
                "(https://github.com/saha-likhon/shirabe)"
    }
}

/** Browser search pages for the fallback links. */
fun concertSearchLinks(artistName: String): List<Pair<String, String>> {
    val query = Uri.encode(artistName.trim())
    return listOf(
        "Bandsintown" to "https://www.bandsintown.com/search?query=$query",
        "Songkick" to "https://www.songkick.com/search?query=$query",
        "Setlist.fm" to "https://www.setlist.fm/search?query=$query",
    )
}

/**
 * Artist-page concert section. Renders nothing while loading and
 * nothing at all when there are no events (the common case until a
 * concert API key is configured), unless [showFallbackLinks] asks
 * for browser search links instead.
 */
@Composable
fun ConcertInfoSection(
    artistName: String,
    modifier: Modifier = Modifier,
    repo: ConcertRepo = remember { ConcertRepo() },
    showFallbackLinks: Boolean = false,
    limit: Int = 5,
) {
    val context = LocalContext.current
    var events by remember(artistName) {
        mutableStateOf<List<ConcertEvent>?>(null)
    }

    LaunchedEffect(artistName, repo) {
        events = runCatching { repo.upcomingEvents(artistName, limit) }
            .getOrDefault(emptyList())
    }

    val loaded = events ?: return
    if (loaded.isEmpty() && !showFallbackLinks) return

    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                Icons.Filled.Event,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
            )
            Text(
                if (loaded.isEmpty()) "Find concerts"
                else "Upcoming concerts",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
        }
        Spacer(Modifier.height(10.dp))
        if (loaded.isEmpty()) {
            Text(
                if (repo.isConfigured) {
                    "No upcoming concerts found for $artistName. " +
                        "You can also check:"
                } else {
                    // Honest: nothing was searched. Listings need a
                    // user-supplied Bandsintown app ID (Settings >
                    // Playback & downloads); links work without one.
                    "Concert listings are not set up yet, so Shirabe " +
                        "has not searched. Add a Bandsintown app ID " +
                        "in Settings, or search in your browser:"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(6.dp))
            concertSearchLinks(artistName).forEach { (name, url) ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable { openConcertUrl(context, url) }
                        .padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(name, style = MaterialTheme.typography.bodyLarge)
                    Icon(
                        Icons.Filled.OpenInNew,
                        contentDescription = "Open $name",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                loaded.forEach { event ->
                    Card(
                        Modifier
                            .fillMaxWidth()
                            .then(
                                if (event.url != null) {
                                    Modifier.clickable {
                                        openConcertUrl(context, event.url)
                                    }
                                } else {
                                    Modifier
                                },
                            ),
                    ) {
                        Column(Modifier.padding(14.dp)) {
                            Text(
                                event.dateLabel,
                                color = MaterialTheme.colorScheme.primary,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                event.title,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                            val place = listOf(event.venue, event.city, event.country)
                                .filter { it.isNotBlank() }
                                .distinct()
                                .joinToString(", ")
                            if (place.isNotBlank()) {
                                Text(
                                    place,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme
                                        .onSurfaceVariant,
                                )
                            }
                            Text(
                                "via ${event.source}" +
                                    if (event.url != null) " · tap for tickets" else "",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme
                                    .onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun openConcertUrl(context: Context, url: String) {
    runCatching {
        context.startActivity(
            Intent(Intent.ACTION_VIEW, Uri.parse(url))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }
}
