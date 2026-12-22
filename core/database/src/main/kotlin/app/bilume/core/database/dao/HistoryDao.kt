package app.bilume.core.database.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import app.bilume.core.database.entity.HistoryEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface HistoryDao {
    @Query("SELECT * FROM history ORDER BY updatedAtSec DESC LIMIT :limit")
    fun observeRecent(limit: Int): Flow<List<HistoryEntity>>

    @Query("SELECT * FROM history ORDER BY updatedAtSec DESC LIMIT :limit OFFSET :offset")
    suspend fun page(limit: Int, offset: Int): List<HistoryEntity>

    @Query("SELECT * FROM history WHERE bvid = :bvid")
    fun observe(bvid: String): Flow<HistoryEntity?>

    @Query("SELECT * FROM history WHERE bvid = :bvid")
    suspend fun get(bvid: String): HistoryEntity?

    @Upsert
    suspend fun upsert(item: HistoryEntity)

    @Upsert
    suspend fun upsertAll(items: List<HistoryEntity>)

    @Query("DELETE FROM history WHERE bvid = :bvid")
    suspend fun delete(bvid: String): Int

    @Query("DELETE FROM history WHERE updatedAtSec < :cutoffSec")
    suspend fun pruneOlderThan(cutoffSec: Long): Int

    @Query("DELETE FROM history")
    suspend fun clear()
}
