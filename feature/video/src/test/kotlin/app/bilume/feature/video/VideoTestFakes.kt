package app.bilume.feature.video

import app.bilume.core.common.AppError
import app.bilume.core.common.AppResult
import app.bilume.core.common.PageResult
import app.bilume.core.common.PagingState
import app.bilume.core.danmaku.Danmaku
import app.bilume.core.data.comment.CommentInteraction
import app.bilume.core.data.danmaku.DanmakuSegment
import app.bilume.core.datastore.AppPreferences
import app.bilume.core.datastore.CacheClearTarget
import app.bilume.core.datastore.SettingsRepository
import app.bilume.core.model.Comment
import app.bilume.core.model.CommentKind
import app.bilume.core.model.Reply
import app.bilume.core.model.UserSummary
import app.bilume.core.model.VideoDetail
import app.bilume.core.model.VideoPage
import app.bilume.core.model.VideoStat
import app.bilume.core.model.VideoSummary
import app.bilume.core.player.PlayableMedia
import app.bilume.core.player.PlaybackHistoryStore
import app.bilume.core.player.PlaybackMediaResolver
import app.bilume.core.player.PlaybackQueueItem
import app.bilume.core.player.PlaybackQueueSource
import app.bilume.core.player.PlaybackRequest
import app.bilume.core.player.PlaybackSessionControl
import app.bilume.core.player.PlaybackSessionMetadata
import app.bilume.core.player.PlaybackSessionSnapshot
import app.bilume.core.player.PlayerEngine
import app.bilume.core.player.PlayerState
import app.bilume.core.player.ResolvedPlayback
import app.bilume.core.player.SubtitleCue
import app.bilume.core.player.TimelineMark
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map

val TEST_UP = UserSummary(
    mid = 42L,
    name = "测试UP",
    avatarUrl = "",
    level = 6,
    isVip = false,
    vipLabel = "",
    sign = "",
)

fun testDetail(
    bvid: String = "BV1test00001",
    aid: Long = 100L,
    cid: Long = 1001L,
    title: String = "测试视频",
    durationSec: Long = 600L,
    pages: List<VideoPage> = listOf(
        VideoPage(cid = 1001L, page = 1, title = "第一集", durationSec = 600L),
        VideoPage(cid = 1002L, page = 2, title = "第二集", durationSec = 300L),
    ),
    related: List<VideoSummary> = emptyList(),
): VideoDetail = VideoDetail(
    bvid = bvid,
    aid = aid,
    cid = cid,
    title = title,
    coverUrl = "",
    description = "测试简介",
    durationSec = durationSec,
    publishedAtSec = 1_700_000_000L,
    up = TEST_UP,
    stat = VideoStat(
        viewCount = 1000L,
        danmakuCount = 100L,
        likeCount = 10L,
        coinCount = 2L,
        favoriteCount = 3L,
        shareCount = 4L,
        replyCount = 5L,
    ),
    pages = pages,
    related = related,
    categoryName = "测试分区",
)

fun testComment(
    rpid: Long = 501L,
    content: String = "测试评论",
    liked: Boolean = false,
    likeCount: Int = 7,
    replyCount: Int = 2,
): Comment = Comment(
    rpid = rpid,
    oid = 100L,
    rootId = 0L,
    parentId = 0L,
    author = TEST_UP,
    content = content,
    likeCount = likeCount,
    liked = liked,
    replyCount = replyCount,
    replies = emptyList(),
    isPinned = false,
    createdAtSec = 1_700_000_100L,
    kind = CommentKind.Text,
    rawType = null,
)

fun testReply(
    rpid: Long,
    content: String,
    likeCount: Int = 0,
    liked: Boolean = false,
    replyToName: String? = null,
): Reply = Reply(
    rpid = rpid,
    rootId = 501L,
    parentId = 501L,
    author = UserSummary(mid = 77L, name = "回复者"),
    content = content,
    likeCount = likeCount,
    liked = liked,
    createdAtSec = 1_700_000_100L,
    replyToName = replyToName,
)

class FakePlayerEngine : PlayerEngine, PlaybackSessionControl {
    data class LoadCall(
        val media: PlayableMedia,
        val startPositionMs: Long,
        val playWhenReady: Boolean,
    )

