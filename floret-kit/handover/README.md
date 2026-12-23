# handover

Moves settings between two editions of one app that are separate packages, for
example an internet edition `com.example.app` and an offline one
`com.example.app.offline`. The edition being set up reads the other's
`HandoverProvider`, which serves a `HandoverFormat` payload: the app's settings
backup as text plus the options of its placed widgets (`WidgetPreset`, typed
through `core-backup`'s `encodeValueMap`). Widgets can't move between apps, so
their options wait for the next widget of the same kind placed in the new
edition.

What goes into the payload, which widgets and keys, and what the onboarding
skips afterwards stay with the app. The step's layout is `components`'
`HandoverStep`.

## Wiring

The sibling's application id, per variant so debug pairs with debug:

```kotlin
androidComponents.onVariants { variant ->
    val base = android.defaultConfig.applicationId!!
    val suffix = android.buildTypes.getByName(variant.buildType!!).applicationIdSuffix.orEmpty()
    val sibling = if (variant.flavorName == "offline") base + suffix else "$base.offline$suffix"
    variant.manifestPlaceholders.put("siblingApplicationId", sibling)
    variant.buildConfigFields?.put(
        "SIBLING_APPLICATION_ID",
        com.android.build.api.variant.BuildConfigField("String", "\"$sibling\"", null),
    )
}
```

The manifest: each edition guards its provider with its own signature
permission and asks for the other's, so only an app signed with the same key
gets an answer. The provider also checks that the caller is the sibling.

```xml
<permission
    android:name="${applicationId}.permission.SETTINGS_HANDOVER"
    android:protectionLevel="signature" />
<uses-permission android:name="${siblingApplicationId}.permission.SETTINGS_HANDOVER" />

<queries>
    <package android:name="${siblingApplicationId}" />
</queries>

<application>
    <provider
        android:name=".handover.AppHandoverProvider"
        android:authorities="${applicationId}.handover"
        android:exported="true"
        android:permission="${applicationId}.permission.SETTINGS_HANDOVER" />
</application>
```

The code: a `HandoverFormat` with the app's own name, a `HandoverProvider`
subclass whose `export()` encodes the app's handover, and a `HandoverClient`
for the receiving side.

```kotlin
val format = HandoverFormat("app-handover")

class AppHandoverProvider : HandoverProvider() {
    override val siblingApplicationId = BuildConfig.SIBLING_APPLICATION_ID
    override suspend fun export() = format.encode(Handover(settingsBackup.export(), placedWidgetPresets()))
}

val client = HandoverClient(context, BuildConfig.SIBLING_APPLICATION_ID, format, io)
client.siblingLabel()                       // null when the other edition isn't installed
client.takeOver { handover -> settingsBackup.import(handover.settings) }
client.importFile(uri, maxBytes) { text -> settingsBackup.import(text) }
client.importDocument(uri, maxBytes) { bytes -> importZip(bytes) }   // a file that isn't text
```

`takeOver` ends in `Refused` when the keys differ (Play re-signs; an F-Droid
build next to a self-signed one) and `Unavailable` when the other edition
doesn't answer or its settings don't apply; either way the step falls back to
importing a settings file exported there.
