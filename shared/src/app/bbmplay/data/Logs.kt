package app.bbmplay.data

import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** One line in the app's own log, shown in Settings so a fault can be sent to the maker. */
data class LogEntry(val at: Long, val level: String, val source: String, val message: String) {
    val time: String get() = SimpleDateFormat("dd MMM HH:mm:ss", Locale.US).format(Date(at))
    fun line(): String = "$at\t$level\t$source\t$message"
    fun shown(): String = "$time  ${level.uppercase()}  $source  $message"
}

/**
 * The app's small memory of what went wrong: playback, stream resolving, downloads and updates.
 * Kept in the app's own storage, capped, and cleaned of anything private before it is written:
 * no passwords, tokens, cookies, sign-in details, e-mail addresses or file paths ever land here.
 */
class LogBook(private val file: File) {
    private val lock = Any()

    fun add(level: String, source: String, message: String) {
        val entry = LogEntry(System.currentTimeMillis(), level, source, clean(message))
        synchronized(lock) {
            runCatching {
                file.parentFile?.mkdirs()
                val old = if (file.isFile) file.readLines() else emptyList()
                val kept = (old + entry.line()).takeLast(MAX_ENTRIES)
                file.writeText(kept.joinToString("\n") + "\n")
            }
        }
    }

    fun entries(): List<LogEntry> = synchronized(lock) {
        runCatching {
            if (!file.isFile) emptyList() else file.readLines().mapNotNull { line ->
                val p = line.split("\t", limit = 4)
                if (p.size < 4) null else LogEntry(p[0].toLongOrNull() ?: return@mapNotNull null, p[1], p[2], p[3])
            }
        }.getOrDefault(emptyList())
    }

    /** Everything, newest last, ready to copy or share. */
    fun text(): String = entries().joinToString("\n") { it.shown() }

    fun clear() = synchronized(lock) { runCatching { file.delete() } }

    companion object {
        const val MAX_ENTRIES = 500

        /** Strips anything that must never be shared: links with their keys, addresses, paths, secrets. */
        fun clean(message: String): String = message
            .replace(Regex("https?://\\S+"), "[link]")
            .replace(Regex("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}"), "[address]")
            .replace(Regex("(?i)(token|cookie|password|passwd|secret|authorization|visitorData|potoken|signature|sig)=\\S+"), "$1=[hidden]")
            .replace(Regex("(?i)(bearer)\\s+\\S+"), "$1 [hidden]")
            .replace(Regex("(/storage|/data|/home|/Users|content://)\\S*"), "[file]")
            .replace(Regex("\\s+"), " ")
            .trim()
            .take(300)
    }
}

/** Where every part of the app leaves its note. Set once when the app starts. */
object AppLog {
    @Volatile var book: LogBook? = null
    fun info(source: String, message: String) = book?.add("info", source, message)
    fun warn(source: String, message: String) = book?.add("warning", source, message)
    fun error(source: String, message: String) = book?.add("error", source, message)
}
