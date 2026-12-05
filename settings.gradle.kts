// Repo lokal sandbox (offline): bila properti gradle "mavenLocalDir" diset
// (mis. di ~/.gradle/gradle.properties), repo itu dipakai paling dulu.
// Di mesin normal properti ini tidak ada -> repo publik biasa.
pluginManagement {
    repositories {
        providers.gradleProperty("mavenLocalDir").orNull?.let { dir ->
            maven { url = uri(dir) }
        }
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        providers.gradleProperty("mavenLocalDir").orNull?.let { dir ->
            maven { url = uri(dir) }
        }
        google()
        mavenCentral()
    }
}
rootProject.name = "AccountNest Ultimate"
include(":app")
