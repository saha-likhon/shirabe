package app.bbmplay.data

import app.bbmplay.audio.Stream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.MediaType.Companion.toMediaType

/**
 * InnerTube player fallback chain, ported from the old app tree's
 * InnerTube.resolveStream (Hibiki, GPL-3.0, credited in README;
 * protocol/client values adapted). The live build only had NewPipe ->
 * yt-dlp, and both answer a bot check ("confirm you're not a bot") on
 * some networks with no next client to try, so playback dead-ended.
 * Here: signed-in cookie clients first, then guest VISIONOS, visitor
 * rotation only on LOGIN_REQUIRED, then the rest of the chain.
 */
object PlayerChain {
    private data class Client(
        val label: String, val name: String, val version: String, val id: String,
        val ua: String, val host: String = "www.youtube.com",
        val login: Boolean = true, val osName: String? = null, val osVersion: String? = null,
        val make: String? = null, val model: String? = null, val sdk: Int? = null,
        val platform: String? = null,
    )
    private val WEB_REMIX = Client("WEB_REMIX", "WEB_REMIX", "1.20260120.01.00", "67",
        "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36", "music.youtube.com")
    private val VISIONOS = Client("VISIONOS", "VISIONOS", "1.02", "101",
        "Mozilla/5.0 (Macintosh; Intel Mac OS X 15_7_3) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/26.0 Safari/605.1.15",
        "music.youtube.com", false, "visionOS", "26.5.23O471", "Apple", "RealityDevice17,1")
    private val VISIONOS_01 = Client("VISIONOS_0_1", "VISIONOS", "0.1", "101",
        "Mozilla/5.0 (Macintosh; Intel Mac OS X 14_6) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.5 Safari/605.1.15",
        "music.youtube.com", false, "VISION_OS", "1.3", "Apple", "RealityDevice14,1", platform = "MOBILE")
    private val VISIONOS_104 = VISIONOS.copy(label = "VISIONOS2", version = "1.04",
        ua = "com.google.visionos.youtube/1.04(RealityDevice17,1; U; CPU visionOS 26_6_0 like Mac OS X; US)", osVersion = "26.6.0.23O770")
    private val IOS_PRODUCER = Client("IOS_PRODUCER", "IOS_PRODUCER", "0.147.945", "92",
        "com.google.ios.youtubeproducer/0.147.945 (iPhone16,2; U; CPU iOS 18_3_2 like Mac OS X;)",
        login = false, osName = "iPhone", osVersion = "18.3.2.22D82", make = "Apple", model = "iPhone16,2")
    private val IOS_PRODUCER_010 = IOS_PRODUCER.copy(label = "IOS_PRODUCER_0_10", version = "0.10",
        ua = "com.google.ios.youtubeproducer/0.10 (iPhone16,2; U; CPU iOS 18_6_2 like Mac OS X;)", osVersion = "18.6.2.22G100")
    private val ANDROID_VR = Client("ANDROID_VR", "ANDROID_VR", "1.65.10", "28",
        "com.google.android.apps.youtube.vr.oculus/1.65.10 (Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip",
        "music.youtube.com", false, "Android", "12L", "Oculus", "Quest 3", sdk = 32)
    private val IOS = Client("IOS", "IOS", "20.10.4", "5",
        "com.google.ios.youtube/20.10.4 (iPhone16,2; U; CPU iOS 18_3_2 like Mac OS X;)",
        login = false, osName = "iOS", osVersion = "18.3.2", make = "Apple", model = "iPhone16,2")
    private val ANDROID = Client("ANDROID", "ANDROID", "20.10.38", "3",
        "com.google.android.youtube/20.10.38 (Linux; U; Android 14; Pixel 8)",
        osName = "Android", osVersion = "14", make = "Google", model = "Pixel 8", sdk = 34)
    private val WEB_SAFARI = Client("WEB_SAFARI", "WEB", "2.20260708.00.00", "1",
        "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/15.5 Safari/605.1.15,gzip(gfe)")
    private val TV = Client("TVHTML5", "TVHTML5", "5.20260707", "7",
        "Mozilla/5.0 (SMART-TV; Linux; Tizen 2.4.0) AppleWebKit/538.1 (KHTML, like Gecko) Version/2.4.0 TV Safari/538.1",
        osName = "Tizen", osVersion = "2.4.0", make = "Samsung", model = "UKS9800")

    private val http get() = Net.client.newBuilder()
        .connectTimeout(4, java.util.concurrent.TimeUnit.SECONDS)
        .readTimeout(8, java.util.concurrent.TimeUnit.SECONDS).build()

