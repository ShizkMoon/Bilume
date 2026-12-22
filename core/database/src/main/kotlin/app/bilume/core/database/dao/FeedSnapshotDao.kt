package app.bilume.core.database.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import app.bilume.core.database.entity.FeedSnapshotEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface FeedSnapshotDao {
    @Query("SELECT * FROM feed_snapshots WHERE tab = :tab")
    fun observe(tab: String): Flow<FeedSnapshotEntity?>

    @Query("SELECT * FROM feed_snapshots WHERE tab = :tab")
    suspend fun get(tab: String): FeedSnapshotEntity?

    @Upsert
    suspend fun upsert(snapshot: FeedSnapshotEntity)

    @Query("DELETE FROM feed_snapshots WHERE tab = :tab")
    suspend fun delete(tab: String): Int

    @Query("DELETE FROM feed_snapshots WHERE savedAtSec < :cutoffSec")
    suspend fun pruneOlderThan(cutoffSec: Long): Int

    @Query("DELETE FROM feed_snapshots")
    suspend fun clear()
}
