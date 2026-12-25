package app.bilume.feature.messages

import app.bilume.core.auth.AuthState
import app.bilume.core.common.ApiErrorKind
import app.bilume.core.common.AppError
import app.bilume.core.common.AppResult
import app.bilume.core.data.message.MessagePage
import app.bilume.core.data.message.MessageRepository
import app.bilume.core.data.message.MessageSendAck
import app.bilume.core.model.Message
import app.bilume.core.model.MessageKind
import app.bilume.core.model.MessageState
import java.time.ZoneOffset
import org.junit.After
import org.junit.Before
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain

@OptIn(ExperimentalCoroutinesApi::class)
class MessageThreadViewModelTest {

    private val dispatcher = StandardTestDispatcher()
    private val zone = ZoneOffset.UTC
    private lateinit var endpoint: FakeMessageEndpoint
    private lateinit var authState: MutableStateFlow<AuthState>

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        endpoint = FakeMessageEndpoint()
        authState = MutableStateFlow(AuthState.LoggedIn(mid = 7L, uname = "me"))
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun repository(): MessageRepository =
        testMessageRepository(endpoint, dispatcher, clockSec = { TEST_NOW_SEC })

    private fun createViewModel(
        repository: MessageRepository = repository(),
        sessionId: String? = "s1",
        peerName: String? = "对方",
    ): MessageThreadViewModel = MessageThreadViewModel(
        repository = repository,
        authState = authState,
        initialSessionId = sessionId,
        initialPeerName = peerName,
        clockSec = { TEST_NOW_SEC },
        zone = zone,
    )

    @Test
    fun `initial load failure shows retryable error and retry loads messages`() = runTest(dispatcher) {
        val repository = repository()
        val viewModel = createViewModel(repository)

        advanceUntilIdle()

        val initial = viewModel.uiState.value
        assertEquals("s1", initial.sessionId)
        assertEquals("对方", initial.peerName)
        val error = assertIs<MessageThreadContent.Error>(initial.content)
        assertEquals("请求失败", error.message.title)
        assertTrue(error.message.canRetry)
        assertEquals(1, endpoint.messagesCalls)

        viewModel.onDraftChange("你好")
        assertEquals("你好", repository.draftFor("s1")?.text)

        endpoint.messagesHandler = { _, _ -> AppResult.Success(MessagePage()) }
        viewModel.retryLoad()
        assertEquals(MessageThreadContent.Loading, viewModel.uiState.value.content)
        advanceUntilIdle()

        val loaded = assertIs<MessageThreadContent.Loaded>(viewModel.uiState.value.content)
        assertTrue(loaded.bubbles.isEmpty())
        assertEquals("你好", viewModel.uiState.value.draftText)
        assertEquals("你好", repository.draftFor("s1")?.text)
    }

    @Test
    fun `draft is restored from repository when view model is recreated`() = runTest(dispatcher) {
        endpoint.messagesHandler = { _, _ -> AppResult.Success(MessagePage()) }
        val repository = repository()
        val first = createViewModel(repository)
        advanceUntilIdle()
        first.onDraftChange("保存的草稿")
        assertEquals("保存的草稿", repository.draftFor("s1")?.text)

        val restored = createViewModel(repository)
        advanceUntilIdle()

        assertEquals("保存的草稿", restored.uiState.value.draftText)
        assertIs<MessageThreadContent.Loaded>(restored.uiState.value.content)
    }