    /** Every direct audio format the first working client offers, probed. Empty if all refuse. */
    suspend fun streams(id: String): List<Stream> {
        val reasons = mutableListOf<String>()
        suspend fun attempt(c: Client, visitor: String? = null): List<Stream> {
            val (list, why) = try { withClient(id, c, visitor) }
                catch (e: CancellationException) { throw e }
                catch (e: Exception) { emptyList<Stream>() to "client error ${e.javaClass.simpleName}" }
            if (list.isEmpty()) { reasons += "${c.label}: $why"; AppLog.warn("stream", "Player chain $id ${c.label} failed: $why") }
            else AppLog.info("stream", "Player chain $id via ${c.label}: ${list.size} formats")
            return list
        }
        if (YtMusic.visitor.isNullOrBlank()) refreshVisitor()
        val signedIn = YtMusic.cookie?.contains("SAPISID") == true
        if (signedIn) {
            attempt(WEB_REMIX).takeIf { it.isNotEmpty() }?.let { return it }
            attempt(TV).takeIf { it.isNotEmpty() }?.let { return it }
        }
        attempt(VISIONOS_01).takeIf { it.isNotEmpty() }?.let { return it }
        attempt(VISIONOS).takeIf { it.isNotEmpty() }?.let { return it }
        // Rotate the visitor ONLY on a bot-check refusal; other failures
        // say nothing about the visitor and rotating burns a good one.
        if (reasons.any { "LOGIN_REQUIRED" in it }) {
            for (candidate in freshVisitors()) {
                val list = attempt(VISIONOS_01, candidate)
                if (list.isNotEmpty()) { YtMusic.visitor = candidate; return list }
            }
            val fresh = refreshVisitor(force = true)
            if (fresh.isNotBlank() && fresh != YtMusic.visitor) {
                val list = attempt(VISIONOS, fresh)
                if (list.isNotEmpty()) { YtMusic.visitor = fresh; return list }
            }
        }
        for (c in listOf(IOS_PRODUCER, VISIONOS_104, ANDROID_VR, IOS, ANDROID, WEB_SAFARI)) {
            attempt(c).takeIf { it.isNotEmpty() }?.let { return it }
        }
        if (!signedIn) {
            attempt(TV).takeIf { it.isNotEmpty() }?.let { return it }
            attempt(WEB_REMIX).takeIf { it.isNotEmpty() }?.let { return it }
        }
        attempt(IOS_PRODUCER_010).takeIf { it.isNotEmpty() }?.let { return it }
        AppLog.error("stream", "Player chain exhausted for $id: ${reasons.joinToString("; ")}")
        return emptyList()
    }

    private suspend fun withClient(id: String, c: Client, visitorOverride: String?): Pair<List<Stream>, String> {
        val visitor = visitorOverride ?: YtMusic.visitor.orEmpty()
        val payload = buildJsonObject {
            putJsonObject("context") {
                putJsonObject("client") {
                    put("clientName", c.name); put("clientVersion", c.version)
                    put("hl", YtMusic.language); put("gl", YtMusic.region)
                    c.sdk?.let { put("androidSdkVersion", it) }
                    c.osName?.let { put("osName", it) }; c.osVersion?.let { put("osVersion", it) }
                    c.make?.let { put("deviceMake", it) }; c.model?.let { put("deviceModel", it) }
                    c.platform?.let { put("platform", it) }
                    if (visitor.isNotBlank()) put("visitorData", visitor)
                }
                if (c.login) putJsonObject("user") { }
            }
            put("videoId", id); put("contentCheckOk", true); put("racyCheckOk", true)
            putJsonObject("playbackContext") { putJsonObject("contentPlaybackContext") { put("vis", 0); put("splay", false) } }
        }
        val root = runInterruptible(Dispatchers.IO) {
            val b = Request.Builder()
                .url("https://${c.host}/youtubei/v1/player?key=$API_KEY&prettyPrint=false")
                .header("Content-Type", "application/json")
                .header("X-Goog-Api-Format-Version", "2")
                .header("X-YouTube-Client-Name", c.id)
                .header("X-YouTube-Client-Version", c.version)
                .header("Origin", "https://${c.host}").header("X-Origin", "https://${c.host}")
                .header("Referer", "https://${c.host}/").header("User-Agent", c.ua)
            if (!c.login) b.header("Connection", "close")
            if (visitor.isNotBlank()) b.header("X-Goog-Visitor-Id", visitor)
            if (c.login) YtMusic.authHeaders().forEach { (k, v) -> b.header(k, v) }
            http.newCall(b.post(payload.toString().toRequestBody(JSON)).build()).execute().use { r ->
                if (!r.isSuccessful) null to r.code else
                    (runCatching { json.parseToJsonElement(r.body.string()) }.getOrNull() to r.code)
            }
        }
        val (el, code) = root
        if (el == null) return emptyList<Stream>() to if (code == 0) "network error" else "HTTP $code"
        if (YtMusic.visitor.isNullOrBlank()) el.at("responseContext", "visitorData").str
            ?.let { YtMusic.visitor = java.net.URLDecoder.decode(it, "UTF-8") }
        val status = el.at("playabilityStatus", "status").str
        if (status != null && status != "OK") {
            val reason = el.at("playabilityStatus", "reason").str
            return emptyList<Stream>() to if (reason.isNullOrBlank()) status else "$status ($reason)"
        }
        val data = el["streamingData"] ?: return emptyList<Stream>() to "no streamingData"
        var ciphered = false
        fun formats(key: String) = data[key].list.mapNotNull { f ->
            if (f["signatureCipher"].str != null || f["cipher"].str != null) { ciphered = true; return@mapNotNull null }
            val url = f["url"].str?.takeIf { it.startsWith("https://") } ?: return@mapNotNull null
            val mime = f["mimeType"].str.orEmpty()
            Triple(url, mime, (f["bitrate"].str?.toIntOrNull() ?: 0) / 1000)
        }
        val audio = formats("adaptiveFormats").filter { it.second.startsWith("audio") }
        val progressive = formats("formats").filter { it.second.startsWith("audio") || it.second.startsWith("video") }
        val candidates = (audio.sortedByDescending { it.third } + progressive).distinctBy { it.first }
        val ok = mutableListOf<Stream>()
        for ((url, mime, kbps) in candidates.take(8)) {
            if (probe(url, c.ua) == null)
                ok += Stream(url, if ("opus" in mime) "Opus" else "AAC", kbps, headers = mapOf("User-Agent" to c.ua))
        }
        if (ok.isNotEmpty()) return ok to ""
        data["hlsManifestUrl"].str?.takeIf { it.startsWith("https://") }?.let { hls ->
            if (probe(hls, c.ua) == null) return listOf(Stream(hls, "AAC", headers = mapOf("User-Agent" to c.ua), hls = true)) to ""
        }
        return emptyList<Stream>() to when {
            candidates.isEmpty() && ciphered -> "ciphered formats only"
            candidates.isEmpty() -> "no direct audio format"
            else -> "stream probe rejected"
        }
    }

