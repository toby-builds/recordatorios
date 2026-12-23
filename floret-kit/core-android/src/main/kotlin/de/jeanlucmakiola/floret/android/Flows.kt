package de.jeanlucmakiola.floret.android

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn

/**
 * `stateIn(scope, WhileSubscribed(stopTimeoutMillis), initialValue)` — the
 * ViewModel idiom: upstream runs while the UI collects and survives a
 * configuration change inside the timeout.
 */
fun <T> Flow<T>.stateWhileSubscribed(
    scope: CoroutineScope,
    initialValue: T,
    stopTimeoutMillis: Long = 5_000L,
): StateFlow<T> = stateIn(scope, SharingStarted.WhileSubscribed(stopTimeoutMillis), initialValue)
