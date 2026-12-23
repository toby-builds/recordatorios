package de.jeanlucmakiola.floret.locale

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.core.os.ConfigurationCompat
import java.util.Locale

/**
 * The current display [Locale], read observably from [LocalConfiguration].
 *
 * Use this rather than [Locale.getDefault] anywhere a composable formats a date,
 * a name or a number. [AppLanguage.apply] changes the language inside a running
 * process, so a locale captured once — in a `val`, a top-level formatter, or a
 * `remember {}` with no key — goes stale and keeps rendering the old language.
 * Reading through [LocalConfiguration] keys recomposition to the configuration,
 * so the UI follows the switch. (Android lint flags the alternative as
 * NonObservableLocale.)
 */
@Composable
fun currentLocale(): Locale {
    val configuration = LocalConfiguration.current
    return remember(configuration) {
        ConfigurationCompat.getLocales(configuration).get(0) ?: Locale.getDefault()
    }
}
