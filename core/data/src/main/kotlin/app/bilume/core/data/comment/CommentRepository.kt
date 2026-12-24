package app.bilume.core.data.comment

import app.bilume.core.common.ApiErrorKind
import app.bilume.core.common.AppError
import app.bilume.core.common.AppException
import app.bilume.core.common.AppResult
import app.bilume.core.common.CursorPager
import app.bilume.core.common.DefaultDispatcherProvider
import app.bilume.core.common.DispatcherProvider
import app.bilume.core.common.PageResult
import app.bilume.core.common.runCatchingApp
import app.bilume.core.data.support.unsupportedEndpoint
import app.bilume.core.model.Comment
import app.bilume.core.model.CommentKind
import app.bilume.core.model.Reply
import app.bilume.core.network.BiliApi
import app.bilume.core.network.CommentSort
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.util.Collections
import java.util.concurrent.atomic.AtomicLong

/**
 * 评论写操作端口。当前 [BiliApi] 不暴露写接口，默认实现返回类型化失败（不伪造成功）；
 * T26/后续冻结真实端点后只需替换本端口实现，仓库的乐观更新与回滚逻辑不变。
 */
interface CommentWriteApi {
    suspend fun send(
        oid: Long,
        rootId: Long,
        parentId: Long,
        content: String,
    ): AppResult<Comment>

    suspend fun like(oid: Long, rpid: Long, liked: Boolean): AppResult<Unit>

    suspend fun dislike(oid: Long, rpid: Long, disliked: Boolean): AppResult<Unit>
}

class UnsupportedCommentWriteApi : CommentWriteApi {
    override suspend fun send(
        oid: Long,
        rootId: Long,
        parentId: Long,
        content: String,
    ): AppResult<Comment> = AppResult.Failure(unsupportedEndpoint("评论发送端点未启用"))

    override suspend fun like(oid: Long, rpid: Long, liked: Boolean): AppResult<Unit> =
        AppResult.Failure(unsupportedEndpoint("评论点赞端点未启用"))

    override suspend fun dislike(oid: Long, rpid: Long, disliked: Boolean): AppResult<Unit> =
        AppResult.Failure(unsupportedEndpoint("评论点踩端点未启用"))
}

/** 评论/回复的本地互动状态（乐观更新后覆盖原始模型字段）。 */
data class CommentInteraction(
    val liked: Boolean,
    val likeCount: Int,
    val disliked: Boolean = false,
)

/**
 * 评论仓库：主评论/子回复游标分页（按 hot/time），乐观点赞/点踩/发送与失败回滚。
 *
 * - 分页由 [CursorPager] 按 rpid 去重；置顶评论保持 API 返回顺序（置顶在前）；
 * - 点赞/点踩/发送使用 [CommentWriteApi]，同一目标同一时刻只允许一个在途写请求；
 * - 失败时恢复互动状态或移除 pending 评论，不吞 [CancellationException]；
 * - 相似评论/表情等未冻结能力不做。
 */
