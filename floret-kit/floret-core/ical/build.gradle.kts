plugins {
    alias(libs.plugins.kotlin.jvm)
}

// Calendar events as iCalendar: the RFC 5545 parser and writer, recurrence
// (RRULE, EXDATE, occurrences), reminders (VALARM leads, all-day times, the
// reminder plan), event colours and the event form. Extracted from Android
// Calendula's `domain/`, which was ahead of the desktop copy.
//
// No HTTP, no CalDAV and no storage here: `:caldav` moves bodies, this module
// says what they mean. Dates are kotlinx-datetime and `kotlin.time.Instant`,
// as in Calendula.

dependencies {
    api(libs.kotlinx.datetime)

    testImplementation(libs.junit.jupiter.api)
    testRuntimeOnly(libs.junit.jupiter.engine)
    testRuntimeOnly(libs.junit.platform.launcher)
    testImplementation(libs.truth)
}

tasks.test {
    useJUnitPlatform()
}
