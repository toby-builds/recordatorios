package de.jeanlucmakiola.floret.crash

/**
 * The per-app facts the shared crash machinery needs: the app's display name
 * (for the report header and labels) and its issue-tracker URLs. Supplied once
 * at [CrashReporter.install]; ambient thereafter, so the dialog and submit flow
 * read it without the caller threading it through.
 *
 * URLs are passed as plain strings (resolved from each app's own resources)
 * rather than kit resources, since they differ per app and are not translated.
 *
 * The prefilled issue's title and body are *not* here: they are posted to the
 * tracker rather than shown in the app, so they are fixed English text owned by
 * the kit (see [submitCrashReport]) and cannot pick up the device language.
 */
data class CrashConfig(
    /** Display name, e.g. "Agendula". Used in the report header and dialog copy. */
    val appLabel: String,
    /** Issue tracker "new issue" endpoint; the crash flow appends title + body. */
    val newIssueUrl: String,
    /** Issue tracker entry point for a manual (non-crash) report — e.g. a chooser. */
    val chooseIssueUrl: String,
)
