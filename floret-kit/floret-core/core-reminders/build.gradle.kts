plugins {
    alias(libs.plugins.kotlin.jvm)
}

// Reminder-lead plumbing shared by both design kits: the lead-time unit model
// (ReminderUnit, decomposeReminderMinutes), leads that count from a target's
// start or end (ReminderLead), the per-target override model (ReminderOverride
// and its resolution helpers) and the stored-format codec
// (ReminderOverrideCodec, separators configurable so each app keeps its
// on-disk format). Each app layers its own storage and string labels on top.
// No third-party dependencies.
//
// Moved here from floret-kit and floret-kit-desktop, which carried identical
// copies. The package stays de.jeanlucmakiola.floret.reminders, as for
// :core-time.

dependencies {
    testImplementation(libs.junit.jupiter.api)
    testRuntimeOnly(libs.junit.jupiter.engine)
    testRuntimeOnly(libs.junit.platform.launcher)
    testImplementation(libs.truth)
}

tasks.test {
    useJUnitPlatform()
}
