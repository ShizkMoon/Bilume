package app.bilume.feature.messages

import app.bilume.core.auth.AuthState
import app.bilume.core.common.ApiErrorKind
import app.bilume.core.common.AppError
import app.bilume.core.common.AppResult
import app.bilume.core.data.message.MessageRepository
import app.bilume.core.model.Conversation
import app.bilume.core.model.ConversationPage
import java.time.ZoneOffset
import org.junit.After
import org.junit.Before
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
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
class MessagesViewModelTest {

    private val dispatcher = StandardTestDispatcher()
    private val zone = ZoneOffset.UTC
    private lateinit var endpoint: FakeMessageEndpoint
    private lateinit var authState: MutableStateFlow<AuthState>

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        endpoint = FakeMessageEndpoint()
        authState = MutableStateFlow(AuthState.Guest)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun repository(): MessageRepository =
        testMessageRepository(endpoint, dispatcher, clockSec = { TEST_NOW_SEC })

    private fun createViewModel(repository: MessageRepository = repository()): MessagesViewModel =
        MessagesViewModel(
            repository = repository,
            authState = authState,
            clockSec = { TEST_NOW_SEC },
            zone = zone,
        )

    @Test
    fun `guest shows login prompt clears drafts and does not call endpoint`() = runTest(dispatcher) {
        val repository = repository()
        repository.saveDraft("s1", "不应留下的草稿")

        val viewModel = createViewModel(repository)
        advanceUntilIdle()

        assertEquals(MessagesContent.LoggedOut, viewModel.uiState.value.content)
        assertEquals(0, endpoint.sessionsCalls)
        assertNull(repository.draftFor("s1"))
    }

    @Test
    fun `logged in request shows loading then error and retry reaches empty`() = runTest(dispatcher) {
        authState.value = AuthState.LoggedIn(mid = 1L, uname = "tester")
        val deferred = CompletableDeferred<AppResult<ConversationPage>>()
        endpoint.sessionsHandler = { deferred.await() }
        val viewModel = createViewModel()

        runCurrent()
        assertEquals(MessagesContent.Loading, viewModel.uiState.value.content)

        deferred.complete(AppResult.Failure(testMessageEndpointError))
        advanceUntilIdle()

        val error = assertIs<MessagesContent.Error>(viewModel.uiState.value.content)
        assertEquals("请求失败", error.message.title)
        assertEquals(1, endpoint.sessionsCalls)

        endpoint.sessionsHandler = { AppResult.Success(ConversationPage()) }
        viewModel.retry()

        assertEquals(MessagesContent.Loading, viewModel.uiState.value.content)

        advanceUntilIdle()
        assertEquals(MessagesContent.Empty, viewModel.uiState.value.content)
        assertEquals(2, endpoint.sessionsCalls)
    }

    @Test
    fun `conversation mapping sorts by recent activity and fills missing fields`() = runTest(dispatcher) {
        authState.value = AuthState.LoggedIn(mid = 1L, uname = "tester")
        endpoint.sessionsHandler = {
            AppResult.Success(
                ConversationPage(
                    conversations = listOf(
                        Conversation(
                            sessionId = "s2",
                            peerName = " 小明 ",
                            avatarUrl = " ",
                            lastMessagePreview = " 在吗 ",
                            lastTimeSec = TEST_NOW_SEC - 120L,
                            unreadCount = 4,
                        ),
                        Conversation(
                            sessionId = "s1",
                            peerName = "  ",
                            avatarUrl = "",
                            lastMessagePreview = "",
                            lastTimeSec = TEST_NOW_SEC - 30L,
                            unreadCount = -2,
                        ),
                        Conversation(
                            sessionId = "  ",
                            peerName = "无效会话",
                            lastTimeSec = TEST_NOW_SEC,
                        ),
                        Conversation(
                            sessionId = "s2",
                            peerName = "重复会话",
                            lastTimeSec = TEST_NOW_SEC - 5L,
                        ),
                    ),
                ),
            )
        }
        val viewModel = createViewModel()

        advanceUntilIdle()

        val content = assertIs<MessagesContent.Conversations>(viewModel.uiState.value.content)
        assertEquals(listOf("s1", "s2"), content.items.map { it.sessionId })
        val first = content.items[0]
        assertEquals("未知用户", first.peerName)
        assertEquals("暂无消息", first.preview)
        assertEquals("刚刚", first.timeLabel)
        assertEquals(0, first.unreadCount)
        assertFalse(first.hasUnread)
        val second = content.items[1]
        assertEquals("小明", second.peerName)
        assertEquals("在吗", second.preview)
        assertEquals("2 分钟前", second.timeLabel)
        assertEquals(4, second.unreadCount)
        assertTrue(second.hasUnread)
    }

