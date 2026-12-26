package app.bilume.feature.dynamic

import app.bilume.core.common.AppError
import app.bilume.core.common.AppException
import app.bilume.core.common.AppResult
import app.bilume.core.common.CursorPager
import app.bilume.core.common.PageResult
import app.bilume.core.data.action.ActionState
import app.bilume.core.model.DynamicItem
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

internal class FakeDynamicFeedSource(
    private val dispatcher: CoroutineDispatcher,
) : DynamicFeedSource {
    private val responses = ArrayDeque<suspend (String?) -> PageResult<String, DynamicItem>>()
    val requestedKeys = mutableListOf<String?>()
    var pagerCreations: Int = 0
        private set

    fun enqueuePage(
        items: List<DynamicItem>,
        nextKey: String? = null,
        end: Boolean = nextKey == null,
    ) {
        responses.addLast { PageResult(items = items, nextKey = nextKey, end = end) }
    }

    fun enqueueFailure(error: AppError) {
        responses.addLast { throw AppException(error) }
    }

    override fun createPager(scope: CoroutineScope): CursorPager<String, DynamicItem> {
        pagerCreations += 1
        return CursorPager(
            scope = scope,
            keyOf = { it.id },
            load = { key ->
                requestedKeys += key
                val handler = responses.removeFirstOrNull()
                if (handler == null) {
                    PageResult<String, DynamicItem>(end = true)
                } else {
                    handler(key)
                }
            },
            dispatcher = dispatcher,
        )
    }
}

internal class FakeDynamicActionSource : DynamicActionSource {
    private val mutableVideoStates = MutableStateFlow<Map<String, ActionState>>(emptyMap())
    override val videoStates: StateFlow<Map<String, ActionState>> = mutableVideoStates

    private val mutableUserStates = MutableStateFlow<Map<Long, ActionState>>(emptyMap())
    override val userStates: StateFlow<Map<Long, ActionState>> = mutableUserStates

    private val mutableDynamicStates = MutableStateFlow<Map<String, ActionState>>(emptyMap())
    override val dynamicStates: StateFlow<Map<String, ActionState>> = mutableDynamicStates

    var dynamicLikeResult: AppResult<ActionState>? = null
    var dynamicLikeGate: CompletableDeferred<Unit>? = null
    var dynamicLikeCalls: Int = 0
        private set

    var likeResult: AppResult<ActionState>? = null
    var followResult: AppResult<ActionState>? = null
    var forwardResult: AppResult<ActionState>? = null
    var likeGate: CompletableDeferred<Unit>? = null
    var likeCalls: Int = 0
        private set
    var followCalls: Int = 0
        private set
    var forwardCalls: Int = 0
        private set
    var clearCalls: Int = 0
        private set

    override suspend fun toggleLike(
        bvid: String,
        aid: Long,
        currentLiked: Boolean,
        currentLikeCount: Int,
        currentState: ActionState?,
    ): AppResult<ActionState> {
        likeCalls += 1
        val previous = mutableVideoStates.value[bvid]
        val base = previous ?: ActionState(liked = currentLiked, likeCount = currentLikeCount)
        val liked = !base.liked
        val target = base.copy(
            liked = liked,
            likeCount = (base.likeCount + if (liked) 1 else -1).coerceAtLeast(0),
        )
        mutableVideoStates.value = mutableVideoStates.value + (bvid to target)
        likeGate?.await()
        val result = likeResult ?: AppResult.Success(target)
        if (result is AppResult.Failure) restoreVideo(bvid, previous)
        return result
    }

    override suspend fun toggleDynamicLike(
        dynamicId: String,
        currentLiked: Boolean,
        currentLikeCount: Int,
        currentState: ActionState?,
    ): AppResult<ActionState> {
        dynamicLikeCalls += 1
        val previous = mutableDynamicStates.value[dynamicId]
        val base = previous ?: ActionState(liked = currentLiked, likeCount = currentLikeCount)
        val liked = !base.liked
        val target = base.copy(
            liked = liked,
            likeCount = (base.likeCount + if (liked) 1 else -1).coerceAtLeast(0),
        )
        mutableDynamicStates.value = mutableDynamicStates.value + (dynamicId to target)
        dynamicLikeGate?.await()
        val result = dynamicLikeResult ?: AppResult.Success(target)
        if (result is AppResult.Failure) restoreDynamic(dynamicId, previous)
        return result
    }

    override suspend fun toggleFollow(
        mid: Long,
        currentFollowing: Boolean,
        currentFollowerCount: Int,
        currentState: ActionState?,
    ): AppResult<ActionState> {
        followCalls += 1
        val previous = mutableUserStates.value[mid]
        val base = previous ?: ActionState(
            followed = currentFollowing,
            followerCount = currentFollowerCount,
        )
        val followed = !base.followed
        val target = base.copy(
            followed = followed,
            followerCount = (base.followerCount + if (followed) 1 else -1).coerceAtLeast(0),
        )
        mutableUserStates.value = mutableUserStates.value + (mid to target)
        val result = followResult ?: AppResult.Success(target)
        if (result is AppResult.Failure) restoreUser(mid, previous)
        return result
    }

    override suspend fun forward(
        bvid: String,
        aid: Long,
        content: String?,
        currentForwardCount: Int,
        currentState: ActionState?,
    ): AppResult<ActionState> {
        forwardCalls += 1
        val previous = mutableVideoStates.value[bvid]
        val base = previous ?: ActionState(forwardCount = currentForwardCount)
        val target = base.copy(forwarded = true, forwardCount = base.forwardCount + 1)
        mutableVideoStates.value = mutableVideoStates.value + (bvid to target)
        val result = forwardResult ?: AppResult.Success(target)
        if (result is AppResult.Failure) restoreVideo(bvid, previous)
        return result
    }

    override fun clearLocalState() {
        clearCalls += 1
        mutableVideoStates.value = emptyMap()
        mutableUserStates.value = emptyMap()
        mutableDynamicStates.value = emptyMap()
    }

    private fun restoreVideo(bvid: String, previous: ActionState?) {
        mutableVideoStates.value = if (previous == null) {
            mutableVideoStates.value - bvid
        } else {
            mutableVideoStates.value + (bvid to previous)
        }
    }

    private fun restoreDynamic(dynamicId: String, previous: ActionState?) {
        mutableDynamicStates.value = if (previous == null) {
            mutableDynamicStates.value - dynamicId
        } else {
            mutableDynamicStates.value + (dynamicId to previous)
        }
    }

    private fun restoreUser(mid: Long, previous: ActionState?) {
        mutableUserStates.value = if (previous == null) {
            mutableUserStates.value - mid
        } else {
            mutableUserStates.value + (mid to previous)
        }
    }
}
