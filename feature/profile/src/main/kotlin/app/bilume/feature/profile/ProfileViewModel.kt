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
import app.bilume.core.model.HistoryItem
import app.bilume.core.model.WatchLaterItem
import app.bilume.core.offline.OfflineDownloads
import app.bilume.core.ui.toUiMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * 个人中心状态机。
 *
 * - 登录态来自 [AuthRepository]；[AuthState.Unknown] 时主动调用一次 `restore()`。
 * - 已登录时身份区（资料与关注数）、历史、稍后再看、收藏夹四个货架各自独立加载与重试，
 *   任一货架失败不阻塞其他货架或首屏。
 * - 货架数据优先展示本地 Flow 缓存，同时后台同步；同步失败保留已有条目并置错误态，
 *   由行内“重试”恢复。
 * - 离线货架来自 [ProfileOfflineRepository]；未注入时保持空列表并展示空态。
 */
class ProfileViewModel internal constructor(
    private val authRepository: AuthRepository,
    private val userRepository: ProfileUserRepository,
    private val libraryRepository: ProfileLibraryRepository,
    private val offlineRepository: ProfileOfflineRepository? = null,
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        ProfileUiState(offlineLoading = offlineRepository != null),
    )
    val uiState: StateFlow<ProfileUiState> = _uiState.asStateFlow()

    private var activeMid: Long? = null

    private var profileJob: Job? = null
    private var historyObserveJob: Job? = null
    private var historySyncJob: Job? = null
    private var toViewObserveJob: Job? = null
    private var toViewSyncJob: Job? = null
    private var favFoldersObserveJob: Job? = null
    private var favFoldersSyncJob: Job? = null
    private var offlineRefreshJob: Job? = null

    private var historyObserveFailed = false
    private var watchLaterObserveFailed = false
    private var favFoldersObserveFailed = false

    init {
        observeAuth()
        restoreIfUnknown()
        observeOffline()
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
                if (authRepository.authState.value is AuthState.Unknown &&
                    _uiState.value.account is ProfileAccount.Loading
                ) {
                    switchToGuest()
                }
            }
        }
    }

    private fun handleAuthState(state: AuthState) {
        when (state) {
            AuthState.Unknown, AuthState.Refreshing -> {
                if (_uiState.value.account !is ProfileAccount.LoggedIn) {
                    _uiState.update { it.copy(account = ProfileAccount.Loading) }
                }
            }

            AuthState.Guest -> {
                if (activeMid != null || _uiState.value.account != ProfileAccount.Guest) {
                    switchToGuest()
                }
            }

            is AuthState.LoggedIn -> handleLoggedIn(state)
        }
    }

    private fun handleLoggedIn(state: AuthState.LoggedIn) {
        val current = _uiState.value.account
        if (activeMid == state.mid && current is ProfileAccount.LoggedIn) {
            _uiState.update { value ->
                val account = value.account as? ProfileAccount.LoggedIn ?: return@update value
                value.copy(account = account.copy(uname = state.uname, avatarUrl = state.avatarUrl))
            }
            return
        }
        startAccount(state.mid, state.uname, state.avatarUrl)
    }

    private fun startAccount(mid: Long, uname: String, avatarUrl: String?) {
        activeMid = mid
        profileJob?.cancel()
        cancelShelfJobs()
        historyObserveFailed = false
        watchLaterObserveFailed = false
        favFoldersObserveFailed = false
        _uiState.update { state ->
            state.copy(
                account = ProfileAccount.LoggedIn(
                    mid = mid,
                    uname = uname,
                    avatarUrl = avatarUrl,
                    profile = null,
                    isLoadingProfile = true,
                    profileError = null,
                ),
                history = ProfilePreviewState(),
                toView = ProfilePreviewState(),
                favFolders = ProfilePreviewState(),
            )
        }
        loadProfile(mid)
        observeHistory(mid)
        observeWatchLater(mid)
        observeFavoriteFolders(mid)
        syncHistory(mid)
        syncWatchLater(mid)
        syncFavoriteFolders(mid)
    }

    private fun switchToGuest() {
        activeMid = null
        profileJob?.cancel()
        cancelShelfJobs()
        historyObserveFailed = false
        watchLaterObserveFailed = false
        favFoldersObserveFailed = false
        _uiState.update { state ->
            state.copy(
                account = ProfileAccount.Guest,
                history = ProfilePreviewState(loading = false),
                toView = ProfilePreviewState(loading = false),
                favFolders = ProfilePreviewState(loading = false),
            )
        }
    }

    private fun cancelShelfJobs() {
        historyObserveJob?.cancel()
        historySyncJob?.cancel()
        toViewObserveJob?.cancel()
        toViewSyncJob?.cancel()
        favFoldersObserveJob?.cancel()
        favFoldersSyncJob?.cancel()
    }

    // ---- 身份区 ----

    private fun loadProfile(mid: Long) {
        profileJob?.cancel()
        _uiState.update { state ->
            val account = state.account
            if (account is ProfileAccount.LoggedIn && account.mid == mid) {
                state.copy(account = account.copy(isLoadingProfile = true, profileError = null))
            } else {
                state
            }
        }
        profileJob = viewModelScope.launch {
            val requestEpoch = authRepository.currentAuthEpoch()
            when (val result = callResult { userRepository.profile(mid) }) {
                is AppResult.Success -> if (activeMid == mid) {
                    _uiState.update { state ->
                        val account = state.account
                        if (account is ProfileAccount.LoggedIn && account.mid == mid) {
                            state.copy(
                                account = account.copy(
                                    profile = result.value,
                                    isLoadingProfile = false,
                                    profileError = null,
                                ),
                            )
                        } else {
                            state
                        }
                    }
                }

                is AppResult.Failure -> {
                    if (handleAuthFailure(result.error, requestEpoch)) return@launch
                    if (activeMid == mid) {
                        _uiState.update { state ->
                            val account = state.account
                            if (account is ProfileAccount.LoggedIn && account.mid == mid) {
                                state.copy(
                                    account = account.copy(
                                        isLoadingProfile = false,
                                        profileError = result.error.toUiMessage(),
                                    ),
                                )
                            } else {
                                state
                            }
                        }
                    }
                }
            }
        }
    }

    fun onRetryProfile() {
        val account = _uiState.value.account as? ProfileAccount.LoggedIn ?: return
        loadProfile(account.mid)
    }

    // ---- 历史货架 ----

    private fun observeHistory(mid: Long) {
        historyObserveJob?.cancel()
        historyObserveFailed = false
        historyObserveJob = viewModelScope.launch {
            libraryRepository.observeHistory(SHELF_MAX_COUNT)
                .catch { throwable ->
                    if (throwable is CancellationException) throw throwable
                    if (activeMid == mid) {
                        historyObserveFailed = true
                        updateHistory { it.copy(loading = false, error = throwable.toAppError().toUiMessage()) }
                    }
                }
                .collect { items ->
                    if (activeMid != mid) return@collect
                    updateHistory { it.copy(items = items.take(SHELF_MAX_COUNT)) }
                }
        }
    }

    private fun syncHistory(mid: Long) {
        if (historySyncJob?.isActive == true) return
        updateHistory { it.copy(loading = true, error = if (historyObserveFailed) it.error else null) }
        historySyncJob = viewModelScope.launch {
            val requestEpoch = authRepository.currentAuthEpoch()
            when (val result = callResult { libraryRepository.syncHistory() }) {
                is AppResult.Success -> if (activeMid == mid) {
                    updateHistory { it.copy(loading = false, error = if (historyObserveFailed) it.error else null) }
                }

                is AppResult.Failure -> {
                    if (handleAuthFailure(result.error, requestEpoch)) return@launch
                    if (activeMid == mid) {
                        updateHistory { it.copy(loading = false, error = result.error.toUiMessage()) }
                    }
                }
            }
        }
    }

    fun onRetryHistory() {
        val mid = activeMid ?: return
        if (historyObserveJob?.isActive != true) observeHistory(mid)
        syncHistory(mid)
    }

    // ---- 稍后再看货架 ----

    private fun observeWatchLater(mid: Long) {
        toViewObserveJob?.cancel()
        watchLaterObserveFailed = false
        toViewObserveJob = viewModelScope.launch {
            libraryRepository.observeWatchLater(SHELF_MAX_COUNT)
                .catch { throwable ->
                    if (throwable is CancellationException) throw throwable
                    if (activeMid == mid) {
                        watchLaterObserveFailed = true
                        updateWatchLater { it.copy(loading = false, error = throwable.toAppError().toUiMessage()) }
                    }
                }
                .collect { items ->
                    if (activeMid != mid) return@collect
                    updateWatchLater { it.copy(items = items.take(SHELF_MAX_COUNT)) }
                }
        }
    }

    private fun syncWatchLater(mid: Long) {
        if (toViewSyncJob?.isActive == true) return
        updateWatchLater { it.copy(loading = true, error = if (watchLaterObserveFailed) it.error else null) }
        toViewSyncJob = viewModelScope.launch {
            val requestEpoch = authRepository.currentAuthEpoch()
            when (val result = callResult { libraryRepository.syncWatchLater() }) {
                is AppResult.Success -> if (activeMid == mid) {
                    updateWatchLater { it.copy(loading = false, error = if (watchLaterObserveFailed) it.error else null) }
                }

                is AppResult.Failure -> {
                    if (handleAuthFailure(result.error, requestEpoch)) return@launch
                    if (activeMid == mid) {
                        updateWatchLater { it.copy(loading = false, error = result.error.toUiMessage()) }
                    }
                }
            }
        }
    }

    fun onRetryWatchLater() {
        val mid = activeMid ?: return
        if (toViewObserveJob?.isActive != true) observeWatchLater(mid)
        syncWatchLater(mid)
    }

    // ---- 收藏夹货架 ----

    private fun observeFavoriteFolders(mid: Long) {
        favFoldersObserveJob?.cancel()
        favFoldersObserveFailed = false
        favFoldersObserveJob = viewModelScope.launch {
            libraryRepository.observeFavoriteFolders(SHELF_MAX_COUNT)
                .map { folders -> folders.take(SHELF_MAX_COUNT).map(FavoriteFolder::toProfileFavoriteFolder) }
                .catch { throwable ->
                    if (throwable is CancellationException) throw throwable
                    if (activeMid == mid) {
                        favFoldersObserveFailed = true
                        updateFavoriteFolders {
                            it.copy(loading = false, error = throwable.toAppError().toUiMessage())
                        }
                    }
                }
                .collect { folders ->
                    if (activeMid != mid) return@collect
                    updateFavoriteFolders { it.copy(items = folders) }
                }
        }
    }

    private fun syncFavoriteFolders(mid: Long) {
        if (favFoldersSyncJob?.isActive == true) return
        updateFavoriteFolders { it.copy(loading = true, error = if (favFoldersObserveFailed) it.error else null) }
        favFoldersSyncJob = viewModelScope.launch {
            val requestEpoch = authRepository.currentAuthEpoch()
            when (val result = callResult { libraryRepository.syncFavoriteFolders(mid) }) {
                is AppResult.Success -> if (activeMid == mid) {
                    updateFavoriteFolders {
                        it.copy(loading = false, error = if (favFoldersObserveFailed) it.error else null)
                    }
                }

                is AppResult.Failure -> {
                    if (handleAuthFailure(result.error, requestEpoch)) return@launch
                    if (activeMid == mid) {
                        updateFavoriteFolders { it.copy(loading = false, error = result.error.toUiMessage()) }
                    }
                }
            }
        }
    }

    fun onRetryFavoriteFolders() {
        val mid = activeMid ?: return
        if (favFoldersObserveJob?.isActive != true) observeFavoriteFolders(mid)
        syncFavoriteFolders(mid)
    }

    // ---- 刷新 ----

    fun onRefresh() {
        val mid = activeMid ?: return
        loadProfile(mid)
        if (historyObserveJob?.isActive != true) observeHistory(mid)
        if (toViewObserveJob?.isActive != true) observeWatchLater(mid)
        if (favFoldersObserveJob?.isActive != true) observeFavoriteFolders(mid)
        syncHistory(mid)
        syncWatchLater(mid)
        syncFavoriteFolders(mid)
        refreshOffline()
    }

    // ---- 离线货架 ----

    private fun observeOffline() {
        val repository = offlineRepository ?: return
        refreshOffline()
        viewModelScope.launch {
            repository.loading
                .distinctUntilChanged()
                .catch { throwable ->
                    if (throwable is CancellationException) throw throwable
                    emit(false)
                }
                .collect { loading ->
                    _uiState.update { it.copy(offlineLoading = loading) }
                }
        }
        viewModelScope.launch {
            repository.items
                .distinctUntilChanged()
                .catch { throwable ->
                    if (throwable is CancellationException) throw throwable
                    _uiState.update {
                        it.copy(offline = emptyList(), offlineUsedBytes = 0L, offlineLoading = false)
                    }
                }
                .collect { items ->
                    _uiState.update { it.copy(offline = items) }
                }
        }
        viewModelScope.launch {
            repository.usedBytes
                .distinctUntilChanged()
                .catch { throwable ->
                    if (throwable is CancellationException) throw throwable
                    _uiState.update { it.copy(offlineUsedBytes = 0L) }
                }
                .collect { usedBytes ->
                    _uiState.update { it.copy(offlineUsedBytes = usedBytes) }
                }
        }
    }

    private fun refreshOffline() {
        val repository = offlineRepository ?: return
        if (offlineRefreshJob?.isActive == true) return
        offlineRefreshJob = viewModelScope.launch {
            try {
                repository.refresh()
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Throwable) {
                // 刷新失败时保留现有离线货架，下一次刷新再重试。
            }
        }
    }

    // ---- 状态更新 ----

    private fun updateHistory(transform: (ProfilePreviewState<HistoryItem>) -> ProfilePreviewState<HistoryItem>) {
        _uiState.update { it.copy(history = transform(it.history)) }
    }

    private fun updateWatchLater(
        transform: (ProfilePreviewState<WatchLaterItem>) -> ProfilePreviewState<WatchLaterItem>,
    ) {
        _uiState.update { it.copy(toView = transform(it.toView)) }
    }

    private fun updateFavoriteFolders(
        transform: (ProfilePreviewState<ProfileFavoriteFolder>) -> ProfilePreviewState<ProfileFavoriteFolder>,
    ) {
        _uiState.update { it.copy(favFolders = transform(it.favFolders)) }
    }

    // ---- 通用错误处理 ----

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

    companion object {
        /**
         * 生产入口：把 core:data 的具体仓库适配为个人中心端口。
         *
         * @param authRepository 登录态与登录失效处理。
         * @param userRepository 用户空间资料与关注数。
         * @param libraryRepository 历史、收藏夹与稍后再看。
         * @param actionRepository 保留参数以兼容现有应用容器调用；个人页不再发起收藏写操作。
         * @param offlineDownloads 离线下载管理器；提供后离线货架展示已完成条目与占用空间。
         */
        fun factory(
            authRepository: AuthRepository,
            userRepository: UserRepository,
            libraryRepository: LibraryRepository,
            @Suppress("UNUSED_PARAMETER") actionRepository: ActionRepository? = null,
            offlineDownloads: OfflineDownloads? = null,
        ): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                ProfileViewModel(
                    authRepository = authRepository,
                    userRepository = CoreProfileUserRepository(userRepository),
                    libraryRepository = CoreProfileLibraryRepository(libraryRepository),
                    offlineRepository = offlineDownloads?.let(::CoreProfileOfflineRepository),
                )
            }
        }
    }
}
