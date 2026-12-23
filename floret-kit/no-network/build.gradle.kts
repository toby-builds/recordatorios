// no-network — a source scan for apps that promise an edition with no network
// code: assertNoNetworkCode() fails on any Kotlin/Java file in the given source
// sets that uses a network API, outside an allowlist. Plain JVM with no test
// framework dependency, so an app adds it with testImplementation and calls it
// from whatever runner it uses.
plugins {
    alias(libs.plugins.kotlin.jvm)
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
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

tasks.test {
    useJUnitPlatform()
}
