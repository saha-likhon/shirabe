package com.sahalikhon.shirabe.data.db

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.room.Update
import com.sahalikhon.shirabe.data.Song
import java.util.UUID
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "songs")
data class SongEntity(
    @PrimaryKey val id: String,
    val title: String,
    val artist: String,
    val artistId: String?,
    val album: String?,
    val albumId: String?,
    val durationSec: Int,
    val artworkUrl: String?,
    val liked: Boolean = false,
    val likedAt: Long = 0,
    /** "online" | "offline" | "" — which tab's Favorites owns it. */
    val favoriteScope: String = "",
    val lastPlayedAt: Long = 0,
    val playCount: Int = 0,
    val downloadPath: String? = null,
    val downloadedAt: Long = 0,
) {
    fun toSong() = Song(
        id, title, artist, artistId, album, albumId, durationSec,
        artworkUrl,
        fileName = downloadPath?.substringAfterLast('/'),
        dateAddedSec = maxOf(downloadedAt, likedAt, lastPlayedAt) / 1000,
    )

    companion object {
        fun from(song: Song) = SongEntity(
            id = song.id, title = song.title, artist = song.artist,
            artistId = song.artistId, album = song.album, albumId = song.albumId,
            durationSec = song.durationSec,
            // Subsonic cover URLs carry an auth token: never persist.
            artworkUrl = song.artworkUrl?.takeUnless {
                song.id.startsWith(Song.SUBSONIC_ID_PREFIX)
            },
        )
    }
}

@Entity(tableName = "playlists")
data class PlaylistEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val description: String = "",
    val createdAt: Long = System.currentTimeMillis(),
)

@Entity(tableName = "playlist_songs", primaryKeys = ["playlistId", "songId"])
data class PlaylistSongEntity(
    val playlistId: Long,
    val songId: String,
    val position: Int,
)

@Entity(tableName = "saved_albums")
data class SavedAlbumEntity(
    @PrimaryKey val id: String,
    val title: String,
    val artist: String,
    val year: String?,
    val artworkUrl: String?,
    val savedAt: Long = System.currentTimeMillis(),
)

@Entity(tableName = "followed_artists")
data class FollowedArtistEntity(
    @PrimaryKey val id: String,
    val name: String,
    val artworkUrl: String?,
    val followedAt: Long = System.currentTimeMillis(),
)

@Entity(tableName = "lyrics_cache")
data class LyricsEntity(
    @PrimaryKey val songId: String,
    val syncedJson: String,
    val plain: String?,
    val fetchedAt: Long = System.currentTimeMillis(),
)

/**
 * One play of one song, for Your Stats (local) and the anonymous
 * stats sender. [plays] is 1 for real plays; seeded rows summarising
 * pre-stats history carry the old playCount and are never sent
 * ([seeded] = true, [sent] = true). A row is inserted as a checkpoint
 * after a few seconds of listening ([finalized] = false) and
 * finalized when the track changes/ends, so process death loses at
 * most the last few seconds, never whole plays.
 */
@Entity(tableName = "play_events")
data class PlayEventEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val songId: String,
    val title: String,
    val artist: String,
    val startedAt: Long,
    val listenedSec: Int = 0,
    val plays: Int = 1,
    val finalized: Boolean = false,
    val sent: Boolean = false,
    val seeded: Boolean = false,
    val attempts: Int = 0,
    /** Client-generated idempotency key, sent with the event so a
     *  retried upload can never double-count on the server. */
    val eventUuid: String = UUID.randomUUID().toString(),
)

data class TopSongRow(
    val songId: String,
    val title: String,
    val artist: String,
    val plays: Int,
    val listenedSec: Long,
)

data class TopArtistRow(
    val artist: String,
    val plays: Int,
    val listenedSec: Long,
)

