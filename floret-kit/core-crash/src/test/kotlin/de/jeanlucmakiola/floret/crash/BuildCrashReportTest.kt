package de.jeanlucmakiola.floret.crash

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

class BuildCrashReportTest {

    private val ctx = CrashContext(
        appVersionName = "1.2.3",
        appVersionCode = 10203,
        sdkInt = 34,
        androidRelease = "14",
        manufacturer = "Acme",
        model = "Pixel",
        locale = "en-US",
    )

    @Test
    fun `report leads with the app label header`() {
        val report = buildCrashReport(ctx, RuntimeException("boom"), 0L, "Agendula")
        assertThat(report.lineSequence().first()).isEqualTo("Agendula crash report")
    }

    @Test
    fun `report includes the allowlisted facts and the stack trace`() {
        val report = buildCrashReport(ctx, IllegalStateException("kaboom"), 0L, "Calendula")
        assertThat(report).contains("App version: 1.2.3 (10203)")
        assertThat(report).contains("Android: 14 (API 34)")
        assertThat(report).contains("Device: Acme Pixel")
        assertThat(report).contains("Locale: en-US")
        assertThat(report).contains("Stack trace:")
        assertThat(report).contains("kaboom")
    }

    @Test
    fun `the throwable's message and type appear in the trace`() {
        val report = buildCrashReport(ctx, IllegalArgumentException("bad arg"), 0L, "App")
        assertThat(report).contains("IllegalArgumentException")
        assertThat(report).contains("bad arg")
    }
}
