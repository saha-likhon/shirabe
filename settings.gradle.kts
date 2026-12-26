pluginManagement { repositories { google(); mavenCentral(); gradlePluginPortal() } }
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories { google(); mavenCentral(); maven("https://jitpack.io") }
}
rootProject.name = "1-wave"
// The desktop app alone needs no Android SDK: -Pdesktop
include(":desktop")
if (providers.gradleProperty("desktop").orNull == null) include(":android")