    @Test
    fun `pinned conversations sort ahead of newer unpinned ones`() = runTest(dispatcher) {
        authState.value = AuthState.LoggedIn(mid = 1L, uname = "tester")
        endpoint.sessionsHandler = {
            AppResult.Success(
                ConversationPage(
                    conversations = listOf(
                        Conversation(sessionId = "s1", lastTimeSec = TEST_NOW_SEC - 10L),
                        Conversation(
                            sessionId = "s2",
                            lastTimeSec = TEST_NOW_SEC - 100L,
                            isPinned = true,
                            unreadCount = 2,
                        ),
                    ),
                ),
            )
        }
        val viewModel = createViewModel()

        advanceUntilIdle()

        val content = assertIs<MessagesContent.Conversations>(viewModel.uiState.value.content)
        assertEquals(listOf("s2", "s1"), content.items.map { it.sessionId })
        assertTrue(content.items.first().isPinned)
    }

    @Test
    fun `load more appends the next conversation page and reaches the end`() = runTest(dispatcher) {
        authState.value = AuthState.LoggedIn(mid = 1L, uname = "tester")
        endpoint.sessionsHandler = { cursor ->
            if (cursor == null) {
                AppResult.Success(
                    ConversationPage(
                        conversations = listOf(
                            Conversation(
                                sessionId = "s1",
                                peerName = "第一页",
                                lastTimeSec = TEST_NOW_SEC - 10L,
                            ),
                        ),
                        nextCursor = "cursor-2",
                        end = false,
                    ),
                )
            } else {
                AppResult.Success(
                    ConversationPage(
                        conversations = listOf(
                            Conversation(
                                sessionId = "s2",
                                peerName = "第二页",
                                lastTimeSec = TEST_NOW_SEC - 100L,
                            ),
                        ),
                        nextCursor = null,
                        end = true,
                    ),
                )
            }
        }
        val viewModel = createViewModel()
        advanceUntilIdle()

        val initial = viewModel.uiState.value
        assertTrue(initial.hasMore)
        assertEquals("cursor-2", initial.nextCursor)
        assertEquals(listOf<Any?>(null), endpoint.sessionsCursors)

        viewModel.loadMore()
        advanceUntilIdle()

        val after = viewModel.uiState.value
        val content = assertIs<MessagesContent.Conversations>(after.content)
        assertEquals(listOf("s1", "s2"), content.items.map { it.sessionId })
        assertFalse(after.hasMore)
        assertFalse(after.isLoadingMore)
        assertNull(after.loadMoreError)
        assertEquals(listOf(null, "cursor-2"), endpoint.sessionsCursors)
    }

    @Test
    fun `load more failure keeps loaded items and can retry`() = runTest(dispatcher) {
        authState.value = AuthState.LoggedIn(mid = 1L, uname = "tester")
        var failSecondPage = true
        endpoint.sessionsHandler = { cursor ->
            if (cursor == null) {
                AppResult.Success(
                    ConversationPage(
                        conversations = listOf(
                            Conversation(
                                sessionId = "s1",
                                peerName = "第一页",
                                lastTimeSec = TEST_NOW_SEC - 10L,
                            ),
                        ),
                        nextCursor = "cursor-2",
                        end = false,
                    ),
                )
            } else if (failSecondPage) {
                failSecondPage = false
                AppResult.Failure(AppError.NetworkUnavailable)
            } else {
                AppResult.Success(
                    ConversationPage(
                        conversations = listOf(
                            Conversation(
                                sessionId = "s2",
                                peerName = "第二页",
                                lastTimeSec = TEST_NOW_SEC - 100L,
                            ),
                        ),
                        end = true,
                    ),
                )
            }
        }
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.loadMore()
        advanceUntilIdle()

        val failed = viewModel.uiState.value
        assertFalse(failed.isLoadingMore)
        assertEquals("网络不可用", failed.loadMoreError?.title)
        assertTrue(failed.hasMore)
        val stillOne = assertIs<MessagesContent.Conversations>(failed.content)
        assertEquals(listOf("s1"), stillOne.items.map { it.sessionId })

        viewModel.loadMore()
        advanceUntilIdle()

        val recovered = viewModel.uiState.value
        assertNull(recovered.loadMoreError)
        assertFalse(recovered.hasMore)
        val content = assertIs<MessagesContent.Conversations>(recovered.content)
        assertEquals(listOf("s1", "s2"), content.items.map { it.sessionId })
        assertEquals(listOf(null, "cursor-2", "cursor-2"), endpoint.sessionsCursors)
    }

