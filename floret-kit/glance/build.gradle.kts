// glance — the family's shared home-screen-widget plumbing and M3 Expressive
// widget vocabulary, built on Jetpack Glance: the theme factory, the rounded
// WidgetSurface (solid/tinted/transparent backgrounds with the system corner
// radius), a header + expressive action-button recipe, a position-aware
// grouped-row primitive for Glance (cornerRadius has no per-corner overload, so
// this comes from four shape drawables instead), and the midnight-rollover +
// update-receiver plumbing every widget needs. App-agnostic: each app supplies
// its own colour schemes, data and receivers.
plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "de.jeanlucmakiola.floret.glance"
    compileSdk = 37

    defaultConfig {
        minSdk = 29
        consumerProguardFiles("consumer-rules.pro")
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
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
    // components supplies Position/positionOf (the row-shape math) and pastelize.
    implementation(project(":components"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.kotlinx.datetime)
    implementation(libs.kotlinx.coroutines.core)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.foundation)
    implementation(libs.androidx.material3)
    implementation(libs.androidx.glance.appwidget)
    implementation(libs.androidx.glance.material3)

    testImplementation(libs.junit.jupiter.api)
    testRuntimeOnly(libs.junit.jupiter.engine)
    testRuntimeOnly(libs.junit.platform.launcher)
    testImplementation(libs.truth)
    testImplementation(libs.kotlinx.coroutines.test)
}
