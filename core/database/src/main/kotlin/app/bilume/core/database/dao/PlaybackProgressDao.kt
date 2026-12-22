package app.bilume.core.database.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import app.bilume.core.database.entity.PlaybackProgressEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface PlaybackProgressDao {
    @Query("SELECT * FROM playback_progress WHERE bvid = :bvid AND cid = :cid")
    fun observe(bvid: String, cid: Long): Flow<PlaybackProgressEntity?>

    @Query("SELECT * FROM playback_progress WHERE bvid = :bvid AND cid = :cid")
    suspend fun get(bvid: String, cid: Long): PlaybackProgressEntity?

    @Query("SELECT positionMs FROM playback_progress WHERE bvid = :bvid AND cid = :cid")
    suspend fun getPositionMs(bvid: String, cid: Long): Long?

    @Query("SELECT * FROM playback_progress WHERE bvid = :bvid ORDER BY updatedAtSec DESC LIMIT :limit")
    suspend fun recentForVideo(bvid: String, limit: Int): List<PlaybackProgressEntity>

    @Upsert
    suspend fun upsert(progress: PlaybackProgressEntity)

    @Query("DELETE FROM playback_progress WHERE bvid = :bvid AND cid = :cid")
    suspend fun delete(bvid: String, cid: Long): Int

    @Query("DELETE FROM playback_progress WHERE updatedAtSec < :cutoffSec")
    suspend fun pruneOlderThan(cutoffSec: Long): Int

    @Query("DELETE FROM playback_progress")
    suspend fun clear()
}
