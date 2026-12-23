# floret-core

Platform-neutral logic shared by the Floret apps: the Pigeon suite on the
desktop, Agendula, and a future Calendula with its own CalDAV sync. The design
systems stay per platform (floret-kit for Android, floret-kit-desktop for the
desktop); what sits underneath them lives here.

Everything is a plain Kotlin/JVM module targeting Java 17, which covers both
Android and the desktop.

## Modules

| Module   | What it is | Licence |
|----------|------------|---------|
| `dav`    | Vendored [dav4jvm] 2.2.1 (OkHttp), with local fixes listed in [`dav/PROVENANCE.md`](dav/PROVENANCE.md). | MPL-2.0, per file |
| `caldav` | CalDAV client layer, and the DAV pieces CardDAV shares (`DavSync`, `ServiceDiscovery.Service`): RFC 6764 discovery, Basic/Digest auth, certificate trust, Nextcloud Login Flow v2, app passwords, collection admin (MKCALENDAR / extended MKCOL), sync primitives (`calendar-query`, `sync-collection`, multiget, conditional PUT/DELETE), WebDAV-Push. Works for VEVENT and VTODO collections alike. | GPL-3.0-or-later |
| `carddav` | CardDAV client layer on top of `caldav`: RFC 6764/6352 discovery of address books (`CardDavDiscovery`), and their sync primitives (`AddressBookCollection`: PROPFIND listing, `sync-collection`, `addressbook-multiget`, conditional PUT/DELETE). Signs in through `caldav`'s `CalDavHttp`, `NextcloudLoginFlow` and `ServerTrust`. Package `de.jeanlucmakiola.floret.carddav`. | GPL-3.0-or-later |
| `vcard` | vCard 2.1/3.0/4.0 to a `Contact` model (name, emails, phones, organisation, title, photo, note, birthday, categories, groups in both the 4.0 and the Apple convention) and back. Writing merges into the card it came from, so fields the model does not carry survive an edit. Built on [ez-vcard] (BSD-2). Package `de.jeanlucmakiola.floret.vcard`. | GPL-3.0-or-later |
| `ical` | Calendar events as iCalendar: the RFC 5545 parser and writer (`IcsParser`, `IcsWriter`, series with their overrides, EXDATE/RDATE, colours, durations), recurrence (`Recurrence`, occurrence expansion, realigning a series), reminders (VALARM leads, all-day reminder times, fixed-time reminders, `ReminderPlan`, daily digest), event colours (OKLCH tones, `EventColorPalette`), the event form (`EventForm`, shifting, insert intents), event search, description HTML to text and the time-zone catalogue. Tasks as iCalendar: a lossless component tree (`IcsComponentParser`, `IcsComponentWriter`, `IcsValues`) that writes back what it does not model byte for byte, `VTODO` resources and their upload checks (`VTodoResource`), firable `VALARM`s (`VAlarms`) and generated `VTIMEZONE`s (`VTimeZones`). Package `de.jeanlucmakiola.floret.ical`. Depends on kotlinx-datetime only. | GPL-3.0-or-later |
| `core-time` | Date/time helpers: `DayWindow` local-day windows, `isoWeekNumber` / `rowWeekNumber`, locale/zone-aware `Instant` formatting (`formatDate`, `formatTime`, `formatDateTime`, `formatDateTimeCompact`, optional 12/24-hour override, all-day values in UTC), `TimeBridge` (epoch millis ↔ `kotlin.time.Instant`). Package `de.jeanlucmakiola.floret.time`. No dependencies. | GPL-3.0-or-later |
| `core-reminders` | Reminder-lead plumbing: the lead-time unit model (`ReminderUnit`, `decomposeReminderMinutes`), leads counted from a target's start or end (`ReminderLead`), per-target overrides (`ReminderOverride`, `reminderLeadsFor`, `reminderOverrideFor`, `applyReminderOverride`) and their stored-format codec (`ReminderOverrideCodec`, separators configurable per app). Each app layers its own storage and labels on top. Package `de.jeanlucmakiola.floret.reminders`. No dependencies. | GPL-3.0-or-later |

`ical` is Android Calendula's `domain/` (commit `bc0bccb2`, MIT, same author), with
its tests; what is Android-only (backups, the provider's calendar row, contact
special dates, UI state) stayed behind. `IcsWriter` and `deriveIcsUid` default
to Calendula's PRODID and UID suffix, so Calendula's files stay byte-identical;
other apps pass their own.
The task half (`IcsComponent*`, `IcsValues`, `VTodoResource`, `VAlarms`,
`VTimeZones`) is Agendula's `domain/ical` and the generic part of its
`data/tasks/ical`, with their tests; mapping a `VTODO` onto a task stayed in the app.

