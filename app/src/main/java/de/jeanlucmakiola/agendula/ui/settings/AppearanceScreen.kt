package de.jeanlucmakiola.agendula.ui.settings

import android.os.Build
import android.text.format.DateFormat
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Badge
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CalendarViewWeek
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.graphics.shapes.RoundedPolygon
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.jeanlucmakiola.agendula.R
import de.jeanlucmakiola.agendula.data.appname.LauncherName
import de.jeanlucmakiola.agendula.data.prefs.TimeFormatPref
import de.jeanlucmakiola.agendula.data.prefs.is24Hour
import de.jeanlucmakiola.agendula.ui.common.ActionShapes
import de.jeanlucmakiola.agendula.ui.common.formatMinuteOfDay
import de.jeanlucmakiola.agendula.domain.localeWeekStart
import de.jeanlucmakiola.floret.components.ActionStylePreview
import de.jeanlucmakiola.floret.components.CollapsingScaffold
import de.jeanlucmakiola.floret.components.ConnectedChoiceRow
import de.jeanlucmakiola.floret.components.FullScreenPicker
import de.jeanlucmakiola.floret.components.GroupedHint
import de.jeanlucmakiola.floret.components.GroupedRow
import de.jeanlucmakiola.floret.components.GroupedSectionHeader
import de.jeanlucmakiola.floret.components.GroupedSwitchRow
import de.jeanlucmakiola.floret.components.LauncherMark
import de.jeanlucmakiola.floret.components.LauncherNameChooser
import de.jeanlucmakiola.floret.components.OptionPicker
import de.jeanlucmakiola.floret.components.Position
import de.jeanlucmakiola.floret.components.PreviewOptionRow
import de.jeanlucmakiola.floret.locale.currentLocale
import de.jeanlucmakiola.floret.prefs.ActionStyle
import de.jeanlucmakiola.floret.prefs.LayoutDensity
import de.jeanlucmakiola.floret.prefs.ThemeMode
import java.time.DayOfWeek
import java.time.format.TextStyle

/** How the app looks: the theme, wallpaper colours, density, buttons, motion, and how times and weeks are written. */
@Composable
internal fun AppearanceScreen(
    state: SettingsUiState,
    viewModel: SettingsViewModel,
    onBack: () -> Unit,
    visible: Boolean,
) {
    val dynamicColorAvailable = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    var showTheme by remember { mutableStateOf(false) }
    var showAppName by remember { mutableStateOf(false) }
    val launcherName by viewModel.launcherName.collectAsStateWithLifecycle()
    var showTimeFormat by remember { mutableStateOf(false) }
    var showWeekStart by remember { mutableStateOf(false) }
    val systemIs24Hour = DateFormat.is24HourFormat(LocalContext.current)
    val locale = currentLocale()

    CollapsingScaffold(
        title = stringResource(R.string.settings_section_appearance),
        onBack = onBack,
        predictiveBack = true,
        visible = visible,
    ) {
        GroupedSectionHeader(stringResource(R.string.settings_group_colours))
        GroupedRow(
            title = stringResource(R.string.settings_theme),
            summary = stringResource(themeLabel(state.settings.themeMode)),
            position = Position.Top,
            leading = { Icon(Icons.Rounded.DarkMode, contentDescription = null) },
            onClick = { showTheme = true },
        )
        GroupedSwitchRow(
            title = stringResource(R.string.settings_dynamic_color),
            summary = if (dynamicColorAvailable) {
                stringResource(R.string.settings_dynamic_color_hint)
            } else {
                stringResource(R.string.settings_dynamic_color_unavailable)
            },
            checked = state.settings.dynamicColor && dynamicColorAvailable,
            onCheckedChange = viewModel::setDynamicColor,
            position = Position.Bottom,
            enabled = dynamicColorAvailable,
            leading = { Icon(Icons.Rounded.Palette, contentDescription = null) },
        )

        Spacer(Modifier.height(8.dp))
        GroupedSectionHeader(stringResource(R.string.settings_density))
        ConnectedChoiceRow(
            options = LayoutDensity.entries,
            selected = state.settings.density,
            label = { stringResource(densityLabel(it)) },
            onSelect = viewModel::setDensity,
        )
        GroupedHint(
            text = stringResource(R.string.settings_density_hint),
            style = MaterialTheme.typography.bodySmall,
        )

        Spacer(Modifier.height(8.dp))
        GroupedSectionHeader(stringResource(R.string.settings_buttons))
        PreviewOptionRow(
            options = ActionStyle.entries,
            selected = state.settings.actionStyle,
            label = { stringResource(actionStyleLabel(it)) },
            onSelect = viewModel::setActionStyle,
            preview = { ActionStylePreview(PreviewActions, shaped = it == ActionStyle.SHAPES) },
        )

        Spacer(Modifier.height(8.dp))
        GroupedSectionHeader(stringResource(R.string.settings_motion))
        GroupedSwitchRow(
            title = stringResource(R.string.settings_reduce_motion),
            summary = stringResource(R.string.settings_reduce_motion_hint),
            checked = state.settings.reduceMotion,
            onCheckedChange = viewModel::setReduceMotion,
            position = Position.Alone,
            leading = { Icon(Icons.Rounded.Bolt, contentDescription = null) },
        )

        Spacer(Modifier.height(8.dp))
        GroupedSectionHeader(stringResource(R.string.settings_group_date_time))
        GroupedRow(
            title = stringResource(R.string.settings_time_format),
            summary = timeFormatLabel(state.settings.timeFormat),
            position = Position.Top,
            leading = { Icon(Icons.Rounded.Schedule, contentDescription = null) },
            onClick = { showTimeFormat = true },
        )
        GroupedRow(
            title = stringResource(R.string.settings_week_start),
            summary = weekStartLabel(state.settings.weekStart),
            position = Position.Bottom,
            leading = { Icon(Icons.Rounded.CalendarViewWeek, contentDescription = null) },
            onClick = { showWeekStart = true },
        )

        Spacer(Modifier.height(8.dp))
        GroupedSectionHeader(stringResource(R.string.settings_group_launcher))
        GroupedRow(
            title = stringResource(R.string.settings_app_name),
            summary = launcherNameLabel(launcherName),
            position = Position.Alone,
            leading = { Icon(Icons.Rounded.Badge, contentDescription = null) },
            onClick = { showAppName = true },
        )
    }

    if (showAppName) {
        FullScreenPicker(
            title = stringResource(R.string.settings_app_name),
            onDismiss = { showAppName = false },
            predictiveBack = true,
        ) {
            LauncherNameChooser(
                summary = stringResource(R.string.settings_app_name_hint),
                options = LauncherName.entries,
                selected = launcherName,
                label = { launcherNameLabel(it) },
                onSelect = viewModel::setLauncherName,
                mark = {
                    LauncherMark(
                        background = colorResource(R.color.ic_launcher_background),
                        foreground = painterResource(R.drawable.ic_launcher_foreground),
                    )
                },
            )
        }
    }

    if (showTimeFormat) {
        OptionPicker(
            title = stringResource(R.string.settings_time_format),
            options = TimeFormatPref.entries,
            selected = state.settings.timeFormat,
            label = { timeFormatLabel(it) },
            summary = { pref ->
                if (pref == TimeFormatPref.AUTO) {
                    stringResource(
                        R.string.settings_time_format_auto_summary,
                        formatMinuteOfDay(SAMPLE_MINUTE_OF_DAY, pref.is24Hour(systemIs24Hour), locale),
                    )
                } else {
                    null
                }
            },
            onSelect = viewModel::setTimeFormat,
            onDismiss = { showTimeFormat = false },
        )
    }

    if (showWeekStart) {
        OptionPicker(
            title = stringResource(R.string.settings_week_start),
            options = listOf<DayOfWeek?>(null) + DayOfWeek.entries,
            selected = state.settings.weekStart,
            label = { weekStartLabel(it) },
            summary = { day ->
                if (day == null) {
                    stringResource(
                        R.string.settings_week_start_auto_summary,
                        localeWeekStart(locale).getDisplayName(TextStyle.FULL, locale),
                    )
                } else {
                    null
                }
            },
            onSelect = viewModel::setWeekStart,
            onDismiss = { showWeekStart = false },
        )
    }

    if (showTheme) {
        OptionPicker(
            title = stringResource(R.string.settings_theme),
            options = ThemeMode.entries,
            selected = state.settings.themeMode,
            label = { stringResource(themeLabel(it)) },
            summary = { if (it == ThemeMode.BLACK) stringResource(R.string.settings_theme_black_summary) else null },
            onSelect = viewModel::setThemeMode,
            onDismiss = { showTheme = false },
        )
    }
}

