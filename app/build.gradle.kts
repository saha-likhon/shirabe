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
val diagHome: String = System.getProperty("user.home")
val diagKotlinDir = java.io.File(diagHome, ".kotlin/daemon")
val diagGradleDir = java.io.File(diagHome, ".gradle/daemon")
gradle.taskGraph.afterTask {
    val f = state.failure
    if (f != null) {
        var printed = 0
        val roots = arrayOf(diagGradleDir, diagKotlinDir)
        var ri = 0
        while (ri < roots.size) {
            val versions = roots[ri].listFiles()
            if (versions != null) {
                var vi = 0
                while (vi < versions.size) {
                    val logs = versions[vi].listFiles()
                    if (logs != null) {
                        var li = 0
                        while (li < logs.size) {
                            val file = logs[li]
                            if (file.name.endsWith(".log") && printed < 40) {
                                val lines = java.nio.file.Files.readAllLines(file.toPath())
                                var i = 0
                                while (i < lines.size && printed < 40) {
                                    val line = lines[i]
                                    if (line.startsWith("e: ")) {
                                        println(
                                            "::error file=app/build.gradle.kts,line=1,title=diaglog::" +
                                                line.take(800),
                                        )
                                        printed++
                                    }
                                    i++
                                }
                            }
                            li++
                        }
                    }
                    vi++
                }
            }
            ri++
        }
        println(
            "::error file=app/build.gradle.kts,line=1,title=diag-done::printed=" +
                printed + " task=" + name,
        )
    }
}
