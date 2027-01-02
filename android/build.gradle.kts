import java.util.Properties
import java.io.File
import java.util.concurrent.ConcurrentHashMap

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

val keystorePath = System.getenv("SHIRABE_KEYSTORE_PATH")?.takeIf { it.isNotBlank() }
val version = providers.gradleProperty("app.version").get()

/** The Android that tests run on, fetched like every other part. */
val robolectricAndroidAll = configurations.create("robolectricAndroidAll") { isTransitive = false }
val robolectricDir = layout.buildDirectory.dir("robolectric-deps")
val robolectricDeps = tasks.register<Sync>("robolectricDeps") { from(robolectricAndroidAll); into(robolectricDir) }

layout.buildDirectory = rootProject.file("app/build")

android {
    namespace = "app.bbmplay"
    compileSdk { this.version = release(37) { minorApiLevel = 2 } }
    defaultConfig {
        applicationId = "com.sahalikhon.shirabe"
        buildConfigField("boolean", "TV", "false")
        // Android 7 (API 24) and up, so the 32-bit APK fits older phones too.
        minSdk = 24
        targetSdk = 36
        versionCode = providers.gradleProperty("app.code").get().toInt()
        versionName = version
    }
    // Phone: one APK per kind, 64-bit and 32-bit separate, no universal.
    // TV: a single universal APK that runs on both (see onVariants below,
    // which disables the universal output for phone build types and the
    // per-ABI outputs for TV).
    splits {
        abi {
            isEnable = true
            reset()
            include("arm64-v8a", "armeabi-v7a")
            isUniversalApk = true
        }
    }
    sourceSets["main"].kotlin.directories.add("../shared/src")
    sourceSets["main"].res.directories.add("../shared/res")
    sourceSets["main"].assets.directories.add("../licences")
    signingConfigs {
        create("release") {
            if (keystorePath != null) {
                storeFile = file(keystorePath); storePassword = System.getenv("SHIRABE_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("SHIRABE_KEY_ALIAS") ?: "shirabe"; keyPassword = System.getenv("SHIRABE_KEY_PASSWORD")
            }
            enableV1Signing = true; enableV2Signing = true; enableV3Signing = true
        }
    }
    buildTypes {
        debug { applicationIdSuffix = ".debug" }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName(if (keystorePath != null) "release" else "debug")
        }
        create("tv") {
            initWith(getByName("release"))
            applicationIdSuffix = ".tv"
            matchingFallbacks += "release"
            signingConfig = getByName("release").signingConfig
            buildConfigField("boolean", "TV", "true")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        isCoreLibraryDesugaringEnabled = true
    }
    buildFeatures { compose = true; buildConfig = true }
    testOptions { unitTests.isIncludeAndroidResources = true }
    packaging {
        jniLibs { useLegacyPackaging = true }
        resources { excludes += setOf("/META-INF/{AL2.0,LGPL2.1}", "META-INF/DEPENDENCIES", "META-INF/LICENSE*", "META-INF/NOTICE*", "META-INF/*.kotlin_module") }
    }
    lint { abortOnError = true; checkReleaseBuilds = true }
}

base { archivesName.set("shirabe") }

// TV stays light: no yt-dlp Python runtime in the TV APK (the TV build never
// calls it; see the BuildConfig.TV guards in Droid.kt). Phone APKs keep it.
androidComponents {
    // TV ships one universal APK; phone build types ship only the split
    // 64-bit/32-bit APKs, never a universal one.
    onVariants(selector().all()) { variant ->
        variant.outputs.forEach { output ->
            val isUniversal = output.outputType ==
                com.android.build.api.variant.VariantOutputConfiguration.OutputType.UNIVERSAL
            output.enabled.set(if (variant.buildType == "tv") isUniversal else !isUniversal)
        }
    }
    onVariants(selector().withBuildType("tv")) { variant ->
        // TV carries the same versionName as the phone (app.version), so a
        // TV build can never claim to be an old release; versionCode is shared.
        variant.outputs.forEach { it.versionName.set(version) }
        variant.packaging.jniLibs.excludes.addAll(listOf("**/libpython.zip.so", "**/libpython.so", "**/libqjs.so"))
        variant.packaging.resources.excludes.addAll(listOf("res/raw/ytdlp*", "raw/ytdlp*"))
    }
}

// Tests run in CI on JDK 17, so Robolectric is pinned to SDK 35 (SDK 36 needs JDK 21).
// Never disable these to go green; fix the root cause instead.
tasks.withType<Test>().configureEach {
    enabled = true
    // Robolectric native graphics + Compose in WalkTest OOMs on Gradle's
    // small default test heap (512m); the CI runner has 16 GB.
    maxHeapSize = "3g"
    // Robolectric otherwise downloads its android-all and native-runtime jars
    // from Maven Central while tests run (slow, and HTTP 429 killed CI #373).
    // Fetch them through Gradle instead and point Robolectric at the local copy.
    dependsOn(robolectricDeps)
    systemProperty("robolectric.offline", "true")
    systemProperty("shirabe.stats.disabled", "true")
    systemProperty("robolectric.dependency.dir", robolectricDir.get().asFile.absolutePath)
    // CI observability + per-test timeout (2027-01-02): every test logs
    // started/passed/failed/skipped, a watchdog names any test still
    // running after 60s, and a test past the limit is stack-dumped and
    // its worker killed so the task fails fast with the culprit named
    // instead of hanging the whole job. No test is deleted, skipped or
    // weakened. Limit evidence: the longest legitimate waits in this
    // suite are 15s (CarTest) and 8s (LeaveTest/WalkTest); even with
    // Robolectric class-loading on a slow runner, 10 min for one test
    // method only trips on a real hang.
    testLogging {
        events("started", "passed", "failed", "skipped")
        showExceptions = true
        showCauses = true
        showStackTraces = true
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
    val testStartedAt = ConcurrentHashMap<String, Long>()
    val perTestLimitMs = 10 * 60_000L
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
}

// The small FFmpeg that the app runs, built from source (about several minutes).
val natives = listOf("arm64" to "arm64-v8a", "arm" to "armeabi-v7a").map { (arch, abi) ->
    tasks.register<Exec>("sound_$arch") {
        val lib = file("src/main/jniLibs/$abi/libffmpeg.so")
        onlyIf { !lib.exists() }
        environment("ANDROID_NDK_HOME", System.getenv("ANDROID_NDK_LATEST_HOME") ?: System.getenv("ANDROID_NDK_HOME") ?: "")
        commandLine("bash", rootProject.file("packaging/sound.sh").path, "android-$arch", lib.path)
    }
}
tasks.named("preBuild") { dependsOn(natives) }

kotlin { compilerOptions { freeCompilerArgs.addAll("-opt-in=androidx.compose.material3.ExperimentalMaterial3Api", "-opt-in=androidx.compose.foundation.ExperimentalFoundationApi") } }

dependencies {
    coreLibraryDesugaring(libs.desugar)
    implementation(libs.androidx.core)
    implementation(libs.androidx.window)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
    implementation(libs.compose.animation)
    implementation(libs.media3.exoplayer)
    implementation(libs.media3.hls)
    implementation(libs.media3.session)
    implementation(libs.media3.okhttp)
    implementation(libs.coil.compose)
    implementation(libs.coil.okhttp)
    implementation(libs.okhttp)
    implementation(libs.okhttp.doh)
    implementation(libs.serialization.json)
    implementation(libs.coroutines.android)
    implementation(libs.newpipe.extractor)
    implementation(libs.ytdlp.library)
    implementation(libs.haze)
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation("androidx.test:core:1.7.0")
    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.compose.ui.test.junit4)
    debugImplementation(libs.compose.ui.test.manifest)
    robolectricAndroidAll("org.robolectric:android-all-instrumented:15-robolectric-14663667-2-i7")
    robolectricAndroidAll("org.robolectric:nativeruntime-dist-compat:1.0.20")
}


// NIGHT BUILD ONLY (muse/night-fix, 2027-01-02 night): DO NOT MERGE this
// block. Run 421 failed at testDebugUnitTest/lintRelease, so no APK was
// built. Saha authorised a test APK built without tests blocking it,
// labelled "tests not passing", then proper fixing continues. Tests and
// lint still run and report; only their failure is tolerated here so the
// signed arm64 APK artifact is produced. Remove this block before merge.
tasks.withType<Test>().configureEach { ignoreFailures = true }
android { lint { abortOnError = false } }
