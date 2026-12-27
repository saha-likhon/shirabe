package com.sahalikhon.shirabe.player

import android.net.Uri
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.TransferListener
import java.net.URLDecoder

/**
 * Sends each stream request with the User-Agent of the InnerTube client
 * that resolved it (YouTube binds stream URLs to that client; a mismatch
 * is a classic 403). The UA travels in the media URI fragment
 * `#shirabeua=<url-encoded>` (see StreamInfo.playbackUri) — fragments are
 * never sent to the server — and is stripped here before opening.
 * Items without the fragment pass through untouched.
 */
@UnstableApi
class UaDataSource(private val upstream: HttpDataSource) : HttpDataSource {

    override fun open(dataSpec: DataSpec): Long {
        val fragment = dataSpec.uri.fragment
        val ua = fragment
            ?.split("&")
            ?.firstOrNull { it.startsWith("shirabeua=") }
            ?.substringAfter("=")
            ?.let { runCatching { URLDecoder.decode(it, "UTF-8") }.getOrNull() }
            ?.takeIf { it.isNotBlank() }
        if (ua == null) return upstream.open(dataSpec)
        upstream.setRequestProperty("User-Agent", ua)
        val cleanUri: Uri = dataSpec.uri.buildUpon().fragment(null).build()
        return upstream.open(dataSpec.buildUpon().setUri(cleanUri).build())
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
        upstream.read(buffer, offset, length)

    override fun getUri(): Uri? = upstream.uri

    override fun getResponseCode(): Int = upstream.responseCode

    override fun getResponseHeaders(): Map<String, List<String>> =
        upstream.responseHeaders

    override fun close() = upstream.close()

    override fun addTransferListener(transferListener: TransferListener) =
        upstream.addTransferListener(transferListener)

    override fun setRequestProperty(name: String, value: String) =
        upstream.setRequestProperty(name, value)

    override fun clearRequestProperty(name: String) =
        upstream.clearRequestProperty(name)

    override fun clearAllRequestProperties() =
        upstream.clearAllRequestProperties()

    @UnstableApi
    class Factory : DataSource.Factory {
        override fun createDataSource(): DataSource = UaDataSource(
            DefaultHttpDataSource.Factory()
                .setAllowCrossProtocolRedirects(true)
                .createDataSource(),
        )
    }
}
