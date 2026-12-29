import org.jetbrains.compose.desktop.application.dsl.TargetFormat

plugins {
    kotlin("jvm") version "2.3.20"
    id("org.jetbrains.kotlin.plugin.compose") version "2.3.20"
    id("org.jetbrains.compose") version "1.10.3"
}

group = "com.sahalikhon.shirabe"
version = "0.1.0"

repositories {
    mavenCentral()
    google()
}

val javafxVersion = "21.0.5"
val osName = System.getProperty("os.name").lowercase()
val javafxPlatform = when {
    osName.contains("win") -> "win"
    osName.contains("mac") -> "mac"
    else -> "linux"
}

dependencies {
    implementation(compose.desktop.currentOs)
    implementation(compose.material3)
    implementation(compose.materialIconsExtended)
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-swing:1.11.0")
    implementation("com.squareup.okhttp3:okhttp:5.5.1")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.10.0")
    // Local-file playback (MP3/AAC/WAV). Online Opus/WebM streams need the
    // mpv/vlcj backend planned in DESKTOP_PLAN.md.
    implementation("org.openjfx:javafx-base:$javafxVersion:$javafxPlatform")
    implementation("org.openjfx:javafx-graphics:$javafxVersion:$javafxPlatform")
    implementation("org.openjfx:javafx-media:$javafxVersion:$javafxPlatform")
    implementation("org.openjfx:javafx-swing:$javafxVersion:$javafxPlatform")
}

kotlin {
    jvmToolchain(17)
}

compose.desktop {
    application {
        mainClass = "com.sahalikhon.shirabe.desktop.MainKt"
        nativeDistributions {
            targetFormats(TargetFormat.Exe, TargetFormat.Msi, TargetFormat.Deb)
            packageName = "Shirabe"
            packageVersion = "0.1.0"
            description = "Shirabe — free, open-source music player"
            copyright = "© 2026 Rakesh Saha Likhon, GPL-3.0"
            vendor = "Rakesh Saha Likhon"
            windows {
                menuGroup = "Shirabe"
                // iconFile.set(project.file("icons/icon.ico")) // TODO: generate .ico
            }
            linux {
                iconFile.set(project.file("icons/icon.png"))
                packageName = "shirabe"
                appCategory = "AudioVideo"
            }
        }
    }
}
