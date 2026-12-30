package com.sahalikhon.shirabe.data

import android.content.Context
import android.content.ContentValues
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Last-resort crash recorder: writes uncaught-exception stack traces to
 * filesDir/crash.log (capped) before chaining to the previous handler,
 * so a phone crash is diagnosable from the next build's About screen /
 * a pulled file instead of a bare "crashed repeatedly" dialog.
 */
object CrashLog {

    @Volatile private var installed = false

    fun install(context: Context) {
        if (installed) return
        installed = true
        val appContext = context.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching { write(appContext, thread, error) }
            previous?.uncaughtException(thread, error)
        }
    }

    fun file(context: Context): File = File(context.filesDir, "crash.log")

    fun read(context: Context): String? =
        runCatching {
            file(context).takeIf { it.exists() && it.length() in 1..(512 * 1024) }
                ?.readText()
        }.getOrNull()

    /** Most recent crash entry only (what About shows / shares). */
    fun lastEntry(context: Context): String? {
        val text = read(context)?.trim().orEmpty()
        if (text.isEmpty()) return null
        val marker = text.lastIndexOf("\n===")
        val entry = if (marker >= 0) text.substring(marker + 1) else text
        return entry.take(12_000)
    }

    fun clear(context: Context) {
        runCatching { file(context).delete() }
        runCatching { pendingFile(context).delete() }
    }

    private fun pendingFile(context: Context): File =
        File(context.filesDir, "crash.pending")

    /** True once after a crash, until the user dismisses it. */
    fun hasPendingCrash(context: Context): Boolean =
        runCatching { pendingFile(context).exists() }.getOrDefault(false)

    fun clearPending(context: Context) {
        runCatching { pendingFile(context).delete() }
    }

    /** Also save to Downloads/Shirabe-crash.txt (no app needed). */
    private fun writeDownloads(context: Context, text: String) {
        runCatching {
            if (Build.VERSION.SDK_INT >= 29) {
                val resolver = context.contentResolver
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, "Shirabe-crash.txt")
                    put(MediaStore.Downloads.MIME_TYPE, "text/plain")
                    put(
                        MediaStore.Downloads.RELATIVE_PATH,
                        Environment.DIRECTORY_DOWNLOADS,
                    )
                }
                val uri = resolver.insert(
                    MediaStore.Downloads.EXTERNAL_CONTENT_URI, values,
                ) ?: return
                resolver.openOutputStream(uri, "wt")?.use {
                    it.write(text.toByteArray())
                }
            } else {
                @Suppress("DEPRECATION")
                val dir = Environment.getExternalStoragePublicDirectory(
                    Environment.DIRECTORY_DOWNLOADS,
                )
                dir.mkdirs()
                File(dir, "Shirabe-crash.txt").writeText(text)
            }
        }
    }

    private fun write(context: Context, thread: Thread, error: Throwable) {
        val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
        val trace = StringWriter().also { error.printStackTrace(PrintWriter(it)) }
        val entry = buildString {
            append("\n=== $stamp thread=${thread.name} ")
            append("android=${Build.VERSION.SDK_INT} ${Build.MANUFACTURER} ${Build.MODEL}\n")
            append(trace.toString())
        }
        val f = file(context)
        val existing = if (f.exists() && f.length() <= 512 * 1024) {
            runCatching { f.readText() }.getOrDefault("")
        } else {
            ""
        }
        // Keep only the newest ~64 KB so the log never grows unbounded.
        val all = (existing + entry).takeLast(64 * 1024)
        f.writeText(all)
        runCatching { pendingFile(context).writeText(stamp) }
        writeDownloads(context, all)
    }
}
