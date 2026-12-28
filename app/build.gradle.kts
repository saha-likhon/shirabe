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
        versionName = "1.0.0"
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

// TEMP DIAGNOSTIC (remove after CI green)
gradle.taskGraph.afterTask {
    val f = state.failure
    if (f != null) {
        var e: Throwable? = f
        var depth = 0
        while (e != null && depth < 5) {
            println(
                "::error file=app/build.gradle.kts,line=1,title=diag-cause-" +
                    depth + "::" +
                    e.toString().replace("\n", "%0A").take(800),
            )
            e = e.cause
            depth++
        }
        val home = System.getProperty("user.home")
        var printed = 0
        val dirs = listOf(
            java.io.File(home, ".gradle/daemon"),
            java.io.File(home, ".kotlin/daemon"),
        )
        for (dir in dirs) {
            val versions = dir.listFiles() ?: continue
            for (version in versions) {
                val logs = version.listFiles() ?: continue
                for (file in logs) {
                    if (!file.name.endsWith(".log")) continue
                    val lines = runCatching { file.readLines() }
                        .getOrDefault(emptyList())
                    for (line in lines) {
                        if (line.startsWith("e: ") && printed < 40) {
                            println(
                                "::error file=app/build.gradle.kts,line=1,title=diaglog::" +
                                    line.replace("\n", "%0A").take(800),
                            )
                            printed++
                        }
                    }
                }
            }
        }
        println(
            "::error file=app/build.gradle.kts,line=1,title=diag-done::printed=" +
                printed + " task=" + name,
        )
    }
}
