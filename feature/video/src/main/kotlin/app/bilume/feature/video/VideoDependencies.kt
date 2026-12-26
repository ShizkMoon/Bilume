package app.bilume.feature.video

import app.bilume.core.offline.OfflineDownloads
import android.content.Context
import app.bilume.core.common.AppResult
import app.bilume.core.common.PagingState
import app.bilume.core.data.action.ActionRepository
import app.bilume.core.data.action.ActionState
import app.bilume.core.data.comment.CommentInteraction
import app.bilume.core.data.comment.CommentReplyPager
import app.bilume.core.data.comment.CommentRepository
import app.bilume.core.data.danmaku.DanmakuRepository
import app.bilume.core.data.danmaku.DanmakuSegment
import app.bilume.core.data.library.LibraryRepository
import app.bilume.core.data.playback.PlaybackRepository
import app.bilume.core.data.timeline.TimelineMarkRepository
import app.bilume.core.data.video.VideoRepository
import app.bilume.core.datastore.SettingsRepository
import app.bilume.core.danmaku.Danmaku
import app.bilume.core.danmaku.DanmakuMode
import app.bilume.core.model.Comment
import app.bilume.core.model.Reply
import app.bilume.core.model.VideoDetail
import app.bilume.core.model.VideoSummary
import app.bilume.core.player.DefaultCdnCandidateSelector
import app.bilume.core.player.PlaybackControllerConfig
import app.bilume.core.player.PlaybackHistoryStore
import app.bilume.core.player.PlaybackMediaResolver
import app.bilume.core.player.PlaybackQueueSource
import app.bilume.core.player.PlayerEngine
import app.bilume.core.player.SubtitleCue
import app.bilume.core.player.SubtitleParser
import app.bilume.core.player.TimelineMark
import app.bilume.core.player.media3.PlaybackSessionPlayerEngineFactory
import app.bilume.core.common.CursorPager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

/** 创建单个 [PlayerEngine] 的工厂；由 app 注入，ViewModel 不直接创建依赖 Context 的引擎。 */
fun interface VideoPlayerFactory {
    fun create(): PlayerEngine
}

/**
 * 后台播放会话代理工厂；真实 ExoPlayer 由 App 的 PlaybackService 持有并在视频/番剧间共享。
 * 页面只拿到可重连的代理，不再各自创建 ExoPlayer 抢音频焦点。
 */
class SessionVideoPlayerFactory(context: Context) : VideoPlayerFactory {
    private val appContext: Context = context.applicationContext

    override fun create(): PlayerEngine = PlaybackSessionPlayerEngineFactory.create(appContext)
}

/** 视频详情与相关推荐数据源（由 `VideoRepository` 适配）。 */
interface VideoDetailSource {
    suspend fun detail(bvid: String, forceRefresh: Boolean = false): AppResult<VideoDetail>
    suspend fun related(bvid: String, forceRefresh: Boolean = false): AppResult<List<VideoSummary>>
}

class RepositoryVideoDetailSource(private val repo: VideoRepository) : VideoDetailSource {
    override suspend fun detail(bvid: String, forceRefresh: Boolean): AppResult<VideoDetail> =
        repo.detail(bvid, forceRefresh)

    override suspend fun related(bvid: String, forceRefresh: Boolean): AppResult<List<VideoSummary>> =
        repo.related(bvid, forceRefresh)
}

/** 弹幕分段数据源（由 `DanmakuRepository` 适配）。 */
interface DanmakuPort {
    fun cachedFlow(cid: Long): Flow<Map<Int, List<Danmaku>>>
    suspend fun prefetch(cid: Long, positionMs: Long, durationMs: Long, speed: Float = 1f): List<AppResult<DanmakuSegment>>
    suspend fun loadSegment(cid: Long, segmentIndex: Int, durationMs: Long = 0L, force: Boolean = false): AppResult<DanmakuSegment>
    fun clear(cid: Long)
}

