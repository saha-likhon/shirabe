pluginManagement { repositories { google(); mavenCentral(); gradlePluginPortal() } }
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories { google(); mavenCentral(); maven("https://jitpack.io") }
}
rootProject.name = "Shirabe"
// Shirabe builds Android only. The module is ":app" and writes to app/build, where build.yml looks.
include(":app")
project(":app").projectDir = file("android")
