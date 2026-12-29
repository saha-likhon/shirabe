package com.sahalikhon.shirabe.data

import java.net.InetAddress
import java.net.UnknownHostException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.Request

/** Encrypted DNS (DNS-over-HTTPS) provider choice. OFF = system DNS. */
enum class DohProvider { OFF, CLOUDFLARE, GOOGLE }

/**
 * DNS-over-HTTPS resolver for the app's OkHttp clients (feature 23).
 *
 * The okhttp-dnsoverhttps artifact is not a dependency, so this is a
 * small JSON-API resolver (RFC 8484 JSON form): A + AAAA queries go
 * to the provider's IP-literal endpoint (1.1.1.1 / 8.8.8.8, whose TLS
 * certificates cover the IP), so resolving the resolver itself never
 * needs plain DNS. Answers are cached for their TTL (capped).
 *
 * Every app OkHttp client is built with `.dns(DohDns)`; the provider
 * is a volatile switch flipped from Settings, so toggling takes
 * effect without rebuilding clients or restarting. When OFF this is
 * exactly [Dns.SYSTEM]. If a DoH query fails (captive portal, blocked
 * endpoint), lookup falls back to the system resolver so the app
 * keeps working — Settings copy says so plainly.
 *
 * Note: ExoPlayer streaming uses Media3's HttpURLConnection data
 * source, which always uses the system resolver; DoH covers search,
 * lyrics, downloads, artwork and the other API clients.
 */
object DohDns : Dns {

    @Volatile
    var provider: DohProvider = DohProvider.OFF
        set(value) {
            field = value
            cache.clear()
        }

    private data class Entry(val addresses: List<InetAddress>, val expiresAtMs: Long)

    private val cache = ConcurrentHashMap<String, Entry>()

    // Bootstrap client: system DNS is fine here because the DoH
    // endpoints below are IP literals (no hostname to resolve).
    private val bootstrap = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(5, TimeUnit.SECONDS)
        .build()

    override fun lookup(hostname: String): List<InetAddress> {
        val active = provider
        if (active == DohProvider.OFF) return Dns.SYSTEM.lookup(hostname)
        // IP literals and local names never go to DoH.
        if (isIpLiteral(hostname) || hostname.endsWith(".local")) {
            return Dns.SYSTEM.lookup(hostname)
        }
        val key = active.name + ":" + hostname.lowercase()
        val now = System.currentTimeMillis()
        cache[key]?.let { if (it.expiresAtMs > now) return it.addresses }
        val resolved = runCatching { queryDoh(active, hostname) }
            .getOrNull()
            ?.takeIf { it.addresses.isNotEmpty() }
        if (resolved == null) {
            // DoH unreachable: fall back so playback/search keep
            // working instead of failing every request.
            return Dns.SYSTEM.lookup(hostname)
        }
        cache[key] = Entry(
            resolved.addresses,
            now + resolved.ttlSec.coerceIn(30, 3600) * 1000L,
        )
        return resolved.addresses
    }

    private fun queryDoh(provider: DohProvider, hostname: String): DohAnswer {
        val endpoint = when (provider) {
            DohProvider.CLOUDFLARE -> "https://1.1.1.1/dns-query"
            DohProvider.GOOGLE -> "https://8.8.8.8/resolve"
            DohProvider.OFF -> throw UnknownHostException(hostname)
        }
        val addresses = mutableListOf<InetAddress>()
        var ttl = 300
        // A (1) then AAAA (28); either may legitimately be empty.
        for (type in listOf(1, 28)) {
            val url = "$endpoint?name=${java.net.URLEncoder.encode(hostname, "UTF-8")}" +
                "&type=$type"
            val request = Request.Builder()
                .url(url)
                .header("Accept", "application/dns-json")
                .build()
            val body = bootstrap.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@use null
                response.body?.string()
            } ?: continue
            val parsed = parseDohJson(body)
            addresses += parsed.addresses
            if (parsed.addresses.isNotEmpty()) {
                ttl = minOf(ttl, parsed.ttlSec)
            }
        }
        if (addresses.isEmpty()) throw UnknownHostException(hostname)
        return DohAnswer(addresses.distinct(), ttl)
    }

    internal fun isIpLiteral(hostname: String): Boolean =
        hostname.contains(':') ||
            hostname.split('.').let { parts ->
                parts.size == 4 && parts.all { it.toIntOrNull() in 0..255 }
            }

    data class DohAnswer(val addresses: List<InetAddress>, val ttlSec: Int)

    /**
     * Parse a dns-json response: Answer[] entries with type 1/28 and
     * an IP in `data`. CNAMEs (type 5) are skipped — the provider
     * includes the final A/AAAA records alongside them.
     */
    internal fun parseDohJson(body: String): DohAnswer {
        val root = runCatching { Json.parseToJsonElement(body).jsonObject }
            .getOrNull() ?: return DohAnswer(emptyList(), 300)
        val answers = root["Answer"] as? JsonArray ?: return DohAnswer(emptyList(), 300)
        val addresses = mutableListOf<InetAddress>()
        var ttl = Int.MAX_VALUE
        for (element in answers) {
            val obj = element as? JsonObject ?: continue
            val type = obj["type"]?.jsonPrimitive?.intOrNull ?: continue
            if (type != 1 && type != 28) continue
            val data = obj["data"]?.jsonPrimitive?.contentOrNull?.trim()
                ?: continue
            // getByName on an IP literal never touches the network.
            val address = runCatching { InetAddress.getByName(data) }
                .getOrNull() ?: continue
            addresses += address
            val entryTtl = obj["TTL"]?.jsonPrimitive?.intOrNull
            if (entryTtl != null && entryTtl > 0) ttl = minOf(ttl, entryTtl)
        }
        return DohAnswer(
            addresses,
            if (ttl == Int.MAX_VALUE) 300 else ttl,
        )
    }
}

/** Shared builder so every feature client honours the DoH setting. */
fun appHttpClient(
    connectTimeoutSec: Long = 10,
    readTimeoutSec: Long = 15,
): OkHttpClient = OkHttpClient.Builder()
    .dns(DohDns)
    .connectTimeout(connectTimeoutSec, TimeUnit.SECONDS)
    .readTimeout(readTimeoutSec, TimeUnit.SECONDS)
    .build()
