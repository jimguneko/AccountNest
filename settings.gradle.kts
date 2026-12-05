// Repo lokal sandbox (offline): bila properti gradle "mavenLocalDir" diset
// (mis. di ~/.gradle/gradle.properties), repo itu dipakai paling dulu.
// Di mesin normal properti ini tidak ada -> repo publik biasa.
// Mirror Maven Central Google dipakai SEBELUM mavenCentral(): IP bersama
// runner GitHub Actions sering kena rate limit 429 dari repo.maven.apache.org
// (run CI 5 Des 2026 gagal di sini). Mirror ini isinya sama persis.
pluginManagement {
    repositories {
        providers.gradleProperty("mavenLocalDir").orNull?.let { dir ->
            maven { url = uri(dir) }
        }
        google()
        maven { url = uri("https://maven-central.storage-download.googleapis.com/maven2/") }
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
        maven { url = uri("https://maven-central.storage-download.googleapis.com/maven2/") }
        mavenCentral()
    }
}
rootProject.name = "AccountNest Ultimate"
include(":app")
