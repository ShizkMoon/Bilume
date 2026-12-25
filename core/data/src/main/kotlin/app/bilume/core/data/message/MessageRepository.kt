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
import app.bilume.core.model.ConversationPage
import app.bilume.core.model.Message
import app.bilume.core.model.MessageDraft
import app.bilume.core.model.MessageKind
import app.bilume.core.model.MessageSendResult
import app.bilume.core.model.MessageState
import app.bilume.core.network.BiliApi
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
    val oldestSeqno: Long? = null,
    val newestSeqno: Long? = null,
)

data class MessageSendAck(
    val msgId: String? = null,
    val serverTimeSec: Long? = null,
)

/**
 * 私信端点端口：由 [BiliMessageEndpoint] 接入 B 站 Web IM 接口，测试可替换为假实现。
 */
interface MessageEndpoint {
    suspend fun sessions(cursor: String? = null): AppResult<ConversationPage>

    /** 取比 [cursor]（`end_seqno`）更早的一段历史。 */
    suspend fun messages(sessionId: String, cursor: String?): AppResult<MessagePage>

    /** 发送后补取比 [beginSeqno] 更新的消息（`begin_seqno`）。 */
    suspend fun messagesAfter(sessionId: String, beginSeqno: Long): AppResult<MessagePage>

    suspend fun send(sessionId: String, text: String): AppResult<MessageSendAck>

    suspend fun markRead(sessionId: String, ackSeqno: Long): AppResult<Unit>

    suspend fun unread(): AppResult<Int>
}

/**
 * B 站 Web IM 端点适配器。
 *
 * 会话/消息/发送/已读/未读全部映射到 [BiliApi] 的私信方法；会话 ID 即 `talker_id`，
 * 非数字会话 ID 返回解析失败而不是静默请求。
 */
class BiliMessageEndpoint(
    private val api: BiliApi,
) : MessageEndpoint {
    override suspend fun sessions(cursor: String?): AppResult<ConversationPage> {
        val endTsMicros = cursor?.trim()?.takeIf { it.isNotEmpty() }?.toLongOrNull()
        if (cursor?.isNotBlank() == true && endTsMicros == null) {
            return AppResult.Failure(AppError.Parse(SESSION_PATH, "会话游标不是微秒时间戳"))
        }
        return when (val result = api.messageSessions(endTsMicros)) {
            is AppResult.Failure -> AppResult.Failure(result.error)
            is AppResult.Success -> AppResult.Success(result.value)
        }
    }

    override suspend fun messages(sessionId: String, cursor: String?): AppResult<MessagePage> {
        val talkerId = sessionId.toLongOrNull()
            ?: return AppResult.Failure(AppError.Parse(SESSION_PATH, "无效会话 ID"))
        val beforeSeqno = cursor?.trim()?.takeIf { it.isNotEmpty() }?.toLongOrNull()
        if (cursor?.isNotBlank() == true && beforeSeqno == null) {
            return AppResult.Failure(AppError.Parse(MESSAGE_PATH, "消息游标不是序列号"))
        }
        return when (
            val result = api.messageHistory(
                talkerId = talkerId,
                beforeSeqno = beforeSeqno,
                afterSeqno = null,
            )
        ) {
            is AppResult.Failure -> AppResult.Failure(result.error)
            is AppResult.Success -> AppResult.Success(result.value.toPage())
        }
    }

    override suspend fun messagesAfter(
        sessionId: String,
        beginSeqno: Long,
    ): AppResult<MessagePage> {
        val talkerId = sessionId.toLongOrNull()
            ?: return AppResult.Failure(AppError.Parse(SESSION_PATH, "无效会话 ID"))
        return when (
            val result = api.messageHistory(
                talkerId = talkerId,
                beforeSeqno = null,
                afterSeqno = beginSeqno,
            )
        ) {
            is AppResult.Failure -> AppResult.Failure(result.error)
            is AppResult.Success -> AppResult.Success(result.value.toPage(newerOnly = true))
        }
    }

    override suspend fun send(sessionId: String, text: String): AppResult<MessageSendAck> {
        val receiverId = sessionId.toLongOrNull()
            ?: return AppResult.Failure(AppError.Parse(SESSION_PATH, "无效会话 ID"))
        return when (val result = api.messageSend(receiverId, text)) {
            is AppResult.Failure -> AppResult.Failure(result.error)
            is AppResult.Success -> AppResult.Success(
                MessageSendAck(
                    msgId = result.value.msgId,
                    serverTimeSec = result.value.serverTimeSec,
                ),
            )
        }
    }

    override suspend fun markRead(sessionId: String, ackSeqno: Long): AppResult<Unit> {
        val talkerId = sessionId.toLongOrNull()
            ?: return AppResult.Failure(AppError.Parse(SESSION_PATH, "无效会话 ID"))
        return api.messageAck(talkerId, ackSeqno)
    }

    override suspend fun unread(): AppResult<Int> = api.messageUnread()

    private fun app.bilume.core.model.MessageHistoryPage.toPage(
        newerOnly: Boolean = false,
    ): MessagePage {
        val oldest = oldestSeqno
        val end = newerOnly || !hasMore || oldest == null
        return MessagePage(
            messages = messages,
            nextCursor = if (end) null else oldest.toString(),
            end = end,
            oldestSeqno = oldestSeqno,
            newestSeqno = newestSeqno,
        )
    }

    private companion object {
        const val SESSION_PATH = "message.session"
        const val MESSAGE_PATH = "message.history"
    }
}

