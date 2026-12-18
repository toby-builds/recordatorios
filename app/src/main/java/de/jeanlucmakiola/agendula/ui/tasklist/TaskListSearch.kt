package de.jeanlucmakiola.agendula.ui.tasklist

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import de.jeanlucmakiola.agendula.R
import de.jeanlucmakiola.agendula.domain.ListSearchResult
import de.jeanlucmakiola.agendula.domain.Task
import de.jeanlucmakiola.agendula.ui.common.SearchPill
import de.jeanlucmakiola.floret.components.GroupedListInset
import de.jeanlucmakiola.floret.components.GroupedRow
import de.jeanlucmakiola.floret.components.GroupedSectionHeader
import de.jeanlucmakiola.floret.components.Position
import de.jeanlucmakiola.floret.components.positionOf
import de.jeanlucmakiola.floret.identity.FloretDensity

/** What submitting a search does: reopen the completed task of that title, or add a new one. */
internal sealed interface SearchSubmit {
    data class Reopen(val task: Task) : SearchSubmit
    data class Create(val title: String) : SearchSubmit
}

internal fun ListSearchResult.submitAction(canCreate: Boolean): SearchSubmit? {
    val exact = exactMatch
    return when {
        exact != null -> if (exact.isCompleted && !exact.isReadOnly) SearchSubmit.Reopen(exact) else null
        offerCreate && canCreate -> SearchSubmit.Create(query)
        else -> null
    }
}

/** The task list's top bar while searching: back closes the search. */
@Composable
internal fun TaskSearchBar(
    query: String,
    onQueryChange: (String) -> Unit,
    onSubmit: () -> Unit,
    onClose: () -> Unit,
) {
    Surface(color = MaterialTheme.colorScheme.surface) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(TopAppBarDefaults.windowInsets)
                .height(72.dp)
                .padding(start = 4.dp, end = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onClose) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = stringResource(R.string.back))
            }
            SearchPill(
                query = query,
                onQueryChange = onQueryChange,
                placeholder = stringResource(R.string.task_search_hint),
                imeAction = ImeAction.Done,
                onImeAction = onSubmit,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

/**
 * Search hits for one list: an "Add …" row while no task carries the typed
 * title, then the open matches and the completed ones, each a grouped run of
 * the list's own rows. Checking a completed hit off reopens it. [result] is
 * worked out off the main thread, so until it catches up with [query] only its
 * hits show, never an action for an older query.
 */
@Composable
internal fun TaskSearchResults(
    query: String,
    result: ListSearchResult,
    canCreate: Boolean,
    inner: PaddingValues,
    onCreate: (String) -> Unit,
    onToggle: (Task) -> Unit,
    onOpenTask: (Task) -> Unit,
) {
    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = inner.calculateTopPadding() + 8.dp),
        ) {
            val q = query.trim()
            val fresh = result.query == q
            val showCreate = fresh && canCreate && (result.offerCreate || result.adding)
            when {
                q.isEmpty() -> item(key = "prompt") {
                    EmptyState(stringResource(R.string.task_search_prompt), icon = Icons.Rounded.Search)
                }
                fresh && !showCreate && result.open.isEmpty() && result.completed.isEmpty() ->
                    item(key = "empty") { EmptyState(stringResource(R.string.home_search_empty, q), icon = Icons.Rounded.Search) }
            }
            if (showCreate) {
                item(key = "create") {
                    GroupedRow(
                        title = stringResource(R.string.task_search_add, q),
                        position = Position.Alone,
                        dimmed = result.adding,
                        leading = { Icon(Icons.Rounded.Add, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                        minHeight = FloretDensity.cardRowHeight,
                        onClick = if (result.adding) null else ({ onCreate(q) }),
                    )
                }
            }
            if (q.isEmpty()) return@LazyColumn
            hitSection("open", R.string.task_search_open, result.open, onToggle, onOpenTask)
            hitSection("completed", R.string.section_completed, result.completed, onToggle, onOpenTask)
            item(key = "bottom-inset") {
                Spacer(Modifier.windowInsetsBottomHeight(WindowInsets.navigationBars.union(WindowInsets.ime)))
            }
        }
    }
}

private fun LazyListScope.hitSection(
    key: String,
    label: Int,
    tasks: List<Task>,
    onToggle: (Task) -> Unit,
    onOpenTask: (Task) -> Unit,
) {
    if (tasks.isEmpty()) return
    item(key = "hdr-$key") { GroupedSectionHeader(stringResource(label)) }
    itemsIndexed(tasks, key = { _, t -> "$key-${t.occurrenceKey}" }) { index, task ->
        Box(
            Modifier
                .padding(horizontal = GroupedListInset)
                .padding(bottom = if (index == tasks.lastIndex) 0.dp else 2.dp),
        ) {
            TaskRowContent(
                task = task,
                position = positionOf(index, tasks.size),
                showListName = false,
                subtaskDone = task.subtaskDone,
                subtaskTotal = task.subtaskTotal,
                expanded = false,
                onToggleExpand = null,
                onToggle = { onToggle(task) },
                onClick = { onOpenTask(task) },
            )
        }
    }
}