class RepositoryDanmakuPort(private val repo: DanmakuRepository) : DanmakuPort {
    override fun cachedFlow(cid: Long): Flow<Map<Int, List<Danmaku>>> = repo.cachedFlow(cid)

    override suspend fun prefetch(
        cid: Long,
        positionMs: Long,
        durationMs: Long,
        speed: Float,
    ): List<AppResult<DanmakuSegment>> = repo.prefetch(cid, positionMs, durationMs, speed)

    override suspend fun loadSegment(
        cid: Long,
        segmentIndex: Int,
        durationMs: Long,
        force: Boolean,
    ): AppResult<DanmakuSegment> = repo.loadSegment(cid, segmentIndex, durationMs, force)

    override fun clear(cid: Long) = repo.clear(cid)
}

/** 评论互动与发送端口（由 `CommentRepository` 适配）。 */
interface VideoCommentPort {
    val interactions: StateFlow<Map<Long, CommentInteraction>>
    val pendingComments: StateFlow<List<Comment>>

    fun effectiveComment(comment: Comment): Comment

    fun createPager(scope: CoroutineScope, oid: Long, sort: VideoCommentSort): VideoCommentPager

    fun effectiveReply(reply: Reply): Reply = reply

    fun createRepliesPager(
        scope: CoroutineScope,
        root: Long,
        oid: Long,
        type: Int,
    ): VideoReplyPager

    suspend fun toggleLike(
        oid: Long,
        rpid: Long,
        currentLiked: Boolean,
        currentLikeCount: Int,
    ): AppResult<CommentInteraction>

    suspend fun toggleLike(
        oid: Long,
        rpid: Long,
        currentLiked: Boolean,
        currentLikeCount: Int,
        currentDisliked: Boolean,
    ): AppResult<CommentInteraction> = toggleLike(oid, rpid, currentLiked, currentLikeCount, currentDisliked, type = 1)

    suspend fun toggleLike(
        oid: Long,
        rpid: Long,
        currentLiked: Boolean,
        currentLikeCount: Int,
        type: Int,
    ): AppResult<CommentInteraction> = toggleLike(oid, rpid, currentLiked, currentLikeCount, currentDisliked = false, type = type)

    suspend fun toggleLike(
        oid: Long,
        rpid: Long,
        currentLiked: Boolean,
        currentLikeCount: Int,
        currentDisliked: Boolean,
        type: Int,
    ): AppResult<CommentInteraction> = toggleLike(oid, rpid, currentLiked, currentLikeCount, type)

    suspend fun toggleDislike(
        oid: Long,
        rpid: Long,
        currentLiked: Boolean,
        currentLikeCount: Int,
        currentDisliked: Boolean,
        type: Int,
    ): AppResult<CommentInteraction>

    suspend fun sendComment(
        oid: Long,
        content: String,
        rootId: Long = 0L,
        parentId: Long = 0L,
    ): AppResult<Comment>

    suspend fun sendComment(
        oid: Long,
        content: String,
        rootId: Long,
        parentId: Long,
        type: Int,
        replyToName: String? = null,
    ): AppResult<Comment> = sendComment(oid, content, rootId, parentId)
}

/** 评论分页接口，屏蔽 core:network 的 `CommentSort`/`CommentPage` 类型。 */
interface VideoCommentPager {
    val state: StateFlow<PagingState<Comment>>
    fun refresh()
    fun loadMore()
}

/**
 * 评论分页工厂。
 *
 * app 侧负责把 [VideoCommentSort] 映射到 API 排序并调用 `CommentRepository.createCommentsPager`，
 * 使 feature 不直接引用 core:network 类型。
 */
fun interface VideoCommentPagerFactory {
    fun create(scope: CoroutineScope, oid: Long, sort: VideoCommentSort): VideoCommentPager
}

class CursorVideoCommentPager(
    private val delegate: CursorPager<String, Comment>,
) : VideoCommentPager {
    override val state: StateFlow<PagingState<Comment>> = delegate.state
    override fun refresh() = delegate.refresh()
    override fun loadMore() = delegate.loadMore()
}

