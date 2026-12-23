package de.jeanlucmakiola.agendula.ui.onboarding

import androidx.compose.runtime.Composable

/** Never reached: without sync the flow skips [OnboardingStep.SyncOffer]. */
@Suppress("UNUSED_PARAMETER")
@Composable
internal fun SyncOfferStep(chrome: StepChrome, onAnswered: (connect: Boolean) -> Unit) = Unit
