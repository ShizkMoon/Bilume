package app.bilume.feature.messages

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.bilume.core.auth.AuthState
import app.bilume.core.common.AppResult
import app.bilume.core.data.message.MessageRepository
import app.bilume.core.model.Message
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.ZoneId

/**
 * 会话详情状态持有者。
 *
 * - [openSession] 切换会话：取消在途加载与发送、读取仓库中该会话的草稿、加载消息。
 * - 草稿仅通过 `MessageRepository.saveDraft` 保存在内存仓库；切换会话或重建 ViewModel 后由
 *   `draftFor(sessionId)` 恢复，不落盘。
 * - 发送与重试直接走 `MessageRepository.send/retry`：失败时保留草稿并展示错误提示；
 *   门禁期间发送失败明确说明消息未发送且草稿已保留，绝不伪造成功消息。
 * - 登录态变为 [AuthState.Guest] 时清理仓库内存态并回到登录引导。
 */
class MessageThreadViewModel(
    private val repository: MessageRepository,
    private val authState: StateFlow<AuthState>,
    initialSessionId: String? = null,
    initialPeerName: String? = null,
    private val clockSec: () -> Long = { System.currentTimeMillis() / 1000L },
    private val zone: ZoneId = ZoneId.systemDefault(),
) : ViewModel() {

    private val _uiState = MutableStateFlow(MessageThreadUiState())
    val uiState: StateFlow<MessageThreadUiState> = _uiState.asStateFlow()

    private var sessionInitialized = false
    private var currentSessionId: String? = null
    private var currentPeerName: String? = null
    private var serverMessages: List<Message> = emptyList()
    private var myMid: Long = 0L
    private var loadJob: Job? = null
    private var sendJob: Job? = null

    init {
        openSession(sessionId = initialSessionId, peerName = initialPeerName)
        viewModelScope.launch {
            repository.pendingMessages.collect { updateLoadedBubbles() }
        }
        viewModelScope.launch {
            authState.collect { auth -> onAuthChanged(auth) }
        }
    }

    /**
     * 打开或切换会话。
     *
     * 重复调用同一 sessionId 只更新 peerName，不重新请求消息；传 null/空白进入无会话状态。
     */
    fun openSession(sessionId: String?, peerName: String? = null) {
        val normalizedId = sessionId?.trim()?.takeIf { it.isNotEmpty() }
        val normalizedName = peerName?.trim()?.takeIf { it.isNotEmpty() }
        if (sessionInitialized && normalizedId == currentSessionId) {
            if (normalizedName != null && normalizedName != currentPeerName) {
                currentPeerName = normalizedName
                _uiState.update { it.copy(peerName = normalizedName) }
            }
            return
        }
        sessionInitialized = true
        currentSessionId = normalizedId
        currentPeerName = normalizedName
        loadJob?.cancel()
        loadJob = null
        sendJob?.cancel()
        sendJob = null
        serverMessages = emptyList()
        if (normalizedId == null) {
            myMid = 0L
            _uiState.value = MessageThreadUiState(
                sessionId = null,
                peerName = null,
                content = MessageThreadContent.NoSession,
                draftText = "",
                isSending = false,
                sendError = null,
            )
            return
        }
        val draft = repository.draftFor(normalizedId)?.text.orEmpty()
        when (val auth = authState.value) {
            is AuthState.LoggedIn -> {
                myMid = auth.mid
                _uiState.value = MessageThreadUiState(
                    sessionId = normalizedId,
                    peerName = normalizedName,
                    content = MessageThreadContent.Loading,
                    draftText = draft,
                    isSending = false,
                    sendError = null,
                )
                startLoad(force = true)
            }

            AuthState.Guest -> {
                myMid = 0L
                _uiState.value = MessageThreadUiState(
                    sessionId = normalizedId,
                    peerName = normalizedName,
                    content = MessageThreadContent.LoggedOut,
                    draftText = "",
                    isSending = false,
                    sendError = null,
                )
            }

            AuthState.Unknown, AuthState.Refreshing -> {
                myMid = 0L
                _uiState.value = MessageThreadUiState(
                    sessionId = normalizedId,
                    peerName = normalizedName,
                    content = MessageThreadContent.Loading,
                    draftText = draft,
                    isSending = false,
                    sendError = null,
                )
            }
        }
    }

    /** 页面级重试：重新加载当前会话消息。 */
    fun retryLoad() {
        startLoad(force = true)
    }

    /** 更新草稿；内容同步写入仓库内存，不写入磁盘。 */
    fun onDraftChange(text: String) {
        val session = currentSessionId ?: return
        val content = _uiState.value.content
        if (content is MessageThreadContent.LoggedOut || content is MessageThreadContent.NoSession) return
        repository.saveDraft(session, text)
        _uiState.update { it.copy(draftText = text, sendError = null) }
    }

    /** 发送当前草稿；空白内容与发送中状态直接忽略。 */
    fun onSend() {
        val session = currentSessionId ?: return
        val text = _uiState.value.draftText
        if (text.isBlank() || _uiState.value.isSending) return
        launchSend(session) { repository.send(session, text) }
    }

    /** 重试一条发送失败的 pending 消息。 */
    fun retryMessage(localId: String) {
        val session = currentSessionId ?: return
        if (localId.isBlank() || _uiState.value.isSending) return
        launchSend(session) { repository.retry(localId) }
    }

    /** 丢弃一条发送失败的 pending 消息（草稿不受影响）。 */
    fun discardMessage(localId: String) {
        if (localId.isBlank()) return
        repository.discardFailed(localId)
    }

    private fun onAuthChanged(auth: AuthState) {
        when (auth) {
            is AuthState.LoggedIn -> {
                val midChanged = myMid != auth.mid
                myMid = auth.mid
                val content = _uiState.value.content
                if (currentSessionId != null && (
                        midChanged ||
                            content is MessageThreadContent.LoggedOut ||
                            (content is MessageThreadContent.Loading && loadJob?.isActive != true)
                        )
                ) {
                    startLoad(force = true)
                }
            }

            AuthState.Guest -> {
                myMid = 0L
                loadJob?.cancel()
                loadJob = null
                sendJob?.cancel()
                sendJob = null
                repository.clearLocalState()
                val content = if (currentSessionId == null) {
                    MessageThreadContent.NoSession
                } else {
                    MessageThreadContent.LoggedOut
                }
                _uiState.update {
                    it.copy(
                        content = content,
                        draftText = "",
                        isSending = false,
                        sendError = null,
                    )
                }
            }

            AuthState.Unknown, AuthState.Refreshing -> Unit
        }
    }

    private fun startLoad(force: Boolean) {
        if (loadJob?.isActive == true) {
            if (!force) return
            loadJob?.cancel()
            loadJob = null
        }
        val session = currentSessionId
        if (session == null) {
            _uiState.update { it.copy(content = MessageThreadContent.NoSession) }
            return
        }
        val auth = authState.value
        if (auth !is AuthState.LoggedIn) {
            if (auth is AuthState.Guest) {
                _uiState.update {
                    it.copy(
                        content = MessageThreadContent.LoggedOut,
                        draftText = "",
                        isSending = false,
                        sendError = null,
                    )
                }
            }
            return
        }
        _uiState.update {
            it.copy(
                sessionId = session,
                content = MessageThreadContent.Loading,
                draftText = repository.draftFor(session)?.text.orEmpty(),
                isSending = false,
                sendError = null,
            )
        }
        loadJob = viewModelScope.launch {
            val result = repository.messages(session)
            val nowSec = clockSec()
            _uiState.update { latest ->
                when (result) {
                    is AppResult.Success -> {
                        serverMessages = result.value.messages
                        latest.copy(
                            content = MessageThreadContent.Loaded(
                                bubbles = buildMessageBubbles(
                                    serverMessages = serverMessages,
                                    pendingMessages = repository.pendingMessages.value,
                                    sessionId = session,
                                    myMid = myMid,
                                    nowSec = nowSec,
                                    zone = zone,
                                ),
                            ),
                        )
                    }

                    is AppResult.Failure -> {
                        val error = result.error
                        val content = when {
                            error.requiresMessageLogin() -> MessageThreadContent.LoggedOut
                            error.isMessageGate() -> MessageThreadContent.GateUnavailable
                            else -> MessageThreadContent.Error(error.toMessagesUiMessage())
                        }
                        latest.copy(content = content, isSending = false)
                    }
                }
            }
        }
    }

    private fun launchSend(session: String, request: suspend () -> AppResult<Message>) {
        if (_uiState.value.isSending || sendJob?.isActive == true) return
        _uiState.update { it.copy(isSending = true, sendError = null) }
        sendJob = viewModelScope.launch {
            val result = request()
            if (session != currentSessionId) return@launch
            handleSendResult(session, result)
        }
    }

    private fun handleSendResult(session: String, result: AppResult<Message>) {
        when (result) {
            is AppResult.Success -> {
                val sent = result.value
                val sentKey = MessageRepository.messageKey(sent)
                if (sent.sessionId == session &&
                    serverMessages.none { MessageRepository.messageKey(it) == sentKey }
                ) {
                    serverMessages = serverMessages + sent
                }
                val draft = repository.draftFor(session)?.text.orEmpty()
                _uiState.update { latest ->
                    val content = if (latest.sessionId == session &&
                        latest.content is MessageThreadContent.Loaded
                    ) {
                        MessageThreadContent.Loaded(
                            bubbles = buildMessageBubbles(
                                serverMessages = serverMessages,
                                pendingMessages = repository.pendingMessages.value,
                                sessionId = session,
                                myMid = myMid,
                                nowSec = clockSec(),
                                zone = zone,
                            ),
                        )
                    } else {
                        latest.content
                    }
                    latest.copy(
                        content = content,
                        isSending = false,
                        sendError = null,
                        draftText = draft,
                    )
                }
            }

            is AppResult.Failure -> {
                _uiState.update { latest ->
                    val message = result.error.toMessageSendUiMessage()
                    latest.copy(
                        isSending = false,
                        sendError = if (latest.content is MessageThreadContent.Loaded) null else message,
                    )
                }
            }
        }
    }

    private fun updateLoadedBubbles() {
        val state = _uiState.value
        val session = currentSessionId ?: return
        if (state.content !is MessageThreadContent.Loaded) return
        _uiState.value = state.copy(
            content = MessageThreadContent.Loaded(
                bubbles = buildMessageBubbles(
                    serverMessages = serverMessages,
                    pendingMessages = repository.pendingMessages.value,
                    sessionId = session,
                    myMid = myMid,
                    nowSec = clockSec(),
                    zone = zone,
                ),
            ),
        )
    }

    companion object {
        /** 创建 [MessageThreadViewModel] 的工厂；初始会话可为空。 */
        fun factory(
            repository: MessageRepository,
            authState: StateFlow<AuthState>,
            initialSessionId: String? = null,
            initialPeerName: String? = null,
            clockSec: () -> Long = { System.currentTimeMillis() / 1000L },
            zone: ZoneId = ZoneId.systemDefault(),
        ): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                MessageThreadViewModel(
                    repository = repository,
                    authState = authState,
                    initialSessionId = initialSessionId,
                    initialPeerName = initialPeerName,
                    clockSec = clockSec,
                    zone = zone,
                )
            }
        }
    }
}
