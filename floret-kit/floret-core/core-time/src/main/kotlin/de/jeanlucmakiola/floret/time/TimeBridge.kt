package de.jeanlucmakiola.floret.time

import kotlin.time.Instant

/** Epoch milliseconds (as stored by Android content providers) → [Instant]. */
fun Long.toKotlinInstantFromEpochMillis(): Instant = Instant.fromEpochMilliseconds(this)

/** [Instant] → epoch milliseconds, for writing back to a content provider. */
fun Instant.toEpochMillis(): Long = toEpochMilliseconds()
