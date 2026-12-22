package app.bilume.core.database.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * 搜索历史，query 作为主键，重复搜索只更新时间。
 */
@Entity(
    tableName = "search_history",
    indices = [Index(value = ["updatedAtSec"])],
)
data class SearchHistoryEntity(
    @PrimaryKey val query: String,
    val updatedAtSec: Long,
)
