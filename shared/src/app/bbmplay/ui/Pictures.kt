package app.bbmplay.ui

import app.bbmplay.Platform
import coil3.*
import coil3.disk.DiskCache
import coil3.memory.MemoryCache
import okio.Path.Companion.toOkioPath
import java.io.File

/** Where covers are held. On the disk they stay after a restart, so that a page is there at once; in memory they have a fixed place that they never outgrow. [memory] in bytes, or a share that suits the device. */
fun pictures(p: Platform, memory: Long?) = SingletonImageLoader.setSafe { c -> ImageLoader.Builder(c)
    .memoryCache { MemoryCache.Builder().apply { if (memory != null) maxSizeBytes(memory) else if (p.weak) maxSizeBytes(24L shl 20) else maxSizePercent(c, 0.22) }.build() }
    .diskCache { DiskCache.Builder().directory(File(p.cache, "covers").toOkioPath()).maxSizeBytes(256L shl 20).build() }.build() }
/** Covers that nobody looks at leave the memory. */
fun forgetPictures(c: PlatformContext) { SingletonImageLoader.get(c).memoryCache?.clear() }
