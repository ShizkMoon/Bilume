package app.bilume.core.data.message

import app.bilume.core.common.ApiErrorKind
import app.bilume.core.common.AppError
import app.bilume.core.common.AppException
import app.bilume.core.common.AppResult
import app.bilume.core.common.CursorPager
import app.bilume.core.common.DefaultDispatcherProvider
import app.bilume.core.common.DispatcherProvider
import app.bilume.core.common.PageResult
import app.bilume.core.common.runCatchingApp
import app.bilume.core.model.Conversation
import app.bilume.core.model.Message
import app.bilume.core.model.MessageDraft
import app.bilume.core.model.MessageKind
import app.bilume.core.model.MessageState
import app.bilume.core.network.T26Pending
import app.bilume.core.network.T26PendingApi
import app.bilume.core.network.UnfrozenT26PendingApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicLong

data class MessagePage(
    val messages: List<Message> = emptyList(),
    val nextCursor: String? = null,
    val end: Boolean = true,
)

data class MessageSendAck(
    val msgId: String? = null,
    val serverTimeSec: Long? = null,
)

/**
 * 私信端点端口（T26 未冻结）。默认实现委托 [UnfrozenT26PendingApi]，
 * 仅返回类型化失败，不发起任何未核实网络请求；冻结后只替换适配器。
 */
interface MessageEndpoint {
    suspend fun sessions(): AppResult<List<Conversation>>

    suspend fun messages(sessionId: String, cursor: String?): AppResult<MessagePage>

    suspend fun send(sessionId: String, text: String): AppResult<MessageSendAck>

    suspend fun unread(): AppResult<Int>
}

@OptIn(T26Pending::class)
class T26PendingMessageEndpoint(
    private val pending: T26PendingApi = UnfrozenT26PendingApi(),
) : MessageEndpoint {
    override suspend fun sessions(): AppResult<List<Conversation>> =
        when (val result = pending.imSessions()) {
            is AppResult.Failure -> AppResult.Failure(result.error)
            is AppResult.Success -> AppResult.Success(
                result.value.map { session ->
                    Conversation(
                        sessionId = session.sessionId,
                        peerMid = session.peerMid,
                        peerName = session.peerName,
                        avatarUrl = session.avatarUrl,
                        lastMessagePreview = session.lastMessagePreview,
                        lastTimeSec = session.lastTimeSec,
                        unreadCount = session.unreadCount,
                    )
                },
            )
        }

    override suspend fun messages(sessionId: String, cursor: String?): AppResult<MessagePage> =
        when (val result = pending.imMessages(sessionId, cursor)) {
            is AppResult.Failure -> AppResult.Failure(result.error)
            is AppResult.Success -> AppResult.Success(
                MessagePage(
                    messages = result.value.messages.map { message ->
                        Message(
                            msgId = message.msgId,
                            sessionId = message.sessionId.ifBlank { sessionId },
                            senderUid = message.senderUid,
                            timestampSec = message.timestampSec,
                            kind = message.kind,
                            content = message.content,
                            state = MessageState.Sent,
                            rawType = message.rawType,
                        )
                    },
                    nextCursor = result.value.nextCursor,
                    end = result.value.end,
                ),
            )
        }

    override suspend fun send(sessionId: String, text: String): AppResult<MessageSendAck> =
        when (val result = pending.imSend(sessionId, text)) {
            is AppResult.Failure -> AppResult.Failure(result.error)
            is AppResult.Success -> AppResult.Success(
                MessageSendAck(
                    msgId = result.value.msgId,
                    serverTimeSec = result.value.serverTimeSec,
                ),
            )
        }

    override suspend fun unread(): AppResult<Int> =
        when (val result = pending.imUnread()) {
            is AppResult.Failure -> AppResult.Failure(result.error)
            is AppResult.Success -> AppResult.Success(result.value.unread)
        }
}

