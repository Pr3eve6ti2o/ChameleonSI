pluginManagement { repositories { google(); mavenCentral(); gradlePluginPortal() } }
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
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
