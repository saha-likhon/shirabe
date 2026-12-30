package com.sahalikhon.shirabe.ui

import android.annotation.SuppressLint
import android.app.Application
import android.content.ComponentName
import android.net.Uri
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.datasource.HttpDataSource
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import com.sahalikhon.shirabe.data.AlbumItem
import com.sahalikhon.shirabe.data.HomeCleanup
import com.sahalikhon.shirabe.data.AlbumPage
import com.sahalikhon.shirabe.data.ArtistItem
import com.sahalikhon.shirabe.data.ArtistPage
import com.sahalikhon.shirabe.data.DeviceMusic
import com.sahalikhon.shirabe.data.DownloadManager
import com.sahalikhon.shirabe.data.JioSaavn
import com.sahalikhon.shirabe.data.LastFmScrobbler
import com.sahalikhon.shirabe.data.SongShare
import com.sahalikhon.shirabe.data.Lyrics
import com.sahalikhon.shirabe.data.MusicSourceChoice
import com.sahalikhon.shirabe.data.Repo
import com.sahalikhon.shirabe.data.SearchResults
import com.sahalikhon.shirabe.data.Settings
import com.sahalikhon.shirabe.data.Shelf
import com.sahalikhon.shirabe.data.Similar
import com.sahalikhon.shirabe.data.Song
import com.sahalikhon.shirabe.data.StatsSender
import com.sahalikhon.shirabe.data.httpsOnlyUrl
import com.sahalikhon.shirabe.BuildConfig
import com.sahalikhon.shirabe.data.innertube.OfflineException
import com.sahalikhon.shirabe.data.db.TopArtistRow
import com.sahalikhon.shirabe.data.db.TopSongRow
import com.sahalikhon.shirabe.data.UpdateCheck
import com.sahalikhon.shirabe.data.db.FollowedArtistEntity
import com.sahalikhon.shirabe.data.db.PlaylistEntity
import com.sahalikhon.shirabe.data.db.SavedAlbumEntity
import com.sahalikhon.shirabe.data.db.SongEntity
import com.sahalikhon.shirabe.data.innertube.StreamError
import com.sahalikhon.shirabe.data.innertube.StreamResult
import com.sahalikhon.shirabe.features.Bookmarks
import com.sahalikhon.shirabe.features.QueueHistory
import com.sahalikhon.shirabe.features.ResumePositions
import com.sahalikhon.shirabe.player.FloatingMiniPlayerService
import com.sahalikhon.shirabe.player.PlaybackService
import coil.Coil
import coil.request.ImageRequest
import java.io.File
import kotlin.math.pow
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** Top-level screens. Detail screens carry their id. */
sealed interface Screen {
    data object Home : Screen
    data object Search : Screen
    data object Library : Screen
    data object Playlists : Screen
    data class PlaylistDetail(val id: Long) : Screen
    /** Title/params ride along so the page shows the real name
     *  immediately (no generic "Album" while loading) and chart
     *  cards keep their browse params token. */
    data class AlbumDetail(
        val id: String,
        val title: String = "",
        val params: String? = null,
    ) : Screen
    data class ArtistDetail(
        val id: String,
        val name: String = "",
    ) : Screen
    data object NowPlaying : Screen
    data object Lyrics : Screen
    data object Equalizer : Screen
    data object Settings : Screen
    data object SignIn : Screen
    data object Downloads : Screen
    data object Stats : Screen
    data object Tools : Screen
}

// App-internal Media3 unstable API use; opt-in declared below, lint detector does not accept it.
@SuppressLint("UnsafeOptInUsageError")
@OptIn(androidx.media3.common.util.UnstableApi::class)
class AppViewModel(app: Application) : AndroidViewModel(app) {

    val repo: Repo = Repo(app)
    private val dao get() = repo.dao
    private val settings get() = repo.settings
    private val innerTube get() = repo.innerTube

    // ---- settings / navigation ----
    private val _prefs = MutableStateFlow(Settings.Prefs())
    val prefs: StateFlow<Settings.Prefs> = _prefs.asStateFlow()

    /** False until DataStore has emitted once (onboarding gate). */
    private val _prefsLoaded = MutableStateFlow(false)
    val prefsLoaded: StateFlow<Boolean> = _prefsLoaded.asStateFlow()

    private val _screen = MutableStateFlow<Screen>(Screen.Home)
    val screen: StateFlow<Screen> = _screen.asStateFlow()
    private val backStack = ArrayDeque<Screen>()
    private val _canGoBack = MutableStateFlow(false)
    val canGoBack: StateFlow<Boolean> = _canGoBack.asStateFlow()

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()
    fun clearMessage() { _message.value = null }
    private fun showMessage(text: String) { _message.value = text }
    /** Public message for screens (EQ import feedback etc.). */
    fun notify(text: String) { showMessage(text) }

    /** Stats toggle: turning off purges the queued unsent events. */
    fun setAnonymousStats(enabled: Boolean) {
        viewModelScope.launch {
            runCatching {
                settings.setAnonymousStats(enabled)
                if (!enabled) StatsSender(getApplication()).purgeQueue()
            }
        }
    }

    /** Reset install ID + purge queue recorded under the old ID. */
    fun resetStatsInstallId() {
        viewModelScope.launch {
            runCatching { StatsSender(getApplication()).resetInstallId() }
        }
    }

    /**
     * runCatching also catches CancellationException, which must never
     * be shown as an error (a superseded search once displayed
     * "Search failed: StandaloneCoroutine was cancelled" over good
     * results). Rethrow it so the cancelled job just stops.
     */
    private fun <T> Result<T>.onFailureNotCancelled(
        action: (Throwable) -> Unit,
    ): Result<T> = onFailure {
        if (it is CancellationException) throw it
        action(it)
    }

    fun go(to: Screen) {
        if (_screen.value != to) {
            backStack.addLast(_screen.value)
            _canGoBack.value = true
            _screen.value = to
        }
    }

    /** Bottom-nav / shortcut navigation: resets the back stack. */
    fun goRoot(to: Screen) {
        backStack.clear()
        _canGoBack.value = false
        _screen.value = to
    }

    fun back(): Boolean {
        val prev = backStack.removeLastOrNull() ?: return false
        _canGoBack.value = backStack.isNotEmpty()
        _screen.value = prev
        return true
    }

    /** Launcher-shortcut extra routing ("search" / "liked" / "downloads" / ...). */
    fun navigate(name: String?) {
        when (name?.lowercase()) {
            "search" -> goRoot(Screen.Search)
            "liked", "library" -> goRoot(Screen.Library)
            "downloads" -> goRoot(Screen.Downloads)
            "playlists" -> goRoot(Screen.Playlists)
            "settings" -> goRoot(Screen.Settings)
            "home" -> goRoot(Screen.Home)
            "nowplaying", "player" -> go(Screen.NowPlaying)
        }
    }

    // ---- home / search ----
    private val _homeShelves = MutableStateFlow<List<Shelf>>(emptyList())
    val homeShelves: StateFlow<List<Shelf>> = _homeShelves.asStateFlow()

    /** Home-specific loading (skeleton), separate from global [loading]. */
    private val _homeLoading = MutableStateFlow(true)
    val homeLoading: StateFlow<Boolean> = _homeLoading.asStateFlow()

    private val _searchResults = MutableStateFlow(SearchResults())
    val searchResults: StateFlow<SearchResults> = _searchResults.asStateFlow()

    private val _suggestions = MutableStateFlow<List<String>>(emptyList())
    val suggestions: StateFlow<List<String>> = _suggestions.asStateFlow()

    private val _loading = MutableStateFlow(false)
    val loading: StateFlow<Boolean> = _loading.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    private val _albumPage = MutableStateFlow<AlbumPage?>(null)
    val albumPage: StateFlow<AlbumPage?> = _albumPage.asStateFlow()

    private val _artistPage = MutableStateFlow<ArtistPage?>(null)
    val artistPage: StateFlow<ArtistPage?> = _artistPage.asStateFlow()

    // Per-screen loading/error: one screen's spinner or failure must
    // never appear on (or clear) another screen.
    private val _homeError = MutableStateFlow<String?>(null)
    val homeError: StateFlow<String?> = _homeError.asStateFlow()
    private val _searchLoading = MutableStateFlow(false)
    val searchLoading: StateFlow<Boolean> = _searchLoading.asStateFlow()
    private val _searchError = MutableStateFlow<String?>(null)
    val searchError: StateFlow<String?> = _searchError.asStateFlow()
    /** Query the current results belong to (empty-state labelling). */
    private val _searchedQuery = MutableStateFlow("")
    val searchedQuery: StateFlow<String> = _searchedQuery.asStateFlow()
    private val _albumLoading = MutableStateFlow(false)
    val albumLoading: StateFlow<Boolean> = _albumLoading.asStateFlow()
    private val _albumError = MutableStateFlow<String?>(null)
    val albumError: StateFlow<String?> = _albumError.asStateFlow()
    private val _artistLoading = MutableStateFlow(false)
    val artistLoading: StateFlow<Boolean> = _artistLoading.asStateFlow()
    private val _artistError = MutableStateFlow<String?>(null)
    val artistError: StateFlow<String?> = _artistError.asStateFlow()

