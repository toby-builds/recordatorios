package de.jeanlucmakiola.agendula.ui.common

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import de.jeanlucmakiola.floret.components.BusyIndicator
import de.jeanlucmakiola.floret.identity.rememberLoopingMotion

/**
 * Pull down to sync every account (#73). Without an account there is nothing
 * to sync, so the gesture is off. [topPadding] keeps the indicator below a top
 * bar the content scrolls under. Under reduced motion the indicator is a still
 * ring rather than the morphing loading shape (#157).
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SyncPullBox(
    available: Boolean,
    syncing: Boolean,
    onSync: () -> Unit,
    modifier: Modifier = Modifier,
    topPadding: Dp = 0.dp,
    content: @Composable BoxScope.() -> Unit,
) {
    if (!available) {
        Box(modifier, content = content)
        return
    }
    val state = rememberPullToRefreshState()
    val looping = rememberLoopingMotion()
    PullToRefreshBox(
        isRefreshing = syncing,
        onRefresh = onSync,
        modifier = modifier,
        state = state,
        indicator = {
            val placement = Modifier.align(Alignment.TopCenter).padding(top = topPadding)
            if (looping) {
                PullToRefreshDefaults.LoadingIndicator(state = state, isRefreshing = syncing, modifier = placement)
            } else {
                // Reduced motion: a still ring that fills with the pull and stays full while syncing.
                PullToRefreshDefaults.IndicatorBox(
                    state = state,
                    isRefreshing = syncing,
                    modifier = placement,
                    containerColor = PullToRefreshDefaults.loadingIndicatorContainerColor,
                ) {
                    BusyIndicator(
                        progress = { if (syncing) 1f else state.distanceFraction.coerceIn(0f, 1f) },
                        modifier = Modifier.size(24.dp),
                        strokeWidth = 2.5.dp,
                    )
                }
            }
        },
        content = content,
    )
}
