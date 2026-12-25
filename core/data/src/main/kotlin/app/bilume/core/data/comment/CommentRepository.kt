package app.bilume.core.data.comment

import app.bilume.core.common.ApiErrorKind
import app.bilume.core.common.AppError
import app.bilume.core.common.AppException
import app.bilume.core.common.AppResult
import app.bilume.core.common.CursorPager
import app.bilume.core.common.DefaultDispatcherProvider
import app.bilume.core.common.DispatcherProvider
import app.bilume.core.common.PageResult
import app.bilume.core.common.PagingState
import app.bilume.core.common.runCatchingApp
import app.bilume.core.data.support.unsupportedEndpoint
import app.bilume.core.model.Comment
import app.bilume.core.model.CommentKind
import app.bilume.core.model.Reply
import app.bilume.core.network.BiliApi
import app.bilume.core.network.CommentSort
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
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

    /** 发表评论并指定评论区类型；默认委托 [send] 以兼容旧实现。 */
    suspend fun send(
        oid: Long,
        rootId: Long,
        parentId: Long,
        content: String,
        type: Int,
    ): AppResult<Comment> = send(oid, rootId, parentId, content)

    suspend fun like(oid: Long, rpid: Long, liked: Boolean): AppResult<Unit>

    suspend fun like(oid: Long, rpid: Long, liked: Boolean, type: Int): AppResult<Unit> =
        like(oid, rpid, liked)

    suspend fun dislike(oid: Long, rpid: Long, disliked: Boolean): AppResult<Unit>

    suspend fun dislike(oid: Long, rpid: Long, disliked: Boolean, type: Int): AppResult<Unit> =
        dislike(oid, rpid, disliked)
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

/** 评论发送成功事件，用于动态列表同步评论计数；`rootId == 0` 的主楼才发出。 */
data class CommentSent(
    val oid: Long,
    val type: Int,
)

/**
 * 子回复分页器：除游标分页状态外还暴露该楼层总回复数（`page.count`）。
 */
class CommentReplyPager internal constructor(
    private val pager: CursorPager<String, Reply>,
    val total: StateFlow<Int>,
) {
    val state: StateFlow<PagingState<Reply>> get() = pager.state

    fun refresh() = pager.refresh()

    fun loadMore() = pager.loadMore()

    fun retry() = pager.retry()

    fun retryLoadMore() = pager.retryLoadMore()

    fun onVisibleIndexChanged(lastVisibleIndex: Int) = pager.onVisibleIndexChanged(lastVisibleIndex)
}

/**
 * 评论仓库：主评论/子回复游标分页（按 hot/time），乐观点赞/点踩/发送与失败回滚。
 *
 * - 分页由 [CursorPager] 按 rpid 去重；置顶评论保持 API 返回顺序（置顶在前）；
 * - 同一 rpid 的点赞/点踩共享一个在途标记并互斥：先取消对方的服务端状态，再提交本次动作；
 * - 失败时恢复互动状态或移除 pending 评论，不吞 [CancellationException]；
 * - 发送主楼成功后发出 [sentComments]，供动态等外层页面刷新评论计数。
 */
