pluginManagement {
    repositories {
        gradlePluginPortal()
        mavenCentral()
        google()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        mavenCentral()
        google()
        // NewPipeExtractor (com.github.TeamNewPipe) is published on JitPack.
        maven("https://jitpack.io")
    }
    // The version catalog lives at the repository root; -p desktop makes
    // this folder the root, so point Gradle at the shared catalog.
    versionCatalogs {
        create("libs") {
            from(files("../gradle/libs.versions.toml"))
        }
    }
}
rootProject.name = "shirabe-desktop"
