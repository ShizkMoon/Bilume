package app.bilume.core.database.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import app.bilume.core.database.entity.VideoDetailEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface VideoDetailDao {
    @Query("SELECT * FROM video_details WHERE bvid = :bvid")
    fun observe(bvid: String): Flow<VideoDetailEntity?>

    @Query("SELECT * FROM video_details WHERE bvid = :bvid")
    suspend fun get(bvid: String): VideoDetailEntity?

    @Query("SELECT * FROM video_details ORDER BY updatedAtSec DESC LIMIT :limit")
    suspend fun recent(limit: Int): List<VideoDetailEntity>

    @Upsert
    suspend fun upsert(detail: VideoDetailEntity)

    @Query("DELETE FROM video_details WHERE bvid = :bvid")
    suspend fun delete(bvid: String): Int

    @Query("DELETE FROM video_details WHERE updatedAtSec < :cutoffSec")
    suspend fun pruneOlderThan(cutoffSec: Long): Int

    @Query("DELETE FROM video_details")
    suspend fun clear()
}