    val loaded = mutableListOf<LoadCall>()
    var playCalls: Int = 0
    var pauseCalls: Int = 0
    val seekCalls = mutableListOf<Long>()
    val speedCalls = mutableListOf<Float>()
    val volumeCalls = mutableListOf<Float>()
    var releaseCalls: Int = 0
    var adoptCalls: Int = 0
    var stopCalls: Int = 0
    var preserveStateOnRelease: Boolean = false
    val metadataUpdates = mutableListOf<PlaybackSessionMetadata>()
    val sessionSnapshotState = MutableStateFlow(PlaybackSessionSnapshot())
    override val sessionSnapshot: StateFlow<PlaybackSessionSnapshot> = sessionSnapshotState

    private val _state = MutableStateFlow<PlayerState>(PlayerState.Idle)
    override val state: StateFlow<PlayerState> = _state
    private val _position = MutableStateFlow(0L)
    override val positionMs: StateFlow<Long> = _position
    private val _isPlaying = MutableStateFlow(false)
    override val isPlaying: StateFlow<Boolean> = _isPlaying
    override var durationMs: Long = 0L
        private set

    override fun currentPositionMs(): Long = _position.value

    override fun load(media: PlayableMedia, startPositionMs: Long, playWhenReady: Boolean) {
        loaded += LoadCall(media, startPositionMs, playWhenReady)
        _position.value = startPositionMs
        _isPlaying.value = false
        _state.value = PlayerState.Preparing
    }

    override fun play() {
        playCalls++
        _isPlaying.value = true
        updateReady(playWhenReady = true, isPlaying = true, isBuffering = false)
    }

    override fun pause() {
        pauseCalls++
        _isPlaying.value = false
        updateReady(playWhenReady = false, isPlaying = false, isBuffering = false)
    }

    override fun seekTo(positionMs: Long) {
        seekCalls += positionMs
        _position.value = positionMs
    }

    override fun setSpeed(speed: Float) {
        speedCalls += speed
    }

    override fun setVolume(volume: Float) {
        volumeCalls += volume
    }

    override fun release() {
        releaseCalls++
        if (preserveStateOnRelease) return
        _isPlaying.value = false
        _state.value = PlayerState.Released
    }

    override fun updateSessionMetadata(metadata: PlaybackSessionMetadata) {
        metadataUpdates += metadata
    }

    override fun adoptSession() {
        adoptCalls++
    }

    override fun stopSession() {
        stopCalls++
    }

    fun emitReady(
        durationMs: Long = 600_000L,
        playWhenReady: Boolean = true,
        isPlaying: Boolean = true,
        isBuffering: Boolean = false,
        speed: Float = 1f,
        videoWidth: Int = 0,
        videoHeight: Int = 0,
    ) {
        this.durationMs = durationMs
        _isPlaying.value = isPlaying
        _state.value = PlayerState.Ready(
            durationMs = durationMs,
            playWhenReady = playWhenReady,
            isPlaying = isPlaying,
            isBuffering = isBuffering,
            speed = speed,
            videoWidth = videoWidth,
            videoHeight = videoHeight,
        )
    }

    fun emitEnded() {
        _isPlaying.value = false
        _state.value = PlayerState.Ended(durationMs)
    }

    fun emitError(error: AppError) {
        _isPlaying.value = false
        _state.value = PlayerState.Error(error)
    }

    fun emitPosition(positionMs: Long) {
        _position.value = positionMs
    }

    private fun updateReady(playWhenReady: Boolean, isPlaying: Boolean, isBuffering: Boolean) {
        val current = _state.value
        if (current is PlayerState.Ready) {
            _state.value = current.copy(
                playWhenReady = playWhenReady,
                isPlaying = isPlaying,
                isBuffering = isBuffering,
            )
        }
    }
}

class FakeSettingsRepository(initial: AppPreferences = AppPreferences()) : SettingsRepository {
    val state = MutableStateFlow(initial)
    override val preferences: Flow<AppPreferences> = state
    override val clearRequests = MutableSharedFlow<CacheClearTarget>(extraBufferCapacity = 4)
    val updateCount: Int get() = updates.size
    private val updates = mutableListOf<AppPreferences>()

    override suspend fun update(transform: (AppPreferences) -> AppPreferences) {
        val updated = transform(state.value)
        state.value = updated
        updates += updated
    }

    override suspend fun requestCacheClear(target: CacheClearTarget) = Unit
}

