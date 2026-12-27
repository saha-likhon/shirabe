package app.bbmplay.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import okhttp3.Cache
import okhttp3.Dns
import okhttp3.HttpUrl.Companion.toHttpUrl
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

/** The app's own connections. Nothing here reports to anyone: only the services that a page needs are asked. */
object Net {
    const val BROWSER = "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:140.0) Gecko/20100101 Firefox/140.0"
    const val APP = "1-wave"
    @Volatile var cacheDir: File? = null

    /** The network's own names first; encrypted DNS when they fail or lead nowhere. */
    private object Names : Dns {
        val plain by lazy { OkHttpClient.Builder().connectTimeout(8, TimeUnit.SECONDS).build() }
        val secure by lazy {
            DnsOverHttps.Builder().client(plain).url("https://cloudflare-dns.com/dns-query".toHttpUrl())
                .bootstrapDnsHosts(InetAddress.getByName("1.1.1.1"), InetAddress.getByName("1.0.0.1")).build()
        }
        override fun lookup(hostname: String): List<InetAddress> {
            val own = runCatching { Dns.SYSTEM.lookup(hostname) }
            own.getOrNull()?.takeIf { l -> l.isNotEmpty() && l.none { it.isAnyLocalAddress || (it.isLoopbackAddress && hostname != "localhost") } }?.let { return it }
            return runCatching { secure.lookup(hostname) }.getOrElse { throw own.exceptionOrNull() as? IOException ?: it }
        }
    }

    val client: OkHttpClient by lazy {
        OkHttpClient.Builder().dns(Names).connectTimeout(12, TimeUnit.SECONDS).readTimeout(25, TimeUnit.SECONDS)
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
    private suspend fun once(url: String, headers: Map<String, String>, body: String?) = runInterruptible(Dispatchers.IO) {
        client.newCall(request(url, headers, body)).execute().use { r -> if (!r.isSuccessful) throw HttpError(r.code, url); r.body.string() }
    }
    suspend fun json(url: String, headers: Map<String, String> = emptyMap(), body: String? = null, tries: Int = 3) = /* Never on the screen's thread: the answers are large. */ withContext(Dispatchers.Default) { json.parseToJsonElement(text(url, headers, body, tries)) }
    /** The address that a short link leads to. */
    suspend fun where(url: String): String = runInterruptible(Dispatchers.IO) { client.newCall(request(url, mapOf("User-Agent" to BROWSER))).execute().use { it.request.url.toString() } }
    fun enc(s: String): String = java.net.URLEncoder.encode(s, "UTF-8").replace("+", "%20")
}
