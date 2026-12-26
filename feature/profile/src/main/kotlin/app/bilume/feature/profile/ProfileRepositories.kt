package app.bilume.feature.profile

import app.bilume.core.common.AppResult
import app.bilume.core.data.library.LibraryRepository
import app.bilume.core.data.user.UserRepository
import app.bilume.core.model.FavoriteFolder
import app.bilume.core.model.HistoryItem
import app.bilume.core.model.WatchLaterItem
import app.bilume.core.offline.DownloadStatus
import app.bilume.core.offline.OfflineDownloads
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/** 个人中心对用户资料接口的最小依赖；测试用 fake 替换。 */
internal interface ProfileUserRepository {
    suspend fun profile(mid: Long): AppResult<ProfileSummary>
}

/** 个人中心对历史、收藏夹、稍后再看三个货架的最小依赖；测试用 fake 替换。 */
internal interface ProfileLibraryRepository {
    fun observeHistory(limit: Int): Flow<List<HistoryItem>>

    suspend fun syncHistory(): AppResult<List<HistoryItem>>

    fun observeFavoriteFolders(limit: Int): Flow<List<FavoriteFolder>>

    suspend fun syncFavoriteFolders(mid: Long): AppResult<List<FavoriteFolder>>

    fun observeWatchLater(limit: Int): Flow<List<WatchLaterItem>>

    suspend fun syncWatchLater(): AppResult<List<WatchLaterItem>>
}

/** 离线货架数据源；未注入时货架展示空态。 */
internal interface ProfileOfflineRepository {
    val items: Flow<List<ProfileOfflineItem>>

    val loading: Flow<Boolean>

    /** 当前离线占用字节数（含未完成临时文件），随下载状态变化发布。 */
    val usedBytes: Flow<Long>

    suspend fun refresh()
}

internal class CoreProfileUserRepository(
    private val delegate: UserRepository,
) : ProfileUserRepository {
    /**
     * 资料与关注数都来自用户空间接口：委托 `space(mid, 1)` 一次请求取回，
     * 避免分别调用 `profile` 与 `space` 造成重复网络访问。
     *
     * 硬币余额当前 core:network 没有对应端点，保持 null，由界面隐藏数值。
     */
    override suspend fun profile(mid: Long): AppResult<ProfileSummary> =
        when (val result = delegate.space(mid = mid, page = 1)) {
            is AppResult.Success -> AppResult.Success(
                ProfileSummary(
                    user = result.value.user,
                    following = result.value.followingCount,
                    coins = null,
                ),
            )

            is AppResult.Failure -> AppResult.Failure(result.error)
        }
}

internal class CoreProfileLibraryRepository(
    private val library: LibraryRepository,
) : ProfileLibraryRepository {
    override fun observeHistory(limit: Int): Flow<List<HistoryItem>> =
        library.observeHistory(limit)

    override suspend fun syncHistory(): AppResult<List<HistoryItem>> = library.syncHistory()

    override fun observeFavoriteFolders(limit: Int): Flow<List<FavoriteFolder>> =
        library.observeFavoriteFolders(limit)

    override suspend fun syncFavoriteFolders(mid: Long): AppResult<List<FavoriteFolder>> =
        library.syncFavoriteFolders(mid)

    override fun observeWatchLater(limit: Int): Flow<List<WatchLaterItem>> =
        library.observeWatchLater(limit)

    override suspend fun syncWatchLater(): AppResult<List<WatchLaterItem>> =
        library.syncWatchLater()
}

internal class CoreProfileOfflineRepository(
    private val downloads: OfflineDownloads,
) : ProfileOfflineRepository {
    override val items: Flow<List<ProfileOfflineItem>> = downloads.state.map { state ->
        state.records
            .filter { it.status == DownloadStatus.Completed }
            .map { record ->
                ProfileOfflineItem(
                    id = record.id,
                    bvid = record.bvid,
                    cid = record.cid,
                    page = record.page,
                    title = record.title,
                    coverUrl = record.coverUrl,
                    upName = record.upName,
                    pageTitle = record.pageTitle,
                    durationMs = record.durationMs,
                    downloadedBytes = record.downloadedBytes.takeIf { it > 0L } ?: record.totalBytes,
                    createdAtMs = record.createdAtMs,
                )
            }
    }

    override val usedBytes: Flow<Long> = downloads.state
        .map { state -> state.records.sumOf { it.downloadedBytes.coerceAtLeast(0L) } }
        .distinctUntilChanged()

    override val loading: Flow<Boolean> = downloads.state.map { it.loading }.distinctUntilChanged()

    override suspend fun refresh() {
        downloads.refresh()
    }
}

internal fun FavoriteFolder.toProfileFavoriteFolder(): ProfileFavoriteFolder =
    ProfileFavoriteFolder(
        mediaId = mediaId,
        title = title,
        count = count,
        coverUrl = "",
        isPublic = true,
    )
