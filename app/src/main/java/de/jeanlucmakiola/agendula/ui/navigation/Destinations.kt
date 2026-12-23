package de.jeanlucmakiola.agendula.ui.navigation

import androidx.navigation.NavType
import androidx.navigation.navArgument
import de.jeanlucmakiola.agendula.data.prefs.RuleCodec
import de.jeanlucmakiola.agendula.domain.Rule
import de.jeanlucmakiola.agendula.domain.SmartList
import de.jeanlucmakiola.agendula.domain.TaskFilter
import de.jeanlucmakiola.agendula.ui.filters.RuleEditResult
import de.jeanlucmakiola.agendula.ui.filters.RuleEditViewModel
import de.jeanlucmakiola.agendula.ui.filters.RulePurpose

/**
 * String-based route table for the app's [androidx.navigation.NavHost].
 *
 * Routes are kept stringly-typed (rather than the type-safe `@Serializable`
 * API) so we don't have to pull in the kotlinx-serialization Gradle plugin for
 * four small destinations. Each destination exposes a `route` template (for
 * `composable(...)`) and a builder that fills the arguments (for `navigate`).
 *
 * Argument convention: optional `Long`s default to [NO_ID] (`-1`) rather than
 * being nullable, which sidesteps the lack of a nullable-Long [NavType].
 */
object Dest {
    /** The store a rule's lists are qualified by in a route: any one, the same both ways. */
    private const val ROUTE_STORE = "ROUTE"


    const val NO_ID = -1L

    /** Home — smart lists + the user's lists. */
    const val LISTS = "lists"

    /** App preferences, on the hub. */
    const val SETTINGS = "settings"

    /** An `.ics` handed to us by another app. */
    object Import {
        const val ARG_URI = "uri"
        const val route = "import?$ARG_URI={$ARG_URI}"
        val arguments = listOf(navArgument(ARG_URI) { type = NavType.StringType; nullable = true; defaultValue = null })
        fun build(uri: android.net.Uri): String = "import?$ARG_URI=${android.net.Uri.encode(uri.toString())}"
    }

    /** App preferences, optionally opened on one sub-screen. */
    object Settings {
        const val ARG_SECTION = "section"
        const val ARG_ACCOUNT = "account"
        const val route = "settings?$ARG_SECTION={$ARG_SECTION}&$ARG_ACCOUNT={$ARG_ACCOUNT}"
        const val SECTION_ACCOUNTS = "Accounts"
        const val SECTION_BACKUP = "Backup"

        val arguments = listOf(
            navArgument(ARG_SECTION) { type = NavType.StringType; nullable = true; defaultValue = null },
            navArgument(ARG_ACCOUNT) { type = NavType.LongType; defaultValue = NO_ID },
        )

        fun buildAccount(accountId: Long): String = "settings?$ARG_ACCOUNT=$accountId"

        fun build(section: String? = null): String =
            if (section == null) SETTINGS else "settings?$ARG_SECTION=$section"
    }

    /**
     * One [TaskFilter]'s tasks. Carries one of `listId` (a real list), `smart`
     * (a [SmartList] name), `tag` or `filterId` (a saved filter); whichever is
     * set decides the filter. `view` narrows it to that view's scope.
     */
    object TaskList {
        const val ARG_LIST_ID = "listId"
        const val ARG_SMART = "smart"
        const val ARG_TAG = "tag"
        const val ARG_FILTER_ID = "filterId"
        const val ARG_VIEW = "view"
        const val ARG_DAY = "day"
        const val ARG_RULE = "rule"
        const val ARG_TITLE = "title"
        const val route = "taskList?$ARG_LIST_ID={$ARG_LIST_ID}&$ARG_SMART={$ARG_SMART}&$ARG_TAG={$ARG_TAG}" +
            "&$ARG_FILTER_ID={$ARG_FILTER_ID}&$ARG_VIEW={$ARG_VIEW}&$ARG_DAY={$ARG_DAY}" +
            "&$ARG_RULE={$ARG_RULE}&$ARG_TITLE={$ARG_TITLE}"

        val arguments = listOf(
            navArgument(ARG_LIST_ID) { type = NavType.LongType; defaultValue = NO_ID },
            navArgument(ARG_SMART) { type = NavType.StringType; nullable = true; defaultValue = null },
            navArgument(ARG_TAG) { type = NavType.StringType; nullable = true; defaultValue = null },
            navArgument(ARG_FILTER_ID) { type = NavType.LongType; defaultValue = NO_ID },
            navArgument(ARG_VIEW) { type = NavType.LongType; defaultValue = NO_ID },
            navArgument(ARG_DAY) { type = NavType.StringType; nullable = true; defaultValue = null },
            navArgument(ARG_RULE) { type = NavType.StringType; nullable = true; defaultValue = null },
            navArgument(ARG_TITLE) { type = NavType.StringType; nullable = true; defaultValue = null },
        )

