# Changelog

All notable changes to floret-kit are documented here. The format follows
[Keep a Changelog](https://keepachangelog.com/).

floret-kit is consumed **from source** — each app embeds it as a git submodule
and builds it through a Gradle composite build, pinning a specific commit. There
are no binary releases; "version" tracks the shared `version` in the root build
(currently `0.7.0`). Entries are grouped by module.

## [Unreleased]

### Changed

- **Licence** — floret-kit is now under the GNU GPL, version 3 or later, with
  additional terms under section 7 (author attribution, modified versions
  marked and renamed, no trademark rights to the names and logos) and an
  additional permission for Google's Play libraries; see `NOTICE` (#45).
  Code up to and including commit `da968ebf` (0.7.0 and the changes after it)
  was released under the MIT License.
- **`core-time`**, **`core-reminders`** — moved to
  [floret-core](https://codeberg.org/jlmakiola/floret-core), now a nested
  submodule the kit includes itself. Both modules stay as forwarders, so
  `de.jeanlucmakiola.floret:core-time` / `:core-reminders` and their packages
  are unchanged. floret-core's copy adds: formatting follows a locale switched
  at runtime (FORMAT category); `applyReminderOverride` on a minutes-only map
  refuses leads from the start instead of storing "no reminder"; the override
  codec trims ids and the none token. Apps check out with `--recursive`; an
  app that includes floret-core itself sets `floret.core.included` (README).
- **`core-android`** — `LauncherAliasSwitcher` does what Calendula and
  Agendula did themselves (#54). It takes a `LauncherAliasSet`, which can be
  computed (generated aliases such as a date icon's, read back by
  `entryOf`) and says which entry wins after an interrupted switch
  (`precedence`). A switch can wait until the user leaves the app
  (`setWhenAway`, applied by `onUserLeft`, kept across process death), or be
  held for a flow's closing step and made by reopening the app through the
  new alias in a task of its own (`hold`, `switchAndReopen`, `reopenWithHeld`,
  `finishHeldSwitch`), as disabling the alias a task was started from closes
  that task. `Activity.userLeftApp()` and `Activity.finishOtherTasks()` go
  with it. Replaces the enum-keyed switcher and `activeLauncherAlias`.

### Added

- **`no-network`** — `assertNoNetworkCode`/`findNetworkCode` take an `apis`
  pattern; `FLORET_NETWORK_APIS` adds the packages of the kit's network
  modules to `NETWORK_APIS`, so only an app's allowed paths can reach the
  kit's network code (#56, from calendula#616's allowlist).
- **`handover`** — new module: settings handover between two editions of one
  app with their own application ids, moved from Calendula (#55,
  calendula#605). `HandoverFormat` (versioned `{format, version, settings,
  widgets}` envelope, reads what Calendula 2.28 writes), `WidgetPreset`
  and `encodeWidgetPresets`/`decodeWidgetPresets`, the `HandoverProvider`
  base class (one read-only stream at `<applicationId>.handover/settings`,
  answered only to the sibling), and `HandoverClient` (`siblingLabel`, `takeOver`, the `importFile`/`importDocument`
  fallback) with `HandoverResult`.
- **`core-backup`** — `encodeValueMap`/`decodeValueMap`: an untyped value map
  (e.g. Glance widget state) as JSON that keeps each value's type (#55).
- **`components`** — `HandoverStep` and `HandoverStepState`: the onboarding
  step offering to take over the other edition's settings, a settings file as
  the fallback, or a fresh start, with a summary of what couldn't come along
  (#55). Now depends on `activity-compose` for the file picker.
- **`no-network`** — new JVM module for tests (#56), from Calendula's
  `NoNetworkCodeTest`: `assertNoNetworkCode(sourceSets, allowed)` fails on any
  Kotlin/Java file that uses a network API outside the allowed paths, on a
  source set that isn't there, and on an allowed path with no network code
  under it (and on a blank one). `findNetworkCode` returns the offenders instead, `NETWORK_APIS`
  is the pattern, `floretKitSources(kitDir, modules)` finds the `src/main` of
  kit and floret-core modules so an edition's kit code can be checked too, and
  `FLORET_NETWORK_MODULES` (`accounts`, `sync`, `dav`, `caldav`, `carddav`)
  is kept true by the module's own tests.
- **floret-core `ical`** — tasks as iCalendar, from Agendula: a lossless
  component tree (`IcsComponent`, `IcsComponentParser`, `IcsComponentWriter`)
  that writes back what it does not model byte for byte, value codecs that
  tell what they cannot write back (`IcsValues`), `VTODO` resources and the
  checks a server would otherwise answer with a 415 (`VTodoResource`), firable
  `VALARM`s (`VAlarms`) and `VTIMEZONE`s from `java.time` (`VTimeZones`).
  `escapeText` now writes a lone CR as a line break, `unescapeText` can keep
  unknown escapes, and generated `VTIMEZONE` digits no longer follow the
  default locale.
- **`accounts`** — new module: the CalDAV account UI moved here from Agendula's
  `full` flavour so Calendula's sync flavour shares it (#43, calendula#568).
  The add-account wizard (`AddAccountScreen`, `AddAccountViewModel`,
  `AddAccountStep`/`AddAccountMessage`), the accounts list and account detail
  screens (`AccountsScreen`, `AccountDetailScreen`, `AccountsViewModel`),
  `ProviderLogo`, `SyncFailure`, and the onboarding steps `SyncOfferStep` and
  `AccountOnboardingStep`, in package `de.jeanlucmakiola.floret.accounts`.
  Discovery, login flow and trust come from floret-core's `caldav` through
  `CalDavGateway`, whose `OkHttpCalDavGateway` takes the app's user agent and
  the components it syncs. Storage stays with the app behind `AccountCreator`,
  `LoginFlowRecord` and `AccountsBackend`; the view models are `open` with
  plain constructors, so an app scopes them through its own DI. Every public
  screen takes `appName` for the strings that name the app; the rest are
  English defaults worded for calendars, which an app overrides by resource
  merge (Agendula keeps its task-list wording and translations that way).
  Migrating Agendula: change the imports, make `AccountRepository` implement
  the kit's `AccountCreator` (its `Outcome` moves there, `ExternalStorage`
  becomes `Unavailable`), implement `AccountsBackend` over its stores, subclass
  both view models with `@HiltViewModel`, and pass `appName`. Four strings
  were renamed and need Agendula's translations as overrides: `back`,
  `save`, `task_untitled`, `settings_section_accounts` are now
  `accounts_back`, `accounts_save`, `accounts_notice_untitled`,
  `accounts_title`; the external-storage message goes in
  `add_account_error_unavailable`.

- **`sync`** — new module: the rest of Agendula's sync plumbing, so
  Calendula's sync flavour only maps its items (#47, calendula#568). Credentials
  and trust (`CredentialStore`, `ServerTrustStore`/`ServerTrustKeys`,
  `PendingLoginFlowStore`), account state (`AccountStateStore`,
  `SyncCadenceStore`, `QuarantineStore`, `CollectionSupportStore`), notices
  (`SyncNoticeStore`, `SyncNoticeNotifier`, `SyncReport`), scheduling
  (`SyncTrigger`, `SyncWorker`, `PullSync`, `SyncOnEdit`, `SyncAvailability`),
  WebDAV-Push (`push.*`), the collection sync (`CollectionSyncer`, `SyncEngine`)
  and the Android glue as open base classes (`SyncAuthenticator`,
  `AuthenticatorService`, `SyncAdapterService`, `SyncStubProvider`,
  `SyncPushService`). The app implements `SyncStore` — list its collections,
  read local resources and serialise them, apply downloaded ones, mark them
  synced — and an `AccountStore`; `FloretSync` builds the rest, including the
  default `AccountCreator` (`SyncAccounts`), `AccountsBackend`
  (`SyncAccountsBackend`) and `LoginFlowRecord`. Workers and services reach it
  through the `Application` implementing `FloretSyncHost`.
  Push is opt-in (`SyncConfig.push`): the app then adds the UnifiedPush
  connector itself and declares a `SyncPushService` subclass.
  `accounts`: `SyncFailureTest` moved in with it.

- **`quickadd`** — new module: the one-line quick-add syntax moved here from
  Agendula 1.5 so Calendula reads the same input the same way (calendula#256).
  `QuickAddSyntax` (`@date[@time]` and `+list` tokens), `QuickAddKeywords`,
  `ShortDateFormat`, `QuickAddContext`, `QuickDue`, `QuickToken` and
  `QuickAddParse` keep their names and behaviour, in package
  `de.jeanlucmakiola.floret.quickadd`. The keyword strings
  (`quick_add_keyword_*`) ship as English resources an app overrides with its
  own translations; `Resources.quickAddKeywords()` reads them. Migrating
  Agendula: change the imports, make `TaskList` implement `QuickAddList`
  (`override val name`), and write `QuickAddContext<TaskList>` /
  `QuickAddParse<TaskList>` where a type is spelled out — the list type is now
  a type parameter instead of Agendula's `TaskList`.
  Also new: a time may be a range (`@14-15`, `@fri@9:30-11`, `@9am-2pm`),
  read into `QuickDue.endTime` (null otherwise, so existing callers are
  unchanged); a range that is also a date in a locale writing dates with `-`
  stays the date. `QuickAddSyntax.parseTimeRange` reads one.
- **`components`** — `ReorderableGrid`: a two-column grid of half- and
  full-width items (`GridSpan`) that re-packs into rows as one is dragged by
  its handle or after a long press. It scrolls a surrounding `verticalScroll`
  column near its edges, offers moving earlier/later as accessibility actions,
  keeps items that can't move in place, and only jumps under reduced motion.
  `gridRows(spans)` is its packing, for a lazy layout of the same items
  (agendula#59).
- **`identity`** — `FloretDensity.tileHeight` (116dp, 88dp compact) and
  `FloretDensity.tileGap` (8dp, 6dp compact) for dashboard tiles, and
  `MotionScheme.reduced()`, the scheme reduced motion uses (agendula#59).
- **`components`** — `FloretMenu` / `FloretMenuItem`: the family's popover
  menu for every ⋮ overflow and small dropdown — M3 Expressive grouped menu,
  each group its own rounded card, items optionally with an icon or checked as
  the current one; a tap closes it and runs the item. Under reduced motion it
  fades without growing out of its anchor whatever theme it sits in. Each
  group frames its entries by 4dp on all four sides, and an entry's corners
  on the frame are the group's minus that inset, selected or not, so the
  curves run parallel. The `DialogControls` dropdown uses it (agendula#59,
  agendula#157).
- **`components`** — `SnackChip(onClick)` makes the whole chip tappable, and
  `Shape.inset(start, end)` draws a shape in from its sides;
  `ReorderableGrid`'s `dragShape` is given the item and its column, so the
  held item's shadow follows the card inside its slot (agendula#59).
- **`core-prefs`** — three more shared appearance prefs: `density`
  (`LayoutDensity.COMFORTABLE` / `COMPACT`), `actionStyle` (`ActionStyle.ICONS`,
  the default, / `SHAPES`) and `reduceMotion`, all part of `Appearance` and
  `PrefStore.appearance()` (agendula#118, agendula#157).
- **`identity`** — `FloretExpressiveTheme` takes `compactLayout`,
  `shapedActions` and `reduceMotion` and provides them as `LocalCompactLayout`,
  `LocalShapedActions` and `LocalReduceMotion`. `byDensity(comfortable,
  compact)` picks a value for the current density, and `FloretDensity` holds the
  shared row metrics (`rowHeight`, `cardRowHeight`, `cardRowInset`,
  `nestedRowHeight`, `nestedRowInset`). The app's Reduce motion switch is the
  master over motion: `rememberReduceMotion()` is true with it on or with the
  system's Remove animations on (followed live inside the theme), so every
  transition helper falls back as for Remove animations, and the theme's motion
  scheme snaps its spatial specs while keeping fades. `rememberLoopingMotion()`
  says whether a looping animation may run and `reducibleSpec(spec)` snaps an
  app's own `animate*AsState` under reduced motion (agendula#157).
- **`components`** — `ActionButton`: a header or top-bar action drawn as a plain
  `IconButton`, or as a `ShapedActionButton` (moved here from Agendula) when
  `LocalShapedActions` is on. `size` and `iconSize` hold in both styles, and it
  takes `enabled`, `dimmed` (clickable but faded) and `badge`. Under reduced
  motion the shaped press neither spins nor pops. `ActionStylePreview` draws a
  still row of actions in either style for a settings choice (agendula#118).
- **`components`** — `BusyIndicator`: the small indeterminate spinner, or a
  still ring under reduced motion (agendula#157).
- **`components`** — `ConnectedChoiceRow`, a two-or-three-option setting as an
  inline connected button group read out as radio buttons, and
  `PreviewOptionCard` / `PreviewOptionRow`, the general form of
  `LauncherNameCard` / `LauncherNameChooser` for any choice shown as a preview.
  A card's label now wraps to two lines and the cards in a row share one
  height (agendula#118).
- **`components`** — `ColorPicker` (hue, saturation and brightness sliders on
  gradient tracks over a hex field) and `HexColorField`, with the pure
  `parseHexColor` / `formatHexColor` / `sanitizeHexInput` and `Hsv` behind them
  (calendula#199).
- **`components`** — `PresetColors`: the family's twelve preset colours
  (reshaped so every swatch is distinct, calendula#198) with `presetOf` and
  `sameColor`; the shared source for Calendula and Agendula.
- **`core-android`** — `LauncherAliasSwitcher`: switches the launcher entry
  between `<activity-alias>` components (one enabled at a time, target enabled
  first), with the pure `activeLauncherAlias` / `launcherAliasWritePlan` behind
  it (calendula#451).
- **`core-locale`** — `String.capitalizeStart(locale)`: upper-cases the first
  letter of a formatted date for titles in languages with lower-case month and
  day names (calendula#543).
- **`ring`** (new module) — the ring mechanics lifted out of Clockula's alarm
  and timer services so Calendula's full-screen reminders (calendula#171) ring
  through the same code: `TonePlayer` (looping `USAGE_ALARM` playback over a
  list of fallback sources, prepared off the main thread, audio focus, mid-ring
  failover, `onSilenced`), `VolumeRamp` (`levelAt` + `launch`), `RingVibrator`
  with `VibrationPattern.Alarm`, `RingWakeLock` (+ `handOff`),
  `Service.startRingForeground`, `Context.isInCall`, `Context.canUseFullScreenIntent` /
  `fullScreenIntentSettingsIntent` / `openFullScreenIntentSettings`,
  `Activity.showOverLockScreen` and the pulsing `RingBadge`.
- **`core-android`** — `notificationSoundPickerIntent(current, title)`, `pickedSound(resultCode, data)`
  and `Context.ringtoneTitle(uri)`: the system notification-sound picker (with
  Silent and Default) and its result, without an androidx.activity dependency.
- **`core-android`** — `Context.notificationSettingsIntent(channelId)` and
  `Context.openNotificationSettings(channelId)`: deep-link to the system
  settings for one notification channel, or the app's channel list, with an
  app-info fallback for skins that refuse the narrower screen.
- **`components`** — `ResultBadge`: the large round badge atop a finished
  flow's result screen, springing in on first show.
- **`components`** — `MultiOptionPicker` / `MultiOptionRows`: the multi-select
  sibling of `OptionPicker`, with a trailing checkbox per row; a tap toggles
  without closing the picker.
- **`core-backup`** — new module for settings/data export files (calendula#481).
  `BackupFormat` encodes and decodes a versioned JSON envelope (`format`,
  `version`, `exportedAt`, `appVersion`, plus the app's own top-level
  sections): a foreign format is `NOT_A_BACKUP`, a newer version
  `NEWER_VERSION`, an oversized file `TOO_LARGE`. `readBackup { }` with the
  strict `opt*` readers turns a malformed field into `INVALID_DATA`.
  `PrefsSection` exports a chosen set of `Pref`s in their stored form and
  restores them in one `MutablePreferences` edit, removing the keys a file
  doesn't carry. `prepare` and `checkEnvelope` apply the same rules to a
  document an app stream-decodes into its own classes, and `invalidBackup`
  takes the `BackupProblem` to report (clockula#38).
- **`core-prefs`** — `Pref.kind` (`PrefKind`) says how a pref is stored, and
  `Preferences.rawValue` / `MutablePreferences.setRawValue` read and write
  that stored form without the pref's codec.
- **`core-android`** — `ContentResolver.readDocumentBytes(uri, maxBytes)` and
  `writeDocumentBytes(uri, bytes, truncate)` for a single SAF document picked with
  open/create document; the read stops with `DocumentTooLargeException`.
- **`core-android`** — `mapsSearchIntents(query)` (a `geo:` search, then a web
  maps search) and `Context.resolvableMapsSearchIntent(query)`, the first of
  them an installed app can open; the module manifest declares the `<queries>`
  it needs.
- **`glance`** — `WidgetSurface(opacity = …)` fades a Solid or Tinted fill
  towards the wallpaper; full opacity keeps the Material You resource colours.
  Below `SeeThroughOpacity` (50%) it sets `LocalWidgetSeeThrough`, and
  `wallpaperBacking` and the header's title pill back their content as on a
  Transparent root. `ColorProvider.withAlpha` fades any theme colour the same way.
- **`glance`** — `WidgetGroupedRow(gapBelow = false)` for rows that join
  into one solid card.
- **`components`** — `GroupedSliderRow`: a grouped row with a title, value
  label and an M3 `Slider` beneath them.
- **`components`** — `InfoPopover`: a small inline info icon that opens a
  rich-tooltip popover; fits `GroupedSliderRow(titleAccessory = …)`.
- **`core-time`** — `LocalDate.rowWeekNumber(fields)`: the week number for a
  7-day grid row starting on any weekday, ISO or a locale's `WeekFields`, taken
  from the row's mid-week day (Thursday for ISO).
  `isoWeekNumber()` on a Sunday-first row's first day was one week behind
  around New Year.
- **`components`** — `LauncherNameChooser`, `LauncherNameCard` and
  `LauncherMark`: the "App name" picker's side-by-side launcher previews,
  lifted out of Calendula so Agendula shows the same thing.
- **`components`** — `SegmentedChoiceCard`: an `IconInfoCard` with a title
  over a single-choice segmented button row, for short either/or form fields.
  Past two options it drops the selected segment's check icon (`showCheckIcon`).
- **`core-reminders`** — reminders can count back from a target's start as
  well as its due/end date. `ReminderLead(minutes, fromStart)`, an optional
  `fromStart` list on `ReminderOverride.Minutes` (with `leads` and
  `Minutes.of(leads)`), lead-aware `ReminderOverrideCodec.parseLeads` /
  `serializeLeads` (start leads stored as `s30`, plain values still read as
  before due) and lead versions of the override-map helpers. Additive:
  minute-only callers are unchanged.
- **`core-locale`** — `AppLanguage.localized` and `applyDefault` draw outside
  an activity (widgets, notifications) in the app language. Below API 33 the
  choice is mirrored into the app's own preferences, since AppCompat only loads
  its stored value inside an AppCompat activity; `syncMirror` copies a choice
  made before the mirror existed.
- **`components`** — `LanguagePickerRow` takes an `onChange`, for what draws
  outside the recreated activity.
- **`glance`** — `wallpaperBacking` takes a horizontal padding for each case.
- **`components`** — `revealOnFocus(focusRect)`: an optional part of the
  element (e.g. a caret line) that stays visible when the whole element is
  taller than the viewport, revealed again whenever it moves.

### Fixed

- **`identity`** — keyboard insets no longer stick after the keyboard is
  hidden with a back gesture. Compose only applies the final insets of an
  insets animation that has a duration, and Android 15+ hides the keyboard on a
  predictive back gesture with one that has none, so `WindowInsets.ime`,
  `imePadding` and `isImeVisible` kept a keyboard-sized value until the
  keyboard opened again. `FloretExpressiveTheme` (for its window) and
  `FullScreenPicker` (for its dialog window) now ask for the insets again when
  such an animation ends, with no call needed from apps; pass
  `resyncImeInsets = false` to the theme in a window that still fits system
  windows. `ImeInsetsResync()` does the same for an edge-to-edge window outside
  both (agendula#177).
- **`glance`** — `FloretGlanceTheme` pinned to `LIGHT` / `DARK` with Material
  You now resolves Glance's own dynamic roles in that theme instead of
  Compose's `dynamicLight/DarkColorScheme`, whose API 34 tokens differ. A
  widget pinned to Dark now matches one following a dark system (calendula#475).

- **`components`** — a `selected` `GroupedRow` now tells a screen reader it is
  the selected one; the secondary-container highlight was the only sign.
- **`glance`** — `WidgetSurface` and `wallpaperBacking` always set a fill, a
  transparent one where they used to set none. A host reapplying a rendering
  onto the old views kept the previous fill, so switching a widget to or from
  Transparent didn't show until it was re-inflated.
- **`glance`** — on a Tinted widget, tonal pills (`primaryContainer`) took the
  same tone as the `secondaryContainer` fill and disappeared. The tinted scheme
  maps `primaryContainer` to `inversePrimary`.
- **`components`** — a multi-line `InlineTextField` keeps its caret line in
  view once the keyboard has opened and whenever the caret moves. Revealing
  only the whole field left one taller than the viewport in place or aligned
  its nearer edge, so the line being edited could stay under the keyboard until
  typing. `revealOnFocus` no longer requests an element taller than its
  viewport whole, so a card wrapping a long field leaves the reveal to the
  field (agendula#158).
- **`glance`** — ships consumer keep rules for R8. `GlanceAppWidget` subclasses
  are no longer merged into one class, which made widgets redraw each other's
  slots, and `ActionCallback`s keep the no-arg constructor Glance creates them
  through, without which every callback tap failed in release builds. Apps can
  drop their own copies of these rules.
- **`core-time`** — `formatDateTimeCompact` crashed in locales whose medium
  date has a quoted literal after the year, such as ru-RU's `d MMM y 'г'.`:
  stripping the year left an unterminated quote. The year is now removed
  token by token, keeping quoted literals whole, and a dot that closes the
  day-month part stays (de-DE `05.03.`, cs-CZ `5. 3.`).
- **`core-locale`** — picking a language did nothing on Android 13+. AppCompat's
  `setApplicationLocales` only reaches the platform through a live
  `AppCompatActivity`, and every app uses `ComponentActivity`. `AppLanguage`
  now calls `LocaleManager` directly there: `apply(context, tag)` and
  `currentTag(context[, supported])`. The context-free versions are deprecated.
  `LanguagePickerRow` uses the new ones; apps that call `AppLanguage` themselves
  (Agendula's settings row) need to pass a context.

### Changed

- **`components`** — `GroupedRow`'s default `minHeight` is
  `FloretDensity.rowHeight` (72dp, 56dp in the compact density) and
  `ReorderableColumn`'s default `rowHeight` is `FloretDensity.cardRowHeight`
  (64dp, 56dp compact). Grouped rows' press corners, `ExpandIcon` and the
  reorder settle snap under reduced motion, and `SnackChip` only fades out. A compact `GroupedRow` is laid out
  by hand with `ListItem`'s paddings and type, since `ListItem` keeps a
  two-line row at 72dp; rows that pass their own height keep it as a minimum.
- **Build** — dependencies to the newest stable releases: AGP 9.4.1, Kotlin
  2.4.20, Gradle 9.8.0, Compose BOM 2026.09.00, core-ktx 1.19.1, appcompat
  1.8.0, JUnit 6.1.3; material3 to `1.5.0-alpha29` (still no stable 1.5 with the
  Expressive APIs). AGP must match across a composite build, so a consuming app
  re-pinning to this needs AGP 9.4.1 itself.
- **`glance`** — a filled `WidgetHeaderAction` / `WidgetHeaderTextAction` is
  44 dp wide instead of 36 dp, so a header's primary action (an "add") is an
  easier target than its tonal neighbours.

### Added

- **`glance`** — widget-refresh plumbing lifted from Calendula and Agendula.
  `GlanceAppWidget.updatePlaced(context, receiverClass)` redraws every placed
  instance using ids from `AppWidgetManager`, because `updateAll`'s own lookup
  comes back empty in a process that hasn't hosted a widget session yet. With
  `bumpRefreshStamp = true` it also moves each instance's `currentRefreshStamp()`,
  which a widget can key its data load on, since an update to a running
  session only recomposes and never re-runs `provideGlance`.
  `updateWithRefresh(context, glanceId)` does the same for one instance, and
  `reloadOnUpdate` replaces a receiver's `super.onUpdate` so the periodic
  update reloads too. `WidgetData` is
  the composition side: `provideGlance` creates it with what it loaded and the
  `refreshStamp` it loaded under, and `current(keys…) { load() }` reloads when
  the keys move. One instance is shared by every size of a `SizeMode.Exact`
  widget, and a failed load keeps the last data on screen.
  `WidgetRefresher` turns a burst of "data changed" requests into one debounced
  redraw, for an app's own writes. `FloretWidgetUpdateReceiver` takes
  `extraRearmInterval`, so an extra action such as `PROVIDER_CHANGED` can also
  re-arm the rollover alarm, at most once per interval, as a backstop for an
  alarm the system dropped. `skipRedraw(action)` lets an app drop a redraw it has
  already done, such as the `PROVIDER_CHANGED` that echoes its own write.
- **`components`** — `StepNumber` is public, with a `done` flag that swaps the
  numeral for a check, for numbered steps an app builds from its own
  `GroupedRow`s (e.g. rows that open a setting).
- **`core-prefs`** — `Preferences[pref]` and `MutablePreferences[pref] = value`,
  so an app can read several prefs out of one `PrefStore.data` snapshot and
  write several in one `PrefStore.edit` without dropping to raw keys. Plus
  `nullableBooleanPref`, for a tri-state flag where unset differs from `false`.
- **`components`** — picker-row helpers lifted from Calendula's pickers and
  settings, all additive. `GroupedRow` takes `checked` (default `false`): it
  implies `selected` and fills an empty trailing slot with `SelectedCheck`,
  replacing the hand-written `if (selected) { { SelectedCheck() } } else null`.
  `OptionPicker` takes `dismissOnSelect` (default `true`, today's behaviour) for
  preview pickers that stay open, and its rows are public as `OptionRows` for a
  picker that composes its own `FullScreenPicker`. `CustomExpandRow` is the
  "Custom…" row of a presets-plus-custom picker, revealing its editor
  (typically `CustomAmountEditor`) as one connected container.
  `GroupedSwitchRow` is the settings toggle row where the whole row flips the
  switch. `GroupedHint` is the muted text beside the cards (settings hints,
  picker descriptions), and `ExpandIcon` the turning chevron, now also used by
  `InstructionSteps`.
- **`components`** — `IconInfoCard`, the tonal icon-plus-content card behind
  Calendula's event detail and edit screens (optionally clickable, a top-aligned
  icon for multi-line fields, a `header` line the icon centres on).
- **`components`** — `OnboardingScaffold` takes `headline` and `supporting`,
  the centred title and muted explanation most steps open `body` with; `body`
  now defaults to empty. `OnboardingPrimaryButton` is the full-width 56dp
  call-to-action, with an optional trailing icon. Existing calls are unchanged.
- **`components`** — `LanguagePickerRow` takes `header` and `predictiveBack`,
  forwarded to its `OptionPicker`, so an app with a "help translate" row above
  the languages can drop its own copy of the row. Both default to today's
  behaviour.
- **`core-locale`** — `relativeTimeAgo(epochMillis, nowMillis, minResolution)`,
  the platform-localised "5 minutes ago" Calendula's backup and special-dates
  status lines build through `DateUtils.getRelativeTimeSpanString`.
- **`core-reminders`** — `ReminderOverride.minutesOrEmpty()`, the lead times of
  a `Minutes` override and empty for `Inherit`/`None`.
- **`core-android`** (new module) — the small Android plumbing Calendula's data
  layer writes over and over, in an Android library with no Compose and no DI:
  `Context.broadcastTicks(vararg actions)` (a Flow that ticks once on
  collection and again on each broadcast, behind its `TodaySource` and
  `ZoneSource`), `BroadcastReceiver.goAsync(context) { }` (the
  `goAsync()` + one-off scope + `finish()` dance), `Context.hasPermission`,
  `AlarmManager.canScheduleExactCompat()` and `AlarmManager.setWakeup(…)`
  (exact and allow-while-idle when the capability is held, the inexact
  allow-while-idle alarm otherwise), and
  `Flow.stateWhileSubscribed(scope, initialValue, stopTimeoutMillis = 5_000)`.

- **`identity`** — a pure-black (AMOLED) dark theme. `ColorScheme.toPureBlack()`
  sets `background`, `surface`, `surfaceDim` and `surfaceContainerLowest` to
  #000 and pulls the other containers down towards black, keeping their hue
  tint, so grid tiles drawn as containers over `surface` still show their
  gaps. `FloretExpressiveTheme` gains `pureBlack` (default `false`), which
  applies it to the dark scheme, dynamic or app-supplied.
- **`core-prefs`** — `ThemeMode.BLACK`, dark with pure-black surfaces.
  `isDark` treats it as dark, and the new `ThemeMode.isPureBlack` is what an
  app passes to the theme's `pureBlack`. It's stored as `"BLACK"` under the
  same `theme_mode` key; a build without it reads that as `SYSTEM`.

- **`glance`** (new module) — the family's shared home-screen-widget plumbing
  and M3 Expressive widget vocabulary, built on Jetpack Glance:
  `FloretGlanceTheme` (dynamic colour on API 31+, app-supplied fallback
  schemes otherwise, a per-widget `WidgetThemeMode` override), `WidgetSurface`
  (solid/tinted/transparent root backgrounds with the system corner radius),
  `WidgetHeader` + `WidgetActionButton` (a 48dp tonal/filled pill, extendable
  with a label), `WidgetGroupedRow` (the Glance counterpart of `components`'
  `GroupedSurface`, built from four position-shaped drawables since Glance's
  `cornerRadius` has no per-corner overload), `WidgetMessage`, and the
  `WidgetRollover` + `FloretWidgetUpdateReceiver` midnight-rollover plumbing.
  Converged from Agendula's widget package, written for the M3 Expressive
  widget pass (calendula#71); Calendula adopts it when its own widget overhaul
  lands.

## [0.7.0] - 2026-09-12

### Added

- **`components`** — `CollapsingScaffold` takes `floatingActionButton` and
  `floatingActionButtonPosition`, forwarded to the underlying `Scaffold`. Both
  default to the bare scaffold, so every existing call site in every app is
  unchanged, and they sit after `snackbarHost` so no positional call shifts.
  The driver is Clockula's alarms tab: three of its four tabs need an "add"
  affordance on a scaffold the kit owns, and the alternative — a `Box` wrapping
  the scaffold with a bottom-end FAB — re-derives the window-inset and
  position maths `Scaffold` already does, once per tab and again in every
  sibling app.

## [0.6.0] - 2026-09-11

### Changed

- **`components`** — `CollapsingScaffold`'s `onBack` is now nullable and
  defaults to null. A null `onBack` draws no navigation icon and wires no
  predictive-back handler; every existing call site, which passes a lambda,
  is unchanged. The driver is Clockula's four tabs: a top-level destination
  wants exactly this scaffold — the large title that shrinks into the bar over
  a scrolling column — and nothing behind it to go back to, and a back arrow
  that pops nothing is worse than no arrow at all. Cheaper and truer than each
  app hand-rolling a second, arrow-less scaffold beside this one.

## [0.5.0] - 2026-09-11

### Added

- **`core-prefs`** — the family's typed DataStore layer, extracted now that
  Clockula is the third app that would have written it again. `Pref<T>` is one
  preference as data — its on-disk key name, its default and its codec — built
  by `booleanPref`/`intPref`/`longPref`/`floatPref`/`stringPref`/`stringSetPref`,
  the nullable pair (`nullableStringPref`/`nullableLongPref`, where writing
  `null` *removes* the key rather than storing a sentinel), `enumPref`, and
  `map()` for a view of the same slot as another type. `PrefStore` wraps a
  `DataStore<Preferences>` with `get`/`set`/`update`/`clear`/`clearAll`, a raw
  `edit` escape hatch, and `flow(pref)` — which is `distinctUntilChanged`, so an
  unrelated key's write no longer re-emits every screen's setting, the bug both
  siblings' hand-rolled `data.map { … }` carried. `String?.toEnum(default)` is
  the read path for every enum-valued preference: unknown, empty and wrong-case
  values degrade to the default instead of throwing. Also the shared appearance
  slice — `ThemeMode` (with `isDark(systemDark)`, the `when` block that was
  duplicated in both siblings' `MainActivity`), `Appearance` and
  `AppearancePrefs`. The stored key names are byte-identical to what Calendula
  and Agendula already write (`theme_mode`, `dynamic_color`), so adopting the
  module is a code change with **no data migration**. The store's *name* and its
  construction stay with the app. Consumed by Clockula.

- **`core-di`** — the family's shared DI vocabulary: the `@IoDispatcher`,
  `@DefaultDispatcher` and `@ApplicationScope` qualifiers and the
  `CoroutinesModule` that provides them (the application scope on a
  `SupervisorJob`, so one failing collector can't take its siblings down). Every
  app in the family had re-declared the same qualifier and the same provider.
  The kit's only module that knows about Dagger, and its only one carrying an
  annotation processor — a `@Module @InstallIn(...)` reaches a consuming app's
  component only if the library itself is run through `hilt-compiler`. Consumed
  by Clockula.

## [0.4.0] - 2026-09-24

### Added

- **`components`** — `GroupedSectionHeader`, the label above a run of
  `GroupedRow`s: small, `primary`, inset to `GroupedListInset` so it shares the
  cards' left margin. Converged from Calendula's settings hub, where the recipe
  was written as a private `SectionHeader`, and now Agendula's, which had grown
  a flat run of a dozen rows with nothing separating how the app behaves from
  what it is.

- **`components`** — `GroupedRow` takes a `contentColor`, the pair to the
  existing `container`: a row given a tint now names the `on*` role that goes
  with it instead of leaving its text on `onSurface`, which only happens to
  read on a container the theme did not pick. Wanted by a status row that
  colours itself by outcome (Agendula's export receipt: `secondaryContainer` on
  success, `errorContainer` on failure).

- **`components`** — `ScaledViewPreview` and `ViewPreviewFrame`, the preview
  picker's two halves: the first measures real screen composables at a phone
  viewport and scales the finished layout down (swallowing touches and
  collapsing semantics, so a preview reads as a picture rather than a control),
  the second is the tonal plate it sits on, cross-fading between options and
  taking `GroupedListInset` and the grouped rows' outer radius so preview and
  options read as one stack. Converged from Calendula's view/month-style
  choosers, where the pattern was invented, and now Agendula's onboarding step
  for the quick-add bar; the viewport height the app scales from is a parameter
  rather than a calendar-shaped constant.

- **`components`** — `InstructionSteps`, a numbered, connected list for a
  procedure the user carries out somewhere else. Collapsible, so it can come
  back as a reference once it has had a screen of its own.

- **`components`** — `InlineTextField` takes a `visualTransformation`, so a
  password can be masked. `KeyboardType.Password` only drops IME suggestions;
  without this the field rendered the secret in the clear.

- **`components`** — `ReorderableColumn` takes a `rowHeight` (default
  `ReorderableRowHeight`), so rows keep their normal height while reordering.
  The drag shadow now follows the card's shape, and a row resists being dragged
  past either end.

- **`core-time`** — `formatTime`, `formatDateTime` and `formatDateTimeCompact`
  take an optional `is24Hour`, for an app-level 12/24-hour setting. `null`
  keeps following the system.

### Fixed

- **`identity`** — A committed predictive back no longer snaps the surface back
  to full size before it leaves. `Modifier.predictiveBack()` now holds the
  preview transform after `onBack`, and the new `predictiveBackExit()` exit
  fades and keeps shrinking from there; pair them on the surface's
  `AnimatedVisibility` instead of a full-size slide-out. Pass that
  `AnimatedVisibility`'s `visible` to `predictiveBack(visible = …)` (or
  `CollapsingScaffold(visible = …)`) so the preview is dropped as soon as the
  surface is shown again — reopened mid-exit it no longer appears shrunk — and
  settles back when a back leaves it in place. Without it the preview is held
  for a fixed second.
- **`core-crash`** — The prefilled crash issue is filed in English again. Its
  title and body came from string resources, so a crash on a French phone
  opened the tracker with a French issue — unreadable to whoever has to triage
  it. That text is now fixed English in `CrashReportSubmit`, out of resources
  altogether, and `CrashConfig` no longer takes an `issueTitle` (apps drop the
  argument, and their own `crash_report_issue_title` / `crash_report_body_*`
  strings with it). Everything the reporter *sees* — the dialog, the toasts,
  the clipboard label — stays translated.

## [0.3.0] - 2026-08-10

### Added

- **`components`** — `OnboardingScaffold`, the shared shell for a first-run
  flow: hero, body and a call-to-action stack, so the family's onboarding
  screens read as one family while keeping their own mark. A multi-step flow
  passes `progress`, which `OnboardingProgress` draws as one capsule per step
  with the caller's own localised label, and `navigationIcon` for a step that
  can be stepped back from — the navigation slot's width is reserved whether or
  not it is filled and mirrored on the other side, so the progress stays centred
  as steps come and go. `topSpacing` gives a step whose hero is a large picture
  rather than a mark room to breathe; `contentPadding` is the scrolling column's
  horizontal inset, which a step built from grouped rows passes 0 for since
  those carry their own; and `scrollingActions` moves the actions off the bottom
  bar onto the end of the content, for a step taller than the screen where a
  pinned bar eats the room the content needs and hides that there is more below.
  `BenefitRow` is the icon/title/body line those screens list their points with.

- **`components`** — `SnackChip`, the family's compact confirmation: a
  content-sized pill sliding up from the bottom with an optional trailing action,
  for the case where the surface behind the confirmation *is* the confirmation
  (a list that just lost a row, a calendar that just moved an event) and a
  full-width snackbar would cover it. Placement and timing stay with the caller —
  the bottom inset to clear differs per screen, and what an expiring undo window
  commits is the app's business. Converged from Agendula's swipe-delete undo chip
  and Calendula's drag-to-reschedule confirmation; the shared version keeps the
  polite live region so the chip is announced, takes a `maxWidth` so a message
  can't run into a bottom-end FAB, and takes `color`/`contentColor` so an app can
  put it on the FAB's own fill. A message replaced in place crossfades and the
  pill resizes with it, so an answered confirmation ("Moved" → "Move undone")
  reads as one chip changing rather than two chips swapping.

- **`components`** — `GroupedRow` takes an `AnnotatedString` title and summary
  as well as plain `String`s, so a row can carry its own emphasis: marking the
  run a search matched, without every caller having to rebuild the row. The
  `String` overload delegates to it, so existing callers are unchanged.

- **`components`** — `GroupedSurface`/`GroupedRow` take an `onLongClick` (with
  the platform long-press haptic), for a list that enters a selection mode from
  a row.

- **`components`** — `GroupedListInset`, the 16dp a grouped list keeps from the
  screen edge, exported. It was a private literal, so everything sitting outside
  the cards but belonging to them — section headers, hints, picker descriptions —
  repeated the number and had drifted to 24dp in places, leaving pages with two
  ragged left margins.

- **`components`** — `OptionPicker` takes a per-option summary, put under the
  label, for a row that names something it doesn't spell out (a range's dates, a
  reminder's firing time, what "follow the system" resolves to today). Every
  option then shows its effect at once and stays comparable, without the cost of
  a live preview. The KDoc states the three rungs of picker richness — plain
  rows / per-option summary / live preview — and the rule that a preview picker
  must not close on selection, since closing hides the thing it exists to show.

- **`components`** — `SelectedCheck`, the trailing check that marks a chosen row
  in a full-screen picker, made public. It was private to `OptionPicker`, so
  every consumer hand-rolled a copy — Calendula alone carried five, all drawing
  a different check than the kit's.

- **`components`** — `AboutCard` takes a `Position` and renders through
  `GroupedSurface`, so it can be the top of a group with rows continuing
  underneath rather than only standing alone. Defaults to `Position.Alone`.

### Fixed

- **`core-time`** — all-day values rendered a day early west of UTC. All-day
  items are date-only in iCalendar and stored as UTC midnight of their calendar
  date, but `formatDate`/`formatDateTime`/`formatDateTimeCompact` resolved every
  instant against `ZoneId.systemDefault()`. `formatDate` now takes an `allDay`
  flag (default `false`, so existing call sites are unaffected) and resolves
  those against UTC; callers must pass it at the call site.

- **`components`** — full-screen picker status/navigation-bar icons matched the
  XML theme rather than the running one. A Compose `Dialog` owns its own window,
  seeded from the XML theme, so a picker drawing under the bars showed dark icons
  on a dark surface. `FloretExpressiveTheme` now exposes its resolved light/dark
  decision as `LocalFloretDarkTheme` and the dialog window's bar appearance
  follows it, tracking the in-app choice even when it diverges from the system
  night qualifier.

## [0.2.1] - 2026-07-17

### Added

- **`components`** — `CollapsingScaffold` takes a `scrollable` flag (default
  `true`, so every existing caller is unchanged). Set it to `false` when the
  content brings its own scrolling container: the scaffold's own
  `verticalScroll` composes each row up front and can't host a `LazyColumn`
  (nesting a same-axis scrollable throws), which ruled out any surface with more
  options than fit an eager pass. Opting out hands the content a plain column and
  leaves the insets, IME padding and top-bar collapse as they were.
  `FullScreenPicker` forwards the flag. Consumed by Calendula's ~600-entry
  time-zone picker from 2.16.0.

## [0.2.0] - 2026-07-17

### Added

- **`components`** — `CustomAmountEditor`, the amount + unit editor behind an
  "Custom…" picker option (Calendula's custom snooze duration). Consumed by
  Calendula since 2.15.0.
- **`core-locale`** — the locale-aware formatting half of the module, so apps
  stop hand-rolling `"$day. $month $year"` templates that bake one language's
  field order (and its separators, and its ordinal dot) into every language they
  ship:
  - `localizedDateFormatter(locale, skeleton)` — a `DateTimeFormatter` for a
    field skeleton ("LLLLy", "dMMMy", "EEEdMMM") laid out in the locale's own
    order, via Android's best-pattern matching. Drop a field from the skeleton to
    drop it from the output — the locale still supplies the arrangement.
  - `currentLocale()` — the display locale, observed from `LocalConfiguration`.
    Since `AppLanguage.apply()` changes the language inside a running process, a
    locale captured once goes stale; this keys recomposition to the change.

### Changed

- **`core-locale`** now carries Compose (runtime + ui only) for `currentLocale()`.
  The module previously declared itself Compose-free; applying a language
  mid-process is its own API, so the hook that makes the UI notice belongs beside
  it rather than in a Compose module depending back on this one. `core-crash` is
  the precedent for a `core-*` module carrying Compose.

### Known gaps

- `core-time`'s `Instant.formatDate()` family now overlaps `core-locale`. Its
  private `dateNoYearFormatter` strips the year by regex-ing the pattern string,
  which `localizedDateFormatter(locale, "dMMM")` does properly; and its
  formatters resolve `Locale.getDefault()` once at class-init ("locale changes
  within a running process are rare enough to ignore"), which `AppLanguage.apply()`
  makes untrue. Left alone for now — it is unused by Calendula but Agendula-visible.
  Reconcile when Agendula next re-pins.

## [0.1.0] - 2026-07-07

### Added

- **`core-locale`** (Android library) — per-app language plumbing (`AppLanguage`):
  read the shipped languages from the app's `res/xml/locales_config.xml`, get/set
  the applied language via `AppCompatDelegate`, render each language's autonym.
  The app passes its own `locales_config` resource id; the system-default choice
  is `null`. _(Shipped in 0.1.0 but omitted from this changelog at the time;
  recorded here retroactively.)_
- **`core-time`** (JVM library) — pure-Kotlin date/time helpers, no Android and
  no third-party dependencies:
  - `DayWindow.today()` — local-day boundaries for smart-list logic.
  - `Instant.formatDate()` / `formatTime()` / `formatDateTime()` — locale- and
    zone-aware display formatting over `kotlin.time.Instant`.
  - `TimeBridge` — `Long` epoch-millis ↔ `Instant`, for content-provider I/O.
  - `LocalDate.isoWeekNumber()` — ISO-8601 week-of-week-based-year, the
    calendar-week number for week/month grids (one scheme, shared).
- **`core-crash`** (Android library) — privacy-respecting, on-device crash
  capture and reporting. Writes an allowlist-only report (app/Android/device
  version, locale, time, stack trace — nothing else) to private storage and
  chains to the platform handler; uploads nothing. Includes startup crash-loop
  detection, a report dialog that shows the full text before it leaves the
  device, and an issue-tracker hand-off. Per-app specifics (display name, issue
  URLs) come from a `CrashConfig` supplied at `install()`; each app keeps its
  own thin themed `CrashReportActivity`.
- **`identity`** (Android library) — the family's Material 3 Expressive theme
  factory `FloretExpressiveTheme(lightScheme, darkScheme, …)` (dynamic colour on
  API 31+, system light/dark fallback, the standard motion scheme) plus the
  shared motion helpers — `rememberNavSlideSpec()`, the content transitions,
  `Modifier.predictiveBack()` and `Modifier.animateContentSizeMotion()` (eases a
  block's own height changes, e.g. a text field wrapping to a new line), each
  reduced-motion-aware. Each app passes its own seed-derived colour schemes
  and typography — the mechanics are shared, the look is not.
- **`components`** (Android library) — the shared Compose component vocabulary:
  - `GroupedSurface` / `GroupedRow` + `Position` / `positionOf` — the canonical
    press-morphing tonal grouped-row primitive (the Android-15 settings pattern).
  - `InlineTextField` — the borderless tonal text input (capitalization is a
    parameter).
  - `OptionCard` — the sanctioned selection-dialog pick.
  - `CollapsingScaffold` — the collapsing settings/sub-screen scaffold; set
    `largeTopBar = false` for a pinned single-line bar (the picker variant).
  - `FullScreenPicker` / `OptionPicker` — the full-screen single-select picker,
    now over a pinned single-line bar (a picker is a short list, so no tall
    collapsing header to scroll past). `FullScreenPicker` takes an optional
    `actions` slot (app-bar trailing items) for pickers that carry a commit or
    extra action — a custom-value **Add**/**OK**, a **Reset**.
  - `ReorderableColumn` — dependency-free drag-to-reorder for the short, fixed
    grouped-card Settings lists; pairs with `GroupedRow(gapBelow = false)`, which
    hands the column uniform control of row spacing.
  - `DebugRibbon` — a stark, un-themed "DEBUG" corner ribbon; gate on
    `BuildConfig.DEBUG` at the call site.
  - `InlineTextField` gained `enabled` (a disabled field dims to a locked value).
  - `pastelize()` — softens a raw provider colour to a theme-fitting pastel.

  App-agnostic by design: apps compose their own screens and keep their own
  identity chips/icons. String resources here (e.g. `back`) are fallbacks an app
  can override.
- **`core-reminders`** (JVM library) — the app-agnostic reminder-override model:
  `ReminderOverride` (`Inherit` / `None` / `Minutes`), where `Minutes` carries a
  **list** of lead-times so a target can hold several reminders at once (an app
  that offers a single reminder just uses a one-element list). Map helpers
  (`reminderOverrideFor`, `reminderLeadsFor`, `applyReminderOverride`,
  `reminderOverrideForMinutes`, `normalizeReminders`) plus `ReminderOverrideCodec`
  (three configurable separators; single legacy values round-trip byte-identically)
  and the lead-time unit model (`ReminderUnit`, `decomposeReminderMinutes`). The
  labels/presets and the alarm scheduler stay per-app.

### Conventions

- **No `foojay` toolchain resolver** anywhere — it can fetch a JDK at build time,
  which reproducible / official F-Droid builds reject. Modules set `jvmTarget`
  directly. See [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md).
- AGP 9.x provides built-in Kotlin compilation, so Android modules apply only the
  Android library + Compose plugins (no separate `kotlin.android`).
