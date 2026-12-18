// core-backup — versioned JSON backup envelope and a Pref section; see README.
// Android library only because core-prefs is one; no serialization plugin needed.
plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "de.jeanlucmakiola.floret.backup"
    compileSdk = 37

    defaultConfig {
        minSdk = 29
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    testOptions {
        unitTests {
            all { it.useJUnitPlatform() }
            isReturnDefaultValues = true
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget = org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17
    }
}

dependencies {
    // `Pref`/`Preferences` and `JsonObject` are in the public API.
    api(project(":core-prefs"))
    api(libs.kotlinx.serialization.json)

    testImplementation(libs.junit.jupiter.api)
    testRuntimeOnly(libs.junit.jupiter.engine)
    testRuntimeOnly(libs.junit.platform.launcher)
    testImplementation(libs.truth)
}
