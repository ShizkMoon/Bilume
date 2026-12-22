package app.bilume.core.database.entity

import androidx.room.Entity
import androidx.room.Index

/**
 * 收藏夹内条目，字段与 core:model 的 `FavoriteItem` 对齐。
 */
@Entity(
    tableName = "fav_items",
    primaryKeys = ["mediaId", "bvid"],
    indices = [
        Index(value = ["bvid"]),
        Index(value = ["mediaId", "addedAtSec"]),
    ],
)
data class FavoriteItemEntity(
    val mediaId: String,
    val bvid: String,
    val title: String = "",
    val coverUrl: String = "",
    val upName: String = "",
    val addedAtSec: Long,
)