@Composable
private fun timeFormatLabel(pref: TimeFormatPref): String = stringResource(
    when (pref) {
        TimeFormatPref.AUTO -> R.string.settings_time_format_auto
        TimeFormatPref.TWELVE_HOUR -> R.string.settings_time_format_12h
        TimeFormatPref.TWENTY_FOUR_HOUR -> R.string.settings_time_format_24h
    },
)

/** "Automatic", or the localised weekday name. */
@Composable
private fun weekStartLabel(day: DayOfWeek?): String =
    day?.getDisplayName(TextStyle.FULL, currentLocale()) ?: stringResource(R.string.settings_week_start_auto)

/** 14:00, the sample time "Automatic" is shown with. */
private const val SAMPLE_MINUTE_OF_DAY = 14 * 60

@Composable
private fun launcherNameLabel(name: LauncherName): String = stringResource(
    when (name) {
        LauncherName.AGENDULA -> R.string.app_name
        LauncherName.TASKS -> R.string.app_name_tasks_alias
    },
)

private fun densityLabel(density: LayoutDensity): Int = when (density) {
    LayoutDensity.COMFORTABLE -> R.string.settings_density_comfortable
    LayoutDensity.COMPACT -> R.string.settings_density_compact
}

private fun actionStyleLabel(style: ActionStyle): Int = when (style) {
    ActionStyle.ICONS -> R.string.settings_buttons_icons
    ActionStyle.SHAPES -> R.string.settings_buttons_shapes
}

/** The home top bar's own actions, as the Buttons choice previews them. */
private val PreviewActions: List<Pair<ImageVector, RoundedPolygon>> = listOf(
    Icons.Rounded.Search to ActionShapes.Search,
    Icons.Rounded.Settings to ActionShapes.Settings,
    Icons.Rounded.Add to ActionShapes.AddList,
)

private fun themeLabel(mode: ThemeMode): Int = when (mode) {
    ThemeMode.SYSTEM -> R.string.settings_theme_system
    ThemeMode.LIGHT -> R.string.settings_theme_light
    ThemeMode.DARK -> R.string.settings_theme_dark
    ThemeMode.BLACK -> R.string.settings_theme_black
}
