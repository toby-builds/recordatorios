package de.jeanlucmakiola.floret.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FabPosition
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import de.jeanlucmakiola.floret.identity.predictiveBack

/**
 * The family's collapsing scaffold for settings hubs, sub-screens and the
 * full-screen pickers. By default a [LargeTopAppBar] whose title shrinks into
 * the bar as the content scrolls — for settings and sub-screens, where the large
 * header sets the page — over a vertically scrolling content column. [content]
 * lays out the connected grouped rows. The back content description uses the
 * kit's `back` string, which an app can override with its own (localized) `back`.
 *
 * Set [largeTopBar] to false for a pinned, single-line [TopAppBar] instead: the
 * title sits in the bar from the start with no expanded header to scroll past.
 * Preferred for selection pickers, where the tall header is only empty space
 * above a short list.
 *
 * Optional extras, all defaulting to the bare scaffold so existing callers are
 * unchanged: [actions] adds trailing app-bar items; [snackbarHost] hosts
 * transient messages; [floatingActionButton] (with
 * [floatingActionButtonPosition]) places a FAB the underlying [Scaffold]
 * positions and insets — for a list destination whose primary action is "add";
 * [predictiveBack] (off by default) wires the gesture preview to [onBack] for
 * full-screen surfaces that want it, with [visible] passed through to
 * [Modifier.predictiveBack] for a surface that is shown and hidden in place.
 *
 * [onBack] is optional. Pass null for a **top-level destination** — a tab in an
 * app's navigation bar, say — which has nothing to go back to: no navigation
 * icon is drawn, and [predictiveBack] wires nothing, so the gesture falls
 * through to whoever owns the back stack above.
 *
 * Set [scrollable] to false when [content] brings its own scrolling container.
 * The default column scrolls as a whole, which composes every row up front —
 * fine for the short lists these surfaces normally hold, but a list long enough
 * to need a [androidx.compose.foundation.lazy.LazyColumn] can neither nest one
 * inside it (same-axis scrolling throws) nor afford the eager pass. Opting out
 * hands [content] a plain, unscrolled column to fill instead; the insets, IME
 * padding and bar behaviour are unchanged, so a lazy list simply takes over the
 * scrolling and gets the top bar's collapse for free through the shared
 * nested-scroll connection.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CollapsingScaffold(
    title: String,
    onBack: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    largeTopBar: Boolean = true,
    predictiveBack: Boolean = false,
    visible: Boolean? = null,
    scrollable: Boolean = true,
    actions: @Composable RowScope.() -> Unit = {},
    snackbarHost: @Composable () -> Unit = {},
    floatingActionButton: @Composable () -> Unit = {},
    floatingActionButtonPosition: FabPosition = FabPosition.End,
    content: @Composable ColumnScope.() -> Unit,
) {
    val scrollBehavior = if (largeTopBar) {
        TopAppBarDefaults.exitUntilCollapsedScrollBehavior(rememberTopAppBarState())
    } else {
        TopAppBarDefaults.pinnedScrollBehavior(rememberTopAppBarState())
    }
    Scaffold(
        modifier = modifier
            .then(
                if (predictiveBack && onBack != null) {
                    Modifier.predictiveBack(onBack = onBack, visible = visible)
                } else {
                    Modifier
                },
            )
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
            .nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            val navigationIcon = @Composable {
                // A top-level destination has nothing to go back to, so a null
                // [onBack] draws no arrow at all rather than an arrow that lies.
                if (onBack != null) {
                    IconButton(onClick = onBack) {
                        Icon(
                            Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = stringResource(R.string.back),
                        )
                    }
                }
            }
            if (largeTopBar) {
                LargeTopAppBar(
                    title = { Text(title) },
                    navigationIcon = navigationIcon,
                    actions = actions,
                    scrollBehavior = scrollBehavior,
                    colors = TopAppBarDefaults.largeTopAppBarColors(
                        scrolledContainerColor = MaterialTheme.colorScheme.surface,
                    ),
                )
            } else {
                TopAppBar(
                    title = { Text(title) },
                    navigationIcon = navigationIcon,
                    actions = actions,
                    scrollBehavior = scrollBehavior,
                    colors = TopAppBarDefaults.topAppBarColors(
                        scrolledContainerColor = MaterialTheme.colorScheme.surface,
                    ),
                )
            }
        },
        snackbarHost = snackbarHost,
        floatingActionButton = floatingActionButton,
        floatingActionButtonPosition = floatingActionButtonPosition,
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .padding(innerPadding)
                // Consume the scaffold's bar insets so imePadding adds only the
                // keyboard height beyond them (max, not sum).
                .consumeWindowInsets(innerPadding)
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.surface)
                .imePadding()
                .then(
                    if (scrollable) {
                        Modifier
                            .verticalScroll(rememberScrollState())
                            .padding(top = 8.dp, bottom = 24.dp)
                    } else {
                        // The content scrolls itself, so it also owns the edge
                        // spacing — a lazy list wants it as contentPadding, or
                        // the first and last rows clip instead of scrolling
                        // under the bars.
                        Modifier
                    },
                ),
            content = content,
        )
    }
}
