plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
}

android {
    namespace = "com.sahalikhon.shirabe"
    compileSdk = 37
    buildToolsVersion = "36.1.0"

    defaultConfig {
        applicationId = "com.sahalikhon.shirabe"
        minSdk = 26
        targetSdk = 36
        versionCode = 9
        versionName = "1.1.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        // Single source of truth for the version shown in UI / UAs.
        buildConfig = true
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.kotlinx.coroutines.android)

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
    debugImplementation(libs.compose.ui.tooling)

    implementation(libs.androidx.lifecycle.service)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.compose.material.icons.extended)
    implementation(libs.media3.exoplayer)
    implementation(libs.media3.session)
    implementation(libs.media3.ui)
    implementation(libs.media3.exoplayer.hls)
    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    ksp(libs.room.compiler)
    implementation(libs.okhttp)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.coil.compose)

    androidTestImplementation(platform(libs.compose.bom))
    androidTestImplementation(libs.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.test.ext.junit)
    debugImplementation(libs.compose.ui.test.manifest)
}

// TEMP DIAGNOSTIC (remove after CI green): surface compiler errors as
// GitHub annotations because run logs are not readable from here.
gradle.taskGraph.afterTask {
    val failure = state.failure
    if (failure != null) {
        fun esc(s: String): String =
            s.replace("%", "%25").replace("\r", "%0D").replace("\n", "%0A")
        var e: Throwable? = failure
        var depth = 0
        while (e != null && depth < 6) {
            println(
                "::error title=diag-$name-$depth::" +
                    esc(e.toString().take(900)),
            )
            e = e.cause
            depth++
        }
        val home = System.getProperty("user.home")
        val candidates = listOf(
            java.io.File(home, ".gradle/daemon"),
            java.io.File(home, ".kotlin/daemon"),
            layout.buildDirectory.get().asFile,
        )
        var printed = 0
        candidates.forEach { dir ->
            if (!dir.exists()) return@forEach
            dir.walkTopDown().maxDepth(5)
                .filter { it.isFile && it.name.endsWith(".log") }
                .sortedByDescending { it.lastModified() }
                .take(3)
                .forEach { f ->
                    runCatching {
                        f.readLines()
                            .filter {
                                it.startsWith("e: ") || it.contains("error:")
                            }
                            .takeLast(30)
                            .forEach { line ->
                                if (printed < 40) {
                                    println(
                                        "::error title=diaglog::" +
                                            esc(line.take(900)),
                                    )
                                    printed++
                                }
                            }
                    }
                }
        }
        println("::error title=diag-done::printed=$printed task=$name")
    }
}