class CommentRepository(
    private val api: BiliApi,
    private val writeApi: CommentWriteApi = UnsupportedCommentWriteApi(),
    private val dispatcherProvider: DispatcherProvider = DefaultDispatcherProvider(),
    private val clockSec: () -> Long = { System.currentTimeMillis() / 1000L },
) {
    private val lock = Any()
    private val inFlightReactions = HashMap<Long, Long>()
    private val inFlightSends = HashMap<String, Long>()
    private var localStateGeneration: Long = 0L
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

    private val _sentComments = MutableSharedFlow<CommentSent>(extraBufferCapacity = 16)
    val sentComments: SharedFlow<CommentSent> = _sentComments.asSharedFlow()

    fun createCommentsPager(
        scope: CoroutineScope,
        oid: Long,
        sort: CommentSort = CommentSort.Hot,
        type: Int = 1,
    ): CursorPager<String, Comment> = CursorPager(
        scope = scope,
        keyOf = { it.rpid },
        load = { cursor ->
            val result = when (val fetched = fetchComments(oid, cursor, sort, type)) {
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

    /**
     * 楼中楼分页器；`oid` 缺省时不上送，`type` 取自评论区类型（视频为 1）。
     */
    fun createRepliesPager(
        scope: CoroutineScope,
        root: Long,
        oid: Long? = null,
        type: Int = 1,
    ): CommentReplyPager {
        val total = MutableStateFlow(0)
        val pager = CursorPager<String, Reply>(
            scope = scope,
            keyOf = { it.rpid },
            load = { cursor ->
                val result = when (val fetched = fetchReplies(root, cursor, oid, type)) {
                    is AppResult.Success -> fetched.value
                    is AppResult.Failure -> throw AppException(fetched.error)
                }
                total.value = result.total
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
        return CommentReplyPager(pager, total.asStateFlow())
    }

    suspend fun comments(
        oid: Long,
        cursor: String? = null,
        sort: CommentSort = CommentSort.Hot,
    ): AppResult<app.bilume.core.network.CommentPage> = fetchComments(oid, cursor, sort, type = 1)

    suspend fun comments(
        oid: Long,
        cursor: String?,
        sort: CommentSort,
        type: Int,
    ): AppResult<app.bilume.core.network.CommentPage> = fetchComments(oid, cursor, sort, type)

    suspend fun replies(
        root: Long,
        cursor: String? = null,
        oid: Long? = null,
    ): AppResult<app.bilume.core.network.ReplyPage> = fetchReplies(root, cursor, oid, type = 1)

    suspend fun replies(
        root: Long,
        cursor: String?,
        oid: Long?,
        type: Int,
    ): AppResult<app.bilume.core.network.ReplyPage> = fetchReplies(root, cursor, oid, type)

    /** 把本地乐观互动状态合并到评论模型；无覆盖时原样返回。 */
    fun effectiveComment(comment: Comment): Comment {
        val interaction = interactionFor(comment.rpid) ?: return comment
        return comment.copy(
            liked = interaction.liked,
            likeCount = interaction.likeCount,
            disliked = interaction.disliked,
        )
    }

    fun effectiveReply(reply: Reply): Reply {
        val interaction = interactionFor(reply.rpid) ?: return reply
        return reply.copy(
            liked = interaction.liked,
            likeCount = interaction.likeCount,
            disliked = interaction.disliked,
        )
    }

    /**
     * 乐观切换点赞；同一 rpid 在途时忽略重复请求并返回当前状态。
     * 若此前已点踩，先取消点踩再点赞；失败恢复切换前的互动状态。
     */
    suspend fun toggleLike(
        oid: Long,
        rpid: Long,
        currentLiked: Boolean,
        currentLikeCount: Int,
    ): AppResult<CommentInteraction> = toggleLike(
        oid = oid,
        rpid = rpid,
        currentLiked = currentLiked,
        currentLikeCount = currentLikeCount,
        currentDisliked = false,
        type = 1,
    )

    suspend fun toggleLike(
        oid: Long,
        rpid: Long,
        currentLiked: Boolean,
        currentLikeCount: Int,
        type: Int,
    ): AppResult<CommentInteraction> = toggleLike(
        oid = oid,
        rpid = rpid,
        currentLiked = currentLiked,
        currentLikeCount = currentLikeCount,
        currentDisliked = false,
        type = type,
    )

    suspend fun toggleLike(
        oid: Long,
        rpid: Long,
        currentLiked: Boolean,
        currentLikeCount: Int,
        currentDisliked: Boolean,
    ): AppResult<CommentInteraction> = toggleLike(
        oid = oid,
        rpid = rpid,
        currentLiked = currentLiked,
        currentLikeCount = currentLikeCount,
        currentDisliked = currentDisliked,
        type = 1,
    )

    suspend fun toggleLike(
        oid: Long,
        rpid: Long,
        currentLiked: Boolean,
        currentLikeCount: Int,
        currentDisliked: Boolean,
        type: Int,
    ): AppResult<CommentInteraction> = toggleReaction(
        oid = oid,
        rpid = rpid,
        currentLiked = currentLiked,
        currentLikeCount = currentLikeCount,
        currentDisliked = currentDisliked,
        type = type,
        target = ReactionTarget.Like,
    )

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
    ): AppResult<CommentInteraction> = toggleDislike(
        oid = oid,
        rpid = rpid,
        currentLiked = currentLiked,
        currentLikeCount = currentLikeCount,
        currentDisliked = currentDisliked,
        type = 1,
    )

    suspend fun toggleDislike(
        oid: Long,
        rpid: Long,
        currentLiked: Boolean,
        currentLikeCount: Int,
        currentDisliked: Boolean,
        type: Int,
    ): AppResult<CommentInteraction> = toggleReaction(
        oid = oid,
        rpid = rpid,
        currentLiked = currentLiked,
        currentLikeCount = currentLikeCount,
        currentDisliked = currentDisliked,
        type = type,
        target = ReactionTarget.Dislike,
    )

    private suspend fun toggleReaction(
        oid: Long,
        rpid: Long,
        currentLiked: Boolean,
        currentLikeCount: Int,
        currentDisliked: Boolean,
        type: Int,
        target: ReactionTarget,
    ): AppResult<CommentInteraction> {
        val previous: CommentInteraction?
        val base: CommentInteraction
        val next: CommentInteraction
        val requestGeneration: Long
        synchronized(lock) {
            if (inFlightReactions.containsKey(rpid)) {
                return AppResult.Success(
                    currentInteractionLocked(rpid, currentLiked, currentLikeCount, currentDisliked),
                )
            }
            requestGeneration = localStateGeneration
            inFlightReactions[rpid] = requestGeneration
            previous = interactionCache[rpid]
            base = previous ?: CommentInteraction(
                liked = currentLiked,
                likeCount = currentLikeCount,
                disliked = currentDisliked,
            )
            next = when (target) {
                ReactionTarget.Like -> {
                    val liked = !base.liked
                    val count = (base.likeCount + if (liked) 1 else -1).coerceAtLeast(0)
                    CommentInteraction(
                        liked = liked,
                        likeCount = count,
                        disliked = if (liked) false else base.disliked,
                    )
                }
                ReactionTarget.Dislike -> {
                    val disliked = !base.disliked
                    val liked = if (disliked) false else base.liked
                    val count = if (disliked && base.liked) (base.likeCount - 1).coerceAtLeast(0) else base.likeCount
                    CommentInteraction(liked = liked, likeCount = count, disliked = disliked)
                }
            }
            putInteractionLocked(rpid, next)
        }
        var committed: CommentInteraction? = null
        return try {
            when (val result = submitReaction(oid, rpid, base, next, target, type) { committed = it }) {
                is AppResult.Success -> {
                    applyInteractionIfCurrent(rpid, requestGeneration, next)
                    AppResult.Success(next)
                }
                is AppResult.Failure -> {
                    applyInteractionIfCurrent(rpid, requestGeneration, committed ?: previous)
                    AppResult.Failure(result.error)
                }
            }
        } catch (cancellation: CancellationException) {
            applyInteractionIfCurrent(rpid, requestGeneration, committed ?: previous)
            throw cancellation
        } catch (throwable: Throwable) {
            applyInteractionIfCurrent(rpid, requestGeneration, committed ?: previous)
            AppResult.Failure(AppError.Unknown(throwable))
        } finally {
            synchronized(lock) {
                if (inFlightReactions[rpid] == requestGeneration) {
                    inFlightReactions.remove(rpid)
                }
            }
        }
    }

    /** 服务端动作顺序：先取消对立的赞/踩状态，再提交本次动作。
     *
     * 取消请求成功后立即通过 [onCancelCommitted] 上报已提交的中间状态；后续目标动作失败时调用方
     * 按该状态回滚，而不是回到取消前的旧状态。
     */
    private suspend fun submitReaction(
        oid: Long,
        rpid: Long,
        base: CommentInteraction,
        next: CommentInteraction,
        target: ReactionTarget,
        type: Int,
        onCancelCommitted: (CommentInteraction) -> Unit,
    ): AppResult<Unit> {
        if (next.liked && base.disliked) {
            when (val cancel = writeApi.dislike(oid, rpid, disliked = false, type = type)) {
                is AppResult.Failure -> return cancel
                is AppResult.Success -> onCancelCommitted(
                    CommentInteraction(
                        liked = false,
                        likeCount = base.likeCount.coerceAtLeast(0),
                        disliked = false,
                    ),
                )
            }
        }
        if (next.disliked && base.liked) {
            when (val cancel = writeApi.like(oid, rpid, liked = false, type = type)) {
                is AppResult.Failure -> return cancel
                is AppResult.Success -> onCancelCommitted(
                    CommentInteraction(
                        liked = false,
                        likeCount = (base.likeCount - 1).coerceAtLeast(0),
                        disliked = false,
                    ),
                )
            }
        }
        return when (target) {
            ReactionTarget.Like -> writeApi.like(oid, rpid, next.liked, type)
            ReactionTarget.Dislike -> writeApi.dislike(oid, rpid, next.disliked, type)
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
    ): AppResult<Comment> = sendComment(
        oid = oid,
        content = content,
        rootId = rootId,
        parentId = parentId,
        type = 1,
        replyToName = null,
    )

    suspend fun sendComment(
        oid: Long,
        content: String,
        rootId: Long,
        parentId: Long,
        type: Int,
        replyToName: String? = null,
    ): AppResult<Comment> {
        val text = content.trim()
        if (text.isEmpty()) {
            return AppResult.Failure(AppError.Unknown(IllegalArgumentException("评论内容不能为空")))
        }
        val key = "$oid:$type:$rootId:$parentId:$text"
        val pendingId: Long
        val pending: Comment
        val requestGeneration: Long
        synchronized(lock) {
            if (inFlightSends.containsKey(key)) {
                return AppResult.Failure(
                    AppError.Api(code = -1, message = "评论正在发送中", kind = ApiErrorKind.Unknown),
                )
            }
            requestGeneration = localStateGeneration
            inFlightSends[key] = requestGeneration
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
            val result = writeApi.send(oid, rootId, parentId, text, type)
            val current = removePendingIfCurrent(pendingId, requestGeneration)
            if (current && result is AppResult.Success && rootId == 0L) {
                _sentComments.tryEmit(CommentSent(oid = oid, type = type))
            }
            result
        } catch (cancellation: CancellationException) {
            removePendingIfCurrent(pendingId, requestGeneration)
            throw cancellation
        } catch (throwable: Throwable) {
            removePendingIfCurrent(pendingId, requestGeneration)
            AppResult.Failure(AppError.Unknown(throwable))
        } finally {
            synchronized(lock) {
                if (inFlightSends[key] == requestGeneration) {
                    inFlightSends.remove(key)
                }
            }
        }
    }

    /** 清空本地乐观互动、pending 与在途请求标记（退出登录/切换账号）。 */
    fun clearLocalState() {
        synchronized(lock) {
            localStateGeneration += 1
            inFlightReactions.clear()
            inFlightSends.clear()
            interactionCache.clear()
            publishInteractionsLocked()
            _pendingComments.value = emptyList()
        }
    }

    private suspend fun fetchComments(
        oid: Long,
        cursor: String?,
        sort: CommentSort,
        type: Int,
    ): AppResult<app.bilume.core.network.CommentPage> = withContext(dispatcherProvider.io) {
        runCatchingApp {
            when (val result = api.comments(oid, cursor, sort, type)) {
                is AppResult.Success -> result.value
                is AppResult.Failure -> throw AppException(result.error)
            }
        }
    }

    private suspend fun fetchReplies(
        root: Long,
        cursor: String?,
        oid: Long?,
        type: Int,
    ): AppResult<app.bilume.core.network.ReplyPage> = withContext(dispatcherProvider.io) {
        runCatchingApp {
            when (val result = api.replies(root, cursor, oid, type)) {
                is AppResult.Success -> result.value
                is AppResult.Failure -> throw AppException(result.error)
            }
        }
    }

    private fun interactionFor(rpid: Long): CommentInteraction? = synchronized(lock) {
        interactionCache[rpid]
    }

    /** 仅在持有 [lock] 时调用。 */
    private fun currentInteractionLocked(
        rpid: Long,
        liked: Boolean,
        likeCount: Int,
        disliked: Boolean,
    ): CommentInteraction = interactionCache[rpid] ?: CommentInteraction(
        liked = liked,
        likeCount = likeCount,
        disliked = disliked,
    )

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

    private fun applyInteractionIfCurrent(
        rpid: Long,
        generation: Long,
        interaction: CommentInteraction?,
    ) {
        synchronized(lock) {
            if (localStateGeneration != generation) return
            putInteractionLocked(rpid, interaction)
        }
    }

    private fun removePendingIfCurrent(rpid: Long, generation: Long): Boolean = synchronized(lock) {
        if (localStateGeneration != generation) return@synchronized false
        _pendingComments.value = _pendingComments.value.filterNot { it.rpid == rpid }
        true
    }

    private enum class ReactionTarget { Like, Dislike }

    companion object {
        /**
         * 本地互动覆盖表容量上限：2048 条。覆盖多条视频的评论浏览而不会无界增长，
         * 同时保留最近点赞/点踩的评论状态与失败回滚所需的历史值。
         */
        const val INTERACTION_CACHE_CAPACITY: Int = 2048
    }
}
