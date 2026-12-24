package app.bilume.core.database.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * 番剧追番条目。
 *
 * [payload] 为 [app.bilume.core.data.anime.AnimeRepository] 序列化的 `AnimeSubject` JSON；
 * 数据库只负责按 Bangumi 条目 ID 存取、排序与更新观看进度。
 */
@Entity(tableName = "anime_follows")
data class AnimeFollowEntity(
    @PrimaryKey val bgmId: Long,
    val payload: String,
    val followedAtSec: Long,
    val lastEpisodeLabel: String = "",
    val updatedAtSec: Long = 0L,
)