`core-time` and `core-reminders` came from the design kits, which carried
identical copies under MIT; they keep their package names, so a kit can switch
its own module to a forwarder without any app changing an import. Until a kit
does, an app must not depend on both the kit's copy and this one: the classes
would be on the classpath twice. A forwarder has no sources, and it needs the
Java 17 target spelled out, or it takes the build JDK's version and consumers
on 17 or 21 fail to resolve it:

```kotlin
// <kit>/core-time/build.gradle.kts
plugins { `java-library` }
java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}
dependencies { api("de.jeanlucmakiola.floret.core:core-time") }
```

[dav4jvm]: https://github.com/bitfireAT/dav4jvm
[ez-vcard]: https://github.com/mangstadt/ez-vcard

## Using it

Add the repository as a git submodule and include its build:

```kotlin
// settings.gradle.kts
includeBuild("floret-core")
```

```kotlin
// build.gradle.kts of the consuming module
dependencies {
    implementation("de.jeanlucmakiola.floret.core:caldav")
    // Desktop / plain JVM only: Android ships org.xmlpull.v1 in the framework,
    // so :dav compiles against xpp3 but does not bring it along.
    runtimeOnly("org.ogce:xpp3:1.1.6")
}
```

Code that uses `dav`'s XML-level API itself (`XmlUtils`, property factories,
anything taking an `XmlPullParser` or `XmlSerializer`) needs those types at
compile time too: add `compileOnly("org.ogce:xpp3:1.1.6")` next to the runtime
dependency on the desktop, or on Android, where the framework provides them at
runtime, on its own.

The coordinates carry no version; the composite build substitutes the source
module. The group is `de.jeanlucmakiola.floret.core`, apart from the design
kits' `de.jeanlucmakiola.floret`, so a module can move here while a kit still
carries its own copy.

### Components

Every component-shaped call takes a `Set<CalendarComponent>`:
`CalendarComponent.EVENTS`, `TASKS`, `EVENTS_AND_TASKS` or any other set.

```kotlin
val discovery = CalDavDiscovery(client, CalendarComponent.EVENTS)
val collection = CalendarCollection(client, url, CalendarComponent.EVENTS_AND_TASKS)
admin.create(homeSet, "work", "Work", color, support, CalendarComponent.EVENTS)
```

### Certificate trust

By default a client trusts the platform's CAs, plus the leaf certificates the
user pinned (`ServerTrust(pinnedCertificates = …)`). An app with its own trust
decisions plugs them in through `TlsTrust` instead:

```kotlin
// One per account. The lambda answers "the user accepted this certificate".
fun tlsFor(pin: String?): TlsTrust =
    TlsTrust.of(myTrustManager(pin), verifiesHostname = pin == null) { accepted -> tlsFor(accepted) }

val trust = ServerTrust.custom(tlsFor(storedPin))
val client = CalDavHttp.authenticated(userAgent, user, password, origin, trust)
// After the user accepts a refused certificate, for either kind of trust:
val accepted = trust.withCertificate(certificate.fingerprint)
```

Either way, a refused certificate reaches the caller as an
`UntrustedCertificateException` (or `UntrustedHostException`) in the cause
chain, with the consumer's own exception kept as its cause, and discovery
reports it as `Outcome.UntrustedCertificate`. A plain `X509TrustManager` gets
the same JSSE checks (algorithm constraints included) it would get if the
consumer installed it directly.

### Mixed calendars

`CalendarCollection.list()` lists only the requested components, but
`changes()` cannot: a `sync-collection` REPORT has no component filter.
`fetch()` therefore sets resources of other components apart in
`FetchResult.otherComponents`; drop them rather than storing them.

### DNS

RFC 6764 SRV/TXT discovery goes through the `DnsResolver` interface; the
default `DnsResolver.None` skips it. Apps supply a resolver that follows the
platform's network and DNS settings.

## Building

```sh
./gradlew build
```

## Licence

floret-core is free software under the GNU General Public License, version 3
or later ([`LICENSE`](LICENSE)), with additional terms under its section 7:
keep the author attribution, mark and rename modified versions, and no
trademark rights to the Calendula, Agendula or floret names and logos. An
additional permission allows combining it with Google's proprietary Play
libraries. The full terms are in [`NOTICE`](NOTICE).

The files under `dav/` are dav4jvm's and stay under the MPL-2.0
([`dav/LICENSE`](dav/LICENSE)). Code from before the switch was released under
the Apache License, Version 2.0, and `core-time`, `core-reminders` and `ical`
earlier under the MIT License; `NOTICE` keeps their notices.