    private fun loadErrorMessage(error: Throwable, what: String): String =
        if (error is OfflineException) {
            "You're offline — check your connection and retry"
        } else {
            "Could not load $what: ${error.message}"
        }

    private var homeJob: Job? = null
    private var homeGeneration = 0

    /** Guarded: a second call while one is running is a no-op
     *  (refresh button / sign-in / init cannot stack loads), and a
     *  superseded load never writes state. */
    fun loadHome(force: Boolean = false) {
        if (homeJob?.isActive == true && !force) return
        homeJob?.cancel()
        val generation = ++homeGeneration
        homeJob = viewModelScope.launch {
            _homeLoading.value = true
            // Cached shelves first: instant render, no empty-state flash.
            if (_homeShelves.value.isEmpty()) {
                val cached = runCatching { repo.homeCache.load() }
                    .getOrDefault(emptyList())
                if (generation != homeGeneration) return@launch
                if (cached.isNotEmpty()) {
                    _homeShelves.value = HomeCleanup.clean(cached)
                    cache(HomeCleanup.clean(cached).flatMap { it.songs })
                }
            }
            // Personalised Home seeds from local history/likes.
            val seedArtists = (_history.value.map { it.artist } +
                _liked.value.map { it.artist })
                .filter { it.isNotBlank() }
                .groupingBy { it }.eachCount()
                .entries.sortedByDescending { it.value }
                .map { it.key }
            val seedSongs = _history.value.map { it.title }
                .filter { it.isNotBlank() }
            val result = runCatching {
                innerTube.home(seedArtists, seedSongs)
            }
            if (generation != homeGeneration || !isActive) return@launch
            result
                .onSuccess { shelves ->
                    if (shelves.isNotEmpty()) {
                        _homeShelves.value = shelves
                        cache(shelves.flatMap { it.songs })
                        _homeError.value = null
                        launch { repo.homeCache.save(shelves) }
                    } else if (_homeShelves.value.isEmpty()) {
                        _homeError.value = "Nothing here yet — pull refresh " +
                            "or check your connection"
                    }
                }
                .onFailureNotCancelled {
                    // Keep showing cache; only error when there is nothing.
                    if (_homeShelves.value.isEmpty()) {
                        _homeError.value = loadErrorMessage(it, "home")
                    }
                }
            if (generation == homeGeneration) _homeLoading.value = false
        }
    }

    private var searchJob: Job? = null
    private var suggestJob: Job? = null
    private var albumJob: Job? = null
    private var artistJob: Job? = null
    private var lyricsJob: Job? = null
    private var searchGeneration = 0
    private var albumGeneration = 0
    private var artistGeneration = 0

    fun search(query: String) {
        if (query.isBlank()) return
        suggestJob?.cancel()
        _suggestions.value = emptyList()
        searchJob?.cancel()
        val generation = ++searchGeneration
        _searchResults.value = SearchResults()
        _searchError.value = null
        _searchedQuery.value = query.trim()
        searchJob = viewModelScope.launch {
            _searchLoading.value = true
            _searchError.value = null
            val result = runCatching { innerTube.search(query.trim()) }
            if (generation != searchGeneration || !isActive) return@launch
            result
                .onSuccess {
                    _searchResults.value = it
                    _searchError.value = null
                }
                .onFailureNotCancelled {
                    _searchError.value = if (it is OfflineException) {
                        "You're offline — check your connection and retry"
                    } else {
                        "Search failed: ${it.message}"
                    }
                }
            if (generation == searchGeneration) _searchLoading.value = false
        }
    }

    /** Clear button: results, suggestions and error all go. */
    fun clearSearch() {
        searchJob?.cancel()
        suggestJob?.cancel()
        searchGeneration++
        _searchResults.value = SearchResults()
        _suggestions.value = emptyList()
        _searchError.value = null
        _searchedQuery.value = ""
        _searchLoading.value = false
    }

    fun suggest(query: String) {
        if (query.isBlank()) {
            suggestJob?.cancel()
            _suggestions.value = emptyList()
            return
        }
        suggestJob?.cancel()
        suggestJob = viewModelScope.launch {
            // Debounce: one request per pause in typing, not per key.
            delay(300)
            val result = runCatching { innerTube.suggestions(query) }
            if (!isActive) return@launch
            result.onSuccess { _suggestions.value = it }
        }
    }

    fun openAlbum(
        id: String,
        title: String = "",
        params: String? = null,
        navigate: Boolean = true,
    ) {
        _albumPage.value = null
        _albumError.value = null
        if (navigate) go(Screen.AlbumDetail(id, title, params))
        albumJob?.cancel()
        val generation = ++albumGeneration
        albumJob = viewModelScope.launch {
            _albumLoading.value = true
            val result = runCatching {
                innerTube.album(id, params, fallbackTitle = title)
            }
            if (generation != albumGeneration || !isActive) return@launch
            result
                .onSuccess { _albumPage.value = it }
                .onFailureNotCancelled {
                    _albumError.value = loadErrorMessage(it, "album")
                }
            if (generation == albumGeneration) _albumLoading.value = false
        }
    }

    fun openArtist(
        id: String,
        name: String = "",
        navigate: Boolean = true,
    ) {
        _artistPage.value = null
        _artistError.value = null
        if (navigate) go(Screen.ArtistDetail(id, name))
        artistJob?.cancel()
        val generation = ++artistGeneration
        artistJob = viewModelScope.launch {
            _artistLoading.value = true
            val result = runCatching { innerTube.artist(id) }
            if (generation != artistGeneration || !isActive) return@launch
            result
                .onSuccess { _artistPage.value = it }
                .onFailureNotCancelled {
                    _artistError.value = loadErrorMessage(it, "artist")
                }
            if (generation == artistGeneration) _artistLoading.value = false
        }
    }

    // ---- library flows (mirrored from Room) ----
    private val _liked = MutableStateFlow<List<SongEntity>>(emptyList())
    val liked: StateFlow<List<SongEntity>> = _liked.asStateFlow()
    private val _likedOnline = MutableStateFlow<List<SongEntity>>(emptyList())
    val likedOnline: StateFlow<List<SongEntity>> = _likedOnline.asStateFlow()
    private val _likedOffline = MutableStateFlow<List<SongEntity>>(emptyList())
    val likedOffline: StateFlow<List<SongEntity>> = _likedOffline.asStateFlow()
    val likedIds: StateFlow<Set<String>> get() = _likedIds
    private val _likedIds = MutableStateFlow<Set<String>>(emptySet())

    private val _history = MutableStateFlow<List<SongEntity>>(emptyList())
    val history: StateFlow<List<SongEntity>> = _history.asStateFlow()

    private val _downloaded = MutableStateFlow<List<SongEntity>>(emptyList())
    val downloaded: StateFlow<List<SongEntity>> = _downloaded.asStateFlow()

    // ---- offline device music (MediaStore) ----
    private val _deviceSongs = MutableStateFlow<List<Song>>(emptyList())
    val deviceSongs: StateFlow<List<Song>> = _deviceSongs.asStateFlow()

    private val _deviceLoading = MutableStateFlow(false)
    val deviceLoading: StateFlow<Boolean> = _deviceLoading.asStateFlow()

    @Volatile private var deviceScanned = false
    private var deviceScanJob: Job? = null

    /**
     * (Re)scan offline songs for the chosen source. Folder choice
     * needs no runtime permission; all-audio needs the permission
     * (Library/onboarding own the request flow). Unless [force],
     * no-op after the first successful scan.
     */
    fun scanDeviceSongs(force: Boolean = false) {
        val app = getApplication<Application>()
        if (deviceScanned && !force) return
        if (deviceScanJob?.isActive == true && !force) return
        deviceScanJob?.cancel()
        deviceScanJob = viewModelScope.launch {
            val prefs = runCatching { settings.current() }.getOrNull() ?: _prefs.value
            val folderMode = prefs.musicSourceChoice == MusicSourceChoice.FOLDER &&
                prefs.onboardingFolderUri.isNotBlank()
            if (!folderMode && !DeviceMusic.hasPermission(app)) return@launch
            _deviceLoading.value = true
            try {
                val songs = DeviceMusic.scan(app, prefs)
                cache(songs)
                _deviceSongs.value = songs
                deviceScanned = true
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                // MediaStore/SAF failure: keep the previous list, never crash.
            } finally {
                _deviceLoading.value = false
            }
        }
    }

    /**
     * Finish first-launch onboarding: persist acceptance + source
     * choice, scan immediately when a source was granted/picked,
     * and land in Library so device songs (or the permission card,
     * if denied) are visible. Skip lands on Home.
     */
    /** Change offline source from Settings, then rescan in order. */
    fun setMusicSource(
        choice: MusicSourceChoice,
        folderUri: String = "",
        libraryFolders: String? = null,
        scan: Boolean = false,
    ) {
        viewModelScope.launch {
            runCatching {
                if (libraryFolders != null) settings.setLibraryFolders(libraryFolders)
                if (folderUri.isNotBlank()) settings.setOnboardingFolderUri(folderUri)
                settings.setMusicSourceChoice(choice)
            }
            if (scan) scanDeviceSongs(force = true)
        }
    }

