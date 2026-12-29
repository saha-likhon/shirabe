package com.sahalikhon.shirabe.data

import android.content.Context
import android.os.Build
import androidx.room.withTransaction
import com.sahalikhon.shirabe.BuildConfig
import com.sahalikhon.shirabe.data.db.PlayEventEntity
import com.sahalikhon.shirabe.data.db.ShirabeDb
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * Anonymous usage stats.
 *
 * On by default, clearly disclosed in Settings (not onboarding,
 * per Saha), and can be turned off anytime. FULLY honest
 * payload, per play event: a random install ID generated on this
 * device (resettable in Settings), a random per-event UUID (retry
 * idempotency), the song ID (YouTube video ID, or the literal marker
 * "local" for device songs), the song title and artist — including
 * for songs stored on this phone — the exact start time (startedAt,
 * epoch ms), and listened seconds. Per request also: app version,
 * Android version, and country from SIM/network/timezone (never GPS;
 * locale last, unknown = ZZ — en_GB locales misreported users as UK).
 * Never name, email, phone or hardware identifiers. Turning the
 * toggle off (or resetting the ID) purges the queued unsent events,
 * and plays while it is off are marked never-send at record time, so
 * off-period listening is never uploaded later.
 *
 * Sending is batched and throttled, queued in the local play_events
 * table while offline, and dropped after repeated failures. It must
 * never affect playback: every path here is best-effort.
 */
object StatsConfig {
    /** Single place to change when the Worker domain changes. */
    const val STATS_ENDPOINT = "https://shirabe-stats.sahalikhon-official.workers.dev"
}

class StatsSender(context: Context) {

    private val appContext = context.applicationContext
    private val settings = Settings(appContext)
    private val dao = ShirabeDb.get(appContext).dao()
    private val http = OkHttpClient.Builder().dns(DohDns)
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    /**
     * One-time local seeding: summarise pre-stats play counts into
     * seeded rows so Your Stats does not start from zero. Seeded rows
     * are marked sent and are never uploaded (listening time is an
     * estimate: playCount x duration).
     */
    suspend fun seedIfNeeded() {
        sendMutex.withLock {
        runCatching {
            if (settings.current().statsSeeded) return
            val db = ShirabeDb.get(appContext)
            // One transaction: a crash mid-seed cannot leave a partial
            // seed that the count check would then treat as complete.
            db.withTransaction {
            if (dao.playEventCount() > 0) return@withTransaction
            dao.songsWithPlayCount().forEach { song ->
                dao.insertPlayEvent(
                    PlayEventEntity(
                        songId = song.id,
                        title = song.title,
                        artist = song.artist,
                        startedAt = if (song.lastPlayedAt > 0) {
                            song.lastPlayedAt
                        } else {
                            System.currentTimeMillis()
                        },
                        listenedSec = song.playCount *
                            song.durationSec.coerceAtLeast(0),
                        plays = song.playCount,
                        finalized = true,
                        sent = true,
                        seeded = true,
                    ),
                )
            }
            }
            settings.setStatsSeeded(true)
        }
        }
    }

    /** Toggle-off / ID-reset: queued events must never upload. */
    suspend fun purgeQueue() {
        sendMutex.withLock {
            runCatching { dao.purgeUnsentPlayEvents() }
        }
    }

    /** Reset the install ID and purge the queue under the old ID. */
    suspend fun resetInstallId() {
        sendMutex.withLock {
            runCatching {
                dao.purgeUnsentPlayEvents()
                settings.setStatsInstallId("")
            }
        }
    }

    /**
     * Send queued events if the toggle is on and the throttle window
     * has passed (app start / hourly while the service lives).
     * [force] skips the throttle, never the toggle.
     */
    suspend fun maybeSend(force: Boolean = false) {
        // One sender at a time across every StatsSender instance
        // (ViewModel + service), so batches cannot double-send.
        sendMutex.withLock { maybeSendLocked(force) }
    }

    private suspend fun maybeSendLocked(force: Boolean) {
        try {
            val prefs = settings.current()
            if (!prefs.anonymousStats) return
            val now = System.currentTimeMillis()
            if (!force && now - prefs.statsLastSentMs < THROTTLE_MS) return

            // Rows from before event UUIDs existed get one now, and it
            // is persisted before sending so retries reuse it.
            val events = dao.unsentPlayEvents(BATCH_LIMIT).map { event ->
                if (event.eventUuid.isNotBlank()) {
                    event
                } else {
                    val uuid = UUID.randomUUID().toString()
                    dao.setPlayEventUuid(event.id, uuid)
                    event.copy(eventUuid = uuid)
                }
            }
            if (events.isEmpty()) return // do not start throttle on empty queue

            var installId = prefs.statsInstallId
            if (installId.isBlank()) {
                installId = UUID.randomUUID().toString()
                settings.setStatsInstallId(installId)
            }

            val payload = buildJsonObject {
                put("installId", installId)
                put("appVersion", appVersion())
                put("androidVersion", Build.VERSION.RELEASE ?: "")
                put(
                    "country",
                    Region.current(appContext),
                )
                put(
                    "events",
                    buildJsonArray {
                        events.forEach { event ->
                            add(
                                buildJsonObject {
                                    put("eventUuid", event.eventUuid)
                                    // Local ids are MediaStore ids:
                                    // meaningless off-device, send a
                                    // generic marker instead.
                                    put(
                                        "songId",
                                        if (event.songId.startsWith("local:")) {
                                            "local"
                                        } else {
                                            event.songId
                                        },
                                    )
                                    put("title", event.title.take(200))
                                    put("artist", event.artist.take(200))
                                    put("startedAt", event.startedAt)
                                    put(
                                        "listenedSec",
                                        event.listenedSec.coerceIn(0, 86_400),
                                    )
                                },
                            )
                        }
                    },
                )
            }.toString()

            val request = Request.Builder()
                .url("${StatsConfig.STATS_ENDPOINT}/v1/events")
                .post(payload.toRequestBody(JSON_MEDIA))
                .build()
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    http.newCall(request).execute().use { it.isSuccessful }
                }.getOrDefault(false)
            }
            val ids = events.map { it.id }
            if (ok) {
                dao.markPlayEventsSent(ids)
                settings.setStatsLastSentMs(now)
            } else {
                // Offline / server down: keep queued, count the
                // attempt, give up after MAX_ATTEMPTS so a dead
                // endpoint cannot grow the queue forever.
                dao.bumpPlayEventAttempts(ids)
                dao.dropStalePlayEvents(MAX_ATTEMPTS)
                settings.setStatsLastSentMs(now)
            }
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            // Best-effort only; stats must never break the app.
        }
    }

    private fun appVersion(): String = BuildConfig.VERSION_NAME

    private companion object {
        /** Shared by all instances: send/purge/seed are serialized. */
        val sendMutex = Mutex()
        val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()
        const val BATCH_LIMIT = 200
        const val MAX_ATTEMPTS = 5
        const val THROTTLE_MS = 0L // instant: send as soon as a play is recorded
    }
}