    @Test
    fun `successful send clears matching draft and appends own sent bubble`() = runTest(dispatcher) {
        val repository = repository()
        endpoint.messagesHandler = { _, _ ->
            AppResult.Success(
                MessagePage(
                    messages = listOf(
                        Message(
                            msgId = "m1",
                            sessionId = "s1",
                            senderUid = 9L,
                            timestampSec = TEST_NOW_SEC - 10L,
                            kind = MessageKind.Text,
                            content = "在吗",
                            state = MessageState.Sent,
                        ),
                    ),
                ),
            )
        }
        val sendGate = CompletableDeferred<AppResult<MessageSendAck>>()
        endpoint.sendHandler = { _, _ -> sendGate.await() }
        val viewModel = createViewModel(repository)
        advanceUntilIdle()
        val loaded = assertIs<MessageThreadContent.Loaded>(viewModel.uiState.value.content)
        assertEquals(1, loaded.bubbles.size)
        assertFalse(loaded.bubbles.single().isOwn)

        viewModel.onDraftChange("回复")
        viewModel.onSend()
        runCurrent()

        assertTrue(viewModel.uiState.value.isSending)
        assertEquals(MessageState.Sending, repository.pendingMessages.value.single().state)
        assertEquals("回复", endpoint.lastSendText)

        sendGate.complete(AppResult.Success(MessageSendAck(msgId = "m2", serverTimeSec = TEST_NOW_SEC + 5L)))
        advanceUntilIdle()

        val after = viewModel.uiState.value
        assertFalse(after.isSending)
        assertNull(after.sendError)
        assertEquals("", after.draftText)
        assertNull(repository.draftFor("s1"))
        assertTrue(repository.pendingMessages.value.isEmpty())
        val bubbles = assertIs<MessageThreadContent.Loaded>(after.content).bubbles
        assertEquals(listOf("在吗", "回复"), bubbles.map { it.text })
        val sent = bubbles.last()
        assertTrue(sent.isOwn)
        assertEquals(MessageState.Sent, sent.state)
        assertNull(sent.localId)
        assertEquals(1, endpoint.sendCalls)
    }

    @Test
    fun `empty message page renders loaded with no bubbles`() = runTest(dispatcher) {
        endpoint.messagesHandler = { _, _ -> AppResult.Success(MessagePage()) }
        val viewModel = createViewModel()

        advanceUntilIdle()

        val content = assertIs<MessageThreadContent.Loaded>(viewModel.uiState.value.content)
        assertTrue(content.bubbles.isEmpty())
    }

    @Test
    fun `missing session enters no session state without calling messages`() = runTest(dispatcher) {
        val viewModel = createViewModel(sessionId = "   ", peerName = null)

        advanceUntilIdle()

        assertEquals(MessageThreadContent.NoSession, viewModel.uiState.value.content)
        assertNull(viewModel.uiState.value.sessionId)
        assertEquals(0, endpoint.messagesCalls)
    }

    @Test
    fun `logout shows login prompt clears draft and cancels pending send`() = runTest(dispatcher) {
        endpoint.messagesHandler = { _, _ -> AppResult.Success(MessagePage()) }
        val repository = repository()
        val viewModel = createViewModel(repository)
        advanceUntilIdle()
        viewModel.onDraftChange("退出前的草稿")
        assertEquals("退出前的草稿", repository.draftFor("s1")?.text)

        authState.value = AuthState.Guest
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals(MessageThreadContent.LoggedOut, state.content)
        assertEquals("", state.draftText)
        assertFalse(state.isSending)
        assertNull(state.sendError)
        assertNull(repository.draftFor("s1"))
    }

    @Test
    fun `unauthorized messages error redirects to login state`() = runTest(dispatcher) {
        endpoint.messagesHandler = { _, _ ->
            AppResult.Failure(
                AppError.Api(
                    code = -101,
                    message = "账号未登录",
                    kind = ApiErrorKind.Unauthorized,
                ),
            )
        }
        val viewModel = createViewModel()

        advanceUntilIdle()

        assertEquals(MessageThreadContent.LoggedOut, viewModel.uiState.value.content)
    }

    @Test
    fun `generic messages error maps to core ui error and retry recovers`() = runTest(dispatcher) {
        endpoint.messagesHandler = { _, _ -> AppResult.Failure(AppError.NetworkUnavailable) }
        val viewModel = createViewModel()

        advanceUntilIdle()

        val error = assertIs<MessageThreadContent.Error>(viewModel.uiState.value.content)
        assertEquals("网络不可用", error.message.title)
        assertTrue(error.message.canRetry)

        endpoint.messagesHandler = { _, _ ->
            AppResult.Success(
                MessagePage(
                    messages = listOf(
                        Message(
                            msgId = "m1",
                            sessionId = "s1",
                            senderUid = 7L,
                            timestampSec = TEST_NOW_SEC - 10L,
                            kind = MessageKind.Text,
                            content = "回来了",
                            state = MessageState.Sent,
                        ),
                    ),
                ),
            )
        }
        viewModel.retryLoad()

        assertEquals(MessageThreadContent.Loading, viewModel.uiState.value.content)
        advanceUntilIdle()

        val loaded = assertIs<MessageThreadContent.Loaded>(viewModel.uiState.value.content)
        assertEquals("回来了", loaded.bubbles.single().text)
        assertTrue(loaded.bubbles.single().isOwn)
    }

