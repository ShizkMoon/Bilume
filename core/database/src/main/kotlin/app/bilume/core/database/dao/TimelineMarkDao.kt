package app.bilume.core.database.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import app.bilume.core.database.entity.TimelineMarkEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface TimelineMarkDao {
    /**
     * 返回该 bvid 的全部缓存行（含已过期行），用于离线回退旧缓存。
     */
    @Query("SELECT * FROM timeline_marks WHERE bvid = :bvid ORDER BY startMs ASC, endMs ASC")
    fun observeAll(bvid: String): Flow<List<TimelineMarkEntity>>

    /**
     * 仅返回 TTL 内的缓存行。
     */
    @Query(
        "SELECT * FROM timeline_marks WHERE bvid = :bvid AND fetchedAtSec >= :minFetchedAtSec " +
            "ORDER BY startMs ASC, endMs ASC",
    )
    fun observeFresh(bvid: String, minFetchedAtSec: Long): Flow<List<TimelineMarkEntity>>

    @Query("SELECT * FROM timeline_marks WHERE bvid = :bvid ORDER BY startMs ASC, endMs ASC")
    suspend fun getAll(bvid: String): List<TimelineMarkEntity>

    @Query("SELECT MAX(fetchedAtSec) FROM timeline_marks WHERE bvid = :bvid")
    suspend fun latestFetchedAtSec(bvid: String): Long?

    @Upsert
    suspend fun upsert(marks: List<TimelineMarkEntity>)

    @Query("DELETE FROM timeline_marks WHERE bvid = :bvid")
    suspend fun clear(bvid: String): Int

    @Transaction
    suspend fun replaceForBvid(bvid: String, marks: List<TimelineMarkEntity>) {
        clear(bvid)
        upsert(marks)
    }

    @Query("DELETE FROM timeline_marks WHERE fetchedAtSec < :cutoffSec")
    suspend fun pruneFetchedBefore(cutoffSec: Long): Int

    @Query("DELETE FROM timeline_marks WHERE fetchedAtSec < :nowSec - :ttlSec")
    suspend fun pruneExpired(nowSec: Long, ttlSec: Long): Int

    @Query("DELETE FROM timeline_marks")
    suspend fun clearAll()
}
