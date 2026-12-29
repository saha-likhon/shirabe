package com.sahalikhon.shirabe

import android.app.Application
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import coil.memory.MemoryCache
import com.sahalikhon.shirabe.data.CrashLog
import com.sahalikhon.shirabe.data.DohDns
import okhttp3.OkHttpClient

/**
 * Installs the crash recorder before any activity/service starts, so
 * even a cold-start crash lands in crash.log (Settings > About shows
 * it with copy/share) instead of vanishing.
 *
 * Also owns the Coil [ImageLoader] (item 27, performance): every
 * AsyncImage in the app shares this loader, with an explicit memory
 * cache (20% of heap — a little under Coil's 25% default, leaving
 * headroom on low-end phones) and a capped 128 MB disk cache in
 * cacheDir, so cover art survives process death and list scrolls /
 * track changes hit cache instead of the network. Cache headers are
 * not respected: artwork URLs are stable per song, and revalidating
 * them only adds latency and data use. No crossfade — covers appear
 * exactly as before, just faster. All Coil 2.x APIs here are safe
 * on API 24 (minSdk).
 */
class ShirabeApp : Application(), ImageLoaderFactory {

    override fun onCreate() {
        super.onCreate()
        CrashLog.install(this)
    }

    override fun newImageLoader(): ImageLoader =
        ImageLoader.Builder(this)
            // Artwork loads honour the encrypted-DNS setting too.
            .okHttpClient { OkHttpClient.Builder().dns(DohDns).build() }
            .memoryCache {
                MemoryCache.Builder(this)
                    .maxSizePercent(0.20)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(cacheDir.resolve("image_cache"))
                    .maxSizeBytes(128L * 1024L * 1024L)
                    .build()
            }
            .respectCacheHeaders(false)
            .crossfade(false)
            .build()
}
