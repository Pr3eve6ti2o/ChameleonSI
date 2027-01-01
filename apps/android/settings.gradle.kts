pluginManagement {
    repositories {
        google()
        mavenCentral()
        maven { url = uri("https://maven-central.storage-download.googleapis.com/maven2") }
        // Maven Central mirror: repo.maven.apache.org
        // rate-limits CI runners (HTTP 429, 2027-01-01);
        // Gradle falls through to this mirror.
        maven { url = uri("https://maven-central.storage-download.googleapis.com/maven2") }
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        maven { url = uri("https://maven-central.storage-download.googleapis.com/maven2") }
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
