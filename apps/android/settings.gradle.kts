pluginManagement {
    repositories {
        google()
        // Google's Maven Central mirror FIRST: repo.maven.apache.org
        // rate-limits CI runners (HTTP 429 on 2027-01-01 and again
        // 2027-01-02, Robolectric nativeruntime-dist-compat), and
        // Gradle treats that 429 as fatal instead of falling through
        // to a later mirror. Central stays after as fallback for
        // anything the mirror lacks (a 404 there falls through).
        maven { url = uri("https://maven-central.storage-download.googleapis.com/maven2") }
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        // Mirror first, Central fallback — see pluginManagement.
        maven { url = uri("https://maven-central.storage-download.googleapis.com/maven2") }
        mavenCentral()
        // JitPack is a third-party build service: it may serve ONLY
        // the one group that needs it (io.github.g0dkar, qrcode-kotlin
        // — the sole github-group entry in app/gradle.lockfile), never
        // shadow google()/mavenCentral() artefacts. Adding a JitPack
        // dependency means adding its group here deliberately.
        maven {
            url = uri("https://jitpack.io")
            content { includeGroup("io.github.g0dkar") }
        }
    }
}
rootProject.name = "chameleonsi-android"
include(":app")