    @Test
    fun `refresh failure keeps conversations and exposes refresh error`() = runTest(dispatcher) {
        authState.value = AuthState.LoggedIn(mid = 1L, uname = "tester")
        val initialList = listOf(
            Conversation(
                sessionId = "s1",
                peerName = "小明",
                lastMessagePreview = "在吗",
                lastTimeSec = TEST_NOW_SEC - 30L,
                unreadCount = 1,
            ),
        )
        endpoint.sessionsHandler = { AppResult.Success(ConversationPage(initialList)) }
        val viewModel = createViewModel()
        advanceUntilIdle()
        val initial = assertIs<MessagesContent.Conversations>(viewModel.uiState.value.content)

        val deferred = CompletableDeferred<AppResult<ConversationPage>>()
        endpoint.sessionsHandler = { deferred.await() }
        viewModel.refresh()
        runCurrent()

        assertTrue(viewModel.uiState.value.isRefreshing)
        assertEquals(initial, viewModel.uiState.value.content)

        deferred.complete(AppResult.Failure(AppError.NetworkUnavailable))
        advanceUntilIdle()

        val failed = viewModel.uiState.value
        assertFalse(failed.isRefreshing)
        assertEquals(initial, failed.content)
        assertEquals("网络不可用", failed.refreshError?.title)
        assertEquals("检查网络连接后重试", failed.refreshError?.description)

        endpoint.sessionsHandler = {
            AppResult.Success(
                ConversationPage(
                    initialList + Conversation(sessionId = "s2", peerName = "新会话"),
                ),
            )
        }
        viewModel.retry()
        assertEquals(MessagesContent.Loading, viewModel.uiState.value.content)
        advanceUntilIdle()

        val recovered = assertIs<MessagesContent.Conversations>(viewModel.uiState.value.content)
        assertEquals(2, recovered.items.size)
        assertNull(viewModel.uiState.value.refreshError)
    }

    @Test
    fun `logout switches to login prompt and clears local draft`() = runTest(dispatcher) {
        authState.value = AuthState.LoggedIn(mid = 1L, uname = "tester")
        endpoint.sessionsHandler = {
            AppResult.Success(
                ConversationPage(
                    listOf(
                        Conversation(
                            sessionId = "s1",
                            peerName = "小明",
                            lastMessagePreview = "在吗",
                            lastTimeSec = TEST_NOW_SEC - 30L,
                        ),
                    ),
                ),
            )
        }
        val repository = repository()
        val viewModel = createViewModel(repository)
        advanceUntilIdle()
        assertIs<MessagesContent.Conversations>(viewModel.uiState.value.content)
        repository.saveDraft("s1", "退出前的草稿")

        authState.value = AuthState.Guest
        advanceUntilIdle()

        assertEquals(MessagesContent.LoggedOut, viewModel.uiState.value.content)
        assertNull(repository.draftFor("s1"))
    }

    @Test
    fun `unauthorized api error maps to login prompt`() = runTest(dispatcher) {
        authState.value = AuthState.LoggedIn(mid = 1L, uname = "tester")
        endpoint.sessionsHandler = {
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

        assertEquals(MessagesContent.LoggedOut, viewModel.uiState.value.content)
    }

    @Test
    fun `refreshing auth keeps conversations and unknown waits in loading`() = runTest(dispatcher) {
        authState.value = AuthState.LoggedIn(mid = 1L, uname = "tester")
        endpoint.sessionsHandler = {
            AppResult.Success(
                ConversationPage(
                    listOf(
                        Conversation(
                            sessionId = "s1",
                            peerName = "小明",
                            lastMessagePreview = "在吗",
                            lastTimeSec = TEST_NOW_SEC - 30L,
                        ),
                    ),
                ),
            )
        }
        val viewModel = createViewModel()
        advanceUntilIdle()
        val loaded = assertIs<MessagesContent.Conversations>(viewModel.uiState.value.content)

        authState.value = AuthState.Refreshing
        advanceUntilIdle()
        assertEquals(loaded, viewModel.uiState.value.content)
        assertEquals(1, endpoint.sessionsCalls)

        authState.value = AuthState.LoggedIn(mid = 1L, uname = "tester")
        advanceUntilIdle()
        assertEquals(1, endpoint.sessionsCalls)
    }

    @Test
    fun `unknown auth keeps loading until guest or login resolves`() = runTest(dispatcher) {
        authState.value = AuthState.Unknown
        val viewModel = createViewModel()

        advanceUntilIdle()
        assertEquals(MessagesContent.Loading, viewModel.uiState.value.content)
        assertEquals(0, endpoint.sessionsCalls)

        authState.value = AuthState.Guest
        advanceUntilIdle()
        assertEquals(MessagesContent.LoggedOut, viewModel.uiState.value.content)
    }

    @Test
    fun `read revision refreshes conversation list to update unread rows`() = runTest(dispatcher) {
        authState.value = AuthState.LoggedIn(mid = 1L, uname = "tester")
        var unread = 2
        endpoint.sessionsHandler = {
            AppResult.Success(
                ConversationPage(
                    listOf(
                        Conversation(
                            sessionId = "s1",
                            peerName = "小明",
                            lastMessagePreview = "在吗",
                            lastTimeSec = TEST_NOW_SEC - 30L,
                            unreadCount = unread,
                        ),
                    ),
                ),
            )
        }
        val repository = repository()
        val viewModel = createViewModel(repository)
        advanceUntilIdle()
        assertEquals(1, endpoint.sessionsCalls)

        unread = 0
        repository.markRead("s1", 10L)
        advanceUntilIdle()

        assertEquals(2, endpoint.sessionsCalls)
        val content = assertIs<MessagesContent.Conversations>(viewModel.uiState.value.content)
        assertEquals(0, content.items.single().unreadCount)
    }
}
