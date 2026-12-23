package de.jeanlucmakiola.agendula.ui.onboarding

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import de.jeanlucmakiola.agendula.R
import de.jeanlucmakiola.agendula.ui.accounts.AgendulaAddAccountViewModel
import de.jeanlucmakiola.floret.accounts.add.ADD_ACCOUNT_STEPS
import de.jeanlucmakiola.floret.accounts.onboarding.AccountOnboardingStep

/** The inline wizard's shortest length, before a provider is picked. */
internal const val ACCOUNT_STEP_SLOTS = ADD_ACCOUNT_STEPS

/** [OnboardingStep.Account]: the add-account wizard, given the whole screen. */
@Composable
internal fun AccountStep(state: OnboardingUiState, viewModel: OnboardingViewModel) {
    val account: AgendulaAddAccountViewModel = hiltViewModel()
    AccountOnboardingStep(
        viewModel = account,
        appName = stringResource(R.string.app_name),
        position = state.position,
        total = state.total,
        // ⚠️ The wizard grows a step for a provider that needs an app password
        // minted first, and the outer bar has to grow with it.
        onStepCountChanged = viewModel::onAccountStepsChanged,
        onFinished = viewModel::onAccountFinished,
    )
}
