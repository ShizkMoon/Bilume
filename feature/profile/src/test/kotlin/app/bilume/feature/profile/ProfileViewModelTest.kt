package app.bilume.feature.profile

import app.bilume.core.auth.AuthState
import app.bilume.core.common.ApiErrorKind
import app.bilume.core.common.AppError
import app.bilume.core.common.AppResult
import app.bilume.core.model.FavoriteFolder
import app.bilume.core.model.FavoriteItem
import app.bilume.core.model.HistoryItem
import app.bilume.core.model.UserSummary
import app.bilume.core.model.WatchLaterItem
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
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

    private fun createViewModel(): ProfileViewModel =
        ProfileViewModel(auth, user, library)

    private fun createLoggedIn(
        summary: UserSummary = sampleUser(),
        configureLibrary: FakeProfileLibraryRepository.() -> Unit = {},
    ): ProfileViewModel {
        auth = FakeProfileAuthRepository(
            initialState = AuthState.LoggedIn(summary.mid, summary.name, summary.avatarUrl),
            events = events,
        )
        user = FakeProfileUserRepository().apply { profileResult = AppResult.Success(summary) }
        library = FakeProfileLibraryRepository(events).apply(configureLibrary)
        return createViewModel()
    }

    private suspend fun ProfileViewModel.nextEffect(): ProfileEffect = effects.first()

    // ---- 访客与登录恢复 ----

    @Test
    fun guestPageHasNoFakeDataAndDoesNotRequestUserData() = runTest(dispatcher) {
        auth = FakeProfileAuthRepository(AuthState.Guest, events)
        user = FakeProfileUserRepository()
        library = FakeProfileLibraryRepository(events)
        val vm = createViewModel()
        advanceUntilIdle()

        val state = vm.uiState.value
        assertIs<ProfileAccount.Guest>(state.account)
        assertTrue(state.history.items.isEmpty())
        assertTrue(state.favorites.folders.items.isEmpty())
        assertTrue(state.watchLater.items.isEmpty())
        assertTrue(user.profileCalls.isEmpty())
        assertTrue(library.calls.isEmpty())
        assertEquals(0, auth.restoreCalls)
    }

    @Test
    fun unknownSessionStartsLoadingThenRestoresToGuestOnFailure() = runTest(dispatcher) {
        auth = FakeProfileAuthRepository(AuthState.Unknown, events)
        auth.restoreError = IllegalStateException("no session")
        user = FakeProfileUserRepository()
        library = FakeProfileLibraryRepository(events)
        val vm = createViewModel()

        assertEquals(ProfileAccount.Loading, vm.uiState.value.account)
        advanceUntilIdle()

        assertEquals(ProfileAccount.Guest, vm.uiState.value.account)
        assertEquals(1, auth.restoreCalls)
        assertTrue(user.profileCalls.isEmpty())
    }

    @Test
    fun unknownSessionRestoresToLoggedInAndLoadsProfileAndHistory() = runTest(dispatcher) {
        val summary = sampleUser(mid = 42L, name = "已登录用户")
        val item = historyItem("BV1")
        auth = FakeProfileAuthRepository(AuthState.Unknown, events)
        auth.restoreAction = {
            auth.emit(AuthState.LoggedIn(summary.mid, summary.name, "https://example.com/a.jpg"))
        }
        user = FakeProfileUserRepository().apply { profileResult = AppResult.Success(summary) }
        library = FakeProfileLibraryRepository(events).apply { historyFlow.value = listOf(item) }
        val vm = createViewModel()
        advanceUntilIdle()

        val state = vm.uiState.value
        val account = assertIs<ProfileAccount.LoggedIn>(state.account)
        assertEquals(summary.mid, account.mid)
        assertEquals(summary.name, account.uname)
        assertEquals(summary, account.profile)
        assertFalse(account.isLoadingProfile)
        assertNull(account.profileError)
        assertEquals(listOf(42L), user.profileCalls)
        assertEquals(listOf(item), state.history.items)
        assertTrue(events.contains("restore"))
        assertTrue(events.contains("syncHistory"))
        assertEquals(1, auth.restoreCalls)
    }

    // ---- 资料加载 ----

    @Test
    fun profileShowsLoadingUntilRequestCompletes() = runTest(dispatcher) {
        val summary = sampleUser()
        val gate = CompletableDeferred<Unit>()
        val vm = createLoggedIn(summary) {
            syncHistoryResult = AppResult.Success(emptyList())
        }
        user.profileGate = gate
        runCurrent()

        val loading = assertIs<ProfileAccount.LoggedIn>(vm.uiState.value.account)
        assertTrue(loading.isLoadingProfile)
        assertNull(loading.profile)

        gate.complete(Unit)
        advanceUntilIdle()
        val loaded = assertIs<ProfileAccount.LoggedIn>(vm.uiState.value.account)
        assertFalse(loaded.isLoadingProfile)
        assertEquals(summary, loaded.profile)
        assertEquals(listOf(summary.mid), user.profileCalls)
    }

    @Test
    fun profileFailureShowsErrorAndRetryReloads() = runTest(dispatcher) {
        val summary = sampleUser()
        auth = FakeProfileAuthRepository(AuthState.LoggedIn(summary.mid, summary.name), events)
        user = FakeProfileUserRepository().apply {
            profileResult = AppResult.Failure(AppError.NetworkUnavailable)
        }
        library = FakeProfileLibraryRepository(events).apply {
            syncHistoryResult = AppResult.Success(emptyList())
        }
        val vm = createViewModel()
        advanceUntilIdle()

        val failed = assertIs<ProfileAccount.LoggedIn>(vm.uiState.value.account)
        assertNull(failed.profile)
        assertFalse(failed.isLoadingProfile)
        assertNotNull(failed.profileError)

        user.profileResult = AppResult.Success(summary)
        vm.onRetryProfile()
        advanceUntilIdle()

        val retried = assertIs<ProfileAccount.LoggedIn>(vm.uiState.value.account)
        assertEquals(summary, retried.profile)
        assertNull(retried.profileError)
        assertFalse(retried.isLoadingProfile)
        assertEquals(2, user.profileCalls.size)
    }

    // ---- 历史 ----

    @Test
    fun historyShowsEmptyStateAfterSuccessfulSync() = runTest(dispatcher) {
        val vm = createLoggedIn { syncHistoryResult = AppResult.Success(emptyList()) }
        advanceUntilIdle()

        val history = vm.uiState.value.history
        assertTrue(history.items.isEmpty())
        assertFalse(history.isLoading)
        assertFalse(history.isRefreshing)
        assertFalse(history.isLoadingMore)
        assertNull(history.error)
        assertFalse(history.isOffline)
    }

    @Test
    fun historyDeleteFailureKeepsItemAndSuccessRemovesIt() = runTest(dispatcher) {
        val first = historyItem("BV1")
        val second = historyItem("BV2")
        val vm = createLoggedIn { historyFlow.value = listOf(first, second) }
        advanceUntilIdle()
        assertEquals(listOf(first, second), vm.uiState.value.history.items)

        library.deleteHistoryResult = AppResult.Failure(AppError.NetworkUnavailable)
        vm.onHistoryDelete(first)
        advanceUntilIdle()

        assertEquals(listOf(first, second), vm.uiState.value.history.items)
        val failure = assertIs<ProfileEffect.Message>(vm.nextEffect())
        assertTrue(failure.text.contains("删除失败"))

        library.deleteHistoryResult = AppResult.Success(Unit)
        vm.onHistoryDelete(first)
        advanceUntilIdle()

        assertEquals(listOf(second), vm.uiState.value.history.items)
        val success = assertIs<ProfileEffect.Message>(vm.nextEffect())
        assertEquals("已删除", success.text)
        assertTrue(library.calls.contains("deleteHistory:BV1"))
    }

    @Test
    fun historyClearNeedsConfirmationAndFailureKeepsItems() = runTest(dispatcher) {
        val first = historyItem("BV1")
        val second = historyItem("BV2")
        val vm = createLoggedIn { historyFlow.value = listOf(first, second) }
        advanceUntilIdle()

        vm.onRequestClearHistory()
        assertTrue(vm.uiState.value.showClearHistoryDialog)
        vm.onDismissClearHistoryDialog()
        assertFalse(vm.uiState.value.showClearHistoryDialog)

        library.clearHistoryResult = AppResult.Failure(AppError.NetworkUnavailable)
        vm.onRequestClearHistory()
        vm.onConfirmClearHistory()
        advanceUntilIdle()
        assertFalse(vm.uiState.value.showClearHistoryDialog)
        assertFalse(vm.uiState.value.isClearingHistory)
        assertEquals(listOf(first, second), vm.uiState.value.history.items)
        val failure = assertIs<ProfileEffect.Message>(vm.nextEffect())
        assertTrue(failure.text.contains("清空失败"))

        library.clearHistoryResult = AppResult.Success(Unit)
        vm.onRequestClearHistory()
        vm.onConfirmClearHistory()
        advanceUntilIdle()
        assertFalse(vm.uiState.value.showClearHistoryDialog)
        assertTrue(vm.uiState.value.history.items.isEmpty())
        val success = assertIs<ProfileEffect.Message>(vm.nextEffect())
        assertEquals("已清空历史", success.text)
        assertTrue(library.calls.contains("clearHistory"))
    }

    @Test
    fun historyPaginationLoadsNextPageUntilExhausted() = runTest(dispatcher) {
        val items = (1..25).map { historyItem("BV$it") }
        val vm = createLoggedIn { historyFlow.value = items }
        advanceUntilIdle()

        val firstPage = vm.uiState.value.history
        assertEquals(20, firstPage.items.size)
        assertTrue(firstPage.hasMore)
        assertFalse(firstPage.isLoadingMore)

        vm.onLoadMoreHistory()
        advanceUntilIdle()

        val secondPage = vm.uiState.value.history
        assertEquals(25, secondPage.items.size)
        assertFalse(secondPage.hasMore)
        assertFalse(secondPage.isLoadingMore)
    }

    @Test
    fun historyOfflineSyncKeepsLocalItemsAndRetryClearsError() = runTest(dispatcher) {
        val local = historyItem("BV1")
        val vm = createLoggedIn {
            historyFlow.value = listOf(local)
            syncHistoryResult = AppResult.Failure(AppError.NetworkUnavailable)
        }
        advanceUntilIdle()

        val offline = vm.uiState.value.history
        assertEquals(listOf(local), offline.items)
        assertFalse(offline.isLoading)
        assertTrue(offline.isOffline)
        assertNotNull(offline.error)

        library.syncHistoryResult = null
        vm.onRetry()
        advanceUntilIdle()

        val recovered = vm.uiState.value.history
        assertEquals(listOf(local), recovered.items)
        assertNull(recovered.error)
        assertFalse(recovered.isOffline)
    }

    @Test
    fun historyOfflineWithEmptyCacheShowsOfflineError() = runTest(dispatcher) {
        val vm = createLoggedIn {
            syncHistoryResult = AppResult.Failure(AppError.Timeout)
        }
        advanceUntilIdle()

        val history = vm.uiState.value.history
        assertTrue(history.items.isEmpty())
        assertTrue(history.isOffline)
        assertNotNull(history.error)
        assertFalse(history.isLoading)
    }

    // ---- 收藏 ----

    @Test
    fun favoritesFoldersLoadAndRetryAfterFailure() = runTest(dispatcher) {
        val folder = folder()
        val vm = createLoggedIn {
            syncFoldersResult = AppResult.Failure(AppError.NetworkUnavailable)
        }
        advanceUntilIdle()
        vm.onTabSelected(ProfileTab.Favorites)
        advanceUntilIdle()

        val failed = vm.uiState.value.favorites.folders
        assertTrue(failed.items.isEmpty())
        assertNotNull(failed.error)
        assertTrue(failed.isOffline)

        library.syncFoldersResult = AppResult.Success(listOf(folder))
        vm.onRetry()
        advanceUntilIdle()

        val loaded = vm.uiState.value.favorites.folders
        assertEquals(listOf(folder), loaded.items)
        assertNull(loaded.error)
        assertFalse(loaded.isOffline)
        assertTrue(library.calls.contains("syncFavoriteFolders:${sampleUser().mid}"))
    }

    @Test
    fun favoriteFolderOpensItemsAndReturnsToFolders() = runTest(dispatcher) {
        val folder = folder(mediaId = "88", title = "学习")
        val first = favoriteItem(mediaId = "88", bvid = "BV1")
        val second = favoriteItem(mediaId = "88", bvid = "BV2")
        val vm = createLoggedIn {
            foldersFlow.value = listOf(folder)
            itemsFlow("88").value = listOf(first, second)
        }
        advanceUntilIdle()
        vm.onTabSelected(ProfileTab.Favorites)
        advanceUntilIdle()
        assertEquals(listOf(folder), vm.uiState.value.favorites.folders.items)

        vm.onFolderClick(folder)
        advanceUntilIdle()

        val favorites = vm.uiState.value.favorites
        assertEquals(folder, favorites.selectedFolder)
        assertEquals(listOf(first, second), favorites.items.items)
        assertFalse(favorites.items.isLoading)
        assertNull(favorites.items.error)
        assertTrue(library.calls.contains("syncFavoriteItems:88"))

        vm.onFolderBack()
        advanceUntilIdle()
        assertNull(vm.uiState.value.favorites.selectedFolder)
        assertTrue(vm.uiState.value.favorites.items.items.isEmpty())
        assertEquals(listOf(folder), vm.uiState.value.favorites.folders.items)
    }

    @Test
    fun favoriteItemsPaginationLoadsNextPage() = runTest(dispatcher) {
        val folder = folder(mediaId = "88")
        val items = (1..25).map { favoriteItem(mediaId = "88", bvid = "BV$it") }
        val vm = createLoggedIn {
            foldersFlow.value = listOf(folder)
            itemsFlow("88").value = items
        }
        advanceUntilIdle()
        vm.onTabSelected(ProfileTab.Favorites)
        advanceUntilIdle()
        vm.onFolderClick(folder)
        advanceUntilIdle()

        assertEquals(20, vm.uiState.value.favorites.items.items.size)
        assertTrue(vm.uiState.value.favorites.items.hasMore)

        vm.onLoadMoreFavoriteItems()
        advanceUntilIdle()

        val page = vm.uiState.value.favorites.items
        assertEquals(25, page.items.size)
        assertFalse(page.hasMore)
        assertFalse(page.isLoadingMore)
    }

    @Test
    fun favoriteItemsEmptyFolderHasNoError() = runTest(dispatcher) {
        val folder = folder(mediaId = "88")
        val vm = createLoggedIn { foldersFlow.value = listOf(folder) }
        advanceUntilIdle()
        vm.onTabSelected(ProfileTab.Favorites)
        advanceUntilIdle()
        vm.onFolderClick(folder)
        advanceUntilIdle()

        val items = vm.uiState.value.favorites.items
        assertTrue(items.items.isEmpty())
        assertFalse(items.isLoading)
        assertNull(items.error)
        assertFalse(items.hasMore)
    }

    @Test
    fun unfavoriteSuccessRemovesItemAndEmitsMessage() = runTest(dispatcher) {
        val folder = folder(mediaId = "1")
        val first = favoriteItem(mediaId = "1", bvid = "BV1")
        val second = favoriteItem(mediaId = "1", bvid = "BV2")
        val vm = createLoggedIn {
            foldersFlow.value = listOf(folder)
            itemsFlow("1").value = listOf(first, second)
        }
        advanceUntilIdle()
        vm.onTabSelected(ProfileTab.Favorites)
        advanceUntilIdle()
        vm.onFolderClick(folder)
        advanceUntilIdle()

        vm.onFavoriteUnfavorite(first)
        advanceUntilIdle()

        assertEquals(listOf(second), vm.uiState.value.favorites.items.items)
        val effect = assertIs<ProfileEffect.Message>(vm.nextEffect())
        assertEquals("已取消收藏", effect.text)
        assertTrue(library.calls.contains("unfavorite:1:BV1"))
    }

    @Test
    fun unfavoriteFailureRestoresItemInOriginalPosition() = runTest(dispatcher) {
        val folder = folder(mediaId = "1")
        val first = favoriteItem(mediaId = "1", bvid = "BV1")
        val second = favoriteItem(mediaId = "1", bvid = "BV2")
        val vm = createLoggedIn {
            foldersFlow.value = listOf(folder)
            itemsFlow("1").value = listOf(first, second)
            unfavoriteResult = AppResult.Failure(AppError.NetworkUnavailable)
        }
        advanceUntilIdle()
        vm.onTabSelected(ProfileTab.Favorites)
        advanceUntilIdle()
        vm.onFolderClick(folder)
        advanceUntilIdle()

        vm.onFavoriteUnfavorite(first)
        advanceUntilIdle()

        assertEquals(listOf(first, second), vm.uiState.value.favorites.items.items)
        val effect = assertIs<ProfileEffect.Message>(vm.nextEffect())
        assertTrue(effect.text.contains("取消收藏失败"))
    }

    @Test
    fun favoriteFolderSyncFailureKeepsErrorAndRetryReloads() = runTest(dispatcher) {
        val folder = folder(mediaId = "7")
        val item = favoriteItem(mediaId = "7", bvid = "BV7")
        val vm = createLoggedIn {
            foldersFlow.value = listOf(folder)
            itemsFlow("7").value = listOf(item)
            syncFavoriteItemsResult = AppResult.Failure(AppError.NetworkUnavailable)
        }
        advanceUntilIdle()
        vm.onTabSelected(ProfileTab.Favorites)
        advanceUntilIdle()
        vm.onFolderClick(folder)
        advanceUntilIdle()

        val offline = vm.uiState.value.favorites.items
        assertEquals(listOf(item), offline.items)
        assertTrue(offline.isOffline)
        assertNotNull(offline.error)

        library.syncFavoriteItemsResult = null
        vm.onRetry()
        advanceUntilIdle()

        val recovered = vm.uiState.value.favorites.items
        assertNull(recovered.error)
        assertFalse(recovered.isOffline)
        assertEquals(listOf(item), recovered.items)
    }

    @Test
    fun favoriteFolderWithNonNumericMediaIdSyncsAndOpensItems() = runTest(dispatcher) {
        val folder = folder(mediaId = "folder_abc-09", title = "字符串收藏夹")
        val item = favoriteItem(mediaId = "folder_abc-09", bvid = "BV9")
        val vm = createLoggedIn {
            foldersFlow.value = listOf(folder)
            itemsFlow("folder_abc-09").value = listOf(item)
        }
        advanceUntilIdle()
        vm.onTabSelected(ProfileTab.Favorites)
        advanceUntilIdle()
        vm.onFolderClick(folder)
        advanceUntilIdle()

        val favorites = vm.uiState.value.favorites
        assertEquals(folder, favorites.selectedFolder)
        assertEquals(listOf(item), favorites.items.items)
        assertNull(favorites.items.error)
        assertTrue(library.calls.contains("syncFavoriteItems:folder_abc-09"))
    }

    // ---- 稍后再看 ----

    @Test
    fun watchLaterLoadsAndRemoveOffersUndoThatRestoresItem() = runTest(dispatcher) {
        val first = watchLaterItem("BV1")
        val second = watchLaterItem("BV2")
        val vm = createLoggedIn { watchLaterFlow.value = listOf(first, second) }
        advanceUntilIdle()
        vm.onTabSelected(ProfileTab.WatchLater)
        advanceUntilIdle()
        assertEquals(listOf(first, second), vm.uiState.value.watchLater.items)

        vm.onWatchLaterRemove(first)
        advanceUntilIdle()

        assertEquals(listOf(second), vm.uiState.value.watchLater.items)
        val effect = assertIs<ProfileEffect.UndoableMessage>(vm.nextEffect())
        assertEquals("已移出稍后再看", effect.text)
        val undo = assertIs<ProfileUndo.WatchLater>(effect.undo)
        assertEquals(first, undo.item)
        assertTrue(library.calls.contains("removeWatchLater:BV1"))

        vm.onUndo(undo)
        advanceUntilIdle()

        assertEquals(listOf(first, second), vm.uiState.value.watchLater.items)
        assertTrue(library.calls.contains("addWatchLater:BV1"))
    }

    @Test
    fun watchLaterRemoveFailureRestoresItemWithoutUndo() = runTest(dispatcher) {
        val first = watchLaterItem("BV1")
        val second = watchLaterItem("BV2")
        val vm = createLoggedIn {
            watchLaterFlow.value = listOf(first, second)
            removeWatchLaterResult = AppResult.Failure(AppError.NetworkUnavailable)
        }
        advanceUntilIdle()
        vm.onTabSelected(ProfileTab.WatchLater)
        advanceUntilIdle()

        vm.onWatchLaterRemove(first)
        advanceUntilIdle()

        assertEquals(listOf(first, second), vm.uiState.value.watchLater.items)
        val effect = assertIs<ProfileEffect.Message>(vm.nextEffect())
        assertTrue(effect.text.contains("移除失败"))
    }

    @Test
    fun watchLaterOfflineSyncKeepsLocalItemsAndShowsError() = runTest(dispatcher) {
        val local = watchLaterItem("BV1")
        val vm = createLoggedIn {
            watchLaterFlow.value = listOf(local)
            syncWatchLaterResult = AppResult.Failure(AppError.NetworkUnavailable)
        }
        advanceUntilIdle()
        vm.onTabSelected(ProfileTab.WatchLater)
        advanceUntilIdle()

        val state = vm.uiState.value.watchLater
        assertEquals(listOf(local), state.items)
        assertTrue(state.isOffline)
        assertNotNull(state.error)
        assertFalse(state.isLoading)

        library.syncWatchLaterResult = null
        vm.onRefresh()
        advanceUntilIdle()
        val recovered = vm.uiState.value.watchLater
        assertNull(recovered.error)
        assertFalse(recovered.isOffline)
        assertEquals(listOf(local), recovered.items)
    }

    // ---- 列表打开视频目标 ----

    @Test
    fun `history favorite and watch later targets keep available cid and page`() {
        val history = historyItem("BV1").copy(cid = 202L)
        assertEquals(ProfileVideoTarget("BV1", 202L, 1), history.toVideoTarget())
        assertEquals(ProfileVideoTarget("BV2", null, 1), favoriteItem(bvid = "BV2").toVideoTarget())
        assertEquals(ProfileVideoTarget("BV3", null, 1), watchLaterItem("BV3").toVideoTarget())
        assertEquals(
            ProfileVideoTarget("BV4", null, 1),
            historyItem("BV4").copy(cid = 0L).toVideoTarget(),
        )
    }

    @Test
    fun `system back returns to favorite folders only when a folder is open`() {
        assertFalse(shouldHandleFavoriteFolderBack(null))
        assertTrue(shouldHandleFavoriteFolderBack(folder()))
    }

    // ---- 访客登录后回到目标标签 ----

    @Test
    fun `guest requested watch later tab is restored after login`() = runTest(dispatcher) {
        val summary = sampleUser()
        val local = watchLaterItem("BV1")
        auth = FakeProfileAuthRepository(AuthState.Guest, events)
        user = FakeProfileUserRepository().apply { profileResult = AppResult.Success(summary) }
        library = FakeProfileLibraryRepository(events).apply {
            watchLaterFlow.value = listOf(local)
        }
        val vm = createViewModel()
        advanceUntilIdle()

        vm.onGuestTabRequest(ProfileTab.WatchLater)
        auth.emit(AuthState.LoggedIn(summary.mid, summary.name))
        advanceUntilIdle()

        assertEquals(ProfileTab.WatchLater, vm.uiState.value.selectedTab)
        assertEquals(listOf(local), vm.uiState.value.watchLater.items)
        assertTrue(events.contains("syncWatchLater"))
    }

    @Test
    fun `watch later unsupported remote failure keeps local entries visible`() = runTest(dispatcher) {
        val local = watchLaterItem("BV1")
        val vm = createLoggedIn {
            watchLaterFlow.value = listOf(local)
            syncWatchLaterResult = AppResult.Failure(
                AppError.Api(code = -1, message = "稍后再看同步端点未启用", kind = ApiErrorKind.Unknown),
            )
        }
        advanceUntilIdle()
        vm.onTabSelected(ProfileTab.WatchLater)
        advanceUntilIdle()

        val state = vm.uiState.value.watchLater
        assertEquals(listOf(local), state.items)
        assertFalse(state.isLoading)
        assertNotNull(state.error)
        assertFalse(state.isOffline)
    }

    // ---- 退出登录 ----

    @Test
    fun logoutDialogDismissAndConfirmShowsGuestWithoutLocalCleanup() = runTest(dispatcher) {
        val summary = sampleUser()
        val vm = createLoggedIn(summary) {
            historyFlow.value = listOf(historyItem("BV1"))
            watchLaterFlow.value = listOf(watchLaterItem("BV2"))
        }
        advanceUntilIdle()

        vm.onLogoutClick()
        assertTrue(vm.uiState.value.showLogoutDialog)
        vm.onLogoutDismiss()
        assertFalse(vm.uiState.value.showLogoutDialog)

        vm.onLogoutClick()
        vm.onLogoutConfirm()
        advanceUntilIdle()

        assertFalse(vm.uiState.value.showLogoutDialog)
        assertFalse(vm.uiState.value.isLoggingOut)
        assertEquals(ProfileAccount.Guest, vm.uiState.value.account)
        assertTrue(vm.uiState.value.history.items.isEmpty())
        assertTrue(vm.uiState.value.watchLater.items.isEmpty())
        assertTrue(events.contains("logout"))
        assertFalse(events.contains("clearUserCaches"))
    }

    @Test
    fun logoutSkipsLocalCacheCleanupEvenWhenProfileRepositoryWouldFail() = runTest(dispatcher) {
        val vm = createLoggedIn {
            clearUserCachesResult = AppResult.Failure(AppError.NetworkUnavailable)
        }
        advanceUntilIdle()

        vm.onLogoutClick()
        vm.onLogoutConfirm()
        advanceUntilIdle()

        assertEquals(ProfileAccount.Guest, vm.uiState.value.account)
        assertFalse(vm.uiState.value.isLoggingOut)
        assertTrue(events.contains("logout"))
        assertFalse(events.contains("clearUserCaches"))
    }

    @Test
    fun logoutFailureKeepsLoggedInAccountAndShowsMessage() = runTest(dispatcher) {
        val summary = sampleUser()
        val vm = createLoggedIn(summary) {
            syncHistoryResult = AppResult.Success(emptyList())
        }
        advanceUntilIdle()
        auth.logoutError = IllegalStateException("network")

        vm.onLogoutClick()
        vm.onLogoutConfirm()
        advanceUntilIdle()

        val account = assertIs<ProfileAccount.LoggedIn>(vm.uiState.value.account)
        assertEquals(summary.mid, account.mid)
        assertFalse(vm.uiState.value.isLoggingOut)
        val effect = assertIs<ProfileEffect.Message>(vm.nextEffect())
        assertEquals("退出登录失败，请重试", effect.text)
        assertTrue(events.contains("logout"))
        assertFalse(events.contains("clearUserCaches"))
    }

    @Test
    fun unauthorizedFailureDelegatesToAuthRepositoryAndReturnsToGuest() = runTest(dispatcher) {
        val first = historyItem("BV1")
        val vm = createLoggedIn { historyFlow.value = listOf(first) }
        advanceUntilIdle()
        auth.handleAuthErrorResult = true
        library.deleteHistoryResult = AppResult.Failure(
            AppError.Api(code = -101, message = "账号未登录", kind = ApiErrorKind.Unauthorized),
        )

        vm.onHistoryDelete(first)
        advanceUntilIdle()

        assertEquals(listOf("handleAuthError"), events.filter { it == "handleAuthError" })
        assertEquals(ProfileAccount.Guest, vm.uiState.value.account)
        assertTrue(vm.uiState.value.history.items.isEmpty())
        assertTrue(library.calls.contains("deleteHistory:BV1"))
    }

    // ---- 数据 ----

    private fun sampleUser(mid: Long = 1001L, name: String = "测试用户"): UserSummary = UserSummary(
        mid = mid,
        name = name,
        avatarUrl = "https://example.com/avatar.jpg",
        level = 5,
        isVip = true,
        vipLabel = "年度大会员",
        sign = "这是一条签名",
    )

    private fun historyItem(bvid: String, title: String = "视频 $bvid"): HistoryItem = HistoryItem(
        bvid = bvid,
        cid = 1L,
        title = title,
        coverUrl = "https://example.com/cover-$bvid.jpg",
        upName = "UP主",
        progressMs = 30_000L,
        durationMs = 120_000L,
        updatedAtSec = 1_700_000_000L,
    )

    private fun folder(mediaId: String = "1", title: String = "默认收藏夹"): FavoriteFolder = FavoriteFolder(
        mediaId = mediaId,
        title = title,
        count = 2,
        updatedAtSec = 1_700_000_000L,
    )

    private fun favoriteItem(
        mediaId: String = "1",
        bvid: String = "BV1",
        title: String = "收藏视频 $bvid",
    ): FavoriteItem = FavoriteItem(
        mediaId = mediaId,
        bvid = bvid,
        title = title,
        coverUrl = "https://example.com/cover-$bvid.jpg",
        upName = "UP主",
        addedAtSec = 1_700_000_000L,
    )

    private fun watchLaterItem(bvid: String, title: String = "稍后看 $bvid"): WatchLaterItem = WatchLaterItem(
        bvid = bvid,
        title = title,
        coverUrl = "https://example.com/cover-$bvid.jpg",
        upName = "UP主",
        progressMs = 10_000L,
        durationMs = 120_000L,
        addedAtSec = 1_700_000_000L,
    )
}