class FakeDetailSource(
    var handler: suspend (String, Boolean) -> AppResult<VideoDetail> = { bvid, _ ->
        AppResult.Success(testDetail(bvid = bvid))
    },
    var relatedHandler: suspend (String, Boolean) -> AppResult<List<VideoSummary>> = { _, _ ->
        AppResult.Success(emptyList())
    },
) : VideoDetailSource {
    val detailCalls = mutableListOf<Pair<String, Boolean>>()
    val relatedCalls = mutableListOf<Pair<String, Boolean>>()

    override suspend fun detail(bvid: String, forceRefresh: Boolean): AppResult<VideoDetail> {
        detailCalls += bvid to forceRefresh
        return handler(bvid, forceRefresh)
    }

    override suspend fun related(bvid: String, forceRefresh: Boolean): AppResult<List<VideoSummary>> {
        relatedCalls += bvid to forceRefresh
        return relatedHandler(bvid, forceRefresh)
    }
}

class FakePlaybackResolver(
    var handler: suspend (PlaybackRequest) -> AppResult<ResolvedPlayback> = { request ->
        AppResult.Success(
            ResolvedPlayback(
                media = PlayableMedia.Progressive("https://example.invalid/${request.cid}.mp4", audioUrl = null),
                durationMs = 600_000L,
            ),
        )
    },
) : PlaybackMediaResolver {
    val requests = mutableListOf<PlaybackRequest>()

    override suspend fun resolve(request: PlaybackRequest): AppResult<ResolvedPlayback> {
        requests += request
        return handler(request)
    }
}

data class ProgressReport(
    val bvid: String,
    val cid: Long,
    val positionMs: Long,
    val durationMs: Long,
)

class FakeHistoryStore : PlaybackHistoryStore {
    var storedProgress: Long? = null
    var loadProgressGate: CompletableDeferred<Unit>? = null
    val loadCalls = mutableListOf<Pair<String, Long>>()
    val reports = mutableListOf<ProgressReport>()

    override suspend fun loadProgress(bvid: String, cid: Long): Long? {
        loadCalls += bvid to cid
        loadProgressGate?.await()
        return storedProgress
    }

    override suspend fun reportProgress(
        bvid: String,
        cid: Long,
        positionMs: Long,
        durationMs: Long,
    ) {
        reports += ProgressReport(bvid, cid, positionMs, durationMs)
    }
}

class FakeQueueSource : PlaybackQueueSource {
    var queue: List<PlaybackQueueItem> = emptyList()
    var next: PlaybackQueueItem? = null
    val nextCalls = mutableListOf<PlaybackQueueItem>()

    override suspend fun loadQueue(bvid: String, cid: Long): List<PlaybackQueueItem> = queue

    override suspend fun nextAfter(item: PlaybackQueueItem): PlaybackQueueItem? {
        nextCalls += item
        return next
    }
}

class FakeDanmakuPort : DanmakuPort {
    data class PrefetchCall(
        val cid: Long,
        val positionMs: Long,
        val durationMs: Long,
        val speed: Float,
    )

    private val cache = MutableStateFlow<Map<Int, List<Danmaku>>>(emptyMap())
    val prefetchCalls = mutableListOf<PrefetchCall>()
    val loadCalls = mutableListOf<Triple<Long, Int, Boolean>>()
    var clearCalls: Int = 0

    override fun cachedFlow(cid: Long): Flow<Map<Int, List<Danmaku>>> = cache

    override suspend fun prefetch(
        cid: Long,
        positionMs: Long,
        durationMs: Long,
        speed: Float,
    ): List<AppResult<DanmakuSegment>> {
        prefetchCalls += PrefetchCall(cid, positionMs, durationMs, speed)
        return emptyList()
    }

    override suspend fun loadSegment(
        cid: Long,
        segmentIndex: Int,
        durationMs: Long,
        force: Boolean,
    ): AppResult<DanmakuSegment> {
        loadCalls += Triple(cid, segmentIndex, force)
        return AppResult.Success(DanmakuSegment(cid, segmentIndex, emptyList(), 0L))
    }

    override fun clear(cid: Long) {
        clearCalls++
    }

    fun emitCache(segments: Map<Int, List<Danmaku>>) {
        cache.value = segments
    }
}

class FakeCommentPager(
    initial: PagingState<Comment> = PagingState(),
) : VideoCommentPager {
    private val _state = MutableStateFlow(initial)
    override val state: StateFlow<PagingState<Comment>> = _state
    var refreshCalls: Int = 0
    var loadMoreCalls: Int = 0

    fun emit(value: PagingState<Comment>) {
        _state.value = value
    }

    override fun refresh() {
        refreshCalls++
    }

    override fun loadMore() {
        loadMoreCalls++
    }
}

