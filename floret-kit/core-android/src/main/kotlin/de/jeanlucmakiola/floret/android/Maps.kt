package de.jeanlucmakiola.floret.android

import android.content.Context
import android.content.Intent
import android.net.Uri

/**
 * Ways to show [query] on a map, best first: a `geo:` search for an installed
 * maps app, then a web maps search for a browser.
 */
fun mapsSearchIntents(query: String): List<Intent> {
    val encoded = Uri.encode(query)
    return listOf(
        Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=$encoded")),
        Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/maps/search/?api=1&query=$encoded"))
            .addCategory(Intent.CATEGORY_BROWSABLE),
    )
}

/**
 * The first of [mapsSearchIntents] an installed app can open, or null.
 * core-android's manifest declares the `<queries>` this needs on Android 11+.
 */
fun Context.resolvableMapsSearchIntent(query: String): Intent? =
    mapsSearchIntents(query).firstOrNull { it.resolveActivity(packageManager) != null }