/** 楼中楼分页接口：游标分页状态 + 服务端总回复数。 */
interface VideoReplyPager {
    val state: StateFlow<PagingState<Reply>>
    val total: StateFlow<Int>
    fun refresh()
    fun loadMore()
    fun retry()
    fun retryLoadMore()
    fun onVisibleIndexChanged(lastVisibleIndex: Int)
}

class CursorVideoReplyPager(
    private val delegate: CommentReplyPager,
) : VideoReplyPager {
    override val state: StateFlow<PagingState<Reply>> get() = delegate.state
    override val total: StateFlow<Int> get() = delegate.total
    override fun refresh() = delegate.refresh()
    override fun loadMore() = delegate.loadMore()
    override fun retry() = delegate.retry()
    override fun retryLoadMore() = delegate.retryLoadMore()
    override fun onVisibleIndexChanged(lastVisibleIndex: Int) = delegate.onVisibleIndexChanged(lastVisibleIndex)
}

class RepositoryVideoCommentPort(
    private val repo: CommentRepository,
    private val pagerFactory: VideoCommentPagerFactory,
) : VideoCommentPort {
    override val interactions: StateFlow<Map<Long, CommentInteraction>> = repo.interactions
    override val pendingComments: StateFlow<List<Comment>> = repo.pendingComments

    override fun effectiveComment(comment: Comment): Comment = repo.effectiveComment(comment)

    override fun effectiveReply(reply: Reply): Reply = repo.effectiveReply(reply)

    override fun createPager(scope: CoroutineScope, oid: Long, sort: VideoCommentSort): VideoCommentPager =
        pagerFactory.create(scope, oid, sort)

    override fun createRepliesPager(
        scope: CoroutineScope,
        root: Long,
        oid: Long,
        type: Int,
    ): VideoReplyPager = CursorVideoReplyPager(repo.createRepliesPager(scope, root, oid, type))

    override suspend fun toggleLike(
        oid: Long,
        rpid: Long,
        currentLiked: Boolean,
        currentLikeCount: Int,
    ): AppResult<CommentInteraction> = repo.toggleLike(oid, rpid, currentLiked, currentLikeCount)

    override suspend fun toggleLike(
        oid: Long,
        rpid: Long,
        currentLiked: Boolean,
        currentLikeCount: Int,
        currentDisliked: Boolean,
    ): AppResult<CommentInteraction> = repo.toggleLike(oid, rpid, currentLiked, currentLikeCount, currentDisliked, type = 1)

    override suspend fun toggleLike(
        oid: Long,
        rpid: Long,
        currentLiked: Boolean,
        currentLikeCount: Int,
        currentDisliked: Boolean,
        type: Int,
    ): AppResult<CommentInteraction> = repo.toggleLike(oid, rpid, currentLiked, currentLikeCount, currentDisliked, type)

    override suspend fun toggleDislike(
        oid: Long,
        rpid: Long,
        currentLiked: Boolean,
        currentLikeCount: Int,
        currentDisliked: Boolean,
        type: Int,
    ): AppResult<CommentInteraction> =
        repo.toggleDislike(oid, rpid, currentLiked, currentLikeCount, currentDisliked, type)

    override suspend fun sendComment(
        oid: Long,
        content: String,
        rootId: Long,
        parentId: Long,
    ): AppResult<Comment> = repo.sendComment(oid, content, rootId, parentId)

    override suspend fun sendComment(
        oid: Long,
        content: String,
        rootId: Long,
        parentId: Long,
        type: Int,
        replyToName: String?,
    ): AppResult<Comment> = repo.sendComment(oid, content, rootId, parentId, type, replyToName)
}

/** 视频/用户互动端口（由 `ActionRepository` 适配）。 */
interface VideoActionPort {
    val videoStates: StateFlow<Map<String, ActionState>>
    val userStates: StateFlow<Map<Long, ActionState>>

    fun videoState(bvid: String, defaults: ActionState): ActionState
    fun userState(mid: Long, defaults: ActionState): ActionState