class CommentRepository(
    private val api: BiliApi,
    private val writeApi: CommentWriteApi = UnsupportedCommentWriteApi(),
    private val dispatcherProvider: DispatcherProvider = DefaultDispatcherProvider(),
    private val clockSec: () -> Long = { System.currentTimeMillis() / 1000L },
) {
    private val lock = Any()
    private val inFlightLikes = HashSet<Long>()
    private val inFlightDislikes = HashSet<Long>()
    private val inFlightSends = HashSet<String>()
    private val pendingIdGenerator = AtomicLong(0L)

    /**
     * 本地点赞/点踩覆盖表，按访问顺序淘汰最久未用的条目，最多保留 [INTERACTION_CACHE_CAPACITY] 条。
     * 由 [lock] 保护；每次变更后把不可变快照发布到 [_interactions]，避免跨视频浏览时无界增长。
     */
    private val interactionCache = object : LinkedHashMap<Long, CommentInteraction>(
        INTERACTION_CACHE_CAPACITY,
        0.75f,
        true,
    ) {
        override fun removeEldestEntry(
            eldest: MutableMap.MutableEntry<Long, CommentInteraction>?,
        ): Boolean = size > INTERACTION_CACHE_CAPACITY
    }

    private val _interactions = MutableStateFlow<Map<Long, CommentInteraction>>(emptyMap())
    val interactions: StateFlow<Map<Long, CommentInteraction>> = _interactions.asStateFlow()

    private val _pendingComments = MutableStateFlow<List<Comment>>(emptyList())
    val pendingComments: StateFlow<List<Comment>> = _pendingComments.asStateFlow()

    fun createCommentsPager(
        scope: CoroutineScope,
        oid: Long,
        sort: CommentSort = CommentSort.Hot,
    ): CursorPager<String, Comment> = CursorPager(
        scope = scope,
        keyOf = { it.rpid },
        load = { cursor ->
            val result = when (val fetched = fetchComments(oid, cursor, sort)) {
                is AppResult.Success -> fetched.value
                is AppResult.Failure -> throw AppException(fetched.error)
            }
            val comments = result.comments
            val end = result.end || result.nextCursor.isNullOrBlank() || comments.isEmpty()
            PageResult(
                items = comments,
                nextKey = if (end) null else result.nextCursor,
                end = end,
            )
        },
        dispatcher = dispatcherProvider.io,
    )

    fun createRepliesPager(
        scope: CoroutineScope,
        root: Long,
        oid: Long? = null,
    ): CursorPager<String, Reply> = CursorPager(
        scope = scope,
        keyOf = { it.rpid },
        load = { cursor ->
            val result = when (val fetched = fetchReplies(root, cursor, oid)) {
                is AppResult.Success -> fetched.value
                is AppResult.Failure -> throw AppException(fetched.error)
            }
            val replies = result.replies
            val end = result.end || result.nextCursor.isNullOrBlank() || replies.isEmpty()
            PageResult(
                items = replies,
                nextKey = if (end) null else result.nextCursor,
                end = end,
            )
        },
        dispatcher = dispatcherProvider.io,
    )

    suspend fun comments(
        oid: Long,
        cursor: String? = null,
        sort: CommentSort = CommentSort.Hot,
    ): AppResult<app.bilume.core.network.CommentPage> = fetchComments(oid, cursor, sort)

    suspend fun replies(
        root: Long,
        cursor: String? = null,
        oid: Long? = null,
    ): AppResult<app.bilume.core.network.ReplyPage> = fetchReplies(root, cursor, oid)

    /** 把本地乐观互动状态合并到评论模型；无覆盖时原样返回。 */
    fun effectiveComment(comment: Comment): Comment {
        val interaction = interactionFor(comment.rpid) ?: return comment
        return comment.copy(liked = interaction.liked, likeCount = interaction.likeCount)
    }

    fun effectiveReply(reply: Reply): Reply {
        val interaction = interactionFor(reply.rpid) ?: return reply
        return reply.copy(liked = interaction.liked, likeCount = interaction.likeCount)
    }

    /**
     * 乐观切换点赞；同一 rpid 在途时忽略重复请求并返回当前状态。
     * 失败恢复切换前的互动状态。
     */
    suspend fun toggleLike(
        oid: Long,
        rpid: Long,
        currentLiked: Boolean,
        currentLikeCount: Int,
    ): AppResult<CommentInteraction> {
        val previous: CommentInteraction?
        val target: CommentInteraction
        synchronized(lock) {
            if (!inFlightLikes.add(rpid)) {
                return AppResult.Success(currentInteractionLocked(rpid, currentLiked, currentLikeCount))
            }
            previous = interactionCache[rpid]
            val base = previous ?: CommentInteraction(liked = currentLiked, likeCount = currentLikeCount)
            val liked = !base.liked
            val count = (base.likeCount + if (liked) 1 else -1).coerceAtLeast(0)
            target = CommentInteraction(
                liked = liked,
                likeCount = count,
                disliked = if (liked) false else base.disliked,
            )
            putInteractionLocked(rpid, target)
        }
        return try {
            when (val result = writeApi.like(oid, rpid, target.liked)) {
                is AppResult.Success -> AppResult.Success(target)
                is AppResult.Failure -> {
                    rollbackInteraction(rpid, previous)
                    AppResult.Failure(result.error)
                }
            }
        } catch (cancellation: CancellationException) {
            rollbackInteraction(rpid, previous)
            throw cancellation
        } catch (throwable: Throwable) {
            rollbackInteraction(rpid, previous)
            AppResult.Failure(AppError.Unknown(throwable))
        } finally {
            synchronized(lock) { inFlightLikes.remove(rpid) }
        }
    }

    /**
     * 乐观切换点踩；点踩成功会取消本地点赞状态（若此前已点赞）。
     * 失败恢复切换前的互动状态。
     */
    suspend fun toggleDislike(
        oid: Long,
        rpid: Long,
        currentLiked: Boolean,
        currentLikeCount: Int,
        currentDisliked: Boolean = false,
    ): AppResult<CommentInteraction> {
        val previous: CommentInteraction?
        val target: CommentInteraction
        synchronized(lock) {
            if (!inFlightDislikes.add(rpid)) {
                return AppResult.Success(currentInteractionLocked(rpid, currentLiked, currentLikeCount))
            }
            previous = interactionCache[rpid]
            val base = previous ?: CommentInteraction(
                liked = currentLiked,
                likeCount = currentLikeCount,
                disliked = currentDisliked,
            )
            val disliked = !base.disliked
            val liked = if (disliked) false else base.liked
            val count = if (disliked && base.liked) (base.likeCount - 1).coerceAtLeast(0) else base.likeCount
            target = CommentInteraction(liked = liked, likeCount = count, disliked = disliked)
            putInteractionLocked(rpid, target)
        }
        return try {
            when (val result = writeApi.dislike(oid, rpid, target.disliked)) {
                is AppResult.Success -> AppResult.Success(target)
                is AppResult.Failure -> {
                    rollbackInteraction(rpid, previous)
                    AppResult.Failure(result.error)
                }
            }
        } catch (cancellation: CancellationException) {
            rollbackInteraction(rpid, previous)
            throw cancellation
        } catch (throwable: Throwable) {
            rollbackInteraction(rpid, previous)
            AppResult.Failure(AppError.Unknown(throwable))
        } finally {
            synchronized(lock) { inFlightDislikes.remove(rpid) }
        }
    }

    /**
     * 乐观发送评论：先插入负 ID 的 pending 条目，成功后移除并返回服务端评论；失败移除并返回错误。
     * 相同内容在途时拒绝重复发送。
     */
    suspend fun sendComment(
        oid: Long,
        content: String,
        rootId: Long = 0L,
        parentId: Long = 0L,
    ): AppResult<Comment> {
        val text = content.trim()
        if (text.isEmpty()) {
            return AppResult.Failure(AppError.Unknown(IllegalArgumentException("评论内容不能为空")))
        }
        val key = "$oid:$rootId:$parentId:$text"
        val pendingId: Long
        val pending: Comment
        synchronized(lock) {
            if (!inFlightSends.add(key)) {
                return AppResult.Failure(
                    AppError.Api(code = -1, message = "评论正在发送中", kind = ApiErrorKind.Unknown),
                )
            }
            pendingId = pendingIdGenerator.decrementAndGet()
            pending = Comment(
                rpid = pendingId,
                oid = oid,
                rootId = rootId,
                parentId = parentId,
                content = text,
                createdAtSec = clockSec(),
                kind = CommentKind.Text,
            )
            _pendingComments.value = _pendingComments.value + pending
        }
        return try {
            val result = writeApi.send(oid, rootId, parentId, text)
            removePending(pendingId)
            result
        } catch (cancellation: CancellationException) {
            removePending(pendingId)
            throw cancellation
        } catch (throwable: Throwable) {
            removePending(pendingId)
            AppResult.Failure(AppError.Unknown(throwable))
        } finally {
            synchronized(lock) { inFlightSends.remove(key) }
        }
    }

    /** 清空本地乐观互动与 pending 状态（退出登录/切换账号）。 */
    fun clearLocalState() {
        synchronized(lock) {
            interactionCache.clear()
            publishInteractionsLocked()
            _pendingComments.value = emptyList()
        }
    }

    private suspend fun fetchComments(
        oid: Long,
        cursor: String?,
        sort: CommentSort,
    ): AppResult<app.bilume.core.network.CommentPage> = withContext(dispatcherProvider.io) {
        runCatchingApp {
            when (val result = api.comments(oid, cursor, sort)) {
                is AppResult.Success -> result.value
                is AppResult.Failure -> throw AppException(result.error)
            }
        }
    }

    private suspend fun fetchReplies(
        root: Long,
        cursor: String?,
        oid: Long?,
    ): AppResult<app.bilume.core.network.ReplyPage> = withContext(dispatcherProvider.io) {
        runCatchingApp {
            when (val result = api.replies(root, cursor, oid)) {
                is AppResult.Success -> result.value
                is AppResult.Failure -> throw AppException(result.error)
            }
        }
    }

    private fun interactionFor(rpid: Long): CommentInteraction? = synchronized(lock) {
        interactionCache[rpid]
    }

    /** 仅在持有 [lock] 时调用。 */
    private fun currentInteractionLocked(rpid: Long, liked: Boolean, likeCount: Int): CommentInteraction =
        interactionCache[rpid] ?: CommentInteraction(liked = liked, likeCount = likeCount)

    /** 仅在持有 [lock] 时调用；null 表示移除覆盖。 */
    private fun putInteractionLocked(rpid: Long, interaction: CommentInteraction?) {
        if (interaction == null) {
            interactionCache.remove(rpid)
        } else {
            interactionCache[rpid] = interaction
        }
        publishInteractionsLocked()
    }

    /** 仅在持有 [lock] 时调用；发布只读快照，条目数受 [INTERACTION_CACHE_CAPACITY] 约束。 */
    private fun publishInteractionsLocked() {
        _interactions.value = Collections.unmodifiableMap(LinkedHashMap(interactionCache))
    }

    private fun rollbackInteraction(rpid: Long, previous: CommentInteraction?) {
        synchronized(lock) {
            putInteractionLocked(rpid, previous)
        }
    }

    private fun removePending(rpid: Long) {
        synchronized(lock) {
            _pendingComments.value = _pendingComments.value.filterNot { it.rpid == rpid }
        }
    }

    companion object {
        /**
         * 本地互动覆盖表容量上限：2048 条。覆盖多条视频的评论浏览而不会无界增长，
         * 同时保留最近点赞/点踩的评论状态与失败回滚所需的历史值。
         */
        const val INTERACTION_CACHE_CAPACITY: Int = 2048
    }
}
