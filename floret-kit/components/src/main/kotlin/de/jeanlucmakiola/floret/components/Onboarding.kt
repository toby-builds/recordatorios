package de.jeanlucmakiola.floret.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Standard touch target, reserved for the shell's navigation slot. */
private val NavigationSlotSize = 48.dp

/** MD3 8dp spacing scale shared by the onboarding screens. */
object OnboardingSpace {
    val xs = 8.dp
    val sm = 16.dp
    val md = 24.dp
    val lg = 32.dp
    val xl = 48.dp
}

/**
 * Shared onboarding shell: a scrollable, centred [hero] + [body] with the
 * call(s) to action ([actions]) pinned to the bottom (clear of the navigation
 * bar). The content slot is centred horizontally; benefit rows fill the width so
 * their own content left-aligns. Each app supplies its own hero so the apps read
 * as one family while keeping their own mark.
 *
 * A multi-step flow passes [progress] (see [OnboardingProgress]), which is
 * pinned above the scrolling content, and [navigationIcon] for a step that can
 * be stepped back from. The navigation slot's width is reserved whether or not
 * it is filled, and mirrored on the other side, so the progress stays centred
 * and does not shift as steps come and go.
 *
 * [topSpacing] gives a step whose hero is a large picture rather than a mark
 * room to breathe. [contentPadding] is the scrolling column's own horizontal
 * inset — a step built from grouped rows passes 0, since those carry their own.
 *
 * [scrollingActions] moves the actions off the bottom bar and onto the end of
 * the scrolling content, for a step whose content is taller than the screen: a
 * pinned bar there eats the room the content needs and hides the fact that
 * there is more of it below.
 *
 * [headline] and [supporting] are the step's centred title and muted
 * explanation, drawn at the top of [body] — the block nearly every step opens
 * with. [body] then continues below them, and may be left out entirely.
 */
@Composable
fun OnboardingScaffold(
    hero: @Composable () -> Unit,
    actions: @Composable ColumnScope.() -> Unit,
    modifier: Modifier = Modifier,
    progress: (@Composable () -> Unit)? = null,
    navigationIcon: (@Composable () -> Unit)? = null,
    topSpacing: Dp = OnboardingSpace.xl,
    contentPadding: Dp = OnboardingSpace.md,
    scrollingActions: Boolean = false,
    headline: String? = null,
    supporting: String? = null,
    body: @Composable ColumnScope.() -> Unit = {},
) {
    Scaffold(
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.surface,
        topBar = {
            if (progress != null || navigationIcon != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(horizontal = OnboardingSpace.xs, vertical = OnboardingSpace.sm),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(NavigationSlotSize)) { navigationIcon?.invoke() }
                    Box(Modifier.weight(1f)) { progress?.invoke() }
                    Spacer(Modifier.width(NavigationSlotSize))
                }
            }
        },
        bottomBar = {
            // Pinned actions carry the navigation-bar inset themselves; scrolling
            // ones get it from the scaffold's own content padding.
            if (!scrollingActions) {
                ActionsColumn(
                    horizontalPadding = OnboardingSpace.md,
                    insetBottom = true,
                    content = actions,
                )
            }
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = contentPadding),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.height(topSpacing))
            hero()
            Spacer(Modifier.height(OnboardingSpace.lg))
            if (headline != null) {
                Text(
                    text = headline,
                    style = MaterialTheme.typography.headlineMedium,
                    textAlign = TextAlign.Center,
                )
            }
            if (headline != null && supporting != null) Spacer(Modifier.height(12.dp))
            if (supporting != null) {
                Text(
                    text = supporting,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
            body()
            // No inset of its own: scrolling actions sit inside the content
            // column, so they line up with whatever is above them.
            if (scrollingActions) {
                ActionsColumn(
                    horizontalPadding = 0.dp,
                    insetBottom = false,
                    content = actions,
                )
            }
            Spacer(Modifier.height(OnboardingSpace.md))
        }
    }
}

/**
 * The step's main call to action for [OnboardingScaffold]'s `actions`: a
 * full-width 56dp filled button with a `titleMedium` label, and an optional
 * [trailingIcon] (e.g. a forward arrow) after it.
 */
@Composable
fun OnboardingPrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    trailingIcon: ImageVector? = null,
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.fillMaxWidth().height(56.dp),
        contentPadding = if (trailingIcon != null) {
            ButtonDefaults.ButtonWithIconContentPadding
        } else {
            ButtonDefaults.ContentPadding
        },
    ) {
        Text(text = text, style = MaterialTheme.typography.titleMedium)
        if (trailingIcon != null) {
            Spacer(Modifier.width(OnboardingSpace.xs))
            Icon(imageVector = trailingIcon, contentDescription = null, modifier = Modifier.size(20.dp))
        }
    }
}

/** The call-to-action stack, wherever the shell has put it. */
@Composable
private fun ActionsColumn(
    horizontalPadding: Dp,
    insetBottom: Boolean,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (insetBottom) Modifier.navigationBarsPadding() else Modifier)
            .padding(horizontal = horizontalPadding, vertical = OnboardingSpace.sm),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
        content = content,
    )
}

/**
 * Where a multi-step onboarding flow has got to: one capsule per step, filled up
 * to and including [step] (1-based), with [label] — the caller's own localised
 * "Step 2 of 4" — underneath.
 *
 * The capsules carry no semantics of their own; [label] is the accessible
 * description, so a screen reader hears the position once rather than counting
 * decorations.
 */
@Composable
fun OnboardingProgress(
    step: Int,
    total: Int,
    label: String,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clearAndSetSemantics { },
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            repeat(total) { index ->
                val done = index < step
                val color by animateColorAsState(
                    targetValue = if (done) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerHighest
                    },
                    label = "onboarding-progress-segment",
                )
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(4.dp)
                        .clip(CircleShape)
                        .background(color),
                )
            }
        }
        Spacer(Modifier.height(OnboardingSpace.xs))
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** One trust point: a tonal icon chip on the left, title + supporting text right. */
@Composable
fun BenefitRow(icon: ImageVector, title: String, body: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.secondaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.size(22.dp),
            )
        }
        Spacer(Modifier.width(OnboardingSpace.sm))
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = MaterialTheme.typography.titleMedium)
            Text(
                text = body,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
