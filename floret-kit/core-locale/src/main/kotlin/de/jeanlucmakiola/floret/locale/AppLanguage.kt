package de.jeanlucmakiola.floret.locale

import android.app.LocaleManager
import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import android.os.Build
import android.os.LocaleList
import androidx.annotation.XmlRes
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import org.xmlpull.v1.XmlPullParser
import java.util.Locale

private const val ANDROID_NS = "http://schemas.android.com/apk/res/android"

private const val MIRROR_PREFS = "floret_app_language"
private const val MIRROR_TAG = "tag"

/**
 * Per-app language via AppCompatDelegate, driven by an app's
 * res/xml/locales_config.xml.
 *
 * That file is the single source of truth for which languages an app ships:
 * dropping in a values-<tag> translation and adding a matching `<locale>` entry
 * makes the language show up here and in the system per-app-language settings,
 * with no other code change. The system-default choice is represented as `null`.
 *
 * On API 33+ this talks to the platform [LocaleManager] directly. AppCompat's
 * `setApplicationLocales` only reaches it through a live `AppCompatActivity`, so
 * from a plain `ComponentActivity` it silently did nothing. Below 33 it falls back
 * to the appcompat backport (manifest `autoStoreLocales` service), which only
 * applies to AppCompat activities. Setting a locale recreates the activity, which
 * re-reads the current value for the picker.
 *
 * Below 33 the choice is also mirrored into the app's own preferences, since
 * AppCompat only loads its stored value once an AppCompat activity starts; a
 * process woken for a widget or a notification reads the mirror instead, and
 * draws in that language through [localized] and [applyDefault].
 */
object AppLanguage {

    /**
     * The BCP-47 tags the app ships translations for, in declaration order, as
     * listed in [localesConfig] (the app's `res/xml/locales_config.xml`). Returns
     * whatever could be parsed; a missing or malformed config yields an empty
     * list (the picker then offers only the system-default entry rather than
     * crashing).
     */
    fun supportedTags(context: Context, @XmlRes localesConfig: Int): List<String> {
        val tags = mutableListOf<String>()
        val parser = context.resources.getXml(localesConfig)
        try {
            var event = parser.eventType
            while (event != XmlPullParser.END_DOCUMENT) {
                if (event == XmlPullParser.START_TAG && parser.name == "locale") {
                    parser.getAttributeValue(ANDROID_NS, "name")?.let(tags::add)
                }
                event = parser.next()
            }
        } catch (_: Exception) {
            // Fall back to whatever was parsed before the failure.
        } finally {
            parser.close()
        }
        return tags
    }

    /** The applied app language as a BCP-47 tag, or `null` when following the system. */
    fun currentTag(context: Context): String? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val locales = context.getSystemService(LocaleManager::class.java).applicationLocales
            return if (locales.isEmpty) null else locales[0].toLanguageTag()
        }
        @Suppress("DEPRECATION")
        return currentTag() ?: mirror(context).getString(MIRROR_TAG, null)
    }

    /**
     * Below API 33, copies AppCompat's loaded choice into the mirror, for a
     * language picked before the mirror existed. Call from an AppCompat
     * activity once its delegate has loaded the stored value (e.g. `onResume`).
     */
    fun syncMirror(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) return
        @Suppress("DEPRECATION")
        val tag = currentTag() ?: return
        if (mirror(context).getString(MIRROR_TAG, null) != tag) writeMirror(context, tag)
    }

    /** The locales the app draws in for [tag]: that language, or the system's when it's `null`. */
    fun localesOf(tag: String?): LocaleList =
        if (tag == null) Resources.getSystem().configuration.locales else LocaleList.forLanguageTags(tag)

    /**
     * [context] with its resources in the app language [tag], for drawing
     * outside an activity: below API 33 nothing else applies it there, and on
     * 33+ it holds before the platform's own configuration change lands.
     */
    fun localized(context: Context, tag: String? = currentTag(context)): Context {
        val locales = localesOf(tag)
        if (context.resources.configuration.locales == locales) return context
        val config = Configuration(context.resources.configuration).apply { setLocales(locales) }
        return context.createConfigurationContext(config)
    }

    /** Makes the app language [tag] the process's default locale, for formatting outside an activity. */
    fun applyDefault(context: Context, tag: String? = currentTag(context)) {
        val locales = localesOf(tag)
        if (LocaleList.getDefault() != locales) LocaleList.setDefault(locales)
    }

    @Deprecated("No-op on API 33+ without an AppCompatActivity", ReplaceWith("currentTag(context)"))
    fun currentTag(): String? {
        val locales = AppCompatDelegate.getApplicationLocales()
        return if (locales.isEmpty) null else locales[0]?.toLanguageTag()
    }

    /**
     * The applied app language as one of [supported], or `null` when following
     * the system.
     *
     * Prefer this over [currentTag] whenever the result is compared against
     * [supportedTags]: the platform store re-parses the applied locale through
     * ICU and fills in the implied script, so a "zh-CN" choice reads back as
     * "zh-Hans-CN" and no longer string-matches the tag the picker offers.
     */
    fun currentTag(context: Context, supported: List<String>): String? =
        resolveTag(currentTag(context), supported)

    @Deprecated("No-op on API 33+ without an AppCompatActivity", ReplaceWith("currentTag(context, supported)"))
    @Suppress("DEPRECATION")
    fun currentTag(supported: List<String>): String? = resolveTag(currentTag(), supported)

    /**
     * Maps [tag] onto the entry of [supported] naming the same language, or
     * returns it unchanged when nothing matches. Matching widens in steps —
     * exact tag, then language plus region, then language alone — so a more
     * specific entry always wins over a looser one.
     */
    fun resolveTag(tag: String?, supported: List<String>): String? {
        if (tag == null) return null
        val locale = Locale.forLanguageTag(tag)
        return supported.firstOrNull { it == tag }
            ?: supported.firstOrNull {
                val other = Locale.forLanguageTag(it)
                other.language == locale.language && other.country == locale.country
            }
            ?: supported.firstOrNull { Locale.forLanguageTag(it).language == locale.language }
            ?: tag
    }

    /** Apply a BCP-47 tag, or `null` to follow the system languages. */
    fun apply(context: Context, tag: String?) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.getSystemService(LocaleManager::class.java).applicationLocales =
                LocaleList.forLanguageTags(tag.orEmpty())
            return
        }
        writeMirror(context, tag)
        @Suppress("DEPRECATION")
        apply(tag)
    }

    private fun mirror(context: Context) =
        context.applicationContext.getSharedPreferences(MIRROR_PREFS, Context.MODE_PRIVATE)

    private fun writeMirror(context: Context, tag: String?) {
        mirror(context).edit().apply { if (tag == null) remove(MIRROR_TAG) else putString(MIRROR_TAG, tag) }.apply()
    }

    @Deprecated("No-op on API 33+ without an AppCompatActivity", ReplaceWith("apply(context, tag)"))
    fun apply(tag: String?) {
        val locales = if (tag == null) {
            LocaleListCompat.getEmptyLocaleList()
        } else {
            LocaleListCompat.forLanguageTags(tag)
        }
        AppCompatDelegate.setApplicationLocales(locales)
    }

    /**
     * The autonym for a tag — the language's own name in its own script, e.g.
     * "Deutsch", "English", "Français" — so users find their language regardless
     * of the current UI language. Capitalised per the language's own rules.
     */
    fun displayName(tag: String): String {
        val locale = Locale.forLanguageTag(tag)
        return locale.getDisplayName(locale).capitalizeStart(locale)
    }
}