    @Test
    fun `switching sessions keeps independent drafts and clears previous pending view`() = runTest(dispatcher) {
        val repository = repository()
        endpoint.messagesHandler = { _, _ ->
            AppResult.Success(
                MessagePage(
                    messages = listOf(
                        Message(
                            msgId = "m1",
                            sessionId = "s1",
                            senderUid = 8L,
                            timestampSec = TEST_NOW_SEC - 20L,
                            kind = MessageKind.Text,
                            content = "会话一",
                            state = MessageState.Sent,
                        ),
                    ),
                ),
            )
        }
        val viewModel = createViewModel(repository)
        advanceUntilIdle()
        viewModel.onDraftChange("草稿一")

        endpoint.messagesHandler = { sessionId, _ ->
            AppResult.Success(
                MessagePage(
                    messages = listOf(
                        Message(
                            msgId = "m2",
                            sessionId = sessionId,
                            senderUid = 8L,
                            timestampSec = TEST_NOW_SEC - 10L,
                            kind = MessageKind.Text,
                            content = "会话二",
                            state = MessageState.Sent,
                        ),
                    ),
                ),
            )
        }
        viewModel.openSession(sessionId = "s2", peerName = "第二个人")
        advanceUntilIdle()

        assertEquals("s2", viewModel.uiState.value.sessionId)
        assertEquals("第二个人", viewModel.uiState.value.peerName)
        assertEquals("", viewModel.uiState.value.draftText)
        val loaded = assertIs<MessageThreadContent.Loaded>(viewModel.uiState.value.content)
        assertEquals("会话二", loaded.bubbles.single().text)
        assertEquals("草稿一", repository.draftFor("s1")?.text)
        assertNull(repository.draftFor("s2"))
    }

    @Test
    fun `failed send in loaded thread keeps draft and failed bubble without composer banner`() = runTest(dispatcher) {
        endpoint.messagesHandler = { _, _ -> AppResult.Success(MessagePage()) }
        endpoint.sendHandler = { _, _ -> AppResult.Failure(AppError.NetworkUnavailable) }
        val repository = repository()
        val viewModel = createViewModel(repository)
        advanceUntilIdle()

        viewModel.onDraftChange("重试我")
        viewModel.onSend()
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertFalse(state.isSending)
        assertEquals("重试我", state.draftText)
        assertEquals("重试我", repository.draftFor("s1")?.text)
        assertNull(state.sendError)
        val loaded = assertIs<MessageThreadContent.Loaded>(state.content)
        val bubble = loaded.bubbles.single()
        assertEquals("重试我", bubble.text)
        assertEquals(MessageState.Failed, bubble.state)
        assertTrue(bubble.isOwn)
        assertNotNull(bubble.localId)
        assertEquals(MessageState.Failed, repository.pendingMessages.value.single().state)
    }

    @Test
    fun `initial history marks newest seqno read and exposes older page availability`() = runTest(dispatcher) {
        endpoint.messagesHandler = { _, _ ->
            AppResult.Success(
                MessagePage(
                    messages = listOf(
                        Message(
                            msgId = "m1",
                            sessionId = "s1",
                            senderUid = 8L,
                            timestampSec = TEST_NOW_SEC - 20L,
                            kind = MessageKind.Text,
                            content = "较早",
                            state = MessageState.Sent,
                            seqno = 101L,
                        ),
                        Message(
                            msgId = "m2",
                            sessionId = "s1",
                            senderUid = 7L,
                            timestampSec = TEST_NOW_SEC - 10L,
                            kind = MessageKind.Text,
                            content = "较新",
                            state = MessageState.Sent,
                            seqno = 102L,
                        ),
                    ),
                    end = false,
                    oldestSeqno = 101L,
                    newestSeqno = 102L,
                ),
            )
        }
        val viewModel = createViewModel()

        advanceUntilIdle()

        val state = viewModel.uiState.value
        val loaded = assertIs<MessageThreadContent.Loaded>(state.content)
        assertEquals(listOf("较早", "较新"), loaded.bubbles.map { it.text })
        assertTrue(state.hasOlder)
        assertFalse(state.isLoadingOlder)
        assertEquals(1, endpoint.markReadCalls)
        assertEquals("s1", endpoint.lastMarkReadSessionId)
        assertEquals(102L, endpoint.lastMarkReadAckSeqno)
    }

