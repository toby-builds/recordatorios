---
title: Privacy Policy — Agendula
description: Your tasks stay on your phone unless you connect a server or share something. We receive none of them. Agendula Offline has no internet permission at all.
updated: 2026-12-23
---

<!--
  THIS FILE IS THE POLICY. Edit it here, in a PR, reviewed like any other
  change. It is the source of truth.

  It is published at https://hortula.eu/apps/agendula/privacy/, which is the
  address for the app's privacy-policy link and the Play Console field. That
  page holds no copy of the prose: the website build fetches this file from
  the main branch and renders it. An edit here reaches the live page on the
  site's next build.

  The page supplies its own <h1> from the `title` above, so this body starts at
  the first section. Do not add one. This comment is HTML so that it cannot
  render on the published page.

  Play Console, Data safety: Google counts CalDAV sync as data "collected"
  (it leaves the device), although we never receive it. Keep that form in step
  with "Sync with your server" below, including the http:// exception.

  The policies of Calendula, Agendula and Clockula share one structure and the
  wording of the sections that apply to all of them. Keep them in step.
-->

**Last updated:** 23 December 2026  
Applies to the Android apps **Agendula** (`de.jeanlucmakiola.agendula`) and **Agendula Offline** (`de.jeanlucmakiola.agendula.offline`), wherever you got them. "Agendula" means both, unless a section says otherwise.

## The short version

- **We never receive your tasks.** Agendula has no account with us, no advertising, no analytics and no tracking.
- **Without sync, your tasks are stored on your phone.**
- **If you add a CalDAV account, your tasks go to the server you choose**, such as your Nextcloud. They don't go through us.
- **Agendula Offline has no internet permission**, so Android doesn't let it open a connection.
- **Everything else that leaves your phone is something you or Android start**: a backup, a crash report you choose to send, something you share, or a link you open.

## When data can leave your phone

### Sync with your server

*Agendula only, not Agendula Offline.*

Sync is off until you add a CalDAV account. Agendula then exchanges these with your server:

- **Your sign-in**: user name and password, or an app password.
- **The tasks in the lists you sync**, with everything in them: title, notes, dates, place, link, tags and reminders.
- **Changes to the lists themselves**, if you create, rename or delete one. Deleting a synced list also deletes it on your server.

Agendula syncs when you open it, after changes, and regularly in the background. You can change how often, or sync only by hand.

To find your server, Agendula may look up the domain you enter in the internet's address system (DNS). This and the sign-in happen while you add the account. Before that, Agendula opens no connections. Some providers pass requests on to another address of theirs. Agendula sends your password only to addresses under the same domain.

Connections are encrypted. The one exception is a server address starting with `http://`: Agendula warns you first and connects only if you confirm. It also accepts certificates that you installed on your phone or confirmed yourself, because many private servers need them.

With Nextcloud, you sign in on your server's own page in the browser. Agendula gets a separate app password and never sees your real one. Your server lists the app as "Agendula (Android)".

Your server's operator is responsible for the data stored there, under their own privacy policy.

### Instant updates (push)

*Agendula only, not Agendula Offline.*

If you have a UnifiedPush app such as ntfy installed and your server supports it, your server can tell Agendula when a list changes. This is on by default when both are available. You can turn it off in Settings.

- Your server receives the push address and the keys it needs to encrypt messages.
- The UnifiedPush app receives the name of the account, such as `anna@cloud.example`.
- The messages are encrypted and only say which list changed. They contain no tasks.

### Android's own backup

If backup is turned on in your phone's settings, Android saves Agendula's tasks and settings with your phone's backup service, usually your Google account, and copies them when you move to a new phone. This includes the address and user name of your CalDAV accounts, but not the passwords. The backup service's terms apply. We have no access to it. Crash reports are left out.

This also applies to Agendula Offline, because Android makes this backup, not the app.

### Backup files and sharing

You can export your lists to files, or have Agendula save them automatically. Automatic backup is off until you choose a folder. These files aren't encrypted. If the folder belongs to a cloud app, that app may upload them.

If you tap a place or link in a task, your maps, browser or email app receives it.

### Crash reports

