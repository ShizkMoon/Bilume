package app.bilume.feature.messages

import app.bilume.core.common.ApiErrorKind
import app.bilume.core.common.AppError
import app.bilume.core.common.AppResult
import app.bilume.core.common.DispatcherProvider
import app.bilume.core.data.message.MessageEndpoint
import app.bilume.core.data.message.MessagePage
import app.bilume.core.data.message.MessageRepository
import app.bilume.core.data.message.MessageSendAck
import app.bilume.core.model.Conversation
import kotlinx.coroutines.CoroutineDispatcher

internal const val TEST_NOW_SEC: Long = 1_700_000_000L

internal val testMessageGateError: AppError = AppError.Api(
    code = -1,
    message = "T26 契约未冻结，端点未启用",
    kind = ApiErrorKind.Unknown,
)

internal class FakeMessageEndpoint : MessageEndpoint {
    var sessionsHandler: suspend () -> AppResult<List<Conversation>> = {
        AppResult.Failure(testMessageGateError)
    }
    var messagesHandler: suspend (String, String?) -> AppResult<MessagePage> = { _, _ ->
        AppResult.Failure(testMessageGateError)
    }
    var sendHandler: suspend (String, String) -> AppResult<MessageSendAck> = { _, _ ->
        AppResult.Failure(testMessageGateError)
    }
    var unreadHandler: suspend () -> AppResult<Int> = {
        AppResult.Failure(testMessageGateError)
    }

    var sessionsCalls: Int = 0
    var messagesCalls: Int = 0
    var sendCalls: Int = 0
    var unreadCalls: Int = 0
    var lastMessagesSessionId: String? = null
    var lastSendSessionId: String? = null
    var lastSendText: String? = null

    override suspend fun sessions(): AppResult<List<Conversation>> {
        sessionsCalls++
        return sessionsHandler()
    }

    override suspend fun messages(sessionId: String, cursor: String?): AppResult<MessagePage> {
        messagesCalls++
        lastMessagesSessionId = sessionId
        return messagesHandler(sessionId, cursor)
    }

    override suspend fun send(sessionId: String, text: String): AppResult<MessageSendAck> {
        sendCalls++
        lastSendSessionId = sessionId
        lastSendText = text
        return sendHandler(sessionId, text)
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