        fun build(filter: TaskFilter, scopeViewId: Long? = null): String {
            val base = when (filter) {
                is TaskFilter.OfList -> "taskList?$ARG_LIST_ID=${filter.listId}"
                is TaskFilter.Smart -> "taskList?$ARG_SMART=${filter.list.name}"
                is TaskFilter.Tagged -> "taskList?$ARG_TAG=${android.net.Uri.encode(filter.tag)}"
                is TaskFilter.Saved -> "taskList?$ARG_FILTER_ID=${filter.id}"
                is TaskFilter.DueOn -> "taskList?$ARG_DAY=${filter.date}"
                is TaskFilter.Matching -> "taskList?$ARG_RULE=${android.net.Uri.encode(RuleCodec.encode(filter.rule, ROUTE_STORE))}" +
                    filter.title?.let { "&$ARG_TITLE=${android.net.Uri.encode(it)}" }.orEmpty()
                // Several lists at once only exists for the widget, which never routes here.
                is TaskFilter.OfLists -> error("OfLists has no task-list screen")
            }
            return if (scopeViewId == null) base else "$base&$ARG_VIEW=$scopeViewId"
        }

        /** [text], a rule as a route carries it, read back. */
        fun ruleOf(text: String): Rule = RuleCodec.decode(text, ROUTE_STORE)

        /** Reconstruct the filter from a destination's arguments; a rule that doesn't read shows All. */
        fun filterOf(
            smart: String?,
            listId: Long,
            tag: String? = null,
            filterId: Long = NO_ID,
            day: String? = null,
            rule: String? = null,
            title: String? = null,
        ): TaskFilter = when {
            smart != null -> TaskFilter.Smart(SmartList.valueOf(smart))
            rule != null -> runCatching { ruleOf(rule) }.getOrNull()?.let { TaskFilter.Matching(it, title) }
                ?: TaskFilter.Smart(SmartList.ALL)
            day != null -> TaskFilter.DueOn(java.time.LocalDate.parse(day))
            tag != null -> TaskFilter.Tagged(tag)
            filterId != NO_ID -> TaskFilter.Saved(filterId)
            else -> TaskFilter.OfList(listId)
        }
    }

    /** The views: reorder, add, open one to edit. */
    const val MANAGE_VIEWS = "views"

    /** One view's name, icon, scope and quick-add. */
    object EditView {
        const val ARG_VIEW_ID = "viewId"
        const val route = "views/{$ARG_VIEW_ID}"
        val arguments = listOf(navArgument(ARG_VIEW_ID) { type = NavType.LongType })

        fun build(viewId: Long): String = "views/$viewId"
    }

    /** Creates a saved filter, or edits the one `filterId` names. */
    object FilterEdit {
        const val ARG_FILTER_ID = "filterId"
        const val route = "filterEdit?$ARG_FILTER_ID={$ARG_FILTER_ID}"
        val arguments = listOf(navArgument(ARG_FILTER_ID) { type = NavType.LongType; defaultValue = NO_ID })

        fun build(filterId: Long? = null): String =
            if (filterId == null) "filterEdit" else "filterEdit?$ARG_FILTER_ID=$filterId"
    }

    /**
     * Edits a bare rule ([RuleEditScreen][de.jeanlucmakiola.agendula.ui.filters.RuleEditScreen]):
     * the source of a stored block, written in place ([forBlock]), or a rule handed
     * back to the opener under [RuleEditResult.KEY] in its saved state ([forResult]).
     */
    object RuleEdit {
        const val ARG_PURPOSE = "purpose"
        const val ARG_VIEW_ID = "viewId"
        const val ARG_BLOCK_ID = "blockId"
        const val ARG_RULE = "rule"
        const val route = "ruleEdit?$ARG_PURPOSE={$ARG_PURPOSE}&$ARG_VIEW_ID={$ARG_VIEW_ID}" +
            "&$ARG_BLOCK_ID={$ARG_BLOCK_ID}&$ARG_RULE={$ARG_RULE}"

