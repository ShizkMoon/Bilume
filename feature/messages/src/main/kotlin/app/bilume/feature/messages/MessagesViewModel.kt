package app.bilume.feature.messages

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.bilume.core.auth.AuthState
import app.bilume.core.common.AppResult
import app.bilume.core.data.message.MessageRepository
import app.bilume.core.model.Conversation
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.ZoneId

/**
 * 会话列表状态持有者。
 *
 * - 登录态来自 [authState]：仅 [AuthState.LoggedIn] 请求 `MessageRepository.sessions()`；
 *   [AuthState.Guest] 显示登录引导并清理仓库内存态（草稿与 pending）；[AuthState.Unknown]
 *   和 [AuthState.Refreshing] 保持当前状态，避免刷新登录态时闪回登录页。
 * - 要求登录的接口错误回到登录引导；其他错误展示可重试错误态。
 * - 下拉刷新失败时保留已有会话列表，仅设置 [MessagesUiState.refreshError]；
 *   加载更多失败保留已有列表，通过 [MessagesUiState.loadMoreError] 提示。
 * - 会话已读（[MessageRepository.readRevision] 变化）后刷新会话列表未读行。
 */
class MessagesViewModel(
    private val repository: MessageRepository,
    private val authState: StateFlow<AuthState>,
    private val clockSec: () -> Long = { System.currentTimeMillis() / 1000L },
    private val zone: ZoneId = ZoneId.systemDefault(),
) : ViewModel() {

    private val _uiState = MutableStateFlow(MessagesUiState())
    val uiState: StateFlow<MessagesUiState> = _uiState.asStateFlow()

    private var loadJob: Job? = null
    private var loadMoreJob: Job? = null
    private var lastMid: Long? = null
    private var rawConversations: List<Conversation> = emptyList()

    init {
        viewModelScope.launch {
            authState.collect { auth -> onAuthChanged(auth) }
        }
        viewModelScope.launch {
            repository.readRevision.drop(1).collect {
                if (authState.value is AuthState.LoggedIn &&
                    _uiState.value.content is MessagesContent.Conversations
                ) {
                    refresh()
                }
            }
        }
    }

    /** 页面级重试：显示加载态重新请求会话。 */
    fun retry() {
        startLoad(showLoading = true, force = true)
    }

    /** 下拉刷新：保留已有列表，失败时只设置刷新错误提示。 */
    fun refresh() {
        startLoad(showLoading = false, force = false)
    }

    /** 加载更早一页会话（`end_ts` 游标分页）。 */
    fun loadMore() {
        val state = _uiState.value
        val cursor = state.nextCursor
        if (!state.hasMore || state.isLoadingMore || cursor.isNullOrBlank()) return
        if (state.content !is MessagesContent.Conversations) return
        if (loadJob?.isActive == true || loadMoreJob?.isActive == true) return
        if (authState.value !is AuthState.LoggedIn) return
        _uiState.update { it.copy(isLoadingMore = true, loadMoreError = null) }
        loadMoreJob = viewModelScope.launch {
            val nowSec = clockSec()
            val result = repository.sessions(cursor)
            _uiState.update { previous ->
                when (result) {
                    is AppResult.Success -> {
                        val page = result.value
                        rawConversations = (rawConversations + page.conversations)
                            .distinctBy { it.sessionId }
                        val items = rawConversations.toConversationUiList(nowSec = nowSec, zone = zone)
                        val next = page.nextCursor
                        val hasMore = !page.end && next != null && next != cursor
                        if (items.isEmpty()) {
                            MessagesUiState(content = MessagesContent.Empty)
                        } else {
                            previous.copy(
                                content = MessagesContent.Conversations(items),
                                nextCursor = next,
                                hasMore = hasMore,
                                isLoadingMore = false,
                                loadMoreError = null,
                            )
                        }
                    }

                    is AppResult.Failure -> {
                        val error = result.error
                        if (error.requiresMessageLogin()) {
                            rawConversations = emptyList()
                            MessagesUiState(content = MessagesContent.LoggedOut)
                        } else {
                            previous.copy(
                                isLoadingMore = false,
                                loadMoreError = error.toMessagesUiMessage(),
                            )
                        }
                    }
                }
            }
        }
    }

    /** 供两栏布局在选中会话时创建线程 ViewModel 的工厂。 */
    fun threadViewModelFactory(): ViewModelProvider.Factory =
        MessageThreadViewModel.factory(
            repository = repository,
            authState = authState,
            initialSessionId = null,
            initialPeerName = null,
        )

    private fun onAuthChanged(auth: AuthState) {
        when (auth) {
            is AuthState.LoggedIn -> {
                val midChanged = lastMid != auth.mid
                lastMid = auth.mid
                val content = _uiState.value.content
                if (midChanged ||
                    content is MessagesContent.LoggedOut ||
                    (content is MessagesContent.Loading && loadJob?.isActive != true)
                ) {
                    startLoad(showLoading = true, force = true)
                }
            }

            AuthState.Guest -> {
                lastMid = null
                loadJob?.cancel()
                loadJob = null
                loadMoreJob?.cancel()
                loadMoreJob = null
                rawConversations = emptyList()
                repository.clearLocalState()
                _uiState.value = MessagesUiState(content = MessagesContent.LoggedOut)
            }

            AuthState.Unknown, AuthState.Refreshing -> Unit
        }
    }

    private fun startLoad(showLoading: Boolean, force: Boolean) {
        if (loadJob?.isActive == true) {
            if (!force) return
            loadJob?.cancel()
            loadJob = null
        }
        val auth = authState.value
        if (auth !is AuthState.LoggedIn) {
            val content = when (auth) {
                AuthState.Guest -> MessagesContent.LoggedOut
                else -> MessagesContent.Loading
            }
            _uiState.value = MessagesUiState(content = content)
            return
        }
        loadMoreJob?.cancel()
        loadMoreJob = null
        val hadConversations = _uiState.value.content is MessagesContent.Conversations
        if (showLoading) {
            rawConversations = emptyList()
            _uiState.value = MessagesUiState(content = MessagesContent.Loading)
        } else {
            _uiState.update {
                it.copy(
                    isRefreshing = true,
                    refreshError = null,
                    isLoadingMore = false,
                    loadMoreError = null,
                )
            }
        }
        loadJob = viewModelScope.launch {
            val nowSec = clockSec()
            val result = repository.sessions()
            _uiState.update { previous ->
                when (result) {
                    is AppResult.Success -> {
                        val page = result.value
                        rawConversations = page.conversations
                        val items = rawConversations.toConversationUiList(nowSec = nowSec, zone = zone)
                        val hasMore = !page.end && page.nextCursor != null
                        if (items.isEmpty()) {
                            MessagesUiState(
                                content = MessagesContent.Empty,
                                nextCursor = page.nextCursor,
                                hasMore = hasMore,
                            )
                        } else {
                            MessagesUiState(
                                content = MessagesContent.Conversations(items),
                                nextCursor = page.nextCursor,
                                hasMore = hasMore,
                            )
                        }
                    }

                    is AppResult.Failure -> {
                        val error = result.error
                        when {
                            error.requiresMessageLogin() -> {
                                rawConversations = emptyList()
                                MessagesUiState(content = MessagesContent.LoggedOut)
                            }

                            !showLoading && hadConversations &&
                                previous.content is MessagesContent.Conversations ->
                                previous.copy(
                                    isRefreshing = false,
                                    refreshError = error.toMessagesUiMessage(),
                                )

                            else -> MessagesUiState(
                                content = MessagesContent.Error(error.toMessagesUiMessage()),
                            )
                        }
                    }
                }
            }
        }
    }

    companion object {
        /** 创建 [MessagesViewModel] 的工厂。 */
        fun factory(
            repository: MessageRepository,
            authState: StateFlow<AuthState>,
            clockSec: () -> Long = { System.currentTimeMillis() / 1000L },
            zone: ZoneId = ZoneId.systemDefault(),
        ): ViewModelProvider.Factory = viewModelFactory {
            initializer { MessagesViewModel(repository, authState, clockSec, zone) }
        }
    }
}
