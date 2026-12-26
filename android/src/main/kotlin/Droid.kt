package app.bbmplay

import android.Manifest
import android.app.Application
import android.content.*
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.Uri
import android.os.*
import android.provider.MediaStore
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.speech.RecognizerIntent
import android.util.Base64
import androidx.activity.*
import androidx.activity.compose.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontWeight
import androidx.core.content.FileProvider
import app.bbmplay.audio.*
import app.bbmplay.data.*
import app.bbmplay.ui.*
import coil3.request.allowHardware
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

class BbmApplication : Application() {
    val droid by lazy { Droid(this) }; val bbm by lazy { Bbm(droid) }
    override fun onCreate() { super.onCreate(); if (packageName != getProcessName2()) return
        // The service comes to life with the first song, and the widget follows along.
        bbm.scope.launch { bbm.player.state.map { it.playing }.distinctUntilChanged().filter { it }.collect { runCatching { startService(Intent(this@BbmApplication, PlayService::class.java)) }; link() } }
        bbm.scope.launch { combine(bbm.player.queue, bbm.player.state) { q, s -> q.current?.id to s.playing }.distinctUntilChanged().collect { runCatching { Widget.draw(this@BbmApplication, bbm) } } }
    }
    private fun getProcessName2() = if (Build.VERSION.SDK_INT >= 28) getProcessName() else packageName
    private var controller: Any? = null
    /** A connected controller keeps the service's notification in step from the first second. */
    private fun link() { if (controller != null) return; controller = androidx.media3.session.MediaController.Builder(this, androidx.media3.session.SessionToken(this, ComponentName(this, PlayService::class.java))).buildAsync() }
}

class MainActivity : ComponentActivity() {
    private val app get() = (application as BbmApplication).bbm; private val droid get() = (application as BbmApplication).droid
    private var textDone: ((String) -> Unit)? = null; private var saving: Pair<String, (Boolean) -> Unit>? = null; private var heard: ((String) -> Unit)? = null; private var allowed: CompletableDeferred<Boolean>? = null
    private val pick = registerForActivityResult(ActivityResultContracts.OpenDocument()) { u -> val f = textDone; if (u != null && f != null) runCatching { contentResolver.openInputStream(u)!!.use { it.readBytes().decodeToString() } }.onSuccess(f) }
    private val save = registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { u -> val s = saving; if (s != null && u != null) s.second(runCatching { contentResolver.openOutputStream(u, "wt")!!.use { it.write(s.first.toByteArray()) } }.isSuccess) }
    private val voice = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r -> r.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.let { heard?.invoke(it) } }
    private val permit = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r -> allowed?.complete(r.values.any { it }) }
    private val notes = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(b: Bundle?) {
        enableEdgeToEdge(SystemBarStyle.dark(0), SystemBarStyle.dark(0)); if (Build.VERSION.SDK_INT >= 29) window.isNavigationBarContrastEnforced = false
        super.onCreate(b); droid.activity = this
        setContent {
            val d = app.library.data.collectAsStateIn(); val light = d.settings.look == Look.Light && !app.nav.open || d.settings.look == Look.System && !androidx.compose.foundation.isSystemInDarkTheme() && !app.nav.open
            androidx.compose.runtime.SideEffect { androidx.core.view.WindowCompat.getInsetsController(window, window.decorView).let { it.isAppearanceLightStatusBars = light; it.isAppearanceLightNavigationBars = light } }
            BackHandler(app.nav.canBack) { app.nav.back() }
            BbmApp(app)
        }
        if (b == null) read(intent)
        if (Build.VERSION.SDK_INT >= 33 && !BuildConfig.TV) lifecycle.addObserver(androidx.lifecycle.LifecycleEventObserver { _, e -> if (e == androidx.lifecycle.Lifecycle.Event.ON_RESUME) app.scope.launch { app.player.state.first { it.playing }; if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED && !asked) { asked = true; runCatching { notes.launch(Manifest.permission.POST_NOTIFICATIONS) } } } })
    }
    private var asked = false
    override fun onNewIntent(i: Intent) { super.onNewIntent(i); setIntent(i); read(i) }
    private fun read(i: Intent?) { i ?: return; if (i.getBooleanExtra("player", false)) app.nav.open = true
        val t = if (i.action == Intent.ACTION_VIEW) i.dataString else if (i.action == Intent.ACTION_SEND) i.getStringExtra(Intent.EXTRA_TEXT) else null; if (t != null && !app.link(t)) app.say("This link can't be opened here")
        if (i.action == MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH) { val q = i.getStringExtra(SearchManagerQuery).orEmpty(); app.scope.launch { runCatching { if (q.isBlank()) myStation(app) else YtMusic.search(q, SearchKind.Songs).entries.filterIsInstance<Song>().firstOrNull()?.let { app.player.playRadio(it.track, "Search: $q") } } } } }
    override fun onStop() { super.onStop(); app.scope.launch(Dispatchers.IO) { app.library.save() } }
    override fun onDestroy() { if (droid.activity === this) droid.activity = null; super.onDestroy() }
    fun open(f: (String) -> Unit) { textDone = f; runCatching { pick.launch(arrayOf("*/*")) }.onFailure { app.say("No file picker on this device") } }
    fun write(name: String, text: String, f: (Boolean) -> Unit) { saving = text to f; runCatching { save.launch(name) }.onFailure { app.say("No file picker on this device") } }
    fun hear(f: (String) -> Unit) { heard = f; runCatching { voice.launch(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_WEB_SEARCH).putExtra(RecognizerIntent.EXTRA_PROMPT, "A song, an artist or a line you remember")) }.onFailure { app.say("This device has no speech recognition") } }
    suspend fun allow(vararg p: String): Boolean { if (p.any { checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }) return true; val d = CompletableDeferred<Boolean>(); allowed = d; permit.launch(arrayOf(*p)); return d.await() }
    private companion object { const val SearchManagerQuery = "query" }
}
@androidx.compose.runtime.Composable private fun StateFlow<LibraryData>.collectAsStateIn(): LibraryData { val s = androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(value) }; androidx.compose.runtime.LaunchedEffect(this) { collect { s.value = it } }; return s.value }