    suspend fun toggleLike(
        bvid: String,
        aid: Long,
        currentLiked: Boolean,
        currentLikeCount: Int,
        currentState: ActionState? = null,
    ): AppResult<ActionState>

    suspend fun addCoin(
        bvid: String,
        aid: Long,
        count: Int = 1,
        currentCoinCount: Int = 0,
        currentState: ActionState? = null,
    ): AppResult<ActionState>

    suspend fun toggleFavorite(
        bvid: String,
        aid: Long,
        currentFavorited: Boolean,
        currentFavoriteCount: Int = 0,
        folderId: Long? = null,
        currentState: ActionState? = null,
    ): AppResult<ActionState>

    suspend fun toggleFollow(
        mid: Long,
        currentFollowing: Boolean,
        currentFollowerCount: Int = 0,
        currentState: ActionState? = null,
    ): AppResult<ActionState>

    suspend fun forward(
        bvid: String,
        aid: Long,
        content: String? = null,
        currentForwardCount: Int = 0,
        currentState: ActionState? = null,
    ): AppResult<ActionState>
}

class RepositoryVideoActionPort(private val repo: ActionRepository) : VideoActionPort {
    override val videoStates: StateFlow<Map<String, ActionState>> = repo.videoStates
    override val userStates: StateFlow<Map<Long, ActionState>> = repo.userStates

    override fun videoState(bvid: String, defaults: ActionState): ActionState = repo.videoState(bvid, defaults)
    override fun userState(mid: Long, defaults: ActionState): ActionState = repo.userState(mid, defaults)

    override suspend fun toggleLike(
        bvid: String,
        aid: Long,
        currentLiked: Boolean,
        currentLikeCount: Int,
        currentState: ActionState?,
    ): AppResult<ActionState> = repo.toggleLike(bvid, aid, currentLiked, currentLikeCount, currentState)

    override suspend fun addCoin(
        bvid: String,
        aid: Long,
        count: Int,
        currentCoinCount: Int,
        currentState: ActionState?,
    ): AppResult<ActionState> = repo.addCoin(bvid, aid, count, currentCoinCount, currentState)

    override suspend fun toggleFavorite(
        bvid: String,
        aid: Long,
        currentFavorited: Boolean,
        currentFavoriteCount: Int,
        folderId: Long?,
        currentState: ActionState?,
    ): AppResult<ActionState> = repo.toggleFavorite(
        bvid,
        aid,
        currentFavorited,
        currentFavoriteCount,
        folderId,
        currentState,
    )

    override suspend fun toggleFollow(
        mid: Long,
        currentFollowing: Boolean,
        currentFollowerCount: Int,
        currentState: ActionState?,
    ): AppResult<ActionState> = repo.toggleFollow(mid, currentFollowing, currentFollowerCount, currentState)

    override suspend fun forward(
        bvid: String,
        aid: Long,
        content: String?,
        currentForwardCount: Int,
        currentState: ActionState?,
    ): AppResult<ActionState> = repo.forward(bvid, aid, content, currentForwardCount, currentState)
}

/** 时间轴标记端口（由 `TimelineMarkRepository` 适配）。 */
fun interface TimelineMarksPort {
    fun observeMarks(bvid: String): Flow<List<TimelineMark>>
}

class RepositoryTimelineMarksPort(private val repo: TimelineMarkRepository) : TimelineMarksPort {
    override fun observeMarks(bvid: String): Flow<List<TimelineMark>> = repo.observeMarks(bvid)
}

/** 字幕 JSON 拉取端口；默认实现用 HttpURLConnection，避免 feature 直接依赖网络核心。 */
fun interface SubtitleLoader {
    suspend fun load(url: String): AppResult<List<SubtitleCue>>
}