    fun completeOnboarding(
        choice: MusicSourceChoice,
        granted: Boolean = false,
        folderUri: String = "",
    ) {
        // Denied all-audio: persist SKIPPED so the launch/Library
        // auto-ask does not instantly re-prompt after onboarding;
        // the Library permission card remains for a manual retry.
        val effectiveChoice =
            if (choice == MusicSourceChoice.ALL_AUDIO && !granted) {
                MusicSourceChoice.SKIPPED
            } else {
                choice
            }
        viewModelScope.launch {
            runCatching {
                if (folderUri.isNotBlank()) settings.setOnboardingFolderUri(folderUri)
                settings.setMusicSourceChoice(effectiveChoice)
                settings.setOnboardingAccepted(true)
            }
            when (choice) {
                MusicSourceChoice.FOLDER -> {
                    scanDeviceSongs(force = true)
                    goRoot(Screen.Library)
                }
                MusicSourceChoice.ALL_AUDIO -> {
                    if (granted) scanDeviceSongs(force = true)
                    goRoot(Screen.Library)
                }
                else -> goRoot(Screen.Home)
            }
        }
    }

    private val _playlists = MutableStateFlow<List<PlaylistEntity>>(emptyList())
    val playlists: StateFlow<List<PlaylistEntity>> = _playlists.asStateFlow()

    private val _savedAlbums = MutableStateFlow<List<SavedAlbumEntity>>(emptyList())
    val savedAlbums: StateFlow<List<SavedAlbumEntity>> = _savedAlbums.asStateFlow()

    private val _followedArtists = MutableStateFlow<List<FollowedArtistEntity>>(emptyList())
    val followedArtists: StateFlow<List<FollowedArtistEntity>> = _followedArtists.asStateFlow()

    /** Your Stats, computed locally from play_events. */
    data class PlayStats(
        val totalPlays: Int = 0,
        val totalListenedSec: Long = 0,
        val weekPlays: Int = 0,
        val weekListenedSec: Long = 0,
        val monthPlays: Int = 0,
        val monthListenedSec: Long = 0,
        val topSongs: List<TopSongRow> = emptyList(),
        val topArtists: List<TopArtistRow> = emptyList(),
    )

    private val _playStats = MutableStateFlow(PlayStats())
    val playStats: StateFlow<PlayStats> = _playStats.asStateFlow()

    fun playlistSongs(id: Long): Flow<List<SongEntity>> =
        dao.playlistSongs(id).catch { error ->
            if (error is CancellationException) throw error
            emit(emptyList())
        }

    // ---- player ----
    private var controllerFuture: ListenableFuture<MediaController>? = null
    var controller: MediaController? = null
        private set

    private val _currentSong = MutableStateFlow<Song?>(null)
    val currentSong: StateFlow<Song?> = _currentSong.asStateFlow()

    private val _isPlaying = MutableStateFlow(false)
    val isPlaying: StateFlow<Boolean> = _isPlaying.asStateFlow()

    private val _positionMs = MutableStateFlow(0L)
    val positionMs: StateFlow<Long> = _positionMs.asStateFlow()

    private val _durationMs = MutableStateFlow(0L)
    val durationMs: StateFlow<Long> = _durationMs.asStateFlow()

    private val _shuffle = MutableStateFlow(false)
    val shuffle: StateFlow<Boolean> = _shuffle.asStateFlow()

    private val _repeatMode = MutableStateFlow(Player.REPEAT_MODE_OFF)
    val repeatMode: StateFlow<Int> = _repeatMode.asStateFlow()

    private val _queue = MutableStateFlow<List<Song>>(emptyList())
    val queue: StateFlow<List<Song>> = _queue.asStateFlow()

    private val _queueIndex = MutableStateFlow(-1)
    val queueIndex: StateFlow<Int> = _queueIndex.asStateFlow()

    /** Song whose stream is resolving right now (row spinner). */
    private val _resolvingSongId = MutableStateFlow<String?>(null)
    val resolvingSongId: StateFlow<String?> = _resolvingSongId.asStateFlow()
    private var playJob: Job? = null
    private var queueFillJob: Job? = null

    private val _videoMode = MutableStateFlow(false)
    val videoMode: StateFlow<Boolean> = _videoMode.asStateFlow()

    private val _speed = MutableStateFlow(1f)
    val speed: StateFlow<Float> = _speed.asStateFlow()

    /** Pitch shift in semitones, -12..12 (0 = original). */
    private val _pitch = MutableStateFlow(0)
    val pitch: StateFlow<Int> = _pitch.asStateFlow()

    /** Basic reverse-scrub on/off (see [setReverse]). */
    private val _reverse = MutableStateFlow(false)
    val reverse: StateFlow<Boolean> = _reverse.asStateFlow()
    private var reverseJob: Job? = null

    private val _sleepMinutes = MutableStateFlow(0)
    val sleepMinutes: StateFlow<Int> = _sleepMinutes.asStateFlow()

    // ---- player extras pack ----
    /** A-B repeat points (ms in current song), null = not set. */
    private val _abStartMs = MutableStateFlow<Long?>(null)
    val abStartMs: StateFlow<Long?> = _abStartMs.asStateFlow()
    private val _abEndMs = MutableStateFlow<Long?>(null)
    val abEndMs: StateFlow<Long?> = _abEndMs.asStateFlow()

    private val _bookmarks = MutableStateFlow<List<Bookmarks.Bookmark>>(emptyList())
    val bookmarks: StateFlow<List<Bookmarks.Bookmark>> = _bookmarks.asStateFlow()

    private val _queueHistory =
        MutableStateFlow<List<QueueHistory.Entry>>(emptyList())
    val queueHistory: StateFlow<List<QueueHistory.Entry>> =
        _queueHistory.asStateFlow()

    // Last.fm scrobble bookkeeping for the current play instance.
    private var scrobbleSongId: String? = null
    private var scrobbleStartedAtSec: Long = 0L
    private var scrobblePlayedMs: Long = 0L
    private var scrobbledThisPlay: Boolean = false
    private var sleepJob: Job? = null

    private val _lyrics = MutableStateFlow<Lyrics?>(null)
    val lyrics: StateFlow<Lyrics?> = _lyrics.asStateFlow()
    private val _lyricsLoading = MutableStateFlow(false)
    val lyricsLoading: StateFlow<Boolean> = _lyricsLoading.asStateFlow()

    // ---- "More like this" (Similar) ----
    private val _similarSongs = MutableStateFlow<List<Song>>(emptyList())
    val similarSongs: StateFlow<List<Song>> = _similarSongs.asStateFlow()
    private val _similarLoading = MutableStateFlow(false)
    val similarLoading: StateFlow<Boolean> = _similarLoading.asStateFlow()
    private var similarJob: Job? = null

    /** Song the current [similarSongs] belong to; cleared on track change. */
    private var similarForSongId: String? = null

    /** Bumped per lookup/clear so a superseded job touches no state. */
    private var similarGeneration = 0

    private val _updateResult = MutableStateFlow<String?>(null)
    val updateResult: StateFlow<String?> = _updateResult.asStateFlow()

    /** Every song we have seen, so queue sync from the player can rebuild rows. */
    // Bounded: a device scan / long session must not grow this forever.
    private val songCache = LinkedHashMap<String, Song>()
    private fun cache(songs: List<Song>) {
        songs.forEach { songCache[it.id] = it }
        while (songCache.size > 2000) {
            songCache.remove(songCache.keys.firstOrNull() ?: break)
        }
    }

    // Player source-error recovery: per song, which InnerTube clients
    // already produced a URL the player rejected, so each retry
    // re-resolves through a DIFFERENT client. Cleared when playback
    // actually starts or the track changes.
    private val failedClientsBySong = mutableMapOf<String, MutableSet<String>>()
    private val errorAttemptsBySong = mutableMapOf<String, Int>()
    private val lastClientBySong = mutableMapOf<String, String>()

    private var errorMessageJob: Job? = null
    private var lastRecordedSongId: String? = null
    private var lastRecordedAtMs: Long = 0L

    // ---- resume position (item 25) + cover prefetch (item 27) ----

    /**
     * Save the current long song's position (no-op otherwise).
     * [onlyWhenReady] guards the pause listener: a buffering dip
     * during a track change also reports not-playing, but at the new
     * song's position 0 — saving then would erase its resume entry.
     */
    private fun saveResumePosition(onlyWhenReady: Boolean = false) {
        val song = _currentSong.value ?: return
        val c = controller ?: return
        if (onlyWhenReady &&
            runCatching { c.playbackState }.getOrNull() != Player.STATE_READY
        ) {
            return
        }
        runCatching {
            ResumePositions.save(
                context = getApplication(),
                songId = song.id,
                positionMs = c.currentPosition.coerceAtLeast(0L),
                durationMs = if (c.duration > 0L) c.duration
                else song.durationSec * 1_000L,
                enabled = _prefs.value.resumeLongSongs,
            )
        }
    }

    /** Saved start position for an explicitly played song, else 0. */
    private fun resumeStartMs(song: Song): Long = runCatching {
        ResumePositions.restoreMs(
            context = getApplication(),
            songId = song.id,
            knownDurationMs = song.durationSec * 1_000L,
            enabled = _prefs.value.resumeLongSongs,
        )
    }.getOrDefault(0L)

    // Cover URLs already sent to Coil this session, so prefetching
    // the same queue covers on every transition stays free.
    private val prefetchedCoverUrls = LinkedHashSet<String>()