        val arguments = listOf(
            navArgument(ARG_PURPOSE) { type = NavType.StringType; defaultValue = RulePurpose.SOURCE.name },
            navArgument(ARG_VIEW_ID) { type = NavType.LongType; defaultValue = NO_ID },
            navArgument(ARG_BLOCK_ID) { type = NavType.LongType; defaultValue = NO_ID },
            navArgument(ARG_RULE) { type = NavType.StringType; nullable = true; defaultValue = null },
        )

        /** Custom rules for block [blockId] of the stored view [viewId], saved into it. */
        fun forBlock(viewId: Long, blockId: Long): String =
            "ruleEdit?$ARG_PURPOSE=${RulePurpose.SOURCE.name}&$ARG_VIEW_ID=$viewId&$ARG_BLOCK_ID=$blockId"

        /** [initial], or none, edited for [purpose] and handed back as a [RuleEditResult]. */
        fun forResult(purpose: RulePurpose, initial: Rule?): String {
            val base = "ruleEdit?$ARG_PURPOSE=${purpose.name}"
            return if (initial == null) base else "$base&$ARG_RULE=${android.net.Uri.encode(RuleEditResult.Rules(initial).encode())}"
        }

        /** Where the editor opened with [viewId], [blockId] and [rule] saves to. */
        fun targetOf(viewId: Long, blockId: Long, rule: String?): RuleEditViewModel.Target =
            if (viewId != NO_ID && blockId != NO_ID) {
                RuleEditViewModel.Target.Block(viewId, blockId)
            } else {
                RuleEditViewModel.Target.Result((rule?.let(RuleEditResult::decode) as? RuleEditResult.Rules)?.rule)
            }

        fun purposeOf(name: String?): RulePurpose = RulePurpose.entries.firstOrNull { it.name == name } ?: RulePurpose.SOURCE
    }

    /** A single task's detail; `occ` (epoch millis) picks one occurrence of a series. */
    object TaskDetail {
        const val ARG_TASK_ID = "taskId"

        /** The occurrence of a recurring task, as epoch millis; [NO_ID] = the current one. */
        const val ARG_OCC = "occ"
        const val route = "taskDetail/{$ARG_TASK_ID}?$ARG_OCC={$ARG_OCC}"
        val arguments = listOf(
            navArgument(ARG_TASK_ID) { type = NavType.LongType },
            navArgument(ARG_OCC) { type = NavType.LongType; defaultValue = NO_ID },
        )

        fun build(taskId: Long, occurrenceStart: Long? = null): String =
            if (occurrenceStart == null) "taskDetail/$taskId" else "taskDetail/$taskId?$ARG_OCC=$occurrenceStart"
    }

    /**
     * The create / edit form. `taskId` set ([NO_ID] otherwise) ⇒ edit; for a new
     * task, `presetListId` / `parentId` optionally seed the form, and `filterId`
     * (or `smartList`) fills it so the task lands in that view; `view` adds the
     * presets of that view's scope, and `dueTime` puts a time on `due`.
     */
    object TaskEdit {
        const val ARG_TASK_ID = "taskId"
        const val ARG_PRESET_LIST_ID = "presetListId"
        const val ARG_PARENT_ID = "parentId"
        const val ARG_OCCURRENCE = "occ"
        const val ARG_TITLE = "title"
        const val ARG_TAG = "tag"
        const val ARG_FILTER_ID = "filterId"
        const val ARG_SMART_LIST = "smartList"
        const val ARG_DUE = "due"
        const val ARG_RULE = "rule"
        const val ARG_VIEW = "view"
        const val ARG_DUE_TIME = "dueTime"
        const val ARG_FROM_QUICK_ADD = "fromQuickAdd"
        const val ARG_END_TIME = "endTime"
        const val ARG_QUICK_DATE = "quickDate"

        /** Between the tags of [ARG_TAG]; a tag can't hold a line break. */
        const val TAG_SEPARATOR = "\n"

        /** The tags [ARG_TAG] holds. */
        fun tagsOf(arg: String?): List<String> = arg?.split(TAG_SEPARATOR)?.filter { it.isNotBlank() }.orEmpty()
        const val route =
            "taskEdit?$ARG_TASK_ID={$ARG_TASK_ID}" +
                "&$ARG_PRESET_LIST_ID={$ARG_PRESET_LIST_ID}" +
                "&$ARG_PARENT_ID={$ARG_PARENT_ID}" +
                "&$ARG_OCCURRENCE={$ARG_OCCURRENCE}" +
                "&$ARG_TITLE={$ARG_TITLE}" +
                "&$ARG_TAG={$ARG_TAG}" +
                "&$ARG_FILTER_ID={$ARG_FILTER_ID}" +
                "&$ARG_SMART_LIST={$ARG_SMART_LIST}" +
                "&$ARG_DUE={$ARG_DUE}" +
                "&$ARG_RULE={$ARG_RULE}" +
                "&$ARG_VIEW={$ARG_VIEW}" +
                "&$ARG_DUE_TIME={$ARG_DUE_TIME}" +
                "&$ARG_FROM_QUICK_ADD={$ARG_FROM_QUICK_ADD}" +
                "&$ARG_END_TIME={$ARG_END_TIME}" +
                "&$ARG_QUICK_DATE={$ARG_QUICK_DATE}"

