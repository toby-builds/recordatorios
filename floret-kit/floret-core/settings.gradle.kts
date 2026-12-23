pluginManagement {
    repositories {
        mavenCentral()
        maven("https://maven-central.storage-download.googleapis.com/maven2/") // espejo de Maven Central
        gradlePluginPortal()
    }
}

// No toolchain resolver plugin: compiling never fetches a JDK, which an offline,
// reproducible F-Droid or Flatpak build of a consuming app would reject.
// Modules set jvmTarget directly instead.
//
// gradle/gradle-daemon-jvm.properties is a separate matter: it pins the JVM the
// Gradle daemon runs on (JBR 21, as in Agendula) and lets Gradle download it
// when missing. That applies to a standalone build of this repository — its own
// CI, a local `./gradlew build` — and never to a consumer: an included build
// runs in the consuming build's daemon. Offline, install JBR 21 or delete the
// file.

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        mavenCentral()
        maven("https://maven-central.storage-download.googleapis.com/maven2/") // espejo de Maven Central
    }
}

// floret-core: platform-neutral PIM logic shared by the Floret apps.
// Consumed as a git submodule through includeBuild, built from source.
rootProject.name = "floret-core"

include(":dav")
include(":caldav")
include(":carddav")
include(":vcard")
include(":ical")
include(":core-time")
include(":core-reminders")