    /**
     * Warm Coil's memory+disk cache for upcoming covers (512px, the
     * Now Playing size class) so track changes and list scrolls do
     * not flash placeholders. Only https artwork is prefetched.
     */
    private fun prefetchCovers(songs: List<Song>) {
        if (songs.isEmpty()) return
        val app = getApplication<Application>()
        val loader = runCatching { Coil.imageLoader(app) }.getOrNull()
            ?: return
        for (song in songs) {
            val url = httpsOnlyUrl(song.artworkUrl) ?: continue
            val fresh = synchronized(prefetchedCoverUrls) {
                val added = prefetchedCoverUrls.add(url)
                while (prefetchedCoverUrls.size > 200) {
                    val oldest = prefetchedCoverUrls.iterator().next()
                    prefetchedCoverUrls.remove(oldest)
                }
                added
            }
            if (!fresh) continue
            runCatching {
                loader.enqueue(
                    ImageRequest.Builder(app)
                        .data(url)
                        .size(512, 512)
                        .build(),
                )
            }
        }
    }

    /** Prefetch the current cover plus the next few in the queue. */
    private fun prefetchUpcomingCovers() {
        val queue = _queue.value
        if (queue.isEmpty()) return
        val from = _queueIndex.value.coerceIn(0, queue.lastIndex)
        prefetchCovers(queue.drop(from).take(4))
    }

    private val playerListener = object : Player.Listener {
        override fun onPlayWhenReadyChanged(
            playWhenReady: Boolean,
            reason: Int,
        ) {
            _isPlaying.value = playWhenReady &&
                controller?.playbackState != Player.STATE_ENDED
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            _isPlaying.value = (controller?.playWhenReady ?: isPlaying) &&
                controller?.playbackState != Player.STATE_ENDED
            // Pause (user, sleep timer, headphone unplug, track end):
            // persist the resume position right away.
            if (!isPlaying) saveResumePosition(onlyWhenReady = true)
            if (isPlaying) {
                // Service-side recovery worked: no error message.
                errorMessageJob?.cancel()
                _currentSong.value?.id?.let {
                    failedClientsBySong.remove(it)
                    errorAttemptsBySong.remove(it)
                }
            }
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            val previousId = _currentSong.value?.id
            // A song that played to its end (auto-advance / repeat)
            // must not resume into its final seconds next time.
            if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO &&
                previousId != null
            ) {
                runCatching {
                    ResumePositions.clear(getApplication(), previousId)
                }
            }
            syncFromPlayer()
            prefetchUpcomingCovers()
            val song = _currentSong.value
            // Record each play exactly once. A playlist rebuild of
            // the same song (queue fill, error-recovery swap, video
            // toggle) is not a new play; a rebuild landing on a
            // different song (tap-to-play) is. The time guard covers
            // duplicate transitions for the same start.
            val now = System.currentTimeMillis()
            val isNewPlay = song != null && (
                reason != Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED ||
                    song.id != previousId
                ) && !(song.id == lastRecordedSongId &&
                now - lastRecordedAtMs < 2_000L &&
                reason == Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED)
            if (song != null && isNewPlay) {
                lastRecordedSongId = song.id
                lastRecordedAtMs = now
                viewModelScope.launch { runCatching { repo.recordPlay(song) } }
                // A-B points belong to one song only.
                if (song.id != previousId) {
                    _abStartMs.value = null
                    _abEndMs.value = null
                }
                // Fresh scrobble window for this play instance.
                scrobbleSongId = song.id
                scrobbleStartedAtSec = now / 1_000L
                scrobblePlayedMs = 0L
                scrobbledThisPlay = false
                val prefsNow = _prefs.value
                if (LastFmScrobbler.isConfigured(prefsNow)) {
                    viewModelScope.launch {
                        runCatching {
                            LastFmScrobbler.updateNowPlaying(prefsNow, song)
                        }
                    }
                }
            }
            _lyrics.value = null
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            syncFromPlayer()
        }

