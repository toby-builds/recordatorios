package de.jeanlucmakiola.floret.components

import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ProgressIndicatorDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import de.jeanlucmakiola.floret.identity.rememberLoopingMotion
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.progressBarRangeInfo

/**
 * A small "working on it" spinner that honours reduced motion: the indeterminate
 * circular indicator normally, a still three-quarter ring when looping motion is
 * off. Size it through [modifier].
 *
 * With [progress] set the ring is always still and drawn at that fraction (a
 * pull's travel, say), while still reading out as busy.
 */
@Composable
fun BusyIndicator(
    modifier: Modifier = Modifier,
    progress: (() -> Float)? = null,
    strokeWidth: Dp = ProgressIndicatorDefaults.CircularStrokeWidth,
) {
    if (progress == null && rememberLoopingMotion()) {
        CircularProgressIndicator(modifier, strokeWidth = strokeWidth)
    } else {
        // Read out as busy, not as a fraction that means nothing.
        CircularProgressIndicator(
            progress = progress ?: { STILL_PROGRESS },
            modifier = modifier.clearAndSetSemantics { progressBarRangeInfo = ProgressBarRangeInfo.Indeterminate },
            strokeWidth = strokeWidth,
        )
    }
}

private const val STILL_PROGRESS = 0.75f
