package de.jeanlucmakiola.floret.components

import android.content.ActivityNotFoundException
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource

/** Where the handover step stands; the app maps its own results onto it. */
sealed interface HandoverStepState {
    data object Offer : HandoverStepState
    data object Working : HandoverStepState

    /** Signed with another key: only the settings-file route is left. */
    data object Refused : HandoverStepState

    /** The other edition didn't answer. */
    data object Unavailable : HandoverStepState

    /** A picked file could not be read or applied, in the app's words. */
    data class Failed(val message: String) : HandoverStepState

    /** Brought over, but the [skipped] settings (in the app's words) could not come along. */
    data class Done(val skipped: List<String>) : HandoverStepState
}

/**
 * Onboarding step offering to take over the settings of the other edition of
 * the app, [sibling] by name, when it is installed. Where it can't hand them
 * over itself (another signing key), a settings backup exported there is the
 * way across. Ends on a summary when some settings could not come along.
 *
 * [points] fills the space under the explanation, typically [BenefitRow]s
 * saying what comes along and what doesn't; `fallback` is true once only the
 * file route is left. [hero], [progress] and [navigationIcon] are the
 * flow's, as in the steps around it. [onNoFilePicker] runs when no app can
 * pick a document. The strings are English defaults an app overrides by
 * resource merge.
 */
@Composable
fun HandoverStep(
    sibling: String,
    state: HandoverStepState,
    onTakeOver: () -> Unit,
    onImportFile: (Uri) -> Unit,
    onSkip: () -> Unit,
    onFinished: () -> Unit,
    hero: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    doneHero: @Composable () -> Unit = hero,
    progress: (@Composable () -> Unit)? = null,
    navigationIcon: (@Composable () -> Unit)? = null,
    onNoFilePicker: () -> Unit = {},
    points: @Composable ColumnScope.(fallback: Boolean) -> Unit = {},
) {
    val pickFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let(onImportFile)
    }
    if (state is HandoverStepState.Done) {
        HandoverDone(state, onFinished, doneHero, modifier, progress, navigationIcon)
        return
    }
    val working = state == HandoverStepState.Working
    val fallback = state is HandoverStepState.Refused ||
        state is HandoverStepState.Unavailable ||
        state is HandoverStepState.Failed
    val supporting = when (state) {
        HandoverStepState.Refused -> stringResource(R.string.onboarding_handover_refused, sibling)
        HandoverStepState.Unavailable -> stringResource(R.string.onboarding_handover_unavailable, sibling)
        is HandoverStepState.Failed -> state.message
        else -> stringResource(R.string.onboarding_handover_body, sibling)
    }

    OnboardingScaffold(
        modifier = modifier,
        progress = progress,
        navigationIcon = navigationIcon,
        topSpacing = OnboardingSpace.lg,
        hero = hero,
        actions = {
            if (fallback) {
                OnboardingPrimaryButton(
                    text = stringResource(R.string.onboarding_handover_file_button),
                    onClick = {
                        try {
                            pickFile.launch(arrayOf("application/json", "text/plain", "*/*"))
                        } catch (_: ActivityNotFoundException) {
                            onNoFilePicker()
                        }
                    },
                )
            } else {
                OnboardingPrimaryButton(
                    text = stringResource(
                        if (working) R.string.onboarding_handover_working else R.string.onboarding_handover_button,
                    ),
                    onClick = onTakeOver,
                    enabled = !working,
                )
            }
            TextButton(
                onClick = onSkip,
                enabled = !working,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.onboarding_handover_skip_button))
            }
        },
        headline = stringResource(R.string.onboarding_handover_title),
        supporting = supporting,
    ) {
        Spacer(Modifier.height(OnboardingSpace.lg))
        points(fallback)
    }
}

@Composable
private fun HandoverDone(
    state: HandoverStepState.Done,
    onFinished: () -> Unit,
    hero: @Composable () -> Unit,
    modifier: Modifier,
    progress: (@Composable () -> Unit)?,
    navigationIcon: (@Composable () -> Unit)?,
) {
    OnboardingScaffold(
        modifier = modifier,
        progress = progress,
        navigationIcon = navigationIcon,
        topSpacing = OnboardingSpace.lg,
        hero = hero,
        actions = {
            OnboardingPrimaryButton(
                text = stringResource(R.string.onboarding_handover_continue_button),
                onClick = onFinished,
            )
        },
        headline = stringResource(R.string.onboarding_handover_done_title),
        supporting = stringResource(R.string.onboarding_handover_done_body),
    ) {
        Spacer(Modifier.height(OnboardingSpace.lg))
        state.skipped.forEach { skipped ->
            Text(
                "• $skipped",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(OnboardingSpace.xs))
        }
    }
}
