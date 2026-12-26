package app.bilume.feature.dynamic

import app.bilume.core.common.AppError
import app.bilume.core.common.AppResult
import app.bilume.core.common.PagingState
import app.bilume.core.data.action.ActionApi
import app.bilume.core.data.action.ActionRepository
import app.bilume.core.data.action.ActionState
import app.bilume.core.data.comment.CommentSent
import app.bilume.core.model.CommentTarget
import app.bilume.core.model.DynamicItem
import app.bilume.core.model.DynamicStats
import app.bilume.core.model.UserSummary
import app.bilume.core.model.VideoSummary
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotSame
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DynamicViewModelTest {

    private val dispatcher = StandardTestDispatcher()
    private lateinit var feedSource: FakeDynamicFeedSource
    private lateinit var actionSource: FakeDynamicActionSource
    private val effects = mutableListOf<DynamicEffect>()

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        feedSource = FakeDynamicFeedSource(dispatcher)
        actionSource = FakeDynamicActionSource()
        effects.clear()
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun TestScope.collectEffects(viewModel: DynamicViewModel) {
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.effects.collect { effect -> effects += effect }
        }
    }

    private fun TestScope.observeUiState(viewModel: DynamicViewModel) {
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.uiState.collect { }
        }
    }

    @Test
    fun `initial load publishes the first page`() = runTest(dispatcher) {
        feedSource.enqueuePage(
            items = listOf(videoItem("d1"), textItem("d2")),
            nextKey = "cursor-1",
            end = false,
        )
        val viewModel = DynamicViewModel(feedSource, actionSource)
        observeUiState(viewModel)

        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals(listOf("d1", "d2"), state.items.map { it.item.id })
        assertTrue(state.initialized)
        assertFalse(state.refreshing)
        assertFalse(state.loadingMore)
        assertNull(state.refreshError)
        assertEquals(listOf<String?>(null), feedSource.requestedKeys)
    }

    @Test
    fun `pagination deduplicates items by id`() = runTest(dispatcher) {
        feedSource.enqueuePage(
            items = listOf(videoItem("a"), textItem("b")),
            nextKey = "cursor-1",
            end = false,
        )
        feedSource.enqueuePage(
            items = listOf(textItem("b"), textItem("c")),
            nextKey = null,
            end = true,
        )
        val viewModel = DynamicViewModel(feedSource, actionSource)
        observeUiState(viewModel)
        advanceUntilIdle()

        viewModel.onVisibleIndexChanged(0)
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals(listOf("a", "b", "c"), state.items.map { it.item.id })
        assertEquals(listOf<String?>(null, "cursor-1"), feedSource.requestedKeys)
        assertFalse(state.loadingMore)
        assertTrue(state.endReached)
    }

    @Test
    fun `pagination failure keeps existing items and retry appends`() = runTest(dispatcher) {
        feedSource.enqueuePage(
            items = listOf(videoItem("a"), textItem("b")),
            nextKey = "cursor-1",
            end = false,
        )
        feedSource.enqueueFailure(AppError.Timeout)
        val viewModel = DynamicViewModel(feedSource, actionSource)
        observeUiState(viewModel)
        advanceUntilIdle()

        viewModel.onVisibleIndexChanged(0)
        advanceUntilIdle()

        val failed = viewModel.uiState.value
        assertEquals(listOf("a", "b"), failed.items.map { it.item.id })
        assertEquals(AppError.Timeout, failed.loadMoreError)
        assertFalse(failed.loadingMore)

        feedSource.enqueuePage(items = listOf(textItem("c")), nextKey = null, end = true)
        viewModel.retryLoadMore()
        advanceUntilIdle()

        val recovered = viewModel.uiState.value
        assertEquals(listOf("a", "b", "c"), recovered.items.map { it.item.id })
        assertNull(recovered.loadMoreError)
        assertTrue(recovered.endReached)
    }

    @Test
    fun `refresh replaces items and failure keeps them`() = runTest(dispatcher) {
        feedSource.enqueuePage(items = listOf(videoItem("a")), nextKey = "cursor-1", end = false)
        val viewModel = DynamicViewModel(feedSource, actionSource)
        observeUiState(viewModel)
        advanceUntilIdle()

        feedSource.enqueuePage(items = listOf(textItem("b")), nextKey = null, end = true)
        viewModel.refresh()
        advanceUntilIdle()

        assertEquals(listOf("b"), viewModel.uiState.value.items.map { it.item.id })
        assertNull(viewModel.uiState.value.refreshError)

        feedSource.enqueueFailure(AppError.NetworkUnavailable)
        viewModel.refresh()
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals(listOf("b"), state.items.map { it.item.id })
        assertEquals(AppError.NetworkUnavailable, state.refreshError)
        assertFalse(state.refreshing)
        assertTrue(state.initialized)
    }

    @Test
    fun `like succeeds with optimistic state merged into the card`() = runTest(dispatcher) {
        feedSource.enqueuePage(items = listOf(videoItem("v1")), end = true)
        val viewModel = DynamicViewModel(feedSource, actionSource)
        observeUiState(viewModel)
        advanceUntilIdle()
        val before = viewModel.uiState.value.items.single()
        assertEquals(10, before.stats.likeCount)
        assertFalse(before.stats.liked)

        viewModel.onLikeClick(before.item)
        advanceUntilIdle()

        val after = viewModel.uiState.value.items.single()
        assertTrue(after.stats.liked)
        assertEquals(11, after.stats.likeCount)
        assertFalse(after.likePending)
        assertEquals(1, actionSource.likeCalls)
        assertTrue(effects.isEmpty())
    }

    @Test
    fun `like failure rolls back and emits a snackbar message`() = runTest(dispatcher) {
        feedSource.enqueuePage(items = listOf(videoItem("v1")), end = true)
        val viewModel = DynamicViewModel(feedSource, actionSource)
        observeUiState(viewModel)
        advanceUntilIdle()
        collectEffects(viewModel)
        actionSource.likeResult = AppResult.Failure(AppError.NetworkUnavailable)

        viewModel.onLikeClick(viewModel.uiState.value.items.single().item)
        advanceUntilIdle()

        val after = viewModel.uiState.value.items.single()
        assertFalse(after.stats.liked)
        assertEquals(10, after.stats.likeCount)
        assertFalse(after.likePending)
        assertEquals(
            listOf<DynamicEffect>(
                DynamicEffect.ShowMessage("网络不可用，检查网络连接后重试"),
            ),
            effects,
        )
    }

    @Test
    fun `duplicate like while pending submits only once`() = runTest(dispatcher) {
        val gate = CompletableDeferred<Unit>()
        actionSource.likeGate = gate
        feedSource.enqueuePage(items = listOf(videoItem("v1")), end = true)
        val viewModel = DynamicViewModel(feedSource, actionSource)
        observeUiState(viewModel)
        advanceUntilIdle()
        val item = viewModel.uiState.value.items.single().item

        viewModel.onLikeClick(item)
        runCurrent()
        assertEquals(1, actionSource.likeCalls)
        assertTrue(viewModel.uiState.value.items.single().likePending)

        viewModel.onLikeClick(item)
        runCurrent()
        assertEquals(1, actionSource.likeCalls)

        gate.complete(Unit)
        advanceUntilIdle()

        val after = viewModel.uiState.value.items.single()
        assertTrue(after.stats.liked)
        assertEquals(11, after.stats.likeCount)
        assertFalse(after.likePending)
        assertEquals(1, actionSource.likeCalls)
    }

    @Test
    fun `like on non-video item uses dynamic endpoint and rolls back on failure`() = runTest(dispatcher) {
        feedSource.enqueuePage(items = listOf(textItem("t1")), end = true)
        val viewModel = DynamicViewModel(feedSource, actionSource)
        observeUiState(viewModel)
        advanceUntilIdle()
        collectEffects(viewModel)

        viewModel.onLikeClick(viewModel.uiState.value.items.single().item)
        advanceUntilIdle()

        assertEquals(0, actionSource.likeCalls)
        assertEquals(1, actionSource.dynamicLikeCalls)
        val liked = viewModel.uiState.value.items.single()
        assertTrue(liked.stats.liked)
        assertEquals(2, liked.stats.likeCount)

        actionSource.dynamicLikeResult = AppResult.Failure(AppError.NetworkUnavailable)
        viewModel.onLikeClick(liked.item)
        advanceUntilIdle()
        val rolledBack = viewModel.uiState.value.items.single()
        assertTrue(rolledBack.stats.liked)
        assertEquals(2, rolledBack.stats.likeCount)
        assertEquals(
            listOf<DynamicEffect>(DynamicEffect.ShowMessage("网络不可用，检查网络连接后重试")),
            effects,
        )
    }

    @Test
    fun `comment sent event matches each item comment target and bumps count`() = runTest(dispatcher) {
        val sent = MutableSharedFlow<CommentSent>(extraBufferCapacity = 8)
        val video = videoItem("v1").copy(commentTarget = CommentTarget(7004L, 1))
        val imageText = imageTextItem("i1", CommentTarget(7002L, 11))
        val article = articleItem("a1", CommentTarget(7001L, 12))
        val text = textItem("t1", commentTarget = CommentTarget(7003L, 17))
        feedSource.enqueuePage(items = listOf(video, imageText, article, text), end = true)
        val viewModel = DynamicViewModel(feedSource, actionSource, commentSent = sent)
        observeUiState(viewModel)
        advanceUntilIdle()
        assertEquals(listOf(7004L, 7002L, 7001L, 7003L), viewModel.uiState.value.items.map { it.item.commentTarget?.oid })
        assertEquals(listOf(1, 11, 12, 17), viewModel.uiState.value.items.map { it.item.commentTarget?.type })

        sent.emit(CommentSent(oid = 7001L, type = 12))
        advanceUntilIdle()
        var counts = viewModel.uiState.value.items.map { it.stats.commentCount }
        assertEquals(listOf(3, 0, 6, 0), counts)

        sent.emit(CommentSent(oid = 7002L, type = 11))
        sent.emit(CommentSent(oid = 7003L, type = 17))
        sent.emit(CommentSent(oid = 7004L, type = 1))
        advanceUntilIdle()
        counts = viewModel.uiState.value.items.map { it.stats.commentCount }
        assertEquals(listOf(4, 1, 6, 1), counts)

        // 类型不匹配的事件不会影响其他评论区。
        sent.emit(CommentSent(oid = 7001L, type = 17))
        advanceUntilIdle()
        assertEquals(listOf(4, 1, 6, 1), viewModel.uiState.value.items.map { it.stats.commentCount })
    }

    @Test
    fun `comment target parameters for each dynamic type are preserved`() {
        assertEquals(CommentTarget(7004L, 1), videoItem("v").copy(commentTarget = CommentTarget(7004L, 1)).commentTarget)
        assertEquals(CommentTarget(7002L, 11), imageTextItem("i", CommentTarget(7002L, 11)).commentTarget)
        assertEquals(CommentTarget(7001L, 12), articleItem("a", CommentTarget(7001L, 12)).commentTarget)
        assertEquals(CommentTarget(7003L, 17), textItem("t", commentTarget = CommentTarget(7003L, 17)).commentTarget)
        val forward = DynamicItem.Forward(
            id = "f1",
            author = user(),
            stats = DynamicStats(),
            content = "转发",
            original = textItem("t2"),
            commentTarget = CommentTarget(7005L, 17),
        )
        assertEquals(CommentTarget(7005L, 17), forward.commentTarget)
    }

    @Test
    fun `follow success updates author state and failure rolls back`() = runTest(dispatcher) {
        feedSource.enqueuePage(items = listOf(textItem("t1", authorMid = 42L)), end = true)
        val viewModel = DynamicViewModel(feedSource, actionSource)
        observeUiState(viewModel)
        advanceUntilIdle()
        collectEffects(viewModel)
        val initial = viewModel.uiState.value.items.single()
        assertFalse(initial.authorFollowed)

        viewModel.onFollowClick(initial.item)
        advanceUntilIdle()

        val followed = viewModel.uiState.value.items.single()
        assertTrue(followed.authorFollowed)
        assertFalse(followed.followPending)
        assertEquals(1, actionSource.followCalls)
        assertTrue(effects.isEmpty())

        actionSource.followResult = AppResult.Failure(AppError.Timeout)
        viewModel.onFollowClick(followed.item)
        advanceUntilIdle()

        val rolledBack = viewModel.uiState.value.items.single()
        assertTrue(rolledBack.authorFollowed)
        assertFalse(rolledBack.followPending)
        assertEquals(2, actionSource.followCalls)
        assertEquals(
            listOf<DynamicEffect>(DynamicEffect.ShowMessage("请求超时，检查网络后重试")),
            effects,
        )
    }

    @Test
    fun `login required blocks loading until login state flips`() = runTest(dispatcher) {
        var loggedIn = false
        feedSource.enqueuePage(items = listOf(textItem("a")), end = true)
        val viewModel = DynamicViewModel(feedSource, actionSource, isLoggedIn = { loggedIn })
        observeUiState(viewModel)
        advanceUntilIdle()

        assertTrue(viewModel.uiState.value.loginRequired)
        assertTrue(feedSource.requestedKeys.isEmpty())
        assertEquals(0, feedSource.pagerCreations)

        loggedIn = true
        viewModel.onLoginStateChanged(true)
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertFalse(state.loginRequired)
        assertEquals(listOf("a"), state.items.map { it.item.id })
        assertEquals(1, feedSource.pagerCreations)
    }

    @Test
    fun `clear resets feed and action state on logout`() = runTest(dispatcher) {
        var loggedIn = true
        feedSource.enqueuePage(items = listOf(textItem("a")), end = true)
        val viewModel = DynamicViewModel(feedSource, actionSource, isLoggedIn = { loggedIn })
        observeUiState(viewModel)
        advanceUntilIdle()
        assertEquals(1, viewModel.uiState.value.items.size)

        loggedIn = false
        viewModel.clear()
        advanceUntilIdle()

        val cleared = viewModel.uiState.value
        assertTrue(cleared.loginRequired)
        assertTrue(cleared.items.isEmpty())
        assertFalse(cleared.initialized)
        assertEquals(1, actionSource.clearCalls)
    }

    @Test
    fun `login required action failure emits RequireLogin`() = runTest(dispatcher) {
        feedSource.enqueuePage(items = listOf(videoItem("v1")), end = true)
        val viewModel = DynamicViewModel(feedSource, actionSource)
        observeUiState(viewModel)
        advanceUntilIdle()
        collectEffects(viewModel)
        actionSource.likeResult = AppResult.Failure(AppError.LoginRequired)

        viewModel.onLikeClick(viewModel.uiState.value.items.single().item)
        advanceUntilIdle()

        assertEquals(listOf<DynamicEffect>(DynamicEffect.RequireLogin), effects)
    }

    @Test
    fun `ui state stays cold until observed`() = runTest(dispatcher) {
        feedSource.enqueuePage(items = listOf(videoItem("v1")), end = true)
        val viewModel = DynamicViewModel(feedSource, actionSource)

        advanceUntilIdle()

        val cold = viewModel.uiState.value
        assertTrue(cold.items.isEmpty())
        assertFalse(cold.initialized)

        observeUiState(viewModel)
        advanceUntilIdle()

        val observed = viewModel.uiState.value
        assertEquals(listOf("v1"), observed.items.map { it.item.id })
        assertTrue(observed.initialized)
    }

    @Test
    fun `video like and forward from dynamic keep detail favorite count default`() = runTest(dispatcher) {
        feedSource.enqueuePage(
            items = listOf(videoItem("v1", bvid = "BV1")),
            end = true,
        )
        val repository = ActionRepository(SuccessfulDynamicActionApi())
        val viewModel = DynamicViewModel(feedSource, RepositoryDynamicActionSource(repository))
        observeUiState(viewModel)
        advanceUntilIdle()

        val item = viewModel.uiState.value.items.single().item
        viewModel.onLikeClick(item)
        advanceUntilIdle()
        viewModel.onForwardClick(item)
        advanceUntilIdle()

        val detail = repository.videoState(
            "BV1",
            ActionState(likeCount = 10, coinCount = 2, favoriteCount = 3, forwardCount = 2),
        )
        assertTrue(detail.liked)
        assertEquals(11, detail.likeCount)
        assertEquals(3, detail.favoriteCount)
        assertFalse(detail.favorited)
        assertTrue(detail.forwarded)
        assertEquals(3, detail.forwardCount)
    }

    @Test
    fun `like on one card reuses unchanged card instances`() = runTest(dispatcher) {
        feedSource.enqueuePage(
            items = listOf(
                videoItem("v1", bvid = "BV1"),
                videoItem("v2", bvid = "BV2"),
                textItem("t3"),
            ),
            end = true,
        )
        val viewModel = DynamicViewModel(feedSource, actionSource)
        observeUiState(viewModel)
        advanceUntilIdle()
        val before = viewModel.uiState.value.items

        viewModel.onLikeClick(before.first().item)
        advanceUntilIdle()

        val after = viewModel.uiState.value.items
        assertTrue(after.first().stats.liked)
        assertSame(before[1], after[1])
        assertSame(before[2], after[2])
    }

    @Test
    fun `merge rebuilds only cards affected by bvid id mid comment or pending`() {
        val v1 = videoItem("v1", bvid = "BV1", authorMid = 1L)
        val v2 = videoItem("v2", bvid = "BV2", authorMid = 1L)
        val d3 = textItem("d3", authorMid = 1L, commentTarget = CommentTarget(7003L, 17))
        val d4 = textItem("d4", authorMid = 2L, commentTarget = CommentTarget(7004L, 18))
        val items = listOf(v1, v2, d3, d4)
        val base = feedSnapshot(items)
        val previous = items.map { it.toCardUi(base) }
        val changed = base.copy(
            videoStates = mapOf("BV2" to ActionState(liked = true, likeCount = 20, forwarded = true, forwardCount = 4)),
            dynamicStates = mapOf("d3" to ActionState(liked = true, likeCount = 5)),
            commentBoosts = mapOf(commentTargetKey(d3.commentTarget!!) to 2),
            userStates = mapOf(2L to ActionState(followed = true)),
            pending = setOf(forwardActionKey("BV2"), followActionKey(2L)),
        )
        val builds = mutableListOf<DynamicItem>()

        val merged = mergeDynamicCards(previous, base, changed) { item, snapshot ->
            builds += item
            item.toCardUi(snapshot)
        }

        assertEquals(listOf<DynamicItem>(v2, d3, d4), builds)
        assertSame(previous[0], merged[0])
        assertNotSame(previous[1], merged[1])
        assertNotSame(previous[2], merged[2])
        assertNotSame(previous[3], merged[3])
        assertTrue(merged[1].stats.liked)
        assertTrue(merged[1].stats.forwarded)
        assertTrue(merged[1].forwardPending)
        assertTrue(merged[2].stats.liked)
        assertEquals(2, merged[2].stats.commentCount)
        assertTrue(merged[3].authorFollowed)
        assertTrue(merged[3].followPending)
    }

    @Test
    fun `merge does not rebuild cards on changes outside their bvid id and mid`() {
        val items = listOf(videoItem("v1", bvid = "BV1", authorMid = 1L), textItem("d2", authorMid = 1L))
        val base = feedSnapshot(items)
        val previous = items.map { it.toCardUi(base) }
        val unrelated = base.copy(
            dynamicStates = mapOf("other" to ActionState(liked = true)),
            videoStates = mapOf("BV999" to ActionState(liked = true)),
            commentBoosts = mapOf("2:99" to 3),
            userStates = mapOf(99L to ActionState(followed = true)),
            pending = setOf(likeActionKey("BV999"), followActionKey(99L)),
        )
        val builds = mutableListOf<DynamicItem>()

        val merged = mergeDynamicCards(previous, base, unrelated) { item, snapshot ->
            builds += item
            item.toCardUi(snapshot)
        }

        assertTrue(builds.isEmpty())
        assertSame(previous, merged)
    }

    private fun feedSnapshot(items: List<DynamicItem>): DynamicFeedSnapshot = DynamicFeedSnapshot(
        paging = PagingState(items = items),
        dynamicStates = emptyMap(),
        commentBoosts = emptyMap(),
        videoStates = emptyMap(),
        userStates = emptyMap(),
        pending = emptySet(),
        loginRequired = false,
    )

    @Test
    fun `failed forward rollback replaces optimistically forwarded card on merge`() = runTest(dispatcher) {
        feedSource.enqueuePage(
            items = listOf(videoItem("v1", bvid = "BV1")),
            end = true,
        )
        val viewModel = DynamicViewModel(feedSource, actionSource)
        observeUiState(viewModel)
        advanceUntilIdle()
        val before = viewModel.uiState.value.items.single()
        assertFalse(before.stats.forwarded)
        assertEquals(2, before.stats.forwardCount)

        actionSource.forwardResult = AppResult.Failure(AppError.NetworkUnavailable)
        viewModel.onForwardClick(before.item)
        advanceUntilIdle()

        val rolledBack = viewModel.uiState.value.items.single()
        assertFalse(rolledBack.stats.forwarded)
        assertEquals(2, rolledBack.stats.forwardCount)
        assertFalse(rolledBack.forwardPending)

        // 再次刷新复用旧卡片时也不能保留乐观转发状态。
        feedSource.enqueuePage(
            items = listOf(videoItem("v1", bvid = "BV1")),
            end = true,
        )
        viewModel.refresh()
        advanceUntilIdle()

        val refreshed = viewModel.uiState.value.items.single()
        assertFalse(refreshed.stats.forwarded)
        assertEquals(2, refreshed.stats.forwardCount)
    }

    @Test
    fun `negative visible index and blank click targets are ignored without crashing`() = runTest(dispatcher) {
        feedSource.enqueuePage(
            items = listOf(videoItem("v1"), textItem("t1")),
            end = true,
        )
        val viewModel = DynamicViewModel(feedSource, actionSource)
        observeUiState(viewModel)
        advanceUntilIdle()

        viewModel.onVisibleIndexChanged(-1)
        viewModel.onLikeClick(DynamicItem.Text(id = "", content = "无 id"))
        viewModel.onForwardClick(DynamicItem.Video(id = "", video = VideoSummary(bvid = "  ")))
        viewModel.onFollowClick(DynamicItem.Text(id = "x", author = user(mid = 0L)))
        advanceUntilIdle()

        assertEquals(listOf<String?>(null), feedSource.requestedKeys)
        assertEquals(0, actionSource.likeCalls)
        assertEquals(0, actionSource.forwardCalls)
        assertEquals(0, actionSource.followCalls)
        assertEquals(listOf("v1", "t1"), viewModel.uiState.value.items.map { it.item.id })
    }

    private fun user(mid: Long = 1L, name: String = "测试 UP"): UserSummary = UserSummary(
        mid = mid,
        name = name,
        avatarUrl = "",
    )

    private fun videoItem(
        id: String,
        bvid: String = "BV1xx411c7mD",
        authorMid: Long = 1L,
    ): DynamicItem.Video = DynamicItem.Video(
        id = id,
        author = user(authorMid),
        publishedAtSec = 1_700_000_000L,
        stats = DynamicStats(likeCount = 10, forwardCount = 2, commentCount = 3),
        content = "视频动态 $id",
        video = VideoSummary(
            bvid = bvid,
            aid = 100L,
            title = "视频 $id",
            up = user(authorMid),
        ),
    )

    private fun textItem(
        id: String,
        authorMid: Long = 1L,
        commentTarget: CommentTarget = CommentTarget(7003L, 17),
    ): DynamicItem.Text = DynamicItem.Text(
        id = id,
        author = user(authorMid),
        publishedAtSec = 1_700_000_000L,
        stats = DynamicStats(likeCount = 1, forwardCount = 0, commentCount = 0),
        content = "文字动态 $id",
        commentTarget = commentTarget,
    )

    private fun imageTextItem(
        id: String,
        commentTarget: CommentTarget,
    ): DynamicItem.ImageText = DynamicItem.ImageText(
        id = id,
        author = user(),
        publishedAtSec = 1_700_000_000L,
        stats = DynamicStats(likeCount = 2, forwardCount = 0, commentCount = 0),
        content = "图文动态 $id",
        images = emptyList(),
        commentTarget = commentTarget,
    )

    private fun articleItem(
        id: String,
        commentTarget: CommentTarget,
    ): DynamicItem.Article = DynamicItem.Article(
        id = id,
        author = user(),
        publishedAtSec = 1_700_000_000L,
        stats = DynamicStats(likeCount = 5, forwardCount = 1, commentCount = 5),
        title = "文章 $id",
        summary = "摘要",
        coverUrl = null,
        url = "https://www.bilibili.com/read/cv1",
        commentTarget = commentTarget,
    )
}

private class SuccessfulDynamicActionApi : ActionApi {
    override suspend fun like(bvid: String, aid: Long, liked: Boolean): AppResult<Unit> =
        AppResult.Success(Unit)

    override suspend fun coin(bvid: String, aid: Long, count: Int): AppResult<Unit> =
        AppResult.Success(Unit)

    override suspend fun favorite(
        bvid: String,
        aid: Long,
        favorite: Boolean,
        folderId: Long?,
    ): AppResult<Unit> = AppResult.Success(Unit)

    override suspend fun follow(mid: Long, follow: Boolean): AppResult<Unit> = AppResult.Success(Unit)

    override suspend fun forward(bvid: String, aid: Long, content: String?): AppResult<Unit> =
        AppResult.Success(Unit)
}
