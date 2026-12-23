package de.jeanlucmakiola.agendula.ui.onboarding

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import de.jeanlucmakiola.agendula.R
import de.jeanlucmakiola.floret.accounts.onboarding.SyncOfferStep as KitSyncOfferStep

/**
 * The fork: connect a CalDAV account now, or stay on the device. Saying yes
 * hands the next steps to the add-account wizard; saying no leaves a list to
 * make and a copy to think about.
 */
@Composable
internal fun SyncOfferStep(chrome: StepChrome, onAnswered: (connect: Boolean) -> Unit) {
    KitSyncOfferStep(
        appName = stringResource(R.string.app_name),
        onAnswered = onAnswered,
        hero = { SquircleHero(Icons.Rounded.CloudSync) },
        modifier = chrome.modifier,
        progress = { StepProgress(chrome) },
        navigationIcon = stepNavigationIcon(chrome),
    )
}
