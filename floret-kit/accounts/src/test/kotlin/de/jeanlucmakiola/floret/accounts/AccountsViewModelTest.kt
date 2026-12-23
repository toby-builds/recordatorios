package de.jeanlucmakiola.floret.accounts

import com.google.common.truth.Truth.assertThat
import de.jeanlucmakiola.caldav.CalendarComponent
import de.jeanlucmakiola.caldav.CollectionInfo
import de.jeanlucmakiola.caldav.ServerTrust
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AccountsViewModelTest {

    private val dispatcher = StandardTestDispatcher()
    private val backend = FakeBackend()

    @BeforeEach fun setUp() = Dispatchers.setMain(dispatcher)

    @AfterEach fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `a removal marks the row until it finishes, and runs once`() = runTest(dispatcher) {
        val vm = AccountsViewModel(backend)
        backgroundScope.launch { vm.accounts.collect {} }
        advanceUntilIdle()

        vm.remove(ACCOUNT, deleteLocalData = false)
        vm.remove(ACCOUNT, deleteLocalData = false)
        advanceUntilIdle()

        assertThat(vm.accounts.value!!.single().removing).isTrue()
        assertThat(backend.removed).containsExactly(ACCOUNT.id)

        backend.removal.complete(Unit)
        advanceUntilIdle()
        assertThat(vm.accounts.value!!.single().removing).isFalse()
    }

    @Test
    fun `a refused certificate offers signing in again`() {
        val row = AccountsViewModel.AccountRow(
            account = ACCOUNT.copy(lastSyncError = "javax.net.ssl.SSLHandshakeException: nope"),
            needsSignIn = false,
        )
        assertThat(row.offersSignIn).isTrue()
    }

    @Test
    fun `the picker ticks what syncs and asks before dropping it`() = runTest(dispatcher) {
        val vm = AccountsViewModel(backend)
        vm.openLists(ACCOUNT.id)
        advanceUntilIdle()

        val ready = vm.lists.value as AccountsViewModel.ListsState.Ready
        assertThat(ready.selected).containsExactly(WORK.url)
        assertThat(ready.dropping).isFalse()

        vm.toggleList(WORK.url)
        vm.toggleList(HOME.url)
        assertThat((vm.lists.value as AccountsViewModel.ListsState.Ready).dropping).isTrue()

        vm.saveLists(keepUnticked = true)
        advanceUntilIdle()
        assertThat(vm.lists.value).isNull()
        assertThat(backend.savedSelection).containsExactly(HOME.url)
    }

    @Test
    fun `a picker closed while loading stays closed`() = runTest(dispatcher) {
        val vm = AccountsViewModel(backend)
        vm.openLists(ACCOUNT.id)
        vm.closeLists()
        advanceUntilIdle()
        assertThat(vm.lists.value).isNull()
    }

    @Test
    fun `a backend that throws reads as a failed load`() = runTest(dispatcher) {
        backend.collectionsThrow = true
        val vm = AccountsViewModel(backend)
        vm.openLists(ACCOUNT.id)
        advanceUntilIdle()
        assertThat(vm.lists.value).isEqualTo(AccountsViewModel.ListsState.Failed(null))
    }

    private class FakeBackend : AccountsBackend {
        val accounts = MutableStateFlow(listOf(AccountStatus(ACCOUNT)))
        val removed = mutableListOf<Long>()
        val removal = CompletableDeferred<Unit>()
        var collectionsThrow = false
        var savedSelection: Set<HttpUrl>? = null

        override fun observeAccounts(): Flow<List<AccountStatus>> = accounts
        override fun observeSyncInterval(): Flow<Int> = flowOf(60)
        override val syncIntervalPresets = listOf(0, 60)
        override suspend fun setSyncInterval(minutes: Int) = Unit
        override fun syncNow(account: SyncedAccount) = Unit
        override suspend fun rename(accountId: Long, label: String) = Unit
        override fun observeTrust(accountId: Long): Flow<ServerTrust> = flowOf(ServerTrust.DEFAULT)
        override suspend fun dismissNotices(accountId: Long) = Unit
        override suspend fun retry(notice: SyncNotice) = Unit

        override suspend fun remove(account: SyncedAccount, deleteLocalData: Boolean) {
            removed += account.id
            removal.await()
        }

        override suspend fun collections(accountId: Long): RemoteCollections {
            check(!collectionsThrow) { "offline" }
            return RemoteCollections.Found(listOf(WORK, HOME), attached = setOf(WORK.url.toString()))
        }

        override suspend fun setSyncedCollections(
            accountId: Long,
            offered: List<CollectionInfo>,
            selected: Set<HttpUrl>,
            keepUnticked: Boolean,
        ) {
            savedSelection = selected
        }
    }

    private companion object {
        val ACCOUNT = SyncedAccount(id = 1, displayName = "me@cloud.example.com")
        val WORK = collection("work")
        val HOME = collection("home")

        fun collection(name: String) = CollectionInfo(
            url = "https://cloud.example.com/dav/$name/".toHttpUrl(),
            displayName = name,
            color = null,
            components = CalendarComponent.EVENTS,
            readOnly = false,
            isShared = false,
            supportsSyncCollection = true,
            maxResourceSize = null,
        )
    }
}
