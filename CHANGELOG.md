# Changelog

All notable changes to this project are documented here. The format follows
[Keep a Changelog](https://keepachangelog.com/); the `versionName` committed in
`app/build.gradle.kts` is the source of truth for a release (see
`docs/RELEASING.md`), and the `vX.Y.Z` tag is minted by the pipeline.

## [1.6.2] - 2026-12-23

### Changed
- The Hortula button in Settings opens a page about syncing Agendula. The link
  names the app, so hortula.eu can count visits from it.

## [1.6.1] - 2026-12-23

### Changed
- Settings moved from Home's top bar into its ⋮ menu, which leaves more room
  for search (#235).

### Fixed
- Home's tiles no longer cut off their text in compact density or with a large
  font size. A compact count tile shows its count beside the icon.

## [1.6.0] - 2026-12-22

### Added
- Default reminders for all-day tasks each carry their own time, so a new
  all-day task can be reminded on the day at 10:00 and 13:00 and the day
  before at 18:00. Lists can override them the same way. Your current
  defaults keep the time they rang at (#189).
- A reminder for a task with a start date shows the start too: "Starts Mon
  30 Nov, 09:00 · Due Thu 3 Dec" (#192).
- Overdue summary: once or several times a day, one notification lists your
  overdue tasks and opens the Overdue list. Off by default; turn it on and
  pick its times in Settings → Notifications. It has its own notification
  channel (#197).
- Filter by start date: a Start rule in the filter and view-scope editors, with
  the same choices as Due (in the past, today, upcoming, this week or month,
  next days, no start date) plus "Has a start date" (#225).
- Sort by start date (#225, #202).
- Every sort can be turned round: A–Z or Z–A, soonest or latest first, highest
  or lowest priority first, newest or oldest first (#202).
- Each list, smart list and saved filter remembers its own sort, picked from
  its view options; the new "Default sort" setting covers every view without
  one (#202).
- A custom list colour, picked with hue, saturation and brightness sliders or
  a hex code; recently used custom colours sit under the presets (#193).
- A "Quick-add date sets" setting under Settings → New task form: a date typed into
  quick add (`@fri`, `@today@14`) sets the due date, as before, or the start
  date. Part of adopting floret-kit's shared quick add (#193).
- Agendula and Agendula Offline can take tasks and settings over from each
  other during setup (floret-kit#55).
- Settings has a row pointing to Hortula, and Add account mentions it under the
  providers. The offline edition leaves both out.

### Changed
- Reminder dates name the short weekday, "Fri 24 Jul", unless they are today,
  tomorrow or yesterday (#192).
- "All-day reminder time" is now the time a new all-day reminder starts at,
  and the one used by reminders without a time of their own (#189).
- The sort you had before becomes the default sort, so nothing changes until
  you pick a view's own.
- List colours offer the same presets as Calendula. Lists keep their colour; one
  from the old palette shows as a custom colour (#193).
- List colours are shaped the way Calendula shapes calendar colours: a deep or
  a light fill with matching text, and a separate tone for dots and bars, so
  every preset stays distinct in light and dark (#193).
- Quick-add reads a time range such as `@14-15` as the task's start and due,
  whatever the setting above; an end at or before the start is due the next
  day. Opening it in the full editor keeps the range (#193).
- Menus: each entry sits evenly inside its card, with corners that follow the
  card's.
- Agendula is now licensed under the GNU GPL, version 3 or later, with the
  additional terms in NOTICE (was MIT) (#229).
- The account screens and CalDAV sync now come from floret-kit, shared with
  Calendula; accounts, passwords and sync schedules carry over (#231).
- Switching the app name in Settings no longer closes Agendula; the new name
  shows once you leave the app (floret-kit#54).
- The privacy policy opens on hortula.eu, and support moved to
  support@hortula.eu.

## [1.6.0-beta.4] - 2026-12-19

### Added
- Settings has a row pointing to Hortula, and Add account mentions it under the
  providers. The offline edition leaves both out.

## [1.6.0-beta.3] - 2026-12-19

### Changed
- Switching the app name in Settings no longer closes Agendula; the new name
  shows once you leave the app (floret-kit#54).

## [1.6.0-beta.2] - 2026-12-18

### Changed
- Agendula is now licensed under the GNU GPL, version 3 or later, with the
  additional terms in NOTICE (was MIT) (#229).
- The account screens and CalDAV sync now come from floret-kit, shared with
  Calendula; accounts, passwords and sync schedules carry over (#231).
- Tasks are read and written to the server with floret-core's iCalendar code,
  shared with Calendula.

## [1.6.0-beta.1] - 2026-12-16

### Added
- Default reminders for all-day tasks each carry their own time, so a new
  all-day task can be reminded on the day at 10:00 and 13:00 and the day
  before at 18:00. Lists can override them the same way. Your current
  defaults keep the time they rang at (#189).
- A reminder for a task with a start date shows the start too: "Starts Mon
  30 Nov, 09:00 · Due Thu 3 Dec" (#192).
- Overdue summary: once or several times a day, one notification lists your
  overdue tasks and opens the Overdue list. Off by default; turn it on and
  pick its times in Settings → Notifications. It has its own notification
  channel (#197).
- Filter by start date: a Start rule in the filter and view-scope editors, with
  the same choices as Due (in the past, today, upcoming, this week or month,
  next days, no start date) plus "Has a start date" (#225).
- Sort by start date (#225, #202).
- Every sort can be turned round: A–Z or Z–A, soonest or latest first, highest
  or lowest priority first, newest or oldest first (#202).
- Each list, smart list and saved filter remembers its own sort, picked from
  its view options; the new "Default sort" setting covers every view without
  one (#202).
- A custom list colour, picked with hue, saturation and brightness sliders or
  a hex code; recently used custom colours sit under the presets (#193).
- A "Quick-add date sets" setting under Settings → New task form: a date typed into
  quick add (`@fri`, `@today@14`) sets the due date, as before, or the start
  date. Part of adopting floret-kit's shared quick add (#193).

### Changed
- Reminder dates name the short weekday, "Fri 24 Jul", unless they are today,
  tomorrow or yesterday (#192).
- "All-day reminder time" is now the time a new all-day reminder starts at,
  and the one used by reminders without a time of their own (#189).
- The sort you had before becomes the default sort, so nothing changes until
  you pick a view's own.
- List colours offer the same presets as Calendula. Lists keep their colour; one
  from the old palette shows as a custom colour (#193).
- List colours are shaped the way Calendula shapes calendar colours: a deep or
  a light fill with matching text, and a separate tone for dots and bars, so
  every preset stays distinct in light and dark (#193).
- Quick-add reads a time range such as `@14-15` as the task's start and due,
  whatever the setting above; an end at or before the start is due the next
  day. Opening it in the full editor keeps the range (#193).
- Menus: each entry sits evenly inside its card, with corners that follow the
  card's.

## [1.5.2] - 2026-12-14

### Added
- Turkish translation, offered in the language picker, with a Turkish store
  listing.
- Add subtask from a task's long-press menu, also for a task without subtasks
  yet (#218).

### Fixed
- "Remind me right away when past" rings once on save for a new task whose
  start is left at now (#208).
- A task edited on the server no longer shows up twice, and a duplicate can be
  deleted again (#213).
- Editing only the first open occurrence of a repeating task splits it off as
  its own task, so Nextcloud Tasks shows the change (#200).
- A one-occurrence edit that switches all-day keeps its RECURRENCE-ID in the
  series' format (#200).

### Changed
- French and Czech translations updated.

## [1.5.1] - 2026-12-11

### Added
- Italian translation, offered in the language picker, with an Italian store
  listing.

### Changed
- Spanish and Czech translations updated.
- CalDAV sync now runs on floret-core's shared CalDAV layer (#215).

## [1.5.0] - 2026-12-11

### Added
- Views: any number of home screens, switched from the top bar (#59)
- Swipe the top bar to switch views, round from the last to the first (#59)
- Pin a list or saved filter as a view (#59)
- View scopes: counts, search and new tasks stay within a view's lists, tags or rules (#59)
- Edit layout: reorder, resize, add and remove blocks (#59)
- New blocks: count tiles, progress, previews, recently completed, week strip, headings (#59)
- Quick-add bar on every view (#59)
- `@date` and `+list` in quick-add (#186)
- Views as launcher shortcuts (#59)
- Start screen setting: Home, last view, any view, list or filter (#141)
- Filters with all/any, is/is not, nested groups and relative due dates (#172)
- Filter templates: Next actions, This week, This month and more (#154, #172)
- Compact density (#59)
- Reduce motion, also following the system setting (#157)
- Later group for tasks past the Upcoming time frame, in lists and the task widget (#196)
- Upcoming time frame in Settings (#196, #198)
- New list and New filter in Lists & filters (#203)

### Changed
- Plain top-bar icons by default; expressive shapes are an option (#118)
- All shows completed tasks; one Completed section with Clear everywhere (#140)
- Upcoming's "Any time" is now "No limit" (#198)

### Fixed
- Ticking an overdue repeating task no longer duplicates it in Apple Reminders (#195)

## [1.5.0-beta.2] - 2026-12-08

### Added
- Swipe the top bar to switch views (#59)
- Later group for tasks past the Upcoming time frame, in lists and the task widget (#196)
- Upcoming time frame in Settings (#196, #198)

### Changed
- Upcoming's "Any time" is now "No limit" (#198)

### Fixed
- Ticking an overdue repeating task no longer duplicates it in Apple Reminders (#195)

## [1.5.0-beta.1] - 2026-12-02

### Added
- Views: any number of home screens, switched from the top bar (#59)
- Pin a list or saved filter as a view (#59)
- View scopes: counts, search and new tasks stay within a view's lists, tags or rules (#59)
- Edit layout: reorder, resize, add and remove blocks (#59)
- New blocks: count tiles, progress, previews, recently completed, week strip, headings (#59)
- Quick-add bar on every view (#59)
- `@date` and `+list` in quick-add (#186)
- Views as launcher shortcuts (#59)
- Start screen setting: Home, last view, any view, list or filter (#141)
- Filters with all/any, is/is not, nested groups and relative due dates (#172)
- Filter templates: Next actions, This week, This month and more (#154, #172)
- Compact density (#59)
- Reduce motion, also following the system setting (#157)

### Changed
- Plain top-bar icons by default; expressive shapes are an option (#118)
- All shows completed tasks; one Completed section with Clear everywhere (#140)

## [1.4.1] - 2026-11-30

### Added
- Spanish translation, offered in the language picker, with a Spanish store
  listing.

### Changed
- Galician translation is now nearly complete.

## [1.4.0] - 2026-11-25

### Added
- Automatic backup. Settings → Backup & restore can save all your lists as a
  dated zip into a folder you pick, every few hours, days or weeks, and keeps
  only the latest few (7 by default). Restore one with Import tasks. A
  notification says so if backups keep failing (#77).
- A repeating task can repeat from its completion date, as in tasks.org:
  ticking it off moves the next date on from the day you did it rather than
  from the schedule, so watering a plant a week after you last did is due a
  week later even when you were late. Pick "Completion date" under "Repeat
  from" in the repeat picker. With Agendula's own storage only; over CalDAV
  the choice syncs between Agendula installs, and other apps see the moved
  task with its plain rule (#79).
- Upcoming can be limited to tasks due within the next week, two weeks,
  month, three months or year, from its view options. The home count and
  preview and Upcoming widgets follow; tasks due further ahead stay in All
  (#128).
- Default due and start dates for new tasks, under Settings → New task form. A new
  task can be due today, tomorrow, the day after, in a week or in a month, and
  start today, on its due date, or a day or a week before it. The old "Default
  start to today" switch carries over (#107).
- A "Persistent reminders" setting under Notifications brings a swiped-away
  reminder straight back, silently, until the task is marked done or snoozed.
  Persistent reminders also come back after a reboot. Each list can follow
  that setting or keep its reminders always or never persistent, under
  Per-list reminders (#100).
- A "Remind right away when past" setting under Notifications: saving a task
  whose reminder time has already passed, such as one starting now, notifies
  at once instead of leaving the reminder out (#106).
- A list can be searched from its top bar by title, notes or location,
  completed tasks included. A completed match can be reopened with its
  checkbox, and a title the list doesn't have yet can be added straight from
  the search; pressing enter reopens or adds the typed task (#95).
- Task lists can be grouped by due date (Overdue, Today, Upcoming), by day,
  by priority or, in smart lists, tags and filters, by list. Pick it under
  "Group by" in the list's sort and filter options; each list and view
  remembers its own choice. Folded groups stay folded across views, as the
  due-date sections already did (#71).

### Changed
- Start and due dates are picked in one full-screen sheet with quick dates
  (today, tomorrow, next week) and preset times (morning, noon, afternoon,
  evening), so the date or the time can be changed on its own without walking
  through both pickers. A calendar and a clock are still there for anything
  else (#101).
- Start and due each have their own "No time", so one can be a plain date
  while the other keeps its time; it replaces the all-day switch, and both
  without a time is an all-day task as before. A date without a time beside a
  timed one syncs as the start or the end of its day, marked so Agendula reads
  it back as a date; other apps show that time. Reminders for it ring at the
  all-day reminder time. With a tasks app as the store, both ends gain or
  drop their time together (#101).

### Fixed
- CalDAV accounts on servers that give each calendar its own account, such as
  all-inkl.com, find their task list instead of reporting none. That list is
  the account's calendar itself, so Agendula doesn't offer to delete it or to
  create new lists there (#180).
- A task with only a start date gets the default reminder too, counted from
  its start, when none of the default reminders is set from the start. Likewise
  a task with only a due date gets reminders set from the start, counted from
  its due date. This reaches tasks you already have that have no reminders of
  their own. A new task starting "now" still takes none from its start, which
  would ring at once (#178).
- Closing the keyboard with the back gesture no longer leaves the task lists
  squeezed into the top half of the screen, as if the keyboard were still open,
  until it was opened again. The editor, task details and pickers kept the same
  keyboard-sized gap at the bottom (#177).

## [1.3.2] - 2026-11-13

### Added
- A "Description in reminders" setting under Notifications sets how much of a
  task's description a reminder shows: none, a short preview of up to three
  lines (the new default), or all of it as before (#156).

### Changed
- A list with its own default reminders is easier to spot. The task editor
  notes when the reminders it adds come from the list's defaults rather than
  the general one, and Settings → Notifications counts the lists that use
  their own and marks them in Per-list reminders (#121).

### Fixed
- With 3-button navigation, the navigation bar no longer covers the last home
  search results, and in landscape it no longer covers the home screen, the
  task list or the home top bar's buttons. The task details and editor no
  longer leave an empty gap between the open keyboard and the text, nor does
  the task list while typing in the quick-add bar. On tablets and in landscape
  the screens now keep to a centred, readable width as intended (#152).
- Tapping into a long task description in the editor scrolls the line you
  tapped above the keyboard as soon as it opens, instead of leaving it hidden
  until you start typing (#158).
- Removing a task's last date also removes its reminders, so the task can be
  saved again. Reminders you picked yourself come back when you set a new date
  (#159).
- With CalDAV sync, ticking off a repeating task should now also move it on in
  Apple Reminders, instead of leaving the old occurrence open next to the
  completed copy. Edits Agendula uploads raise the task's `SEQUENCE`, which
  Apple's apps use to tell a newer version; tasks with an organiser keep
  theirs (#137).
- Sub-tasks of a repeating task start over when ticking off its current
  occurrence moves it on to its next date, as in tasks.org: completed and
  half-done ones open again, and dated ones move along with the task. Before,
  the next occurrence showed them already ticked. Unticking gives them back
  their state and dates, and repeating sub-tasks keep their own schedule
  (#160).

## [1.3.1] - 2026-11-09

### Changed
- Ticking off the current occurrence of a repeating task moves the series on
  to its next date and keeps a completed copy, as tasks.org and Apple
  Reminders do. Other apps and the web views of servers such as Infomaniak now
  see it as done instead of still open. Unticking it moves the series back,
  as long as the series hasn't moved on or changed its start since (#137).

### Fixed
- With tasks.org as the storage provider, recurring tasks are recognised as
  recurring. Before, editing one removed its recurrence and ticking it off
  closed the whole series. With tasks.org and OpenTasks alike, the editor now
  shows the task's repeat rule instead of none, and an occurrence changed on
  its own stays part of its series (#135).
- With tasks.org or OpenTasks as the storage provider, the order you give your
  lists is kept instead of snapping back (#136).

## [1.3.0] - 2026-11-02

### Added
- Self-hosted servers with a self-signed certificate can be added: Agendula
  shows the certificate's fingerprint and asks whether to trust it. A server
  reached over plain http can be added too, after a warning. If a trusted
  certificate is later renewed, "Sign in again" on the account asks about the
  new one (#68).
- An account can be given its own name (#105).
- Pull down on the task list to sync (#73).
- Task list sections can be collapsed (#91).
- A pure black theme for AMOLED screens (#99).
- Agendula can show up as "Tasks" in your launcher, picked from launcher
  previews as in Calendula (#104).
- Reminder notifications show the task's description (#94).

### Changed
- Adding or opening a task from a widget returns you to the home screen
  afterwards (#93).
- A swipe that starts at the screen edge no longer swipes the task (#90).
- Today also lists tasks that start today, and keeps the ones completed today
  in a Completed section (#123).

### Fixed
- A task created from Today, or from a Today widget, is due today, so it shows
  up there (#122).
- Completing a task from the list, a widget or another device now cancels its
  upcoming reminder and clears one already showing (#127, #129).
- The splash screen follows the app's theme, including Black and dynamic
  colour, instead of flashing white in dark mode (#119).
- A task saved without its default start or due reminder because it had
  already rung (a start of "now", say) gets it once that date is moved later,
  if the task has no reminder from that date (#121).

## [1.2.0] - 2026-10-26

### Added
- A reminder can count from the task's start as well as from its due date, and
  tasks with only a start date get reminders too. Default reminders can mix
  both, e.g. a day before the start and an hour before the due date; each
  applies to tasks that have its date (#72).
- An all-day task's reminders can each have their own time, so one task can
  remind you at 09:00 and again at 17:00 (#78).
- Other apps can read the tasks kept in Agendula's own database through an
  OpenTasks-compatible provider, once you grant them permission. Apps that
  already support OpenTasks or tasks.org need only a small change to support
  Agendula too (#43).
- With a second permission, other apps can also add, edit, complete and delete
  those tasks, including their reminders and tags. They can tick off a single
  occurrence of a recurring task. Task lists stay read-only for them (#63).

### Changed
- A new task no longer takes a default reminder whose time has already
  passed, so a start of "today" does not ring the moment the task is saved.
- All-day default reminders are whole days; one set in hours rounds to the
  nearest day.
- Switching a task between timed and all-day converts its reminders right
  away in the editor, so what you see is what gets saved.
- The editor shows the default reminders a new task, or a newly added date,
  will get, before you save. Removing them leaves the task without a reminder
  instead of falling back to the default.
- Reminders now sync. A reminder set on a task is uploaded as a standard alarm
  (`VALARM`), so it also notifies in macOS and iOS Reminders, Thunderbird,
  tasks.org and jtx Board, and alarms set in those apps now fire in Agendula
  instead of the default reminder. Removing a task's alarm in another app
  turns it off here too, rather than falling back to the default (#52).
- A new task with a date, or one that gets a new date, takes the default
  reminder for that date as its own, so it travels with the task to the server.
  Changing the default later no longer changes those tasks; tasks that rely on
  the default today are left as they are.
- On upgrade, reminders on open, synced tasks that so far stayed on this
  device are uploaded once.
- Alarms imported from an `.ics` file become reminders on the task.
- Screens now open and close the way they do in Calendula: they slide in, and
  a back swipe previews the screen behind before closing (#66).
- Settings now use Calendula's names and layout. Reminders is now
  Notifications, Task form is now New task form, and export and import moved
  out of Storage into a new Backup & restore section (#66).

### Fixed
- Fixed a crash when a task's date was shown in Russian and other languages
  whose dates put a word after the year (#70).
- Widgets no longer turn into the Today widget or show "Can't load content"
  after a task is ticked off (#92).
- Ticking off a task in the Tasks and Up next widgets now works in release
  builds; until now the tap did nothing (#75).
- The Tasks widget leaves the same gap under its header as its preview (#86).
- The Starts and Due labels in the task form no longer get cut off at large
  font sizes (#76).
- Adding an account by email address finds the server again for providers
  that publish it in DNS, such as mailbox.org and Posteo. The DNS lookup never
  reached the network, so they ended in "isn't a CalDAV server". It now goes
  through Android's resolver and respects Private DNS (#97).
- When the server can't be found from your email address, account setup asks
  for the server address straight away and keeps your email as the username,
  instead of stopping at an error (#97).

## [1.1.0] - 2026-10-10

### Added
- Four new home-screen widgets: Today, Up next, Lists and Week.
- A widget can show tasks from several lists at once, optionally grouped by
  list.
- A setting under Settings → Task form pre-fills a new task's start with today.
- An offline version of Agendula with no sync and no network access at all,
  published as a separate APK on Codeberg (#39).
- Tags. Add them while editing a task, see them on the task and in lists,
  browse them from the home screen and filter any list by them. They are saved
  as `CATEGORIES`, so they sync with Nextcloud Tasks, tasks.org and DAVx⁵ (#35).
- Filters. Save your own view of the open tasks by due date (overdue, today,
  upcoming, no date, in any combination), lists, tags and minimum priority.
  They live on the home screen and can be shown in the Tasks widget, so today
  and overdue tasks can now share one widget (#47).

### Changed
- The Tasks widget has agenda-style rows, an optional row colour and an "All
  caught up" state. Ticking a task in any widget shows it as done for a moment
  before it disappears.
- The "At a glance" widget is gone; the Tasks and Today widgets cover what it
  showed.
- Synced lists can be renamed and deleted, not only device-only ones. A
  read-only share shows the edit button greyed out and explains why on tap.
- The sort button in task lists now opens "Sort and filter", which can also
  filter by tag.
- While editing a task, its title moves into the top bar once you scroll past
  it.

### Fixed
- The list editor's Where and smart-lists rows no longer have double padding.
- A field you tap now scrolls fully above the keyboard, and the "add subtask"
  row in task lists no longer ends up hidden behind it.
- All-day tasks west of UTC no longer show up a day early in Overdue, Today
  and Upcoming.

## [1.0.0] - 2026-09-21

### Added
- CalDAV sync built in: Nextcloud, Radicale, Baïkal and more.
- Agendula keeps your tasks itself, no other app needed. Copy them over from
  OpenTasks or tasks.org in Settings → Storage.
- Repeating tasks, several reminders per task, lists managed in the app,
  iCalendar import and export, a home-screen widget and a Quick Settings tile.

### Changed
- New settings for all-day reminders, snooze length, sync interval, time format
  and week start.

## [0.4.0] - 2026-08-31

### Added
- Agendula now speaks **German** and **Brazilian Portuguese**, the first
  community translations. Pick one under **Settings → App language**, or in
  Android's own per-app language settings; leave it on *System default* and
  Agendula follows your phone. Anything not yet translated falls back to
  English.
- Agendula can now be translated. Pick or request a language on Weblate and
  translate in the browser — the link sits at the top of the language picker in
  **Settings → App language**. Partial translations are fine; anything
  untranslated falls back to English.

### Changed
- Agendula's home is now **Codeberg** (`jlmakiola/agendula`) — that's where the
  source, issues, pull requests and releases live. The Source and License links
  in Settings, the issue-reporting link and the F-Droid metadata all point there
  now. The self-hosted Gitea instance stays as build infrastructure.

## [0.3.2] - 2026-07-20

### Fixed
- Releases reach the Codeberg download channel again. 0.3.1 published to
  F-Droid but never appeared on Codeberg, so if you install from there — or
  through Obtainium — this is the release that finally carries 0.3.0's
  launch-crash fix. The app itself is unchanged from 0.3.1.

## [0.3.1] - 2026-07-20

### Fixed
- Agendula no longer crashes on launch. Every 0.3.0 install was affected: the
  release build stripped a constructor that the background-work scheduler needs
  to open its database, and that happens before the app draws anything.

## [0.3.0] - 2026-07-19

### Added
- Reminders: Agendula now delivers your due reminders itself. A one-time setup
  step explains this and asks for notification access, and a master switch in
  Settings turns the whole thing off again.
- A Settings screen, from the gear on the overview: appearance and theme, which
  fields the task form shows, your default list, and reminder defaults.
- The overview leads with Today — a progress ring showing how much of today
  you've finished — followed by a live preview of what's coming up next.
- Search across every task, open or completed, from the top bar.
- A proper app icon.

### Changed
- A tidier top bar: no app title, with search and settings pinned to the right.

## [0.2.2] - 2026-07-19

### Fixed
- Release automation now reliably mirrors each release to the Codeberg mirror
  (signed APK + SHA-256 checksum). The 0.2.1 attempt failed when the release tag
  had already been synced to Codeberg.

## [0.2.1] - 2026-07-19

### Added
- Releases are now also published to the Codeberg mirror as a direct download:
  each release carries the signed APK plus a SHA-256 checksum, for users who
  don't use F-Droid.

## [0.2.0] - 2026-06-27

### Added
- M2 Material 3 Expressive UI — the app is fully navigable now: the
  provider/permission onboarding gate, the lists overview (smart lists + user
  lists grouped by account), and the task list (swipe-to-complete / -delete,
  inline add, smart-list section headers), detail, and create/edit screens, all
  wired to the M1 ViewModels.
- M3 detail/edit polish: a "Progress" slider (percent-complete, 5% detents,
  written to `Tasks.PERCENT_COMPLETE`) and conflict-safe saves — `updateTask`
  re-checks the provider's `last_modified` against the value captured when the
  form loaded and surfaces an overwrite-or-cancel prompt instead of clobbering an
  external change (e.g. a DAVx5 sync).
- M4 subtasks (UI): reparent — a full-width, searchable "Parent task" sheet on
  the edit form, with candidates grouped by due-date section, files a task under
  any active top-level task in its list (or "None" to promote it); switching list
  clears the now-invalid parent. Tapping a subtask in the detail screen opens its
  own detail, which shows a "Part of …" parent card. On the task list a parent has
  a dedicated expand button that reveals its children as a nested grouped run,
  ending with an inline "add a subtask" row (an opt-out toggle is planned for the
  M6 settings screen).
- Priority is coloured by level (green / amber / red pastels) on the list, detail,
  and edit screens.

### Fixed
- Overview open-counts now count top-level tasks only, so subtasks — and
  especially open subtasks under a completed parent — no longer inflate a list's
  "N open" or the smart-list counts.
- Swipe-to-delete now reveals its red background + icon as you drag (tracking the
  live direction, not just the settled target), and a floating "Deleted · Undo"
  chip defers the actual delete so it can be restored.

## [0.1.0] - 2026-06-18

### Added
- M1 data layer + logic ("backoffice"): the full non-visual stack over the
  OpenTasks `TaskContract` provider (authority resolved at runtime —
  `org.tasks.opentasks` for tasks.org, `org.dmfs.tasks` for OpenTasks).
  - Vendored `TaskContract` subset, `ProviderResolver`, `ColumnReader`, mappers,
    `AndroidTasksDataSource` (Instances query + ContentObserver), and
    `TasksRepository` exposing live Flows of lists/tasks/detail.
  - Domain models, smart-list filtering (Today/Upcoming/Overdue/No-date/All/
    Completed), sorting, form validation, sub-tasks via `parent_id`.
  - Self-scheduled due-reminder engine (AlarmManager + boot/provider-change
    re-sync), notifications, DataStore prefs.
  - Render-only ViewModels + UiState for every screen (lists, task list, detail,
    edit, settings, permission) so the UI is build-only.
  - 24 JVM unit tests (mappers, filtering, sorting, form, value mapping, day
    windows). `RootScreen` is a functional scaffold over the real data, to be
    replaced screen-by-screen with the Material 3 Expressive design.
- M0 skeleton: project scaffolding copied from Calendula (Gradle, version
  catalog, Hilt, Material 3 Expressive theme, Gitea CI/release workflows),
  reseeded to a warm-mauve palette. Builds and shows a themed placeholder.
