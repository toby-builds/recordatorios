// core-prefs — the family's typed DataStore layer: `Pref<T>` (a key + a default +
// its codec), `PrefStore` (typed, distinct-until-changed reads and writes over a
// `DataStore<Preferences>`), `toEnum()` for stored values that degrade instead of
// throwing, and the shared appearance preferences (`ThemeMode`, `dynamicColor`).
// The store's *name* and its construction stay with the consuming app.
//
// An Android library rather than a JVM one: the whole surface is typed over
// `androidx.datastore.preferences.core.DataStore<Preferences>` and the app needs
// `Context.preferencesDataStoreFile(...)`, which ships only in the Android
// artifact — so this module `api`-exposes it and an app gets the whole stack from
// one dependency. No Compose here, so only the Android library plugin is applied.
plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "de.jeanlucmakiola.floret.prefs"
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
    // Both are in the module's public API: `DataStore<Preferences>` is a
    // constructor parameter and `Flow` is a return type.
    api(libs.androidx.datastore.preferences)
    api(libs.kotlinx.coroutines.core)

    testImplementation(libs.junit.jupiter.api)
    testRuntimeOnly(libs.junit.jupiter.engine)
    testRuntimeOnly(libs.junit.platform.launcher)
    testImplementation(libs.truth)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.turbine)
}
