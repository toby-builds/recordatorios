package de.jeanlucmakiola.floret.sync

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.ConcurrentHashMap

/** A [Mutex] per key: callers with the same key take turns, different keys do not wait on each other. */
internal class KeyedMutex<K : Any> {

    private val locks = ConcurrentHashMap<K, Mutex>()

    suspend fun <T> withLock(key: K, block: suspend () -> T): T =
        locks.computeIfAbsent(key) { Mutex() }.withLock { block() }
}
