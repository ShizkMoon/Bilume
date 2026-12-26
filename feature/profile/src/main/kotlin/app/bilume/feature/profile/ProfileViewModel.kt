@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package app.bilume.feature.profile

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.bilume.core.auth.AuthRepository
import app.bilume.core.auth.AuthState
import app.bilume.core.common.ApiErrorKind
import app.bilume.core.common.AppError
import app.bilume.core.common.AppResult
import app.bilume.core.common.toAppError
import app.bilume.core.data.action.ActionRepository
import app.bilume.core.data.library.LibraryRepository
import app.bilume.core.data.user.UserRepository
import app.bilume.core.model.FavoriteFolder
import app.bilume.core.model.FavoriteItem
import app.bilume.core.model.HistoryItem
import app.bilume.core.model.WatchLaterItem
import app.bilume.core.ui.UiMessage
import app.bilume.core.ui.toUiMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

private const val PAGE_SIZE = 20
private const val FOLDERS_LIMIT = 50
private const val WATCH_LATER_LIMIT = 50

/**
 * 个人中心状态机。
 *
 * - 登录态来自 [AuthRepository]；[AuthState.Unknown] 时主动调用一次 `restore()`。
 * - 已登录时资料通过 [ProfileUserRepository] 加载；历史/收藏/稍后再看通过
 *   [ProfileLibraryRepository] 观察本地 Room Flow，并在进入对应标签时同步网络。
 * - 资料或列表加载失败保留已有本地数据；列表为空时页面展示错误/离线状态与重试。
 * - 写操作失败不改本地展示；稍后再看移除与收藏取消为乐观更新，失败时恢复并提示。
 * - 退出登录调用 [AuthRepository.logout]；本地用户数据由应用级容器在登出后统一清理。
 */
