import java.net.URI
import java.io.File
import java.util.concurrent.ConcurrentHashMap

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.jbcompose)
}

sourceSets["main"].kotlin.srcDir("../shared/src")
sourceSets["main"].resources.srcDir("../shared/res")

// Engine/Formats/Start/WrongState tests run the real ffmpeg, but the
// Windows CI runner has none and the workflow only fetched it AFTER the
// test step, so every playback test died with "Cannot run program
// ffmpeg". Fetch the same BtbN build the packaging step uses, before
// tests, only when ffmpeg is not already on PATH, and put it on the
// test JVM's PATH. No test is skipped or weakened.
val ffmpegDir = layout.buildDirectory.dir("ffmpeg")
val ffmpegOnPath = System.getenv("PATH").orEmpty().split(File.pathSeparator)
    .any { File(it, if (File.separator == "\\") "ffmpeg.exe" else "ffmpeg").isFile }
val fetchFfmpeg by tasks.registering {
    val out = ffmpegDir.get().asFile
    onlyIf { !ffmpegOnPath }
    doLast {
        val windows = File.separator == "\\"
        val name = if (windows) "ffmpeg-master-latest-win64-gpl" else "ffmpeg-master-latest-linux64-gpl"
        val ext = if (windows) "zip" else "tar.xz"
        val archive = File(out, "$name.$ext"); out.mkdirs()
        if (!archive.exists()) { var last: Exception? = null; repeat(3) { try { URI("https://github.com/BtbN/FFmpeg-Builds/releases/download/latest/$name.$ext").toURL().openStream().use { input -> archive.outputStream().use { input.copyTo(it) } }; last = null } catch (e: Exception) { last = e; archive.delete(); Thread.sleep(3000) } }; last?.let { throw it } }
        val extract = if (windows) listOf("tar", "-xf", archive.absolutePath, "-C", out.absolutePath)
            else listOf("tar", "-xf", archive.absolutePath, "-C", out.absolutePath)
        val proc = ProcessBuilder(extract).redirectErrorStream(true).start()
        val log = proc.inputStream.bufferedReader().readText()
        check(proc.waitFor() == 0) { "ffmpeg extract failed: $log" }
        val bin = File(out, "$name/bin/" + if (windows) "ffmpeg.exe" else "ffmpeg")
        check(bin.exists()) { "ffmpeg not found after extract: $bin" }
        bin.setExecutable(true)
    }
}
tasks.withType<Test> {
    dependsOn(fetchFfmpeg)
    // CI observability + per-test timeout (2027-01-02): every test logs
    // started/passed/failed/skipped, a watchdog names any test still
    // running after 60s, and a test past the limit is stack-dumped and
    // its worker killed so the task fails fast with the culprit named
    // instead of hanging the whole job (Desktop #25 Windows sat in this
    // step for about an hour). No test is deleted, skipped or weakened.
    // Limit evidence: the longest legitimate single methods are the
    // Shots screenshot walk (dozens of rendered scenes), EngineTest
    // (two 40s network waits), StartTest (repeated 20s waits) and the
    // live-network tests; 15 min for one method only trips on a hang.
    testLogging {
        showStandardStreams = true
        events("started", "passed", "failed", "skipped")
        showExceptions = true
        showCauses = true
        showStackTraces = true
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
    val testStartedAt = ConcurrentHashMap<String, Long>()
    val perTestLimitMs = 15 * 60_000L
    addTestListener(object : org.gradle.api.tasks.testing.TestListener {
        override fun beforeSuite(suite: org.gradle.api.tasks.testing.TestDescriptor) {}
        override fun afterSuite(suite: org.gradle.api.tasks.testing.TestDescriptor, result: org.gradle.api.tasks.testing.TestResult) {}
        override fun beforeTest(descriptor: org.gradle.api.tasks.testing.TestDescriptor) {
            val name = "${descriptor.className}.${descriptor.name}"
            testStartedAt[name] = System.currentTimeMillis()
            println("TEST STARTED $name")
        }
        override fun afterTest(descriptor: org.gradle.api.tasks.testing.TestDescriptor, result: org.gradle.api.tasks.testing.TestResult) {
            val name = "${descriptor.className}.${descriptor.name}"
            val started = testStartedAt.remove(name)
            val secs = if (started == null) -1 else (System.currentTimeMillis() - started) / 1000
            println("TEST ${result.resultType} $name (${secs}s)")
        }
    })
    var watchdog: Thread? = null
    doFirst {
        val thread = Thread {
            val watchdogStart = System.currentTimeMillis()
            // Hard stop well past the 45-minute job timeout so this daemon
            // thread can never outlive its build and touch a later one.
            while (!Thread.currentThread().isInterrupted &&
                System.currentTimeMillis() - watchdogStart < 50 * 60_000L) {
                try { Thread.sleep(30_000) } catch (e: InterruptedException) { break }
                val now = System.currentTimeMillis()
                var timedOut = false
                for ((name, started) in testStartedAt) {
                    val secs = (now - started) / 1000
                    if (secs >= 60) println("TEST STILL RUNNING after ${secs}s: $name")
                    if (now - started > perTestLimitMs) {
                        timedOut = true
                        println("TEST TIMEOUT after ${secs}s (limit ${perTestLimitMs / 1000}s): $name - dumping test worker stacks and killing workers")
                        ProcessHandle.current().children().forEach { child ->
                            runCatching {
                                val jstack = File(System.getProperty("java.home"), "bin/jstack").absolutePath
                                val dump = ProcessBuilder(jstack, child.pid().toString()).redirectErrorStream(true).start()
                                println(dump.inputStream.bufferedReader().readText())
                                dump.waitFor()
                            }
                            child.destroyForcibly()
                        }
                    }
                }
                if (timedOut) break
            }
        }
        thread.isDaemon = true
        thread.name = "shirabe-test-watchdog"
        watchdog = thread
        thread.start()
    }
    doLast { watchdog?.interrupt() }
    maxHeapSize = "2g"; systemProperty("shirabe.stats.disabled", "true")
    val sep = File.pathSeparator
    val fetched = listOf("ffmpeg-master-latest-win64-gpl", "ffmpeg-master-latest-linux64-gpl")
        .joinToString(sep) { ffmpegDir.get().asFile.resolve("$it/bin").absolutePath }
    environment("PATH", fetched + sep + System.getenv("PATH").orEmpty())
}

kotlin {
    jvmToolchain(21)
    compilerOptions { freeCompilerArgs.addAll("-opt-in=androidx.compose.material3.ExperimentalMaterial3Api", "-opt-in=androidx.compose.foundation.ExperimentalFoundationApi") }
}

dependencies {
    implementation(compose.desktop.currentOs)
    implementation(libs.jb.material3)
    // On Windows the pictures go the way Chrome takes as well: the direct one to Direct3D 12 drops parts of a rich picture on some graphics chips.
    if (System.getProperty("os.name").startsWith("Windows")) runtimeOnly("org.jetbrains.skiko:skiko-awt-runtime-angle-windows-${if (System.getProperty("os.arch") in listOf("aarch64", "arm64")) "arm64" else "x64"}:${libs.versions.skiko.get()}")
    implementation(libs.coil.compose)
    implementation(libs.coil.okhttp)
    implementation(libs.okhttp)
    implementation(libs.okhttp.doh)
    implementation(libs.serialization.json)
    implementation(libs.coroutines.swing)
    implementation(libs.newpipe.extractor)
    implementation(libs.haze)
    implementation(libs.jna.platform)
    implementation(libs.dbus)
    implementation(libs.dbus.unix)
    testImplementation(libs.junit)
    testImplementation(compose.desktop.uiTestJUnit4)
}

compose.desktop {
    application {
        mainClass = "app.bbmplay.MainKt"
    }
}

tasks.register("classpath") { val c = sourceSets["main"].runtimeClasspath; dependsOn("classes"); val out = layout.buildDirectory.file("classpath.txt"); doLast { out.get().asFile.writeText(c.asPath) } }

// No external crates. Developer machines without rustc keep the shared JVM path.
val nativeSortDir = layout.buildDirectory.dir("waveSort")
val rustAvailable = System.getenv("PATH").orEmpty().split(File.pathSeparator)
    .any { File(it, if (File.separator == "\\") "rustc.exe" else "rustc").isFile }
if (rustAvailable) {
    val sortTest = layout.buildDirectory.file("wave-sort-test" + if (File.separator == "\\") ".exe" else "")
    val compileSortTest by tasks.registering(Exec::class) {
        inputs.file("wave_sort.rs")
        outputs.file(sortTest)
        commandLine("rustc", "--edition=2021", "--test", "wave_sort.rs", "-o", sortTest.get().asFile)
    }
    val checkSort by tasks.registering(Exec::class) {
        dependsOn(compileSortTest)
        commandLine(sortTest.get().asFile.absolutePath)
    }
    val buildSort by tasks.registering(Exec::class) {
        inputs.file("wave_sort.rs")
        val binary = nativeSortDir.get().file("native/" + System.mapLibraryName("wave_sort")).asFile
        outputs.file(binary)
        doFirst { binary.parentFile.mkdirs() }
        commandLine("rustc", "--edition=2021", "--crate-type=cdylib", "-O", "wave_sort.rs", "-o", binary)
    }
    sourceSets["main"].resources.srcDir(nativeSortDir)
    tasks.named("processResources") { dependsOn(buildSort) }
    tasks.named("test") { dependsOn(checkSort) }
}
