package app.bilume.core.database.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import app.bilume.core.database.entity.WatchLaterEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface WatchLaterDao {
    @Query("SELECT * FROM watch_later ORDER BY addedAtSec DESC LIMIT :limit")
    fun observeRecent(limit: Int): Flow<List<WatchLaterEntity>>

    @Query("SELECT * FROM watch_later ORDER BY addedAtSec DESC LIMIT :limit OFFSET :offset")
    suspend fun page(limit: Int, offset: Int): List<WatchLaterEntity>

    @Query("SELECT * FROM watch_later WHERE bvid = :bvid")
    fun observe(bvid: String): Flow<WatchLaterEntity?>

    @Query("SELECT * FROM watch_later WHERE bvid = :bvid")
    suspend fun get(bvid: String): WatchLaterEntity?

    @Query("SELECT EXISTS(SELECT 1 FROM watch_later WHERE bvid = :bvid)")
    fun observeExists(bvid: String): Flow<Boolean>

    @Upsert
    suspend fun upsert(item: WatchLaterEntity)

    @Upsert
    suspend fun upsertAll(items: List<WatchLaterEntity>)

    @Query("DELETE FROM watch_later WHERE bvid = :bvid")
    suspend fun delete(bvid: String): Int

    @Query("DELETE FROM watch_later WHERE addedAtSec < :cutoffSec")
    suspend fun pruneOlderThan(cutoffSec: Long): Int

    @Query("DELETE FROM watch_later")
    suspend fun clear()
}
