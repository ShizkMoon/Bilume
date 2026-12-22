package app.bilume.core.data.user

import app.bilume.core.common.AppException
import app.bilume.core.common.AppResult
import app.bilume.core.common.CursorPager
import app.bilume.core.common.DefaultDispatcherProvider
import app.bilume.core.common.DispatcherProvider
import app.bilume.core.common.PageResult
import app.bilume.core.common.runCatchingApp
import app.bilume.core.data.action.ActionRepository
import app.bilume.core.data.action.ActionState
import app.bilume.core.model.UserSpace
import app.bilume.core.model.UserSummary
import app.bilume.core.model.VideoSummary
import app.bilume.core.network.BiliApi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.withContext

/**
 * 用户仓库：用户空间资料、投稿分页与关注（关注动作委托 [ActionRepository] 做乐观更新与回滚）。
 */
class UserRepository(
    private val api: BiliApi,
    private val actionRepository: ActionRepository = ActionRepository(),
    private val dispatcherProvider: DispatcherProvider = DefaultDispatcherProvider(),
) {
    suspend fun space(mid: Long, page: Int = 1): AppResult<UserSpace> =
        withContext(dispatcherProvider.io) {
            runCatchingApp {
                when (val result = api.userSpace(mid, page.coerceAtLeast(1))) {
                    is AppResult.Success -> result.value
                    is AppResult.Failure -> throw AppException(result.error)
                }
            }
        }

    suspend fun profile(mid: Long): AppResult<UserSummary> =
        when (val result = space(mid, 1)) {
            is AppResult.Success -> AppResult.Success(result.value.user)
            is AppResult.Failure -> AppResult.Failure(result.error)
        }

    /**
     * 投稿分页：基于 `userSpace(mid, page)`，按 bvid 去重。
     * 首页大小作为页大小估算；末页按 `videoCount` 或短页判定。
     */
    fun createSubmissionsPager(
        scope: CoroutineScope,
        mid: Long,
    ): CursorPager<Int, VideoSummary> {
        var pageSize = 0
        var totalVideos = 0
        return CursorPager(
            scope = scope,
            keyOf = { it.bvid },
            load = { page ->
                val pageNumber = page ?: 1
                val space = when (val fetched = space(mid, pageNumber)) {
                    is AppResult.Success -> fetched.value
                    is AppResult.Failure -> throw AppException(fetched.error)
                }
                val videos = space.videos.filter { it.bvid.isNotBlank() }
                if (pageNumber == 1) {
                    pageSize = videos.size
                    totalVideos = space.videoCount
                }
                val end = videos.isEmpty() ||
                    (pageSize > 0 && videos.size < pageSize) ||
                    (totalVideos > 0 && pageSize > 0 && pageNumber * pageSize >= totalVideos)
                PageResult(
                    items = videos,
                    nextKey = if (end) null else pageNumber + 1,
                    end = end,
                )
            },
            dispatcher = dispatcherProvider.io,
        )
    }

    suspend fun toggleFollow(
        mid: Long,
        currentFollowing: Boolean,
        currentFollowerCount: Int = 0,
    ): AppResult<ActionState> = actionRepository.toggleFollow(mid, currentFollowing, currentFollowerCount)

    fun userState(mid: Long, defaults: ActionState = ActionState()): ActionState =
        actionRepository.userState(mid, defaults)
}