        override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
            _shuffle.value = shuffleModeEnabled
        }

        override fun onRepeatModeChanged(repeatMode: Int) {
            _repeatMode.value = repeatMode
        }

        override fun onPlayerError(error: PlaybackException) {
            // Recovery itself lives in PlaybackService (it must work
            // with the UI gone, with its own time-based retry cap).
            // Here we only surface a message if playback has not
            // recovered within a few seconds.
            val song = _currentSong.value
            val httpCode = generateSequence(error.cause) { it.cause }
                .filterIsInstance<HttpDataSource.InvalidResponseCodeException>()
                .firstOrNull()?.responseCode
            val reason = buildString {
                append(error.errorCodeName)
                if (httpCode != null) append(" HTTP ").append(httpCode)
            }
            errorMessageJob?.cancel()
            errorMessageJob = viewModelScope.launch {
                delay(5_000)
                if (!_isPlaying.value &&
                    _currentSong.value?.id == song?.id
                ) {
                    showMessage(
                        "Playback error: $reason\n" + streamErrorMessage(),
                    )
                }
            }
        }
    }

    /**
     * Cold-start collectors must never crash the app: a corrupt
     * DataStore/Room file surfaces as a flow exception, which in a bare
     * viewModelScope.launch is an uncaught crash on every launch.
     * On failure the in-memory defaults stay and the app still opens.
     */
    private fun <T> collectSafely(flow: Flow<T>, onValue: (T) -> Unit) {
        viewModelScope.launch {
            try {
                flow.collect { onValue(it) }
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                // Keep defaults; storage layer self-heals on next write.
            }
        }
    }

    // Baseline for region-change detection: first prefs emission
    // only records it, later changes reload Home shelves.
    private var lastRegionOverride: String? = null

    init {
        collectSafely(settings.prefs) {
            val previous = _prefs.value
            _prefs.value = it
            // Encrypted DNS switch follows the saved setting.
            com.sahalikhon.shirabe.data.DohDns.provider = it.dohProvider
            com.sahalikhon.shirabe.data.Region.override =
                it.regionOverride
            _prefsLoaded.value = true
            // Region/country change reloads Home shelves at once
            // (curated queries + InnerTube locale follow it);
            // the first emission is just the baseline.
            val lastRegion = lastRegionOverride
            lastRegionOverride = it.regionOverride
            if (lastRegion != null && lastRegion != it.regionOverride) {
                loadHome(force = true)
            } else if (lastRegion == null &&
                it.regionOverride.isNotBlank()
            ) {
                // First prefs emission: init's loadHome may already
                // have run with the auto region before the saved
                // override landed; reload with the override.
                loadHome(force = true)
            }
            if (it.floatingMiniPlayer) {
                FloatingMiniPlayerService.start(getApplication())
            }
            if (previous.soundMode != it.soundMode ||
                previous.masterBypass != it.masterBypass ||
                previous.losslessMode != it.losslessMode
            ) {
                applyPlaybackParameters()
            }
            if (previous.accentChoice != it.accentChoice ||
                previous.dynamicColor != it.dynamicColor
            ) {
                runCatching {
                    com.sahalikhon.shirabe.widget.ShirabeWidgetProvider
                        .updateAll(getApplication())
                }
            }
        }
        refreshBookmarks()
        refreshQueueHistory()
        // Even if prefs storage fails entirely, never hang on the
        // blank onboarding gate: open with defaults.
        viewModelScope.launch {
            delay(3_000)
            _prefsLoaded.value = true
        }
        collectSafely(dao.liked()) { list ->
            _liked.value = list
            _likedIds.value = list.map { it.id }.toSet()
        }
        collectSafely(dao.likedOnline()) { _likedOnline.value = it }
        collectSafely(dao.likedOffline()) { _likedOffline.value = it }
        collectSafely(dao.history()) { _history.value = it }
        collectSafely(dao.downloads()) { _downloaded.value = it }
        collectSafely(dao.playlists()) { _playlists.value = it }
        collectSafely(dao.savedAlbums()) { _savedAlbums.value = it }
        collectSafely(dao.followedArtists()) { _followedArtists.value = it }

        // Your Stats aggregates (local only). Week/month windows are
        // rolling 7/30 days from launch, labelled as such in the UI.
        val nowMs = System.currentTimeMillis()
        val weekAgo = nowMs - 7L * 24 * 60 * 60_000L
        val monthAgo = nowMs - 30L * 24 * 60 * 60_000L
        collectSafely(
            combine(
                dao.totalPlays(), dao.totalListenedSec(),
                dao.playsSince(weekAgo), dao.listenedSince(weekAgo),
                dao.playsSince(monthAgo), dao.listenedSince(monthAgo),
                dao.topSongs(10), dao.topArtists(10),
            ) { values ->
                @Suppress("UNCHECKED_CAST")
                PlayStats(
                    totalPlays = values[0] as Int,
                    totalListenedSec = values[1] as Long,
                    weekPlays = values[2] as Int,
                    weekListenedSec = values[3] as Long,
                    monthPlays = values[4] as Int,
                    monthListenedSec = values[5] as Long,
                    topSongs = values[6] as List<TopSongRow>,
                    topArtists = values[7] as List<TopArtistRow>,
                )
            },
        ) { _playStats.value = it }

        // Seed local stats from pre-stats history once, then flush
        // queued anonymous events (throttled + toggle-aware inside).
        viewModelScope.launch {
            runCatching {
                val sender = StatsSender(getApplication())
                sender.seedIfNeeded()
                sender.maybeSend()
            }
        }

        connectController()
        loadHome()

        // Downloads interrupted by process death resume once per launch.
        viewModelScope.launch {
            val resumed = try {
                DownloadManager.resumePending(getApplication(), innerTube, settings)
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                0
            }
            if (resumed > 0) {
                showMessage(
                    if (resumed == 1) "Resumed 1 download"
                    else "Resumed $resumed downloads",
                )
            }
        }

        // Silent auto update check: at most once per 3 hours, and only
        // speaks up when a newer release than this build exists.
        viewModelScope.launch {
            val p = runCatching { settings.current() }.getOrNull() ?: return@launch
            val stale = System.currentTimeMillis() - p.lastUpdateCheckMs > 3 * 60 * 60_000L
            if (p.autoUpdateCheck && stale) checkUpdate(silent = true)
        }

        // Position polling for seek bar / synced lyrics.
        viewModelScope.launch {
            var ticks = 0
            while (true) {
                delay(500)
                val c = controller ?: continue
                runCatching {
                    _positionMs.value = c.currentPosition.coerceAtLeast(0)
                    val d = c.duration
                    _durationMs.value = if (d > 0) d else 0L
                    _isPlaying.value = c.playWhenReady &&
                        c.playbackState != Player.STATE_ENDED
                }
                val actuallyPlaying = controller?.isPlaying == true
                // Resume position: persist every ~10 s while playing,
                // so process death loses at most a few seconds.
                if (++ticks % 20 == 0 && actuallyPlaying) {
                    saveResumePosition()
                }
                // A-B repeat: jump back to A once B is reached.
                val abA = _abStartMs.value
                val abB = _abEndMs.value
                if (abA != null && abB != null && abB > abA &&
                    actuallyPlaying && _positionMs.value >= abB
                ) {
                    seekTo(abA)
                }
                // Last.fm: accumulate real playing time, scrobble
                // once at half the track or 4 minutes (Last.fm rule,
                // tracks over 30 seconds only). Seeking does not
                // count — only time actually played.
                val scrobbleSong = _currentSong.value
                if (actuallyPlaying && scrobbleSong != null &&
                    scrobbleSong.id == scrobbleSongId &&
                    !scrobbledThisPlay
                ) {
                    scrobblePlayedMs += 500L
                    val durationMs = when {
                        _durationMs.value > 0L -> _durationMs.value
                        scrobbleSong.durationSec > 0 ->
                            scrobbleSong.durationSec * 1_000L
                        else -> 0L
                    }
                    val thresholdMs = minOf(durationMs / 2, 240_000L)
                    val prefsNow = _prefs.value
                    if (durationMs > 30_000L &&
                        scrobblePlayedMs >= thresholdMs &&
                        LastFmScrobbler.isConfigured(prefsNow)
                    ) {
                        scrobbledThisPlay = true
                        val startedAt = scrobbleStartedAtSec
                        viewModelScope.launch {
                            val ok = runCatching {
                                LastFmScrobbler.scrobble(
                                    prefsNow, scrobbleSong, startedAt,
                                )
                            }.getOrDefault(false)
                            if (!ok) {
                                showMessage(
                                    "Last.fm scrobble failed for " +
                                        "\"${scrobbleSong.title}\" — " +
                                        "check your API key, secret " +
                                        "and session key in Settings " +
                                        "> Playback & downloads.",
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    private fun connectController() {
        runCatching {
            val context = getApplication<Application>()
            val token = SessionToken(
                context,
                ComponentName(context, PlaybackService::class.java),
            )
            val future = MediaController.Builder(context, token).buildAsync()
            controllerFuture = future
            future.addListener(
                {
                    runCatching {
                        val c = future.get()
                        controller = c
                        c.addListener(playerListener)
                        // Restore saved speed + pitch together (prefs flow
                        // may not have emitted yet, so read Settings once).
                        viewModelScope.launch {
                            val p = runCatching { settings.current() }.getOrNull()
                            if (p != null) {
                                _speed.value = p.playbackSpeed
                                _pitch.value = p.pitchSemitones.coerceIn(-12, 12)
                            }
                            applyPlaybackParameters()
                        }
                        syncFromPlayer()
                    }.onFailure { showMessage("Player connect failed: ${it.message}") }
                },
                ContextCompat.getMainExecutor(context),
            )
        }.onFailure { showMessage("Player connect failed: ${it.message}") }
    }

    private fun syncFromPlayer() {
        val c = controller ?: return
        runCatching {
            _isPlaying.value = c.playWhenReady &&
                c.playbackState != Player.STATE_ENDED
            _shuffle.value = c.shuffleModeEnabled
            _repeatMode.value = c.repeatMode
            _queueIndex.value = c.currentMediaItemIndex
            val items = (0 until c.mediaItemCount).map { c.getMediaItemAt(it) }
            _queue.value = items.mapNotNull { item ->
                songCache[item.mediaId] ?: item.toSongOrNull()
            }
            val current = c.currentMediaItem
            _currentSong.value = current?.let { songCache[it.mediaId] ?: it.toSongOrNull() }
            clearSimilarIfSongChanged(_currentSong.value?.id)
            val d = c.duration
            _durationMs.value = if (d > 0) d else 0L
            _positionMs.value = c.currentPosition.coerceAtLeast(0)
        }
    }

    private fun MediaItem.toSongOrNull(): Song? {
        if (mediaId.isBlank()) return null
        val md = mediaMetadata
        return Song(
            id = mediaId,
            title = md.title?.toString() ?: "Unknown",
            artist = md.artist?.toString() ?: "",
            album = md.albumTitle?.toString(),
            artworkUrl = httpsOnlyUrl(md.artworkUri?.toString()),
            localUri = md.extras?.getString("localUri"),
            durationSec = md.extras?.getInt("durationSec") ?: 0,
        ).also { songCache[it.id] = it }
    }

    /**
     * Device song content:// URI, else local download file, else a
     * resolved stream URL. Local songs never hit the stream resolver.
     */
    private suspend fun resolveUri(
        song: Song,
        video: Boolean = false,
        excludeClients: Set<String> = emptySet(),
        skipDownload: Boolean = false,
    ): String? {
        song.localContentUri()?.let { return if (video) null else it }
        // Subsonic / Archive direct streams (never via InnerTube).
        if (!video && song.isDirectStream) {
            return com.sahalikhon.shirabe.data.DirectStreams
                .streamUrl(song, settings)
        }
        if (!video && !skipDownload) {
            val path = runCatching { dao.song(song.id)?.downloadPath }.getOrNull()
            if (!path.isNullOrBlank() && File(path).exists()) {
                return Uri.fromFile(File(path)).toString()
            }
        }
        val resolved = when (
            val result = try {
                innerTube.streamResult(
                    song.id,
                    video,
                    excludeClients = excludeClients,
                    forceFresh = excludeClients.isNotEmpty(),
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
        ) {
            is StreamResult.Success -> {
                if (result.info.clientName.isNotBlank()) {
                    lastClientBySong[song.id] = result.info.clientName
                }
                result.info.playbackUri()
            }
            is StreamResult.Failure -> {
                lastStreamError = result.error
                lastStreamDetail = result.detail
                null
            }
            null -> null
        }
        if (resolved != null) return resolved
        // Backup source: audio only, never for device songs. When this
        // also fails, lastStreamError above still drives the message.
        if (!video && !song.isLocal && _prefs.value.jioSaavnFallback) {
            return try {
                JioSaavn.streamUrl(song)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
        }
        return null
    }

    @Volatile private var lastStreamError: StreamError? = null
    @Volatile private var lastStreamDetail: String = ""

    /** Short message + why each player client failed (never a bare null). */
    private fun streamErrorMessage(): String {
        val base = when (lastStreamError) {
            StreamError.NETWORK -> "Network problem — check your connection and retry"
            StreamError.UNPLAYABLE -> "This song is not playable right now"
            StreamError.CIPHERED_ONLY -> "This song's stream is protected and cannot play yet"
            StreamError.NO_FORMAT, null -> "Could not resolve a stream for this song"
        }
        // Keep it readable: one short line + sign-in hint when YouTube
        // bot-checked the guest clients. Full per-client detail stays
        // in Logcat (ShirabeInnerTube), not covering the song list.
        val hint = if (lastStreamDetail.contains("LOGIN_REQUIRED")) {
            "YouTube is blocking guest playback on this network — " +
                "sign in (Settings > Account) or try another network."
        } else {
            ""
        }
        return if (hint.isBlank()) base else "$base\n$hint"
    }

    private fun mediaItem(song: Song, uri: String): MediaItem =
        MediaItem.Builder()
            .setMediaId(song.id)
            .setUri(uri)
            .apply {
                if (uri.contains("manifest/hls") || uri.contains(".m3u8")) {
                    setMimeType(androidx.media3.common.MimeTypes.APPLICATION_M3U8)
                }
            }
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(song.title)
                    .setArtist(song.artist)
                    .setAlbumTitle(song.album)
                    .setArtworkUri(
                        httpsOnlyUrl(song.artworkUrl)?.let { Uri.parse(it) },
                    )
                    .setExtras(
                        android.os.Bundle().apply {
                            song.localUri?.let { putString("localUri", it) }
                            if (song.durationSec > 0) {
                                putInt("durationSec", song.durationSec)
                            }
                        },
                    )
                    .build(),
            )
            .build()

    /**
     * Play [songs] starting at [startIndex]. ONLY the tapped song is
     * resolved before playback starts (resolving 15 related tracks first
     * made tap-to-play take >60s on a phone). The rest of the queue —
     * following tracks, then preceding ones, or related tracks for a
     * single tapped song — is resolved lazily in the background and
     * appended/inserted as each stream arrives. A new tap cancels the
     * previous resolution jobs.
     */
    private var playGeneration = 0

    fun playSongs(songs: List<Song>, startIndex: Int = 0) {
        if (songs.isEmpty()) return
        // Persist the outgoing song's position before switching.
        saveResumePosition()
        cache(songs)
        // Snapshot multi-song queues for Queue history (replayable).
        runCatching {
            QueueHistory.record(getApplication(), songs, startIndex)
        }
        refreshQueueHistory()
        playJob?.cancel()
        queueFillJob?.cancel()
        // Generation token: a superseded tap's queue fill must never
        // append its songs into the new queue.
        val generation = ++playGeneration
        val start = startIndex.coerceIn(0, songs.lastIndex)
        val tapped = songs[start]
        playJob = viewModelScope.launch {
            _resolvingSongId.value = tapped.id
            val uri = resolveUri(tapped)
            if (!isActive) return@launch // superseded by a newer tap
            if (uri == null) {
                _resolvingSongId.value = null
                showMessage(streamErrorMessage())
                return@launch
            }
            val c = controller
            if (c == null) {
                _resolvingSongId.value = null
                showMessage("Player is not ready yet")
                return@launch
            }
            _videoMode.value = false
            com.sahalikhon.shirabe.player.PlayerState.setVideoMode(false)
            _queue.value = listOf(tapped)
            _currentSong.value = tapped
            clearSimilarIfSongChanged(tapped.id)
            _queueIndex.value = 0
            // Long songs resume where they left off (item 25);
            // everything else starts at 0 as before.
            val startMs = resumeStartMs(tapped)
            runCatching {
                c.setMediaItem(mediaItem(tapped, uri), startMs)
                c.prepare()
                c.play()
            }.onFailureNotCancelled { showMessage("Playback failed: ${it.message}") }
            if (startMs > 0L) _positionMs.value = startMs
            prefetchCovers(
                listOf(tapped) + songs.drop(start + 1).take(4),
            )
            _resolvingSongId.value = null
            // recordPlay happens once, in onMediaItemTransition.

            // Lazy queue fill, behind the already-playing song.
            queueFillJob = viewModelScope.launch {
                val following: List<Song>
                val preceding: List<Song>
                if (songs.size == 1 && !tapped.isLocal && !tapped.isDirectStream) {
                    val related = runCatching { innerTube.related(tapped.id) }
                        .getOrDefault(emptyList())
                        .filter { it.id != tapped.id }
                        .take(15)
                    cache(related)
                    following = related
                    preceding = emptyList()
                } else {
                    // Cap lazy fill: resolving a multi-thousand-song
                    // device list one by one would churn network,
                    // memory and the persisted queue for hours.
                    following = if (songs.size == 1) {
                        emptyList()
                    } else {
                        songs.drop(start + 1).take(150)
                    }
                    preceding = if (songs.size == 1) {
                        emptyList()
                    } else {
                        songs.take(start).takeLast(50)
                    }
                }
                for (song in following) {
                    if (!isActive || generation != playGeneration) return@launch
                    val nextUri = resolveUri(song) ?: continue
                    if (!isActive || generation != playGeneration) return@launch
                    if (controller?.currentMediaItem?.mediaId == null) return@launch
                    runCatching { c.addMediaItem(mediaItem(song, nextUri)) }
                    syncFromPlayer()
                }
                // Earlier tracks go in front, last-to-first so order holds;
                // playback of the current item is not interrupted.
                for (song in preceding.asReversed()) {
                    if (!isActive || generation != playGeneration) return@launch
                    val prevUri = resolveUri(song) ?: continue
                    if (!isActive || generation != playGeneration) return@launch
                    runCatching { c.addMediaItem(0, mediaItem(song, prevUri)) }
                    syncFromPlayer()
                }
            }
        }
    }

    fun playSong(song: Song) = playSongs(listOf(song), 0)

    fun togglePlay() {
        val c = controller ?: return
        runCatching {
            if (c.playWhenReady) {
                saveResumePosition()
                c.pause()
            } else {
                c.play()
            }
        }
    }

    fun next() {
        saveResumePosition()
        runCatching { controller?.seekToNextMediaItem() }
    }

    fun prev() {
        saveResumePosition()
        runCatching { controller?.seekToPreviousMediaItem() }
    }

    fun seekTo(positionMs: Long) {
        runCatching { controller?.seekTo(positionMs) }
        _positionMs.value = positionMs
    }

    /** Relative seek (e.g. -10s / +10s chips), clamped to the track. */
    fun seekBy(deltaMs: Long) {
        val c = controller ?: return
        val duration = runCatching { c.duration }.getOrDefault(0L)
        var target = (runCatching { c.currentPosition }.getOrDefault(_positionMs.value) +
            deltaMs).coerceAtLeast(0L)
        if (duration > 0) target = target.coerceAtMost(duration)
        seekTo(target)
    }

    // ---- player extras: A-B repeat, bookmarks, queue history, share ----

    /**
     * One-button A-B repeat: first tap sets A at the current
     * position, second sets B (loop starts), third clears both.
     */
    fun cycleAbRepeat() {
        val position = _positionMs.value
        when {
            _abStartMs.value == null -> {
                _abStartMs.value = position
                showMessage("A-B repeat: A set at ${position / 1000}s — tap again to set B")
            }
            _abEndMs.value == null -> {
                if (position <= (_abStartMs.value ?: 0L) + 1_000L) {
                    showMessage("A-B repeat: B must be after A")
                } else {
                    _abEndMs.value = position
                    showMessage("A-B repeat on: looping the marked section")
                }
            }
            else -> {
                _abStartMs.value = null
                _abEndMs.value = null
                showMessage("A-B repeat off")
            }
        }
    }

    fun refreshBookmarks() {
        _bookmarks.value = runCatching {
            Bookmarks.all(getApplication())
        }.getOrDefault(emptyList())
    }

    /** Bookmark the current position in the current song. */
    fun addBookmark() {
        val song = _currentSong.value ?: return
        val saved = runCatching {
            Bookmarks.add(getApplication(), song, _positionMs.value)
        }.getOrNull()
        refreshBookmarks()
        showMessage(
            if (saved != null) {
                "Bookmarked at ${_positionMs.value / 1000}s in ${song.title}"
            } else {
                "A bookmark already exists near this position"
            },
        )
    }

    fun removeBookmark(bookmark: Bookmarks.Bookmark) {
        runCatching { Bookmarks.remove(getApplication(), bookmark) }
        refreshBookmarks()
    }

    /** Jump to a bookmark, playing its song first when needed. */
    fun jumpToBookmark(bookmark: Bookmarks.Bookmark) {
        if (_currentSong.value?.id == bookmark.songId) {
            seekTo(bookmark.positionMs)
            runCatching { controller?.play() }
            return
        }
        playSong(bookmark.toSong())
        // Seek once the new stream reports a duration (bounded wait).
        viewModelScope.launch {
            repeat(24) {
                delay(500)
                if (_currentSong.value?.id == bookmark.songId &&
                    _durationMs.value > 0L
                ) {
                    seekTo(bookmark.positionMs)
                    return@launch
                }
            }
        }
    }

    fun refreshQueueHistory() {
        _queueHistory.value = runCatching {
            QueueHistory.all(getApplication())
        }.getOrDefault(emptyList())
    }

    fun clearQueueHistory() {
        runCatching { QueueHistory.clear(getApplication()) }
        refreshQueueHistory()
    }

    fun replayQueue(entry: QueueHistory.Entry) {
        playSongs(entry.songs, entry.startIndex)
    }

    /**
     * Resolve the shareable link for [song] (Odesli/song.link, with
     * a YouTube Music fallback) and hand it to [onReady] on the main
     * thread so the UI can open the share sheet.
     */
    fun shareSongLink(song: Song, onReady: (String?) -> Unit) {
        viewModelScope.launch {
            val link = runCatching { SongShare.shareLink(song) }
                .getOrNull()
            onReady(link)
        }
    }

    fun jumpToQueue(index: Int) {
        val c = controller ?: return
        saveResumePosition()
        // Explicitly picking a queued long song resumes it too.
        val startMs = _queue.value.getOrNull(index)
            ?.let { resumeStartMs(it) } ?: 0L
        runCatching {
            c.seekTo(index, startMs)
            c.play()
        }
    }

    fun setShuffle(enabled: Boolean) {
        _shuffle.value = enabled
        runCatching { controller?.shuffleModeEnabled = enabled }
    }

    fun cycleRepeat() {
        val nextMode = when (_repeatMode.value) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
        _repeatMode.value = nextMode
        runCatching { controller?.repeatMode = nextMode }
    }

    /**
     * Speed and pitch are applied as one [PlaybackParameters] so changing
     * one never resets the other (setPlaybackSpeed alone would drop pitch
     * back to 1f). Pitch factor for n semitones is 2^(n/12).
     */
    private fun applyPlaybackParameters() {
        val prefs = _prefs.value
        // Master/lossless: untouched speed and pitch too.
        // Sound modes layer their own speed/pitch preset on top of
        // the user's sliders; turning the mode off restores them.
        val (speedFactor, pitchFactor) = when {
            prefs.masterBypass || prefs.losslessMode -> 1f to 1f
            prefs.soundMode == "SLOWED" -> 0.85f to 0.92f
            prefs.soundMode == "SPED" -> 1.25f to 1.12f
            else -> _speed.value.coerceIn(0.25f, 2f) to
                2.0.pow(_pitch.value / 12.0).toFloat()
        }
        runCatching {
            controller?.playbackParameters =
                PlaybackParameters(speedFactor, pitchFactor)
        }
    }

    /** Sound-lab mode chip (NONE/SLOWED/SPED/EIGHT_D/SING_ALONG). */
    fun setSoundMode(mode: String) {
        updateSettings { it.setSoundMode(mode) }
    }

    fun setSpeed(speed: Float) {
        _speed.value = speed.coerceIn(0.25f, 2f)
        applyPlaybackParameters()
        viewModelScope.launch { runCatching { settings.setSpeed(_speed.value) } }
    }

    fun setPitch(semitones: Int) {
        _pitch.value = semitones.coerceIn(-12, 12)
        applyPlaybackParameters()
        viewModelScope.launch {
            runCatching { settings.setPitchSemitones(_pitch.value) }
        }
    }

    /**
     * Basic reverse-scrub, NOT true DSP reverse playback: while on, a job
     * steps the position backwards (seek back 500 ms every 400 ms) while
     * the player keeps playing, so short forward fragments are heard in
     * reverse order — choppy by design. Turning it off cancels the job
     * and resumes normal forward play.
     */
    fun setReverse(enabled: Boolean) {
        if (_reverse.value == enabled) return
        _reverse.value = enabled
        reverseJob?.cancel()
        reverseJob = null
        if (!enabled) {
            runCatching { controller?.play() }
            return
        }
        reverseJob = viewModelScope.launch {
            runCatching { controller?.play() }
            while (isActive && _reverse.value) {
                delay(400)
                val c = controller ?: continue
                val pos = runCatching { c.currentPosition }.getOrDefault(0L)
                if (pos <= 0L) {
                    runCatching { c.pause() }
                    _reverse.value = false
                    break
                }
                runCatching { c.seekTo((pos - 500L).coerceAtLeast(0L)) }
                _positionMs.value = (pos - 500L).coerceAtLeast(0L)
            }
        }
    }

    /** Pause playback after [minutes]; 0 cancels. */
    fun sleepTimer(minutes: Int) {
        sleepJob?.cancel()
        _sleepMinutes.value = minutes
        // Service-owned timer with fade-out (survives UI death).
        com.sahalikhon.shirabe.player.PlaybackService
            .sendSleepTimer(getApplication(), minutes)
        if (minutes <= 0) return
        sleepJob = viewModelScope.launch {
            delay(minutes * 60_000L)
            _sleepMinutes.value = 0
        }
    }

    fun playNext(song: Song) {
        cache(listOf(song))
        val c = controller
        if (c == null || c.mediaItemCount == 0) {
            playSong(song)
            return
        }
        viewModelScope.launch {
            val uri = resolveUri(song)
            if (uri == null) {
                showMessage(streamErrorMessage())
                return@launch
            }
            val at = (c.currentMediaItemIndex + 1).coerceIn(0, c.mediaItemCount)
            runCatching { c.addMediaItem(at, mediaItem(song, uri)) }
            syncFromPlayer()
            showMessage("Playing next: ${song.title}")
        }
    }

    fun addToQueue(song: Song) {
        cache(listOf(song))
        val c = controller
        if (c == null || c.mediaItemCount == 0) {
            playSong(song)
            return
        }
        viewModelScope.launch {
            val uri = resolveUri(song)
            if (uri == null) {
                showMessage(streamErrorMessage())
                return@launch
            }
            runCatching { c.addMediaItem(mediaItem(song, uri)) }
            syncFromPlayer()
            showMessage("Added to queue: ${song.title}")
        }
    }

    fun removeFromQueue(index: Int) {
        runCatching { controller?.removeMediaItem(index) }
        syncFromPlayer()
    }

    /** Remove every queued song after the current one. */
    fun clearUpcomingQueue() {
        val c = controller ?: return
        runCatching {
            val current = c.currentMediaItemIndex
            if (current >= 0 && c.mediaItemCount > current + 1) {
                c.removeMediaItems(current + 1, c.mediaItemCount)
            }
        }
        syncFromPlayer()
        showMessage("Upcoming queue cleared")
    }

    /** Save [songs] as a new local playlist (import/movie tools). */
    fun saveSongsAsPlaylist(name: String, songs: List<Song>) {
        if (name.isBlank() || songs.isEmpty()) return
        viewModelScope.launch {
            runCatching {
                val id = repo.createPlaylist(name.trim())
                songs.forEach { repo.addToPlaylist(id, it) }
            }.onSuccess { showMessage("Saved playlist: ${name.trim()}") }
                .onFailureNotCancelled {
                    showMessage("Save failed: ${it.message}")
                }
        }
    }

    fun moveQueue(from: Int, to: Int) {
        val c = controller ?: return
        if (from == to || from !in 0 until c.mediaItemCount || to !in 0 until c.mediaItemCount) return
        runCatching { c.moveMediaItem(from, to) }
        syncFromPlayer()
    }

    /** Switch current item between audio and video stream, keeping position. */
    fun toggleVideoMode() {
        val song = _currentSong.value ?: return
        val c = controller ?: return
        val target = !_videoMode.value
        viewModelScope.launch {
            _loading.value = true
            val uri = resolveUri(song, video = target)
            if (uri == null) {
                _loading.value = false
                showMessage(if (target) "No video stream for this song" else "No audio stream")
                return@launch
            }
            val index = c.currentMediaItemIndex
            val position = c.currentPosition
            val wasPlaying = c.playWhenReady
            runCatching {
                c.replaceMediaItem(index, mediaItem(song, uri))
                c.seekTo(index, position)
                c.prepare()
                if (wasPlaying && c.playWhenReady) c.play()
            }.onFailureNotCancelled { showMessage("Video switch failed: ${it.message}") }
            _videoMode.value = target
            com.sahalikhon.shirabe.player.PlayerState.setVideoMode(target)
            _loading.value = false
        }
    }

    // ---- likes / library actions ----
    fun toggleLike(song: Song) {
        cache(listOf(song))
        viewModelScope.launch {
            runCatching { repo.toggleLike(song) }
                .onSuccess { likedNow ->
                    showMessage(if (likedNow) "Added to liked songs" else "Removed from liked songs")
                }
                .onFailureNotCancelled { showMessage("Like failed: ${it.message}") }
        }
    }

    fun toggleLikeCurrent() {
        _currentSong.value?.let { toggleLike(it) }
    }

    fun download(song: Song) {
        if (song.isLocal) {
            showMessage("Already on your device: ${song.title}")
            return
        }
        cache(listOf(song))
        viewModelScope.launch {
            showMessage("Downloading: ${song.title}")
            val ok = try {
                DownloadManager.download(
                    getApplication(), song, innerTube, settings,
                    userInitiated = true,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                false
            }
            val waiting = DownloadManager.progress.value[song.id]
                ?.state == "Waiting for Wi-Fi"
            showMessage(
                when {
                    ok -> "Downloaded: ${song.title}"
                    // Not a failure: it is queued and will resume.
                    waiting -> "Waiting for Wi-Fi: ${song.title} " +
                        "will download automatically"
                    else -> "Download failed: ${song.title}"
                },
            )
        }
    }

    fun resumeDownload(songId: String, title: String) {
        download(Song(id = songId, title = title.ifBlank { "Song" }, artist = ""))
    }

    fun deleteDownload(song: Song) {
        viewModelScope.launch {
            runCatching { DownloadManager.delete(getApplication(), song) }
                .onSuccess { showMessage("Download deleted") }
                .onFailureNotCancelled { showMessage("Delete failed: ${it.message}") }
        }
    }

    fun saveAlbum(album: AlbumItem, save: Boolean) {
        viewModelScope.launch {
            runCatching {
                if (save) {
                    dao.saveAlbum(
                        SavedAlbumEntity(album.id, album.title, album.artist, album.year, album.artworkUrl),
                    )
                } else {
                    dao.unsaveAlbum(album.id)
                }
            }
            showMessage(if (save) "Album saved" else "Album removed")
        }
    }

    fun followArtist(artist: ArtistItem, follow: Boolean) {
        viewModelScope.launch {
            runCatching {
                if (follow) {
                    dao.followArtist(FollowedArtistEntity(artist.id, artist.name, artist.artworkUrl))
                } else {
                    dao.unfollowArtist(artist.id)
                }
            }
            showMessage(if (follow) "Following ${artist.name}" else "Unfollowed ${artist.name}")
        }
    }

    // ---- playlists ----
    fun createPlaylist(name: String, thenAdd: Song? = null) {
        if (name.isBlank()) return
        viewModelScope.launch {
            runCatching {
                val id = repo.createPlaylist(name.trim())
                if (thenAdd != null) repo.addToPlaylist(id, thenAdd)
            }.onSuccess { showMessage("Playlist created") }
                .onFailureNotCancelled { showMessage("Create failed: ${it.message}") }
        }
    }

    fun renamePlaylist(playlist: PlaylistEntity, name: String) {
        if (name.isBlank()) return
        viewModelScope.launch {
            runCatching { dao.updatePlaylist(playlist.copy(name = name.trim())) }
        }
    }

    fun deletePlaylist(id: Long) {
        viewModelScope.launch {
            runCatching {
                dao.clearPlaylistSongs(id)
                dao.deletePlaylist(id)
            }.onSuccess { showMessage("Playlist deleted") }
        }
    }

    fun addToPlaylist(playlistId: Long, song: Song) {
        cache(listOf(song))
        viewModelScope.launch {
            runCatching { repo.addToPlaylist(playlistId, song) }
                .onSuccess { showMessage("Added to playlist") }
                .onFailureNotCancelled { showMessage("Add failed: ${it.message}") }
        }
    }

    fun removeFromPlaylist(playlistId: Long, songId: String) {
        viewModelScope.launch {
            runCatching { dao.removePlaylistSong(playlistId, songId) }
        }
    }

    /** Persist a new order by rewriting playlist_songs positions. */
    fun reorderPlaylist(playlistId: Long, orderedSongIds: List<String>) {
        viewModelScope.launch {
            runCatching {
                orderedSongIds.forEachIndexed { index, songId ->
                    dao.insertPlaylistSong(
                        com.sahalikhon.shirabe.data.db.PlaylistSongEntity(playlistId, songId, index),
                    )
                }
            }
        }
    }

    // ---- lyrics ----
    fun loadLyrics(forceRefresh: Boolean = false) {
        val song = _currentSong.value ?: return
        lyricsJob?.cancel()
        lyricsJob = viewModelScope.launch {
            _lyricsLoading.value = true
            val result = runCatching {
                repo.lyricsRepo.lyrics(song, forceRefresh = forceRefresh)
            }
            if (!isActive) return@launch
            result
                .onSuccess { _lyrics.value = it }
                .onFailureNotCancelled {
                    _lyrics.value = Lyrics()
                    showMessage("Lyrics failed: ${it.message}")
                }
            _lyricsLoading.value = false
        }
    }

    // ---- "More like this" ----
    /** Drop similar results (and any in-flight lookup) on track change. */
    private fun clearSimilarIfSongChanged(songId: String?) {
        if (similarForSongId == null || similarForSongId == songId) return
        similarGeneration++
        similarJob?.cancel()
        similarJob = null
        similarForSongId = null
        _similarSongs.value = emptyList()
        _similarLoading.value = false
    }

    /**
     * Similar tracks for the current song, mapped back to playable
     * songs via search (first hit each, at most 10, sequential so a
     * slow network does not fan out). A new call or a track change
     * cancels the previous lookup.
     */
    fun loadSimilar() {
        val song = _currentSong.value ?: return
        similarJob?.cancel()
        val generation = ++similarGeneration
        similarForSongId = song.id
        similarJob = viewModelScope.launch {
            _similarLoading.value = true
            _similarSongs.value = emptyList()
            try {
                val apiKey = _prefs.value.lastFmApiKey
                val tracks = try {
                    Similar.similar(song, apiKey)
                } catch (error: CancellationException) {
                    throw error
                } catch (_: Exception) {
                    emptyList()
                }
                val found = mutableListOf<Song>()
                for (track in tracks.take(10)) {
                    if (!isActive) return@launch
                    val hit = try {
                        innerTube.search("${track.title} ${track.artist}")
                            .songs.firstOrNull()
                    } catch (error: CancellationException) {
                        throw error
                    } catch (_: Exception) {
                        null
                    }
                    if (hit != null && hit.id != song.id &&
                        found.none { it.id == hit.id }
                    ) {
                        found += hit
                    }
                }
                if (!isActive) return@launch
                cache(found)
                _similarSongs.value = found
                if (found.isEmpty()) {
                    showMessage(
                        if (apiKey.isBlank()) {
                            "No similar songs found. Add a Last.fm API key in " +
                                "Settings > Playback & downloads for better suggestions."
                        } else {
                            "No similar songs found for this track."
                        },
                    )
                }
            } finally {
                // A superseded job must not clear the new job's spinner.
                if (generation == similarGeneration) _similarLoading.value = false
            }
        }
    }

    // ---- sign-in / update / backup ----
    fun saveCookie(cookie: String) {
        viewModelScope.launch {
            val name = _prefs.value.accountName.ifBlank { "YouTube Music" }
            runCatching { settings.setCookie(cookie, name) }
                .onSuccess {
                    showMessage("Signed in")
                    back()
                    loadHome()
                }
                .onFailureNotCancelled { showMessage("Sign-in save failed: ${it.message}") }
        }
    }

    fun signOut() {
        // Clear WebView cookies too, else SignIn poll re-saves the old
        // SAPISID and sign-out silently undoes itself.
        runCatching {
            android.webkit.CookieManager.getInstance().removeAllCookies(null)
            android.webkit.CookieManager.getInstance().flush()
        }
        viewModelScope.launch {
            runCatching { settings.signOut() }
            // Home shelves may be account-personalised: drop the
            // in-memory and on-disk cache, then reload as guest.
            _homeShelves.value = emptyList()
            runCatching { repo.homeCache.clear() }
            loadHome(force = true)
            showMessage("Signed out")
        }
    }

    /**
     * Manual check fills [updateResult]; the silent auto check (init,
     * every 3h when enabled) only messages when a newer release than
     * this build exists. Either way the attempt is timestamped.
     */
    fun checkUpdate(silent: Boolean = false) {
        viewModelScope.launch {
            runCatching { settings.setLastUpdateCheckMs(System.currentTimeMillis()) }
            if (!silent) _updateResult.value = "Checking…"
            val latest = runCatching { UpdateCheck.latestRelease() }.getOrNull()
            if (silent) {
                if (latest != null &&
                    isNewerVersion(latest.first, BuildConfig.VERSION_NAME)
                ) {
                    showMessage("Update available: ${latest.first}")
                }
                return@launch
            }
            _updateResult.value = if (latest == null) {
                "No update info available"
            } else {
                "Latest release: ${latest.first}\n${latest.second}"
            }
        }
    }

    /** Simple semver compare: "v1.2.0" / "1.2" vs current, numeric parts. */
    private fun isNewerVersion(candidate: String, current: String): Boolean {
        fun parts(v: String): List<Int> = v.trim().removePrefix("v").removePrefix("V")
            .substringBefore('-').split('.')
            .map { it.filter { ch -> ch.isDigit() }.toIntOrNull() ?: 0 }
        val a = parts(candidate)
        val b = parts(current)
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrElse(i) { 0 }
            val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return false
    }

    /** Settings backup is the same v2 backup as Atelier > Backup
     *  (library + playlists + settings, no secrets). The old v1
     *  Repo format is import-only legacy now. */
    fun exportTo(uri: Uri) {
        viewModelScope.launch {
            runCatching {
                val ok = com.sahalikhon.shirabe.features.ShirabeBackup
                    .exportToUri(getApplication(), uri)
                if (!ok) error("Could not open file")
            }.onSuccess {
                showMessage(
                    "Backup exported: library, playlists and " +
                        "settings (no sign-in cookie or API keys)",
                )
            }.onFailureNotCancelled {
                showMessage("Export failed: ${it.message}")
            }
        }
    }

    fun importFrom(uri: Uri) {
        viewModelScope.launch {
            runCatching {
                com.sahalikhon.shirabe.features.ShirabeBackup
                    .importFromUri(getApplication(), uri)
            }.onSuccess { summary ->
                showMessage(
                    if (summary == null) {
                        "Import failed: not a Shirabe backup file"
                    } else {
                        buildString {
                            append(
                                "Backup merged: ${summary.songs} songs, " +
                                    "${summary.playlists} playlists, " +
                                    "${summary.albums} albums, " +
                                    "${summary.artists} artists.",
                            )
                            if (summary.settingsApplied) {
                                append(" Settings applied.")
                            }
                            summary.warnings.forEach { append(" $it") }
                        }
                    },
                )
            }.onFailureNotCancelled {
                showMessage("Import failed: ${it.message}")
            }
        }
    }

    // ---- settings setters (thin wrappers so screens stay declarative) ----
    fun updateSettings(block: suspend (Settings) -> Unit) {
        viewModelScope.launch { runCatching { block(settings) } }
    }

    /** Settings change that affects the device-song list: apply, then rescan. */
    fun updateSettingsAndRescan(block: suspend (Settings) -> Unit) {
        viewModelScope.launch {
            runCatching { block(settings) }
            deviceScanned = false
            scanDeviceSongs(force = true)
        }
    }

    override fun onCleared() {
        saveResumePosition()
        controller?.removeListener(playerListener)
        controllerFuture?.let { MediaController.releaseFuture(it) }
        super.onCleared()
    }
}