    /** Ranged GET with the player's own UA; null = playable. Deep probe catches 403-after-1MB. */
    private suspend fun probe(url: String, ua: String): String? = runInterruptible(Dispatchers.IO) {
        runCatching {
            fun range(r: String) = http.newCall(Request.Builder().url(url).header("User-Agent", ua)
                .header("Range", r).build()).execute().use { it.code }
            val first = range("bytes=0-1023")
            if (first != 200 && first != 206) return@runCatching "HTTP $first"
            val deep = range("bytes=1200000-1201023")
            if (deep == 200 || deep == 206 || deep == 416) null else "HTTP $deep at 1.2MB"
        }.getOrElse { if (it is CancellationException) throw it; "network error" }
    }

    /** Fresh anonymous visitors from sw.js_data; each call mints a new one. */
    private suspend fun freshVisitors(): List<String> = withContext(Dispatchers.IO) {
        val out = mutableListOf<String>()
        repeat(3) {
            runCatching {
                val text = http.newCall(Request.Builder().url("https://www.youtube.com/sw.js_data")
                    .header("User-Agent", Net.BROWSER).header("Accept", "application/json,text/plain,*/*")
                    .header("Connection", "close").build()).execute().use { r ->
                    if (!r.isSuccessful) null else r.body.string()
                } ?: return@runCatching
                val root = json.parseToJsonElement(text.substringAfter("\n", text)) as? JsonArray
                val vd = root?.at(0, 2, 0, 0, 13).str
                if (!vd.isNullOrBlank()) java.net.URLDecoder.decode(vd, "UTF-8")
                    .takeIf { it !in out && it != YtMusic.visitor }?.let { out += it }
            }
        }
        out
    }

    /** Server-issued visitor via visitor_id, homepage scrape as fallback. */
    private suspend fun refreshVisitor(force: Boolean = false): String {
        if (!force && !YtMusic.visitor.isNullOrBlank()) return YtMusic.visitor!!
        val fresh: String = runInterruptible(Dispatchers.IO) {
            val result: Result<String> = runCatching {
                val payload = buildJsonObject { putJsonObject("context") { putJsonObject("client") {
                    put("clientName", "WEB"); put("clientVersion", WEB_SAFARI.version)
                    put("hl", "en"); put("gl", YtMusic.region) } } } }
                val endpointText: String? = http.newCall(Request.Builder()
                    .url("https://www.youtube.com/youtubei/v1/visitor_id?prettyPrint=false")
                    .header("Content-Type", "application/json").header("User-Agent", WEB_SAFARI.ua)
                    .post(payload.toString().toRequestBody(JSON)).build()).execute().use { r ->
                    if (r.isSuccessful) r.body.string() else null
                }
                var vd: String? = endpointText?.let { json.parseToJsonElement(it).at("responseContext", "visitorData").str }
                if (vd.isNullOrBlank()) {
                    val html: String? = http.newCall(Request.Builder().url("https://music.youtube.com/")
                        .header("User-Agent", WEB_REMIX.ua).build()).execute().use { r ->
                        if (r.isSuccessful) r.body.string() else null
                    }
                    vd = html?.let { Regex("\"visitorData\":\"([^\"]+)\"").find(it)?.groupValues?.get(1) }
                }
                java.net.URLDecoder.decode(vd.orEmpty(), "UTF-8")
            }
            result.getOrDefault("")
        }
        if (fresh.isNotBlank() && !force) YtMusic.visitor = fresh
        return fresh
    }

    private val JSON = "application/json".toMediaType()
    // Public InnerTube API key used by the YouTube Music web client.
    private const val API_KEY = "AIzaSyC9XL3ZjWddXya6X74dJoCTL-WEYFDNX30"
}
