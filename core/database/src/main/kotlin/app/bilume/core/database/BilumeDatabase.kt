package app.bilume.core.database

import androidx.room.Database
import androidx.room.RoomDatabase
import app.bilume.core.database.dao.FavoriteDao
import app.bilume.core.database.dao.FeedSnapshotDao
import app.bilume.core.database.dao.HistoryDao
import app.bilume.core.database.dao.PlaybackProgressDao
import app.bilume.core.database.dao.SearchHistoryDao
import app.bilume.core.database.dao.TimelineMarkDao
import app.bilume.core.database.dao.VideoDetailDao
import app.bilume.core.database.dao.WatchLaterDao
import app.bilume.core.database.entity.FavoriteFolderEntity
import app.bilume.core.database.entity.FavoriteItemEntity
import app.bilume.core.database.entity.FeedSnapshotEntity
import app.bilume.core.database.entity.HistoryEntity
import app.bilume.core.database.entity.PlaybackProgressEntity
import app.bilume.core.database.entity.SearchHistoryEntity
import app.bilume.core.database.entity.TimelineMarkEntity
import app.bilume.core.database.entity.VideoDetailEntity
import app.bilume.core.database.entity.WatchLaterEntity

/**
 * Bilume 本地缓存数据库。
 *
 * 迁移从 v1 起步；schema 不导出，避免生成产物携带本机绝对路径。
 * 创建由 app/data 通过 [BilumeDatabaseFactory] 或自定义 `Room.databaseBuilder` 完成。
 */
@Database(
    entities = [
        FeedSnapshotEntity::class,
        VideoDetailEntity::class,
        HistoryEntity::class,
        PlaybackProgressEntity::class,
        FavoriteFolderEntity::class,
        FavoriteItemEntity::class,
        WatchLaterEntity::class,
        SearchHistoryEntity::class,
        TimelineMarkEntity::class,
    ],
    version = 1,
    exportSchema = false,
)
abstract class BilumeDatabase : RoomDatabase() {
    abstract fun feedSnapshotDao(): FeedSnapshotDao

    abstract fun videoDetailDao(): VideoDetailDao

    abstract fun historyDao(): HistoryDao

    abstract fun playbackProgressDao(): PlaybackProgressDao

    abstract fun favoriteDao(): FavoriteDao

    abstract fun watchLaterDao(): WatchLaterDao

    abstract fun searchHistoryDao(): SearchHistoryDao

    abstract fun timelineMarkDao(): TimelineMarkDao

    companion object {
        const val DEFAULT_NAME = "bilume.db"
    }
}