If Agendula crashes, it saves a report on your phone and asks whether you want to report the problem. It sends nothing by itself.

If you tap **Report**, the report is copied to your clipboard and your browser opens a new issue at Codeberg with the text filled in. **Codeberg receives the text when that page opens.** It becomes public only if you submit the issue, and you can edit it first.

The report contains the app version, Android version, phone manufacturer and model, language, time of the crash, and the technical error trace. Agendula doesn't add your tasks or accounts to it.

### Links you open

Settings links to the source code, licences, the translation site, this policy, a donation page (Ko-fi) and Hortula, our sync service. The Hortula link tells our website that you came from Agendula, but not who you are. Links open in your browser, and the website you visit sees your IP address like on any other visit. The translation site and hortula.eu are ours. The [website's privacy policy](https://hortula.eu/privacy/) covers hortula.eu.

## What Agendula uses on your phone

### Your tasks

Agendula stores your lists and tasks in its own database on your phone, along with your settings, saved views, the settings of your widgets, the latest crash report and your CalDAV accounts. The password is encrypted with a key held by Android's keystore.

### OpenTasks and tasks.org (optional)

Instead of its own storage, Agendula can work with the tasks in OpenTasks or tasks.org. Android asks you first. Agendula then reads your tasks there and changes them when you do. If that app syncs, it syncs those changes under its own privacy policy. You can also copy those tasks into Agendula once.

### Apps you allow to see your tasks

Other apps, such as Calendula, can ask to read or change your tasks. Android asks you before it gives an app this permission. Apps with read access see your lists and tasks, and the name of the account they belong to. They never see your password. You can take the permission back in Android's settings.

### Notifications and widgets

Reminders and widgets show task details outside the app. Your phone's notification settings decide what appears on the lock screen.

## Permissions

| Permission | What it is for |
| --- | --- |
| Notifications (`POST_NOTIFICATIONS`) | Show reminders |
| Exact alarms (`SCHEDULE_EXACT_ALARM`) | Remind you at the exact time |
| Run at startup (`RECEIVE_BOOT_COMPLETED`) | Set your reminders again after a restart |
| Run in the background (`WAKE_LOCK`, `FOREGROUND_SERVICE`) | Finish background work such as sync and backups |
| Tasks (`READ_TASKS`, `WRITE_TASKS` of OpenTasks and tasks.org) | Optional: use the tasks in those apps |
| Internet (`INTERNET`, `ACCESS_NETWORK_STATE`) | Agendula only: sync with your server |
| Sync settings (`READ_SYNC_SETTINGS`, `WRITE_SYNC_SETTINGS`) | Agendula only: register your account's sync with Android |

Agendula doesn't ask for access to your contacts, calendar, location, camera or microphone.

## Deleting your data

- **Remove a CalDAV account** in Settings to delete its password and details from your phone. You choose whether its tasks stay on your phone or are deleted. Nothing is deleted on your server. With Nextcloud, Agendula also tries to cancel its app password there.
- **Before you uninstall**, remove your accounts first. Otherwise the app password stays valid until you cancel it on your server.
- **Uninstalling** removes everything Agendula stored in its own storage, including tasks that exist only on your phone. Backup files stay in their folder, and Android's backup is managed in your phone's backup settings.

## Where you get the app

App stores and download sites process data such as your IP address when you install or update an app. For F-Droid, Google Play and Codeberg, their own privacy policies apply. Our own F-Droid repository runs on our server, which receives your IP address when you use it.

## Who is responsible, and your rights

IT-Dienstleister | Jean-Luc Makiola  
Mahlerstraße 10  
14772 Brandenburg an der Havel, Germany  
Email: [support@hortula.eu](mailto:support@hortula.eu)

Agendula sends us nothing, so we hold no data from the app. If you write to us or open an issue, we use what you send to answer you and fix the problem (Art. 6(1)(f) GDPR).

You have the right to access, correct, delete or receive the data we hold about you, to restrict its use, and to object to it (Art. 15–21 GDPR). An email is enough. You can also complain to a data protection authority.

## Changes

If the app changes how it handles data, we update this policy and the date at the top. Every earlier version is in the [public source code](https://codeberg.org/jlmakiola/agendula), where you can also check everything written here.
