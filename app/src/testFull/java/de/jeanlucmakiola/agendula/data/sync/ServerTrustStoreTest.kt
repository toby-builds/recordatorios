package de.jeanlucmakiola.agendula.data.sync

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import com.google.common.truth.Truth.assertThat
import de.jeanlucmakiola.caldav.ServerTrust
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

/** Per-account trust: pinned certificates and the plain-http opt-in. */
class ServerTrustStoreTest {

    @TempDir lateinit var directory: File

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)

    private val dataStore: DataStore<Preferences> by lazy {
        PreferenceDataStoreFactory.create(scope = scope) { File(directory, "trust.preferences_pb") }
    }

    private val store by lazy { ServerTrustStore(dataStore) }

    @AfterEach fun tearDown() = scope.cancel()

    @Test
    fun `an account nobody trusted anything for gets the platform's defaults`() = runTest {
        assertThat(store.get(1)).isEqualTo(ServerTrust.DEFAULT)
    }

    @Test
    fun `what is put comes back, per account`() = runTest {
        val trust = ServerTrust(pinnedCertificates = setOf("ab", "cd"), allowCleartext = true)
        store.put(1, trust)
        store.put(2, ServerTrust(pinnedCertificates = setOf("ef")))

        assertThat(store.get(1)).isEqualTo(trust)
        assertThat(store.get(2)).isEqualTo(ServerTrust(pinnedCertificates = setOf("ef")))
    }

    @Test
    fun `forgetting one account leaves another alone`() = runTest {
        store.put(1, ServerTrust(allowCleartext = true))
        store.put(2, ServerTrust(allowCleartext = true))
        store.forget(1)

        assertThat(store.get(1)).isEqualTo(ServerTrust.DEFAULT)
        assertThat(store.get(2).allowCleartext).isTrue()
    }
}
