package de.jeanlucmakiola.floret.di

import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import kotlin.coroutines.ContinuationInterceptor

/** What the Hilt module hands out, checked by calling the provider functions directly. */
class CoroutinesModuleTest {

    @Test
    fun `ioDispatcher provides the IO dispatcher`() {
        val dispatcher = CoroutinesModule.ioDispatcher()

        assertThat(dispatcher).isSameInstanceAs(Dispatchers.IO)
    }

    @Test
    fun `defaultDispatcher provides the Default dispatcher`() {
        val dispatcher = CoroutinesModule.defaultDispatcher()

        assertThat(dispatcher).isSameInstanceAs(Dispatchers.Default)
    }

    @Test
    fun `the application scope runs on the dispatcher it was given`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)

        val scope = CoroutinesModule.applicationScope(dispatcher)

        assertThat(scope.coroutineContext[ContinuationInterceptor]).isSameInstanceAs(dispatcher)
    }

    @Test
    fun `a failing child does not take down its sibling`() = runTest {
        val scope = CoroutinesModule.applicationScope(UnconfinedTestDispatcher(testScheduler))
        val swallow = CoroutineExceptionHandler { _, _ -> }
        var siblingCompleted = false

        scope.launch(swallow) { error("boom") }
        scope.launch { siblingCompleted = true }

        assertThat(siblingCompleted && scope.isActive).isTrue()
    }

    @Test
    fun `the application scope is handed out live`() {
        val scope = CoroutinesModule.applicationScope(Dispatchers.Unconfined)

        val job = scope.coroutineContext[Job]

        assertThat(job?.isActive).isTrue()
    }
}
