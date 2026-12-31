import java.util.Properties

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
        // TV keeps its own version line; versionCode stays above the last TV build.
        variant.outputs.forEach { it.versionName.set("1.1") }
        variant.packaging.jniLibs.excludes.addAll(listOf("**/libpython.zip.so", "**/libpython.so", "**/libqjs.so"))
        variant.packaging.resources.excludes.addAll(listOf("res/raw/ytdlp*", "raw/ytdlp*"))
    }
}

// Tests run in CI on JDK 17, so Robolectric is pinned to SDK 35 (SDK 36 needs JDK 21).
// Never disable these to go green; fix the root cause instead.
tasks.withType<Test>().configureEach { enabled = true }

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
}

// Temporary CI diagnostic: surface test/lint failures as annotations.
val ciDiag = tasks.register("ciDiag") {
    doLast {
        val out = StringBuilder()
        fileTree(layout.buildDirectory.dir("test-results")) { include("**/TEST-*.xml") }.forEach { f ->
            val text = f.readText()
            Regex("""<testcase name="([^"]+)" classname="([^"]+)"[^>]*>(.*?)</testcase>""", RegexOption.DOT_MATCHES_ALL)
                .findAll(text).forEach { m ->
                    if ("<failure" in m.groupValues[3] || "<error" in m.groupValues[3])
                        out.append("TEST FAIL ${m.groupValues[2]}.${m.groupValues[1]} :: ")
                            .append(Regex("""message="([^"]{0,300})""").find(m.groupValues[3])?.groupValues?.get(1).orEmpty()).append("\n")
                }
        }
        fileTree(layout.buildDirectory) { include("**/lint-results*.txt") }.forEach { f ->
            out.append("LINT ${f.name}:\n").append(f.readText().take(3000)).append("\n")
        }
        if (out.isEmpty()) out.append("no test xml / lint txt found")
        println("::error title=ciDiag::" + out.toString().replace("%", "%25").replace("\n", "%0A").take(8000))
    }
}
tasks.matching { it.name == "testDebugUnitTest" || it.name == "lintRelease" }.configureEach { finalizedBy(ciDiag) }
