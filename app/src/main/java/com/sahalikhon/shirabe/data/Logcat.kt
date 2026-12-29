package com.sahalikhon.shirabe.data

import android.os.Process

/** Reads this app's own recent logcat (no permission needed for own pid). */
object Logcat {
    fun dump(maxLines: Int = 600): String = runCatching {
        val proc = ProcessBuilder(
            "logcat", "-d", "-t", maxLines.toString(),
            "--pid=${Process.myPid()}",
        ).redirectErrorStream(true).start()
        val text = proc.inputStream.bufferedReader().use { it.readText() }
        proc.waitFor()
        text.ifBlank { "No log lines yet." }.takeLast(120_000)
    }.getOrElse { "Logcat unavailable: ${it.message}" }
}
