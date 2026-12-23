package de.jeanlucmakiola.floret.di

import javax.inject.Qualifier

/** The IO [kotlinx.coroutines.CoroutineDispatcher] — disk, network, content providers. */
@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class IoDispatcher

/** The CPU-bound default [kotlinx.coroutines.CoroutineDispatcher]. */
@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class DefaultDispatcher

/**
 * The process-lifetime [kotlinx.coroutines.CoroutineScope] — for work that outlives
 * any screen. Never cancelled, so nothing unbounded may be launched in it.
 */
@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class ApplicationScope