/**
 * 私信仓库（docs/technical-design.md §5.11）。
 *
 * - 会话/消息分页、已读、未读数走 [MessageEndpoint]（默认 [BiliMessageEndpoint]）；
 * - 发送采用本地 pending 状态机 Draft → Sending → Sent/Failed，失败保留草稿与 Failed 消息供重试；
 * - 草稿与 pending 仅保存在内存 StateFlow，不落盘敏感数据；退出登录调用 [clearLocalState]；
 * - 同一会话同一时刻只允许一个发送请求。
 */
class MessageRepository(
    private val endpoint: MessageEndpoint,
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

    private val _unreadCount = MutableStateFlow(0)
    val unreadCount: StateFlow<Int> = _unreadCount.asStateFlow()

    private val _readRevision = MutableStateFlow(0L)
    val readRevision: StateFlow<Long> = _readRevision.asStateFlow()

    fun draftFor(sessionId: String): MessageDraft? = _drafts.value[sessionId]

    fun saveDraft(sessionId: String, text: String, replyToMsgId: String? = null) {
        if (sessionId.isBlank()) return
        synchronized(lock) {
            _drafts.value = if (text.isBlank()) {
                _drafts.value - sessionId
            } else {
                _drafts.value + (
                    sessionId to MessageDraft(
                        sessionId = sessionId,
                        text = text,
                        replyToMsgId = replyToMsgId,
                        updatedAtSec = clockSec(),
                    )
                    )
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

    fun resetUnread() {
        _unreadCount.value = 0
    }

    /** 退出登录/切换账号时清空内存草稿、pending 与未读（不触碰网络）。 */
    fun clearLocalState() {
        synchronized(lock) {
            _drafts.value = emptyMap()
            _pendingMessages.value = emptyList()
        }
        resetUnread()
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

    suspend fun sessions(cursor: String? = null): AppResult<ConversationPage> =
        withContext(dispatcherProvider.io) {
            runCatchingApp {
                when (val result = endpoint.sessions(cursor)) {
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

    suspend fun messagesAfter(sessionId: String, beginSeqno: Long): AppResult<MessagePage> =
        withContext(dispatcherProvider.io) {
            runCatchingApp {
                when (val result = endpoint.messagesAfter(sessionId, beginSeqno)) {
                    is AppResult.Success -> result.value
                    is AppResult.Failure -> throw AppException(result.error)
                }
            }
        }

    /** 刷新未读总数并写入 [unreadCount]；失败时不覆盖已有值。 */
    suspend fun refreshUnread(): AppResult<Int> = withContext(dispatcherProvider.io) {
        runCatchingApp {
            when (val result = endpoint.unread()) {
                is AppResult.Success -> {
                    _unreadCount.value = result.value.coerceAtLeast(0)
                    result.value.coerceAtLeast(0)
                }

                is AppResult.Failure -> throw AppException(result.error)
            }
        }
    }

    suspend fun unread(): AppResult<Int> = refreshUnread()

    /**
     * 标记会话已读。成功后递增 [readRevision] 让会话列表刷新未读行，并尽力刷新未读总数；
     * 未读刷新失败不影响已读成功结果。
     */
    suspend fun markRead(sessionId: String, ackSeqno: Long): AppResult<Unit> =
        withContext(dispatcherProvider.io) {
            runCatchingApp {
                when (val result = endpoint.markRead(sessionId, ackSeqno)) {
                    is AppResult.Success -> Unit
                    is AppResult.Failure -> throw AppException(result.error)
                }
                _readRevision.value = _readRevision.value + 1L
                when (val refreshed = endpoint.unread()) {
                    is AppResult.Success -> _unreadCount.value = refreshed.value.coerceAtLeast(0)
                    is AppResult.Failure -> Unit
                }
            }
        }

    /**
     * 发送消息：本地插入 Sending pending，成功后替换为 Sent 并清理同内容草稿；
     * 失败保留 Failed pending 与草稿，供重试或丢弃；取消时移除 pending 并重抛取消。
     */
    suspend fun send(
        sessionId: String,
        text: String,
        senderUid: Long = 0L,
    ): AppResult<Message> {
        if (sessionId.isBlank()) {
            return AppResult.Failure(AppError.Unknown(IllegalArgumentException("sessionId 不能为空")))
        }
        if (text.isBlank()) {
            return AppResult.Failure(AppError.Unknown(IllegalArgumentException("消息内容不能为空")))
        }
        val local: Message
        synchronized(lock) {
            if (inFlightSessions.contains(sessionId)) {
                return AppResult.Failure(
                    AppError.Api(code = -1, message = "消息正在发送中", kind = ApiErrorKind.Unknown),
                )
            }
            inFlightSessions.add(sessionId)
            val localId = "local-${localIdGenerator.incrementAndGet()}"
            local = Message(
                msgId = "",
                sessionId = sessionId,
                senderUid = senderUid,
                timestampSec = clockSec(),
                kind = MessageKind.Text,
                content = text,
                spans = emptyList(),
                state = MessageState.Sending,
                localId = localId,
            )
            _pendingMessages.value = _pendingMessages.value + local
        }
        return deliver(sessionId, local, text)
    }

    /**
     * 重试一条 Failed pending 消息：先在锁内预留会话并原位转为 Sending，再发送。
     *
     * 会话正在发送或入队被拒绝时保留原失败记录，不先删除再走发送状态机。
     */
    suspend fun retry(localId: String): AppResult<Message> {
        val local: Message
        synchronized(lock) {
            val index = _pendingMessages.value.indexOfFirst {
                it.localId == localId && it.state == MessageState.Failed
            }
            if (index < 0) {
                return AppResult.Failure(AppError.Unknown(IllegalStateException("没有可重试的失败消息")))
            }
            val failed = _pendingMessages.value[index]
            if (inFlightSessions.contains(failed.sessionId)) {
                return AppResult.Failure(
                    AppError.Api(code = -1, message = "消息正在发送中", kind = ApiErrorKind.Unknown),
                )
            }
            inFlightSessions.add(failed.sessionId)
            local = failed.copy(state = MessageState.Sending)
            _pendingMessages.value = _pendingMessages.value.toMutableList().also { it[index] = local }
        }
        return deliver(local.sessionId, local, local.content)
    }

    private suspend fun deliver(sessionId: String, local: Message, text: String): AppResult<Message> {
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
