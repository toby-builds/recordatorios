// sync — CalDAV sync behind the accounts UI: credentials, trust, account state,
// scheduling, notices, WebDAV-Push, the collection sync itself, and base classes
// for the Android glue. The app maps items through SyncStore and declares its own
// account type, authority and services in its manifest.
plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "de.jeanlucmakiola.floret.sync"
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
    api(project(":accounts"))
    api("de.jeanlucmakiola.floret.core:caldav")
    api(libs.kotlinx.coroutines.core)
    api(libs.androidx.datastore.preferences)
    api(libs.androidx.work.runtime.ktx)
    // Only for an app that turns push on (SyncConfig.push): it brings exported
    // components and WAKE_LOCK into the manifest, so the app adds it itself.
    compileOnly(libs.unifiedpush.connector)

    implementation(libs.androidx.core.ktx)

    testImplementation(libs.junit.jupiter.api)
    testRuntimeOnly(libs.junit.jupiter.engine)
    testRuntimeOnly(libs.junit.platform.launcher)
    testImplementation(libs.truth)
    testImplementation(libs.kotlinx.coroutines.test)
}
