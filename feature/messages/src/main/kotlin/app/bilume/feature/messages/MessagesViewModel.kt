package app.bilume.feature.messages

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.bilume.core.auth.AuthState
import app.bilume.core.common.AppResult
import app.bilume.core.data.message.MessageRepository
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.ZoneId

/**
 * 会话列表状态持有者。
 *
 * - 登录态来自 [authState]：仅 [AuthState.LoggedIn] 请求 `MessageRepository.sessions()`；
 *   [AuthState.Guest] 显示登录引导并清理仓库内存态（草稿与 pending）；[AuthState.Unknown]
 *   和 [AuthState.Refreshing] 保持当前状态，避免刷新登录态时闪回登录页。
 * - 门禁错误单独映射为“私信接口待校验，暂不可用”；要求登录的接口错误也回到登录引导。
 * - 下拉刷新失败时保留已有会话列表，仅设置 [MessagesUiState.refreshError]。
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
    private var lastMid: Long? = null

    init {
        viewModelScope.launch {
            authState.collect { auth -> onAuthChanged(auth) }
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
        val hadConversations = _uiState.value.content is MessagesContent.Conversations
        if (showLoading) {
            _uiState.value = MessagesUiState(content = MessagesContent.Loading)
        } else {
            _uiState.update { it.copy(isRefreshing = true, refreshError = null) }
        }
        loadJob = viewModelScope.launch {
            val nowSec = clockSec()
            val result = repository.sessions()
            _uiState.update { previous ->
                when (result) {
                    is AppResult.Success -> {
                        val items = result.value.toConversationUiList(nowSec = nowSec, zone = zone)
                        if (items.isEmpty()) {
                            MessagesUiState(content = MessagesContent.Empty)
                        } else {
                            MessagesUiState(content = MessagesContent.Conversations(items))
                        }
                    }

                    is AppResult.Failure -> {
                        val error = result.error
                        when {
                            error.requiresMessageLogin() -> MessagesUiState(
                                content = MessagesContent.LoggedOut,
                            )

                            !showLoading && hadConversations &&
                                previous.content is MessagesContent.Conversations ->
                                previous.copy(
                                    isRefreshing = false,
                                    refreshError = error.toMessagesUiMessage(),
                                )

                            error.isMessageGate() -> MessagesUiState(
                                content = MessagesContent.GateUnavailable,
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