/**
 * 私信仓库（docs/technical-design.md §5.11）。
 *
 * - 会话/消息分页、未读数走 [MessageEndpoint]（默认 T26 gated）；
 * - 发送采用本地 pending 状态机 Draft → Sending → Sent/Failed，失败保留草稿与 Failed 消息供重试；
 * - 草稿与 pending 仅保存在内存 StateFlow，不落盘敏感数据；退出登录调用 [clearLocalState]；
 * - 同一会话同一时刻只允许一个发送请求。
 */
@OptIn(T26Pending::class)
class MessageRepository(
    private val endpoint: MessageEndpoint = T26PendingMessageEndpoint(),
    private val dispatcherProvider: DispatcherProvider = DefaultDispatcherProvider(),
    private val clockSec: () -> Long = { System.currentTimeMillis() / 1000L },
) {
    private val lock = Any()
    private val inFlightSessions = HashSet<String>()
    private val localIdGenerator = AtomicLong(0L)

    private val _drafts = MutableStateFlow<Map<String, MessageDraft>>(emptyMap())
    val drafts: StateFlow<Map<String, MessageDraft>> = _drafts.asStateFlow()

    private val _pendingMessages = MutableStateFlow<List<Message>>(emptyList())
    val pendingMessages: StateFlow<List<Message>> = _pendingMessages.asStateFlow()

    fun draftFor(sessionId: String): MessageDraft? = _drafts.value[sessionId]

    fun saveDraft(sessionId: String, text: String, replyToMsgId: String? = null) {
        if (sessionId.isBlank()) return
        synchronized(lock) {
            _drafts.value = if (text.isBlank()) {
                _drafts.value - sessionId
            } else {
                _drafts.value + (sessionId to MessageDraft(
                    sessionId = sessionId,
                    text = text,
                    replyToMsgId = replyToMsgId,
                    updatedAtSec = clockSec(),
                ))
            }
        }
    }

    fun clearDraft(sessionId: String) {
        synchronized(lock) { _drafts.value = _drafts.value - sessionId }
    }

    fun clearAllDrafts() {
        synchronized(lock) { _drafts.value = emptyMap() }
    }

    fun discardFailed(localId: String) {
        synchronized(lock) {
            _pendingMessages.value = _pendingMessages.value.filterNot {
                it.localId == localId && it.state == MessageState.Failed
            }
        }
    }

    fun clearPending() {
        synchronized(lock) { _pendingMessages.value = emptyList() }
    }

    /** 退出登录/切换账号时清空内存草稿与 pending（不触碰网络）。 */
    fun clearLocalState() {
        synchronized(lock) {
            _drafts.value = emptyMap()
            _pendingMessages.value = emptyList()
        }
    }

    fun createMessagesPager(
        scope: CoroutineScope,
        sessionId: String,
    ): CursorPager<String, Message> = CursorPager(
        scope = scope,
        keyOf = ::messageKey,
        load = { cursor ->
            val page = when (val fetched = messages(sessionId, cursor)) {
                is AppResult.Success -> fetched.value
                is AppResult.Failure -> throw AppException(fetched.error)
            }
            val end = page.end || page.nextCursor.isNullOrBlank() || page.messages.isEmpty()
            PageResult(
                items = page.messages,
                nextKey = if (end) null else page.nextCursor,
                end = end,
            )
        },
        dispatcher = dispatcherProvider.io,
    )

    suspend fun sessions(): AppResult<List<Conversation>> = withContext(dispatcherProvider.io) {
        runCatchingApp {
            when (val result = endpoint.sessions()) {
                is AppResult.Success -> result.value
                is AppResult.Failure -> throw AppException(result.error)
            }
        }
    }

    suspend fun messages(sessionId: String, cursor: String? = null): AppResult<MessagePage> =
        withContext(dispatcherProvider.io) {
            runCatchingApp {
                when (val result = endpoint.messages(sessionId, cursor)) {
                    is AppResult.Success -> result.value
                    is AppResult.Failure -> throw AppException(result.error)
                }
            }
        }

    suspend fun unread(): AppResult<Int> = withContext(dispatcherProvider.io) {
        runCatchingApp {
            when (val result = endpoint.unread()) {
                is AppResult.Success -> result.value
                is AppResult.Failure -> throw AppException(result.error)
            }
        }
    }

    /**
     * 发送消息：本地插入 Sending pending，成功后替换为 Sent 并清理同内容草稿；
     * 失败保留 Failed pending 与草稿，供重试或丢弃；取消时移除 pending 并重抛取消。
     */
    suspend fun send(sessionId: String, text: String): AppResult<Message> {
        if (sessionId.isBlank()) {
            return AppResult.Failure(AppError.Unknown(IllegalArgumentException("sessionId 不能为空")))
        }
        if (text.isBlank()) {
            return AppResult.Failure(AppError.Unknown(IllegalArgumentException("消息内容不能为空")))
        }
        val local: Message
        synchronized(lock) {
            if (!inFlightSessions.add(sessionId)) {
                return AppResult.Failure(
                    AppError.Api(code = -1, message = "消息正在发送中", kind = ApiErrorKind.Unknown),
                )
            }
            val localId = "local-${localIdGenerator.incrementAndGet()}"
            local = Message(
                msgId = "",
                sessionId = sessionId,
                senderUid = 0L,
                timestampSec = clockSec(),
                kind = MessageKind.Text,
                content = text,
                state = MessageState.Sending,
                localId = localId,
            )
            _pendingMessages.value = _pendingMessages.value + local
        }
        return try {
            when (val result = endpoint.send(sessionId, text)) {
                is AppResult.Success -> {
                    val ack = result.value
                    val sent = local.copy(
                        msgId = ack.msgId?.takeIf { it.isNotBlank() } ?: local.localId.orEmpty(),
                        timestampSec = ack.serverTimeSec ?: local.timestampSec,
                        state = MessageState.Sent,
                    )
                    removePending(local.localId)
                    val currentDraft = _drafts.value[sessionId]
                    if (currentDraft != null && currentDraft.text == text) {
                        clearDraft(sessionId)
                    }
                    AppResult.Success(sent)
                }
                is AppResult.Failure -> {
                    markFailed(local.localId)
                    AppResult.Failure(result.error)
                }
            }
        } catch (cancellation: CancellationException) {
            removePending(local.localId)
            throw cancellation
        } catch (throwable: Throwable) {
            markFailed(local.localId)
            AppResult.Failure(AppError.Unknown(throwable))
        } finally {
            synchronized(lock) { inFlightSessions.remove(sessionId) }
        }
    }

    /** 重试一条 Failed pending 消息；原条目先移除，再走正常发送状态机。 */
    suspend fun retry(localId: String): AppResult<Message> {
        val failed = synchronized(lock) {
            _pendingMessages.value.firstOrNull { it.localId == localId && it.state == MessageState.Failed }
        } ?: return AppResult.Failure(AppError.Unknown(IllegalStateException("没有可重试的失败消息")))
        discardFailed(localId)
        return send(failed.sessionId, failed.content)
    }

    private fun removePending(localId: String?) {
        if (localId == null) return
        synchronized(lock) {
            _pendingMessages.value = _pendingMessages.value.filterNot { it.localId == localId }
        }
    }

    private fun markFailed(localId: String?) {
        if (localId == null) return
        synchronized(lock) {
            _pendingMessages.value = _pendingMessages.value.map { message ->
                if (message.localId == localId) message.copy(state = MessageState.Failed) else message
            }
        }
    }

    companion object {
        fun messageKey(message: Message): String = message.msgId.ifBlank {
            message.localId ?: "${message.sessionId}:${message.timestampSec}:${message.content}"
        }
    }
}
