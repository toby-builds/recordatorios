package de.jeanlucmakiola.agendula.data.tasks

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import org.junit.After
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * List order against a real external provider (#136). Skipped unless one is
 * installed and its permissions are granted.
 */
@RunWith(AndroidJUnit4::class)
class ExternalProviderListOrderTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val resolver = ProviderResolver(AndroidProviderEnvironment(context)).apply {
        storageMode = StorageMode.EXTERNAL
    }
    private val source = AndroidTasksDataSource(context, resolver)
    private val created = mutableListOf<Long>()

    @Before
    fun setUp() {
        val provider = resolver.resolve()
        assumeTrue("no external tasks provider, or not granted", provider != null && resolver.hasPermission(provider))
        listOf("Order A", "Order B", "Order C").forEach { created += source.createLocalList(it, 0) }
    }

    @After
    fun tearDown() = created.forEach { runCatching { source.deleteList(it) } }

    private fun ours() = source.taskLists().map { it.id }.filter { it in created }

    /** Waits until the provider has gone quiet, so a change seen afterwards is the test's own. */
    private fun settle() {
        var last = System.currentTimeMillis()
        val observer = source.registerObserver { last = System.currentTimeMillis() }
        while (System.currentTimeMillis() - last < 1_500) Thread.sleep(100)
        observer.close()
    }

    @Test
    fun aReorderIsKeptAndReported() {
        val (a, b, c) = created
        settle()
        val changed = CountDownLatch(1)
        val observer = source.registerObserver { changed.countDown() }

        source.reorderLists(listOf(c, a, b))

        assertThat(changed.await(5, TimeUnit.SECONDS)).isTrue()
        observer.close()
        assertThat(ours()).containsExactly(c, a, b).inOrder()
        assertThat(AndroidTasksDataSource(context, resolver).taskLists().map { it.id }.filter { it in created })
            .containsExactly(c, a, b).inOrder()
    }

    @Test
    fun aDeletedListLeavesNoPositionBehind() {
        val (a, b, c) = created
        source.reorderLists(listOf(c, a, b))

        source.deleteList(c)
        created -= c

        source.taskLists()
        assertThat(source.storedListOrder().keys).doesNotContain(c)
    }
}
