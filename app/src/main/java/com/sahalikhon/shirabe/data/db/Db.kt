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
import androidx.room.Update
import com.sahalikhon.shirabe.data.Song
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
    val lastPlayedAt: Long = 0,
    val playCount: Int = 0,
    val downloadPath: String? = null,
    val downloadedAt: Long = 0,
) {
    fun toSong() = Song(id, title, artist, artistId, album, albumId, durationSec, artworkUrl)

    companion object {
        fun from(song: Song) = SongEntity(
            id = song.id, title = song.title, artist = song.artist,
            artistId = song.artistId, album = song.album, albumId = song.albumId,
            durationSec = song.durationSec, artworkUrl = song.artworkUrl,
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
    ],
    version = 1,
    exportSchema = false,
)
abstract class ShirabeDb : RoomDatabase() {
    abstract fun dao(): ShirabeDao

    companion object {
        @Volatile private var instance: ShirabeDb? = null

        fun get(context: Context): ShirabeDb = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(
                context.applicationContext, ShirabeDb::class.java, "shirabe.db",
            ).fallbackToDestructiveMigration().build().also { instance = it }
        }
    }
}
