package app.bilume.feature.profile

import app.bilume.core.common.AppError
import app.bilume.core.common.AppResult
import app.bilume.core.data.action.ActionRepository
import app.bilume.core.data.library.LibraryRepository
import app.bilume.core.data.user.UserRepository
import app.bilume.core.model.FavoriteFolder
import app.bilume.core.model.FavoriteItem
import app.bilume.core.model.HistoryItem
import app.bilume.core.model.UserSummary
import app.bilume.core.model.WatchLaterItem
import kotlinx.coroutines.flow.Flow

/** 个人中心对用户资料接口的最小依赖；测试用 fake 替换。 */
internal interface ProfileUserRepository {
    suspend fun profile(mid: Long): AppResult<UserSummary>
}

/** 个人中心对历史、收藏、稍后再看与本地缓存的最小依赖；测试用 fake 替换。 */
internal interface ProfileLibraryRepository {
    fun observeHistory(limit: Int): Flow<List<HistoryItem>>

    suspend fun historyPage(limit: Int, offset: Int): List<HistoryItem>

    suspend fun syncHistory(): AppResult<List<HistoryItem>>

    suspend fun deleteHistory(bvid: String): AppResult<Unit>

    suspend fun clearHistory(): AppResult<Unit>

    fun observeFavoriteFolders(limit: Int): Flow<List<FavoriteFolder>>

    suspend fun syncFavoriteFolders(mid: Long): AppResult<List<FavoriteFolder>>

    fun observeFavoriteItems(mediaId: String, limit: Int, offset: Int): Flow<List<FavoriteItem>>

    suspend fun favoriteItemsPage(mediaId: String, limit: Int, offset: Int): List<FavoriteItem>

    suspend fun syncFavoriteItems(mediaId: String): AppResult<List<FavoriteItem>>

    suspend fun unfavorite(item: FavoriteItem): AppResult<Unit>

    fun observeWatchLater(limit: Int): Flow<List<WatchLaterItem>>

    suspend fun syncWatchLater(): AppResult<List<WatchLaterItem>>

    suspend fun removeWatchLater(bvid: String): AppResult<Unit>

    suspend fun addWatchLater(item: WatchLaterItem): AppResult<Unit>

    suspend fun clearUserCaches(): AppResult<Unit>
}

internal class CoreProfileUserRepository(
    private val delegate: UserRepository,
) : ProfileUserRepository {
    override suspend fun profile(mid: Long): AppResult<UserSummary> = delegate.profile(mid)
}

internal class CoreProfileLibraryRepository(
    private val library: LibraryRepository,
    private val action: ActionRepository,
) : ProfileLibraryRepository {
    override fun observeHistory(limit: Int): Flow<List<HistoryItem>> = library.observeHistory(limit)

    override suspend fun historyPage(limit: Int, offset: Int): List<HistoryItem> =
        library.historyPage(limit = limit, offset = offset)

    override suspend fun syncHistory(): AppResult<List<HistoryItem>> = library.syncHistory()

    override suspend fun deleteHistory(bvid: String): AppResult<Unit> = library.deleteHistory(bvid)

    override suspend fun clearHistory(): AppResult<Unit> = library.clearHistory()

    override fun observeFavoriteFolders(limit: Int): Flow<List<FavoriteFolder>> =
        library.observeFavoriteFolders(limit)

    override suspend fun syncFavoriteFolders(mid: Long): AppResult<List<FavoriteFolder>> =
        library.syncFavoriteFolders(mid)

    override fun observeFavoriteItems(
        mediaId: String,
        limit: Int,
        offset: Int,
    ): Flow<List<FavoriteItem>> = library.observeFavoriteItems(mediaId, limit, offset)

    override suspend fun favoriteItemsPage(
        mediaId: String,
        limit: Int,
        offset: Int,
    ): List<FavoriteItem> = library.favoriteItemsPage(mediaId, limit, offset)

    override suspend fun syncFavoriteItems(mediaId: String): AppResult<List<FavoriteItem>> =
        library.syncFavoriteItems(mediaId)

    /**
     * 通过 [ActionRepository] 的收藏开关取消收藏；收藏夹同步沿用其失效事件语义。
     * 在途去重返回的仍是已收藏状态时按失败处理，避免界面误以为已取消。
     */
    override suspend fun unfavorite(item: FavoriteItem): AppResult<Unit> =
        when (
            val result = action.toggleFavorite(
                bvid = item.bvid,
                aid = 0L,
                currentFavorited = true,
                folderId = item.mediaId.toLongOrNull(),
            )
        ) {
            is AppResult.Success -> if (result.value.favorited) {
                AppResult.Failure(AppError.Unknown(IllegalStateException("取消收藏未生效")))
            } else {
                AppResult.Success(Unit)
            }

            is AppResult.Failure -> AppResult.Failure(result.error)
        }

    override fun observeWatchLater(limit: Int): Flow<List<WatchLaterItem>> =
        library.observeWatchLater(limit)

    override suspend fun syncWatchLater(): AppResult<List<WatchLaterItem>> = library.syncWatchLater()

    override suspend fun removeWatchLater(bvid: String): AppResult<Unit> =
        library.removeWatchLater(bvid)

    override suspend fun addWatchLater(item: WatchLaterItem): AppResult<Unit> =
        library.addWatchLater(item)

    override suspend fun clearUserCaches(): AppResult<Unit> = library.clearUserCaches()
}
