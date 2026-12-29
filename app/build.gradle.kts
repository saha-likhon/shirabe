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
        minSdk = 24
        targetSdk = 36
        versionCode = 12
        versionName = "1.2.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        create("release") {
            val keystorePath = System.getenv("SHIRABE_KEYSTORE_PATH")
            if (!keystorePath.isNullOrBlank()) {
                storeFile = file(keystorePath)
                storePassword = System.getenv("SHIRABE_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("SHIRABE_KEY_ALIAS") ?: "shirabe"
                keyPassword = System.getenv("SHIRABE_KEY_PASSWORD")
                    ?: System.getenv("SHIRABE_KEYSTORE_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            signingConfig = if (
                System.getenv("SHIRABE_KEYSTORE_PATH").isNullOrBlank()
            ) {
                signingConfigs.getByName("debug")
            } else {
                signingConfigs.getByName("release")
            }
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
        create("tv") {
            initWith(getByName("release"))
            applicationIdSuffix = ".tv"
            versionNameSuffix = "-tv"
            matchingFallbacks += listOf("release")
            // Explicit: initWith alone previously left TV unsigned/unminified
            signingConfig = getByName("release").signingConfig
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
    implementation(libs.haze)

    testImplementation(libs.junit)
    androidTestImplementation(platform(libs.compose.bom))
    androidTestImplementation(libs.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.test.ext.junit)
    debugImplementation(libs.compose.ui.test.manifest)
}


// Lyrics-card wallpapers (12 MB) are phone-only; TV stays small.
// AGP 9 removed exclude/excludes from AndroidSourceDirectorySet, so
// strip them from the TV variant's merged assets instead. Deleting
// inside mergeTvAssets keeps downstream packaging/signing consistent.
tasks.matching { it.name == "mergeTvAssets" }.configureEach {
    doLast {
        outputs.files.forEach { root ->
            if (root.isDirectory) {
                root.walkTopDown()
                    .filter { it.isDirectory && it.name == "wallpapers" }
                    .toList()
                    .forEach { it.deleteRecursively() }
            }
        }
    }
}

// CI runs testReleaseUnitTest; AGP 9 only creates the debug unit
// test variant by default, so enable unit tests for all variants.
androidComponents {
    beforeVariants { variantBuilder ->
        (variantBuilder as?
            com.android.build.api.variant.HasUnitTestBuilder)
            ?.enableUnitTest = true
    }
}
