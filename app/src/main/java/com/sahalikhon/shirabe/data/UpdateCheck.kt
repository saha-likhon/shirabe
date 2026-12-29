package com.sahalikhon.shirabe.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request

/** User-triggered update check against Shirabe's GitHub Releases. */
object UpdateCheck {

    /** Returns (tag, release URL) of the latest release, or null. */
    suspend fun latestRelease(): Pair<String, String>? = withContext(Dispatchers.IO) {
        runCatching {
            val request = Request.Builder()
                .url("https://api.github.com/repos/saha-likhon/shirabe/releases/latest")
                .header("Accept", "application/vnd.github+json")
                .header(
                    "User-Agent",
                    "Shirabe/${com.sahalikhon.shirabe.BuildConfig.VERSION_NAME}",
                )
                .build()
            OkHttpClient.Builder().dns(DohDns).build().newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@runCatching null
                val body = response.body?.string() ?: return@runCatching null
                val obj = Json.parseToJsonElement(body) as? JsonObject
                    ?: return@runCatching null
                val tag = obj["tag_name"]?.jsonPrimitive?.contentOrNull
                    ?: return@runCatching null
                val url = obj["html_url"]?.jsonPrimitive?.contentOrNull
                    ?: "https://github.com/saha-likhon/shirabe/releases"
                tag to url
            }
        }.getOrNull()
    }
}