class FakeReplyPager(
    initial: PagingState<Reply> = PagingState(),
    initialTotal: Int = 0,
) : VideoReplyPager {
    private val _state = MutableStateFlow(initial)
    override val state: StateFlow<PagingState<Reply>> = _state
    private val _total = MutableStateFlow(initialTotal)
    override val total: StateFlow<Int> = _total
    var refreshCalls: Int = 0
    var loadMoreCalls: Int = 0
    var retryCalls: Int = 0
    var retryLoadMoreCalls: Int = 0
    var lastVisibleIndex: Int? = null

    fun emit(value: PagingState<Reply>, total: Int? = null) {
        _state.value = value
        if (total != null) _total.value = total
    }

    override fun refresh() { refreshCalls++ }
    override fun loadMore() { loadMoreCalls++ }
    override fun retry() { retryCalls++ }
    override fun retryLoadMore() { retryLoadMoreCalls++ }
    override fun onVisibleIndexChanged(lastVisibleIndex: Int) { this.lastVisibleIndex = lastVisibleIndex }
}

class FakeCommentPort : VideoCommentPort {
    data class SendCall(
        val oid: Long,
        val content: String,
        val rootId: Long,
        val parentId: Long,
        val type: Int,
        val replyToName: String?,
    )

    override val interactions = MutableStateFlow<Map<Long, CommentInteraction>>(emptyMap())
    override val pendingComments = MutableStateFlow<List<Comment>>(emptyList())
    val pagers = mutableListOf<Triple<Long, VideoCommentSort, FakeCommentPager>>()
    var createPagerFailure: Throwable? = null
    val replyPagers = mutableListOf<Triple<Long, Long, FakeReplyPager>>()
    val sendCalls = mutableListOf<SendCall>()
    val likeCalls = mutableListOf<Triple<Long, Long, Boolean>>()
    val likeDislikedCalls = mutableListOf<Boolean>()
    val dislikeCalls = mutableListOf<Pair<Long, Boolean>>()
    var pageState: (Long, VideoCommentSort) -> PagingState<Comment> = { _, _ ->
        PagingState(items = listOf(testComment()), initialized = true, end = true)
    }
    var replyPageState: (Long, Long, Int) -> PagingState<Reply> = { _, _, _ ->
        PagingState(initialized = true, end = true)
    }
    var replyTotal: Int = 0
    var toggleLikeHandler: suspend (Long, Long, Boolean, Int, Boolean) -> AppResult<CommentInteraction> =
        { _, _, liked, count, disliked ->
            val nextLiked = !liked
            AppResult.Success(
                CommentInteraction(
                    liked = nextLiked,
                    likeCount = (count + if (nextLiked) 1 else -1).coerceAtLeast(0),
                    disliked = if (nextLiked) false else disliked,
                ),
            )
        }
    var toggleDislikeHandler: suspend (Long, Long, Boolean, Int, Boolean) -> AppResult<CommentInteraction> = { _, _, liked, count, disliked ->
        val nextDisliked = !disliked
        AppResult.Success(
            CommentInteraction(
                liked = if (nextDisliked) false else liked,
                likeCount = if (nextDisliked && liked) (count - 1).coerceAtLeast(0) else count,
                disliked = nextDisliked,
            ),
        )
    }
    var sendHandler: suspend (Long, String, Long, Long) -> AppResult<Comment> = { _, content, _, _ ->
        AppResult.Success(testComment(rpid = 999L, content = content))
    }
    var typedSendHandler: (suspend (SendCall) -> AppResult<Comment>)? = null

    override fun effectiveComment(comment: Comment): Comment {
        val interaction = interactions.value[comment.rpid] ?: return comment
        return comment.copy(liked = interaction.liked, likeCount = interaction.likeCount, disliked = interaction.disliked)
    }

    override fun effectiveReply(reply: Reply): Reply {
        val interaction = interactions.value[reply.rpid] ?: return reply
        return reply.copy(liked = interaction.liked, likeCount = interaction.likeCount, disliked = interaction.disliked)
    }

    override fun createPager(scope: CoroutineScope, oid: Long, sort: VideoCommentSort): VideoCommentPager {
        createPagerFailure?.let { throw it }
        val pager = FakeCommentPager(pageState(oid, sort))
        pagers += Triple(oid, sort, pager)
        return pager
    }