    @Test
    fun `load older prepends earlier page in chronological order and stops at end`() = runTest(dispatcher) {
        endpoint.messagesHandler = { _, cursor ->
            if (cursor == null) {
                AppResult.Success(
                    MessagePage(
                        messages = listOf(
                            Message(
                                msgId = "m4",
                                sessionId = "s1",
                                senderUid = 8L,
                                timestampSec = TEST_NOW_SEC - 20L,
                                kind = MessageKind.Text,
                                content = "第四",
                                state = MessageState.Sent,
                                seqno = 4L,
                            ),
                            Message(
                                msgId = "m5",
                                sessionId = "s1",
                                senderUid = 7L,
                                timestampSec = TEST_NOW_SEC - 10L,
                                kind = MessageKind.Text,
                                content = "第五",
                                state = MessageState.Sent,
                                seqno = 5L,
                            ),
                        ),
                        end = false,
                        oldestSeqno = 4L,
                        newestSeqno = 5L,
                    ),
                )
            } else {
                AppResult.Success(
                    MessagePage(
                        messages = listOf(
                            Message(
                                msgId = "m1",
                                sessionId = "s1",
                                senderUid = 8L,
                                timestampSec = TEST_NOW_SEC - 50L,
                                kind = MessageKind.Text,
                                content = "第一",
                                state = MessageState.Sent,
                                seqno = 1L,
                            ),
                            Message(
                                msgId = "m2",
                                sessionId = "s1",
                                senderUid = 7L,
                                timestampSec = TEST_NOW_SEC - 40L,
                                kind = MessageKind.Text,
                                content = "第二",
                                state = MessageState.Sent,
                                seqno = 2L,
                            ),
                            Message(
                                msgId = "m3",
                                sessionId = "s1",
                                senderUid = 8L,
                                timestampSec = TEST_NOW_SEC - 30L,
                                kind = MessageKind.Text,
                                content = "第三",
                                state = MessageState.Sent,
                                seqno = 3L,
                            ),
                        ),
                        end = true,
                        oldestSeqno = 1L,
                        newestSeqno = 3L,
                    ),
                )
            }
        }
        val viewModel = createViewModel()
        advanceUntilIdle()
        assertEquals(listOf("第四", "第五"), assertIs<MessageThreadContent.Loaded>(viewModel.uiState.value.content).bubbles.map { it.text })

        viewModel.loadOlder()
        advanceUntilIdle()

        assertEquals("4", endpoint.lastMessagesCursor)
        val state = viewModel.uiState.value
        assertFalse(state.isLoadingOlder)
        assertFalse(state.hasOlder)
        assertNull(state.olderError)
        val bubbles = assertIs<MessageThreadContent.Loaded>(state.content).bubbles
        assertEquals(listOf("第一", "第二", "第三", "第四", "第五"), bubbles.map { it.text })
        assertEquals(2, endpoint.messagesCalls)
    }

    @Test
    fun `failed older page keeps thread and exposes retryable older error`() = runTest(dispatcher) {
        var olderAttempts = 0
        endpoint.messagesHandler = { _, cursor ->
            if (cursor == null) {
                AppResult.Success(
                    MessagePage(
                        messages = listOf(
                            Message(
                                msgId = "m2",
                                sessionId = "s1",
                                senderUid = 8L,
                                timestampSec = TEST_NOW_SEC - 10L,
                                kind = MessageKind.Text,
                                content = "第二",
                                state = MessageState.Sent,
                                seqno = 2L,
                            ),
                        ),
                        end = false,
                        oldestSeqno = 2L,
                        newestSeqno = 2L,
                    ),
                )
            } else if (olderAttempts++ == 0) {
                AppResult.Failure(AppError.NetworkUnavailable)
            } else {
                AppResult.Success(
                    MessagePage(
                        messages = listOf(
                            Message(
                                msgId = "m1",
                                sessionId = "s1",
                                senderUid = 8L,
                                timestampSec = TEST_NOW_SEC - 20L,
                                kind = MessageKind.Text,
                                content = "第一",
                                state = MessageState.Sent,
                                seqno = 1L,
                            ),
                        ),
                        end = true,
                        oldestSeqno = 1L,
                        newestSeqno = 1L,
                    ),
                )
            }
        }
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.loadOlder()
        advanceUntilIdle()

        val failed = viewModel.uiState.value
        assertEquals("网络不可用", failed.olderError?.title)
        assertFalse(failed.isLoadingOlder)
        assertTrue(failed.hasOlder)
        assertEquals(listOf("第二"), assertIs<MessageThreadContent.Loaded>(failed.content).bubbles.map { it.text })

        viewModel.loadOlder()
        advanceUntilIdle()

        val recovered = viewModel.uiState.value
        assertNull(recovered.olderError)
        assertFalse(recovered.hasOlder)
        assertEquals(
            listOf("第一", "第二"),
            assertIs<MessageThreadContent.Loaded>(recovered.content).bubbles.map { it.text },
        )
    }