@Dao
interface ShirabeDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertSong(song: SongEntity)

    @Update
    suspend fun updateSong(song: SongEntity)

    @Query("SELECT * FROM songs WHERE id = :id")
    suspend fun song(id: String): SongEntity?

    @Query("SELECT * FROM songs WHERE id = :id")
    fun songFlow(id: String): Flow<SongEntity?>

    @Query("SELECT * FROM songs WHERE liked = 1 ORDER BY likedAt DESC")
    fun liked(): Flow<List<SongEntity>>

    @Query("SELECT * FROM songs WHERE liked = 1 AND favoriteScope = 'online' ORDER BY likedAt DESC")
    fun likedOnline(): Flow<List<SongEntity>>

    @Query("SELECT * FROM songs WHERE liked = 1 AND favoriteScope = 'offline' ORDER BY likedAt DESC")
    fun likedOffline(): Flow<List<SongEntity>>

    @Query("SELECT * FROM songs WHERE lastPlayedAt > 0 ORDER BY lastPlayedAt DESC LIMIT 100")
    fun history(): Flow<List<SongEntity>>

    @Query("SELECT * FROM songs WHERE downloadPath IS NOT NULL ORDER BY downloadedAt DESC")
    fun downloads(): Flow<List<SongEntity>>

    @Query("SELECT * FROM songs ORDER BY playCount DESC LIMIT 50")
    fun mostPlayed(): Flow<List<SongEntity>>

    @Insert
    suspend fun insertPlaylist(playlist: PlaylistEntity): Long

    @Update
    suspend fun updatePlaylist(playlist: PlaylistEntity)

    @Query("DELETE FROM playlists WHERE id = :id")
    suspend fun deletePlaylist(id: Long)

    @Query("DELETE FROM playlist_songs WHERE playlistId = :id")
    suspend fun clearPlaylistSongs(id: Long)

    @Query("SELECT * FROM playlists ORDER BY createdAt DESC")
    fun playlists(): Flow<List<PlaylistEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPlaylistSong(item: PlaylistSongEntity)

    @Query("DELETE FROM playlist_songs WHERE playlistId = :playlistId AND songId = :songId")
    suspend fun removePlaylistSong(playlistId: Long, songId: String)

    @Query(
        "SELECT s.* FROM songs s INNER JOIN playlist_songs ps ON s.id = ps.songId " +
            "WHERE ps.playlistId = :playlistId ORDER BY ps.position ASC",
    )
    fun playlistSongs(playlistId: Long): Flow<List<SongEntity>>

    @Query("SELECT COUNT(*) FROM playlist_songs WHERE playlistId = :playlistId")
    suspend fun playlistSize(playlistId: Long): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveAlbum(album: SavedAlbumEntity)

    @Query("DELETE FROM saved_albums WHERE id = :id")
    suspend fun unsaveAlbum(id: String)

    @Query("SELECT * FROM saved_albums ORDER BY savedAt DESC")
    fun savedAlbums(): Flow<List<SavedAlbumEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun followArtist(artist: FollowedArtistEntity)

    @Query("DELETE FROM followed_artists WHERE id = :id")
    suspend fun unfollowArtist(id: String)

    @Query("SELECT * FROM followed_artists ORDER BY followedAt DESC")
    fun followedArtists(): Flow<List<FollowedArtistEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun cacheLyrics(lyrics: LyricsEntity)

    @Query("SELECT * FROM lyrics_cache WHERE songId = :songId")
    suspend fun lyrics(songId: String): LyricsEntity?

    // ---- play events / stats ----

    @Insert
    suspend fun insertPlayEvent(event: PlayEventEntity): Long

    @Query("UPDATE play_events SET listenedSec = :listenedSec WHERE id = :id")
    suspend fun updatePlayEventListened(id: Long, listenedSec: Int)

    @Query(
        "UPDATE play_events SET listenedSec = :listenedSec, finalized = 1 " +
            "WHERE id = :id",
    )
    suspend fun finalizePlayEvent(id: Long, listenedSec: Int)

    @Query("DELETE FROM play_events WHERE id = :id")
    suspend fun deletePlayEvent(id: Long)

    @Query("SELECT COUNT(*) FROM play_events")
    suspend fun playEventCount(): Int

    @Query("SELECT COALESCE(SUM(plays), 0) FROM play_events")
    fun totalPlays(): Flow<Int>

    @Query("SELECT COALESCE(SUM(listenedSec), 0) FROM play_events")
    fun totalListenedSec(): Flow<Long>

    @Query("SELECT COALESCE(SUM(plays), 0) FROM play_events WHERE startedAt >= :since")
    fun playsSince(since: Long): Flow<Int>

    @Query(
        "SELECT COALESCE(SUM(listenedSec), 0) FROM play_events " +
            "WHERE startedAt >= :since",
    )
    fun listenedSince(since: Long): Flow<Long>

    @Query(
        "SELECT songId, title, artist, SUM(plays) AS plays, " +
            "SUM(listenedSec) AS listenedSec FROM play_events " +
            "GROUP BY songId ORDER BY plays DESC, listenedSec DESC LIMIT :limit",
    )
    fun topSongs(limit: Int): Flow<List<TopSongRow>>

    @Query(
        "SELECT artist, SUM(plays) AS plays, SUM(listenedSec) AS listenedSec " +
            "FROM play_events WHERE artist != '' GROUP BY artist " +
            "ORDER BY plays DESC, listenedSec DESC LIMIT :limit",
    )
    fun topArtists(limit: Int): Flow<List<TopArtistRow>>

    @Query(
        "SELECT * FROM play_events WHERE finalized = 1 AND sent = 0 " +
            "AND seeded = 0 ORDER BY startedAt ASC LIMIT :limit",
    )
    suspend fun unsentPlayEvents(limit: Int): List<PlayEventEntity>

    @Query("UPDATE play_events SET sent = 1 WHERE id IN (:ids)")
    suspend fun markPlayEventsSent(ids: List<Long>)

    @Query("UPDATE play_events SET attempts = attempts + 1 WHERE id IN (:ids)")
    suspend fun bumpPlayEventAttempts(ids: List<Long>)

    @Query("UPDATE play_events SET eventUuid = :uuid WHERE id = :id")
    suspend fun setPlayEventUuid(id: Long, uuid: String)

    /** Purge the upload queue (stats turned off / ID reset): rows stay
     *  for local Your Stats but are marked sent, so they never upload. */
    @Query("UPDATE play_events SET sent = 1 WHERE sent = 0 AND seeded = 0")
    suspend fun purgeUnsentPlayEvents()

    /** Give up on events the server keeps rejecting / never accepts. */
    @Query("UPDATE play_events SET sent = 1 WHERE sent = 0 AND attempts >= :maxAttempts")
    suspend fun dropStalePlayEvents(maxAttempts: Int)

    /** Songs with pre-stats play counts, for one-time local seeding. */
    @Query("SELECT * FROM songs WHERE playCount > 0")
    suspend fun songsWithPlayCount(): List<SongEntity>

    // Synchronous reads for Android Auto browsing (binder thread).
    @Query("SELECT * FROM songs WHERE liked = 1 ORDER BY likedAt DESC LIMIT 100")
    fun likedSync(): List<SongEntity>

    @Query("SELECT * FROM playlists ORDER BY createdAt DESC")
    fun playlistsSync(): List<PlaylistEntity>

    @Query(
        "SELECT s.* FROM songs s INNER JOIN playlist_songs ps ON s.id = ps.songId " +
            "WHERE ps.playlistId = :playlistId ORDER BY ps.position ASC",
    )
    fun playlistSongsSync(playlistId: Long): List<SongEntity>

    @Query("SELECT * FROM songs WHERE lastPlayedAt > 0 ORDER BY lastPlayedAt DESC LIMIT 100")
    fun historySync(): List<SongEntity>
}

