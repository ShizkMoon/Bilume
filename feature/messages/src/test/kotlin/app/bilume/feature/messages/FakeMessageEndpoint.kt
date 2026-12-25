package app.bilume.feature.messages

import app.bilume.core.common.ApiErrorKind
import app.bilume.core.common.AppError
import app.bilume.core.common.AppResult
import app.bilume.core.common.DispatcherProvider
import app.bilume.core.data.message.MessageEndpoint
import app.bilume.core.data.message.MessagePage
import app.bilume.core.data.message.MessageRepository
import app.bilume.core.data.message.MessageSendAck
import app.bilume.core.model.ConversationPage
import kotlinx.coroutines.CoroutineDispatcher

internal const val TEST_NOW_SEC: Long = 1_700_000_000L

internal val testMessageEndpointError: AppError = AppError.Api(
    code = -1,
    message = "测试端点不可用",
    kind = ApiErrorKind.Unknown,
)

internal class FakeMessageEndpoint : MessageEndpoint {
    var sessionsHandler: suspend (String?) -> AppResult<ConversationPage> = {
        AppResult.Failure(testMessageEndpointError)
    }
    var messagesHandler: suspend (String, String?) -> AppResult<MessagePage> = { _, _ ->
        AppResult.Failure(testMessageEndpointError)
    }
    var messagesAfterHandler: suspend (String, Long) -> AppResult<MessagePage> = { _, _ ->
        AppResult.Failure(testMessageEndpointError)
    }
    var sendHandler: suspend (String, String) -> AppResult<MessageSendAck> = { _, _ ->
        AppResult.Failure(testMessageEndpointError)
    }
    var markReadHandler: suspend (String, Long) -> AppResult<Unit> = { _, _ ->
        AppResult.Success(Unit)
    }
    var unreadHandler: suspend () -> AppResult<Int> = {
        AppResult.Failure(testMessageEndpointError)
    }

    var sessionsCalls: Int = 0
    var messagesCalls: Int = 0
    var messagesAfterCalls: Int = 0
    var sendCalls: Int = 0
    var markReadCalls: Int = 0
    var unreadCalls: Int = 0
    var lastMessagesSessionId: String? = null
    var lastMessagesCursor: String? = null
    var lastMessagesAfterSessionId: String? = null
    var lastMessagesAfterBeginSeqno: Long? = null
    var lastSendSessionId: String? = null
    var lastSendText: String? = null
    var lastMarkReadSessionId: String? = null
    var lastMarkReadAckSeqno: Long? = null
    val sessionsCursors: MutableList<String?> = mutableListOf()

    override suspend fun sessions(cursor: String?): AppResult<ConversationPage> {
        sessionsCalls++
        sessionsCursors += cursor
        return sessionsHandler(cursor)
    }

    override suspend fun messages(sessionId: String, cursor: String?): AppResult<MessagePage> {
        messagesCalls++
        lastMessagesSessionId = sessionId
        lastMessagesCursor = cursor
        return messagesHandler(sessionId, cursor)
    }

    override suspend fun messagesAfter(sessionId: String, beginSeqno: Long): AppResult<MessagePage> {
        messagesAfterCalls++
        lastMessagesAfterSessionId = sessionId
        lastMessagesAfterBeginSeqno = beginSeqno
        return messagesAfterHandler(sessionId, beginSeqno)
    }

    override suspend fun send(sessionId: String, text: String): AppResult<MessageSendAck> {
        sendCalls++
        lastSendSessionId = sessionId
        lastSendText = text
        return sendHandler(sessionId, text)
    }

    override suspend fun markRead(sessionId: String, ackSeqno: Long): AppResult<Unit> {
        markReadCalls++
        lastMarkReadSessionId = sessionId
        lastMarkReadAckSeqno = ackSeqno
        return markReadHandler(sessionId, ackSeqno)
    }

    override suspend fun unread(): AppResult<Int> {
        unreadCalls++
        return unreadHandler()
    }
}

internal class TestMessageDispatcherProvider(
    private val dispatcher: CoroutineDispatcher,
) : DispatcherProvider {
    override val io: CoroutineDispatcher = dispatcher
    override val default: CoroutineDispatcher = dispatcher
}

internal fun testMessageRepository(
    endpoint: MessageEndpoint,
    dispatcher: CoroutineDispatcher,
    clockSec: () -> Long = { TEST_NOW_SEC },
): MessageRepository = MessageRepository(
    endpoint = endpoint,
    dispatcherProvider = TestMessageDispatcherProvider(dispatcher),
    clockSec = clockSec,
)
