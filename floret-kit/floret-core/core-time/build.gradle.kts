plugins {
    alias(libs.plugins.kotlin.jvm)
}

// Date/time helpers shared by both design kits: local-day windows, ISO and
// grid-row week numbers, locale/zone-aware Instant formatting with an optional
// 12/24-hour override, and the epoch-millis <-> kotlin.time.Instant bridge.
// kotlin.time and java.time only (java.time is native on Android minSdk 26+),
// no third-party dependencies.
//
// Moved here from floret-kit and floret-kit-desktop, which carried identical
// copies. The package stays de.jeanlucmakiola.floret.time so the kits can
// forward to this module without touching a single import in the apps.

dependencies {
    testImplementation(libs.junit.jupiter.api)
    testRuntimeOnly(libs.junit.jupiter.engine)
    testRuntimeOnly(libs.junit.platform.launcher)
    testImplementation(libs.truth)
}

tasks.test {
    useJUnitPlatform()
}