    @Test
    fun `failed send can retry and merges server message without duplicate bubble`() = runTest(dispatcher) {
        endpoint.messagesHandler = { _, _ -> AppResult.Success(MessagePage()) }
        var sendAttempts = 0
        endpoint.sendHandler = { _, _ ->
            if (sendAttempts++ == 0) {
                AppResult.Failure(AppError.NetworkUnavailable)
            } else {
                AppResult.Success(MessageSendAck(msgId = "m9", serverTimeSec = TEST_NOW_SEC + 1L))
            }
        }
        endpoint.messagesAfterHandler = { _, _ ->
            AppResult.Success(
                MessagePage(
                    messages = listOf(
                        Message(
                            msgId = "m9",
                            sessionId = "s1",
                            senderUid = 7L,
                            timestampSec = TEST_NOW_SEC + 1L,
                            kind = MessageKind.Text,
                            content = "重试成功",
                            state = MessageState.Sent,
                            seqno = 50L,
                        ),
                    ),
                    end = true,
                    oldestSeqno = 50L,
                    newestSeqno = 50L,
                ),
            )
        }
        val repository = repository()
        val viewModel = createViewModel(repository)
        advanceUntilIdle()

        viewModel.onDraftChange("重试成功")
        viewModel.onSend()
        advanceUntilIdle()

        val failedBubble = assertIs<MessageThreadContent.Loaded>(viewModel.uiState.value.content).bubbles.single()
        assertEquals(MessageState.Failed, failedBubble.state)
        val localId = assertNotNull(failedBubble.localId)

        viewModel.retryMessage(localId)
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertFalse(state.isSending)
        assertEquals(2, endpoint.sendCalls)
        assertEquals(1, endpoint.messagesAfterCalls)
        assertEquals(0L, endpoint.lastMessagesAfterBeginSeqno)
        val bubbles = assertIs<MessageThreadContent.Loaded>(state.content).bubbles
        val sent = bubbles.single()
        assertEquals("重试成功", sent.text)
        assertEquals(MessageState.Sent, sent.state)
        assertNull(sent.localId)
        assertTrue(sent.isOwn)
        assertTrue(repository.pendingMessages.value.isEmpty())
    }

    @Test
    fun `consecutive identical successful sends stay visible when newer fetch is empty`() = runTest(dispatcher) {
        endpoint.messagesHandler = { _, _ -> AppResult.Success(MessagePage()) }
        var sendCount = 0
        endpoint.sendHandler = { _, _ ->
            sendCount++
            AppResult.Success(MessageSendAck(msgId = "m$sendCount", serverTimeSec = TEST_NOW_SEC + sendCount))
        }
        var fetchCount = 0
        endpoint.messagesAfterHandler = { _, _ ->
            if (fetchCount++ == 0) {
                AppResult.Success(
                    MessagePage(
                        messages = listOf(
                            Message(
                                msgId = "m1",
                                sessionId = "s1",
                                senderUid = 7L,
                                timestampSec = TEST_NOW_SEC + 1L,
                                kind = MessageKind.Text,
                                content = "重复",
                                state = MessageState.Sent,
                                seqno = 1L,
                            ),
                        ),
                        end = true,
                        oldestSeqno = 1L,
                        newestSeqno = 1L,
                    ),
                )
            } else {
                AppResult.Success(MessagePage(end = true))
            }
        }
        val viewModel = createViewModel(repository())
        advanceUntilIdle()

        viewModel.onDraftChange("重复")
        viewModel.onSend()
        advanceUntilIdle()
        assertEquals(1, assertIs<MessageThreadContent.Loaded>(viewModel.uiState.value.content).bubbles.size)

        viewModel.onDraftChange("重复")
        viewModel.onSend()
        advanceUntilIdle()

        val bubbles = assertIs<MessageThreadContent.Loaded>(viewModel.uiState.value.content).bubbles
        assertEquals(2, endpoint.sendCalls)
        assertEquals(2, endpoint.messagesAfterCalls)
        assertEquals(2, bubbles.size)
        assertTrue(bubbles.all { it.isOwn })
        assertEquals(listOf(MessageState.Sent, MessageState.Sent), bubbles.map { it.state })
    }

