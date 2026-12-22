package app.bilume.core.data.library

import app.bilume.core.common.AppError
import app.bilume.core.common.AppException
import app.bilume.core.common.AppResult
import app.bilume.core.common.DefaultDispatcherProvider
import app.bilume.core.common.DispatcherProvider
import app.bilume.core.common.runCatchingApp
import app.bilume.core.data.support.unsupportedEndpoint
import app.bilume.core.database.dao.FavoriteDao
import app.bilume.core.database.dao.HistoryDao
import app.bilume.core.database.dao.PlaybackProgressDao
import app.bilume.core.database.dao.WatchLaterDao
import app.bilume.core.database.entity.FavoriteFolderEntity
import app.bilume.core.database.entity.FavoriteItemEntity
import app.bilume.core.database.entity.HistoryEntity
import app.bilume.core.database.entity.WatchLaterEntity
import app.bilume.core.datastore.SettingsRepository
import app.bilume.core.model.FavoriteFolder
import app.bilume.core.model.FavoriteItem
import app.bilume.core.model.HistoryItem
import app.bilume.core.model.WatchLaterItem
import app.bilume.core.network.BiliApi
import app.bilume.core.player.PlaybackHistoryStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

/** 稍后再看远端同步端口；当前 BiliApi 无该端点，默认返回类型化失败，冻结后替换实现。 */
interface WatchLaterRemote {
    suspend fun fetch(): AppResult<List<WatchLaterItem>>
}

class UnsupportedWatchLaterRemote : WatchLaterRemote {
    override suspend fun fetch(): AppResult<List<WatchLaterItem>> =
        AppResult.Failure(unsupportedEndpoint("稍后再看同步端点未启用"))
}

/**
 * 资料库仓库：观看历史、收藏夹、稍后再看（Room 流 + 网络同步）与观看进度存储。
 *
 * - 历史/收藏夹/稍后再看列表由 Room Flow 驱动，UI 订阅即单一数据源；
 * - 网络同步成功才更新 Room；失败保留旧缓存并返回错误；
 * - 实现 [PlaybackHistoryStore]（委托 [PlaybackProgressReporter]）：本地进度先落库、心跳异步重试；
 * - 提供账号退出/切换时的用户域缓存清理接口 [clearUserCaches]。
 */
