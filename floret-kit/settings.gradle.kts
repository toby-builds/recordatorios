pluginManagement {
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
        maven("https://maven-central.storage-download.googleapis.com/maven2/") // espejo de Maven Central
        gradlePluginPortal()
    }
}

// NB: deliberately NO Gradle Java-toolchain auto-download resolver plugin here.
// Consuming apps build this as an included build, and Calendula publishes via
// official F-Droid reproducible builds whose offline source scanner rejects any
// toolchain resolver that can fetch a JDK at build time. Modules set jvmTarget
// directly and must not add a Java toolchain block that needs such a resolver.

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        maven("https://maven-central.storage-download.googleapis.com/maven2/") // espejo de Maven Central
    }
}

// floret-kit — the shared Material 3 Expressive design system + plumbing for the
// Floret family of apps (Calendula, Agendula, …). Consumed by each app as a git
// submodule wired in via Gradle `includeBuild`, built from source (F-Droid-safe).
rootProject.name = "floret-kit"

// floret-core (core-time, core-reminders, …) is a nested submodule, included
// here so an app that includes this kit needs no change. An app that includes
// its own floret-core sets the extra property "floret.core.included" on its
// Gradle object before including this kit; two floret-core builds would make
// every de.jeanlucmakiola.floret.core module ambiguous in the composite.
val appIncludesFloretCore =
    gradle.parent?.extensions?.extraProperties?.has("floret.core.included") == true
if (!appIncludesFloretCore) includeBuild("floret-core")

include(":core-time")
include(":core-reminders")
include(":core-locale")
include(":core-crash")
include(":core-prefs")
include(":core-backup")
include(":core-di")
include(":core-android")
include(":identity")
include(":components")
include(":glance")
include(":ring")
include(":quickadd")
include(":accounts")
include(":sync")
include(":handover")
include(":no-network")