        val arguments = listOf(
            navArgument(ARG_TASK_ID) { type = NavType.LongType; defaultValue = NO_ID },
            navArgument(ARG_PRESET_LIST_ID) { type = NavType.LongType; defaultValue = NO_ID },
            navArgument(ARG_PARENT_ID) { type = NavType.LongType; defaultValue = NO_ID },
            navArgument(ARG_OCCURRENCE) { type = NavType.LongType; defaultValue = NO_ID },
            navArgument(ARG_TITLE) { type = NavType.StringType; nullable = true; defaultValue = null },
            navArgument(ARG_TAG) { type = NavType.StringType; nullable = true; defaultValue = null },
            navArgument(ARG_FILTER_ID) { type = NavType.LongType; defaultValue = NO_ID },
            navArgument(ARG_SMART_LIST) { type = NavType.StringType; nullable = true; defaultValue = null },
            navArgument(ARG_DUE) { type = NavType.StringType; nullable = true; defaultValue = null },
            navArgument(ARG_RULE) { type = NavType.StringType; nullable = true; defaultValue = null },
            navArgument(ARG_VIEW) { type = NavType.LongType; defaultValue = NO_ID },
            navArgument(ARG_DUE_TIME) { type = NavType.StringType; nullable = true; defaultValue = null },
            navArgument(ARG_FROM_QUICK_ADD) { type = NavType.BoolType; defaultValue = false },
            navArgument(ARG_END_TIME) { type = NavType.StringType; nullable = true; defaultValue = null },
            navArgument(ARG_QUICK_DATE) { type = NavType.BoolType; defaultValue = false },
        )

        fun buildEdit(taskId: Long, occurrenceStart: Long? = null): String =
            if (occurrenceStart == null) "taskEdit?$ARG_TASK_ID=$taskId"
            else "taskEdit?$ARG_TASK_ID=$taskId&$ARG_OCCURRENCE=$occurrenceStart"

        fun buildNew(
            presetListId: Long? = null,
            parentId: Long? = null,
            title: String? = null,
            tag: String? = null,
            filterId: Long? = null,
            smartList: SmartList? = null,
            due: java.time.LocalDate? = null,
            rule: Rule? = null,
            scopeViewId: Long? = null,
            dueTime: java.time.LocalTime? = null,
            tags: List<String> = emptyList(),
            fromQuickAdd: Boolean = false,
            endTime: java.time.LocalTime? = null,
            quickDate: Boolean = false,
        ): String {
            val allTags = (listOfNotNull(tag) + tags).filter { it.isNotBlank() }.distinct()
            val params = buildList {
                if (presetListId != null) add("$ARG_PRESET_LIST_ID=$presetListId")
                if (parentId != null) add("$ARG_PARENT_ID=$parentId")
                if (!title.isNullOrBlank()) add("$ARG_TITLE=${android.net.Uri.encode(title)}")
                if (allTags.isNotEmpty()) add("$ARG_TAG=${android.net.Uri.encode(allTags.joinToString(TAG_SEPARATOR))}")
                if (filterId != null) add("$ARG_FILTER_ID=$filterId")
                if (smartList != null) add("$ARG_SMART_LIST=${smartList.name}")
                if (due != null) add("$ARG_DUE=$due")
                if (rule != null) add("$ARG_RULE=${android.net.Uri.encode(RuleCodec.encode(rule, ROUTE_STORE))}")
                if (scopeViewId != null) add("$ARG_VIEW=$scopeViewId")
                if (due != null && dueTime != null) add("$ARG_DUE_TIME=$dueTime")
                if (fromQuickAdd) add("$ARG_FROM_QUICK_ADD=true")
                if (due != null && dueTime != null && endTime != null) add("$ARG_END_TIME=$endTime")
                if (due != null && quickDate) add("$ARG_QUICK_DATE=true")
            }
            return if (params.isEmpty()) "taskEdit" else "taskEdit?${params.joinToString("&")}"
        }
    }
}
