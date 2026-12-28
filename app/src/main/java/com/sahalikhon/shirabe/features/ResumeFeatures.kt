package com.sahalikhon.shirabe.features

import android.content.Context
import org.json.JSONObject

/**
 * Item 25: resume position for long songs.
 *
 * When enabled (Settings > Playback, default ON), songs longer than
 * [LONG_SONG_MS] (10 minutes — podcasts, mixes, long recordings)
 * remember where playback stopped and restart from there next time
 * they are explicitly played. Short songs always start at the
 * beginning, and turning the toggle off stops both saving and
 * restoring (stored entries are kept, so turning it back on resumes
 * where things left off).
 *
 * Positions live in a small JSON object in SharedPreferences, capped
 * at [MAX_ENTRIES] songs (oldest evicted). An entry is cleared when
 * playback reaches the last [END_MARGIN_MS] or is still inside the
 * first [MIN_RESUME_MS], so a finished or barely-started song never
 * "resumes" into its own ending or opening seconds. All calls are
 * cheap and synchronous (apply() writes async); no API above 24.
 */
object ResumePositions {

    /** Only songs longer than this get a saved position. */
    const val LONG_SONG_MS = 10L * 60L * 1_000L

    /** Below this, a position is not worth resuming. */
    const val MIN_RESUME_MS = 10_000L

    /** Inside this distance of the end, the song counts as finished. */
    const val END_MARGIN_MS = 30_000L

    private const val MAX_ENTRIES = 200
    private const val PREFS_NAME = "shirabe_resume_positions"
    private const val KEY_ENTRIES = "entries_json"

    private val lock = Any()

    private data class Entry(
        val positionMs: Long,
        val durationMs: Long,
        val updatedAtMs: Long,
    )

    /**
     * Record [positionMs] for [songId]. No-op when disabled, the song
     * is not long, or the duration is unknown. Near-start and
     * near-end positions clear any stored entry instead.
     */
    fun save(
        context: Context,
        songId: String,
        positionMs: Long,
        durationMs: Long,
        enabled: Boolean,
    ) {
        if (!enabled || songId.isBlank() || durationMs <= LONG_SONG_MS) return
        synchronized(lock) {
            val entries = load(context)
            if (positionMs < MIN_RESUME_MS ||
                positionMs > durationMs - END_MARGIN_MS
            ) {
                if (entries.remove(songId) != null) store(context, entries)
                return
            }
            entries[songId] = Entry(
                positionMs = positionMs,
                durationMs = durationMs,
                updatedAtMs = System.currentTimeMillis(),
            )
            // Evict oldest first so the store stays bounded.
            while (entries.size > MAX_ENTRIES) {
                val oldest = entries.minByOrNull { it.value.updatedAtMs }?.key
                    ?: break
                entries.remove(oldest)
            }
            store(context, entries)
        }
    }

    /** Forget any saved position for [songId] (e.g. it finished). */
    fun clear(context: Context, songId: String) {
        if (songId.isBlank()) return
        synchronized(lock) {
            val entries = load(context)
            if (entries.remove(songId) != null) store(context, entries)
        }
    }

    /**
     * Position to start [songId] at, or 0 for the beginning.
     * [knownDurationMs] is the caller's duration (0 when unknown, in
     * which case the duration stored with the entry is used).
     */
    fun restoreMs(
        context: Context,
        songId: String,
        knownDurationMs: Long,
        enabled: Boolean,
    ): Long {
        if (!enabled || songId.isBlank()) return 0L
        val entry = synchronized(lock) { load(context)[songId] } ?: return 0L
        val durationMs = if (knownDurationMs > 0L) knownDurationMs
        else entry.durationMs
        if (durationMs <= LONG_SONG_MS) return 0L
        if (entry.positionMs < MIN_RESUME_MS ||
            entry.positionMs > durationMs - END_MARGIN_MS
        ) {
            return 0L
        }
        return entry.positionMs
    }

    private fun load(context: Context): MutableMap<String, Entry> {
        val raw = context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_ENTRIES, null)
            ?: return mutableMapOf()
        val entries = mutableMapOf<String, Entry>()
        runCatching {
            val root = JSONObject(raw)
            val keys = root.keys()
            while (keys.hasNext()) {
                val id = keys.next()
                val obj = root.optJSONObject(id) ?: continue
                val position = obj.optLong("p", 0L)
                val duration = obj.optLong("d", 0L)
                if (position > 0L && duration > 0L) {
                    entries[id] = Entry(position, duration, obj.optLong("at", 0L))
                }
            }
        }
        // Corrupt JSON simply means no saved positions.
        return entries
    }

    private fun store(context: Context, entries: Map<String, Entry>) {
        val root = JSONObject()
        for ((id, entry) in entries) {
            root.put(
                id,
                JSONObject()
                    .put("p", entry.positionMs)
                    .put("d", entry.durationMs)
                    .put("at", entry.updatedAtMs),
            )
        }
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_ENTRIES, root.toString())
            .apply()
    }
}