    override fun createRepliesPager(
        scope: CoroutineScope,
        root: Long,
        oid: Long,
        type: Int,
    ): VideoReplyPager {
        val pager = FakeReplyPager(replyPageState(root, oid, type), replyTotal)
        replyPagers += Triple(root, oid, pager)
        return pager
    }

    override suspend fun toggleLike(
        oid: Long,
        rpid: Long,
        currentLiked: Boolean,
        currentLikeCount: Int,
    ): AppResult<CommentInteraction> {
        likeCalls += Triple(oid, rpid, !currentLiked)
        likeDislikedCalls += false
        return toggleLikeHandler(oid, rpid, currentLiked, currentLikeCount, false)
    }

    override suspend fun toggleLike(
        oid: Long,
        rpid: Long,
        currentLiked: Boolean,
        currentLikeCount: Int,
        currentDisliked: Boolean,
    ): AppResult<CommentInteraction> {
        likeCalls += Triple(oid, rpid, !currentLiked)
        likeDislikedCalls += currentDisliked
        return toggleLikeHandler(oid, rpid, currentLiked, currentLikeCount, currentDisliked)
    }

    override suspend fun toggleLike(
        oid: Long,
        rpid: Long,
        currentLiked: Boolean,
        currentLikeCount: Int,
        currentDisliked: Boolean,
        type: Int,
    ): AppResult<CommentInteraction> {
        likeCalls += Triple(oid, rpid, !currentLiked)
        likeDislikedCalls += currentDisliked
        return toggleLikeHandler(oid, rpid, currentLiked, currentLikeCount, currentDisliked)
    }

    override suspend fun toggleDislike(
        oid: Long,
        rpid: Long,
        currentLiked: Boolean,
        currentLikeCount: Int,
        currentDisliked: Boolean,
        type: Int,
    ): AppResult<CommentInteraction> {
        dislikeCalls += oid to !currentDisliked
        return toggleDislikeHandler(oid, rpid, currentLiked, currentLikeCount, currentDisliked)
    }

    override suspend fun sendComment(
        oid: Long,
        content: String,
        rootId: Long,
        parentId: Long,
    ): AppResult<Comment> = sendComment(oid, content, rootId, parentId, 1, null)

    override suspend fun sendComment(
        oid: Long,
        content: String,
        rootId: Long,
        parentId: Long,
        type: Int,
        replyToName: String?,
    ): AppResult<Comment> {
        val call = SendCall(oid, content, rootId, parentId, type, replyToName)
        sendCalls += call
        return typedSendHandler?.invoke(call) ?: sendHandler(oid, content, rootId, parentId)
    }
}

class FakeActionPort : VideoActionPort {
    override val videoStates = MutableStateFlow<Map<String, app.bilume.core.data.action.ActionState>>(emptyMap())
    override val userStates = MutableStateFlow<Map<Long, app.bilume.core.data.action.ActionState>>(emptyMap())
    var toggleLikeHandler: suspend (String, Long, Boolean, Int) -> AppResult<app.bilume.core.data.action.ActionState> = { _, _, liked, count ->
        AppResult.Success(
            app.bilume.core.data.action.ActionState(
                liked = !liked,
                likeCount = (count + if (liked) -1 else 1).coerceAtLeast(0),
            ),
        )
    }
    var addCoinHandler: suspend (String, Long, Int, Int) -> AppResult<app.bilume.core.data.action.ActionState> = { _, _, _, count ->
        AppResult.Success(app.bilume.core.data.action.ActionState(coinCount = count + 1, coined = true))
    }
    var toggleFavoriteHandler: suspend (String, Long, Boolean, Int) -> AppResult<app.bilume.core.data.action.ActionState> = { _, _, _, _ ->
        AppResult.Failure(AppError.Unknown(null))
    }
    var toggleFollowHandler: suspend (Long, Boolean, Int) -> AppResult<app.bilume.core.data.action.ActionState> = { _, _, _ ->
        AppResult.Failure(AppError.Unknown(null))
    }
    var forwardHandler: suspend (String, Long, String?, Int) -> AppResult<app.bilume.core.data.action.ActionState> = { _, _, _, _ ->
        AppResult.Failure(AppError.Unknown(null))
    }
    val calls = mutableListOf<String>()

