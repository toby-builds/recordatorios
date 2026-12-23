package de.jeanlucmakiola.floret.crash

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.core.net.toUri

/**
 * Hand the captured crash report off to the user's chosen channel: the report
 * is copied to the clipboard (the reliable path for a full stack trace) and the
 * project's "new issue" page is opened with the body prefilled. Nothing is sent
 * automatically — the apps have no network access; the user reviews and submits
 * the issue themselves. Issue-tracker URLs and the app label come from the
 * installed [CrashReporter.config].
 *
 * What the user *sees* here — the dialog, the toasts, the clipboard label — is
 * translated. What is *posted* is not: see [buildIssueBody].
 */
fun submitCrashReport(context: Context, report: String) {
    val config = CrashReporter.config ?: return
    copyReportToClipboard(context, config.appLabel, report)
    val opened = runCatching {
        context.startActivity(Intent(Intent.ACTION_VIEW, buildIssueUri(config, report)))
    }.isSuccess
    val message = if (opened) R.string.crash_report_copied else R.string.crash_report_open_failed
    Toast.makeText(context, message, Toast.LENGTH_LONG).show()
}

/** Open the issue tracker's entry point for a manual (non-crash) report. */
fun openIssueTracker(context: Context) {
    val url = CrashReporter.config?.chooseIssueUrl ?: return
    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, url.toUri())) }
}

private fun copyReportToClipboard(context: Context, appLabel: String, report: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    val label = context.getString(R.string.crash_report_clip_label, appLabel)
    clipboard.setPrimaryClip(ClipData.newPlainText(label, report))
}

/**
 * The `issues/new` URL with `title` and `body` prefilled. A full report can blow
 * past URL-length limits, so an over-long one is left out of the link (with a
 * "paste from clipboard" placeholder) — the clipboard copy is the source of
 * truth in that case.
 */
private fun buildIssueUri(config: CrashConfig, report: String) =
    config.newIssueUrl.toUri().buildUpon()
        .appendQueryParameter("title", ISSUE_TITLE)
        .appendQueryParameter("body", buildIssueBody(config.appLabel, report))
        .build()

/**
 * The prefilled issue body. Deliberately hard-coded English rather than a string
 * resource: this text is filed in the project's issue tracker, where maintainers
 * read it, so it must not follow the device language — a report from a French
 * phone used to arrive as a French issue. Everything the reporter sees inside
 * the app stays translated.
 */
internal fun buildIssueBody(appLabel: String, report: String): String {
    val block = if (report.length > MAX_URL_REPORT_CHARS) REPORT_TOO_LONG else "```\n$report\n```"
    return "Thanks for reporting a crash in $appLabel. Please add anything you remember " +
        "about what you were doing, then submit.\n\n" +
        "### What happened\n\n\n" +
        "### Crash report\n$block\n"
}

/** Title of the prefilled issue. English, for the same reason as the body. */
internal const val ISSUE_TITLE = "Crash report"

/** Stands in for a report too long to carry in the link; it is on the clipboard. */
private const val REPORT_TOO_LONG =
    "_(The report was too long for this link — paste it from your clipboard here.)_"

/** Keep the prefilled body comfortably under common URL-length ceilings. */
private const val MAX_URL_REPORT_CHARS = 6_000