class HttpSubtitleLoader : SubtitleLoader {
    override suspend fun load(url: String): AppResult<List<SubtitleCue>> = withContext(Dispatchers.IO) {
        val normalized = SubtitleParser.normalizeUrl(url)
        var connection: HttpURLConnection? = null
        try {
            connection = (URL(normalized).openConnection() as HttpURLConnection).apply {
                connectTimeout = 8_000
                readTimeout = 8_000
                requestMethod = "GET"
                setRequestProperty("Accept", "application/json")
            }
            val code = connection.responseCode
            if (code !in 200..299) {
                return@withContext AppResult.Failure(app.bilume.core.common.AppError.Http(code))
            }
            val body = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            AppResult.Success(SubtitleParser.parse(body))
        } catch (cancellation: kotlinx.coroutines.CancellationException) {
            throw cancellation
        } catch (throwable: Throwable) {
            AppResult.Failure(app.bilume.core.common.AppError.NetworkUnavailable)
        } finally {
            connection?.disconnect()
        }
    }
}

/**
 * 视频页依赖集合。
 *
 * 由 app 在构造 `VideoScreen` 时注入；所有仓库交互都通过接口暴露，便于单元测试与无网络预览。
 */
class VideoDependencies(
    val detailSource: VideoDetailSource,
    val playbackResolver: PlaybackMediaResolver,
    val historyStore: PlaybackHistoryStore,
    val queueSource: PlaybackQueueSource,
    val danmaku: DanmakuPort,
    val comments: VideoCommentPort,
    val actions: VideoActionPort,
    val settings: SettingsRepository,
    val playerFactory: VideoPlayerFactory,
    val isLoggedIn: StateFlow<Boolean>,
    val timelineMarks: TimelineMarksPort? = null,
    val subtitleLoader: SubtitleLoader = HttpSubtitleLoader(),
    val clockMs: () -> Long = System::currentTimeMillis,
    val clockSec: () -> Long = { System.currentTimeMillis() / 1000L },
    val controllerConfig: PlaybackControllerConfig = PlaybackControllerConfig(),
    val registerVideo: ((bvid: String, aid: Long, title: String, coverUrl: String, upName: String) -> Unit)? = null,
    val offlineDownloads: OfflineDownloads? = null,
)

/** 用具体仓库装配默认依赖；[commentPagerFactory] 由 app 把排序枚举映射到 API。 */
fun createVideoDependencies(
    videoRepository: VideoRepository,
    playbackRepository: PlaybackRepository,
    libraryRepository: LibraryRepository,
    danmakuRepository: DanmakuRepository,
    commentRepository: CommentRepository,
    commentPagerFactory: VideoCommentPagerFactory,
    actionRepository: ActionRepository,
    settingsRepository: SettingsRepository,
    playerFactory: VideoPlayerFactory,
    isLoggedIn: StateFlow<Boolean>,
    timelineMarkRepository: TimelineMarkRepository? = null,
    subtitleLoader: SubtitleLoader = HttpSubtitleLoader(),
    clockMs: () -> Long = System::currentTimeMillis,
    clockSec: () -> Long = { System.currentTimeMillis() / 1000L },
    controllerConfig: PlaybackControllerConfig = PlaybackControllerConfig(),
    registerVideo: ((bvid: String, aid: Long, title: String, coverUrl: String, upName: String) -> Unit)? = libraryRepository::registerVideo,
    offlineDownloads: OfflineDownloads? = null,
): VideoDependencies = VideoDependencies(
    detailSource = RepositoryVideoDetailSource(videoRepository),
    playbackResolver = playbackRepository,
    historyStore = libraryRepository,
    queueSource = videoRepository,
    danmaku = RepositoryDanmakuPort(danmakuRepository),
    comments = RepositoryVideoCommentPort(commentRepository, commentPagerFactory),
    actions = RepositoryVideoActionPort(actionRepository),
    settings = settingsRepository,
    playerFactory = playerFactory,
    isLoggedIn = isLoggedIn,
    timelineMarks = timelineMarkRepository?.let(::RepositoryTimelineMarksPort),
    subtitleLoader = subtitleLoader,
    clockMs = clockMs,
    clockSec = clockSec,
    controllerConfig = controllerConfig,
    registerVideo = registerVideo,
    offlineDownloads = offlineDownloads,
)