    override fun videoState(bvid: String, defaults: app.bilume.core.data.action.ActionState) =
        videoStates.value[bvid] ?: defaults

    override fun userState(mid: Long, defaults: app.bilume.core.data.action.ActionState) =
        userStates.value[mid] ?: defaults

    override suspend fun toggleLike(
        bvid: String,
        aid: Long,
        currentLiked: Boolean,
        currentLikeCount: Int,
        currentState: app.bilume.core.data.action.ActionState?,
    ): AppResult<app.bilume.core.data.action.ActionState> {
        calls += "like:$bvid:$aid"
        return toggleLikeHandler(bvid, aid, currentLiked, currentLikeCount)
    }

    override suspend fun addCoin(
        bvid: String,
        aid: Long,
        count: Int,
        currentCoinCount: Int,
        currentState: app.bilume.core.data.action.ActionState?,
    ): AppResult<app.bilume.core.data.action.ActionState> {
        calls += "coin:$bvid:$aid"
        return addCoinHandler(bvid, aid, count, currentCoinCount)
    }

    override suspend fun toggleFavorite(
        bvid: String,
        aid: Long,
        currentFavorited: Boolean,
        currentFavoriteCount: Int,
        folderId: Long?,
        currentState: app.bilume.core.data.action.ActionState?,
    ): AppResult<app.bilume.core.data.action.ActionState> {
        calls += "favorite:$bvid:$aid"
        return toggleFavoriteHandler(bvid, aid, currentFavorited, currentFavoriteCount)
    }

    override suspend fun toggleFollow(
        mid: Long,
        currentFollowing: Boolean,
        currentFollowerCount: Int,
        currentState: app.bilume.core.data.action.ActionState?,
    ): AppResult<app.bilume.core.data.action.ActionState> {
        calls += "follow:$mid"
        return toggleFollowHandler(mid, currentFollowing, currentFollowerCount)
    }

    override suspend fun forward(
        bvid: String,
        aid: Long,
        content: String?,
        currentForwardCount: Int,
        currentState: app.bilume.core.data.action.ActionState?,
    ): AppResult<app.bilume.core.data.action.ActionState> {
        calls += "forward:$bvid:$aid"
        return forwardHandler(bvid, aid, content, currentForwardCount)
    }
}

class FakeTimelineMarksPort : TimelineMarksPort {
    val marks = MutableStateFlow<List<TimelineMark>>(emptyList())
    override fun observeMarks(bvid: String): Flow<List<TimelineMark>> = marks
}

class FakeSubtitleLoader : SubtitleLoader {
    var calls: Int = 0
    override suspend fun load(url: String): AppResult<List<SubtitleCue>> {
        calls++
        return AppResult.Success(emptyList())
    }
}

class VideoTestHarness(
    val engine: FakePlayerEngine = FakePlayerEngine(),
    val settings: FakeSettingsRepository = FakeSettingsRepository(),
    val detailSource: FakeDetailSource = FakeDetailSource(),
    val resolver: FakePlaybackResolver = FakePlaybackResolver(),
    val history: FakeHistoryStore = FakeHistoryStore(),
    val queue: FakeQueueSource = FakeQueueSource(),
    val danmaku: FakeDanmakuPort = FakeDanmakuPort(),
    val comments: FakeCommentPort = FakeCommentPort(),
    val actions: FakeActionPort = FakeActionPort(),
    val timelineMarks: FakeTimelineMarksPort = FakeTimelineMarksPort(),
    val subtitleLoader: FakeSubtitleLoader = FakeSubtitleLoader(),
    val isLoggedIn: MutableStateFlow<Boolean> = MutableStateFlow(true),
    var nowMs: Long = 0L,
    val playerFactoryOverride: VideoPlayerFactory? = null,
    val offlineDownloads: app.bilume.core.offline.OfflineDownloads? = null,
) {
    val dependencies = VideoDependencies(
        detailSource = detailSource,
        playbackResolver = resolver,
        historyStore = history,
        queueSource = queue,
        danmaku = danmaku,
        comments = comments,
        actions = actions,
        settings = settings,
        playerFactory = playerFactoryOverride ?: VideoPlayerFactory { engine },
        isLoggedIn = isLoggedIn,
        timelineMarks = timelineMarks,
        subtitleLoader = subtitleLoader,
        clockMs = { nowMs },
        clockSec = { nowMs / 1000L },
        offlineDownloads = offlineDownloads,
    )
}
