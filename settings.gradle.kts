pluginManagement { repositories { google(); mavenCentral(); gradlePluginPortal() } }
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories { google(); mavenCentral(); maven("https://jitpack.io") }
}
rootProject.name = "BBMPlay"
// The desktop app alone needs no Android SDK: -Pdesktop
include(":desktop")
if (providers.gradleProperty("desktop").orNull == null) include(":android")