@Database(
    entities = [
        SongEntity::class, PlaylistEntity::class, PlaylistSongEntity::class,
        SavedAlbumEntity::class, FollowedArtistEntity::class, LyricsEntity::class,
        PlayEventEntity::class,
    ],
    version = 4,
    exportSchema = false,
)
abstract class ShirabeDb : RoomDatabase() {
    abstract fun dao(): ShirabeDao

    companion object {
        @Volatile private var instance: ShirabeDb? = null

        fun get(context: Context): ShirabeDb = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(
                context.applicationContext, ShirabeDb::class.java, "shirabe.db",
            ).addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)
                // Destructive fallback only for unknown future paths;
                // 1 -> 2 above preserves library, likes and downloads.
                .fallbackToDestructiveMigration().build().also { instance = it }
        }
    }
}

/** v2: play_events for Your Stats + anonymous stats. Additive only. */
val MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `play_events` (" +
                "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`songId` TEXT NOT NULL, `title` TEXT NOT NULL, " +
                "`artist` TEXT NOT NULL, `startedAt` INTEGER NOT NULL, " +
                "`listenedSec` INTEGER NOT NULL, `plays` INTEGER NOT NULL, " +
                "`finalized` INTEGER NOT NULL, `sent` INTEGER NOT NULL, " +
                "`seeded` INTEGER NOT NULL, `attempts` INTEGER NOT NULL)",
        )
    }
}

/** v3: play_events.eventUuid idempotency key. Additive only. */
val MIGRATION_2_3 = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "ALTER TABLE `play_events` ADD COLUMN `eventUuid` " +
                "TEXT NOT NULL DEFAULT ''",
        )
    }
}

/** v4: favorite scope. Backfill mis-saved favorites, delete nothing:
 *  device/downloaded -> offline, everything else -> online. */
val MIGRATION_3_4 = object : Migration(3, 4) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "ALTER TABLE `songs` ADD COLUMN `favoriteScope` " +
                "TEXT NOT NULL DEFAULT ''",
        )
        db.execSQL(
            "UPDATE `songs` SET `favoriteScope` = 'offline' " +
                "WHERE `liked` = 1 AND (`id` LIKE 'local:%' " +
                "OR `downloadPath` IS NOT NULL)",
        )
        db.execSQL(
            "UPDATE `songs` SET `favoriteScope` = 'online' " +
                "WHERE `liked` = 1 AND `favoriteScope` = ''",
        )
    }
}
