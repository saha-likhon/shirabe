package app.bbmplay.data

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.util.Locale
import java.util.UUID

/** Anonymous usage stats, exactly the normal version's format. Best-effort: never affects playback. */
object Stats {
    const val ENDPOINT = "https://shirabe-stats.sahalikhon-official.workers.dev/v1/events"
    @Volatile var appVersion: String = ""
    @Volatile var osVersion: String = ""
    private val scope = CoroutineScope(Dispatchers.IO)

    fun send(library: Library, t: Track, listenedSec: Int, startedAt: Long) {
        // Tests set this (both Gradle test tasks do): a test run must never
        // post to the live endpoint, whatever the settings say. On 2 Jan 2027
        // the desktop screenshot test flooded the dashboard with fake users.
        if (System.getProperty("shirabe.stats.disabled") == "true") return
        val s = library.data.value.settings
        if (!s.anonymousStats) return
        scope.launch {
            runCatching {
                var installId = library.data.value.settings.statsInstallId
                if (installId.isBlank()) { installId = UUID.randomUUID().toString(); library.settings { it.copy(statsInstallId = installId) } }
                val country = (library.data.value.settings.region ?: Locale.getDefault().country.ifBlank { "ZZ" }).let { if (it == "IN") "BD" else it }
                val body = buildJsonObject {
                    put("installId", installId); put("userName", s.partyName.take(24)); put("appVersion", appVersion)
                    put("androidVersion", osVersion); put("country", country)
                    put("events", buildJsonArray { add(buildJsonObject {
                        put("eventUuid", UUID.randomUUID().toString())
                        put("songId", if (t.source == Source.YouTube) t.id else "local")
                        put("title", t.title); put("artist", t.artist)
                        put("startedAt", startedAt); put("listenedSec", listenedSec)
                    }) })
                }.toString()
                Net.text(ENDPOINT, body = body, tries = 1)
            }
        }
    }
}
