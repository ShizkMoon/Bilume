package app.bilume.feature.dynamic

import app.bilume.core.common.ApiErrorKind
import app.bilume.core.common.AppError
import app.bilume.core.common.AppResult
import app.bilume.core.common.CursorPager
import app.bilume.core.data.action.ActionRepository
import app.bilume.core.data.action.ActionState
import app.bilume.core.data.dynamic.DynamicRepository
import app.bilume.core.model.DynamicItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Page source for the followed dynamics feed.
 *
 * Production code wraps [DynamicRepository]; tests supply a [CursorPager] backed by fake pages.
 */
fun interface DynamicFeedSource {
    fun createPager(scope: CoroutineScope): CursorPager<String, DynamicItem>
}

/** Production [DynamicFeedSource] using the cursor pager from `core:data`. */
class RepositoryDynamicFeedSource(
    private val repository: DynamicRepository,
) : DynamicFeedSource {
    override fun createPager(scope: CoroutineScope): CursorPager<String, DynamicItem> =
        repository.createPager(scope)
}

/**
 * Action port used by the dynamics feed.
 *
 * Production code wraps [ActionRepository]; optimistic state, rollback and duplicate-request
 * protection stay in the repository, while the view model also guards taps while a request is
 * pending.
 */
interface DynamicActionSource {
    val videoStates: StateFlow<Map<String, ActionState>>
    val userStates: StateFlow<Map<Long, ActionState>>
    /** 非视频动态（图文/文章等）的点赞状态，按动态 id 索引。 */
    val dynamicStates: StateFlow<Map<String, ActionState>> get() = MutableStateFlow(emptyMap())

    suspend fun toggleDynamicLike(
        dynamicId: String,
        currentLiked: Boolean,
        currentLikeCount: Int,
        currentState: ActionState? = null,
    ): AppResult<ActionState> = AppResult.Failure(
        AppError.Api(-1, "动态点赞端点未启用", ApiErrorKind.Unknown),
    )

    suspend fun toggleLike(
        bvid: String,
        aid: Long,
        currentLiked: Boolean,
        currentLikeCount: Int,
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

    fun clearLocalState()
}

/** Production [DynamicActionSource] delegating to [ActionRepository]. */
class RepositoryDynamicActionSource(
    private val repository: ActionRepository,
) : DynamicActionSource {
    override val videoStates: StateFlow<Map<String, ActionState>> = repository.videoStates
    override val userStates: StateFlow<Map<Long, ActionState>> = repository.userStates
    override val dynamicStates: StateFlow<Map<String, ActionState>> = repository.dynamicStates

    override suspend fun toggleDynamicLike(
        dynamicId: String,
        currentLiked: Boolean,
        currentLikeCount: Int,
        currentState: ActionState?,
    ): AppResult<ActionState> = repository.toggleDynamicLike(dynamicId, currentLiked, currentLikeCount, currentState)

    override suspend fun toggleLike(
        bvid: String,
        aid: Long,
        currentLiked: Boolean,
        currentLikeCount: Int,
        currentState: ActionState?,
    ): AppResult<ActionState> =
        repository.toggleLike(bvid, aid, currentLiked, currentLikeCount, currentState)

    override suspend fun toggleFollow(
        mid: Long,
        currentFollowing: Boolean,
        currentFollowerCount: Int,
        currentState: ActionState?,
    ): AppResult<ActionState> =
        repository.toggleFollow(mid, currentFollowing, currentFollowerCount, currentState)

    override suspend fun forward(
        bvid: String,
        aid: Long,
        content: String?,
        currentForwardCount: Int,
        currentState: ActionState?,
    ): AppResult<ActionState> =
        repository.forward(bvid, aid, content, currentForwardCount, currentState)

    override fun clearLocalState() {
        repository.clearLocalState()
    }
}