class ProfileViewModel internal constructor(
    private val authRepository: AuthRepository,
    private val userRepository: ProfileUserRepository,
    private val libraryRepository: ProfileLibraryRepository,
) : ViewModel() {

    private val _uiState = MutableStateFlow(ProfileUiState())
    val uiState: StateFlow<ProfileUiState> = _uiState.asStateFlow()

    private val _effects = Channel<ProfileEffect>(Channel.BUFFERED)
    val effects: Flow<ProfileEffect> = _effects.receiveAsFlow()

    private var activeMid: Long? = null
    private var loggingOut = false

    private var profileJob: Job? = null
    private var historyObserveJob: Job? = null
    private var historySyncJob: Job? = null
    private var historyHasMoreJob: Job? = null
    private var foldersObserveJob: Job? = null
    private var foldersSyncJob: Job? = null
    private var favoriteItemsObserveJob: Job? = null
    private var favoriteItemsSyncJob: Job? = null
    private var favoriteItemsHasMoreJob: Job? = null
    private var watchLaterObserveJob: Job? = null
    private var watchLaterSyncJob: Job? = null

    private var historyLimitFlow = MutableStateFlow(PAGE_SIZE)
    private var historyLimit = PAGE_SIZE
    private var historyInitialSyncDone = false

    private var foldersInitialSyncDone = false

    private var favoriteItemsLimitFlow = MutableStateFlow(PAGE_SIZE)
    private var favoriteItemsLimit = PAGE_SIZE
    private var favoriteItemsInitialSyncDone = false

    private var watchLaterInitialSyncDone = false
    private var pendingTabAfterLogin: ProfileTab? = null

    private val hiddenWatchLater = mutableMapOf<String, Int>()
    private val hiddenFavoriteIndexes = mutableMapOf<String, Int>()

    init {
        observeAuth()
        restoreIfUnknown()
    }

    // ---- 账号状态 ----

    private fun observeAuth() {
        viewModelScope.launch {
            authRepository.authState.collect { state -> handleAuthState(state) }
        }
    }

    private fun restoreIfUnknown() {
        if (authRepository.authState.value !is AuthState.Unknown) return
        viewModelScope.launch {
            try {
                authRepository.restore()
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Throwable) {
                if (authRepository.authState.value is AuthState.Unknown) {
                    _uiState.update { state ->
                        if (state.account is ProfileAccount.Loading) {
                            state.copy(account = ProfileAccount.Guest)
                        } else {
                            state
                        }
                    }
                }
            }
        }
    }

    private fun handleAuthState(state: AuthState) {
        when (state) {
            AuthState.Unknown -> {
                if (_uiState.value.account !is ProfileAccount.LoggedIn) {
                    _uiState.update { it.copy(account = ProfileAccount.Loading) }
                }
            }

            AuthState.Refreshing -> {
                if (_uiState.value.account !is ProfileAccount.LoggedIn) {
                    _uiState.update { it.copy(account = ProfileAccount.Loading) }
                }
            }

            AuthState.Guest -> handleGuest()

            is AuthState.LoggedIn -> handleLoggedIn(state)
        }
    }

    private fun handleGuest() {
        if (loggingOut) return
        activeMid = null
        resetContent(resetTab = true)
        _uiState.update { state ->
            state.copy(account = ProfileAccount.Guest, isLoggingOut = false)
        }
    }

    private fun handleLoggedIn(state: AuthState.LoggedIn) {
        val mid = state.mid
        val previous = _uiState.value.account
        val sameAccount = activeMid == mid && previous is ProfileAccount.LoggedIn
        if (!sameAccount) {
            val targetTab = pendingTabAfterLogin ?: ProfileTab.History
            pendingTabAfterLogin = null
            resetContent(resetTab = true)
            if (targetTab != ProfileTab.History) {
                _uiState.update { it.copy(selectedTab = targetTab) }
            }
            activeMid = mid
        }
        _uiState.update { current ->
            val kept = (current.account as? ProfileAccount.LoggedIn)?.takeIf { it.mid == mid }
            current.copy(
                account = ProfileAccount.LoggedIn(
                    mid = mid,
                    uname = state.uname,
                    avatarUrl = state.avatarUrl,
                    profile = kept?.profile,
                    isLoadingProfile = kept?.isLoadingProfile ?: true,
                    profileError = kept?.profileError,
                ),
                isLoggingOut = false,
            )
        }
        if (!sameAccount) {
            loadProfile(mid)
            ensureLoaded(_uiState.value.selectedTab, forceSync = true)
        }
    }

    private fun loadProfile(mid: Long) {
        profileJob?.cancel()
        profileJob = viewModelScope.launch {
            updateLoggedIn(mid) { it.copy(isLoadingProfile = true, profileError = null) }
            val requestEpoch = authRepository.currentAuthEpoch()
            when (val result = callResult { userRepository.profile(mid) }) {
                is AppResult.Success -> updateLoggedIn(mid) {
                    it.copy(
                        profile = result.value,
                        isLoadingProfile = false,
                        profileError = null,
                    )
                }

                is AppResult.Failure -> {
                    if (handleAuthFailure(result.error, requestEpoch)) return@launch
                    updateLoggedIn(mid) {
                        it.copy(
                            isLoadingProfile = false,
                            profileError = result.error.toUiMessage(),
                        )
                    }
                }
            }
        }
    }

    /** 重新加载资料；顶部资料区显示失败提示后由“重试”触发。 */
    fun onRetryProfile() {
        val account = _uiState.value.account as? ProfileAccount.LoggedIn ?: return
        loadProfile(account.mid)
    }

    private fun updateLoggedIn(
        mid: Long,
        transform: (ProfileAccount.LoggedIn) -> ProfileAccount.LoggedIn,
    ) {
        _uiState.update { state ->
            val account = state.account
            if (account is ProfileAccount.LoggedIn && account.mid == mid) {
                state.copy(account = transform(account))
            } else {
                state
            }
        }
    }

    // ---- 标签切换与刷新 ----

    /** 记录访客点击的快捷服务标签；登录成功后直接回到该标签。 */
    fun onGuestTabRequest(tab: ProfileTab) {
        if (_uiState.value.account is ProfileAccount.LoggedIn) return
        pendingTabAfterLogin = tab
    }

    /** 切换内容标签；进入标签时同步网络，离开收藏夹详情时回到收藏夹列表。 */
    fun onTabSelected(tab: ProfileTab) {
        if (_uiState.value.account !is ProfileAccount.LoggedIn) return
        val current = _uiState.value.selectedTab
        if (current == tab) return
        if (current == ProfileTab.Favorites && tab != ProfileTab.Favorites) {
            leaveFavoriteFolder()
        }
        _uiState.update { it.copy(selectedTab = tab) }
        ensureLoaded(tab, forceSync = true)
    }

    /** 下拉刷新当前标签内容。 */
    fun onRefresh() {
        val mid = activeMid ?: return
        when (_uiState.value.selectedTab) {
            ProfileTab.History -> syncHistory(userRefresh = true)

            ProfileTab.Favorites -> {
                val folder = _uiState.value.favorites.selectedFolder
                if (folder != null) {
                    syncFavoriteItems(folder, userRefresh = true)
                } else {
                    syncFavoriteFolders(mid, userRefresh = true)
                }
            }

            ProfileTab.WatchLater -> syncWatchLater(userRefresh = true)
        }
    }

    /** 重试当前标签的失败请求。 */
    fun onRetry() {
        val mid = activeMid ?: return
        when (_uiState.value.selectedTab) {
            ProfileTab.History -> syncHistory(userRefresh = false)

            ProfileTab.Favorites -> {
                val folder = _uiState.value.favorites.selectedFolder
                if (folder != null) {
                    syncFavoriteItems(folder, userRefresh = false)
                } else {
                    syncFavoriteFolders(mid, userRefresh = false)
                }
            }

            ProfileTab.WatchLater -> syncWatchLater(userRefresh = false)
        }
    }

    private fun ensureLoaded(tab: ProfileTab, forceSync: Boolean) {
        if (activeMid == null) return
        when (tab) {
            ProfileTab.History -> ensureHistory(forceSync)
            ProfileTab.Favorites -> {
                ensureFolders(forceSync)
                val folder = _uiState.value.favorites.selectedFolder
                if (folder != null) ensureFavoriteItems(folder, forceSync)
            }

            ProfileTab.WatchLater -> ensureWatchLater(forceSync)
        }
    }

    // ---- 历史 ----

    private fun ensureHistory(forceSync: Boolean) {
        if (historyObserveJob?.isActive != true) startHistoryObserver()
        if (forceSync || !historyInitialSyncDone) syncHistory(userRefresh = false)
    }

    private fun startHistoryObserver() {
        val limitFlow = historyLimitFlow
        historyObserveJob?.cancel()
        historyObserveJob = viewModelScope.launch {
            limitFlow
                .flatMapLatest { limit -> libraryRepository.observeHistory(limit) }
                .catch { throwable ->
                    if (throwable is CancellationException) throw throwable
                    onHistoryFlowError(throwable)
                }
                .collect { items -> onHistoryItems(items) }
        }
    }

    private fun onHistoryFlowError(throwable: Throwable) {
        val error = throwable.toAppError()
        _uiState.update { state ->
            state.copy(
                history = state.history.copy(
                    isLoading = false,
                    isRefreshing = false,
                    error = error.toUiMessage(),
                    isOffline = error.isOffline(),
                ),
            )
        }
    }

    private fun onHistoryItems(items: List<HistoryItem>) {
        _uiState.update { state ->
            val history = state.history
            val keepLoading = items.isEmpty() && !historyInitialSyncDone
            state.copy(
                history = history.copy(
                    items = items,
                    isLoading = if (keepLoading) history.isLoading else false,
                ),
            )
        }
    }

    private fun syncHistory(userRefresh: Boolean) {
        if (activeMid == null) return
        if (historySyncJob?.isActive == true) return
        _uiState.update { state ->
            val history = state.history
            state.copy(
                history = history.copy(
                    isLoading = history.items.isEmpty(),
                    isRefreshing = userRefresh && history.items.isNotEmpty(),
                    error = if (userRefresh) null else history.error,
                    isOffline = if (userRefresh) false else history.isOffline,
                ),
            )
        }
        historySyncJob = viewModelScope.launch {
            val requestEpoch = authRepository.currentAuthEpoch()
            when (val result = callResult { libraryRepository.syncHistory() }) {
                is AppResult.Success -> {
                    historyInitialSyncDone = true
                    resetHistoryLimit()
                    _uiState.update { state ->
                        state.copy(
                            history = state.history.copy(
                                isLoading = false,
                                isRefreshing = false,
                                error = null,
                                isOffline = false,
                            ),
                        )
                    }
                    refreshHistoryHasMore()
                }

                is AppResult.Failure -> {
                    if (handleAuthFailure(result.error, requestEpoch)) return@launch
                    historyInitialSyncDone = true
                    val message = result.error.toUiMessage()
                    val offline = result.error.isOffline()
                    _uiState.update { state ->
                        state.copy(
                            history = state.history.copy(
                                isLoading = false,
                                isRefreshing = false,
                                error = message,
                                isOffline = offline,
                            ),
                        )
                    }
                }
            }
        }
    }

    private fun resetHistoryLimit() {
        if (historyLimit == PAGE_SIZE && historyLimitFlow.value == PAGE_SIZE) return
        historyLimit = PAGE_SIZE
        historyLimitFlow.value = PAGE_SIZE
    }

    private fun refreshHistoryHasMore() {
        val mid = activeMid ?: return
        val limit = historyLimit
        historyHasMoreJob?.cancel()
        historyHasMoreJob = viewModelScope.launch {
            val page = try {
                libraryRepository.historyPage(limit = limit + 1, offset = 0)
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Throwable) {
                return@launch
            }
            if (activeMid != mid) return@launch
            _uiState.update { state ->
                state.copy(history = state.history.copy(hasMore = page.size > limit))
            }
        }
    }

    /** 加载下一页历史记录。 */
    fun onLoadMoreHistory() {
        val mid = activeMid ?: return
        val history = _uiState.value.history
        if (history.isLoading || history.isRefreshing || history.isLoadingMore || !history.hasMore) return
        historyHasMoreJob?.cancel()
        _uiState.update { it.copy(history = it.history.copy(isLoadingMore = true)) }
        val currentLimit = historyLimit
        val nextLimit = currentLimit + PAGE_SIZE
        viewModelScope.launch {
            val page = try {
                libraryRepository.historyPage(limit = nextLimit + 1, offset = 0)
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Throwable) {
                if (activeMid == mid) {
                    _uiState.update { it.copy(history = it.history.copy(isLoadingMore = false)) }
                }
                _effects.send(ProfileEffect.Message("加载更多失败，请重试"))
                return@launch
            }
            if (activeMid != mid) return@launch
            if (page.size > currentLimit) {
                historyLimit = nextLimit
                historyLimitFlow.value = nextLimit
                _uiState.update { state ->
                    state.copy(
                        history = state.history.copy(
                            isLoadingMore = false,
                            hasMore = page.size > nextLimit,
                        ),
                    )
                }
            } else {
                _uiState.update { state ->
                    state.copy(history = state.history.copy(isLoadingMore = false, hasMore = false))
                }
            }
        }
    }

    /** 删除单条历史；失败时保留原记录并提示。 */
    fun onHistoryDelete(item: HistoryItem) {
        if (activeMid == null) return
        viewModelScope.launch {
            val requestEpoch = authRepository.currentAuthEpoch()
            when (val result = callResult { libraryRepository.deleteHistory(item.bvid) }) {
                is AppResult.Success -> _effects.send(ProfileEffect.Message("已删除"))
                is AppResult.Failure -> {
                    if (handleAuthFailure(result.error, requestEpoch)) return@launch
                    _effects.send(ProfileEffect.Message(failureText("删除失败", result.error)))
                }
            }
        }
    }

    /** 请求清空历史；由页面弹出确认对话框。 */
    fun onRequestClearHistory() {
        if (_uiState.value.history.items.isEmpty() || _uiState.value.isClearingHistory) return
        _uiState.update { it.copy(showClearHistoryDialog = true) }
    }

    /** 关闭清空历史确认对话框。 */
    fun onDismissClearHistoryDialog() {
        if (_uiState.value.isClearingHistory) return
        _uiState.update { it.copy(showClearHistoryDialog = false) }
    }

    /** 确认清空历史；成功清空本地展示，失败保留记录。 */
    fun onConfirmClearHistory() {
        if (_uiState.value.isClearingHistory) return
        _uiState.update { it.copy(isClearingHistory = true) }
        viewModelScope.launch {
            val requestEpoch = authRepository.currentAuthEpoch()
            when (val result = callResult { libraryRepository.clearHistory() }) {
                is AppResult.Success -> {
                    resetHistoryLimit()
                    _uiState.update { state ->
                        state.copy(
                            showClearHistoryDialog = false,
                            isClearingHistory = false,
                            history = state.history.copy(
                                items = emptyList(),
                                isLoading = false,
                                isRefreshing = false,
                                isLoadingMore = false,
                                hasMore = false,
                                error = null,
                                isOffline = false,
                            ),
                        )
                    }
                    _effects.send(ProfileEffect.Message("已清空历史"))
                }

                is AppResult.Failure -> {
                    val handled = handleAuthFailure(result.error, requestEpoch)
                    _uiState.update { state ->
                        state.copy(showClearHistoryDialog = false, isClearingHistory = false)
                    }
                    if (!handled) {
                        _effects.send(ProfileEffect.Message(failureText("清空失败", result.error)))
                    }
                }
            }
        }
    }

    // ---- 收藏 ----

    private fun ensureFolders(forceSync: Boolean) {
        if (foldersObserveJob?.isActive != true) startFoldersObserver()
        if (forceSync || !foldersInitialSyncDone) syncFavoriteFolders(activeMid ?: return, userRefresh = false)
    }

    private fun startFoldersObserver() {
        foldersObserveJob?.cancel()
        foldersObserveJob = viewModelScope.launch {
            libraryRepository.observeFavoriteFolders(FOLDERS_LIMIT)
                .catch { throwable ->
                    if (throwable is CancellationException) throw throwable
                    onFoldersFlowError(throwable)
                }
                .collect { folders -> onFolders(folders) }
        }
    }

    private fun onFoldersFlowError(throwable: Throwable) {
        val error = throwable.toAppError()
        _uiState.update { state ->
            state.copy(
                favorites = state.favorites.copy(
                    folders = state.favorites.folders.copy(
                        isLoading = false,
                        isRefreshing = false,
                        error = error.toUiMessage(),
                        isOffline = error.isOffline(),
                    ),
                ),
            )
        }
    }

    private fun onFolders(folders: List<FavoriteFolder>) {
        _uiState.update { state ->
            val current = state.favorites.folders
            val keepLoading = folders.isEmpty() && !foldersInitialSyncDone
            state.copy(
                favorites = state.favorites.copy(
                    folders = current.copy(
                        items = folders,
                        isLoading = if (keepLoading) current.isLoading else false,
                    ),
                ),
            )
        }
    }

    private fun syncFavoriteFolders(mid: Long, userRefresh: Boolean) {
        if (foldersSyncJob?.isActive == true) return
        if (activeMid != mid) return
        _uiState.update { state ->
            val folders = state.favorites.folders
            state.copy(
                favorites = state.favorites.copy(
                    folders = folders.copy(
                        isLoading = folders.items.isEmpty(),
                        isRefreshing = userRefresh && folders.items.isNotEmpty(),
                        error = if (userRefresh) null else folders.error,
                        isOffline = if (userRefresh) false else folders.isOffline,
                    ),
                ),
            )
        }
        foldersSyncJob = viewModelScope.launch {
            val requestEpoch = authRepository.currentAuthEpoch()
            when (val result = callResult { libraryRepository.syncFavoriteFolders(mid) }) {
                is AppResult.Success -> {
                    foldersInitialSyncDone = true
                    _uiState.update { state ->
                        state.copy(
                            favorites = state.favorites.copy(
                                folders = state.favorites.folders.copy(
                                    isLoading = false,
                                    isRefreshing = false,
                                    error = null,
                                    isOffline = false,
                                ),
                            ),
                        )
                    }
                }

                is AppResult.Failure -> {
                    if (handleAuthFailure(result.error, requestEpoch)) return@launch
                    foldersInitialSyncDone = true
                    val message = result.error.toUiMessage()
                    val offline = result.error.isOffline()
                    _uiState.update { state ->
                        state.copy(
                            favorites = state.favorites.copy(
                                folders = state.favorites.folders.copy(
                                    isLoading = false,
                                    isRefreshing = false,
                                    error = message,
                                    isOffline = offline,
                                ),
                            ),
                        )
                    }
                }
            }
        }
    }

    /** 进入收藏夹，加载其中条目并分页。 */
    fun onFolderClick(folder: FavoriteFolder) {
        if (_uiState.value.favorites.selectedFolder?.mediaId == folder.mediaId) return
        leaveFavoriteFolder()
        favoriteItemsLimit = PAGE_SIZE
        favoriteItemsLimitFlow = MutableStateFlow(PAGE_SIZE)
        hiddenFavoriteIndexes.clear()
        _uiState.update { state ->
            state.copy(
                favorites = state.favorites.copy(
                    selectedFolder = folder,
                    items = ProfileContentState(isLoading = true),
                ),
            )
        }
        ensureFavoriteItems(folder, forceSync = true)
    }

    /** 从收藏夹详情返回收藏夹列表。 */
    fun onFolderBack() {
        leaveFavoriteFolder()
        ensureFolders(forceSync = false)
    }

    private fun leaveFavoriteFolder() {
        favoriteItemsObserveJob?.cancel()
        favoriteItemsObserveJob = null
        favoriteItemsSyncJob?.cancel()
        favoriteItemsSyncJob = null
        favoriteItemsHasMoreJob?.cancel()
        favoriteItemsHasMoreJob = null
        favoriteItemsInitialSyncDone = false
        favoriteItemsLimit = PAGE_SIZE
        favoriteItemsLimitFlow = MutableStateFlow(PAGE_SIZE)
        hiddenFavoriteIndexes.clear()
        _uiState.update { state ->
            state.copy(
                favorites = state.favorites.copy(
                    selectedFolder = null,
                    items = ProfileContentState(),
                ),
            )
        }
    }

    private fun ensureFavoriteItems(folder: FavoriteFolder, forceSync: Boolean) {
        if (favoriteItemsObserveJob?.isActive != true) startFavoriteItemsObserver(folder)
        if (forceSync || !favoriteItemsInitialSyncDone) syncFavoriteItems(folder, userRefresh = false)
    }

    private fun startFavoriteItemsObserver(folder: FavoriteFolder) {
        val limitFlow = favoriteItemsLimitFlow
        val mediaId = folder.mediaId
        favoriteItemsObserveJob?.cancel()
        favoriteItemsObserveJob = viewModelScope.launch {
            limitFlow
                .flatMapLatest { limit -> libraryRepository.observeFavoriteItems(mediaId, limit, 0) }
                .catch { throwable ->
                    if (throwable is CancellationException) throw throwable
                    onFavoriteItemsFlowError(folder, throwable)
                }
                .collect { items -> onFavoriteItems(folder, items) }
        }
    }

    private fun onFavoriteItemsFlowError(folder: FavoriteFolder, throwable: Throwable) {
        val error = throwable.toAppError()
        updateFavoriteItems(folder) { items ->
            items.copy(
                isLoading = false,
                isRefreshing = false,
                error = error.toUiMessage(),
                isOffline = error.isOffline(),
            )
        }
    }

    private fun onFavoriteItems(folder: FavoriteFolder, items: List<FavoriteItem>) {
        val visible = items.filterNot { favoriteKey(it) in hiddenFavoriteIndexes }
        updateFavoriteItems(folder) { current ->
            val keepLoading = visible.isEmpty() && !favoriteItemsInitialSyncDone
            current.copy(
                items = visible,
                isLoading = if (keepLoading) current.isLoading else false,
            )
        }
    }

    private fun syncFavoriteItems(folder: FavoriteFolder, userRefresh: Boolean) {
        if (activeMid == null) return
        if (_uiState.value.favorites.selectedFolder?.mediaId != folder.mediaId) return
        if (favoriteItemsSyncJob?.isActive == true) return
        updateFavoriteItems(folder) { items ->
            items.copy(
                isLoading = items.items.isEmpty(),
                isRefreshing = userRefresh && items.items.isNotEmpty(),
                error = if (userRefresh) null else items.error,
                isOffline = if (userRefresh) false else items.isOffline,
            )
        }
        favoriteItemsSyncJob = viewModelScope.launch {
            val requestEpoch = authRepository.currentAuthEpoch()
            val result = callResult { libraryRepository.syncFavoriteItems(folder.mediaId) }
            if (_uiState.value.favorites.selectedFolder?.mediaId != folder.mediaId) return@launch
            when (result) {
                is AppResult.Success -> {
                    favoriteItemsInitialSyncDone = true
                    resetFavoriteItemsLimit()
                    updateFavoriteItems(folder) { items ->
                        items.copy(
                            isLoading = false,
                            isRefreshing = false,
                            error = null,
                            isOffline = false,
                        )
                    }
                    refreshFavoriteItemsHasMore(folder)
                }

                is AppResult.Failure -> {
                    if (handleAuthFailure(result.error, requestEpoch)) return@launch
                    favoriteItemsInitialSyncDone = true
                    val message = result.error.toUiMessage()
                    val offline = result.error.isOffline()
                    updateFavoriteItems(folder) { items ->
                        items.copy(
                            isLoading = false,
                            isRefreshing = false,
                            error = message,
                            isOffline = offline,
                        )
                    }
                }
            }
        }
    }

    private fun resetFavoriteItemsLimit() {
        if (favoriteItemsLimit == PAGE_SIZE && favoriteItemsLimitFlow.value == PAGE_SIZE) return
        favoriteItemsLimit = PAGE_SIZE
        favoriteItemsLimitFlow.value = PAGE_SIZE
    }

    private fun refreshFavoriteItemsHasMore(folder: FavoriteFolder) {
        val mid = activeMid ?: return
        val limit = favoriteItemsLimit
        favoriteItemsHasMoreJob?.cancel()
        favoriteItemsHasMoreJob = viewModelScope.launch {
            val page = try {
                libraryRepository.favoriteItemsPage(folder.mediaId, limit + 1, 0)
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Throwable) {
                return@launch
            }
            if (activeMid != mid || _uiState.value.favorites.selectedFolder?.mediaId != folder.mediaId) {
                return@launch
            }
            updateFavoriteItems(folder) { items -> items.copy(hasMore = page.size > limit) }
        }
    }

    /** 加载收藏夹下一页条目。 */
    fun onLoadMoreFavoriteItems() {
        val mid = activeMid ?: return
        val folder = _uiState.value.favorites.selectedFolder ?: return
        val state = _uiState.value.favorites.items
        if (state.isLoading || state.isRefreshing || state.isLoadingMore || !state.hasMore) return
        favoriteItemsHasMoreJob?.cancel()
        updateFavoriteItems(folder) { it.copy(isLoadingMore = true) }
        val currentLimit = favoriteItemsLimit
        val nextLimit = currentLimit + PAGE_SIZE
        viewModelScope.launch {
            val page = try {
                libraryRepository.favoriteItemsPage(folder.mediaId, nextLimit + 1, 0)
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Throwable) {
                if (activeMid == mid) updateFavoriteItems(folder) { it.copy(isLoadingMore = false) }
                _effects.send(ProfileEffect.Message("加载更多失败，请重试"))
                return@launch
            }
            if (activeMid != mid || _uiState.value.favorites.selectedFolder?.mediaId != folder.mediaId) {
                return@launch
            }
            if (page.size > currentLimit) {
                favoriteItemsLimit = nextLimit
                favoriteItemsLimitFlow.value = nextLimit
                updateFavoriteItems(folder) { items ->
                    items.copy(isLoadingMore = false, hasMore = page.size > nextLimit)
                }
            } else {
                updateFavoriteItems(folder) { items ->
                    items.copy(isLoadingMore = false, hasMore = false)
                }
            }
        }
    }

    /**
     * 取消收藏：先从列表隐藏，调用 [ActionRepository] 失败时恢复原位置并提示。
     * 成功后同步收藏夹条目并保留隐藏标记，直到离开该收藏夹。
     */
    fun onFavoriteUnfavorite(item: FavoriteItem) {
        if (activeMid == null) return
        val folder = _uiState.value.favorites.selectedFolder ?: return
        val key = favoriteKey(item)
        if (key in hiddenFavoriteIndexes) return
        val items = _uiState.value.favorites.items.items
        val index = items.indexOfFirst { favoriteKey(it) == key }
        if (index < 0) return
        hiddenFavoriteIndexes[key] = index
        updateFavoriteItems(folder) { state ->
            state.copy(items = state.items.filterNot { favoriteKey(it) == key })
        }
        viewModelScope.launch {
            val requestEpoch = authRepository.currentAuthEpoch()
            when (val result = callResult { libraryRepository.unfavorite(item) }) {
                is AppResult.Success -> {
                    _effects.send(ProfileEffect.Message("已取消收藏"))
                    syncFavoriteItems(folder, userRefresh = false)
                }

                is AppResult.Failure -> {
                    if (handleAuthFailure(result.error, requestEpoch)) return@launch
                    hiddenFavoriteIndexes.remove(key)
                    restoreFavoriteItem(folder, key, index, item)
                    _effects.send(ProfileEffect.Message(failureText("取消收藏失败", result.error)))
                }
            }
        }
    }

    private fun restoreFavoriteItem(
        folder: FavoriteFolder,
        key: String,
        index: Int,
        item: FavoriteItem,
    ) {
        if (_uiState.value.favorites.selectedFolder?.mediaId != folder.mediaId) return
        updateFavoriteItems(folder) { state ->
            val current = state.items
            if (current.any { favoriteKey(it) == key }) {
                state
            } else {
                val restored = current.toMutableList()
                restored.add(index.coerceIn(0, restored.size), item)
                state.copy(items = restored)
            }
        }
    }

    private fun updateFavoriteItems(
        folder: FavoriteFolder,
        transform: (ProfileContentState<FavoriteItem>) -> ProfileContentState<FavoriteItem>,
    ) {
        _uiState.update { state ->
            if (state.favorites.selectedFolder?.mediaId != folder.mediaId) {
                state
            } else {
                state.copy(
                    favorites = state.favorites.copy(items = transform(state.favorites.items)),
                )
            }
        }
    }

    // ---- 稍后再看 ----

    private fun ensureWatchLater(forceSync: Boolean) {
        if (watchLaterObserveJob?.isActive != true) startWatchLaterObserver()
        if (forceSync || !watchLaterInitialSyncDone) syncWatchLater(userRefresh = false)
    }

    private fun startWatchLaterObserver() {
        watchLaterObserveJob?.cancel()
        watchLaterObserveJob = viewModelScope.launch {
            libraryRepository.observeWatchLater(WATCH_LATER_LIMIT)
                .catch { throwable ->
                    if (throwable is CancellationException) throw throwable
                    onWatchLaterFlowError(throwable)
                }
                .collect { items -> onWatchLaterItems(items) }
        }
    }

    private fun onWatchLaterFlowError(throwable: Throwable) {
        val error = throwable.toAppError()
        _uiState.update { state ->
            state.copy(
                watchLater = state.watchLater.copy(
                    isLoading = false,
                    isRefreshing = false,
                    error = error.toUiMessage(),
                    isOffline = error.isOffline(),
                ),
            )
        }
    }

    private fun onWatchLaterItems(items: List<WatchLaterItem>) {
        val visible = items.filterNot { it.bvid in hiddenWatchLater }
        _uiState.update { state ->
            val current = state.watchLater
            val keepLoading = visible.isEmpty() && !watchLaterInitialSyncDone
            state.copy(
                watchLater = current.copy(
                    items = visible,
                    isLoading = if (keepLoading) current.isLoading else false,
                ),
            )
        }
    }

    private fun syncWatchLater(userRefresh: Boolean) {
        if (activeMid == null) return
        if (watchLaterSyncJob?.isActive == true) return
        _uiState.update { state ->
            val watchLater = state.watchLater
            state.copy(
                watchLater = watchLater.copy(
                    isLoading = watchLater.items.isEmpty(),
                    isRefreshing = userRefresh && watchLater.items.isNotEmpty(),
                    error = if (userRefresh) null else watchLater.error,
                    isOffline = if (userRefresh) false else watchLater.isOffline,
                ),
            )
        }
        watchLaterSyncJob = viewModelScope.launch {
            val requestEpoch = authRepository.currentAuthEpoch()
            when (val result = callResult { libraryRepository.syncWatchLater() }) {
                is AppResult.Success -> {
                    watchLaterInitialSyncDone = true
                    _uiState.update { state ->
                        state.copy(
                            watchLater = state.watchLater.copy(
                                isLoading = false,
                                isRefreshing = false,
                                error = null,
                                isOffline = false,
                            ),
                        )
                    }
                }

                is AppResult.Failure -> {
                    if (handleAuthFailure(result.error, requestEpoch)) return@launch
                    watchLaterInitialSyncDone = true
                    val message = result.error.toUiMessage()
                    val offline = result.error.isOffline()
                    _uiState.update { state ->
                        state.copy(
                            watchLater = state.watchLater.copy(
                                isLoading = false,
                                isRefreshing = false,
                                error = message,
                                isOffline = offline,
                            ),
                        )
                    }
                }
            }
        }
    }

    /** 移出稍后再看：乐观移除，失败恢复并提示，成功后提供撤销。 */
    fun onWatchLaterRemove(item: WatchLaterItem) {
        if (activeMid == null) return
        val key = item.bvid
        if (key in hiddenWatchLater) return
        val items = _uiState.value.watchLater.items
        val index = items.indexOfFirst { it.bvid == key }
        if (index < 0) return
        hiddenWatchLater[key] = index
        _uiState.update { state ->
            state.copy(
                watchLater = state.watchLater.copy(
                    items = state.watchLater.items.filterNot { it.bvid == key },
                ),
            )
        }
        viewModelScope.launch {
            val requestEpoch = authRepository.currentAuthEpoch()
            when (val result = callResult { libraryRepository.removeWatchLater(key) }) {
                is AppResult.Success -> {
                    _effects.send(
                        ProfileEffect.UndoableMessage(
                            text = "已移出稍后再看",
                            undo = ProfileUndo.WatchLater(item),
                        ),
                    )
                }

                is AppResult.Failure -> {
                    if (handleAuthFailure(result.error, requestEpoch)) return@launch
                    hiddenWatchLater.remove(key)
                    restoreWatchLaterItem(item, index)
                    _effects.send(ProfileEffect.Message(failureText("移除失败", result.error)))
                }
            }
        }
    }

    /** 处理 snackbar 的撤销操作。 */
    fun onUndo(undo: ProfileUndo) {
        when (undo) {
            is ProfileUndo.WatchLater -> undoWatchLater(undo.item)
        }
    }

    private fun undoWatchLater(item: WatchLaterItem) {
        if (activeMid == null) return
        viewModelScope.launch {
            val requestEpoch = authRepository.currentAuthEpoch()
            when (val result = callResult { libraryRepository.addWatchLater(item) }) {
                is AppResult.Success -> {
                    val index = hiddenWatchLater.remove(item.bvid)
                    restoreWatchLaterItem(item, index ?: _uiState.value.watchLater.items.size)
                }

                is AppResult.Failure -> {
                    if (handleAuthFailure(result.error, requestEpoch)) return@launch
                    _effects.send(ProfileEffect.Message(failureText("撤销失败", result.error)))
                }
            }
        }
    }

    private fun restoreWatchLaterItem(item: WatchLaterItem, index: Int) {
        _uiState.update { state ->
            val current = state.watchLater.items
            if (current.any { it.bvid == item.bvid }) {
                state
            } else {
                val restored = current.toMutableList()
                restored.add(index.coerceIn(0, restored.size), item)
                state.copy(watchLater = state.watchLater.copy(items = restored))
            }
        }
    }

    // ---- 退出登录 ----

    /** 打开退出登录确认对话框。 */
    fun onLogoutClick() {
        if (_uiState.value.account is ProfileAccount.LoggedIn) {
            _uiState.update { it.copy(showLogoutDialog = true) }
        }
    }

    /** 关闭退出登录确认对话框。 */
    fun onLogoutDismiss() {
        if (_uiState.value.isLoggingOut) return
        _uiState.update { it.copy(showLogoutDialog = false) }
    }

    /** 确认退出：清除账号会话与本地个人数据，然后回到访客页。 */
    fun onLogoutConfirm() {
        if (_uiState.value.isLoggingOut) return
        _uiState.update { it.copy(showLogoutDialog = false, isLoggingOut = true) }
        loggingOut = true
        viewModelScope.launch {
            var logoutFailed = false
            try {
                authRepository.logout()
            } catch (cancellation: CancellationException) {
                loggingOut = false
                throw cancellation
            } catch (_: Throwable) {
                logoutFailed = true
            }
            loggingOut = false
            if (logoutFailed && authRepository.authState.value !is AuthState.Guest) {
                _uiState.update { it.copy(isLoggingOut = false) }
                _effects.send(ProfileEffect.Message("退出登录失败，请重试"))
                return@launch
            }
            activeMid = null
            pendingTabAfterLogin = null
            resetContent(resetTab = true)
            _uiState.update { state ->
                state.copy(account = ProfileAccount.Guest, isLoggingOut = false)
            }
        }
    }

    // ---- 公共辅助 ----

    private fun resetContent(resetTab: Boolean) {
        profileJob?.cancel()
        profileJob = null
        historyObserveJob?.cancel()
        historyObserveJob = null
        historySyncJob?.cancel()
        historySyncJob = null
        historyHasMoreJob?.cancel()
        historyHasMoreJob = null
        foldersObserveJob?.cancel()
        foldersObserveJob = null
        foldersSyncJob?.cancel()
        foldersSyncJob = null
        favoriteItemsObserveJob?.cancel()
        favoriteItemsObserveJob = null
        favoriteItemsSyncJob?.cancel()
        favoriteItemsSyncJob = null
        favoriteItemsHasMoreJob?.cancel()
        favoriteItemsHasMoreJob = null
        watchLaterObserveJob?.cancel()
        watchLaterObserveJob = null
        watchLaterSyncJob?.cancel()
        watchLaterSyncJob = null

        historyLimit = PAGE_SIZE
        historyLimitFlow = MutableStateFlow(PAGE_SIZE)
        historyInitialSyncDone = false
        foldersInitialSyncDone = false
        favoriteItemsLimit = PAGE_SIZE
        favoriteItemsLimitFlow = MutableStateFlow(PAGE_SIZE)
        favoriteItemsInitialSyncDone = false
        watchLaterInitialSyncDone = false
        hiddenWatchLater.clear()
        hiddenFavoriteIndexes.clear()

        _uiState.update { state ->
            state.copy(
                selectedTab = if (resetTab) ProfileTab.History else state.selectedTab,
                history = ProfileContentState(),
                favorites = ProfileFavoritesState(),
                watchLater = ProfileContentState(),
                showLogoutDialog = false,
                showClearHistoryDialog = false,
                isClearingHistory = false,
                isLoggingOut = false,
            )
        }
    }

    private suspend fun handleAuthFailure(error: AppError, expectedEpoch: Long): Boolean {
        val authFailure = (error is AppError.Api && error.kind == ApiErrorKind.Unauthorized) ||
            (error is AppError.Http && error.status == 401)
        if (!authFailure) return false
        return try {
            authRepository.handleAuthError(error, expectedEpoch)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Throwable) {
            false
        }
    }

    private suspend fun <T> callResult(block: suspend () -> AppResult<T>): AppResult<T> = try {
        block()
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (throwable: Throwable) {
        AppResult.Failure(throwable.toAppError())
    }

    private fun AppError.isOffline(): Boolean =
        this is AppError.NetworkUnavailable || this is AppError.Timeout

    private fun failureText(prefix: String, error: AppError): String =
        "$prefix，${error.toUiMessage().description}"

    private fun favoriteKey(item: FavoriteItem): String = "${item.mediaId}:${item.bvid}"

    companion object {
        /**
         * 生产入口：把 core:data 的具体仓库适配为个人中心端口。
         *
         * @param authRepository 登录态与退出登录。
         * @param userRepository 用户资料。
         * @param libraryRepository 历史、收藏、稍后再看与本地缓存。
         * @param actionRepository 取消收藏的写操作入口。
         */
        fun factory(
            authRepository: AuthRepository,
            userRepository: UserRepository,
            libraryRepository: LibraryRepository,
            actionRepository: ActionRepository,
        ): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                ProfileViewModel(
                    authRepository = authRepository,
                    userRepository = CoreProfileUserRepository(userRepository),
                    libraryRepository = CoreProfileLibraryRepository(
                        library = libraryRepository,
                        action = actionRepository,
                    ),
                )
            }
        }
    }
}
