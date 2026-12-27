package com.sahalikhon.shirabe.data.innertube

import android.annotation.SuppressLint
import android.content.Context
import android.util.Log
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import java.io.ByteArrayInputStream
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.add
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject

/**
 * Solves YouTube's stream-URL JavaScript challenges (the "n" throttling
 * parameter and the "sig" signature) for ciphered formats returned to
 * web/TV clients.
 *
 * The extraction itself is done by yt-dlp's EJS solver
 * (github.com/yt-dlp/ejs, Unlicense; bundled unmodified under
 * assets/ytsolver together with meriyah (ISC) and astring (MIT), which
 * the solver needs to parse/generate JS). It runs in a throwaway,
 * locked-down WebView used purely as a JS engine: no network, no file
 * or content access, blank page. Approach follows the same pattern as
 * other Android clients using the EJS solver in a WebView.
 *
 * Note: deciphering alone does not guarantee playback — googlevideo
 * may still 403 a deciphered URL when a PO token is required. Callers
 * must probe the resulting URL before handing it to the player.
 */
class JsChallengeSolver(
    private val context: Context,
    private val http: OkHttpClient,
) {
    data class Solutions(val n: Map<String, String>, val signatures: Map<String, String>)

    private val lock = Mutex()
    private var cachedPlayerUrl: String? = null
    private var preprocessed: String? = null
    private val solved = HashMap<String, String>()

    /** Solve [n] and [signatures] challenges; null on any failure. */
    suspend fun solve(
        playerUrl: String,
        n: Set<String>,
        signatures: Set<String>,
    ): Solutions? = lock.withLock {
        runCatching {
            if (playerUrl != cachedPlayerUrl) {
                cachedPlayerUrl = playerUrl
                preprocessed = null
                solved.clear()
            }
            val missingN = n.filter { "n:$it" !in solved }
            val missingSig = signatures.filter { "sig:$it" !in solved }
            if (missingN.isNotEmpty() || missingSig.isNotEmpty()) {
                val input = buildJsonObject {
                    val ready = preprocessed
                    if (ready != null) {
                        put("type", "preprocessed")
                        put("preprocessed_player", ready)
                    } else {
                        put("type", "player")
                        put("player", fetch(playerUrl))
                        put("output_preprocessed", true)
                    }
                    putJsonArray("requests") {
                        if (missingN.isNotEmpty()) {
                            add(buildJsonObject {
                                put("type", "n")
                                putJsonArray("challenges") { missingN.forEach(::add) }
                            })
                        }
                        if (missingSig.isNotEmpty()) {
                            add(buildJsonObject {
                                put("type", "sig")
                                putJsonArray("challenges") { missingSig.forEach(::add) }
                            })
                        }
                    }
                }
                val output = Json.parseToJsonElement(run(input)).jsonObject
                if (output.string("type") != "result") {
                    Log.w(TAG, "solver failed: ${output.string("error")?.take(200)}")
                    return@runCatching null
                }
                output.string("preprocessed_player")?.let { preprocessed = it }
                val responses = (output["responses"] as? JsonArray).orEmpty()
                    .mapNotNull { it as? JsonObject }
                val kinds = listOfNotNull(
                    "n".takeIf { missingN.isNotEmpty() },
                    "sig".takeIf { missingSig.isNotEmpty() },
                )
                kinds.zip(responses).forEach { (kind, response) ->
                    if (response.string("type") != "result") {
                        Log.w(TAG, "solver $kind failed: ${response.string("error")?.take(200)}")
                        return@runCatching null
                    }
                    (response["data"] as? JsonObject)?.forEach { (challenge, value) ->
                        (value as? JsonPrimitive)?.contentOrNull?.let {
                            solved["$kind:$challenge"] = it
                        }
                    }
                }
            }
            if (solved.size > 512) solved.clear()
            Solutions(
                n = n.associateWith { solved["n:$it"] ?: return@runCatching null },
                signatures = signatures.associateWith {
                    solved["sig:$it"] ?: return@runCatching null
                },
            )
        }.onFailure { Log.w(TAG, "solver error: ${it.message}") }.getOrNull()
    }

    private fun JsonObject.string(key: String): String? =
        (this[key] as? JsonPrimitive)?.contentOrNull

    private suspend fun fetch(url: String): String = withContext(Dispatchers.IO) {
        http.newCall(Request.Builder().url(url).build()).execute().use { response ->
            check(response.isSuccessful) { "player script HTTP ${response.code}" }
            response.body?.string() ?: error("empty player script")
        }
    }

    private fun asset(name: String): String =
        context.assets.open("ytsolver/$name").bufferedReader().use { it.readText() }

    @SuppressLint("SetJavaScriptEnabled")
    private suspend fun run(input: JsonObject): String {
        val script = withContext(Dispatchers.IO) {
            buildString {
                append("var require=function(n){if(n==='meriyah')return globalThis.meriyah;")
                append("if(n==='astring')return globalThis.astring;throw new Error(n)};")
                append("if(typeof structuredClone==='undefined'){")
                append("globalThis.structuredClone=function(o){return JSON.parse(JSON.stringify(o))}}")
                append(asset("meriyah.umd.min.js")).append('\n')
                append(asset("astring.min.js")).append('\n')
                append(asset("yt.solver.core.js")).append('\n')
                append("JSON.stringify(jsc.default(JSON.parse(")
                append(JSONObject.quote(input.toString()))
                append(")))")
            }
        }
        return withContext(Dispatchers.Main) {
            withTimeout(30_000) {
                val deferred = CompletableDeferred<String>()
                val webView = WebView(context)
                try {
                    webView.settings.javaScriptEnabled = true
                    webView.settings.allowFileAccess = false
                    webView.settings.allowContentAccess = false
                    webView.settings.domStorageEnabled = false
                    webView.webViewClient = object : WebViewClient() {
                        override fun shouldInterceptRequest(
                            view: WebView?,
                            request: WebResourceRequest?,
                        ): WebResourceResponse =
                            WebResourceResponse(
                                "text/plain", "utf-8",
                                ByteArrayInputStream(ByteArray(0)),
                            )
                    }
                    webView.loadDataWithBaseURL(
                        "about:blank", "<html><body></body></html>",
                        "text/html", "utf-8", null,
                    )
                    webView.evaluateJavascript(script) { value ->
                        // evaluateJavascript returns a JSON-encoded string.
                        val decoded = runCatching {
                            Json.parseToJsonElement(value ?: "null")
                                .let { (it as? JsonPrimitive)?.contentOrNull }
                        }.getOrNull()
                        if (decoded != null) {
                            deferred.complete(decoded)
                        } else {
                            deferred.completeExceptionally(
                                IllegalStateException("solver returned no result"),
                            )
                        }
                    }
                    deferred.await()
                } finally {
                    runCatching {
                        webView.stopLoading()
                        webView.destroy()
                    }
                }
            }
        }
    }

    private companion object {
        const val TAG = "ShirabeSolver"
    }
}
