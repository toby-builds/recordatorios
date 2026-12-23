# floret-kit

The shared **Material 3 Expressive design system + plumbing** for the Floret
family of Android apps ([Calendula](https://gitea.jeanlucmakiola.de/makiolaj/calendula),
[Agendula](https://gitea.jeanlucmakiola.de/makiolaj/agendula),
[Clockula](https://gitea.jeanlucmakiola.de/makiolaj/clockula), and future siblings).

"Floret" is the family's design language: a Calendula flower head is a cluster of
many small *florets*, and each app is one of them. This repo is the bloom they
share — so a new app doesn't reinvent a settings screen, an edit form, or a theme;
it draws from here.

## How it's consumed

Each app embeds this repo as a **git submodule** and wires it in with a Gradle
**composite build**, so the kit is always built **from source** (no published
artifacts — keeps every app reproducible for F-Droid):

```kotlin
// app's settings.gradle.kts
includeBuild("floret-kit")
```
```kotlin
// app module's build.gradle.kts
implementation("de.jeanlucmakiola.floret:core-time")
```

The kit carries [floret-core](https://codeberg.org/jlmakiola/floret-core), the
platform-neutral layer under both kits, as a nested submodule and includes it
itself, so clone and update with `--recursive`
(`git submodule update --init --recursive`). An app that includes its own
floret-core marks it before including the kit, so the kit leaves its nested
copy out:

```kotlin
// app's settings.gradle.kts
gradle.extensions.extraProperties["floret.core.included"] = true
includeBuild("floret-core")
includeBuild("floret-kit")
```

Gradle's dependency substitution maps `de.jeanlucmakiola.floret:<module>` to the
local source module — edit the kit and the app picks it up immediately. Android
modules need an SDK location for the included build: set `ANDROID_HOME` (CI) or
add a gitignored `<app>/floret-kit/local.properties` with `sdk.dir` (locally).
See [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md) for the full consumption model.

## Modules

| Module | Type | What it holds |
|--------|------|---------------|
| `core-time` | JVM | Forwards to floret-core's `core-time`: date/time helpers: `DayWindow` local-day windows, locale/zone-aware `Instant` formatting, `TimeBridge` (millis ↔ `Instant`). No Android, no deps. |
| `core-reminders` | JVM | Forwards to floret-core's `core-reminders`: reminder-lead plumbing: the lead-time unit model (`ReminderUnit`, `decomposeReminderMinutes`), the per-target override model (`ReminderOverride` + `reminderLeadsFor` / `applyReminderOverride`) and the stored-format codec (`ReminderOverrideCodec`, separators configurable per app). Each app layers its own DataStore + string labels on top. |
| `core-locale` | Android | Everything "what language are we in". Per-app language plumbing (`AppLanguage`): read the shipped languages from the app's `res/xml/locales_config.xml`, get/set the applied language via `AppCompatDelegate`, render each language's autonym. Plus `currentLocale()` (observes the applied language from Compose) and `localizedDateFormatter(locale, skeleton)` (lays a field skeleton out in the locale's own order) and `relativeTimeAgo(…)` ("5 minutes ago"). The app passes its own `locales_config`. |
| `core-prefs` | Android | The typed DataStore layer: `Pref<T>` + `PrefStore` (typed read/write, distinct-until-changed flows), `toEnum()` for values that degrade instead of throwing, and the family's shared appearance prefs (`ThemeMode`, `dynamicColor`, `LayoutDensity`, `ActionStyle`, `reduceMotion`). The store's name and construction stay with the app. |
| `core-backup` | Android | The family's backup file format: `BackupFormat` (a versioned JSON envelope — format name, schema version, export time, app version — with the newer/older/foreign-file rules), `BackupProblem`/`BackupResult` and strict field readers for an app's own sections, and `PrefsSection`, which carries a chosen set of `Pref`s in their stored form and restores them with replace semantics. What goes in a backup stays with the app. |
| `core-di` | JVM | The shared DI vocabulary: `@IoDispatcher`, `@DefaultDispatcher`, `@ApplicationScope` and the Hilt module that provides them. |
| `core-android` | Android | Small Android plumbing: `broadcastTicks` (a Flow that ticks on system broadcasts), a coroutine `BroadcastReceiver.goAsync { }`, `Context.hasPermission`, `AlarmManager.setWakeup` (exact, or inexact allow-while-idle without the capability), `Flow.stateWhileSubscribed` and size-capped SAF document reads/writes (`readDocumentBytes`/`writeDocumentBytes`) and `LauncherAliasSwitcher` (runtime launcher name/icon via activity-aliases, deferred while the app is on screen or made by reopening it). No Compose, no DI. |
| `core-crash` | Android | Privacy-respecting on-device crash capture + report dialog + issue-tracker hand-off. Parameterized per app via `CrashConfig`. |
| `identity` | Android | The M3 Expressive theme factory `FloretExpressiveTheme(…)`, `rememberNavSlideSpec()`, the content transitions (`expandEnter`/`collapseExit`/`itemEnter`/…), the `predictiveBack` peek, `ImeInsetsResync()` (installed by the theme), and the appearance locals the theme provides (`LocalCompactLayout` + `byDensity` + `FloretDensity` incl. tile metrics, `LocalShapedActions`, `LocalReduceMotion` + `rememberReduceMotion()` / `rememberLoopingMotion()` / `reducibleSpec`). Each app supplies its own seed/palette. |
| `components` | Android | Shared Compose vocabulary + recipes: `GroupedSurface`/`GroupedRow`/`GroupedSwitchRow`/`GroupedHint`, `IconInfoCard`, `InlineTextField`, `OptionCard`, `CollapsingScaffold`, `OptionPicker`/`OptionRows`/`CustomExpandRow`, `ReorderableColumn`/`ReorderableGrid`, `FloretMenu`, `DebugRibbon`, `pastelize()`, `DialogControls`, `OnboardingScaffold`, `OptionalFormSection`, `AboutCard`, `LanguagePickerRow`, `SnackChip`, `ActionButton`/`ShapedActionButton`/`ActionStylePreview`, `ConnectedChoiceRow`, `PreviewOptionCard`/`PreviewOptionRow`, `BusyIndicator`, `HandoverStep`. |
| `glance` | Android | Home-screen-widget plumbing on Jetpack Glance: `FloretGlanceTheme`, the rounded `WidgetSurface` (solid/tinted/transparent backgrounds), `WidgetHeader`/`WidgetActionButton`, the position-aware `WidgetGroupedRow`, `WidgetMessage`, `WidgetRollover` (the midnight-rollover alarm), `FloretWidgetUpdateReceiver`, and the refresh helpers `updatePlaced` / `WidgetData` / `WidgetRefresher`. App supplies its own colour schemes, data and receiver glue. |
| `ring` | Android | The mechanics of an alert that has to be acknowledged: `TonePlayer` (a looping alarm-stream tone over a fallback chain of sources, with a `VolumeRamp`), `RingVibrator` + `VibrationPattern`, `RingWakeLock` (the ring service's timed lock, plus `handOff` for the broadcast → service gap), `Service.startRingForeground` (`systemExempted` from Android 14), `isInCall`, `canUseFullScreenIntent` / `openFullScreenIntentSettings`, `Activity.showOverLockScreen` and the pulsing `RingBadge`. What rings, when, and what the screen says stay per app. |
| `quickadd` | Android | The quick-add syntax: `QuickAddSyntax` reads `@date[@time]` and `+list` tokens out of a one-line input (`QuickAddParse`: title, due, list, token spans to mark) against a `QuickAddContext` (today, week start, `QuickAddKeywords`, the locale's `ShortDateFormat`, the app's lists as `QuickAddList`). The English keyword strings are resources an app translates by overriding them; `Resources.quickAddKeywords()` reads them. The bar stays per app. |
| `accounts` | Android | The CalDAV account UI for the sync flavours, on floret-core's `caldav`: the add-account wizard (`AddAccountScreen` + `AddAccountViewModel`: provider, address, Nextcloud login flow or password, plain-http and certificate trust, collection picker, summary), the accounts list and detail screens (`AccountsScreen`/`AccountDetailScreen` + `AccountsViewModel`), `ProviderLogo`, and the onboarding steps `SyncOfferStep`/`AccountOnboardingStep`. The app supplies storage and sync through `AccountCreator`, `LoginFlowRecord` and `AccountsBackend`, a `CalDavGateway` (`OkHttpCalDavGateway(userAgent, components)`), and its name as `appName`; strings are English defaults it overrides by resource merge. |
| `handover` | Android | Settings handover between two editions of one app (separate application ids): the `HandoverFormat` payload (the app's settings backup plus placed widgets' options as `WidgetPreset`s), the `HandoverProvider` base class the app subclasses behind a signature permission, and `HandoverClient` (`siblingLabel`, `takeOver`, the `importFile` fallback, `HandoverResult`). The onboarding step is `components`' `HandoverStep`. Wiring in [`handover/README.md`](handover/README.md). |
| `sync` | Android | CalDAV sync behind the `accounts` screens: `CollectionSyncer` (deletes, uploads, ctag/sync-token downloads, sweep, conflicts and quarantine) and `SyncEngine` per account, the credential, trust, account-state, cadence, quarantine, collection-support and notice stores, `SyncTrigger`/`SyncWorker` scheduling, pull to sync, sync on edit, opt-in WebDAV-Push over UnifiedPush (`SyncConfig.push`; the app adds the connector), and `SyncAccounts`/`SyncAccountsBackend`/`PendingLoginFlowStore` as the default `AccountCreator`, `AccountsBackend` and `LoginFlowRecord`. `FloretSync` wires it; the app implements `SyncStore` (its collections and how items map to iCalendar), keeps accounts in an `AccountStore` (or `DataStoreAccountStore`), and declares its account type, authority and services by subclassing `AuthenticatorService`, `SyncAdapterService` and `SyncPushService`. |
| `no-network` | JVM, tests | `assertNoNetworkCode(sourceSets, allowed)`: fails on any Kotlin/Java file that uses a network API (`NETWORK_APIS`: `java.net` sockets, URLs, DNS and `java.net.http`, `javax.net`, socket channels, dnsjava, OkHttp, Ktor, Retrofit, Volley, Cronet, Apache HttpClient) outside an allowlist of paths, and on allowlist entries that no longer let anything through. `floretKitSources(kitDir, modules)` adds the kit code an edition pulls in; `FLORET_NETWORK_MODULES` names the modules that talk to the network, and passing `apis = FLORET_NETWORK_APIS` also flags imports of their packages. For apps that promise an edition without network code; add it with `testImplementation`. |

_The principle: the **mechanics** are shared, the **look** stays per-app. See
[`docs/ROADMAP.md`](docs/ROADMAP.md) for what's extracted, deferred, and
deliberately not shared._

## Docs

See [`docs/`](docs/) — start with [`docs/README.md`](docs/README.md)
([ARCHITECTURE](docs/ARCHITECTURE.md), [ROADMAP](docs/ROADMAP.md)) and
[`CONTRIBUTING.md`](CONTRIBUTING.md) to add or change a module.
[`CHANGELOG.md`](CHANGELOG.md) tracks what landed.

## Build

```sh
./gradlew :core-crash:testDebugUnitTest
./gradlew :core-prefs:testDebugUnitTest
./gradlew :core-backup:testDebugUnitTest
./gradlew :core-di:test
./gradlew :no-network:test
./gradlew :core-android:testDebugUnitTest
./gradlew :ring:testDebugUnitTest
./gradlew :accounts:testDebugUnitTest
./gradlew :sync:testDebugUnitTest
./gradlew :handover:testDebugUnitTest
./gradlew build                    # everything (Android modules need an SDK; see above)
```

## Licence

floret-kit is free software under the GNU General Public License, version 3
or later ([`LICENSE`](LICENSE)), with additional terms under its section 7:
keep the author attribution, mark and rename modified versions, and no
trademark rights to the Calendula, Agendula or floret names and logos. An
additional permission allows combining it with Google's proprietary Play
libraries. The full terms are in [`NOTICE`](NOTICE).

Code up to and including commit `da968ebf` (version 0.7.0 and the changes
after it) was released under the MIT License.
[floret-core](https://codeberg.org/jlmakiola/floret-core) and the Gradle wrapper keep their own licences.
