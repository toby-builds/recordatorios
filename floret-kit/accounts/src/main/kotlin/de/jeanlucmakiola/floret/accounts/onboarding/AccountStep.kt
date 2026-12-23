package de.jeanlucmakiola.floret.accounts.onboarding

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.jeanlucmakiola.floret.accounts.add.ADD_ACCOUNT_STEPS
import de.jeanlucmakiola.floret.accounts.add.AddAccountScreen
import de.jeanlucmakiola.floret.accounts.add.AddAccountViewModel

/**
 * The add-account wizard as a step of the app's own onboarding, counting its
 * screens in the outer flow's progress.
 *
 * The wizard's length depends on the provider (one more screen where an app
 * password has to be minted first), so [onStepCountChanged] reports it for the
 * host to grow its total; [ADD_ACCOUNT_STEPS] is the shortest it can be.
 *
 * @param position this step's 1-based place in the outer flow.
 * @param total the outer flow's length, the wizard's steps included.
 * @param onFinished the wizard ended; `added` is false when the user backed out.
 */
@Composable
fun AccountOnboardingStep(
    viewModel: AddAccountViewModel,
    appName: String,
    position: Int,
    total: Int,
    onStepCountChanged: (Int) -> Unit,
    onFinished: (added: Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(state.totalSteps) { onStepCountChanged(state.totalSteps) }
    AddAccountScreen(
        viewModel = viewModel,
        appName = appName,
        onDone = { onFinished(true) },
        onBack = { onFinished(false) },
        modifier = modifier,
        stepOffset = position - 1,
        totalSteps = total,
    )
}
