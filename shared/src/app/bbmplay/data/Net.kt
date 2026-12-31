package app.bbmplay.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import okhttp3.Cache
import okhttp3.Dns
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.dnsoverhttps.DnsOverHttps
import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.util.concurrent.TimeUnit

class HttpError(val code: Int, url: String) : IOException("$code from ${url.substringAfter("//").substringBefore('/')}")

/** Keep local addresses and private music servers on the device's resolver. */
internal class AppDns(
    private val system: Dns,
    private val encrypted: (DnsMode) -> Dns,
) : Dns {
    private data class Policy(val mode: DnsMode, val server: String?)
    @Volatile private var policy = Policy(DnsMode.System, null)
    private val localSuffixes = setOf("local", "localhost", "lan", "home", "internal", "intranet",
        "corp", "private", "localdomain", "arpa", "onion", "invalid", "test")

    fun configure(mode: DnsMode, serverUrl: String) {
        policy = Policy(mode, serverUrl.toHttpUrlOrNull()?.host?.trimEnd('.'))
    }

    override fun lookup(hostname: String): List<InetAddress> {
        val active = policy
        if (active.mode == DnsMode.System) return system.lookup(hostname)
        val host = hostname.trimEnd('.').lowercase()
        if (host == active.server || '.' !in host || ':' in host ||
            host.all { it.isDigit() || it == '.' } || host.substringAfterLast('.') in localSuffixes
        ) return system.lookup(hostname)
        // Do not silently retry a failed HTTPS lookup with plaintext DNS.
        return encrypted(active.mode).lookup(hostname)
    }
}

/** Shared network settings for Shirabe's OkHttp clients. */
object Net {
    const val BROWSER = "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:140.0) Gecko/20100101 Firefox/140.0"
    const val APP = "Shirabe"
    @Volatile var cacheDir: File? = null

    // Separate dispatcher and no disk cache for DNS requests. POST keeps names out of URLs.
    private val dnsClient by lazy {
        OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
            .callTimeout(8, TimeUnit.SECONDS).build()
    }
    private fun resolver(url: String, first: String, second: String): Dns =
        DnsOverHttps.Builder().client(dnsClient).url(url.toHttpUrl()).post(true)
            .bootstrapDnsHosts(InetAddress.getByName(first), InetAddress.getByName(second)).build()
    private val cloudflare by lazy { resolver("https://cloudflare-dns.com/dns-query", "1.1.1.1", "1.0.0.1") }
    private val google by lazy { resolver("https://dns.google/dns-query", "8.8.8.8", "8.8.4.4") }
    private val names = AppDns(Dns.SYSTEM) { mode ->
        when (mode) {
            DnsMode.System -> Dns.SYSTEM
            DnsMode.Cloudflare -> cloudflare
            DnsMode.Google -> google
        }
    }
    internal fun configureDns(settings: Settings) = names.configure(settings.dns, settings.serverHost)

    val client: OkHttpClient by lazy {
        OkHttpClient.Builder().dns(names).connectTimeout(12, TimeUnit.SECONDS).readTimeout(25, TimeUnit.SECONDS)
            .apply { cacheDir?.let { cache(Cache(File(it, "http"), 48L shl 20)) } }.build()
    }
    val media: OkHttpClient by lazy { client.newBuilder().cache(null).readTimeout(20, TimeUnit.SECONDS).build() }

    fun request(url: String, headers: Map<String, String> = emptyMap(), body: String? = null) = Request.Builder().url(url)
        .header("User-Agent", APP).apply { headers.forEach { (k, v) -> header(k, v) }; body?.let { post(it.toRequestBody(JSON)) } }.build()
    private val JSON = "application/json".toMediaType()

    /** Reads [url] as text. A hiccup (refused for a moment, too many requests, a dropped line) is tried again. */
    suspend fun text(url: String, headers: Map<String, String> = emptyMap(), body: String? = null, tries: Int = 3): String {
        var wait = 350L
        repeat(tries - 1) {
            try { return once(url, headers, body) } catch (e: CancellationException) { throw e } catch (e: HttpError) {
                if (e.code != 403 && e.code != 429 && e.code < 500) throw e
            } catch (_: IOException) {}
            delay(wait); wait *= 3
        }
        return once(url, headers, body)
    }
    private val localServer by lazy { client.newBuilder().dns(Dns.SYSTEM).build() }
    private suspend fun once(url: String, headers: Map<String, String>, body: String?) = runInterruptible(Dispatchers.IO) {
        val req = request(url, headers, body)
        // The first server check happens before its address has been saved.
        val transport = if (req.url.encodedPath.endsWith("/rest/ping.view")) localServer else client
        transport.newCall(req).execute().use { r -> if (!r.isSuccessful) throw HttpError(r.code, url); r.body.string() }
    }
    suspend fun json(url: String, headers: Map<String, String> = emptyMap(), body: String? = null, tries: Int = 3) = /* Never on the screen's thread: the answers are large. */ withContext(Dispatchers.Default) { json.parseToJsonElement(text(url, headers, body, tries)) }
    /** The address that a short link leads to. */
    suspend fun where(url: String): String = runInterruptible(Dispatchers.IO) { client.newCall(request(url, mapOf("User-Agent" to BROWSER))).execute().use { it.request.url.toString() } }
    suspend fun size(url: String): Long = runInterruptible(Dispatchers.IO) { client.newCall(request(url, mapOf("User-Agent" to BROWSER)).newBuilder().head().build()).execute().use { if (!it.isSuccessful) throw HttpError(it.code, url); it.header("Content-Length")?.toLongOrNull() ?: it.body.contentLength() } }
fun enc(s: String): String = java.net.URLEncoder.encode(s, "UTF-8").replace("+", "%20")
}
