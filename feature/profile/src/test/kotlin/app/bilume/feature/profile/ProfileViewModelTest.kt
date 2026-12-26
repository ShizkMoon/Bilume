package app.bilume.feature.profile

import app.bilume.core.auth.AuthState
import app.bilume.core.common.AppError
import app.bilume.core.common.AppResult
import app.bilume.core.model.FavoriteFolder
import app.bilume.core.model.HistoryItem
import app.bilume.core.model.UserSummary
import app.bilume.core.model.WatchLaterItem
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class ProfileViewModelTest {
    private val events = mutableListOf<String>()
    private lateinit var dispatcher: TestDispatcher
    private lateinit var auth: FakeProfileAuthRepository
    private lateinit var user: FakeProfileUserRepository
    private lateinit var library: FakeProfileLibraryRepository

    @Before
    fun setUp() {
        dispatcher = StandardTestDispatcher()
        Dispatchers.setMain(dispatcher)
        events.clear()
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun createLoggedIn(
        summary: UserSummary = sampleUser(),
        profile: ProfileSummary = ProfileSummary(summary, following = 128, coins = null),
        offline: ProfileOfflineRepository? = null,
        configureLibrary: FakeProfileLibraryRepository.() -> Unit = {},
    ): ProfileViewModel {
        auth = FakeProfileAuthRepository(
            initialState = AuthState.LoggedIn(summary.mid, summary.name, summary.avatarUrl),
            events = events,
        )
        user = FakeProfileUserRepository().apply { profileResult = AppResult.Success(profile) }
        library = FakeProfileLibraryRepository(events).apply(configureLibrary)
        return ProfileViewModel(auth, user, library, offline)
    }

    // ---- 访客与登录恢复 ----

    @Test
    fun guestPageDoesNotRequestUserData() = runTest(dispatcher) {
        auth = FakeProfileAuthRepository(AuthState.Guest, events)
        user = FakeProfileUserRepository()
        library = FakeProfileLibraryRepository(events)

        val viewModel = ProfileViewModel(auth, user, library)
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertIs<ProfileAccount.Guest>(state.account)
        assertFalse(state.history.loading)
        assertFalse(state.toView.loading)
        assertFalse(state.favFolders.loading)
        assertTrue(state.history.items.isEmpty())
        assertTrue(state.toView.items.isEmpty())
        assertTrue(state.favFolders.items.isEmpty())
        assertTrue(user.profileCalls.isEmpty())
        assertTrue(library.calls.isEmpty())
        assertEquals(0, auth.restoreCalls)
    }

    @Test
    fun unknownSessionRestoresToGuestOnFailure() = runTest(dispatcher) {
        auth = FakeProfileAuthRepository(AuthState.Unknown, events).apply {
            restoreError = IllegalStateException("restore failed")
        }
        user = FakeProfileUserRepository()
        library = FakeProfileLibraryRepository(events)

        val viewModel = ProfileViewModel(auth, user, library)
        runCurrent()
        assertEquals(1, auth.restoreCalls)

        advanceUntilIdle()

        assertIs<ProfileAccount.Guest>(viewModel.uiState.value.account)
        assertTrue(user.profileCalls.isEmpty())
    }

    @Test
    fun unknownSessionRestoresToLoggedInAndLoadsEverything() = runTest(dispatcher) {
        val summary = sampleUser()
        auth = FakeProfileAuthRepository(AuthState.Unknown, events).apply {
            restoreAction = { state.value = AuthState.LoggedIn(summary.mid, summary.name, summary.avatarUrl) }
        }
        user = FakeProfileUserRepository().apply {
            profileResult = AppResult.Success(ProfileSummary(summary, following = 12))
        }
        library = FakeProfileLibraryRepository(events)

        val viewModel = ProfileViewModel(auth, user, library)
        advanceUntilIdle()

        val account = assertIs<ProfileAccount.LoggedIn>(viewModel.uiState.value.account)
        assertEquals(summary.mid, account.mid)
        assertEquals(12, account.profile?.following)
        assertEquals(listOf(summary.mid), user.profileCalls)
        assertEquals(
            listOf("syncHistory", "syncWatchLater", "syncFavoriteFolders:${summary.mid}"),
            library.calls,
        )
    }

    // ---- 身份区 ----

    @Test
    fun profileShowsLoadingUntilRequestCompletesWithoutBlockingShelves() = runTest(dispatcher) {
        val gate = CompletableDeferred<Unit>()
        val viewModel = createLoggedIn(configureLibrary = {
            historyFlow.value = listOf(sampleHistory("BV1"))
        })
        user.profileGate = gate

        runCurrent()

        val loadingAccount = assertIs<ProfileAccount.LoggedIn>(viewModel.uiState.value.account)
        assertTrue(loadingAccount.isLoadingProfile)
        assertNull(loadingAccount.profile)
        // 身份资料未返回时，历史货架已完成同步并展示数据。
        val history = viewModel.uiState.value.history
        assertFalse(history.loading)
        assertNull(history.error)
        assertEquals(listOf("BV1"), history.items.map { it.bvid })

        gate.complete(Unit)
        advanceUntilIdle()

        val loaded = assertIs<ProfileAccount.LoggedIn>(viewModel.uiState.value.account)
        assertFalse(loaded.isLoadingProfile)
        assertEquals(128, loaded.profile?.following)
        assertNull(loaded.profileError)
    }

    @Test
    fun profileFailureShowsErrorAndRetryReloads() = runTest(dispatcher) {
        val summary = sampleUser()
        val viewModel = createLoggedIn(summary = summary)
        user.profileError = IllegalStateException("profile boom")
        advanceUntilIdle()

        val failed = assertIs<ProfileAccount.LoggedIn>(viewModel.uiState.value.account)
        assertFalse(failed.isLoadingProfile)
        assertNull(failed.profile)
        val error = assertNotNull(failed.profileError)
        assertTrue(error.description.isNotBlank())

        user.profileError = null
        user.profileResult = AppResult.Success(ProfileSummary(summary, following = 7))
        viewModel.onRetryProfile()
        advanceUntilIdle()

        val retried = assertIs<ProfileAccount.LoggedIn>(viewModel.uiState.value.account)
        assertNull(retried.profileError)
        assertEquals(7, retried.profile?.following)
        assertEquals(2, user.profileCalls.size)
    }

    // ---- 货架独立加载与重试 ----

    @Test
    fun shelvesLoadIndependentlyAndOneFailureDoesNotBlockOthers() = runTest(dispatcher) {
        val viewModel = createLoggedIn(configureLibrary = {
            historyFlow.value = listOf(sampleHistory("BV1"))
            foldersFlow.value = listOf(FavoriteFolder(mediaId = "9", title = "默认收藏夹", count = 3))
            syncWatchLaterResult = AppResult.Failure(AppError.Http(500))
        })
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertFalse(state.history.loading)
        assertNull(state.history.error)
        assertEquals(listOf("BV1"), state.history.items.map { it.bvid })
        assertFalse(state.favFolders.loading)
        assertNull(state.favFolders.error)
        assertEquals(listOf("9"), state.favFolders.items.map { it.mediaId })
        assertEquals(3, state.favFolders.items.single().count)

        assertFalse(state.toView.loading)
        assertNotNull(state.toView.error)
        assertTrue(state.toView.items.isEmpty())

        library.syncWatchLaterResult = AppResult.Success(listOf(sampleWatchLater("BV2")))
        viewModel.onRetryWatchLater()
        advanceUntilIdle()

        val retried = viewModel.uiState.value.toView
        assertFalse(retried.loading)
        assertNull(retried.error)
        assertEquals(listOf("BV2"), retried.items.map { it.bvid })
    }

    @Test
    fun syncFailureKeepsCachedItemsAndShowsErrorUntilRetry() = runTest(dispatcher) {
        val viewModel = createLoggedIn(configureLibrary = {
            historyFlow.value = listOf(sampleHistory("BV1"), sampleHistory("BV2"))
            syncHistoryResult = AppResult.Failure(AppError.Http(500))
        })
        advanceUntilIdle()

        val failed = viewModel.uiState.value.history
        assertFalse(failed.loading)
        assertNotNull(failed.error)
        assertEquals(listOf("BV1", "BV2"), failed.items.map { it.bvid })

        library.syncHistoryResult = AppResult.Success(listOf(sampleHistory("BV3")))
        viewModel.onRetryHistory()
        advanceUntilIdle()

        val retried = viewModel.uiState.value.history
        assertFalse(retried.loading)
        assertNull(retried.error)
        assertEquals(listOf("BV3"), retried.items.map { it.bvid })
    }

    @Test
    fun historyFlowErrorShowsErrorAndRetryRestartsObserver() = runTest(dispatcher) {
        val viewModel = createLoggedIn(configureLibrary = {
            historyFlowError = IllegalStateException("db error")
        })
        advanceUntilIdle()

        val failed = viewModel.uiState.value.history
        assertFalse(failed.loading)
        assertNotNull(failed.error)
        assertTrue(failed.items.isEmpty())

        library.historyFlowError = null
        library.historyFlow.value = listOf(sampleHistory("BV9"))
        viewModel.onRetryHistory()
        advanceUntilIdle()

        val recovered = viewModel.uiState.value.history
        assertFalse(recovered.loading)
        assertNull(recovered.error)
        assertEquals(listOf("BV9"), recovered.items.map { it.bvid })
    }

    @Test
    fun shelfStaysLoadingWhileSyncGateIsPending() = runTest(dispatcher) {
        val gate = CompletableDeferred<Unit>()
        val viewModel = createLoggedIn(configureLibrary = {
            historySyncGate = gate
        })
        runCurrent()

        assertTrue(viewModel.uiState.value.history.loading)
        assertNull(viewModel.uiState.value.history.error)

        gate.complete(Unit)
        advanceUntilIdle()

        assertFalse(viewModel.uiState.value.history.loading)
        assertNull(viewModel.uiState.value.history.error)
    }

    @Test
    fun shelvesTakeAtMostTenItemsFromFlow() = runTest(dispatcher) {
        val viewModel = createLoggedIn(configureLibrary = {
            historyFlow.value = (1..15).map { sampleHistory("BV$it") }
            watchLaterFlow.value = (1..15).map { sampleWatchLater("BV$it") }
            foldersFlow.value = (1..15).map { FavoriteFolder(mediaId = "$it", title = "夹 $it") }
        })
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals(SHELF_MAX_COUNT, state.history.items.size)
        assertEquals(SHELF_MAX_COUNT, state.toView.items.size)
        assertEquals(SHELF_MAX_COUNT, state.favFolders.items.size)
        assertEquals((1..10).map { "BV$it" }, state.history.items.map { it.bvid })
    }

    @Test
    fun refreshReloadsProfileAndAllThreeShelves() = runTest(dispatcher) {
        val viewModel = createLoggedIn()
        advanceUntilIdle()

        assertEquals(1, user.profileCalls.size)
        assertEquals(3, library.calls.size)

        library.historyFlow.value = listOf(sampleHistory("BV-new"))
        library.watchLaterFlow.value = listOf(sampleWatchLater("BV-watch"))
        library.foldersFlow.value = listOf(FavoriteFolder(mediaId = "5", title = "新夹"))
        viewModel.onRefresh()
        advanceUntilIdle()

        assertEquals(2, user.profileCalls.size)
        assertEquals(2, library.calls.count { it == "syncHistory" })
        assertEquals(2, library.calls.count { it == "syncWatchLater" })
        assertEquals(2, library.calls.count { it.startsWith("syncFavoriteFolders:") })

        val state = viewModel.uiState.value
        assertEquals(listOf("BV-new"), state.history.items.map { it.bvid })
        assertEquals(listOf("BV-watch"), state.toView.items.map { it.bvid })
        assertEquals(listOf("5"), state.favFolders.items.map { it.mediaId })
    }

    @Test
    fun refreshClearsShelfErrorAndShowsRefreshingWhileItemsExist() = runTest(dispatcher) {
        val viewModel = createLoggedIn(configureLibrary = {
            historyFlow.value = listOf(sampleHistory("BV1"))
            syncHistoryResult = AppResult.Failure(AppError.Http(500))
        })
        advanceUntilIdle()
        assertNotNull(viewModel.uiState.value.history.error)

        val gate = CompletableDeferred<Unit>()
        library.historySyncGate = gate
        library.syncHistoryResult = null
        viewModel.onRefresh()
        runCurrent()

        val refreshing = viewModel.uiState.value
        assertTrue(refreshing.history.loading)
        assertNull(refreshing.history.error)
        assertTrue(profileHeaderRefreshing(refreshing))

        gate.complete(Unit)
        advanceUntilIdle()

        assertFalse(profileHeaderRefreshing(viewModel.uiState.value))
        assertNull(viewModel.uiState.value.history.error)
    }

    // ---- 登录切换与失效 ----

    @Test
    fun switchingAccountResetsShelvesAndReloadsNewUser() = runTest(dispatcher) {
        val first = sampleUser(mid = 1001L, name = "甲")
        val second = sampleUser(mid = 2002L, name = "乙")
        val viewModel = createLoggedIn(summary = first, configureLibrary = {
            historyFlow.value = listOf(sampleHistory("BV-old"))
        })
        advanceUntilIdle()
        assertEquals(listOf("BV-old"), viewModel.uiState.value.history.items.map { it.bvid })

        val profileGate = CompletableDeferred<Unit>()
        val syncGate = CompletableDeferred<Unit>()
        user.profileGate = profileGate
        library.historySyncGate = syncGate
        library.historyFlow.value = emptyList()
        user.profileResult = AppResult.Success(ProfileSummary(second, following = 3))
        auth.emit(AuthState.LoggedIn(second.mid, second.name, second.avatarUrl))
        runCurrent()

        val switched = viewModel.uiState.value
        val account = assertIs<ProfileAccount.LoggedIn>(switched.account)
        assertEquals(second.mid, account.mid)
        assertTrue(account.isLoadingProfile)
        assertNull(account.profile)
        assertTrue(switched.history.loading)
        assertTrue(switched.history.items.isEmpty())
        assertTrue(switched.toView.items.isEmpty())
        assertTrue(switched.favFolders.items.isEmpty())

        profileGate.complete(Unit)
        syncGate.complete(Unit)
        advanceUntilIdle()

        val loaded = assertIs<ProfileAccount.LoggedIn>(viewModel.uiState.value.account)
        assertEquals(3, loaded.profile?.following)
        assertEquals(listOf(1001L, 2002L), user.profileCalls)
    }

    @Test
    fun sameAccountAuthUpdateKeepsLoadedProfileAndShelves() = runTest(dispatcher) {
        val summary = sampleUser()
        val viewModel = createLoggedIn(summary = summary, configureLibrary = {
            historyFlow.value = listOf(sampleHistory("BV1"))
        })
        advanceUntilIdle()

        auth.emit(AuthState.LoggedIn(summary.mid, "新昵称", "https://example.com/avatar.jpg"))
        advanceUntilIdle()

        val account = assertIs<ProfileAccount.LoggedIn>(viewModel.uiState.value.account)
        assertEquals("新昵称", account.uname)
        assertEquals("https://example.com/avatar.jpg", account.avatarUrl)
        assertEquals(128, account.profile?.following)
        assertEquals(listOf("BV1"), viewModel.uiState.value.history.items.map { it.bvid })
        assertEquals(1, user.profileCalls.size)
        assertEquals(3, library.calls.size)
    }

    @Test
    fun guestAuthResetsShelvesAndAccount() = runTest(dispatcher) {
        val viewModel = createLoggedIn(configureLibrary = {
            historyFlow.value = listOf(sampleHistory("BV1"))
        })
        advanceUntilIdle()

        auth.state.value = AuthState.Guest
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertIs<ProfileAccount.Guest>(state.account)
        assertFalse(state.history.loading)
        assertTrue(state.history.items.isEmpty())
        assertTrue(state.toView.items.isEmpty())
        assertTrue(state.favFolders.items.isEmpty())
    }

    @Test
    fun unauthorizedProfileFailureDelegatesToAuthRepository() = runTest(dispatcher) {
        val viewModel = createLoggedIn()
        auth.handleAuthErrorResult = true
        user.profileResult = AppResult.Failure(AppError.Http(401))
        advanceUntilIdle()

        assertEquals(1, auth.handledAuthErrors.size)
        assertTrue(auth.events.contains("handleAuthError"))
        assertIs<ProfileAccount.Guest>(viewModel.uiState.value.account)
    }

    @Test
    fun unauthorizedShelfFailureDelegatesToAuthRepository() = runTest(dispatcher) {
        val viewModel = createLoggedIn(configureLibrary = {
            syncHistoryResult = AppResult.Failure(
                AppError.Api(code = 401, message = "未登录", kind = app.bilume.core.common.ApiErrorKind.Unauthorized),
            )
        })
        auth.handleAuthErrorResult = true
        advanceUntilIdle()

        assertEquals(1, auth.handledAuthErrors.size)
        assertIs<ProfileAccount.Guest>(viewModel.uiState.value.account)
    }

    @Test
    fun nonAuthShelfFailureDoesNotCallAuthRepository() = runTest(dispatcher) {
        val viewModel = createLoggedIn(configureLibrary = {
            syncHistoryResult = AppResult.Failure(AppError.NetworkUnavailable)
        })
        advanceUntilIdle()

        assertTrue(auth.handledAuthErrors.isEmpty())
        assertIs<ProfileAccount.LoggedIn>(viewModel.uiState.value.account)
        assertNotNull(viewModel.uiState.value.history.error)
    }

    // ---- 离线货架 ----

    @Test
    fun offlineRepositoryFeedsItemsAfterInitialRefresh() = runTest(dispatcher) {
        val offline = FakeProfileOfflineRepository().apply {
            usedBytesValue = 12L * 1024L * 1024L + 512L * 1024L
            refreshItems = listOf(sampleOffline("off-1", "BV1"), sampleOffline("off-2", "BV2"))
        }

        val viewModel = createLoggedIn(offline = offline)
        advanceUntilIdle()

        assertEquals(1, offline.refreshCalls)
        val state = viewModel.uiState.value
        assertEquals(listOf("off-1", "off-2"), state.offline.map { it.id })
        assertEquals(12L * 1024L * 1024L + 512L * 1024L, state.offlineUsedBytes)
        assertFalse(state.offlineLoading)

        offline.usedBytesValue = 25L * 1024L * 1024L
        offline.refreshItems = listOf(sampleOffline("off-3", "BV3"))
        viewModel.onRefresh()
        advanceUntilIdle()

        assertEquals(2, offline.refreshCalls)
        val updated = viewModel.uiState.value
        assertEquals(listOf("off-3"), updated.offline.map { it.id })
        assertEquals(25L * 1024L * 1024L, updated.offlineUsedBytes)
    }

    @Test
    fun offlineRefreshFailureDoesNotBlockShelfOrLaterRetry() = runTest(dispatcher) {
        val offline = FakeProfileOfflineRepository().apply {
            refreshError = IllegalStateException("refresh failed")
        }

        val viewModel = createLoggedIn(offline = offline)
        advanceUntilIdle()

        assertEquals(1, offline.refreshCalls)
        assertTrue(viewModel.uiState.value.offline.isEmpty())
        assertFalse(viewModel.uiState.value.offlineLoading)

        offline.refreshError = null
        offline.refreshItems = listOf(sampleOffline("off-1", "BV1"))
        viewModel.onRefresh()
        advanceUntilIdle()

        assertEquals(2, offline.refreshCalls)
        assertEquals(listOf("off-1"), viewModel.uiState.value.offline.map { it.id })
    }

    @Test
    fun offlineLoadingStateTracksRepositoryDuringRefresh() = runTest(dispatcher) {
        val offline = FakeProfileOfflineRepository().apply {
            loadingFlow.value = true
        }
        val viewModel = createLoggedIn(offline = offline)
        advanceUntilIdle()

        assertTrue(viewModel.uiState.value.offlineLoading)
        assertTrue(viewModel.uiState.value.offline.isEmpty())

        offline.refreshItems = listOf(sampleOffline("off-1", "BV1"))
        offline.loadingFlow.value = false
        viewModel.onRefresh()
        advanceUntilIdle()

        assertFalse(viewModel.uiState.value.offlineLoading)
        assertEquals(listOf("off-1"), viewModel.uiState.value.offline.map { it.id })
    }

    @Test
    fun offlineUsageUpdatesWhenUnfinishedDownloadSizeChanges() = runTest(dispatcher) {
        val completed = sampleOffline("off-1", "BV1")
        val offline = FakeProfileOfflineRepository().apply {
            usedBytesValue = 4096L
            refreshItems = listOf(completed)
        }
        val viewModel = createLoggedIn(offline = offline)
        advanceUntilIdle()
        assertEquals(4096L, viewModel.uiState.value.offlineUsedBytes)

        offline.usedBytesFlow.value = 8192L
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals(8192L, state.offlineUsedBytes)
        assertEquals(listOf("off-1"), state.offline.map { it.id })
    }

    @Test
    fun onRefreshRefreshesUsageEvenWhenCompletedListIsUnchanged() = runTest(dispatcher) {
        val item = sampleOffline("off-1", "BV1")
        val offline = FakeProfileOfflineRepository().apply {
            usedBytesValue = 4096L
            refreshItems = listOf(item)
        }
        val viewModel = createLoggedIn(offline = offline)
        advanceUntilIdle()
        assertEquals(4096L, viewModel.uiState.value.offlineUsedBytes)

        offline.usedBytesValue = 8192L
        viewModel.onRefresh()
        advanceUntilIdle()

        assertEquals(2, offline.refreshCalls)
        val state = viewModel.uiState.value
        assertEquals(8192L, state.offlineUsedBytes)
        assertEquals(listOf("off-1"), state.offline.map { it.id })
    }

    @Test
    fun offlineWithoutRepositoryStaysEmptyAndDoesNotCrash() = runTest(dispatcher) {
        val viewModel = createLoggedIn()
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertTrue(state.offline.isEmpty())
        assertEquals(0L, state.offlineUsedBytes)
    }

    @Test
    fun offlineUsedBytesFailureFallsBackToZeroAndKeepsItems() = runTest(dispatcher) {
        val offline = FakeProfileOfflineRepository(
            itemsFlow = kotlinx.coroutines.flow.MutableStateFlow(listOf(sampleOffline("off-1", "BV1"))),
        ).apply {
            usedBytesError = IllegalStateException("usage failed")
        }

        val viewModel = createLoggedIn(offline = offline)
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals(listOf("off-1"), state.offline.map { it.id })
        assertEquals(0L, state.offlineUsedBytes)
    }

    private fun sampleUser(mid: Long = 1001L, name: String = "测试用户"): UserSummary = UserSummary(
        mid = mid,
        name = name,
        avatarUrl = "",
        level = 5,
        isVip = true,
        vipLabel = "年度大会员",
        sign = "一句话签名",
    )

    private fun sampleHistory(bvid: String, title: String = "视频 $bvid"): HistoryItem = HistoryItem(
        bvid = bvid,
        cid = 1L,
        title = title,
        coverUrl = "",
        upName = "UP",
        progressMs = 10_000L,
        durationMs = 60_000L,
        updatedAtSec = 1L,
    )

    private fun sampleWatchLater(bvid: String, title: String = "稍后看 $bvid"): WatchLaterItem = WatchLaterItem(
        bvid = bvid,
        title = title,
        coverUrl = "",
        upName = "UP",
        progressMs = 0L,
        durationMs = 60_000L,
        addedAtSec = 1L,
    )

    private fun sampleOffline(id: String, bvid: String): ProfileOfflineItem = ProfileOfflineItem(
        id = id,
        bvid = bvid,
        cid = 10L,
        page = 1,
        title = "离线 $bvid",
        coverUrl = "",
        upName = "UP",
        pageTitle = "P1",
        durationMs = 60_000L,
        downloadedBytes = 1024L * 1024L,
        createdAtMs = 1L,
    )
}
