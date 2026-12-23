// quickadd — the family's one-line quick-add syntax: `@date` and `+list` tokens
// read as they are typed (QuickAddSyntax), the words they understand
// (QuickAddKeywords) with their English strings as overridable resources, and
// the locale's short date form. Moved here from Agendula so Calendula reads the
// same input the same way. The bar itself stays per app.
//
// Android only for the keyword resources; the parser has no Android imports.
plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "de.jeanlucmakiola.floret.quickadd"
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
    testImplementation(libs.junit.jupiter.api)
    testRuntimeOnly(libs.junit.jupiter.engine)
    testRuntimeOnly(libs.junit.platform.launcher)
    testImplementation(libs.truth)
}