class LibraryRepository(
    private val api: BiliApi,
    private val historyDao: HistoryDao? = null,
    private val favoriteDao: FavoriteDao? = null,
    private val watchLaterDao: WatchLaterDao? = null,
    private val playbackProgressDao: PlaybackProgressDao? = null,
    private val settingsRepository: SettingsRepository? = null,
    private val watchLaterRemote: WatchLaterRemote = UnsupportedWatchLaterRemote(),
    scope: CoroutineScope? = null,
    private val dispatcherProvider: DispatcherProvider = DefaultDispatcherProvider(),
    private val clockSec: () -> Long = { System.currentTimeMillis() / 1000L },
    aidLookup: suspend (String) -> Long? = { null },
) : PlaybackHistoryStore {

    val progressReporter: PlaybackProgressReporter = PlaybackProgressReporter(
        api = api,
        playbackProgressDao = playbackProgressDao,
        historyDao = historyDao,
        settingsRepository = settingsRepository,
        scope = scope,
        dispatcherProvider = dispatcherProvider,
        clockSec = clockSec,
        aidLookup = aidLookup,
    )

    fun registerVideo(
        bvid: String,
        aid: Long,
        title: String = "",
        coverUrl: String = "",
        upName: String = "",
    ) {
        progressReporter.registerVideo(bvid, aid, title, coverUrl, upName)
    }

    override suspend fun loadProgress(bvid: String, cid: Long): Long? =
        progressReporter.loadProgress(bvid, cid)

    override suspend fun reportProgress(bvid: String, cid: Long, positionMs: Long, durationMs: Long) {
        progressReporter.reportProgress(bvid, cid, positionMs, durationMs)
    }

    fun observeProgress(bvid: String, cid: Long): Flow<app.bilume.core.database.entity.PlaybackProgressEntity?> =
        progressReporter.observeProgress(bvid, cid)

    // ---- 历史 ----

    fun observeHistory(limit: Int = DEFAULT_PAGE_SIZE): Flow<List<HistoryItem>> {
        val dao = historyDao ?: return flowOf(emptyList())
        return dao.observeRecent(limit.coerceAtLeast(1)).map { rows -> rows.map(::toHistoryItem) }
    }

    suspend fun historyPage(limit: Int = DEFAULT_PAGE_SIZE, offset: Int = 0): List<HistoryItem> {
        val dao = historyDao ?: return emptyList()
        return try {
            dao.page(limit.coerceAtLeast(1), offset.coerceAtLeast(0)).map(::toHistoryItem)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Exception) {
            emptyList()
        }
    }

    /**
     * 同步观看历史（最多 [maxPages] 页）；全部成功后一次性写入 Room。
     * 任一分页失败时返回错误且不改动现有缓存。
     */
    suspend fun syncHistory(maxPages: Int = DEFAULT_SYNC_PAGES): AppResult<List<HistoryItem>> =
        withContext(dispatcherProvider.io) {
            runCatchingApp {
                val collected = ArrayList<HistoryItem>()
                var cursor: String? = null
                var page = 0
                val limit = maxPages.coerceAtLeast(1)
                while (page < limit) {
                    val result = when (val fetched = api.history(cursor)) {
                        is AppResult.Success -> fetched.value
                        is AppResult.Failure -> throw AppException(fetched.error)
                    }
                    collected.addAll(result.items)
                    page++
                    val next = result.nextCursor?.takeIf { it.isNotBlank() }
                    if (result.end || next == null || result.items.isEmpty()) break
                    cursor = next
                }
                if (collected.isNotEmpty()) {
                    historyDao?.upsertAll(collected.map(::toHistoryEntity))
                }
                collected
            }
        }

    suspend fun deleteHistory(bvid: String): AppResult<Unit> = runCatchingApp {
        withContext(dispatcherProvider.io) { historyDao?.delete(bvid) }
    }

    suspend fun clearHistory(): AppResult<Unit> = runCatchingApp {
        withContext(dispatcherProvider.io) { historyDao?.clear() }
    }

    // ---- 收藏夹 ----

    fun observeFavoriteFolders(limit: Int = DEFAULT_PAGE_SIZE): Flow<List<FavoriteFolder>> {
        val dao = favoriteDao ?: return flowOf(emptyList())
        return dao.observeFolders(limit.coerceAtLeast(1)).map { rows -> rows.map(::toFolder) }
    }

    suspend fun favoriteFolders(limit: Int = DEFAULT_PAGE_SIZE): List<FavoriteFolder> {
        val dao = favoriteDao ?: return emptyList()
        return try {
            dao.getFolders(limit.coerceAtLeast(1)).map(::toFolder)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Exception) {
            emptyList()
        }
    }

    suspend fun syncFavoriteFolders(mid: Long): AppResult<List<FavoriteFolder>> =
        withContext(dispatcherProvider.io) {
            runCatchingApp {
                val folders = when (val fetched = api.favoriteFolders(mid)) {
                    is AppResult.Success -> fetched.value
                    is AppResult.Failure -> throw AppException(fetched.error)
                }
                if (folders.isNotEmpty()) {
                    favoriteDao?.upsertFolders(folders.map(::toFolderEntity))
                }
                folders
            }
        }

    fun observeFavoriteItems(
        mediaId: String,
        limit: Int = DEFAULT_PAGE_SIZE,
        offset: Int = 0,
    ): Flow<List<FavoriteItem>> {
        val dao = favoriteDao ?: return flowOf(emptyList())
        return dao.observeItems(mediaId, limit.coerceAtLeast(1), offset.coerceAtLeast(0))
            .map { rows -> rows.map(::toFavoriteItem) }
    }

    suspend fun favoriteItemsPage(
        mediaId: String,
        limit: Int = DEFAULT_PAGE_SIZE,
        offset: Int = 0,
    ): List<FavoriteItem> {
        val dao = favoriteDao ?: return emptyList()
        return try {
            dao.pageItems(mediaId, limit.coerceAtLeast(1), offset.coerceAtLeast(0))
                .map(::toFavoriteItem)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Exception) {
            emptyList()
        }
    }

    /**
     * 同步收藏夹内容（最多 [maxPages] 页）。抓完整个收藏夹时原子替换该夹缓存；
     * 达到页数上限仍有更多时合并写入，不删除旧条目。
     */
    suspend fun syncFavoriteItems(
        mediaId: String,
        maxPages: Int = DEFAULT_SYNC_PAGES,
    ): AppResult<List<FavoriteItem>> = withContext(dispatcherProvider.io) {
        runCatchingApp {
            val folderKey = mediaId
            val collected = ArrayList<FavoriteItem>()
            var hasMore = false
            val limit = maxPages.coerceAtLeast(1)
            for (page in 1..limit) {
                val result = when (val fetched = api.favList(mediaId, page)) {
                    is AppResult.Success -> fetched.value
                    is AppResult.Failure -> throw AppException(fetched.error)
                }
                collected.addAll(result.items)
                hasMore = result.hasMore
                if (!hasMore || result.items.isEmpty()) break
            }
            val entities = collected.map { toFavoriteItemEntity(it, folderKey) }
            val dao = favoriteDao
            if (dao != null && entities.isNotEmpty()) {
                if (!hasMore) {
                    dao.replaceFolderItems(folderKey, entities)
                } else {
                    dao.upsertItems(entities)
                }
            }
            collected
        }
    }

    fun observeIsFavorite(bvid: String): Flow<Boolean> {
        val dao = favoriteDao ?: return flowOf(false)
        return dao.observeIsFavorite(bvid)
    }

    suspend fun isFavorite(bvid: String): Boolean {
        val dao = favoriteDao ?: return false
        return try {
            dao.isFavorite(bvid)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Exception) {
            false
        }
    }

    // ---- 稍后再看 ----

    fun observeWatchLater(limit: Int = DEFAULT_PAGE_SIZE): Flow<List<WatchLaterItem>> {
        val dao = watchLaterDao ?: return flowOf(emptyList())
        return dao.observeRecent(limit.coerceAtLeast(1)).map { rows -> rows.map(::toWatchLaterItem) }
    }

    suspend fun watchLaterPage(limit: Int = DEFAULT_PAGE_SIZE, offset: Int = 0): List<WatchLaterItem> {
        val dao = watchLaterDao ?: return emptyList()
        return try {
            dao.page(limit.coerceAtLeast(1), offset.coerceAtLeast(0)).map(::toWatchLaterItem)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Exception) {
            emptyList()
        }
    }

    suspend fun syncWatchLater(): AppResult<List<WatchLaterItem>> =
        withContext(dispatcherProvider.io) {
            runCatchingApp {
                val items = when (val fetched = watchLaterRemote.fetch()) {
                    is AppResult.Success -> fetched.value
                    is AppResult.Failure -> throw AppException(fetched.error)
                }
                val dao = watchLaterDao
                if (dao != null) {
                    dao.clear()
                    if (items.isNotEmpty()) {
                        dao.upsertAll(items.map(::toWatchLaterEntity))
                    }
                }
                items
            }
        }

    suspend fun addWatchLater(item: WatchLaterItem): AppResult<Unit> = runCatchingApp {
        withContext(dispatcherProvider.io) { watchLaterDao?.upsert(toWatchLaterEntity(item)) }
    }

    suspend fun removeWatchLater(bvid: String): AppResult<Unit> = runCatchingApp {
        withContext(dispatcherProvider.io) { watchLaterDao?.delete(bvid) }
    }

    suspend fun replaceWatchLater(items: List<WatchLaterItem>): AppResult<Unit> = runCatchingApp {
        withContext(dispatcherProvider.io) {
            val dao = watchLaterDao ?: return@withContext
            dao.clear()
            if (items.isNotEmpty()) {
                dao.upsertAll(items.map(::toWatchLaterEntity))
            }
        }
    }

    // ---- 账号/缓存清理 ----

    /** 退出登录或切换账号时清理历史、收藏、稍后再看与播放进度。 */
    suspend fun clearUserCaches(): AppResult<Unit> = runCatchingApp {
        progressReporter.clearLocal()
        withContext(dispatcherProvider.io) {
            try {
                favoriteDao?.clearFolders()
                favoriteDao?.clearItems()
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Exception) {
                // 单项清理失败继续清理其余表。
            }
            try {
                watchLaterDao?.clear()
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Exception) {
                // 单项清理失败继续。
            }
        }
    }

    suspend fun clearHistoryCache(): AppResult<Unit> = runCatchingApp {
        progressReporter.cancelPending()
        withContext(dispatcherProvider.io) {
            playbackProgressDao?.clear()
            historyDao?.clear()
        }
    }

    suspend fun clearFavoriteCache(): AppResult<Unit> = runCatchingApp {
        withContext(dispatcherProvider.io) {
            favoriteDao?.clearFolders()
            favoriteDao?.clearItems()
        }
    }

    suspend fun clearWatchLaterCache(): AppResult<Unit> = runCatchingApp {
        withContext(dispatcherProvider.io) { watchLaterDao?.clear() }
    }

    fun close() {
        progressReporter.close()
    }

    companion object {
        const val DEFAULT_PAGE_SIZE: Int = 50
        const val DEFAULT_SYNC_PAGES: Int = 3

        fun toHistoryItem(entity: HistoryEntity): HistoryItem = HistoryItem(
            bvid = entity.bvid,
            cid = entity.cid,
            title = entity.title,
            coverUrl = entity.coverUrl,
            upName = entity.upName,
            progressMs = entity.progressMs,
            durationMs = entity.durationMs,
            updatedAtSec = entity.updatedAtSec,
        )

        fun toHistoryEntity(item: HistoryItem): HistoryEntity = HistoryEntity(
            bvid = item.bvid,
            cid = item.cid,
            title = item.title,
            coverUrl = item.coverUrl,
            upName = item.upName,
            progressMs = item.progressMs,
            durationMs = item.durationMs,
            updatedAtSec = item.updatedAtSec,
        )

        fun toFolder(entity: FavoriteFolderEntity): FavoriteFolder = FavoriteFolder(
            mediaId = entity.mediaId,
            title = entity.title,
            count = entity.count,
            updatedAtSec = entity.updatedAtSec,
        )

        fun toFolderEntity(folder: FavoriteFolder): FavoriteFolderEntity = FavoriteFolderEntity(
            mediaId = folder.mediaId,
            title = folder.title,
            count = folder.count,
            updatedAtSec = folder.updatedAtSec,
        )

        fun toFavoriteItem(entity: FavoriteItemEntity): FavoriteItem = FavoriteItem(
            mediaId = entity.mediaId,
            bvid = entity.bvid,
            title = entity.title,
            coverUrl = entity.coverUrl,
            upName = entity.upName,
            addedAtSec = entity.addedAtSec,
        )

        fun toFavoriteItemEntity(item: FavoriteItem, folderKey: String): FavoriteItemEntity = FavoriteItemEntity(
            mediaId = folderKey,
            bvid = item.bvid,
            title = item.title,
            coverUrl = item.coverUrl,
            upName = item.upName,
            addedAtSec = item.addedAtSec,
        )

        fun toWatchLaterItem(entity: WatchLaterEntity): WatchLaterItem = WatchLaterItem(
            bvid = entity.bvid,
            title = entity.title,
            coverUrl = entity.coverUrl,
            upName = entity.upName,
            progressMs = entity.progressMs,
            durationMs = entity.durationMs,
            addedAtSec = entity.addedAtSec,
        )

        fun toWatchLaterEntity(item: WatchLaterItem): WatchLaterEntity = WatchLaterEntity(
            bvid = item.bvid,
            title = item.title,
            coverUrl = item.coverUrl,
            upName = item.upName,
            progressMs = item.progressMs,
            durationMs = item.durationMs,
            addedAtSec = item.addedAtSec,
        )
    }
}
