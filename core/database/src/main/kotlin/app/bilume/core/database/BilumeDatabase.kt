package app.bilume.core.database

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import app.bilume.core.database.dao.AnimeFollowDao
import app.bilume.core.database.dao.AnimeRuleDao
import app.bilume.core.database.dao.FavoriteDao
import app.bilume.core.database.dao.FeedSnapshotDao
import app.bilume.core.database.dao.HistoryDao
import app.bilume.core.database.dao.PlaybackProgressDao
import app.bilume.core.database.dao.SearchHistoryDao
import app.bilume.core.database.dao.TimelineMarkDao
import app.bilume.core.database.dao.VideoDetailDao
import app.bilume.core.database.dao.WatchLaterDao
import app.bilume.core.database.entity.AnimeFollowEntity
import app.bilume.core.database.entity.AnimeRuleEntity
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
 * v1 为基础缓存表；v2 增加番剧追番与 Kazumi 规则表。schema 不导出，避免生成产物携带本机绝对路径。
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
        AnimeFollowEntity::class,
        AnimeRuleEntity::class,
    ],
    version = 2,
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

    abstract fun animeFollowDao(): AnimeFollowDao

    abstract fun animeRuleDao(): AnimeRuleDao

    companion object {
        const val DEFAULT_NAME = "bilume.db"

        /** v1 → v2：新增番剧追番与规则表。 */
        val MIGRATION_1_2: Migration = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `anime_follows` (" +
                        "`bgmId` INTEGER NOT NULL, `payload` TEXT NOT NULL, " +
                        "`followedAtSec` INTEGER NOT NULL, `lastEpisodeLabel` TEXT NOT NULL, " +
                        "`updatedAtSec` INTEGER NOT NULL, PRIMARY KEY(`bgmId`))",
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `anime_rules` (" +
                        "`id` TEXT NOT NULL, `name` TEXT NOT NULL, `version` TEXT NOT NULL, " +
                        "`author` TEXT NOT NULL, `baseUrl` TEXT NOT NULL, `enabled` INTEGER NOT NULL, " +
                        "`rawJson` TEXT NOT NULL, `updatedAtSec` INTEGER NOT NULL, PRIMARY KEY(`id`))",
                )
            }
        }
    }
}