/** Phones, tablets and televisions. */
class Droid(private val c: Context) : Platform {
    var activity: MainActivity? = null
    override val form = if (BuildConfig.TV) Form.Tv else Form.Phone
    override val version: String = BuildConfig.VERSION_NAME
    override val dir = File(c.filesDir, "library"); override val cache: File = c.cacheDir
    override val country: String get() = (c.getSystemService(android.telephony.TelephonyManager::class.java)?.networkCountryIso?.uppercase()?.ifEmpty { null } ?: java.util.Locale.getDefault().country).ifEmpty { "US" }
    override val language: String get() = java.util.Locale.getDefault().language
    override val blurs = Build.VERSION.SDK_INT >= 31
    override val hasVoice get() = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).resolveActivity(c.packageManager) != null
    override fun font(weight: FontWeight) = Font(when (weight.weight) { 400 -> R.font.figtree_400; 500 -> R.font.figtree_500; 600 -> R.font.figtree_600; 700 -> R.font.figtree_700; else -> R.font.figtree_800 }, weight)
    override fun engine(cache: SongCache, key: (Track) -> String): Engine = ExoEngine(c, cache, key, BuildConfig.TV)
    override fun metered() = c.getSystemService(ConnectivityManager::class.java)?.isActiveNetworkMetered == true
    private fun go(i: Intent) = runCatching { c.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess
    override fun open(url: String) { go(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
    override fun share(title: String, text: String) { go(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), title)) }
    override fun copy(text: String) { c.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("BBM-play", text)) }
    override fun pickText(done: (String) -> Unit) { activity?.open(done) }
    override fun saveText(name: String, text: String, done: (Boolean) -> Unit) { activity?.write(name, text, done) }
    override fun listen(done: (String) -> Unit) { activity?.hear(done) }
    override fun tick() { activity?.window?.decorView?.performHapticFeedback(android.view.HapticFeedbackConstants.CONTEXT_CLICK) }
    override fun soft(b: coil3.request.ImageRequest.Builder) = b.allowHardware(false)

    override suspend fun ownMusic(folders: List<String>): List<Track> {
        if (activity?.allow(if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE) != true) return emptyList()
        return withContext(Dispatchers.IO) { val out = ArrayList<Track>(); val m = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
            c.contentResolver.query(m, arrayOf("_id", "title", "artist", "album", "album_id", "duration", "mime_type", "_size", "year"), "is_music != 0 AND duration > 20000", null, "date_added DESC")?.use { q -> while (q.moveToNext()) { val id = q.getLong(0); val sec = (q.getLong(5) / 1000).toInt(); val kind = q.getString(6).orEmpty().substringAfter('/').removePrefix("x-"); val kb = if (sec > 0) (q.getLong(7) * 8 / 1000 / sec).toInt() else 0
                val name = when { "flac" in kind -> "FLAC"; "wav" in kind -> "WAV"; "alac" in kind -> "ALAC"; "mpeg" in kind -> "MP3"; "mp4" in kind || "aac" in kind || "m4a" in kind -> "AAC"; else -> kind.uppercase() }
                out += Track(ContentUris.withAppendedId(m, id).toString(), q.getString(1).orEmpty(), listOfNotNull(q.getString(2)?.takeIf { it != "<unknown>" }?.let { Ref(it) }), q.getString(3)?.let { Ref(it) }, "content://media/external/audio/albumart/${q.getLong(4)}", sec, source = Source.File, quality = name + if (name == "FLAC" && kb > 1500) " 24-bit" else " $kb kbps", year = q.getInt(8).takeIf { it > 0 }?.toString()) } }
            out }
    }

    // ---- yt-dlp and FFmpeg travel with the app
    private val once = Mutex(); private var ready = false
    private suspend fun ready() = once.withLock { if (!ready) { withContext(Dispatchers.IO) { YoutubeDL.init(c); FFmpeg.init(c) }; ready = true } }
    override suspend fun second(id: String): List<Stream> { ready(); val p = c.getSharedPreferences("reader", 0)
        if (System.currentTimeMillis() - p.getLong("at", 0) > 3 * 86_400_000L) withTimeoutOrNull(40_000) { withContext(Dispatchers.IO) { runCatching { YoutubeDL.updateYoutubeDL(c, YoutubeDL.UpdateChannel.STABLE) }.onSuccess { p.edit().putLong("at", System.currentTimeMillis()).apply() } } }
        val run = java.util.UUID.randomUUID().toString()
        return try { runInterruptible(Dispatchers.IO) { parseReader(YoutubeDL.execute(YoutubeDLRequest("https://www.youtube.com/watch?v=$id").addOption("--dump-single-json").addOption("--no-playlist").addOption("--no-warnings"), run, null).out) } } finally { YoutubeDL.destroyProcessById(run) } }
    private fun ffmpeg(a: List<String>): Boolean { val base = File(c.noBackupFilesDir, "youtubedl-android/packages"); val p = ProcessBuilder(listOf(File(c.applicationInfo.nativeLibraryDir, "libffmpeg.so").path, "-nostdin") + a).redirectErrorStream(true); p.environment()["LD_LIBRARY_PATH"] = "$base/python/usr/lib:$base/ffmpeg/usr/lib"; p.environment()["TMPDIR"] = c.cacheDir.path; val x = p.start(); x.inputStream.readBytes(); return x.waitFor() == 0 }
    override suspend fun store(song: File, t: Track, codec: String): String { val lyrics = withTimeoutOrNull(8000) { runCatching { LyricsFinder.find(t) }.getOrNull() }; val tags = runCatching { ready() }.isSuccess
        if (Build.VERSION.SDK_INT < 29) activity?.allow(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        return withContext(Dispatchers.IO) { val ext = Tagger.extension(codec); val work = File(c.cacheDir, "tags-${System.nanoTime()}").apply { mkdirs() }; val out = File(work, "song.$ext")
            val cover = t.art?.takeIf { it.startsWith("http") }?.let { runCatching { Net.media.newCall(Net.request(YtMusic.sized(it, 800))).execute().use { r -> if (r.isSuccessful) r.body.bytes() else null } }.getOrNull() }?.takeIf { it.size > 3 && it[0] == 0xFF.toByte() && it[1] == 0xD8.toByte() }
            try { val done = tags && (runCatching { Tagger.write(song, out, t, codec, cover, lyrics, work, ::ffmpeg) }.getOrDefault(false)); val from = if (done) out else song
                if (Build.VERSION.SDK_INT >= 29) { val mime = when (ext) { "opus" -> if (done) "audio/ogg" else "audio/webm"; "m4a" -> "audio/mp4"; "flac" -> "audio/flac"; "mp3" -> "audio/mpeg"; else -> "audio/x-matroska" }; val r = c.contentResolver; val u = r.insert(MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), ContentValues().apply { put("_display_name", "${Tagger.name(t)}.$ext"); put("mime_type", mime); put("relative_path", "Music/BBM-play"); put("is_pending", 1); put("title", t.title); put("artist", t.artist) }) ?: throw java.io.IOException("No room in the music folder")
                    try { r.openOutputStream(u)!!.use { o -> from.inputStream().use { it.copyTo(o) } }; r.update(u, ContentValues().apply { put("is_pending", 0) }, null, null) } catch (e: Exception) { r.delete(u, null, null); throw e }; u.toString() }
                else { @Suppress("DEPRECATION") val d = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC), "BBM-play").apply { mkdirs() }; val f = File(d, "${Tagger.name(t)}.$ext"); from.copyTo(f, true); android.media.MediaScannerConnection.scanFile(c, arrayOf(f.path), null, null); f.path } } finally { work.deleteRecursively() } } }
    override fun remove(file: String) { runCatching { if (file.startsWith("content:")) c.contentResolver.delete(Uri.parse(file), null, null) else File(file).takeIf { it.parentFile?.name == "BBM-play" }?.delete() } }

    // ---- the server's password, locked with a key that never leaves the phone's safe
    private val box = c.getSharedPreferences("private", 0)
    private fun key(): SecretKey { val k = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }; (k.getKey("bbm", null) as? SecretKey)?.let { return it }; return KeyGenerator.getInstance("AES", "AndroidKeyStore").apply { init(KeyGenParameterSpec.Builder("bbm", KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT).setBlockModes("GCM").setEncryptionPaddings("NoPadding").build()) }.generateKey() }
    private val open = HashMap<String, String?>()
    override fun secret(key: String): String? = open.getOrPut(key) { box.getString(key, null)?.let { s -> runCatching { val b = Base64.decode(s, 0); Cipher.getInstance("AES/GCM/NoPadding").run { init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, b, 0, 12)); String(doFinal(b, 12, b.size - 12)) } }.getOrNull() } }
    override fun secret(key: String, value: String?) { open[key] = value; if (value == null) box.edit().remove(key).apply() else { val x = Cipher.getInstance("AES/GCM/NoPadding"); x.init(Cipher.ENCRYPT_MODE, key()); box.edit().putString(key, Base64.encodeToString(x.iv + x.doFinal(value.toByteArray()), Base64.NO_WRAP)).apply() } }

    override fun updateFile(names: List<String>) = names.firstOrNull { it.endsWith(".apk") && ("Android-TV" in it) == BuildConfig.TV }
    override fun install(file: File) { val u = FileProvider.getUriForFile(c, "${c.packageName}.files", file); go(Intent(Intent.ACTION_VIEW).setDataAndType(u, "application/vnd.android.package-archive").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)) }
    override fun licences() = runCatching { c.assets.open("LICENCES.txt").use { it.readBytes().decodeToString() } }.getOrDefault("")
}
