package app.bilume.core.database.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * 收藏夹摘要，字段与 core:model 的 `FavoriteFolder` 对齐。
 */
@Entity(
    tableName = "fav_folders",
    indices = [Index(value = ["updatedAtSec"])],
)
data class FavoriteFolderEntity(
    @PrimaryKey val mediaId: String,
    val title: String = "",
    val count: Int = 0,
    val updatedAtSec: Long,
)
