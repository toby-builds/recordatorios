package de.jeanlucmakiola.floret.accounts.onboarding

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import de.jeanlucmakiola.floret.accounts.R
import de.jeanlucmakiola.floret.components.BenefitRow
import de.jeanlucmakiola.floret.components.OnboardingPrimaryButton
import de.jeanlucmakiola.floret.components.OnboardingScaffold
import de.jeanlucmakiola.floret.components.OnboardingSpace

/**
 * The onboarding fork: connect a CalDAV account now, or stay on the device.
 *
 * The app keeps its own onboarding flow and drops this in as one step; [hero],
 * [progress] and [navigationIcon] are the flow's, so the step looks like the
 * ones around it. A yes is usually followed by [AccountOnboardingStep].
 *
 * @param appName fills the strings that name the app.
 */
@Composable
fun SyncOfferStep(
    appName: String,
    onAnswered: (connect: Boolean) -> Unit,
    hero: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    progress: (@Composable () -> Unit)? = null,
    navigationIcon: (@Composable () -> Unit)? = null,
) {
    OnboardingScaffold(
        modifier = modifier,
        hero = hero,
        progress = progress,
        navigationIcon = navigationIcon,
        topSpacing = OnboardingSpace.md,
        headline = stringResource(R.string.onboarding_sync_title),
        supporting = stringResource(R.string.onboarding_sync_body, appName),
        actions = {
            OnboardingPrimaryButton(
                text = stringResource(R.string.onboarding_sync_connect),
                onClick = { onAnswered(true) },
            )
            TextButton(
                onClick = { onAnswered(false) },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.onboarding_sync_skip))
            }
        },
    ) {
        Spacer(Modifier.height(OnboardingSpace.xl))
        BenefitRow(
            icon = Icons.Rounded.Devices,
            title = stringResource(R.string.onboarding_sync_devices_title),
            body = stringResource(R.string.onboarding_sync_devices_body),
        )
        Spacer(Modifier.height(OnboardingSpace.sm))
        BenefitRow(
            icon = Icons.Rounded.Backup,
            title = stringResource(R.string.onboarding_sync_copy_title),
            body = stringResource(R.string.onboarding_sync_copy_body),
        )
        Spacer(Modifier.height(OnboardingSpace.sm))
        BenefitRow(
            icon = Icons.Rounded.Lock,
            title = stringResource(R.string.onboarding_sync_yours_title),
            body = stringResource(R.string.onboarding_sync_yours_body, appName),
        )
    }
}
