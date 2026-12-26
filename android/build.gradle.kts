import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

val keys = Properties().apply { rootProject.file("keystore/keystore.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) } }
val version = providers.gradleProperty("app.version").get()

android {
    namespace = "app.bbmplay"
    compileSdk { this.version = release(37) { minorApiLevel = 2 } }
    defaultConfig {
        applicationId = "app.bbmplay.player"
        minSdk = 26
        targetSdk = 36
        versionCode = providers.gradleProperty("app.code").get().toInt()
        versionName = version
        ndk { abiFilters += providers.gradleProperty("abi").getOrElse("arm64-v8a,armeabi-v7a").split(',') }
    }
    // Phones and tablets, and Android TV: two packages from one source.
    flavorDimensions += "device"
    productFlavors {
        create("phone") { dimension = "device"; buildConfigField("boolean", "TV", "false") }
        create("tv") { dimension = "device"; applicationId = "app.bbmplay.tv"; buildConfigField("boolean", "TV", "true") }
    }
    sourceSets["main"].kotlin.directories.add("../shared/src")
    sourceSets["main"].res.directories.add("../shared/res")
    signingConfigs {
        create("release") {
            if (keys.isNotEmpty()) {
                storeFile = rootProject.file(keys.getProperty("storeFile")); storePassword = keys.getProperty("storePassword")
                keyAlias = keys.getProperty("keyAlias"); keyPassword = keys.getProperty("keyPassword")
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
            if (keys.isNotEmpty()) signingConfig = signingConfigs.getByName("release")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        isCoreLibraryDesugaringEnabled = true
    }
    buildFeatures { compose = true; buildConfig = true }
    packaging {
        jniLibs { useLegacyPackaging = true }
        resources { excludes += setOf("/META-INF/{AL2.0,LGPL2.1}", "META-INF/DEPENDENCIES", "META-INF/LICENSE*", "META-INF/NOTICE*", "META-INF/*.kotlin_module") }
    }
    testOptions { unitTests { isIncludeAndroidResources = true } }
}

kotlin { compilerOptions { freeCompilerArgs.addAll("-opt-in=androidx.compose.material3.ExperimentalMaterial3Api", "-opt-in=androidx.compose.foundation.ExperimentalFoundationApi") } }

dependencies {
    coreLibraryDesugaring(libs.desugar)
    implementation(libs.androidx.core)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons)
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
    implementation(libs.ytdlp.ffmpeg)
    implementation(libs.haze)
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
}