    @Test
    fun `identical message failure stays visible next to earlier success echo`() = runTest(dispatcher) {
        endpoint.messagesHandler = { _, _ -> AppResult.Success(MessagePage()) }
        var sendCount = 0
        endpoint.sendHandler = { _, _ ->
            sendCount++
            if (sendCount == 1) {
                AppResult.Success(MessageSendAck(msgId = "m1", serverTimeSec = TEST_NOW_SEC + 1L))
            } else {
                AppResult.Failure(AppError.NetworkUnavailable)
            }
        }
        endpoint.messagesAfterHandler = { _, _ ->
            AppResult.Success(
                MessagePage(
                    messages = listOf(
                        Message(
                            msgId = "m1",
                            sessionId = "s1",
                            senderUid = 7L,
                            timestampSec = TEST_NOW_SEC + 1L,
                            kind = MessageKind.Text,
                            content = "重复",
                            state = MessageState.Sent,
                            seqno = 1L,
                        ),
                    ),
                    end = true,
                    oldestSeqno = 1L,
                    newestSeqno = 1L,
                ),
            )
        }
        val viewModel = createViewModel(repository())
        advanceUntilIdle()

        viewModel.onDraftChange("重复")
        viewModel.onSend()
        advanceUntilIdle()

        viewModel.onDraftChange("重复")
        viewModel.onSend()
        advanceUntilIdle()

        val bubbles = assertIs<MessageThreadContent.Loaded>(viewModel.uiState.value.content).bubbles
        assertEquals(2, endpoint.sendCalls)
        assertEquals(2, bubbles.size)
        assertEquals(1, bubbles.count { it.state == MessageState.Sent })
        assertEquals(1, bubbles.count { it.state == MessageState.Failed })
        assertTrue(bubbles.all { it.isOwn })
        assertNotNull(bubbles.first { it.state == MessageState.Failed }.localId)
    }

    @Test
    fun `rich message fields map into loaded bubble model`() = runTest(dispatcher) {
        endpoint.messagesHandler = { _, _ ->
            AppResult.Success(
                MessagePage(
                    messages = listOf(
                        Message(
                            msgId = "v1",
                            sessionId = "s1",
                            senderUid = 8L,
                            timestampSec = TEST_NOW_SEC - 10L,
                            kind = MessageKind.VideoCard,
                            content = "视频标题",
                            state = MessageState.Sent,
                            seqno = 10L,
                            title = "视频标题",
                            subtitle = "UP 主",
                            coverUrl = "https://i0.hdslb.com/cover.jpg",
                            jumpUrl = "https://www.bilibili.com/video/BV1xx",
                            bvid = "BV1xx",
                            durationSec = 90L,
                        ),
                    ),
                ),
            )
        }
        val viewModel = createViewModel()

        advanceUntilIdle()

        val bubble = assertIs<MessageThreadContent.Loaded>(viewModel.uiState.value.content).bubbles.single()
        assertEquals(MessageKind.VideoCard, bubble.kind)
        assertEquals("视频标题", bubble.title)
        assertEquals("UP 主", bubble.subtitle)
        assertEquals("https://i0.hdslb.com/cover.jpg", bubble.coverUrl)
        assertEquals("https://www.bilibili.com/video/BV1xx", bubble.jumpUrl)
        assertEquals("BV1xx", bubble.bvid)
        assertEquals(90L, bubble.durationSec)
    }
}
